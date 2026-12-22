package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import java.util.function.Supplier;

/** Disposable continuation of one pure economic invocation over captured inputs.
 * Completed assessments replay exactly; unfinished finite comparisons retain their cursor
 * and checked candidate. Neither a yield nor an unknown result creates canonical effects. */
public final class ProductionPlanningContinuation {
    private static final int MAX_ASSESSMENTS = 4096;
    private static final ThreadLocal<ProductionPlanningContinuation> ACTIVE = new ThreadLocal<>();
    /** Outside a captured invocation, small one-shot reads need no index. */
    public static boolean active() { return ACTIVE.get() != null; }
    private static final class Yield extends RuntimeException {
        private Yield() { super(null, null, false, false); }
    }
    private static final Yield YIELD = new Yield();
    interface Query<T> { String label(); }
    interface Calculation<T> {
        boolean advance();
        boolean complete();
        T result();
        String nextPhase();
        /** A physically feasible immutable prefix, never a relaxed bound or
         * a timeout interpreted as success. The calculation remains pending. */
        default Optional<T> checkpoint() { return Optional.empty(); }
    }
    /** Reports are exposed through the calculation contract; a legacy retry
     * token can never be substituted for another search's retained agenda. */
    interface PortfolioCalculation extends Calculation<ProductionPortfolioChoice.Result> {
        default ProductionSearchReview fullDemand() { return null; }
        default Phases tail() { return null; }
    }
    /** Replay retains the immutable outcome, not finished search state. A terminal optional
     * refusal must replay too, without restarting that search. */
    private record Finished<T>(T value, ProductionPlanningIncomplete failure) implements Calculation<T> {
        @Override public boolean advance() { return true; }
        @Override public boolean complete() { return true; }
        @Override public T result() { if (failure != null) throw failure; return value; }
        @Override public String nextPhase() { return "COMPLETE"; }
    }
    /** Optional finite diagnostic observer. It owns no calculation or publication rights. */
    public record Evidence(long id, long parent, String phase, Object query, int workLimit,
            int step, Object result, String failure, boolean complete) { }
    @FunctionalInterface public interface EvidenceSink { void accept(Evidence evidence); }
    private EvidenceSink evidenceSink;
    private ProductionSearchReview.Focus focus;
    // Only the first full-demand trial survives a strategic review.
    // Bounds follow Basis (256 products/processes), never a chain of earlier searches.
    public static final class ProgressToken {
        private final Phases tail;
        private ProgressToken(Phases tail) { this.tail = tail; }
    }
    record Tail(BatchProductionPlanning.Query input, int variant, int root, int probe,
                long chosen, Map<String, Long> prefix, Map<Integer, Integer> deferred) {
        Tail {
            prefix = Map.copyOf(prefix);
            deferred = Map.copyOf(deferred);
        }
    }
    record Phases(Tail early, Tail residual) {}
    private Phases previous, pendingTail;
    public void carry(ProgressToken token) {
        if (visits != 0) throw new IllegalStateException("invocation already started");
        previous = token == null ? null : token.tail;
    }
    public Optional<ProgressToken> progressToken() {
        return Optional.ofNullable(pendingTail).map(ProgressToken::new);
    }
    static Tail previous(boolean residual) {
        var scope = ACTIVE.get();
        if (scope == null || scope.previous == null) return null;
        return residual ? scope.previous.residual() : scope.previous.early();
    }
    private ProductionSearchReview review;
    private ProductionPortfolioChoice.Assessment assessment;
    private long searchWork;
    private int trials;

    public ProductionPlanningContinuation resumeAt(Optional<ProductionSearchReview.Focus> next) {
        if (visits != 0) throw new IllegalStateException("invocation already started");
        focus = next.orElse(null);
        return this;
    }

    static ProductionSearchReview.Focus focus() {
        var scope = ACTIVE.get();
        return scope == null ? null : scope.focus;
    }

    public record SearchSummary(Optional<ProductionSearchReview> demand,
            Optional<ProductionPortfolioChoice.Assessment> assessment, long work, int trials) {
        public boolean exhausted() {
            return assessment.filter(value -> value == ProductionPortfolioChoice.Assessment.WORK_LIMIT).isPresent()
                    || demand.filter(value -> !value.stop().equals("CHECKED") && !value.stop().equals("NO_WITNESS")).isPresent();
        }
    }
    public SearchSummary summary() { return new SearchSummary(Optional.ofNullable(review), Optional.ofNullable(assessment), searchWork, trials); }

    static void account(int work) {
        var scope = ACTIVE.get();
        if (scope != null) {
            scope.searchWork += work;
            scope.trials++;
        }
    }

    private final Map<Query<?>, Probe> probes = new HashMap<>();
    private static final class Probe { final long id; int steps; Probe(long id) { this.id = id; } }
    private long evidenceSequence, currentProbe;
    public ProductionPlanningContinuation evidence(EvidenceSink sink) {
        if (visits != 0 || evidenceSink != null) throw new IllegalStateException("evidence must be selected before calculation");
        evidenceSink = Objects.requireNonNull(sink); return this;
    }
    private void emit(Evidence evidence) {
        try { evidenceSink.accept(evidence); }
        catch (RuntimeException observerFailed) { /* Diagnostics cannot change the economic result or its progress. */ }
    }
    private Probe probe(Query<?> query) {
        if (evidenceSink == null || ProductionPlanningEvidence.kind(query).equals("UNSUPPORTED")) return null;
        return probes.computeIfAbsent(query, ignored -> {
            var probe = new Probe(++evidenceSequence);
            emit(new Evidence(probe.id, currentProbe, "INPUT", query, BatchProductionPlanning.WORK_LIMIT, 0, null, "", false));
            return probe;
        });
    }
    static long trialStarted(Object query, int limit) {
        var scope = ACTIVE.get();
        if (scope == null || scope.evidenceSink == null) return 0;
        long id = ++scope.evidenceSequence;
        scope.emit(new Evidence(id, scope.currentProbe, "TRIAL_INPUT", query, limit, 0, null, "", false));
        return id;
    }
    static void trialFinished(long id, Object query, int limit, Object result, String failure) {
        var scope = ACTIVE.get();
        if (id == 0 || scope == null || scope.evidenceSink == null) return;
        scope.emit(new Evidence(id, scope.currentProbe, failure.isEmpty() ? "TRIAL_RESULT" : "TRIAL_FAILURE",
                query, limit, 1, result, failure, true));
    }
    private final Map<Query<?>, Calculation<?>> assessments = new HashMap<>();
    /** One fully prepared immutable prefix for an exact captured invocation.
     * Factories must not read changing route readiness or market suppliers. */
    public interface Preparation<T> { T prepare(); }
    private final Map<Preparation<?>, Object> preparations = new IdentityHashMap<>();
    /** A producer-specific immutable value key containing every pure input,
     * including dates. It identifies a completed prefix within this invocation,
     * never a live route/market supplier or permission to publish a decision. */
    public interface ValueKey<T> { }
    private final Map<ValueKey<?>, Object> values = new HashMap<>();
    private final Class<?> observedType;
    private final java.util.function.Consumer<Object> observer;
    private Object lastPublication;
    private int publicationCursor, publishedCursor;
    private int publishedStage = -1;
    private Object stagedPublication;
    public ProductionPlanningContinuation() { observedType = null; observer = null; }
    /** One immutable advisory publication kind per invocation. The observer
     * runs on its worker; it must hand off through the owner's normal wakeup. */
    public <T> ProductionPlanningContinuation(Class<T> type, java.util.function.Consumer<? super T> observer) {
        observedType = Objects.requireNonNull(type); Objects.requireNonNull(observer);
        this.observer = value -> observer.accept(type.cast(value));
    }
    public static <T> void publish(Class<T> type, T value) {
        var scope = ACTIVE.get(); Objects.requireNonNull(value);
        if (scope == null || scope.observedType != type) return;
        // Captured invocations replay the same pure prefix after a yield. An
        // earlier checkpoint must not overwrite a later refinement on replay.
        if (++scope.publicationCursor <= scope.publishedCursor) return;
        scope.publishedCursor = scope.publicationCursor;
        checkCancellation();
        if (value.equals(scope.lastPublication)) return;
        scope.lastPublication = value;
        scope.observer.accept(value);
    }
    /** Hand off the first admissible checkpoint of this invocation. Optional
     * counterfactual branches finish through the result, not repeated handoffs. */
    public static <T> void publishFirst(Class<T> type, T value) {
        var scope = ACTIVE.get();
        if (scope != null && scope.observedType == type && scope.publishedCursor == 0) publish(type, value);
    }
    /** Named by the caller's ordered stages, rather than by the number of
     * nested counterfactual calls. Replay or an earlier branch cannot replace
     * a later useful checkpoint. Each stage hands off at most once. */
    public static <T> void publishStage(Class<T> type, int stage, T value) {
        publishStage(type, stage, value, (previous, next) -> false);
    }
    /** A producer may refine the same captured stage using its own strict
     * quality order. Replay, equal candidates and superseded stages stay silent.
     * This slot is transient handoff state, never an admitted business choice. */
    public static <T> void publishStage(Class<T> type, int stage, T value,
            java.util.function.BiPredicate<? super T, ? super T> improves) {
        if (stage < 0) throw new IllegalArgumentException("negative publication stage");
        Objects.requireNonNull(value); Objects.requireNonNull(improves);
        var scope = ACTIVE.get();
        if (scope == null || scope.observedType != type || stage < scope.publishedStage) return;
        if (stage == scope.publishedStage && !improves.test(type.cast(scope.stagedPublication), value)) return;
        checkCancellation();
        scope.publishedStage = stage;
        scope.stagedPublication = value;
        scope.observer.accept(value);
    }
    private volatile boolean cancelled;
    /** Retiring the invocation fences further work/publications; the worker releases its
     * retained state at its next bounded cancellation point. No owner thread waits for it. */
    public void cancel() { cancelled = true; }
    static void checkCancellation() {
        var scope = ACTIVE.get();
        if (scope != null && scope.cancelled)
            throw new java.util.concurrent.CancellationException("production invocation retired");
    }
    private boolean visited, complete;
    private volatile int visits, unique, finished;
    private volatile long reused;
    private volatile int preparationBuilds;
    private volatile long preparationHits;
    private volatile String phase = "QUEUED";
    public record Progress(int visits, int uniqueQueries, int completedQueries, long cacheHits, String phase,
                           int preparationBuilds, long preparationHits) { }
    public Progress progress() { return new Progress(visits, unique, finished, reused, phase, preparationBuilds, preparationHits); }

    /** Identity is deliberate: equal-looking inputs from another capture do
     * not inherit dates, obligations or source estimates from this one. */
    public static <T> T prepared(Preparation<T> captured) {
        Objects.requireNonNull(captured);
        var scope = ACTIVE.get();
        if (scope == null) return Objects.requireNonNull(captured.prepare());
        var retained = scope.preparations.get(captured);
        if (retained != null) {
            scope.preparationHits++;
            @SuppressWarnings("unchecked") T result = (T) retained;
            return result;
        }
        if (scope.preparations.size() + scope.values.size() >= MAX_ASSESSMENTS)
            throw new ProductionPlanningIncomplete("economic invocation exceeded its preparation capacity");
        // Only a complete prefix is published. A thrown yield/failure cannot
        // make a partial preparation look ready on the next visit.
        var result = Objects.requireNonNull(captured.prepare());
        scope.preparations.put(captured, result); scope.preparationBuilds++;
        return result;
    }

    public static <T> T prepared(ValueKey<T> key, Supplier<T> compute) {
        Objects.requireNonNull(key); Objects.requireNonNull(compute);
        var scope = ACTIVE.get();
        if (scope == null) return Objects.requireNonNull(compute.get());
        var retained = scope.values.get(key);
        if (retained != null) {
            scope.preparationHits++;
            @SuppressWarnings("unchecked") T value = (T) retained;
            return value;
        }
        if (scope.values.size() + scope.preparations.size() >= MAX_ASSESSMENTS)
            throw new ProductionPlanningIncomplete("economic invocation exceeded its preparation capacity");
        var result = Objects.requireNonNull(compute.get());
        scope.values.put(key, result); scope.preparationBuilds++;
        return result;
    }

    /** The supplier must be pure and keep the same captured inputs across visits.
     * At most one bounded calculation step runs in a visit. */
    public <T> Optional<T> advance(Supplier<T> calculation) {
        checkCancellation();
        if (cancelled) { assessments.clear(); preparations.clear(); values.clear(); probes.clear();
            phase = "CANCELLED"; throw new java.util.concurrent.CancellationException("production invocation retired"); }
        if (complete || ACTIVE.get() != null) throw new IllegalStateException("invalid production continuation scope");
        visited = false; publicationCursor = 0; visits++;
        ACTIVE.set(this);
        try {
            var result = Objects.requireNonNull(calculation.get());
            complete = true; phase = "COMPLETE"; assessments.clear(); preparations.clear(); values.clear(); probes.clear();
            return Optional.of(result);
        } catch (Yield ignored) {
            return Optional.empty();
        } catch (RuntimeException | Error failure) {
            complete = true; assessments.clear(); preparations.clear(); values.clear(); probes.clear();
            throw failure;
        } finally { ACTIVE.remove(); }
    }

    static <T> T evaluate(Query<T> query, Supplier<? extends Calculation<T>> create) {
        return evaluate(query, create, null);
    }

    /** Only the caller that owns this decision may opt into an early handoff.
     * Optional comparisons do not inherit publication authority. */
    static <T> T evaluate(Query<T> query, Supplier<? extends Calculation<T>> create,
            java.util.function.Consumer<? super T> checkpoint) {
        var scope = ACTIVE.get();
        if (scope == null) {
            var calculation = create.get();
            while (!calculation.advance()) { }
            return calculation.result();
        }
        @SuppressWarnings("unchecked") var calculation = (Calculation<T>) scope.assessments.get(query);
        if (calculation != null && calculation.complete()) { scope.reused++; return calculation.result(); }
        if (scope.visited) throw YIELD;
        scope.visited = true;
        if (calculation == null) {
            // Never evict the replay prefix: eviction could endlessly repeat it.
            if (scope.assessments.size() == MAX_ASSESSMENTS)
                throw new ProductionPlanningIncomplete("economic invocation exceeded its assessment capacity");
            calculation = create.get(); scope.assessments.put(query, calculation); scope.unique++;
        }
        scope.phase = query.label() + "/" + calculation.nextPhase();
        var probe = scope.probe(query);
        long parent = scope.currentProbe;
        if (probe != null) { scope.currentProbe = probe.id; probe.steps++; }
        try {
            if (!calculation.advance()) {
                var published = checkpoint != null || probe != null ? calculation.checkpoint() : Optional.<T>empty();
                if (probe != null) scope.emit(new Evidence(probe.id, parent, "CHECKPOINT", query,
                        BatchProductionPlanning.WORK_LIMIT, probe.steps, published.orElse(null), "", false));
                if (checkpoint != null) published.ifPresent(checkpoint);
                throw YIELD;
            }
            scope.finished++;
            if (calculation instanceof PortfolioCalculation portfolio && (checkpoint != null || scope.review == null)) {
                // Only the named domestic baseline supersedes the first comparison.
                // Counterfactuals contribute cost, never a new retry position.
                scope.review = portfolio.fullDemand();
                scope.pendingTail = portfolio.tail();
                scope.assessment = portfolio.result().assessment();
            }
            Finished<T> finished;
            try { finished = new Finished<>(calculation.result(), null); }
            catch (ProductionPlanningIncomplete failure) { finished = new Finished<>(null, failure); }
            scope.assessments.put(query, finished);
            if (probe != null) scope.emit(new Evidence(probe.id, parent, "RESULT", query,
                    BatchProductionPlanning.WORK_LIMIT, probe.steps, finished.value(),
                    finished.failure() == null ? "" : finished.failure().reason() + ":" + finished.failure().getMessage(), true));
            return finished.result();
        } finally { scope.currentProbe = parent; }
    }
}
