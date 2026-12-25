package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntBiFunction;

/** Decorates an explicitly registered review capability; the kernel knows no business families. */
final class ScheduledReviewAdmission {
    private ScheduledReviewAdmission() { }
    static FrontierScheduledPlanner policyReview(FrontierScheduledPlanner delegate) {
        return policyReview(delegate, (state, action) -> 1);
    }
    static FrontierScheduledPlanner coalescedReview(FrontierScheduledPlanner delegate) {
        return coalescedReview(delegate, (state, action) -> 1);
    }
    /** One current completion, with expensive alternative calculation owned by
     * its bounded advisory capability rather than charged to every exact poll. */
    static FrontierScheduledPlanner coalescedContinuation(FrontierScheduledPlanner delegate) {
        return decorate(delegate, true, delegate::admissionWeight);
    }
    static FrontierScheduledPlanner policyReview(FrontierScheduledPlanner delegate,
            ToIntBiFunction<FrontierWorldState, ScheduledAction> workUnits) {
        return decorate(delegate, false, reviewWeight(delegate, workUnits));
    }
    static FrontierScheduledPlanner coalescedReview(FrontierScheduledPlanner delegate,
            ToIntBiFunction<FrontierWorldState, ScheduledAction> workUnits) {
        return decorate(delegate, true, reviewWeight(delegate, workUnits));
    }
    /** Preparation capability without changing semantic priority, weight or coalescing. */
    static FrontierScheduledPlanner detached(FrontierScheduledPlanner delegate) {
        return decorate(delegate, delegate.acceptsReconsideration(), delegate::admissionWeight);
    }
    private static ToIntBiFunction<FrontierWorldState, ScheduledAction> reviewWeight(FrontierScheduledPlanner delegate,
            ToIntBiFunction<FrontierWorldState, ScheduledAction> workUnits) {
        return (state, action) -> {
            int units = workUnits.applyAsInt(state, action);
            if (units < 1) throw new IllegalArgumentException("review owner declared nonpositive work");
            var policy = state.bootstrap().ruleset().execution();
            // Saturate just above half a turn: two largest reviews cannot
            // batch together, while cheap independent actions retain headroom.
            // Admission never drops alternatives or changes consent.
            int largestReview = policy.maxWeight() / 2 + 1;
            int cost = (int) Math.min(largestReview, (long) units * policy.policyReviewWeight());
            return Math.max(Math.max(action.weight(), delegate.admissionWeight(state, action)),
                    Math.max(policy.policyReviewWeight(), cost));
        };
    }
    private static FrontierScheduledPlanner decorate(FrontierScheduledPlanner delegate, boolean coalescible,
            ToIntBiFunction<FrontierWorldState, ScheduledAction> workUnits) {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) { return delegate.plan(state, action); }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant instant) { return delegate.plan(state, action, instant); }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation> preparation(
                    FrontierWorldState state, ScheduledAction action, SimInstant instant) {
                var declared = delegate.preparation(state, action, instant);
                // A checked publication has no detached route calculation.
                // Ordinary work retains the registered route-capture protocol.
                if (declared.orElse(null) instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation.Ready ready)
                    return java.util.Optional.of(ready);
                return java.util.Optional.of(PedestrianPlanningContinuations.prepare(action, () -> delegate.plan(state, action, instant)));
            }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                    FrontierWorldState state, ScheduledAction action, SimInstant instant) { return delegate.advice(state, action, instant); }
            @Override public boolean held(FrontierWorldState state, ScheduledAction action) { return delegate.held(state, action); }
            @Override public boolean admissionInPreparation(ScheduledAction action) { return delegate.admissionInPreparation(action); }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>>
                    technicalHold(FrontierWorldState state, ScheduledAction action, SimInstant at) { return delegate.technicalHold(state, action, at); }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledHold<FrontierWorldState>>
                    holdProof(FrontierWorldState state, ScheduledAction action) { return delegate.holdProof(state, action); }
            @Override public int admissionWeight(FrontierWorldState state, ScheduledAction action) {
                return workUnits.applyAsInt(state, action);
            }
            @Override public boolean acceptsReconsideration() { return coalescible; }
            @Override public Set<SubjectId> wakeDependencies(FrontierWorldState state, ScheduledAction action) { return delegate.wakeDependencies(state, action); }
            @Override public java.util.Optional<java.util.function.Supplier<List<ProposedEvent>>> recoveryPlan(
                    FrontierWorldState state, ScheduledAction action, SimInstant instant) { return delegate.recoveryPlan(state, action, instant); }
        };
    }
}
