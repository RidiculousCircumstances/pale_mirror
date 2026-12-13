package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import java.util.function.Supplier;

/** Disposable continuation of one pure economic invocation over captured inputs.
 * Completed assessments replay exactly; an unfinished optimizer retains its model
 * and phase. Neither a yield nor an UNKNOWN result creates canonical effects. */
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
    /** Replay retains the immutable outcome, not a finished native optimizer's
     * model, solver response and captured search state. A terminal optional
     * refusal must replay too, without restarting that search. */
    private record Finished<T>(T value, ProductionPlanningIncomplete failure) implements Calculation<T> {
        @Override public boolean advance() { return true; }
        @Override public boolean complete() { return true; }
        @Override public T result() { if (failure != null) throw failure; return value; }
        @Override public String nextPhase() { return "COMPLETE"; }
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
        scope.publishedStage = stage;
        scope.stagedPublication = value;
        scope.observer.accept(value);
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
     * At most one previously unfinished CP-SAT phase runs in a visit. */
    public <T> Optional<T> advance(Supplier<T> calculation) {
        if (complete || ACTIVE.get() != null) throw new IllegalStateException("invalid production continuation scope");
        visited = false; publicationCursor = 0; visits++;
        ACTIVE.set(this);
        try {
            var result = Objects.requireNonNull(calculation.get());
            complete = true; phase = "COMPLETE"; assessments.clear(); preparations.clear(); values.clear();
            return Optional.of(result);
        } catch (Yield ignored) {
            return Optional.empty();
        } catch (RuntimeException | Error failure) {
            complete = true; assessments.clear(); preparations.clear(); values.clear();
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
        if (!calculation.advance()) {
            if (checkpoint != null) calculation.checkpoint().ifPresent(checkpoint);
            throw YIELD;
        }
        scope.finished++;
        Finished<T> finished;
        try { finished = new Finished<>(calculation.result(), null); }
        catch (ProductionPlanningIncomplete failure) { finished = new Finished<>(null, failure); }
        scope.assessments.put(query, finished);
        return finished.result();
    }
}
