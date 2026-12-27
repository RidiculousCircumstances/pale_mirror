package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Explicit calculation binding; adapters may supply cooperative planning, never terrain or a body writer. */
public final class PedestrianRoutePlanning {
    private static final PedestrianRoutePlanner DIRECT = new CachedDirectPlanner();
    private static PedestrianRoutePlanner current = DIRECT;
    /** One stable context per computing thread. Scoped values are restored even
     * on failure; the empty context retains no calculation, geometry or world. */
    private static final ThreadLocal<Context> CONTEXT = ThreadLocal.withInitial(Context::new);
    private static final class Context {
        java.util.LinkedHashSet<PedestrianRouteRequest> observations, acquired;
        PedestrianInspectionReads.Capture unresolvedInspections;
        PedestrianRoutePlanner readBinding;
        PedestrianCalculationMemory.Builder completedReads;
        Inspection inspection;
        PedestrianPlanningService service;
        Map<PedestrianRouteRequest, PedestrianPlanningService> preparedServices;
        boolean cursorPublication, dependencyBlocks;
    }
    private static final class Inspection {
        private boolean unresolved;
        private final PedestrianInspectionReads.Capture pending = new PedestrianInspectionReads.Capture();
    }
    public enum Readiness { READY, UNAVAILABLE, UNRESOLVED }
    private PedestrianRoutePlanning() { }

    public static synchronized AutoCloseable bind(PedestrianRoutePlanner planner) {
        if (current != DIRECT) throw new IllegalStateException("known navigation already has a planning owner");
        current = Objects.requireNonNull(planner);
        return () -> { synchronized (PedestrianRoutePlanning.class) {
            if (current != planner) throw new IllegalStateException("planning release has a foreign owner");
            current = DIRECT;
        } };
    }
    /** One complete run answers from its own knowledge. The process-wide default keeps
     * earlier answers, and those choose between equally long paths of the next run. */
    public static AutoCloseable isolated() { return bind(new CachedDirectPlanner()); }
    public static PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return query(geometry, start, target, PedestrianRouteExtent.COMPLETE);
    }
    public static PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                              PedestrianRouteExtent extent) {
        return query(PedestrianRouteRequest.of(geometry, start, target, extent));
    }

    public static PedestrianRouteResult query(PedestrianRouteRequest request) {
        // Publish lazy immutable coverage on the preparation worker. The actual
        // gap remains an ordinary acquired search dependency, never an early refusal.
        request.geometry().knownRegionCoverage();
        var context = CONTEXT.get();
        var probe = context.inspection;
        if (probe != null) {
            var result = peek(request).orElseGet(() -> new PedestrianRouteResult(
                    PedestrianRouteResult.Status.PLANNING, java.util.List.of(), 0L, 0, "PLANNING_NOT_REQUESTED"));
            if (!definitive(result)) probe.unresolved = true;
            return result;
        }
        PedestrianRoutePlanner planner;
        synchronized (PedestrianRoutePlanning.class) { planner = context.readBinding == null ? current : context.readBinding; }
        var acquisition = context.acquired;
        boolean created = acquisition != null && !planner.hasCalculation(request);
        var result = planner.query(request,
                context.service == null ? PedestrianPlanningService.ORDINARY : context.service);
        if (result.route().size() > 1) planner.departurePaths().ifPresent(paths -> paths.remember(request, result));
        var reads = context.completedReads;
        if (reads != null && PedestrianCalculationMemory.capturable(result)) {
            reads.add(planner.readFact(request).orElseGet(() -> PedestrianCalculationMemory.Read.conservative(request, result)));
        }
        if (created && result.status() == PedestrianRouteResult.Status.PLANNING)
            acquisition.add(request);
        return result;
    }

    /** True only inside an explicit pure preparation read binding. A lazy
     * geometry projection may compute here; ordinary owner reads must not wait
     * for its first computation or take a worker's memoization lock. */
    public static boolean preparing() { return CONTEXT.get().readBinding != null; }

    public static java.util.Optional<java.util.List<SurfaceAnchor>> preparedDeparture(SurfaceAnchor origin, MovementOrder order,
            java.util.function.BiPredicate<SurfaceAnchor, java.util.List<SurfaceAnchor>> usable) {
        PedestrianRoutePlanner planner = CONTEXT.get().readBinding;
        if (planner == null) synchronized (PedestrianRoutePlanning.class) { planner = current; }
        return planner.departurePaths().flatMap(paths -> paths.find(origin, order, usable));
    }

    /** Current completed evidence only, for acknowledged delivery to an exact waiting caller. */
    public static java.util.Optional<PedestrianCalculationMemory.Read> readFact(PedestrianRouteRequest request) {
        var context = CONTEXT.get();
        PedestrianRoutePlanner planner;
        synchronized (PedestrianRoutePlanning.class) { planner = context.readBinding == null ? current : context.readBinding; }
        return planner.readFact(request);
    }
    /** Capture on the owner thread; run advice without acquiring live route work. */
    public static synchronized PedestrianRoutePlanner readView() { return current.readView(); }
    public static <T> Prepared<T> prepare(PedestrianRoutePlanner view, java.util.function.Supplier<T> calculation) {
        return prepare(view, PedestrianCalculationMemory.empty(), calculation);
    }
    /** A calculation replayed from its root retains the prefix it actually
     * revisits, rather than every historical position queried under this key.
     * Input memory remains readable; concurrent late deliveries are preserved
     * by the ordinary addressed Update publication. Cursor-based callers instead
     * retire an explicitly completed phase. */
    public static <T> Prepared<T> prepareReplay(PedestrianRoutePlanner view, PedestrianCalculationMemory memory,
            java.util.function.Supplier<T> calculation) {
        return prepare(view, memory, () -> { retireCompletedReadPhase(); return calculation.get(); });
    }
    public static <T> Prepared<T> prepare(PedestrianRoutePlanner view, PedestrianCalculationMemory memory,
            java.util.function.Supplier<T> calculation) {
        var context = CONTEXT.get();
        var demands = new LinkedHashMap<PedestrianRouteRequest, PedestrianPlanningService>();
        var previous = context.readBinding;
        var previousServices = context.preparedServices;
        context.preparedServices = demands;
        context.readBinding = new PedestrianRoutePlanner() {
            @Override public java.util.Optional<PedestrianDeparturePaths> departurePaths() { return view.departurePaths(); }
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
                return query(geometry, start, target, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.ORDINARY);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                    PedestrianRouteExtent extent, PedestrianPlanningService requirement) {
                return query(PedestrianRouteRequest.of(geometry, start, target, extent), requirement);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService requirement) {
                demands.put(request, requirement);
                var prior = memory.find(request);
                if (prior.isPresent()) return prior.orElseThrow().result();
                return view.query(request, requirement);
            }
            @Override public java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
                return view.knownComponent(geometry, at);
            }
            @Override public java.util.Optional<PedestrianCalculationMemory.Read> readFact(PedestrianRouteRequest request) {
                return memory.find(request).or(() -> view.readFact(request));
            }
            @Override public java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry,
                    SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
                return peek(PedestrianRouteRequest.of(geometry, start, target, extent));
            }
            @Override public java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
                return memory.find(request).map(PedestrianCalculationMemory.Read::result)
                        .or(() -> view.peek(request));
            }
        };
        try {
            var observed = observe(calculation);
            return new Prepared<>(new Observation<>(observed.result(), observed.requests(), observed.update().basedOn(memory),
                    observed.unresolvedInspections(), observed.awaitsDependency()), Map.copyOf(demands));
        }
        finally {
            context.readBinding = previous;
            context.preparedServices = previousServices;
        }
    }
    /** A native cursor can publish bounded search work and remain runnable.
     * Root-replayed/scheduled advice keeps its ordinary external-wait contract. */
    public static <T> Prepared<T> prepareCursor(PedestrianRoutePlanner view, PedestrianCalculationMemory memory,
            java.util.function.Supplier<T> calculation) {
        var context = CONTEXT.get(); boolean previous = context.cursorPublication;
        context.cursorPublication = true;
        try { return prepare(view, memory, calculation); }
        finally { context.cursorPublication = previous; }
    }
    public record Prepared<T>(Observation<T> observation, Map<PedestrianRouteRequest, PedestrianPlanningService> demands) {
        public Prepared { Objects.requireNonNull(observation); demands = Map.copyOf(demands); }
        public PedestrianCalculationMemory reads() { return observation.reads(); }
        public PedestrianCalculationMemory.Update update() { return observation.update(); }
        public boolean hasDependencyChanges() { return !observation.requests().isEmpty() || update().retiresPrefix(); }
        /** Operational negative reads are not completed route evidence. Another
         * admitted consumer can complete one without any canonical world change.
         * This check neither starts work nor replays the business predicate. */
        public boolean inspectionsCurrent() { return observation.unresolvedInspections().current(); }
        /** Readdress an accepted dependency to current geometry without changing its task/profile demand. */
        public Prepared<T> readdress(java.util.function.UnaryOperator<PedestrianRouteRequest> current) {
            var requests = new java.util.ArrayList<PedestrianRouteRequest>();
            var services = new java.util.HashMap<PedestrianRouteRequest, PedestrianPlanningService>();
            for (var prior : observation.requests()) {
                var next = Objects.requireNonNull(current.apply(prior));
                if (!prior.sameDemand(next)) throw new IllegalArgumentException("prepared route changed its demand scope");
                requests.add(next); services.put(next,demands.getOrDefault(prior,PedestrianPlanningService.ORDINARY));
            }
            var inspections = observation.unresolvedInspections().readdress(current);
            return new Prepared<>(new Observation<>(observation.result(),java.util.List.copyOf(requests),observation.update(),inspections,observation.awaitsDependency()),services);
        }
        /** Owner-side delivery may have advanced since this detached view was captured. */
        public java.util.List<PedestrianPlanningChange> acquire(PedestrianCalculationMemory delivered) {
            return withReadMemory(delivered, this::acquire);
        }
        /** Accepted advice alone may request retained dependencies. Cancelled advice has no effects. */
        public java.util.List<PedestrianPlanningChange> acquire() {
            var ready = new java.util.ArrayList<PedestrianPlanningChange>();
            for (var request : observation.requests()) {
                var result = withService(demands.getOrDefault(request, PedestrianPlanningService.ORDINARY),
                        () -> query(request));
                // Re-reading a retained knowledge gap does not complete its wait.
                // Actual search completion/geometry invalidation already signals
                // the subscribed demand through the planner's change stream.
                if (!result.awaitable())
                    ready.add(new PedestrianPlanningChange(request, PedestrianPlanningChange.Kind.RESULT_AVAILABLE));
            }
            return java.util.List.copyOf(ready);
        }
    }

    /** A completed cursor phase must reach its owner even when its only result
     * is retiring earlier reads. Replaying that phase against the old memory
     * can otherwise strand both candidate progress and route acquisition. */
    public static <T> java.util.Optional<Prepared<java.util.Optional<T>>> completedStep(Prepared<java.util.Optional<T>> step) {
        return step.observation().result().isPresent() || step.hasDependencyChanges() ? java.util.Optional.of(step) : java.util.Optional.empty();
    }

    /** Lexically scoped operational requirement. Does not alter the calculation/cache identity. */
    public static <T> T withService(PedestrianPlanningService requirement, java.util.function.Supplier<T> calculation) {
        var context = CONTEXT.get();
        Objects.requireNonNull(requirement); var previous = context.service; context.service = requirement;
        try { return calculation.get(); }
        finally { context.service = previous; }
    }

    /** Physical progress uses operational service even across a town.
     * A surrounding clearance or immediate reaction keeps its stronger service. */
    public static <T> T forMovementExecution(java.util.function.Supplier<T> calculation) {
        var service = CONTEXT.get().service;
        return service == null || service == PedestrianPlanningService.ORDINARY
                || service == PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION
                || service == PedestrianPlanningService.LOCAL_TRANSFER_ESTIMATE
                ? withService(PedestrianPlanningService.MOVEMENT_EXECUTION, calculation) : calculation.get();
    }

    /** A concrete settlement activity prepares its contacts in operational
     * service. Proximity alone grants no such requirement. This remains advice
     * only and preserves stronger surrounding service. */
    public static <T> T forLocalActivityPreparation(java.util.function.Supplier<T> calculation) {
        var service = CONTEXT.get().service;
        return service == null || service == PedestrianPlanningService.ORDINARY
                || service == PedestrianPlanningService.LOCAL_TRANSFER_ESTIMATE
                ? withService(PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION, calculation) : calculation.get();
    }

    /** A local leg of a proposed transfer shares local planning service even
     * when the full transfer crosses the region. The caller identifies the
     * settlement endpoints. This grants no priority over active operations. */
    public static <T> T forLocalTransferEstimate(java.util.function.Supplier<T> calculation) {
        var service = CONTEXT.get().service;
        return service == null || service == PedestrianPlanningService.ORDINARY
                ? withService(PedestrianPlanningService.LOCAL_TRANSFER_ESTIMATE, calculation) : calculation.get();
    }

    /** The consumer declares a dependency only when an unresolved calculation actually prevents its result. */
    public static void await(PedestrianRouteRequest request) {
        var context = CONTEXT.get();
        if (context.inspection != null) return; // Inspection owns no calculation or continuation.
        var observation = context.observations;
        if (observation != null) {
            observation.add(Objects.requireNonNull(request));
            recordDeclaredService(context, request);
            context.dependencyBlocks = true;
        }
    }

    /** Keep a bounded cursor window running while this caller still has CPU work.
     * Only consumers with an intermediate-publication port may use this mode. */
    public static void prefetch(PedestrianRouteRequest request) {
        var context = CONTEXT.get();
        if (context.cursorPublication && context.inspection == null && context.observations != null) {
            context.observations.add(Objects.requireNonNull(request));
            recordDeclaredService(context, request);
        }
    }
    private static void recordDeclaredService(Context context, PedestrianRouteRequest request) {
        if (context.preparedServices != null && context.service != null)
            context.preparedServices.putIfAbsent(request, context.service);
    }
    /** A cursor still has independent CPU work beside this speculative phase.
     * Keep its acquired subscriptions, but do not let this phase park that work.
     * A later portion must use ordinary await once the independent work finishes. */
    public static <T> T prefetchWhileRunnable(java.util.function.Supplier<T> phase) {
        var context = CONTEXT.get();
        if (!context.cursorPublication) throw new IllegalStateException("nonblocking route waits need a publishing CPU cursor");
        boolean blocked = context.dependencyBlocks;
        try { return phase.get(); }
        finally { context.dependencyBlocks = blocked; }
    }
    /** Only actual dependencies observed in this slice may suspend its CPU continuation. */
    public static boolean awaitingDependency() {
        var observed=CONTEXT.get().observations;
        return observed!=null && !observed.isEmpty() && CONTEXT.get().dependencyBlocks;
    }

    /** Explicit cursor checkpoint for a resumable calculation: the caller has
     * finished its previous phase and can resume without replaying that prefix. A suspended
     * phase must retain its reads. This never evicts shared results or demands.
     * Root-replayed calculations do not call this capability. */
    public static void retireCompletedReadPhase() {
        var reads = CONTEXT.get().completedReads;
        if (reads != null) reads.retirePrefix();
    }

    /** Bounded read-only opportunity probe. Reuse family predicates through a
     * retained-only calculation capability, without speculative searches or wakes.
     * Only the actual chosen process may acquire the ordinary query capability. */
    public static Readiness inspectAvailability(java.util.function.BooleanSupplier opportunity) {
        var context = CONTEXT.get();
        var previous = context.inspection;
        var probe = new Inspection(); context.inspection = probe;
        boolean available = false;
        try {
            try { available = opportunity.getAsBoolean(); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH) probe.unresolved = true;
                available = false;
            }
            return available ? Readiness.READY : probe.unresolved ? Readiness.UNRESOLVED : Readiness.UNAVAILABLE;
        } finally {
            // A positive opportunity already has its own completed evidence.
            // Unresolved unused alternatives cannot invalidate that positive.
            if (!available) {
                if (previous != null) previous.pending.add(probe.pending);
                else if (context.unresolvedInspections != null) context.unresolvedInspections.add(probe.pending);
            }
            if (previous == null) context.inspection = null;
            else { previous.unresolved |= probe.unresolved; context.inspection = previous; }
        }
    }

    /** Resume one caller's completed reads while fresh queries still use the live
     * capability. Missing facts cannot be supplied by calculation memory. */
    public static <T> Observation<T> observe(PedestrianCalculationMemory memory, java.util.function.Supplier<T> calculation) {
        var observed = withReadMemory(memory, () -> observe(calculation));
        return new Observation<>(observed.result(), observed.requests(), observed.update().basedOn(memory), observed.unresolvedInspections(), observed.awaitsDependency());
    }
    /** Does not establish an observation/acquisition scope: delivery must not
     * accidentally abandon a newly acquired, still required dependency. */
    private static <T> T withReadMemory(PedestrianCalculationMemory memory, java.util.function.Supplier<T> calculation) {
        var context = CONTEXT.get();
        var previous = context.readBinding; PedestrianRoutePlanner delegate;
        synchronized (PedestrianRoutePlanning.class) { delegate = previous == null ? current : previous; }
        context.readBinding = new Remembering(delegate, memory);
        try { return calculation.get(); }
        finally { context.readBinding = previous; }
    }
    private record Remembering(PedestrianRoutePlanner delegate, PedestrianCalculationMemory memory) implements PedestrianRoutePlanner {
        @Override public java.util.Optional<PedestrianDeparturePaths> departurePaths() { return delegate.departurePaths(); }
        public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
            return query(geometry, start, target, PedestrianRouteExtent.COMPLETE, PedestrianPlanningService.ORDINARY);
        }
        public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                PedestrianRouteExtent extent, PedestrianPlanningService service) {
            return query(PedestrianRouteRequest.of(geometry, start, target, extent), service);
        }
        @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
            return memory.find(request).map(PedestrianCalculationMemory.Read::result)
                    .orElseGet(() -> delegate.query(request, service));
        }
        public java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                PedestrianRouteExtent extent) {
            return peek(PedestrianRouteRequest.of(geometry, start, target, extent));
        }
        @Override public java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
            return memory.find(request).map(PedestrianCalculationMemory.Read::result)
                    .or(() -> delegate.peek(request));
        }
        public java.util.Optional<PedestrianCalculationMemory.Read> readFact(PedestrianRouteRequest request) {
            return memory.find(request).or(() -> delegate.readFact(request));
        }
        public java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
            return delegate.knownComponent(geometry, at);
        }
        public boolean hasCalculation(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
            return memory.find(PedestrianRouteRequest.of(geometry, start, target, extent)).isPresent()
                    || delegate.hasCalculation(geometry, start, target, extent);
        }
        public void discardUnobserved(PedestrianRouteRequest request) { delegate.discardUnobserved(request); }
    }

    /** Captures declared pending dependencies of this caller, not diagnostics or unused alternatives. */
    public static <T> Observation<T> observe(java.util.function.Supplier<T> calculation) {
        var context = CONTEXT.get();
        var previous = context.observations;
        var previousAcquired = context.acquired;
        var previousReads = context.completedReads;
        var previousInspections = context.unresolvedInspections;
        boolean previousBlocking = context.dependencyBlocks; context.dependencyBlocks = false;
        var inspections = new PedestrianInspectionReads.Capture(); context.unresolvedInspections = inspections;
        var reads = new PedestrianCalculationMemory.Builder(); context.completedReads = reads;
        var created = new java.util.LinkedHashSet<PedestrianRouteRequest>(); context.acquired = created;
        var requests = new java.util.LinkedHashSet<PedestrianRouteRequest>();
        context.observations = requests;
        try { var result = calculation.get(); return new Observation<>(result, java.util.List.copyOf(requests), reads.update(PedestrianCalculationMemory.empty()), inspections.snapshot(), context.dependencyBlocks); }
        finally {
            context.dependencyBlocks = previousBlocking || previous != null && context.dependencyBlocks;
            context.unresolvedInspections = previousInspections;
            if (previousInspections != null) previousInspections.add(inspections);
            context.completedReads = previousReads;
            context.acquired = previousAcquired;
            context.observations = previous;
            if (previousReads != null) previousReads.add(reads.update(PedestrianCalculationMemory.empty()));
            PedestrianRoutePlanner planner;
            synchronized (PedestrianRoutePlanning.class) { planner = context.readBinding == null ? current : context.readBinding; }
            // Newly acquired alternatives alone are disposable. Context restoration
            // precedes cleanup, whose owner callback may itself throw or reenter.
            for (var request : created) if (!requests.contains(request)) planner.discardUnobserved(request);
            if (previousAcquired != null) { created.retainAll(requests); previousAcquired.addAll(created); }
            if (previous != null) previous.addAll(requests);
        }
    }
    public record Observation<T>(T result, java.util.List<PedestrianRouteRequest> requests, PedestrianCalculationMemory.Update update,
                                 PedestrianInspectionReads unresolvedInspections, boolean awaitsDependency) {
        public Observation(T result, java.util.List<PedestrianRouteRequest> requests, PedestrianCalculationMemory.Update update,
                PedestrianInspectionReads unresolvedInspections) {
            this(result, requests, update, unresolvedInspections, !requests.isEmpty());
        }
        public Observation(T result, java.util.List<PedestrianRouteRequest> requests, PedestrianCalculationMemory.Update update) {
            this(result, requests, update, PedestrianInspectionReads.empty());
        }
        public Observation(T result, java.util.List<PedestrianRouteRequest> requests) { this(result, requests, PedestrianCalculationMemory.empty()); }
        public Observation(T result, java.util.List<PedestrianRouteRequest> requests, PedestrianCalculationMemory reads) {
            this(result, requests, PedestrianCalculationMemory.Update.adding(reads));
        }
        public Observation { requests = java.util.List.copyOf(requests); Objects.requireNonNull(update); Objects.requireNonNull(unresolvedInspections); }
        public PedestrianCalculationMemory reads() { return update.result(); }
    }

    public static java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
        var context = CONTEXT.get(); PedestrianRoutePlanner planner;
        synchronized (PedestrianRoutePlanning.class) { planner = context.readBinding == null ? current : context.readBinding; }
        return planner.knownComponent(geometry, at);
    }

    /** Read retained evidence without starting a search. */
    public static java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return peek(geometry, start, target, PedestrianRouteExtent.COMPLETE);
    }
    public static java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                                PedestrianRouteExtent extent) {
        return peek(PedestrianRouteRequest.of(geometry, start, target, extent));
    }

    public static java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
        var context = CONTEXT.get();
        PedestrianRoutePlanner planner;
        synchronized (PedestrianRoutePlanning.class) { planner = context.readBinding == null ? current : context.readBinding; }
        var result = planner.peek(request);
        if (context.inspection != null && result.isPresent() && result.orElseThrow().route().size() > 1)
            planner.departurePaths().ifPresent(paths -> paths.remember(request, result.orElseThrow()));
        if (context.completedReads != null && context.inspection != null) {
            if (result.filter(PedestrianRoutePlanning::definitive).isPresent())
                context.completedReads.add(planner.readFact(request).orElseGet(() -> PedestrianCalculationMemory.Read.conservative(request, result.orElseThrow())));
            else context.inspection.pending.add(request);
        }
        return result;
    }
    /** Current live capability, deliberately independent of a detached view or
     * a caller's completed-read memory. Geometry freshness remains family owned. */
    static boolean inspectionsCurrent(java.util.Set<PedestrianRouteRequest> requests) {
        PedestrianRoutePlanner planner;
        synchronized (PedestrianRoutePlanning.class) { planner = current; }
        for (var request : requests) if (planner.peek(request)
                .filter(PedestrianRoutePlanning::definitive).isPresent()) return false;
        return true;
    }
    private static boolean definitive(PedestrianRouteResult result) {
        return result.status() == PedestrianRouteResult.Status.FOUND || result.status() == PedestrianRouteResult.Status.SEGMENT_READY
                || result.status() == PedestrianRouteResult.Status.NO_PATH || result.status() == PedestrianRouteResult.Status.ESTIMATED;
    }

    /** Deterministic calculation for synchronous owners and isolated replay, using the same search. */
    public static PedestrianRouteResult calculate(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return DIRECT.query(geometry, start, target);
    }

    /** Pure deterministic execution for isolated engines; caches change cost, never readiness. */
    private static final class CachedDirectPlanner implements PedestrianRoutePlanner {
        private final Map<PedestrianRouteGeometry, Map<PedestrianCalculationMemory.Query, PedestrianRouteResult>> views = new java.util.WeakHashMap<>();
        private record RegionalQuery(PedestrianGeometryRevision revision,
                io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds, PedestrianCalculationMemory.Query endpoints) { }
        // Full declared query revision, not just the traversed corridor: even a
        // negative result or a cheaper newly opened alternative must invalidate.
        private final Map<RegionalQuery, PedestrianRouteResult> regional = new LinkedHashMap<>();
        private final PedestrianRegionCache regions = new PedestrianRegionCache();
        private Object version;
        @Override public java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
            return regions.knownComponent(geometry, at);
        }
        @Override public synchronized java.util.Optional<PedestrianRouteResult> peek(
                PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
            return peek(geometry, start, target, PedestrianRouteExtent.COMPLETE);
        }
        @Override public synchronized java.util.Optional<PedestrianRouteResult> peek(
                PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteExtent extent) {
            return peek(PedestrianRouteRequest.of(geometry, start, target, extent));
        }
        @Override public synchronized java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
            var geometry = request.geometry();
            var query = PedestrianCalculationMemory.Query.of(request);
            if (geometry.regionalRevision().isPresent()) return java.util.Optional.ofNullable(regional.get(
                    new RegionalQuery(geometry.regionalRevision().orElseThrow(), geometry.bounds(), query)));
            if (geometry.regionalRevision().isEmpty() && version != geometry.version()) return java.util.Optional.empty();
            var results = views.get(geometry);
            return results == null ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(results.get(query));
        }
        @Override public synchronized PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
            return query(geometry, start, target, PedestrianRouteExtent.COMPLETE);
        }
        @Override public synchronized PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                                 PedestrianRouteExtent extent) {
            return query(PedestrianRouteRequest.of(geometry, start, target, extent), PedestrianPlanningService.ORDINARY);
        }
        @Override public synchronized PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
            var geometry = request.geometry();
            var retained = peek(request);
            if (retained.isPresent()) return retained.orElseThrow();
            if (geometry.regionalRevision().isEmpty() && version != geometry.version()) {
                views.keySet().removeIf(view -> view.regionalRevision().isEmpty()); version = geometry.version();
            }
            var key = PedestrianCalculationMemory.Query.of(request);
            var search = new HierarchicalPedestrianSearch(request, regions, null, null);
            PedestrianRouteResult result;
            do { result = search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2); }
            while (result.status() == PedestrianRouteResult.Status.PLANNING);
            int count = regional.size() + views.values().stream().mapToInt(Map::size).sum();
            int surfaces = regional.values().stream().mapToInt(value -> value.route().size()).sum()
                    + views.values().stream().flatMap(value -> value.values().stream()).mapToInt(value -> value.route().size()).sum();
            if (count >= 128 || surfaces + result.route().size() > 131_072) {
                views.clear(); regional.clear();
            }
            if (geometry.regionalRevision().isPresent())
                regional.put(new RegionalQuery(geometry.regionalRevision().orElseThrow(), geometry.bounds(), key), result);
            else {
                if (views.size() >= 32 && !views.containsKey(geometry)) views.clear();
                views.computeIfAbsent(geometry, ignored -> new LinkedHashMap<>()).put(key, result);
            }
            return result;
        }
    }
}
