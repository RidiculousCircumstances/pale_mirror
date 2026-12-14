package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.*;

/** Transport of one finite field cohort's advice. Canonical jobs, cells and
 * resources stay with their owners; each ready choice precedes batch retirement. */
final class FrontierV3FieldSelectionAttempt {
    record Expected(CultivationJob job, ResourceFieldCycle cycle, SurfaceAnchor origin, long inputsRevision) {
        boolean adviceCurrent(CultivationJob current, long revision) { return applies(job, current) && inputsRevision == revision; }
        boolean current(CultivationJob current, ResourceFieldCycle currentCycle, SurfaceAnchor currentOrigin, long revision) {
            return adviceCurrent(current, revision) && cycle.equals(currentCycle) && origin.equals(currentOrigin);
        }
    }
    record Part(FrontierV3FieldSelectionAttempt attempt, Expected expected, FrontierV3FieldSelections.Choice choice) {
        SubjectId actor() { return expected.job().actor(); }
        OwnerCalculationPartDependency dependency() { return attempt.dependency(actor()); }
    }
    record Completion(List<Part> ready, boolean terminal, Optional<FrontierV3PreparationContinuation.Failure> failure,
            Set<SubjectId> missing) { }

    final long cohort, tick;
    final List<SourceProductionRequest> sourceRequests;
    private final Map<SubjectId, Expected> expected;
    private final Runnable ready;
    private final FrontierV3PreparationContinuation continuation = new FrontierV3PreparationContinuation();
    private final ConcurrentLinkedQueue<FrontierV3FieldSelections.Choice> computed = new ConcurrentLinkedQueue<>();
    private final Set<SubjectId> published = ConcurrentHashMap.newKeySet();
    private final Set<SubjectId> delivered = new HashSet<>(); // Server-thread adoption only.
    private CompletableFuture<Integer> future;
    private OwnerCalculationDependency calculation;
    private volatile boolean accepting = true;
    private boolean terminal;
    private String terminalPhase = "";

    FrontierV3FieldSelectionAttempt(long cohort, long tick, Map<SubjectId, Expected> expected, Runnable ready) {
        this(cohort, tick, expected, ready, List.of());
    }
    FrontierV3FieldSelectionAttempt(long cohort, long tick, Map<SubjectId, Expected> expected, Runnable ready, List<SourceProductionRequest> sourceRequests) {
        this.sourceRequests = List.copyOf(sourceRequests);
        this.cohort = cohort; this.tick = tick; this.expected = Map.copyOf(expected); this.ready = Objects.requireNonNull(ready);
        if (expected.isEmpty()) throw new IllegalArgumentException("field cohort has no outputs");
    }
    Set<SubjectId> actors() { return expected.keySet(); }
    Expected expected(SubjectId actor) { return Objects.requireNonNull(expected.get(actor)); }
    static boolean applies(CultivationJob prepared, CultivationJob current) {
        return prepared != null && current != null && (prepared.equals(current)
                || prepared.phase() == CultivationJob.Phase.ACKNOWLEDGE && current.phase() == CultivationJob.Phase.SELECT_CELL
                    && prepared.admission().successor().equals(current.admission().successor()) && prepared.site().equals(current.site()));
    }
    boolean delivered(SubjectId actor) { return delivered.contains(actor); }
    boolean published(SubjectId actor) { return published.contains(actor); }
    synchronized void computed(FrontierV3FieldSelections.Choice choice) {
        var actor = choice.request().actor();
        if (!accepting) return;
        if (!expected.containsKey(actor)) throw new IllegalArgumentException("field choice belongs to another cohort");
        if (!published.add(actor)) return; // One bounded transport envelope per declared part.
        computed.add(choice);
        if (accepting) ready.run();
    }
    void bind(CompletableFuture<Integer> future) {
        if (this.future != null || !(future instanceof FrontierV3CalculationFuture<?> admitted))
            throw new IllegalArgumentException("one actual admitted field calculation required");
        this.future = future; calculation = admitted.identity();
        continuation.submitted(future, "FIELD_CELL_COHORT", tick, () -> { if (accepting) ready.run(); });
    }
    OwnerCalculationPartDependency dependency(SubjectId actor) {
        if (calculation == null) throw new IllegalStateException("field calculation not admitted");
        return new OwnerCalculationPartDependency(calculation, expected(actor).job().admission().successor().toString());
    }
    OwnerWait condition(SubjectId actor) {
        return new OwnerWait(dependency(actor), OwnerWait.ExpectedResult.CALCULATION_PART, "FIELD_CELL_SELECTION", tick);
    }
    String parentPhase() { return terminal ? terminalPhase : continuation.observation().map(FrontierV3PreparationContinuation.Observation::state).orElse("NOT_ADMITTED"); }
    String phase(SubjectId actor) {
        if (published.contains(actor)) return "PART_READY";
        return continuation.observation().map(FrontierV3PreparationContinuation.Observation::state).orElse(terminal ? "PARENT_TERMINAL" : "NOT_ADMITTED");
    }
    synchronized Completion drain() {
        if (calculation == null) throw new IllegalStateException("field calculation not admitted");
        Optional<FrontierV3PreparationContinuation.Failure> failure = Optional.empty();
        // Publication and retirement share this short bounded critical section.
        // Cancellation completes a future without stopping its worker; only
        // drained envelopes count as delivery, never a published flag alone.
        if (!terminal && continuation.completed(future)) {
            var outcome = continuation.read(future);
            if (outcome instanceof FrontierV3PreparationContinuation.Result.Failed<Integer> failed) failure = Optional.of(failed.failure());
            terminalPhase = failure.map(FrontierV3PreparationContinuation.Failure::state).orElse("RESULT_READY");
            continuation.consume(future); accepting = false; terminal = true;
        }
        var parts = new ArrayList<Part>();
        FrontierV3FieldSelections.Choice choice;
        while ((choice = computed.poll()) != null) {
            delivered.add(choice.request().actor());
            parts.add(new Part(this, expected(choice.request().actor()), choice));
        }
        var missing = terminal ? new HashSet<>(expected.keySet()) : new HashSet<SubjectId>();
        missing.removeAll(delivered);
        return new Completion(List.copyOf(parts), terminal, failure, Set.copyOf(missing));
    }
    synchronized void retire() {
        accepting = false; continuation.clear();
        if (future != null) future.cancel(false);
        computed.clear();
    }
}
