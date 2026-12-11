package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Runtime-owned calculation queue. Queries never survey terrain. Async work is
 * bounded by executor CPU grants and retention, not by Minecraft tick credits. */
public final class CooperativePedestrianPlanner implements PedestrianRoutePlanner, AutoCloseable {
    private static final int MAX_DEFERRED_DEMANDS = 65_535;
    private final PedestrianDeparturePaths departurePaths = new PedestrianDeparturePaths();
    @Override public java.util.Optional<PedestrianDeparturePaths> departurePaths() { return java.util.Optional.of(departurePaths); }
    private static final int MAX_SAVED_CURSORS = 128;
    private static final int MAX_PENDING = 8, MAX_RESULTS = 128, MAX_RETAINED_SURFACES = 131_072, MAX_RETAINED_REGIONS = 16_384;
    // Same former worst case: eight active plus eight saved full graphs.
    // CPU slots and graph reservations are independent resources.
    private static final int MAX_HEAVY = MAX_PENDING * 2;
    private final Map<PedestrianSearchTask, PedestrianPlanningFairness.Lane> reservationLanes = new java.util.IdentityHashMap<>();
    private record Completed(PedestrianRouteResult result, PedestrianRegionDependencies dependencies,
                             java.util.Optional<PedestrianCalculationMemory.Read> read) { }
    /** Immutable answer projection. A speculative read view can outlive the live
     * cache entry; it must not keep a regional entry's terrain readers/cell caches alive.
     * Weak identities preserve the exact fast path while the caller owns its view;
     * regional dependency facts remain the independent fallback proof. */
    private record SnapshotAnswer(PedestrianDemandKey key, PedestrianCalculationMemory.Query query,
            java.lang.ref.WeakReference<PedestrianRouteGeometry> geometry,
            java.lang.ref.WeakReference<Object> version, PedestrianLocalRouteReuse.Source reverse, Completed answer) {
        static SnapshotAnswer capture(Map.Entry<PedestrianRouteRequest, Completed> entry) {
            var request = entry.getKey();
            return new SnapshotAnswer(PedestrianDemandKey.of(request), PedestrianCalculationMemory.Query.of(request),
                    new java.lang.ref.WeakReference<>(request.geometry()), new java.lang.ref.WeakReference<>(request.version()),
                    PedestrianLocalRouteReuse.Source.capture(request), entry.getValue());
        }
        boolean matches(PedestrianRouteRequest request) {
            return query.equals(PedestrianCalculationMemory.Query.of(request))
                    && (geometry.get() == request.geometry() && java.util.Objects.equals(version.get(), request.version())
                        || key.equals(PedestrianDemandKey.of(request)) && answer.dependencies().matches(request.geometry()));
        }
    }
    private final Map<PedestrianRouteRequest, PedestrianSearchTask> pending = new LinkedHashMap<>();
    private final java.util.concurrent.atomic.LongAdder immediateEdges = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.LongAdder immediateLocations = new java.util.concurrent.atomic.LongAdder();
    private final Map<PedestrianRouteRequest, PedestrianSearchTask> suspended = new LinkedHashMap<>();
    private final PedestrianPlanningFairness fairness = new PedestrianPlanningFairness();
    private final java.util.concurrent.Executor executor;
    private final ArrayDeque<PedestrianSearchTask> inFlight = new ArrayDeque<>();
    // Workers read only this hint, never the owner's mutable queues or lock.
    // A newly registered/urgent demand revokes long flights immediately; the
    // next owner checkpoint performs the existing lane/owner admission rotation.
    private volatile boolean admissionContended = true;
    private volatile Runnable readiness = () -> { };
    /** Listener queues the owner; it must never execute world/planner work inline. */
    public void onReady(Runnable listener) { readiness = java.util.Objects.requireNonNull(listener); }
    private void signalReady() { readiness.run(); }
    public synchronized void demandOwners(java.util.function.Function<PedestrianDemandKey,
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner> owners) {
        fairness.owners(request -> owners.apply(PedestrianDemandKey.of(request)));
    }
    private final Map<PedestrianRouteRequest, Completed> completed = new LinkedHashMap<>();
    // Parked work owns no CPU slot. Bound its retained state, rather than the
    // number of shared region references: several independent long journeys
    // otherwise evict one another before their survey replies can arrive.
    private static final int MAX_KNOWLEDGE_BYTES = 64 * 1024 * 1024;
    private int knowledgeRegions;
    private final com.google.common.cache.Cache<PedestrianDemandKey, PedestrianSearchTask> knowledgeWaits =
            com.google.common.cache.CacheBuilder.newBuilder().concurrencyLevel(1).maximumWeight(MAX_KNOWLEDGE_BYTES)
                    .weigher((PedestrianDemandKey key, PedestrianSearchTask task) -> knowledgeWeight(task))
                    .removalListener((com.google.common.cache.RemovalNotification<PedestrianDemandKey, PedestrianSearchTask> removal) -> {
                        if (removal.getCause() == com.google.common.cache.RemovalCause.SIZE) {
                            var task = removal.getValue();
                            knowledgeRegions -= task.dependencies().revisions().size();
                            retireKnowledge(task, "CAPACITY");
                        }
                    }).build();
    private long knowledgeRetentions, knowledgeResumptions, knowledgeDiscardedWork;
    private final Map<String, Long> knowledgeRetirements = new java.util.TreeMap<>();
    private final ArrayDeque<Map<String, Object>> recentKnowledgeRetirements = new ArrayDeque<>();
    private PedestrianRoutePlanner completedView;
    private final Map<PedestrianRouteRequest, PedestrianRouteResult> deferred = new LinkedHashMap<>();
    private final Map<PedestrianRouteRequest, PedestrianPlanningChange.Kind> changes = new LinkedHashMap<>();
    private final java.util.LinkedHashSet<PedestrianRouteRequest> ready = new java.util.LinkedHashSet<>();
    private final PedestrianRegionCache regions = new PedestrianRegionCache();
    private final PedestrianCorridorCache corridors = new PedestrianCorridorCache();
    private final PedestrianItineraryCache itineraries = new PedestrianItineraryCache();
    private final PedestrianEstimateAtlas estimates = new PedestrianEstimateAtlas();
    private java.util.Set<PedestrianDemandKey> retainedDemands = java.util.Set.of();
    // At most MAX_PENDING completed workers may await bounded result-buffer capacity.
    private final Map<PedestrianSearchTask, PedestrianRouteResult> awaitingPublication = new LinkedHashMap<>();
    private int retainedSurfaces;
    private int retainedRegions;
    private long workUnits;
    private long newDemandQueries, repeatedDemandQueries;
    private long targetSetQueries, targetSetPoints, targetSetFound;
    private long searchEvictions, evictedSearchWorkUnits;
    private boolean closed;
    private Object version;
    private long progressRevision;
    private long turns;
    private long completedCount, scopeSearchInvalidations, scopeResultInvalidations;
    public record ScopeInvalidation(SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent,
            long workUnits, String stage, int priorVersionHash, int queriedVersionHash, Map<String, Object> dependencyChange) { }
    private final ArrayDeque<ScopeInvalidation> scopeInvalidations = new ArrayDeque<>();
    private final Map<PedestrianRouteResult.Status, Long> completedOutcomes = new java.util.EnumMap<>(PedestrianRouteResult.Status.class);
    private java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> knowledgeDemandCache;
    private java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> subscribedKnowledge, subscribedBasis;
    private java.util.Set<PedestrianDemandKey> knowledgeSubscribers = java.util.Set.of();
    private final Map<PedestrianDemandKey, Set<BlockPosition>> retrySurveys = new LinkedHashMap<>();
    private record EarlySurvey(BlockPosition point, PedestrianSearchTask task) { }
    private final Map<PedestrianDemandKey, EarlySurvey> earlySurveys = new LinkedHashMap<>();
    private long earlySurveysRequested, earlySurveysObserved;
    private final Map<PedestrianRouteRequest, Long> admittedAt = new LinkedHashMap<>();
    private final Map<PedestrianDemandKey, java.util.Set<PedestrianRouteRequest>> calculationAddresses = new java.util.HashMap<>();
    // A reconstructible latest-view/identity hint. Exact live calculation
    // addresses retain their publication watermark after cache eviction; this
    // directory must not pin full views after their actual readers release them.
    private final com.google.common.cache.Cache<Object, PedestrianRouteGeometry> synchronizedScopes =
            com.google.common.cache.CacheBuilder.newBuilder().concurrencyLevel(1).maximumSize(MAX_RESULTS).weakValues().build();

    /** Observes exact calculation addresses. The adapter retains only a numeric
     * diagnostic ID for each traced live address, which follows a compatible rebase. */
    public interface Observer {
        default boolean active() { return false; }
        default long request(PedestrianRouteRequest request, boolean newDemand) { return 0; }
        default void linked(long id) { }
        default void phase(long id, String phase, String detail, long value) { }
        default void submit(long id, Runnable submission) { submission.run(); }
    }
    private static final Observer NO_OBSERVER = new Observer() { };
    private final Observer observer;
    private final PedestrianGeographicSurface geographicSurface;
    private final Map<PedestrianRouteRequest, Long> traceIds = new LinkedHashMap<>();

    public CooperativePedestrianPlanner() { executor = null; observer = NO_OBSERVER; geographicSurface = PedestrianGeographicSurface.NONE; }
    /** The adapter owns a bounded executor. This planner owns deterministic admission/publication. */
    public CooperativePedestrianPlanner(java.util.concurrent.Executor executor) {
        this(executor, NO_OBSERVER);
    }
    public CooperativePedestrianPlanner(java.util.concurrent.Executor executor, Observer observer) {
        this(executor, observer, PedestrianGeographicSurface.NONE);
    }
    public CooperativePedestrianPlanner(java.util.concurrent.Executor executor, Observer observer, PedestrianGeographicSurface geographicSurface) {
        this.geographicSurface = java.util.Objects.requireNonNull(geographicSurface);
        this.executor = java.util.Objects.requireNonNull(executor);
        this.observer = java.util.Objects.requireNonNull(observer);
    }
    private void trace(PedestrianRouteRequest request, String phase, String detail, long value) {
        if (observer == NO_OBSERVER || !observer.active()) return;
        // A recording can start while a quiet consumer already awaits this
        // calculation. Observe its next actual transition without requiring a
        // second query or inventing a new demand or originating operation.
        var id = traceIds.computeIfAbsent(request, key -> {
            long observed = observer.request(key, false);
            return observed == 0 ? null : observed;
        });
        if (id != null) observer.phase(id, phase, detail, value);
    }
    private PedestrianSearchTask task(PedestrianRouteRequest request) {
        var task = new PedestrianSearchTask(request, value -> new HierarchicalPedestrianSearch(value, regions, corridors, itineraries, geographicSurface));
        reservationLanes.put(task, fairness.lane(request));
        return task;
    }

    @Override public synchronized PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return query(geometry, start, target, PedestrianRouteExtent.COMPLETE);
    }
    @Override public synchronized PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                               PedestrianRouteExtent extent) {
        return query(geometry, start, target, extent, PedestrianPlanningService.ORDINARY);
    }
    @Override public synchronized PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                               PedestrianRouteExtent extent, PedestrianPlanningService service) {
        return query(PedestrianRouteRequest.of(geometry, start, target, extent), service);
    }
    @Override public synchronized PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
        if (closed) throw new IllegalStateException("pedestrian planner is closed");
        var geometry = request.geometry();
        var regional = geometry.regionalRevision();
        if (regional.isPresent()) {
            var revision = regional.orElseThrow();
            var latest = synchronizedScopes.getIfPresent(revision.scope());
            // A cached view can be evicted while exact searches in its scope
            // still hold a cursor. Their address is the remaining watermark.
            if (revision.publicationOrder() >= 0)
                for (var address : calculationAddresses.getOrDefault(PedestrianDemandKey.of(request), java.util.Set.of())) {
                    var candidate = address.geometry();
                    if (latest == null || publication(candidate) > publication(latest)) latest = candidate;
                }
            if (latest != null && revision.publicationOrder() >= 0 && publication(latest) > revision.publicationOrder()) {
                geometry = latest;
                request = request.readdress(latest);
            }
            synchronizeScope(geometry);
        }
        else if (version != geometry.version()) {
            for (var prior : java.util.List.copyOf(pending.keySet())) if (prior.geometry().regionalRevision().isEmpty()) {
                var removed = pending.remove(prior); removed.cancel(); ready.remove(prior); invalidated(prior, "UNVERSIONED_GEOMETRY_CHANGED");
            }
            for (var prior : java.util.List.copyOf(completed.keySet())) if (prior.geometry().regionalRevision().isEmpty()) {
                invalidateCompleted(prior);
            }
            for (var prior : java.util.List.copyOf(deferred.keySet())) if (prior.geometry().regionalRevision().isEmpty()) {
                deferred.remove(prior); discardSuspended(prior); invalidated(prior, "UNVERSIONED_GEOMETRY_CHANGED");
            }
            version = geometry.version();
            progressRevision++;
        }
        Completed result = completed.get(request);
        if (result != null) return result.result();
        var estimated = estimates.find(request); if (estimated.isPresent()) return estimated.orElseThrow().result();
        if (!request.multipleTargets()) {
            var reversed = reverseResult(completed.entrySet(), geometry, request.start(), request.target(), request.extent());
            if (reversed.isPresent()) return reversed.orElseThrow();
        }
        fairness.requested(request, service);
        var savedKnowledge = knowledgeWaits.asMap().remove(PedestrianDemandKey.of(request));
        if (savedKnowledge != null) {
            knowledgeRegions -= savedKnowledge.dependencies().revisions().size();
            if (savedKnowledge.rebase(request)) { suspended.put(request, savedKnowledge); knowledgeResumptions++; }
            else retireKnowledge(savedKnowledge, "INCOMPATIBLE_REBASE");
        }
        if (service == PedestrianPlanningService.IMMEDIATE_REACTION
                || service == PedestrianPlanningService.PASSAGE_CLEARANCE
                || service == PedestrianPlanningService.MOVEMENT_EXECUTION) admissionContended = true;
        rememberAddress(request, turns);
        boolean newDemand = false;
        if (!pending.containsKey(request)) {
            if (deferred.size() >= MAX_DEFERRED_DEMANDS && !deferred.containsKey(request)) {
                invalidated(request, "DEMAND_CAPACITY");
                return waiting("PLANNING_DEMAND_CAPACITY");
            }
            if (deferred.putIfAbsent(request, waiting("PLANNING_QUEUE_CAPACITY")) == null) { fairness.defer(request); newDemand = true; }
        }
        // Registration does not own a CPU/admission grant. A batch of accepted
        // dependencies wakes the existing bounded advance, which admits work
        // after publishing completed slices. Re-reading one demand must not
        // redistribute every other retained search outside that budget.
        if (observer != NO_OBSERVER) {
            var id = traceIds.get(request);
            if (id == null) {
                long started = observer.request(request, newDemand);
                if (started != 0) { traceIds.put(request, started); id = started; }
            }
            if (id != null) observer.linked(id);
        }
        if (newDemand) {
            admissionContended = true;
            newDemandQueries++;
            if (request.multipleTargets()) { targetSetQueries++; targetSetPoints += request.targets().size(); }
            signalReady();
        } else repeatedDemandQueries++;
        return waiting(pending.containsKey(request) ? "PLANNING_QUEUED" : "PLANNING_QUEUE_CAPACITY");
    }

    public synchronized void advance(int workBudget) {
        advance(workBudget, () -> true);
    }
    /** Finite algorithm budget for synchronous/offline calculation. Async
     * callers use advanceReady; their executor supplies the actual CPU grant. */
    public synchronized void advance(int workBudget, java.util.function.BooleanSupplier mayContinue) {
        if (workBudget < HierarchicalPedestrianSearch.MIN_SLICE_WORK)
            throw new IllegalArgumentException("planning budget cannot fit a bounded slice");
        advance(workBudget, mayContinue, executor != null);
    }
    /** Pure calculation-owner portion: never applies world effects or wakes a
     * gameplay owner inline. May run independently of the Minecraft tick. */
    public synchronized void advanceReady(java.util.function.BooleanSupplier mayContinue) {
        if (executor == null) throw new IllegalStateException("ready calculation requires an async executor");
        advance(0, mayContinue, true);
    }
    private void advance(int workBudget, java.util.function.BooleanSupplier mayContinue, boolean asynchronous) {
        java.util.Objects.requireNonNull(mayContinue);
        if (closed) throw new IllegalStateException("pedestrian planner is closed");
        turns++;
        if (!traceIds.isEmpty() && !observer.active()) traceIds.clear();
        for (var entry : java.util.List.copyOf(awaitingPublication.entrySet())) {
            if (!mayContinue.getAsBoolean()) break;
            var task = entry.getKey();
            if (pending.get(task.request()) != task) awaitingPublication.remove(task);
            else complete(task.request(), task, entry.getValue(), executor == null);
        }
        if (asynchronous) { advanceWorkers(mayContinue); return; }
        admitDeferred(mayContinue);
        int remaining = workBudget;
        // A bounded number of visits per turn also bounds zero-cost terminals.
        // A long search rotates behind its peers; a short completion gives its
        // unused budget to the next peer, including a newly admitted deferred one.
        int visits = pending.size() + deferred.size();
        while (remaining >= HierarchicalPedestrianSearch.MIN_SLICE_WORK && visits-- > 0 && !ready.isEmpty()
                && mayContinue.getAsBoolean()) {
            var inventory = refreshReservations();
            var request = fairness.take(ready, inventory::runnable);
            if (request == null) break;
            var search = pending.get(request);
            int slice = Math.min(remaining, HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            var step = search.advance(slice, mayContinue, inventory.reserveHeavy(search));
            retainRetrySurveys(request, step);
            PedestrianRouteResult result = step.result(); int spent = step.spent();
            workUnits += spent; remaining -= spent;
            if (spent > 0) progressRevision++;
            if (result.status() == PedestrianRouteResult.Status.PLANNING) {
                returnedPlanning(request, search, step); admitDeferred(); continue;
            }
            complete(request, search, result);
        }
    }
    private void returnedPlanning(PedestrianRouteRequest request, PedestrianSearchTask task, PedestrianSearchTask.Step step) {
        retainEarlySurvey(request, task, step);
        fairness.sliceReturned(request, step.spent(), step.cpuYielded());
        if (!task.preparationBlocked()) { ready.add(request); return; }
        // This cursor owns retained algorithm progress, not a CPU/executor slot.
        // Existing suspended admission keeps its fairness and memory accounting.
        pending.remove(request); suspended.put(request, task);
        deferred.put(request, waiting("SHARED_PREPARATION_WAIT")); fairness.defer(request);
        trace(request, "PREPARATION_WAIT", "SHARED_BUILDER_SLICE", step.spent());
        task.onPreparationReady(this::signalReady);
    }
    private boolean hasRunnableDeferred() {
        // At most MAX_SAVED_CURSORS entries have a retained wait. A larger
        // deferred set necessarily includes a fresh, unblocked calculation.
        if (deferred.size() > suspended.size()) return true;
        return deferred.keySet().stream().anyMatch(request -> {
            var task = suspended.get(request); return task == null || !task.preparationBlocked();
        });
    }
    private void advanceWorkers(java.util.function.BooleanSupplier mayContinue) {
        try {
            // Each request has its own dependency proof. A completed slice cannot
            // wait for an unrelated earlier request, including one in the same lane.
            // Publication remains bounded and server-owned, never a worker callback.
            for (var flights = inFlight.iterator(); flights.hasNext() && mayContinue.getAsBoolean();) {
                var task = flights.next();
                var step = task.poll();
                if (step == null) continue;
                flights.remove();
                workUnits += step.spent();
                var request = task.request();
                // A cancelled flight still owns its executor slot up
                // to this return. Its result cannot revive the retired demand.
                if (pending.get(request) != task) continue;
                if (observer != NO_OBSERVER && observer.active()) {
                    var progress = step.progress();
                    trace(request, "WORKER_BATCH_RETURNED", "phase=" + progress.phase()
                            + " quanta=" + task.lastFlightQuanta() + " regions=" + progress.regions()
                            + " nodes=" + progress.nodes() + " localWork=" + progress.optimisticWork()
                            + " unknownFrontiers=" + progress.unknownFrontiers(), step.spent());
                }
                retainRetrySurveys(request, step);
                if (step.spent() > 0) progressRevision++;
                if (step.result().status() == PedestrianRouteResult.Status.PLANNING) {
                    returnedPlanning(request, task, step);
                } else complete(request, task, step.result(), false);
            }
            int slice = HierarchicalPedestrianSearch.MIN_SLICE_WORK;
            // Retention and executor slots bound admission. Coarse algorithm units
            // bound a flight, never replenish on a native tick or deny idle workers.
            int admissions = MAX_PENDING - inFlight.size();
            if (admissions == 0 || !mayContinue.getAsBoolean()) return;
            if (ready.isEmpty() && (deferred.isEmpty() || pending.size() == MAX_PENDING)) return;
            var inventory = admitDeferred(admissions, mayContinue);
            while (!ready.isEmpty() && inFlight.size() < MAX_PENDING && mayContinue.getAsBoolean()) {
                var request = fairness.take(ready, inventory::runnable);
                if (request == null) break;
                var task = pending.get(request);
                var id = traceIds.isEmpty() ? null : traceIds.get(request);
                var worker = id == null ? executor : (java.util.concurrent.Executor) work ->
                        observer.submit(id, () -> executor.execute(work));
                task.submit(worker, slice, this::signalReady, inventory.reserveHeavy(task), () -> !admissionContended);
                inFlight.addLast(task);
            }
        } finally {
            admissionContended = !ready.isEmpty() || hasRunnableDeferred();
            movementBacklogged = fairness.movementBacklogged();
        }
    }
    /** Passive scheduling hint. False does not prove no pending demand: workers,
     * heavy retention or consumer publication may have to free capacity first. */
    public synchronized boolean hasReadyCalculation() {
        return inFlight.stream().anyMatch(PedestrianSearchTask::readyToAdopt)
                || inFlight.size() < MAX_PENDING && (!ready.isEmpty() || hasRunnableDeferred())
                || !awaitingPublication.isEmpty() && (completed.values().stream().anyMatch(value -> value.result().awaitable())
                    || completed.keySet().stream().anyMatch(request -> !retainedDemands.contains(PedestrianDemandKey.of(request)))
                    || awaitingPublication.entrySet().stream().anyMatch(entry -> completed.size() < MAX_RESULTS
                        && retainedSurfaces + entry.getValue().route().size() <= MAX_RETAINED_SURFACES
                        && retainedRegions + entry.getKey().dependencies().revisions().size() <= MAX_RETAINED_REGIONS));
    }
    private void complete(PedestrianRouteRequest request, PedestrianSearchTask search, PedestrianRouteResult result) {
        complete(request, search, result, true);
    }
    private void complete(PedestrianRouteRequest request, PedestrianSearchTask search, PedestrianRouteResult result, boolean admit) {
        earlySurveys.remove(PedestrianDemandKey.of(request));
        var dependency = search.dependencies();
        while (!completed.isEmpty() && (completed.size() >= MAX_RESULTS
                || retainedSurfaces + result.route().size() > MAX_RETAINED_SURFACES
                || retainedRegions + dependency.revisions().size() > MAX_RETAINED_REGIONS)) {
            var reusable = completed.entrySet().stream().filter(entry -> entry.getValue().result().awaitable()
                    || !retainedDemands.contains(PedestrianDemandKey.of(entry.getKey())))
                    .map(Map.Entry::getKey).findFirst();
            if (reusable.isEmpty()) {
                if (awaitingPublication.put(search, result) == null)
                    trace(request, "PUBLICATION_WAIT", result.status().name(), search.workUnits());
                return; // Ready results belong to their waiting consumers, not an evictable cache.
            }
            var oldest = reusable.orElseThrow(); invalidateCompleted(oldest);
        }
        awaitingPublication.remove(search); pending.remove(request);
        if (!traceIds.isEmpty()) trace(request, "RESULT_PUBLISHED", result.status().name() + ":" + result.reason(), search.workUnits());
        forgetAddress(request);
        if (!result.awaitable()) retireRetrySurveys(request);
        completedCount++;
        completedOutcomes.merge(result.status(), 1L, Math::addExact);
        if (request.multipleTargets() && result.status() == PedestrianRouteResult.Status.FOUND) targetSetFound++;
        departurePaths.remember(request, result);
        corridors.remember(request.geometry(), result, dependency);
        completed.put(request, new Completed(result, dependency, search.preparedRead())); retainedSurfaces += result.route().size();
        estimates.remember(request, search.preparedRead());
        completedView = null;
        knowledgeDemandCache = null;
        retainedRegions += dependency.revisions().size();
        if (result.status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) retainKnowledge(search);
        else search.cancel();
        changes.put(request, PedestrianPlanningChange.Kind.RESULT_AVAILABLE);
        if (admit) admitDeferred();
        progressRevision++;
    }
    private void retainKnowledge(PedestrianSearchTask search) {
        var key = PedestrianDemandKey.of(search.request());
        var prior = knowledgeWaits.asMap().remove(key);
        if (prior != null) { knowledgeRegions -= prior.dependencies().revisions().size(); if (prior != search) retireKnowledge(prior, "REPLACED"); }
        int size = search.dependencies().revisions().size();
        if (knowledgeWeight(search) > MAX_KNOWLEDGE_BYTES) { retireKnowledge(search, "OVERSIZED"); return; }
        knowledgeRegions += size; knowledgeRetentions++;
        knowledgeWaits.put(key, search); knowledgeWaits.cleanUp();
    }
    private static int knowledgeWeight(PedestrianSearchTask task) {
        long bytes = task.parkedRetainedBytes() + 96L * task.dependencies().revisions().size();
        // The minimum charge also bounds small-cursor metadata to 128 entries.
        return (int) Math.min(Integer.MAX_VALUE, Math.max(MAX_KNOWLEDGE_BYTES / MAX_SAVED_CURSORS, bytes));
    }
    private void retireKnowledge(PedestrianSearchTask search, String reason) {
        long work = search.workUnits();
        knowledgeRetirements.merge(reason, 1L, Math::addExact);
        knowledgeDiscardedWork = Math.addExact(knowledgeDiscardedWork, work);
        var request = search.request();
        if (recentKnowledgeRetirements.size() == 16) recentKnowledgeRetirements.removeFirst();
        recentKnowledgeRetirements.addLast(Map.of("reason", reason, "workUnits", work,
                "demand", PedestrianDemandKey.of(request).hashCode(), "start", request.start(), "target", request.targets().getFirst()));
        trace(request, "KNOWLEDGE_RETIRED", reason, work);
        search.cancel();
    }
    private ReservationInventory admitDeferred() { return admitDeferred(() -> true); }
    private ReservationInventory admitDeferred(java.util.function.BooleanSupplier mayContinue) {
        return admitDeferred(MAX_PENDING, mayContinue);
    }
    private ReservationInventory admitDeferred(int maximumAdmissions, java.util.function.BooleanSupplier mayContinue) {
        var inventory = refreshReservations();
        // A local probe can finish its bounded phase without a regional permit.
        // It yields its CPU slot immediately, retaining its exact prefix.
        for (var waiting = ready.iterator(); waiting.hasNext();) {
            var request = waiting.next();
            var task = pending.get(request);
            if (task.awaitingHeavyPermit() && !inventory.heavyAvailable(fairness.lane(request))) {
                waiting.remove(); pending.remove(request); suspended.put(request, task);
                trace(request, "ADMISSION_WAIT", "HEAVY_CAPACITY", task.workUnits());
                deferred.put(request, waiting("PLANNING_HEAVY_CAPACITY")); fairness.defer(request);
            }
        }
        // Admission resumes the exact deferred calculation, never broadcasts a free slot to all processes.
        // Also used after invalidation frees capacity, before a new caller can overtake retained waiters.
        int visits = maximumAdmissions;
        while (!deferred.isEmpty() && visits-- > 0 && mayContinue.getAsBoolean()) {
            if (pending.size() == MAX_PENDING && ready.isEmpty()) break;
            var candidates = new java.util.ArrayList<PedestrianRouteRequest>();
            suspended.forEach((request, task) -> {
                if (!task.preparationBlocked() && (!task.awaitingHeavyPermit() || inventory.heavyAvailable(fairness.lane(request)))) candidates.add(request);
            });
            // Retained candidates are bounded. In a lane that can allocate,
            // finding its first unallocated head skips only retained cursors.
            candidates.addAll(fairness.eligibleHeads(request -> !suspended.containsKey(request), inventory::cursorAvailable));
            candidates.addAll(fairness.eligibleProbeHeads(request -> !suspended.containsKey(request), inventory::cursorAvailable));
            preferRetainedGraphs(candidates);
            var admitted = fairness.nextAdmission(pending.keySet(), candidates);
            if (admitted == null) break;
            PedestrianRouteRequest victim = null;
            if (pending.size() == MAX_PENDING) {
                // A protected or in-flight slot in one lane cannot prevent another
                // lane from rotating a returned slice. Candidates of the same lane
                // and reservation kind have exactly the same eligible victims.
                while (admitted != null) {
                    var lane = fairness.lane(admitted);
                    boolean excessProbes = activeProbes(lane) > 1;
                    boolean reclaimProbe = excessProbes && retainedGraph(admitted);
                    var peers = reclaimProbe ? ready.stream().filter(request -> fairness.lane(request) == lane
                            && pending.get(request).initialLocalProbe()).toList() : ready;
                    victim = fairness.yieldFor(admitted, pending.keySet(), peers);
                    if (victim != null) break;
                    candidates.removeIf(request -> fairness.lane(request) == lane
                            && (excessProbes && retainedGraph(request)) == reclaimProbe);
                    admitted = fairness.nextAdmission(pending.keySet(), candidates);
                }
                if (victim == null) break;
            }
            // Resuming a saved graph releases its slot before saving the
            // outgoing one. A new admission instead applies the bounded trim.
            var retained = suspended.remove(admitted);
            if (victim != null) {
                trace(victim, "ADMISSION_WAIT", "SERVICE_YIELD", pending.get(victim).workUnits());
                suspended.put(victim, pending.remove(victim)); ready.remove(victim);
                // Admission is backpressured before allocation. A still-needed
                // calculation is never evicted merely to admit another one.
                deferred.put(victim, waiting("PLANNING_SERVICE_YIELD")); fairness.defer(victim);
            }
            deferred.remove(admitted); fairness.rememberAdmission(admitted); fairness.admit(admitted);
            var incoming = retained == null ? task(admitted) : retained;
            if (retained == null) inventory.add(incoming, fairness.lane(admitted));
            pending.put(admitted, incoming);
            trace(admitted, "ADMITTED", fairness.lane(admitted).name(), incoming.workUnits());
            ready.add(admitted);
            progressRevision++;
        }
        return inventory;
    }
    /** New optional lookahead can wait until physical departures stop queuing. */
    private volatile boolean movementBacklogged;
    public boolean movementBacklogged() { return movementBacklogged; }

    private boolean retainedGraph(PedestrianRouteRequest request) {
        var task = suspended.get(request);
        return task != null && !task.lightweightRetention();
    }

    private long activeProbes(PedestrianPlanningFairness.Lane lane) {
        return pending.entrySet().stream().filter(entry -> fairness.lane(entry.getKey()) == lane
                && entry.getValue().initialLocalProbe()).count();
    }
    private boolean initialLocalProbe(PedestrianRouteRequest request) {
        var task = suspended.get(request);
        return task != null ? task.initialLocalProbe() : request.canProbeLocally() || request.usesCompactTopology();
    }
    /** Give a retained graph a turn when its lane has none active. Once a
     * graph occupies a slot, the lane can also admit a new regional demand
     * through ordinary rotation, including a cheap missing-terrain result. */
    private void preferRetainedGraphs(java.util.List<PedestrianRouteRequest> candidates) {
        var holders = java.util.EnumSet.noneOf(PedestrianPlanningFairness.Lane.class);
        for (var request : candidates) {
            var task = suspended.get(request);
            if (task != null && !task.lightweightRetention()) holders.add(fairness.lane(request));
        }
        if (holders.isEmpty()) return;

        var probes = java.util.EnumSet.noneOf(PedestrianPlanningFairness.Lane.class);
        var activeProbeLanes = java.util.EnumSet.noneOf(PedestrianPlanningFairness.Lane.class);
        var activeGraphLanes = java.util.EnumSet.noneOf(PedestrianPlanningFairness.Lane.class);
        pending.forEach((request, task) -> {
            var lane = fairness.lane(request);
            if (task.initialLocalProbe()) activeProbeLanes.add(lane);
            if (task.holdsHeavyPermit()) activeGraphLanes.add(lane);
        });
        for (var request : candidates)
            if (holders.contains(fairness.lane(request)) && initialLocalProbe(request)) probes.add(fairness.lane(request));

        candidates.removeIf(request -> {
            var lane = fairness.lane(request);
            if (!holders.contains(lane)) return false;
            if (activeGraphLanes.contains(lane) && !initialLocalProbe(request)) return false;
            if (!activeProbeLanes.contains(lane) && probes.contains(lane)) return !initialLocalProbe(request);
            var task = suspended.get(request);
            return task == null || task.lightweightRetention();
        });
    }
    private java.util.Set<PedestrianSearchTask> retainedTasks() {
        var tasks = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<PedestrianSearchTask, Boolean>());
        tasks.addAll(pending.values()); tasks.addAll(suspended.values()); tasks.addAll(inFlight);
        return tasks;
    }
    private ReservationInventory refreshReservations() {
        var inventory = new ReservationInventory();
        for (var entries = reservationLanes.entrySet().iterator(); entries.hasNext();) {
            var entry = entries.next();
            var task = entry.getKey();
            var request = task.request();
            var lane = entry.getValue();
            if (pending.get(request) == task || suspended.get(request) == task) {
                // Live demands may be promoted. A retired worker retains its
                // previous lane until the executor slot actually returns.
                lane = fairness.lane(request);
                entry.setValue(lane);
            } else if (!inFlight.contains(task)) {
                entries.remove();
                continue;
            }
            inventory.add(task, lane);
        }
        return inventory;
    }
    /** One owner-side batch image. Polling has finished before it is built;
     * subsequent admissions and grants update its counts, without rescanning
     * all retained cursors for each candidate or submitted worker. */
    private final class ReservationInventory {
        private final int[] heavyLanes = new int[PedestrianPlanningFairness.Lane.values().length];
        private final int[] cursorLanes = new int[PedestrianPlanningFairness.Lane.values().length];
        private int heavy, cursors;
        void add(PedestrianSearchTask task, PedestrianPlanningFairness.Lane lane) {
            cursorLanes[lane.ordinal()]++; cursors++;
            if (task.holdsHeavyPermit()) { heavyLanes[lane.ordinal()]++; heavy++; }
        }
        private boolean available(PedestrianPlanningFairness.Lane wanted, int maximum, int total, int[] used) {
            int protectedOthers = 0;
            for (var lane : PedestrianPlanningFairness.Lane.values()) if (lane != wanted)
                protectedOthers += Math.max(0, fairness.quota(lane) - used[lane.ordinal()]);
            return maximum - total > protectedOthers;
        }
        boolean heavyAvailable(PedestrianPlanningFairness.Lane lane) { return available(lane, MAX_HEAVY, heavy, heavyLanes); }
        boolean cursorAvailable(PedestrianPlanningFairness.Lane lane) { return available(lane, MAX_SAVED_CURSORS, cursors, cursorLanes); }
        boolean runnable(PedestrianRouteRequest request) {
            // Admission can make several probes ready while a lane has one
            // permit left. Recheck after each grant before spending CPU.
            return !pending.get(request).preparationBlocked()
                    && (!pending.get(request).awaitingHeavyPermit() || heavyAvailable(fairness.lane(request)));
        }
        boolean reserveHeavy(PedestrianSearchTask task) {
            if (task.holdsHeavyPermit()) return true;
            var lane = fairness.lane(task.request());
            if (!heavyAvailable(lane)) return false;
            // A probe uses bounded cell storage unless it can start with a
            // retained itinerary. A cold probe waits until actual promotion.
            if (task.initialLocalProbe() && !task.prepareSharedReuse()) return false;
            heavyLanes[lane.ordinal()]++; heavy++;
            return true;
        }
    }
    private void discardSuspended(PedestrianRouteRequest request) {
        var retained = suspended.remove(request); if (retained != null) retained.cancel();
    }
    @Override public synchronized void discardUnobserved(PedestrianRouteRequest request) {
        var knowledge = knowledgeWaits.asMap().remove(PedestrianDemandKey.of(request));
        if (knowledge != null) { knowledgeRegions -= knowledge.dependencies().revisions().size(); retireKnowledge(knowledge, "NO_PENDING_CONSUMER"); }
        for (var retained : java.util.List.copyOf(calculationAddresses.getOrDefault(PedestrianDemandKey.of(request), java.util.Set.of())))
            discardExact(retained, "NO_PENDING_CONSUMER");
        retireRetrySurveys(request);
    }
    private void discardExact(PedestrianRouteRequest request, String reason) {
        var search = pending.remove(request);
        if (search != null) { awaitingPublication.remove(search); search.cancel(); ready.remove(request); }
        deferred.remove(request); discardSuspended(request);
        if (admittedAt.containsKey(request)) invalidated(request, reason);
    }
    private void retainRetrySurveys(PedestrianRouteRequest request, PedestrianSearchTask.Step step) {
        if (step.surveyRequests().isEmpty()) return;
        retainSurveyRequests(PedestrianDemandKey.of(request), step.surveyRequests());
        trace(request, "RETRY_SURVEY_REQUESTED", "UNCHANGED_MISSING_FACTS", step.surveyRequests().size());
    }

    private void retainSurveyRequests(PedestrianDemandKey key, Set<BlockPosition> requested) {
        if (requested.isEmpty()) return;
        if (retrySurveys.size() == MAX_SAVED_CURSORS && !retrySurveys.containsKey(key))
            retrySurveys.remove(retrySurveys.keySet().iterator().next());
        var missing = new java.util.LinkedHashSet<>(retrySurveys.getOrDefault(key, Set.of()));
        for (var point : requested) {
            if (missing.size() == 512) break;
            missing.add(point);
        }
        retrySurveys.put(key, Set.copyOf(missing));
        knowledgeDemandCache = null;
    }

    private void retainUnobservedSurveys(PedestrianRouteRequest request, PedestrianRouteResult result,
            java.util.function.Predicate<BlockPosition> observed) {
        var key = PedestrianDemandKey.of(request);
        if (!retainedDemands.contains(key)) return;
        // One column can awaken the search without retiring the other
        // already requested observations of the same live continuation.
        var remaining = result.missingGeometry().stream().filter(observed.negate())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        retainSurveyRequests(key, remaining);
    }

    private void retainEarlySurvey(PedestrianRouteRequest request, PedestrianSearchTask task, PedestrianSearchTask.Step step) {
        var key = PedestrianDemandKey.of(request);
        if (!retainedDemands.contains(key) || earlySurveys.containsKey(key) || earlySurveys.size() >= MAX_SAVED_CURSORS) return;
        task.proposeSurvey(step).ifPresent(point -> {
            earlySurveys.put(key, new EarlySurvey(point, task));
            earlySurveysRequested++;
            trace(request, "EARLY_SURVEY_REQUESTED", point.toString(), task.workUnits());
        });
    }
    public synchronized Set<BlockPosition> optionalSurveyDemands() {
        if (earlySurveys.isEmpty()) return Set.of();
        return earlySurveys.values().stream().map(EarlySurvey::point).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public synchronized Map<String, Long> earlySurveyDiagnostic() {
        return Map.of("requested", earlySurveysRequested, "observed", earlySurveysObserved, "pending", (long) earlySurveys.size());
    }
    private void acknowledgeEarlySurveys(java.util.function.Predicate<BlockPosition> observed) {
        earlySurveys.entrySet().removeIf(entry -> {
            var survey = entry.getValue();
            if (!observed.test(survey.point())) return false;
            survey.task().adoptedSurvey();
            earlySurveysObserved++;
            for (var request : calculationAddresses.getOrDefault(entry.getKey(), Set.of())) {
                trace(request, "EARLY_SURVEY_OBSERVED", survey.point().toString(), survey.task().workUnits());
                changes.putIfAbsent(request, PedestrianPlanningChange.Kind.INVALIDATED);
            }
            return true;
        });
    }

    /** Bounded missing facts returned by workers. No active computation is polled. */
    public synchronized java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> knowledgeDemands() {
        if (knowledgeDemandCache != null) return knowledgeDemandCache;
        var positions = new java.util.LinkedHashSet<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        for (var value : completed.values()) positions.addAll(value.result().missingGeometry());
        retrySurveys.values().forEach(positions::addAll);
        knowledgeDemandCache = java.util.Set.copyOf(positions); return knowledgeDemandCache;
    }
    /** Native loading is requested only by live unfinished consumers, not by
     * abandoned speculative results left in the small reusable result cache. */
    public synchronized java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> knowledgeDemands(java.util.Set<PedestrianDemandKey> subscribers) {
        var basis = knowledgeDemands();
        if (subscribedBasis != basis || !knowledgeSubscribers.equals(subscribers)) {
            var positions = new java.util.LinkedHashSet<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
            for (var entry : completed.entrySet()) if (subscribers.contains(PedestrianDemandKey.of(entry.getKey())))
                positions.addAll(entry.getValue().result().missingGeometry());
            retrySurveys.forEach((demand, points) -> { if (subscribers.contains(demand)) positions.addAll(points); });
            subscribedKnowledge = java.util.Set.copyOf(positions); subscribedBasis = basis; knowledgeSubscribers = java.util.Set.copyOf(subscribers);
        }
        return subscribedKnowledge;
    }
    /** Capture the consumers of an admitted native column. A later geometry
     * invalidation may temporarily remove its result while the same wait lives. */
    public synchronized java.util.Set<PedestrianDemandKey> knowledgeConsumers(PedestrianGeometryRevision.Region region,
            java.util.Set<PedestrianDemandKey> subscribers) {
        var result = new java.util.HashSet<PedestrianDemandKey>();
        for (var entry : completed.entrySet()) {
            var key = PedestrianDemandKey.of(entry.getKey());
            if (subscribers.contains(key) && entry.getValue().result().missingGeometry().stream()
                    .anyMatch(p -> p.x() >> 4 == region.x() && p.z() >> 4 == region.z())) result.add(key);
        }
        retrySurveys.forEach((demand, points) -> {
            if (subscribers.contains(demand) && points.stream().anyMatch(p -> PedestrianGeometryRevision.Region.at(p).equals(region)))
                result.add(demand);
        });
        earlySurveys.forEach((demand, survey) -> {
            if (subscribers.contains(demand) && PedestrianGeometryRevision.Region.at(survey.point()).equals(region)) result.add(demand);
        });
        return java.util.Set.copyOf(result);
    }

    private void acknowledgeRetrySurveys(java.util.function.Predicate<BlockPosition> observed) {
        for (var entry : retrySurveys.entrySet()) {
            var points = entry.getValue();
            if (points.stream().noneMatch(observed)) continue;
            entry.setValue(points.stream().filter(observed.negate()).collect(java.util.stream.Collectors.toUnmodifiableSet()));
            // The consumer should readdress its still-pending calculation to
            // the new terrain, even when it has no result to invalidate yet.
            for (var request : calculationAddresses.getOrDefault(entry.getKey(), Set.of()))
                changes.putIfAbsent(request, PedestrianPlanningChange.Kind.INVALIDATED);
            knowledgeDemandCache = null;
        }
        retrySurveys.values().removeIf(Set::isEmpty);
    }
    /** An actual geometry publication addresses dependent waits; a timer is not new knowledge. */
    public synchronized void geometryObserved(java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> positions) {
        acknowledgeRetrySurveys(positions::contains);
        acknowledgeEarlySurveys(positions::contains);
        for (var entry : java.util.List.copyOf(completed.entrySet())) {
            var result = entry.getValue().result();
            if (result.status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY
                    && result.missingGeometry().stream().anyMatch(positions::contains)) {
                retainUnobservedSurveys(entry.getKey(), result, positions::contains);
                invalidateCompleted(entry.getKey());
            }
        }
    }
    /** A native observation can establish an adapter limit without establishing
     * collision or disconnection. Deliver that limit to the original consumer;
     * repeatedly loading the same unsupported block cannot resolve its wait. */
    public synchronized void geometryUnavailable(java.util.Map<BlockPosition,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.Kind> observed) {
        for (var entry : java.util.List.copyOf(completed.entrySet())) {
            var answer = entry.getValue(); var prior = answer.result();
            if (prior.status() != PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) continue;
            var unsupported = prior.missingGeometry().stream().map(observed::get)
                    .filter(java.util.Objects::nonNull).filter(kind -> !kind.retryable())
                    .sorted(java.util.Comparator.comparingInt(kind -> kind.wireTag())).findFirst();
            if (unsupported.isEmpty()) continue;
            var request = entry.getKey();
            var result = new PedestrianRouteResult(PedestrianRouteResult.Status.SAFETY_LIMIT, java.util.List.of(),
                    prior.workUnits(), prior.regions(), "UNSUPPORTED_GEOMETRY/" + unsupported.orElseThrow());
            completed.put(request, new Completed(result, answer.dependencies(),
                    java.util.Optional.of(PedestrianCalculationMemory.Read.regional(request, result, answer.dependencies()))));
            var key = PedestrianDemandKey.of(request);
            var retained = knowledgeWaits.asMap().remove(key);
            if (retained != null) { knowledgeRegions -= retained.dependencies().revisions().size(); retained.cancel(); }
            retrySurveys.remove(key); earlySurveys.remove(key);
            completedView = null; knowledgeDemandCache = null;
            changes.put(request, PedestrianPlanningChange.Kind.RESULT_AVAILABLE);
            trace(request, "RESULT_PUBLISHED", result.reason(), prior.workUnits());
            progressRevision++;
        }
    }

    /** Exact samples and new links into an endpoint component can change a
     * gap. Surveys in disconnected areas keep their independent waits. */
    public synchronized void coverageObserved(java.util.Set<PedestrianGeometryRevision.Region> regions) {
        java.util.function.Predicate<BlockPosition> observed = point -> regions.contains(PedestrianGeometryRevision.Region.at(point));
        acknowledgeRetrySurveys(observed);
        acknowledgeEarlySurveys(observed);
        for (var entry : java.util.List.copyOf(completed.entrySet())) {
            var answer = entry.getValue();
            var result = answer.result();
            var gap = answer.dependencies().coverage();
            if (result.missingGeometry().stream().anyMatch(observed) || gap.isPresent() && regions.stream().anyMatch(gap.orElseThrow()::canAffect)) {
                retainUnobservedSurveys(entry.getKey(), result, observed);
                invalidateCompleted(entry.getKey());
            }
        }
    }
    @Override public synchronized boolean hasCalculation(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                         PedestrianRouteExtent extent) {
        return hasCalculation(PedestrianRouteRequest.of(geometry, start, target, extent));
    }
    @Override public synchronized boolean hasCalculation(PedestrianRouteRequest request) {
        return calculationAddresses.containsKey(PedestrianDemandKey.of(request));
    }
    /** A consumer can withdraw this parked demand without discarding work, a
     * completed answer or terrain requested by an earlier search generation. */
    public synchronized boolean unstartedDeferred(PedestrianDemandKey demand) {
        var addresses = calculationAddresses.getOrDefault(demand, Set.of());
        return !addresses.isEmpty() && !retrySurveys.containsKey(demand) && addresses.stream().allMatch(request -> {
            var task = suspended.get(request);
            return deferred.containsKey(request) && !pending.containsKey(request)
                    && (task == null || task.workUnits() == 0 && task.restarts() == 0);
        });
    }
    /** Diagnostic counter only. Addressed changes, not this global counter, wake continuations. */
    public synchronized long progressRevision() { return progressRevision; }
    private void rememberAddress(PedestrianRouteRequest request, long since) {
        // A refresh can move a live cursor into an address already occupied
        // by a cached answer. Cache eviction must never retire that cursor.
        if (completed.containsKey(request)) removeCompleted(request);
        if (admittedAt.putIfAbsent(request, since) == null)
            calculationAddresses.computeIfAbsent(PedestrianDemandKey.of(request), ignored -> new java.util.LinkedHashSet<>()).add(request);
    }
    private void forgetAddress(PedestrianRouteRequest request) {
        if (!traceIds.isEmpty()) traceIds.remove(request);
        if (admittedAt.remove(request) != null) {
            var key = PedestrianDemandKey.of(request); var addresses = calculationAddresses.get(key);
            addresses.remove(request);
            if (addresses.isEmpty()) calculationAddresses.remove(key);
        }
        fairness.remove(request);
    }
    private void invalidated(PedestrianRouteRequest request, String reason) {
        trace(request, "INVALIDATED", reason, 0);
        forgetAddress(request);
        earlySurveys.remove(PedestrianDemandKey.of(request));
        if (!retainedDemands.contains(PedestrianDemandKey.of(request))) retireRetrySurveys(request);
        changes.put(request, PedestrianPlanningChange.Kind.INVALIDATED);
    }
    private void retireRetrySurveys(PedestrianRouteRequest request) {
        var key = PedestrianDemandKey.of(request);
        if (!calculationAddresses.containsKey(key) && retrySurveys.remove(key) != null) knowledgeDemandCache = null;
    }
    /** A compatible immutable view is neither a result nor a lost dependency.
     * Consumers subscribe by complete demand scope and still revalidate current geometry. */
    private void readdress(PedestrianRouteRequest request, PedestrianRouteRequest replacement) {
        var address = fairness.capture(request);
        forgetAddress(request); fairness.restore(replacement, address);
        if (!request.sameDemand(replacement)) {
            retireRetrySurveys(request);
            changes.put(request, PedestrianPlanningChange.Kind.INVALIDATED);
        }
    }
    private void invalidateCompleted(PedestrianRouteRequest request) {
        removeCompleted(request);
        changes.put(request, PedestrianPlanningChange.Kind.INVALIDATED);
    }
    private void removeCompleted(PedestrianRouteRequest request) {
        knowledgeDemandCache = null;
        completedView = null;
        var removed = completed.remove(request);
        retainedSurfaces -= removed.result().route().size(); retainedRegions -= removed.dependencies().revisions().size();
    }
    private static long publication(PedestrianRouteGeometry geometry) {
        return geometry.regionalRevision().orElseThrow().publicationOrder();
    }
    private static boolean sameScope(PedestrianRouteRequest request, PedestrianRouteGeometry geometry) {
        var previous = request.geometry().regionalRevision();
        if (previous.isEmpty()) return false;
        var next = geometry.regionalRevision().orElseThrow();
        var prior = previous.orElseThrow();
        return prior.scope().equals(next.scope())
                && (next.publicationOrder() < 0 || prior.publicationOrder() <= next.publicationOrder());
    }
    /** No surveying/search here: compare at most the bounded retained regional dependency tokens. */
    private void synchronizeScope(PedestrianRouteGeometry geometry) {
        Object scope = geometry.regionalRevision().orElseThrow().scope();
        if (synchronizedScopes.getIfPresent(scope) == geometry) return;
        for (var request : java.util.List.copyOf(pending.keySet())) if (request.geometry() != geometry && sameScope(request, geometry)) {
            long since = admittedAt.get(request);
            var replacement = request.readdress(geometry);
            if (!request.equals(replacement) && admittedAt.containsKey(replacement)) {
                // The current address already has a cursor (or an admitted
                // wait). Only its owner may publish the shared calculation.
                discardExact(request, "CURRENT_ADDRESS_ALREADY_ACTIVE");
                continue;
            }
            var traceId = traceIds.isEmpty() ? null : traceIds.get(request);
            var search = pending.remove(request); readdress(request, replacement);
            if (search.rebase(replacement)) {
                pending.put(replacement, search);
                if (awaitingPublication.containsKey(search) && !search.finished()) {
                    awaitingPublication.remove(search); ready.add(replacement);
                }
                if (traceId != null) traceIds.put(replacement, traceId);
                // Replacing an immutable view is not a new calculation turn.
                // Preserve round-robin position: rebuilding views every tick
                // must not reset rotation and starve all but its first search.
                var rotation = new java.util.LinkedHashSet<PedestrianRouteRequest>();
                for (var queued : ready) rotation.add(queued.equals(request) ? replacement : queued);
                ready.clear(); ready.addAll(rotation);
                rememberAddress(replacement, since);
            } else {
                if (traceId != null) observer.phase(traceId, "INVALIDATED", "GEOMETRY_CHANGED", search.workUnits());
                scopeSearchInvalidations++;
                if (scopeInvalidations.size() == 8) scopeInvalidations.removeFirst();
                scopeInvalidations.addLast(new ScopeInvalidation(request.start(), request.targets().getFirst(), request.extent(), search.workUnits(),
                        search.stage(), request.geometry().version().hashCode(), geometry.version().hashCode(), search.dependencyChange()));
                invalidated(request, "REGIONAL_DEPENDENCY_CHANGED"); fairness.remove(replacement); search.cancel(); ready.remove(request);
            }
            progressRevision++;
        }
        var rebasedDeferred = new LinkedHashMap<PedestrianRouteRequest, PedestrianRouteResult>();
        for (var entry : java.util.List.copyOf(deferred.entrySet())) {
            var request = entry.getKey();
            if (!deferred.containsKey(request)) continue;
            if (request.geometry() == geometry || !sameScope(request, geometry)) {
                rebasedDeferred.put(request, entry.getValue()); continue;
            }
            long since = admittedAt.get(request);
            var replacement = request.readdress(geometry);
            if (!request.equals(replacement) && admittedAt.containsKey(replacement)) {
                discardExact(request, "CURRENT_ADDRESS_ALREADY_DEFERRED");
                continue;
            }
            var traceId = traceIds.isEmpty() ? null : traceIds.get(request);
            readdress(request, replacement);
            var retained = suspended.remove(request);
            if (retained != null) {
                if (retained.rebase(replacement)) suspended.put(replacement, retained);
                else retained.cancel();
            }
            if (traceId != null) traceIds.put(replacement, traceId);
            rebasedDeferred.put(replacement, entry.getValue()); rememberAddress(replacement, since); progressRevision++;
        }
        // A refreshed view is the same demand, not a new arrival at the end of the queue.
        deferred.clear(); deferred.putAll(rebasedDeferred);
        for (var request : java.util.List.copyOf(completed.keySet())) if (request.geometry() != geometry && sameScope(request, geometry)) {
            var result = completed.get(request);
            removeCompleted(request);
            if (result.dependencies().matches(geometry)) {
                var replacement = request.readdress(geometry);
                // A cached answer and a live demand may converge after the scope
                // cache evicts a view. Only the live cursor owns publication.
                if (!admittedAt.containsKey(replacement) && completed.putIfAbsent(replacement, result) == null) {
                    retainedSurfaces += result.result().route().size();
                    retainedRegions += result.dependencies().revisions().size();
                }
            } else {
                scopeResultInvalidations++;
                changes.put(request, PedestrianPlanningChange.Kind.INVALIDATED);
            }
            progressRevision++;
        }
        synchronizedScopes.put(scope, geometry);
    }
    public synchronized java.util.List<PedestrianPlanningChange> drainChanges() {
        var result = changes.entrySet().stream().map(entry -> new PedestrianPlanningChange(entry.getKey(), entry.getValue())).toList();
        changes.clear(); return result;
    }
    @Override public synchronized java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return peek(geometry, start, target, PedestrianRouteExtent.COMPLETE);
    }
    @Override public synchronized java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                                                PedestrianRouteExtent extent) {
        return peek(PedestrianRouteRequest.of(geometry, start, target, extent));
    }
    @Override public synchronized java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
        if (closed) throw new IllegalStateException("pedestrian planner is closed");
        var geometry = request.geometry();
        if (geometry.regionalRevision().isEmpty() && version != geometry.version()) return java.util.Optional.empty();
        var result = completed.get(request);
        if (result != null) return java.util.Optional.of(result.result());
        var estimated = PedestrianEstimateAtlas.find(estimates.snapshot(), request);
        if (estimated.isPresent()) return java.util.Optional.of(estimated.orElseThrow().result());
        if (!request.multipleTargets()) {
            var reversed = reverseResult(completed.entrySet(), geometry, request.start(), request.target(), request.extent());
            if (reversed.isPresent()) return reversed;
        }
        if (pending.containsKey(request)) return java.util.Optional.of(waiting("PLANNING_QUEUED"));
        var waiting = deferred.get(request);
        if (waiting != null) return java.util.Optional.of(waiting);
        if (geometry.regionalRevision().isPresent()) {
            for (var entry : completed.entrySet()) if (entry.getKey().sameDemand(request)
                    && entry.getValue().dependencies().matches(geometry)) return java.util.Optional.of(entry.getValue().result());
            for (var entry : pending.entrySet()) if (entry.getKey().sameDemand(request)
                    && entry.getValue().compatible(geometry)) return java.util.Optional.of(waiting("PLANNING_QUEUED"));
        }
        return java.util.Optional.empty();
    }
    @Override public synchronized java.util.Optional<PedestrianCalculationMemory.Read> readFact(PedestrianRouteRequest request) {
        var estimated = estimates.find(request); if (estimated.isPresent()) return estimated;
        return completed.values().stream().map(Completed::read).flatMap(java.util.Optional::stream)
                .filter(read -> read.matches(request)).findFirst();
    }
    /** Snapshot publication does not expose or mutate the live calculation queue. */
    @Override public java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
        return regions.knownComponent(geometry, at);
    }
    @Override public synchronized PedestrianRoutePlanner readView() {
        if (completedView != null) return completedView;
        var retained = completed.entrySet().stream().map(SnapshotAnswer::capture).toList();
        var estimatedFacts = estimates.snapshot();
        // Point/extent selection is cheap and exact. Do not compare every retained
        // route's potentially large geometry scope for an unrelated query.
        var readsByQuery = retained.stream().flatMap(entry -> entry.answer().read().stream())
                .collect(java.util.stream.Collectors.groupingBy(PedestrianCalculationMemory.Read::query,
                        java.util.stream.Collectors.toUnmodifiableList()));
        completedView = new PedestrianRoutePlanner() {
            @Override public java.util.Optional<PedestrianDeparturePaths> departurePaths() { return CooperativePedestrianPlanner.this.departurePaths(); }
            @Override public java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
                return regions.knownComponent(geometry, at);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
                return query(geometry, start, target, PedestrianRouteExtent.COMPLETE);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                    PedestrianRouteExtent extent) {
                return query(PedestrianRouteRequest.of(geometry, start, target, extent), PedestrianPlanningService.ORDINARY);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                var retained = peek(request);
                if (retained.isPresent()) return retained.orElseThrow();
                // Immutable advice may prove this bounded case on its worker.
                // Owner queries and passive read-fact delivery never inspect terrain.
                if (PedestrianRoutePlanning.preparing()
                        && io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.hasGrant()) {
                    SurfaceAnchor immediateTarget = request.multipleTargets()
                            ? request.targets().contains(request.start()) ? request.start() : null
                            : request.target();
                    if (immediateTarget != null) {
                        var immediate = immediateRoute(request.geometry(), request.start(), immediateTarget, request.extent());
                        if (immediate != null) { recordImmediate(request.start(), immediateTarget); return immediate; }
                    }
                }
                return waiting("PLANNING_NOT_REQUESTED");
            }
            @Override public java.util.Optional<PedestrianCalculationMemory.Read> readFact(PedestrianRouteRequest request) {
                var estimated = PedestrianEstimateAtlas.find(estimatedFacts, request); if (estimated.isPresent()) return estimated;
                var read = readsByQuery.getOrDefault(PedestrianCalculationMemory.Query.of(request), java.util.List.of()).stream()
                        .filter(value -> value.matches(request)).findFirst();
                if (read.isPresent()) return read;
                return PedestrianRoutePlanner.super.readFact(request);
            }
            @Override public java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry,
                    SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
                return peek(PedestrianRouteRequest.of(geometry, start, target, extent));
            }
            @Override public java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
                var estimated = PedestrianEstimateAtlas.find(estimatedFacts, request);
                if (estimated.isPresent()) return java.util.Optional.of(estimated.orElseThrow().result());
                for (var entry : retained) if (entry.matches(request))
                    return java.util.Optional.of(entry.answer().result());
                if (request.multipleTargets()) return java.util.Optional.empty();
                for (var entry : retained) {
                    var reversed = PedestrianLocalRouteReuse.reverse(entry.reverse(), entry.answer().result(), request.geometry(),
                            request.start(), request.target(), request.extent());
                    if (reversed.isPresent()) return reversed;
                }
                return java.util.Optional.empty();
            }
        };
        return completedView;
    }
    private static java.util.Optional<PedestrianRouteResult> reverseResult(
            java.util.Collection<Map.Entry<PedestrianRouteRequest, Completed>> retained, PedestrianRouteGeometry geometry,
            SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
        for (var entry : retained) {
            var result = PedestrianLocalRouteReuse.reverse(entry.getKey(), entry.getValue().result(), geometry, start, target, extent);
            if (result.isPresent()) return result;
        }
        return java.util.Optional.empty();
    }

    /** The continuation owner supplies live demand. This retains results through
     * actual owner consumption; it neither starts work nor grants route authority. */
    public synchronized void retainDemands(java.util.Collection<PedestrianRouteRequest> requests) {
        if (requests.size() > MAX_DEFERRED_DEMANDS) throw new IllegalArgumentException("retained route demands exceed their metadata bound");
        var keys = new java.util.HashSet<PedestrianDemandKey>();
        requests.forEach(request -> keys.add(PedestrianDemandKey.of(request)));
        retainDemandKeys(keys);
    }
    /** Immutable derived subscription snapshot supplied by the continuation owner. */
    public synchronized void retainDemandKeys(java.util.Set<PedestrianDemandKey> keys) {
        if (keys.size() > MAX_DEFERRED_DEMANDS) throw new IllegalArgumentException("retained demands exceed metadata bound");
        if (retainedDemands.equals(keys)) return;
        retainedDemands = java.util.Set.copyOf(keys);
        earlySurveys.keySet().removeIf(key -> !retainedDemands.contains(key));
        // Consumer delivery may free a protected result slot. Publication waits
        // are parked, so this release is their producer wake, not a tick retry.
        signalReady();
    }
    /** Passive evidence of calculations without an unfinished continuation. */
    public synchronized int unobservedCalculationCount(java.util.Set<PedestrianDemandKey> subscribers) {
        return (int) calculationAddresses.keySet().stream().filter(key -> !subscribers.contains(key)).count();
    }
    public synchronized int awaitingPublicationCount() { return awaitingPublication.size(); }
    public synchronized int retainedResultCount() { return completed.size(); }
    public synchronized int protectedResultCount() {
        return (int) completed.entrySet().stream().filter(entry -> !entry.getValue().result().awaitable()
                && retainedDemands.contains(PedestrianDemandKey.of(entry.getKey()))).count();
    }

    /** Bounded owner-time evidence for a delivery/capacity stall; no route queries. */
    public record CompletedDiagnostic(SurfaceAnchor start, SurfaceAnchor target, String status,
            int regions, boolean protectedDelivery, boolean capturedRead, boolean readMatchesRequest) { }
    public synchronized java.util.List<CompletedDiagnostic> completedDiagnostics() {
        return completed.entrySet().stream().limit(4).map(entry -> new CompletedDiagnostic(entry.getKey().start(),
                diagnosticTarget(entry.getKey(), entry.getValue().result()), entry.getValue().result().status().name(), entry.getValue().dependencies().revisions().size(),
                retainedDemands.contains(PedestrianDemandKey.of(entry.getKey())), entry.getValue().read().isPresent(),
                entry.getValue().read().filter(read -> read.matches(entry.getKey())).isPresent())).toList();
    }

    public enum QueueStage { FIRST_ADMISSION, SUSPENDED, ACTIVE, PUBLICATION }
    public record QueueEntry(PedestrianDemandKey demand, String service, QueueStage stage) { }
    public record QueueSnapshot(java.util.List<QueueEntry> entries, long newDemandQueries, long repeatedDemandQueries,
                                long targetSetQueries, long targetSetPoints, long targetSetFound, Map<String,Object> connectivity) { }
    private java.lang.ref.WeakReference<PedestrianSearchTask> inspectionTask = new java.lang.ref.WeakReference<>(null);
    private Map<String,Object> lastInspection = Map.of();
    private Object inspectionScope;
    private Map<String,Object> inspectRetainedSearch(Object scope, java.util.function.Predicate<PedestrianDemandKey> selected) {
        if (!java.util.Objects.equals(inspectionScope, scope)) {
            inspectionScope = scope; inspectionTask.clear(); lastInspection = Map.of();
        }
        var current = inspectionTask.get();
        if (current != null) {
            var image = current.takeInspection();
            if (!image.isEmpty()) {
                var annotated = new java.util.LinkedHashMap<>(image);
                annotated.put("restarts", current.restarts()); lastInspection = Map.copyOf(annotated);
                current = null;
            } else if (!pending.containsValue(current) && !suspended.containsValue(current)) current = null;
        }
        if (current == null) {
            current = java.util.stream.Stream.concat(pending.entrySet().stream(), suspended.entrySet().stream())
                    .filter(entry -> selected.test(PedestrianDemandKey.of(entry.getKey()))).map(java.util.Map.Entry::getValue)
                    .max(java.util.Comparator.comparingInt(task -> task.progress().regions())).orElse(null);
            inspectionTask = new java.lang.ref.WeakReference<>(current);
            if (current != null) current.requestInspection();
        }
        return lastInspection;
    }

    /** Operator-only request for one bounded worker image. Never locks a search,
     * runs geometry or starts/wakes a calculation on the reader's thread. */
    public synchronized QueueSnapshot queueSnapshot() { return queueSnapshot(null, ignored -> true); }
    public synchronized QueueSnapshot queueSnapshot(Object inspectionScope, java.util.function.Predicate<PedestrianDemandKey> selected) {
        var entries = new java.util.ArrayList<QueueEntry>(pending.size() + deferred.size());
        pending.forEach((request, task) -> entries.add(new QueueEntry(PedestrianDemandKey.of(request), fairness.lane(request).name(),
                awaitingPublication.containsKey(task) ? QueueStage.PUBLICATION : QueueStage.ACTIVE)));
        deferred.keySet().forEach(request -> entries.add(new QueueEntry(PedestrianDemandKey.of(request), fairness.lane(request).name(),
                suspended.containsKey(request) ? QueueStage.SUSPENDED : QueueStage.FIRST_ADMISSION)));
        return new QueueSnapshot(java.util.List.copyOf(entries), newDemandQueries, repeatedDemandQueries,
                targetSetQueries, targetSetPoints, targetSetFound, inspectRetainedSearch(inspectionScope, selected));
    }

    private static SurfaceAnchor diagnosticTarget(PedestrianRouteRequest request, PedestrianRouteResult result) {
        return result.status() == PedestrianRouteResult.Status.FOUND ? result.route().getLast() : request.targets().getFirst();
    }

    public synchronized int pendingCount() { return pending.size(); }
    public synchronized int inFlightCount() { return inFlight.size(); }
    public synchronized int deferredCount() { return deferred.size(); }
    public record ServiceDiagnostic(String service, long active, long waiting, long oldestWaitTurns) { }
    public synchronized java.util.List<ServiceDiagnostic> serviceDiagnostics() {
        return java.util.Arrays.stream(PedestrianPlanningFairness.Lane.values()).map(lane -> new ServiceDiagnostic(lane.name(),
                pending.keySet().stream().filter(request -> fairness.lane(request) == lane).count(),
                deferred.keySet().stream().filter(request -> fairness.lane(request) == lane).count(),
                admittedAt.entrySet().stream().filter(entry -> fairness.lane(entry.getKey()) == lane)
                        .mapToLong(entry -> turns - entry.getValue()).max().orElse(0L))).toList();
    }
    public synchronized int suspendedCount() { return suspended.size(); }
    /** Returned algorithm work in capacity-evicted cursors, not CPU time or
     * necessarily lost work: their shared region caches may still be reused. */
    public synchronized Map<String, Long> searchRetentionDiagnostic() {
        refreshReservations();
        var tasks = retainedTasks();
        return Map.ofEntries(Map.entry("suspended", (long) suspended.size()),
                Map.entry("heavy", tasks.stream().filter(value -> !value.lightweightRetention()).count()),
                Map.entry("reservedHeavy", tasks.stream().filter(PedestrianSearchTask::holdsHeavyPermit).count()),
                Map.entry("promotionWaiting", tasks.stream().filter(PedestrianSearchTask::awaitingHeavyPermit).count()),
                Map.entry("cursors", (long) tasks.size()), Map.entry("maximumCursors", (long) MAX_SAVED_CURSORS),
                Map.entry("maximumHeavy", (long) MAX_HEAVY), Map.entry("evictions", searchEvictions),
                Map.entry("knowledgeWaits", knowledgeWaits.size()), Map.entry("knowledgeRegions", (long) knowledgeRegions),
                Map.entry("knowledgeEstimatedBytes", knowledgeWaits.asMap().values().stream().mapToLong(CooperativePedestrianPlanner::knowledgeWeight).sum()),
                Map.entry("maximumKnowledgeBytes", (long) MAX_KNOWLEDGE_BYTES),
                Map.entry("knowledgeRetentions", knowledgeRetentions), Map.entry("knowledgeResumptions", knowledgeResumptions),
                Map.entry("knowledgeDiscardedWorkUnits", knowledgeDiscardedWork),
                Map.entry("evictedSearchWorkUnits", evictedSearchWorkUnits));
    }
    public synchronized Map<String, Object> knowledgeRetentionDiagnostic() {
        return Map.of("retirements", Map.copyOf(knowledgeRetirements), "recent", java.util.List.copyOf(recentKnowledgeRetirements));
    }
    /** Host planning turns, not canonical ticks or a product timeout. */
    public synchronized long oldestWaitTurns() {
        return admittedAt.values().stream().mapToLong(since -> turns - since).max().orElse(0L);
    }
    public record WaitingDiagnostic(SurfaceAnchor start, SurfaceAnchor target, boolean deferred,
                                    long waitTurns, long searchWorkUnits, PedestrianRouteExtent extent, String stage, long restarts, Map<String, Object> dependencyChange,
                                    PedestrianSearchCursor.Progress progress) { }
    public record KnowledgeDiagnostic(SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteResult result) { }
    public synchronized java.util.List<KnowledgeDiagnostic> knowledgeDiagnostics(int maximum) {
        if (maximum < 0 || maximum > MAX_RESULTS) throw new IllegalArgumentException("unbounded knowledge diagnostics");
        return completed.entrySet().stream().filter(entry -> entry.getValue().result().status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY)
                .limit(maximum).map(entry -> new KnowledgeDiagnostic(entry.getKey().start(), entry.getKey().targets().getFirst(), entry.getValue().result())).toList();
    }
    /** Read-only bounded oldest-first view. It cannot advance, rebase, admit or wake anything. */
    public synchronized java.util.List<WaitingDiagnostic> waitingDiagnostics(int maximum) {
        if (maximum < 0 || maximum > MAX_PENDING + MAX_RESULTS)
            throw new IllegalArgumentException("waiting diagnostic limit exceeds the bounded queue");
        return admittedAt.entrySet().stream().sorted(Map.Entry.comparingByValue()).limit(maximum)
                .map(entry -> waitingDiagnostic(entry.getKey())).toList();
    }
    /** The bounded active window, independent of how many older demands await capacity. */
    public synchronized java.util.List<WaitingDiagnostic> activeDiagnostics() {
        return pending.keySet().stream().map(this::waitingDiagnostic).toList();
    }
    /** Resolve a subscriber's old immutable view to its retained calculation.
     * A missing exact-view cache entry does not mean that its current same-demand
     * search disappeared. This lookup never rebases, admits or advances it. */
    public synchronized java.util.List<WaitingDiagnostic> demandDiagnostics(PedestrianRouteRequest request) {
        return calculationAddresses.getOrDefault(PedestrianDemandKey.of(request), java.util.Set.of()).stream()
                .filter(admittedAt::containsKey).limit(4).map(this::waitingDiagnostic).toList();
    }
    private WaitingDiagnostic waitingDiagnostic(PedestrianRouteRequest request) {
        var search = pending.get(request);
        boolean deferred = search == null;
        if (search == null) search = suspended.get(request);
        return new WaitingDiagnostic(request.start(), request.targets().getFirst(), deferred,
                turns - admittedAt.get(request), search == null ? 0L : search.workUnits(), request.extent(),
                search == null ? "CAPACITY_WAIT" : deferred ? "SUSPENDED:" + search.stage() : search.stage(), search == null ? 0 : search.restarts(), search == null ? Map.of() : search.dependencyChange(),
                search == null ? null : search.progress());
    }
    public synchronized long scopeSearchInvalidations() { return scopeSearchInvalidations; }
    public synchronized long scopeResultInvalidations() { return scopeResultInvalidations; }
    public synchronized java.util.List<ScopeInvalidation> scopeInvalidations() { return java.util.List.copyOf(scopeInvalidations); }
    public synchronized long completedCount() { return completedCount; }
    /** Fixed-size counters only; reading cannot run or retain another calculation. */
    public synchronized Map<PedestrianRouteResult.Status, Long> completedOutcomes() { return Map.copyOf(completedOutcomes); }
    public synchronized Map<String, Long> regionRetentionDiagnostic() { return regions.retentionDiagnostic(); }
    public synchronized long workUnits() { return workUnits; }
    public synchronized long corridorCandidates() { return corridors.hits(); }
    public synchronized Map<String, Long> estimateAtlasDiagnostic() { return estimates.diagnostic(); }
    public synchronized Map<String, Long> goalFieldDiagnostic() {
        var result = new java.util.LinkedHashMap<>(regions.goalFieldDiagnostic());
        result.putAll(PedestrianPlaceSearch.diagnostic());
        result.putAll(PedestrianPlaceConnections.diagnostic());
        var nativeFacts = NativePedestrianLocalSearch.diagnostic();
        result.put("nativeExportNanos", nativeFacts.exportNanos());
        result.put("nativeExportBytes", nativeFacts.exportBytes());
        result.put("nativeExports", nativeFacts.exports());
        result.put("nativeSectionHits", nativeFacts.hits());
        result.put("nativeComputeNanos", nativeFacts.nativeNanos());
        result.putAll(NativePedestrianGeometryFeed.diagnostic());
        return Map.copyOf(result);
    }
    public synchronized PedestrianRegionCacheDiagnostic regionCacheDiagnostic() { return regions.diagnostic(); }
    /** Observational counters include real query calls, not read-fact validation. */
    public Map<String, Long> immediateDiagnostics() {
        return Map.of("edges", immediateEdges.sum(), "locations", immediateLocations.sum());
    }
    private void recordImmediate(SurfaceAnchor start, SurfaceAnchor target) {
        if (start.equals(target)) immediateLocations.increment(); else immediateEdges.increment();
    }

    private static PedestrianRouteResult immediateRoute(PedestrianRouteGeometry geometry, SurfaceAnchor start,
            SurfaceAnchor target, PedestrianRouteExtent extent) {
        boolean same = start.equals(target);
        if (extent.estimateOnly() || extent.maximumSurfaces() < (same ? 1 : 2)
                || !same && (start.y() != target.y() || !PedestrianEdge.adjacent(start, target))) return null;
        for (var point : same ? java.util.List.of(start) : java.util.List.of(start, target))
            if (!geometry.bounds().contains(point.support()) || !geometry.knowsSupport(point)
                    || !geometry.clearanceKnown(point) || geometry.supportExcluded(point) || geometry.blocked(point)) return null;
        if (!same && (!geometry.canTraverse(start, target) || geometry.traversalCost(start, target) != 1)) return null;
        return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND,
                same ? java.util.List.of(start) : java.util.List.of(start, target), 1, 0, "KNOWN_IMMEDIATE_ROUTE");
    }

    private static PedestrianRouteResult waiting(String reason) {
        return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, java.util.List.of(), 0L, 0, reason);
    }
    @Override public synchronized void close() {
        knowledgeWaits.asMap().values().forEach(PedestrianSearchTask::cancel); knowledgeWaits.invalidateAll(); knowledgeRegions = 0;
        closed = true; readiness = () -> { }; pending.values().forEach(PedestrianSearchTask::cancel);
        inFlight.forEach(PedestrianSearchTask::cancel);
        suspended.values().forEach(PedestrianSearchTask::cancel); suspended.clear(); fairness.clear();
        pending.clear(); inFlight.clear(); reservationLanes.clear(); ready.clear(); completed.clear(); deferred.clear(); admittedAt.clear(); calculationAddresses.clear(); traceIds.clear(); changes.clear();
        completedView = null;
        awaitingPublication.clear(); retainedDemands = java.util.Set.of();
        regions.clear(); corridors.clear(); itineraries.clear(); estimates.clear(); retainedSurfaces = 0; retainedRegions = 0;
        synchronizedScopes.invalidateAll();
        retrySurveys.clear(); earlySurveys.clear();
        knowledgeDemandCache = null;
    }
}
