package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianGround;

import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Existing cooperative route planner hosted directly by the resident world.
 * Retains native waits only; no legacy schedules, canonical revision or recovery barrier. */
final class FrontierV3ResidentNavigation {
    private static FrontierV3ResidentEnvironment owner;
    private static CooperativePedestrianPlanner planner;
    private static ThreadPoolExecutor workers;
    private static AutoCloseable binding;
    private static Runnable ready;
    private static FrontierV3PreparationPump calculationPump;
    private static long tick = Long.MIN_VALUE, remainingNanos;
    private static final AtomicBoolean calculationReady = new AtomicBoolean();
    private static final PedestrianPreparationWaitIndex waits = new PedestrianPreparationWaitIndex();
    private static Map<PedestrianDemandKey, io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner> schedulingOwners = Map.of();
    private static final Map<PedestrianPreparationWaitIndex.Key, Runnable> wakes = new HashMap<>();
    private record ShortcutSurvey(PedestrianDemandKey demand, BlockPosition point, long expiresAt) { }
    private static final Map<PedestrianPreparationWaitIndex.Key, ShortcutSurvey> shortcutSurveys = new LinkedHashMap<>();
    private static long shortcutSurveysRequested, shortcutSurveysConfirmed, shortcutsAdopted;
    private FrontierV3ResidentNavigation() { }
    static synchronized void start(FrontierV3ResidentEnvironment environment, Runnable signal) {
        if (owner != null) throw new IllegalStateException("resident navigation already has an owner");
        int parallelism = PaleMirrorServerConfig.NAVIGATION_WORKERS.get();
        workers = new ThreadPoolExecutor(parallelism, parallelism, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(8),
                Thread.ofPlatform().daemon(true).name("pm-v3-navigation-", 0).factory(), new ThreadPoolExecutor.AbortPolicy());
        var traced = FrontierV3DelayTrace.executor(workers, "NAVIGATION_SLICE", environment.geometry().bootstrap().worldId().value());
        // Queue residence does not consume the CPU grant. Bind the existing
        // cooperative budget only when this exact immutable slice starts.
        java.util.concurrent.Executor sliced = action -> traced.execute(() -> {
            long began = FrontierV3CpuTime.read();
            try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() ->
                    FrontierV3CpuTime.read() - began < io.farfrontier.palemirror.frontier.v3.kernel.CpuServiceScheduler.Service.ORDINARY.sliceNanos())) {
                action.run();
            }
        });
        var traceWorld = environment.geometry().bootstrap().worldId().value();
        planner = new CooperativePedestrianPlanner(sliced, routeObserver(traceWorld),
                new PedestrianGeographicSurface() {
                    public Optional<Column> sample(int x,int z) {
                        return environment.geographicTravel().flatMap(travel -> travel.navigationSurface(x,z));
                    }
                    public Optional<CorridorCursor> corridor(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor from,
                            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets) {
                        return environment.geographicTravel().map(travel -> travel.navigationCorridor(from,targets));
                    }
                });
        binding = PedestrianRoutePlanning.bind(planner); owner = environment; ready = Objects.requireNonNull(signal);
        var captured = planner;
        var coordinator = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.NAVIGATION,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("navigation:admission"));
        calculationPump = new FrontierV3PreparationPump(
                portion -> environment.prepareOwnerSlices(coordinator, ScheduledExecutionUrgency.ORDINARY, portion),
                () -> {
                    var budget = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(64);
                    synchronized (captured) {
                        long before = captured.progressRevision();
                        captured.advanceReady(budget::tryAcquire);
                        return captured.progressRevision() != before && captured.hasReadyCalculation();
                    }
                }, () -> { calculationReady.set(true); signal.run(); });
        planner.onReady(calculationPump::signal);
    }
    static CooperativePedestrianPlanner.Observer routeObserver(String traceWorld) {
        return new CooperativePedestrianPlanner.Observer() {
            @Override public boolean active() { return FrontierV3DelayTrace.pointsEnabled(); }
            @Override public long request(PedestrianRouteRequest request, boolean newDemand) {
                return FrontierV3DelayTrace.route(traceWorld, newDemand,
                        request.start() + " → " + request.targets() + " / " + request.extent()
                                + " profile=" + request.geometry().regionalRevision().flatMap(value -> value.bodyProfile())
                                        .map(Object::toString).orElse("undeclared")
                                + " demand=" + PedestrianDemandKey.of(request).hashCode() + " view=" + request.version().hashCode());
            }
            @Override public void linked(long id) { FrontierV3DelayTrace.dependency(id, "DEPENDS_ON_ROUTE", ""); }
            @Override public void phase(long id, String phase, String detail, long value) {
                FrontierV3DelayTrace.routePhase(traceWorld, id, phase, detail, value);
            }
            @Override public void submit(long id, Runnable submission) { FrontierV3DelayTrace.underRoute(id, submission); }
        };
    }
    static synchronized void beginTurn(FrontierV3ResidentEnvironment environment, long nativeTick) {
        require(environment);
        if (tick == nativeTick) return;
        int parallelism = PaleMirrorServerConfig.NAVIGATION_WORKERS.get();
        if (parallelism != workers.getCorePoolSize()) resizeWorkers(parallelism);
        tick = nativeTick;
        shortcutSurveys.values().removeIf(value -> value.expiresAt() <= nativeTick);
        remainingNanos = (long) (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D);
        calculationReady.set(true);
        calculationPump.checkFailure(); calculationPump.retry();
    }
    /** Resizing preserves submitted work, readiness callbacks, and the queue bound. */
    private static void resizeWorkers(int parallelism) {
        if (parallelism > workers.getMaximumPoolSize()) workers.setMaximumPoolSize(parallelism);
        workers.setCorePoolSize(parallelism);
        if (parallelism < workers.getMaximumPoolSize()) workers.setMaximumPoolSize(parallelism);
    }
    static synchronized void resume(FrontierV3ResidentEnvironment environment) {
        require(environment);
        calculationPump.checkFailure(); calculationPump.retry();
        if (remainingNanos <= 0 || !calculationReady.compareAndSet(true, false)) return;
        long started = System.nanoTime();
        try {
            refreshSubscriptions();
            notifyReady(waits.changed(planner.drainChanges(), planner::readFact));
            refreshSubscriptions();
        } finally { remainingNanos = Math.max(0L, remainingNanos - (System.nanoTime() - started)); }
    }
    static synchronized boolean deferLookahead() { return planner != null && planner.movementBacklogged(); }
    static synchronized boolean available() { return owner != null; }
    /** Workers see an immutable scheduling image, never the native wait index
     * or a callback acquiring the ResidentNavigation monitor under planner lock. */
    private static void refreshSubscriptions() {
        var snapshot = waits.pendingOwners();
        if (snapshot == schedulingOwners) return;
        schedulingOwners = snapshot;
        var retained = waits.retainedKeys();
        planner.demandOwners(snapshot::get); planner.retainDemandKeys(retained);
    }
    static PedestrianPreparationWaitIndex.Key movementKey(io.farfrontier.palemirror.frontier.v3.api.WorldId world,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId actuation, MovementOrder order) {
        if (!order.actorId().equals(actuation.body().actorId())) throw new IllegalArgumentException("movement wait addresses another body");
        var identity = world.value() + "\0" + actuation + "\0" + order;
        return new PedestrianPreparationWaitIndex.Key(
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                    io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.BODY, actuation.body().actorId()),
                new io.farfrontier.palemirror.frontier.v3.api.CommandId("executor:hot-route/" + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }
    /** Reuse acknowledged delivery before consulting the mutable shared result cache. */
    static synchronized <T> T movementRead(PedestrianPreparationWaitIndex.Key key, java.util.function.Supplier<T> query) {
        var step = PedestrianRoutePlanning.forMovementExecution(() ->
                PedestrianRoutePlanning.prepareReplay(PedestrianRoutePlanning.readView(), waits.reads(key), query));
        awaitNative(key, step, ready);
        return step.observation().result();
    }
    static synchronized <T> Optional<CompletableFuture<PedestrianRoutePlanning.Prepared<T>>> prepareRouteRead(
            PedestrianPreparationWaitIndex.Key key, ScheduledExecutionUrgency urgency, java.util.function.Supplier<T> query) {
        if (owner == null) return Optional.empty();
        var view = PedestrianRoutePlanning.readView();
        var reads = waits.reads(key);
        return owner.prepareOwnerSlices(key.owner(), urgency, () -> Optional.of(PedestrianRoutePlanning.prepareReplay(view, reads, query)));
    }
    static synchronized <T> Optional<CompletableFuture<PedestrianRoutePlanning.Prepared<T>>> prepareAssignedRouteRead(
            ScheduledExecutionOwner settlement, PedestrianPreparationWaitIndex.Key key, ScheduledExecutionUrgency urgency,
            java.util.function.Supplier<T> query) {
        if (owner == null) return Optional.empty();
        var view = PedestrianRoutePlanning.readView();
        var reads = waits.reads(key);
        return owner.prepareAssignedSlices(settlement, key.command(), urgency,
                () -> Optional.of(PedestrianRoutePlanning.prepareReplay(view, reads, query)));
    }
    static synchronized void prioritizePreparation(CompletableFuture<?> future, ScheduledExecutionUrgency urgency) {
        if (owner != null) owner.prioritizePreparation(future, urgency);
    }
    static synchronized Optional<CompletableFuture<PedestrianShortcutSearch.Outcome>> prepareShortcut(
            PedestrianPreparationWaitIndex.Key key, PedestrianShortcutSearch search) {
        return owner == null ? Optional.empty()
                : owner.prepareOwnerSlices(key.owner(), ScheduledExecutionUrgency.BACKGROUND, search::advance);
    }
    static synchronized boolean requestShortcutSurvey(PedestrianPreparationWaitIndex.Key key, PedestrianDemandKey demand,
                                                       BlockPosition point, long expiresAt) {
        if (owner == null || shortcutSurveys.size() >= 16) return false;
        shortcutSurveys.put(key, new ShortcutSurvey(demand, point, expiresAt));
        shortcutSurveysRequested++;
        return true;
    }
    static synchronized boolean shortcutSurveyPending(PedestrianPreparationWaitIndex.Key key) {
        return shortcutSurveys.containsKey(key);
    }
    static synchronized void releaseShortcutSurvey(PedestrianPreparationWaitIndex.Key key) {
        shortcutSurveys.remove(key);
    }
    static synchronized void shortcutAdopted() { shortcutsAdopted++; }
    static synchronized PedestrianCalculationMemory nativeReads(PedestrianPreparationWaitIndex.Key key) { return waits.reads(key); }
    static synchronized boolean nativeReady(PedestrianPreparationWaitIndex.Key key) { return waits.ready(key); }
    static synchronized boolean nativeReady(io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerNavigationDependency dependency) {
        return waits.ready(dependency.consumer()) && waits.requests(dependency.consumer()).equals(dependency.requests());
    }
    /** Exact passive dependency evidence, requested only by an enabled activity capture. */
    static Map<String, Object> diagnostic(PedestrianPreparationWaitIndex.Key key) {
        return diagnostic(key, 8);
    }
    static synchronized Map<String, Object> diagnostic(PedestrianPreparationWaitIndex.Key key, int sampleLimit) {
        if (planner == null) return Map.of("registered", false);
        var reads = waits.reads(key); var dependencies = new ArrayList<Map<String, Object>>();
        var requests = waits.requests(key);
        for (var request : requests.stream().limit(sampleLimit).toList()) {
            var live = planner.peek(request);
            dependencies.add(Map.ofEntries(Map.entry("start", request.start().toString()), Map.entry("target", request.targets().getFirst().toString()),
                    Map.entry("targetCount", request.targets().size()), Map.entry("extent", request.extent().toString()), Map.entry("version", request.version().hashCode()),
                    Map.entry("demand", PedestrianDemandKey.of(request).hashCode()),
                    Map.entry("readDelivered", reads.holdsReadFor(request)),
                    Map.entry("readCurrent", reads.completedReads().stream().anyMatch(read -> read.matches(request))),
                    Map.entry("liveStatus", live.map(value -> value.status().name()).orElse("ABSENT")),
                    Map.entry("calculation", planner.demandDiagnostics(request)),
                    Map.entry("liveReason", live.map(PedestrianRouteResult::reason).orElse(""))));
        }
        return Map.of("key", key.command().value(), "registered", waits.contains(key), "ready", waits.ready(key),
                "retainedReads", reads.completedReads().size(), "dependencyCount", requests.size(), "dependencies", List.copyOf(dependencies));
    }
    /** A cursor's completed phase is a publication even without a final result or new route wait. */
    static <T> Optional<PedestrianRoutePlanning.Prepared<Optional<T>>> captureStep(PedestrianRoutePlanner view, PedestrianCalculationMemory reads,
            java.util.function.Supplier<Optional<T>> slice) {
        return captureStep(view, reads, slice, () -> false);
    }
    /** A retained external continuation must leave the CPU lane even when it
     * has no native route dependency or completed value to publish yet. */
    static <T> Optional<PedestrianRoutePlanning.Prepared<Optional<T>>> captureStep(PedestrianRoutePlanner view, PedestrianCalculationMemory reads,
            java.util.function.Supplier<Optional<T>> slice, java.util.function.BooleanSupplier externalContinuation) {
        var step = PedestrianRoutePlanning.prepareCursor(view, reads, slice);
        return externalContinuation.getAsBoolean() ? Optional.of(step) : PedestrianRoutePlanning.completedStep(step);
    }
    /** Adopt an advanced CPU cursor's facts without manufacturing an external wait. */
    static synchronized void retainNativeReads(PedestrianPreparationWaitIndex.Key key, PedestrianRoutePlanning.Prepared<?> step) {
        wakes.remove(key); waits.retain(key, step).forEach(planner::discardUnobserved);
        refreshSubscriptions();
    }
    /** Returns whether this continuation actually awaits external route evidence. */
    static synchronized boolean awaitNative(PedestrianPreparationWaitIndex.Key key, PedestrianRoutePlanning.Prepared<?> step, Runnable wake) {
        Objects.requireNonNull(wake);
        if (step.observation().requests().isEmpty()) {
            retainNativeReads(key, step);
            wake.run();
            return false;
        }
        try (var operation = FrontierV3DelayTrace.waitingOperation(key.owner(), key.command().value(), tick)) {
            var trace = FrontierV3DelayTrace.task("ROUTE_WAIT", owner.geometry().bootstrap().worldId().value(), key.owner());
            trace.mark("DEPENDENCIES_DECLARED", key.command().value(), step.observation().requests().size());
            if (step.observation().awaitsDependency()) trace.mark("CONTINUATION_PARKED");
            Runnable signal = wake;
            if (trace.id != 0) {
                var delivered = new AtomicBoolean();
                signal = () -> {
                    if (delivered.compareAndSet(false, true)) trace.mark("DEPENDENCY_READY");
                    wake.run();
                };
            }
            wakes.put(key, signal); waits.retain(key, step).forEach(planner::discardUnobserved);
            trace.run(() -> notifyReady(waits.changed(step.acquire(waits.reads(key)), PedestrianRoutePlanning::readFact)));
            if (!waits.ready(key) && !step.observation().awaitsDependency()) wake.run();
            refreshSubscriptions(); calculationPump.signal(); calculationReady.set(true); ready.run();
            return step.observation().awaitsDependency();
        }
    }
    private static void notifyReady(Set<PedestrianPreparationWaitIndex.Key> keys) {
        for (var key : keys) {
            var wake = wakes.remove(key);
            if (wake != null) wake.run();
        }
    }
    static synchronized void releaseNative(PedestrianPreparationWaitIndex.Key key) {
        wakes.remove(key); var requests = waits.remove(key);
        if (owner == null) return;
        var retained = waits.retainedKeys();
        for (var request : requests) if (!retained.contains(PedestrianDemandKey.of(request))) planner.discardUnobserved(request);
        refreshSubscriptions(); calculationPump.signal();
    }
    static synchronized Map<String, Object> queueDiagnostic() {
        return planner == null ? Map.of("ready", false) : FrontierV3NavigationQueueDiagnostic.snapshot(planner.queueSnapshot(), waits);
    }
    static synchronized Map<String, Object> queueDiagnostic(io.farfrontier.palemirror.frontier.v3.api.SubjectId home) {
        return planner == null ? Map.of("ready", false) : FrontierV3NavigationQueueDiagnostic.snapshot(
                planner.queueSnapshot(home, demand -> waits.pendingConsumers(demand).stream()
                        .anyMatch(consumer -> consumer.owner().subject().equals(home))), waits);
    }

    /** Bounded read-only queue evidence; no query, preparation or wake. */
    static synchronized Map<String, Object> diagnostic() {
        if (planner == null) return Map.of("ready", false);
        return Map.ofEntries(Map.entry("ready", true), Map.entry("tick", tick), Map.entry("workUnits", planner.workUnits()),
                Map.entry("ownerNanosRemaining", remainingNanos), Map.entry("calculationPump", calculationPump.diagnostic()),
                Map.entry("immediateRoutes", planner.immediateDiagnostics()),
                Map.entry("pending", planner.pendingCount()), Map.entry("inFlight", planner.inFlightCount()), Map.entry("deferred", planner.deferredCount()),
                Map.entry("workerLimit", workers.getCorePoolSize()), Map.entry("workerThreads", workers.getPoolSize()),
                Map.entry("subscribedDemands", waits.retainedKeys().size()), Map.entry("unobservedCalculations", planner.unobservedCalculationCount(waits.retainedKeys())),
                Map.entry("awaitingPublication", planner.awaitingPublicationCount()), Map.entry("retainedResults", planner.retainedResultCount()),
                Map.entry("regionCache", planner.regionCacheDiagnostic()), Map.entry("searchRetention", planner.searchRetentionDiagnostic()),
                Map.entry("knowledgeRetention", planner.knowledgeRetentionDiagnostic()),
                Map.entry("geometryProjections", KnownPedestrianGround.projectionCacheDiagnostic()),
                Map.entry("goalFields", planner.goalFieldDiagnostic()),
                Map.entry("earlySurveys", planner.earlySurveyDiagnostic()),
                Map.entry("shortcuts", Map.of("surveysRequested", shortcutSurveysRequested,
                        "surveysConfirmed", shortcutSurveysConfirmed, "adopted", shortcutsAdopted, "waiting", shortcutSurveys.size())),
                Map.entry("protectedResults", planner.protectedResultCount()), Map.entry("completed", planner.completedCount()),
                Map.entry("outcomes", planner.completedOutcomes()), Map.entry("services", planner.serviceDiagnostics()), Map.entry("active", planner.activeDiagnostics()),
                Map.entry("unknownGeometry", planner.knowledgeDiagnostics(8).stream().map(value -> Map.of(
                        "start", value.start(), "target", value.target(), "reason", value.result().reason(),
                        "missingCount", value.result().missingGeometry().size(),
                        "missingSample", value.result().missingGeometry().stream().limit(8).toList())).toList()),
                Map.entry("waiting", planner.waitingDiagnostics(16)), Map.entry("searchInvalidations", planner.scopeSearchInvalidations()),
                Map.entry("resultInvalidations", planner.scopeResultInvalidations()), Map.entry("recentInvalidations", planner.scopeInvalidations()));
    }
    static synchronized Set<BlockPosition> knowledgeDemands(FrontierV3ResidentEnvironment environment) { require(environment); return planner.knowledgeDemands(waits.retainedKeys()); }
    static synchronized Set<BlockPosition> optionalKnowledgeDemands(FrontierV3ResidentEnvironment environment) {
        require(environment);
        var points = new LinkedHashSet<>(planner.optionalSurveyDemands());
        shortcutSurveys.values().forEach(value -> points.add(value.point()));
        return points;
    }
    static synchronized Set<PedestrianDemandKey> knowledgeConsumers(FrontierV3ResidentEnvironment environment,
            PedestrianGeometryRevision.Region region) {
        require(environment);
        var required = planner.knowledgeConsumers(region, waits.retainedKeys());
        if (shortcutSurveys.isEmpty()) return required;
        var consumers = new HashSet<>(required);
        for (var survey : shortcutSurveys.values())
            if (survey.point().x() >> 4 == region.x() && survey.point().z() >> 4 == region.z()) consumers.add(survey.demand());
        return consumers;
    }
    static synchronized Set<PedestrianDemandKey> liveKnowledgeConsumers(FrontierV3ResidentEnvironment environment) {
        require(environment);
        if (shortcutSurveys.isEmpty()) return waits.retainedKeys();
        var live = new HashSet<>(waits.retainedKeys());
        shortcutSurveys.values().forEach(value -> live.add(value.demand()));
        return live;
    }
    static synchronized void coverageObserved(FrontierV3ResidentEnvironment environment, Set<PedestrianGeometryRevision.Region> regions) {
        require(environment); planner.coverageObserved(regions); calculationPump.signal(); calculationReady.set(true); ready.run();
    }
    static synchronized void geometryObserved(FrontierV3ResidentEnvironment environment, Set<BlockPosition> positions) {
        require(environment);
        planner.geometryObserved(positions); calculationPump.signal(); calculationReady.set(true); ready.run();
    }
    static synchronized void geometryUnavailable(FrontierV3ResidentEnvironment environment,
            Map<BlockPosition, io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.Kind> observations) {
        require(environment);
        planner.geometryUnavailable(observations); calculationPump.signal(); calculationReady.set(true); ready.run();
    }
    static synchronized void shortcutGeometryObserved(Set<BlockPosition> positions) {
        int pending = shortcutSurveys.size();
        shortcutSurveys.values().removeIf(value -> positions.contains(value.point()));
        shortcutSurveysConfirmed += pending - shortcutSurveys.size();
    }
    private static void require(FrontierV3ResidentEnvironment environment) {
        if (owner != environment) throw new IllegalStateException("foreign resident navigation owner");
    }
    static synchronized void forget(FrontierV3ResidentEnvironment environment) {
        if (owner != environment) return;
        calculationPump.close(); planner.close();
        waits.clear(); schedulingOwners = Map.of(); wakes.clear(); shortcutSurveys.clear(); workers.shutdownNow();
        shortcutSurveysRequested = shortcutSurveysConfirmed = shortcutsAdopted = 0;
        try { binding.close(); } catch (Exception error) { throw new IllegalStateException("resident route binding did not close", error); }
        finally { owner = null; planner = null; workers = null; binding = null; calculationPump = null; ready = null; tick = Long.MIN_VALUE; }
    }
}
