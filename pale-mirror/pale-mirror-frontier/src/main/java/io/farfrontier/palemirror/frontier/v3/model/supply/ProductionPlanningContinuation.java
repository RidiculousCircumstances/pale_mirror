package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import java.util.function.Supplier;

/** Disposable continuation of one pure economic invocation over captured inputs.
 * Completed assessments replay exactly; an unfinished optimizer retains its model
 * and phase. Neither a yield nor an UNKNOWN result creates canonical effects. */
public final class ProductionPlanningContinuation {
    private static final int MAX_ASSESSMENTS = 4096;
    private static final ThreadLocal<ProductionPlanningContinuation> ACTIVE = new ThreadLocal<>();
    private static final class Yield extends RuntimeException {
        private Yield() { super(null, null, false, false); }
    }
    private static final Yield YIELD = new Yield();
    private final Map<CpSatProductionPlanning.Query, CpSatProductionPlanning.Calculation> assessments = new HashMap<>();
    private boolean visited, complete;
    private volatile int visits, unique, finished;
    private volatile long reused;
    private volatile String phase = "QUEUED";
    public record Progress(int visits, int uniqueQueries, int completedQueries, long cacheHits, String phase) { }
    public Progress progress() { return new Progress(visits, unique, finished, reused, phase); }

    /** The supplier must be pure and keep the same captured inputs across visits.
     * At most one previously unfinished CP-SAT phase runs in a visit. */
    public <T> Optional<T> advance(Supplier<T> calculation) {
        if (complete || ACTIVE.get() != null) throw new IllegalStateException("invalid production continuation scope");
        visited = false; visits++;
        ACTIVE.set(this);
        try {
            var result = Objects.requireNonNull(calculation.get());
            complete = true; phase = "COMPLETE"; assessments.clear();
            return Optional.of(result);
        } catch (Yield ignored) {
            return Optional.empty();
        } catch (RuntimeException | Error failure) {
            complete = true; assessments.clear();
            throw failure;
        } finally { ACTIVE.remove(); }
    }

    static CpSatProductionPlanning.JointOutcome evaluate(CpSatProductionPlanning.Query query,
            Supplier<CpSatProductionPlanning.Calculation> create) {
        var scope = ACTIVE.get();
        if (scope == null) {
            var calculation = create.get();
            while (!calculation.advance()) { }
            return calculation.result();
        }
        var calculation = scope.assessments.get(query);
        if (calculation != null && calculation.complete()) { scope.reused++; return calculation.result(); }
        if (scope.visited) throw YIELD;
        scope.visited = true;
        if (calculation == null) {
            // Never evict the replay prefix: eviction could endlessly repeat it.
            if (scope.assessments.size() == MAX_ASSESSMENTS)
                throw new ProductionPlanningIncomplete("economic invocation exceeded its assessment capacity");
            calculation = create.get(); scope.assessments.put(query, calculation); scope.unique++;
        }
        scope.phase = query.requests().getFirst().item() + "/" + calculation.nextPhase();
        if (!calculation.advance()) throw YIELD;
        scope.finished++;
        return calculation.result();
    }
}
