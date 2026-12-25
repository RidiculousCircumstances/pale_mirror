package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Server-owned generation and immutable worker slice. No worker publishes a result to callers. */
final class PedestrianSearchTask {
    // A flight rotates through the executor queue between short host grants.
    // Bound its CPU quanta independently of coarse algorithm work, so a slow
    // search cannot retain a scheduling slot until it accumulates MIN work.
    private static final int CONTESTED_CPU_QUANTA = 4, MAX_CPU_QUANTA_PER_FLIGHT = 32;
    record Step(PedestrianRouteResult result, int spent, PedestrianSearchCursor.Progress progress,
                boolean lightweight, boolean cpuYielded, Set<BlockPosition> surveyRequests, Optional<BlockPosition> frontier,
                CompletableFuture<Void> preparationReadiness, Map<String,Object> inspection) {
        Step(PedestrianRouteResult result, int spent, PedestrianSearchCursor.Progress progress,
             boolean lightweight, boolean cpuYielded, Set<BlockPosition> surveyRequests, Optional<BlockPosition> frontier,
             CompletableFuture<Void> preparationReadiness) {
            this(result, spent, progress, lightweight, cpuYielded, surveyRequests, frontier, preparationReadiness, Map.of());
        }
        Step(PedestrianRouteResult result, int spent, PedestrianSearchCursor.Progress progress,
             boolean lightweight, boolean cpuYielded, Set<BlockPosition> surveyRequests, Optional<BlockPosition> frontier) {
            this(result, spent, progress, lightweight, cpuYielded, surveyRequests, frontier, null);
        }
        Step(PedestrianRouteResult result, int spent, PedestrianSearchCursor.Progress progress,
             boolean lightweight, boolean cpuYielded) {
            this(result, spent, progress, lightweight, cpuYielded, Set.of(), Optional.empty());
        }
    }
    private final Function<PedestrianRouteRequest, ? extends PedestrianSearchCursor> factory;
    private int lastFlightQuanta;
    private PedestrianRouteRequest request;
    private PedestrianSearchCursor search;
    private PedestrianRouteGeometry searchGeometry;
    private CompletableFuture<Step> flight;
    private CompletableFuture<Void> preparationReadiness;
    boolean preparationBlocked() { return preparationReadiness != null && !preparationReadiness.isDone(); }
    void onPreparationReady(Runnable ready) {
        if (preparationReadiness != null) preparationReadiness.whenComplete((ignored, failure) -> ready.run());
    }
    private long work;
    private long restarts;
    private java.util.Map<String, Object> lastDependencyChange = java.util.Map.of();
    private String stage = "QUEUED";
    private PedestrianSearchCursor.Progress progress;
    private volatile boolean cancelled;
    private volatile boolean inspectionRequested;
    private Map<String,Object> inspection = Map.of();
    void requestInspection() { inspectionRequested = true; }
    Map<String,Object> takeInspection() { var value = inspection; inspection = Map.of(); return value; }
    private Step inspect(PedestrianSearchCursor captured, Step step) {
        if (cancelled || !inspectionRequested) return step;
        inspectionRequested = false;
        return new Step(step.result(), step.spent(), step.progress(), step.lightweight(), step.cpuYielded(),
                step.surveyRequests(), step.frontier(), step.preparationReadiness(), captured.inspectConnectivity());
    }
    private boolean lightweight;
    private boolean heavyPermit;
    private BlockPosition surveyAhead;
    private boolean surveyAdopted;

    Optional<BlockPosition> proposeSurvey(Step step) {
        if (surveyAhead != null) return Optional.empty();
        step.frontier().ifPresent(value -> surveyAhead = value);
        return step.frontier();
    }
    void adoptedSurvey() { surveyAdopted = true; }
    private boolean canUseNewSurvey(PedestrianRouteGeometry next) {
        if (!surveyAdopted || surveyAhead == null || searchGeometry == next) return false;
        var region = PedestrianGeometryRevision.Region.at(surveyAhead);
        return !java.util.Objects.equals(searchGeometry.regionalRevision().orElseThrow().at(region.x(), region.z()),
                next.regionalRevision().orElseThrow().at(region.x(), region.z()));
    }
    private void restartWithSurvey() {
        restarts++;
        stage = "REGIONAL_SURVEY_OBSERVED";
        reset();
    }
    private boolean resumeKnowledge(PedestrianRouteGeometry geometry) {
        if (!search.resumeKnowledge(geometry)) return false;
        searchGeometry = geometry;
        surveyAhead = null; surveyAdopted = false;
        stage = "KNOWLEDGE_REFRESH_IN_PROGRESS";
        return true;
    }

    boolean lightweightRetention() { return lightweight; }
    /** Published phase only: never lock a running worker to classify it. */
    boolean initialLocalProbe() {
        return lightweight && (progress.phase().equals("LOCAL") || request.usesCompactTopology() && !awaitingHeavyPermit());
    }
    boolean prepareSharedReuse() { return search.prepareSharedReuse(); }
    boolean holdsHeavyPermit() { return heavyPermit; }
    boolean awaitingHeavyPermit() { return !heavyPermit && stage.equals("PLANNING_HEAVY_CAPACITY"); }

    PedestrianSearchTask(PedestrianRouteRequest request, Function<PedestrianRouteRequest, ? extends PedestrianSearchCursor> factory) {
        this.request = request; this.factory = factory; reset();
    }
    PedestrianRouteRequest request() { return request; }
    long workUnits() { return work; }
    long parkedRetainedBytes() {
        if (flight != null || !search.finished()) throw new IllegalStateException("retention estimate requires a parked completed cursor");
        return search.retainedMemoryEstimate();
    }
    long restarts() { return restarts; }
    java.util.Map<String, Object> dependencyChange() { return lastDependencyChange; }
    String stage() { return stage; }
    PedestrianSearchCursor.Progress progress() { return progress; }
    PedestrianRegionDependencies dependencies() { return search.dependencies(); }
    boolean compatible(PedestrianRouteGeometry geometry) {
        return geometry == request.geometry() || flight == null && search.compatible(geometry);
    }
    boolean rebase(PedestrianRouteRequest next) {
        if (!request.sameDemand(next)) {
            lastDependencyChange = java.util.Map.of("condition", "DEMAND_IDENTITY"); return false;
        }
        // Pure unfinished work retains its consulted immutable facts. Dropping
        // its cursor after every publication can prevent a stable route from ever
        // finishing. Retain the latest same-demand view for terminal validation;
        // compatible additions may still guide unvisited terrain. Also
        // never wait for an in-flight worker's search lock on this path.
        if (flight != null) { request = next; return true; }
        if (!search.finished() && canUseNewSurvey(next.geometry())) {
            request = next;
            if (!resumeKnowledge(next.geometry())) restartWithSurvey();
            return true;
        }
        if (!search.finished()) {
            request = next;
            // Unchanged consulted facts may adopt new, previously unvisited
            // terrain. An incompatible update stays queued, not a reset.
            if (search.rebase(next.geometry())) searchGeometry = next.geometry();
            return true;
        }
        // Includes completed results held by result-buffer backpressure: they
        // must not inherit a new request without the full terminal proof.
        if (!search.dependencies().matches(next.geometry()) || !search.rebase(next.geometry())) {
            if (resumeKnowledge(next.geometry())) { request = next; return true; }
            lastDependencyChange = search.incompatibility(next.geometry()); return false;
        }
        request = next; searchGeometry = next.geometry(); return true;
    }
    Step advance(int budget, BooleanSupplier mayContinue) {
        return advance(budget, mayContinue, true);
    }
    Step advance(int budget, BooleanSupplier mayContinue, boolean allowHeavy) {
        preparationReadiness = null;
        heavyPermit |= allowHeavy;
        search.prepareReuse(heavyPermit);
        return adopt(inspect(search, calculate(search, budget, mayContinue, heavyPermit)));
    }
    void submit(Executor executor, int budget, Runnable ready) {
        submit(executor, budget, ready, true);
    }
    void submit(Executor executor, int budget, Runnable ready, boolean allowHeavy) {
        submit(executor, budget, ready, allowHeavy, () -> false);
    }
    /** The admission owner may revoke extension through a lock-free hint when
     * another demand arrives. Every quantum still rejoins the worker queue;
     * even an uncontested flight has a finite admission/progress checkpoint. */
    void submit(Executor executor, int budget, Runnable ready, boolean allowHeavy,
                BooleanSupplier mayExtendFlight) {
        if (flight != null || cancelled) throw new IllegalStateException("pedestrian slice already running or retired");
        preparationReadiness = null;
        heavyPermit |= allowHeavy;
        search.prepareReuse(heavyPermit);
        var result = new CompletableFuture<Step>(); flight = result;
        var captured = search;
        boolean capturedPermit = heavyPermit;
        try {
            executor.execute(new Runnable() {
                int remaining = budget, spent, quanta;
                boolean yielded;
                @Override public void run() {
                    Step completed = null; Throwable failure = null;
                    try {
                        var step = calculate(captured, remaining, () -> !cancelled, capturedPermit);
                        spent = Math.addExact(spent, step.spent()); remaining -= step.spent();
                        yielded |= step.cpuYielded();
                        quanta++;
                        if (!cancelled && quanta < MAX_CPU_QUANTA_PER_FLIGHT
                                && (quanta < CONTESTED_CPU_QUANTA || mayExtendFlight.getAsBoolean())
                                && step.preparationReadiness() == null && step.spent() > 0 && remaining > 0
                                && step.cpuYielded() && step.result().status() == PedestrianRouteResult.Status.PLANNING
                                && !step.result().reason().equals("PLANNING_HEAVY_CAPACITY")) {
                            executor.execute(this); // A fresh host grant; peers already queued run first.
                            return;
                        }
                        completed = inspect(captured, new Step(step.result(), spent, step.progress(), step.lightweight(), yielded,
                                step.surveyRequests(), step.frontier(), step.preparationReadiness()));
                    } catch (Throwable problem) { failure = problem; }
                    lastFlightQuanta = quanta;
                    boolean published = failure == null ? result.complete(completed) : result.completeExceptionally(failure);
                    if (published) ready.run(); // One notification, including an inline executor or requeue rejection.
                }
            });
        } catch (RuntimeException rejected) { flight = null; throw rejected; }
    }
    /** Nonblocking. New geometry is checked before publication, not in the worker. */
    boolean readyToAdopt() { return flight != null && flight.isDone(); }
    boolean finished() { return flight == null && search.finished(); }
    int lastFlightQuanta() { return lastFlightQuanta; }
    Step poll() {
        if (flight == null || !flight.isDone()) return null;
        Step step = flight.join(); flight = null;
        return adopt(step);
    }
    /** Same publication boundary for synchronous and asynchronous calculations. */
    private Step adopt(Step step) {
        preparationReadiness = step.preparationReadiness();
        work += step.spent(); stage = step.result().reason(); progress = step.progress(); lightweight = step.lightweight();
        if (lightweight) heavyPermit = false;
        if (cancelled) return step;
        if (search.restartRequired()) {
            lastDependencyChange = java.util.Map.of("condition", "CHANGED_DIRECTED_TOPOLOGY");
            restarts++; stage = "CHANGED_DIRECTED_TOPOLOGY"; reset();
            return new Step(new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,
                    java.util.List.of(), 0, 0, stage), step.spent(), progress, lightweight, step.cpuYielded());
        }
        if (step.result().status() == PedestrianRouteResult.Status.PLANNING && canUseNewSurvey(request.geometry())) {
            if (!resumeKnowledge(request.geometry())) restartWithSurvey();
            return new Step(new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,
                    java.util.List.of(), 0, 0, stage), step.spent(), progress, lightweight, step.cpuYielded());
        }
        if (searchGeometry != request.geometry() && step.result().status() == PedestrianRouteResult.Status.PLANNING) {
            if (search.rebase(request.geometry())) searchGeometry = request.geometry();
        } else if (searchGeometry != request.geometry()) {
            // Positive paths/itineraries keep their exact footprint. Negative
            // and unknown results keep all consulted facts and coverage: an
            // old absence must never become a current negative answer.
            if (!search.dependencies().matches(request.geometry()) || !search.rebase(request.geometry())) {
                var discarded = new java.util.LinkedHashMap<String, Object>(search.incompatibility(request.geometry()));
                if (step.result().status() == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY && resumeKnowledge(request.geometry())) {
                    discarded.put("continuation", "KNOWLEDGE_REFRESH");
                    discarded.put("retainedWork", step.progress().workSinceReset());
                    lastDependencyChange = java.util.Map.copyOf(discarded);
                    return new Step(new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,
                            java.util.List.of(), 0, 0, stage), step.spent(), progress, lightweight, step.cpuYielded());
                }
                discarded.put("discardedStatus", step.result().status().name());
                discarded.put("discardedReason", step.result().reason());
                discarded.put("discardedWork", step.progress().workSinceReset());
                discarded.put("discardedRegions", step.progress().regions());
                lastDependencyChange = java.util.Map.copyOf(discarded);
                var surveyRequests = remainingSurveyRequests(step.result(), discarded.get("condition"));
                restarts++; stage = "CHANGED_WORKER_DEPENDENCY"; reset();
                return new Step(new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,
                        java.util.List.of(), 0, 0, "CHANGED_WORKER_DEPENDENCY"), step.spent(), progress,
                        lightweight, step.cpuYielded(), surveyRequests, Optional.empty());
            }
            searchGeometry = request.geometry();
        }
        if (!step.inspection().isEmpty()) inspection = step.inspection();
        search.publishReuse(); return step;
    }
    /** A changed explored region invalidates the answer. An unchanged region
     * where we actually needed data can still be observed during the retry. */
    private Set<BlockPosition> remainingSurveyRequests(PedestrianRouteResult result, Object condition) {
        if (result.status() != PedestrianRouteResult.Status.UNKNOWN_GEOMETRY || !"REGIONAL_FACT".equals(condition))
            return Set.of();
        var previous = searchGeometry.regionalRevision().orElseThrow();
        var current = request.geometry().regionalRevision().orElseThrow();
        return result.missingGeometry().stream().filter(point -> {
            var region = PedestrianGeometryRevision.Region.at(point);
            return java.util.Objects.equals(previous.at(region.x(), region.z()), current.at(region.x(), region.z()));
        }).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    java.util.Optional<PedestrianCalculationMemory.Read> preparedRead() { return search.preparedRead(); }
    void cancel() {
        cancelled = true;
        var captured = search;
        if (flight == null) captured.close();
        else flight.whenComplete((ignored, failure) -> captured.close());
    }
    private void reset() {
        inspection = Map.of();
        preparationReadiness = null;
        // One outstanding observation, not one for the lifetime of a journey.
        // Unrelated resets cannot renew the allowance before its actual receipt.
        if (surveyAdopted) { surveyAhead = null; surveyAdopted = false; }
        if (search != null) search.close();
        search = factory.apply(request); searchGeometry = request.geometry(); progress = search.progress(); lightweight = search.lightweightRetention();
        // The old graph was discarded. Its memory reservation cannot let the
        // fresh search overtake peers awaiting regional capacity. Compatible
        // rebases and suspended graphs retain their existing reservation.
        heavyPermit = false;
    }
    private static Step calculate(PedestrianSearchCursor search, int budget, BooleanSupplier mayContinue, boolean allowHeavy) {
        long before = search.workUnits();
        var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(Integer.MAX_VALUE);
        var result = search.advance(budget, () -> mayContinue.getAsBoolean() && grant.tryAcquire(), allowHeavy);
        search.preparePublication();
        int spent = Math.toIntExact(result.workUnits() - before);
        if (spent < 0 || spent > budget) throw new IllegalStateException("pedestrian search exceeded its slice: " + spent + "/" + budget);
        // Nested regional work can exhaust the same host grant while reporting
        // very few coarse algorithm units (e.g. a certified-plane proof).
        // The host lease, not that counter, determines a legitimate CPU yield.
        boolean yielded = !mayContinue.getAsBoolean() || !grant.tryAcquire();
        return new Step(result, spent, search.progress(), search.lightweightRetention(), yielded, Set.of(), search.surveyAhead(), search.preparationReadiness());
    }
}
