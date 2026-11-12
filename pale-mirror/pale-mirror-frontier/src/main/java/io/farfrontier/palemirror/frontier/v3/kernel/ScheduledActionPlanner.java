package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEvent;

import java.util.List;
import java.util.Set;

/**
 * Pure policy for a due action. A no-op must still be represented by an accepted event. The
 * kernel normally appends {@link ScheduleEffect.Consumed}; a planner that has discovered its
 * own action obsolete may instead emit one matching {@link ScheduleEffect.Cancelled},
 * {@link ScheduleEffect.Consumed}, or {@link ScheduleEffect.Rescheduled} event.
 */
@FunctionalInterface
public interface ScheduledActionPlanner<S> {
    List<ProposedEvent> plan(S state, ScheduledAction action);

    /** Batches host dispatch only. Canonical action order and admission are unchanged. */
    default ScheduledDispatchTurn openDispatchTurn() { return () -> { }; }

    /** Pure hosts retain canonical ready order. Native hosts may arbitrate the
     * bounded ready heads by CPU service, independently of worker accounting. */
    default ScheduledApplicationTurn applicationTurn(List<ScheduledApplicationTurn.Candidate> ready) {
        return ScheduledApplicationTurn.inline(ready.getFirst());
    }
    /** Inline deterministic hosts need no asynchronous execution address. */
    default boolean arbitratesApplications() { return false; }

    /** A held action may become runnable after its original due instant. */
    default List<ProposedEvent> plan(S state, ScheduledAction action, SimInstant currentInstant) {
        return plan(state, action);
    }

    default java.util.Optional<ScheduledPreparation> preparation(S state, ScheduledAction action, SimInstant instant) {
        return java.util.Optional.empty();
    }

    /** Opt-in advice has no event authority and cannot freeze the global timeline. */
    default java.util.Optional<ScheduledAdvisory<S>> advice(S state, ScheduledAction action, SimInstant instant) {
        return java.util.Optional.empty();
    }
    /** Host capacity only, never business permission. False parks an advisory admission without spending repeated work. */
    default boolean adviceAvailable() { return true; }
    /** Read-only technical capacity for this declared computation. Hosts may
     * retain only the execution address, never its captured world/decision.
     * A false result parks the action until that lane can admit it. */
    default java.util.function.BooleanSupplier adviceCapacity(ScheduledAdvisory<S> advice) {
        return this::adviceAvailable;
    }
    /** Empty means bounded host capacity is busy; the original action remains due. */
    default java.util.Optional<ScheduledAdviceCalculation<S>> beginAdvice(ScheduledAdvisory<S> advice) {
        var result = advice.prepare();
        return java.util.Optional.of(new ScheduledAdviceCalculation<>() {
            @Override public boolean ready() { return true; }
            @Override public java.util.Optional<ScheduledAdvisory.Completion<S>> poll() { return java.util.Optional.of(result); }
        });
    }
    default ScheduledCalculation beginPreparation(ScheduledPreparation preparation) {
        return ScheduledCalculation.immediate(() -> preparation.prepare().get());
    }

    /** The default host executes inline; asynchronous hosts may isolate explicitly declared preparation. */
    default ScheduledCalculation begin(S state, ScheduledAction action, SimInstant instant) {
        var preparation = preparation(state, action, instant);
        return ScheduledCalculation.immediate(() -> preparation.map(value -> value.prepare().get())
                .orElseGet(() -> plan(state, action, instant)));
    }

    /** Canonical owner-declared hold; excludes work before budget admission without changing its deadline. */
    default boolean held(S state, ScheduledAction action) { return false; }

    /** The producer's worker owns business admission for every live branch of
     * this action. Missing work must have an explicit bounded Ready retirement. */
    default boolean admissionInPreparation(ScheduledAction action) { return false; }

    /** A common calculation dependency can block dispatch without invoking
     * business policy. It must retain its exact generation and readiness source. */
    default java.util.Optional<ScheduledHold<S>> technicalHold(S state, ScheduledAction action, SimInstant at) {
        return java.util.Optional.empty();
    }

    /** Optional complete owner-declared validity proof, not an inferred dependency list. */
    default java.util.Optional<ScheduledHold<S>> holdProof(S state, ScheduledAction action) {
        return java.util.Optional.empty();
    }

    /** Producer-owned deterministic admission cost, independent of observed host timings. */
    default int admissionWeight(S state, ScheduledAction action) { return action.weight(); }

    /** Nonempty keys allow a held action to leave the runnable index until one owner changes. */
    default Set<SubjectId> holdWakeKeys(S state, ScheduledAction action) { return Set.of(); }

    /** Derived wake signals from an accepted domain transition; they are not new canonical events. */
    default Set<SubjectId> wakeKeys(S previous, S next, FrontierEvent event) { return Set.of(); }

    /** Domain-declared review requests recorded in the input-changing transaction.
     * Called once on the completed batch; replay uses the recorded effects. */
    default List<ScheduledAction> reconsideredBy(S previous, S next, SimInstant instant) { return List.of(); }

    /**
     * Exact pending actions retired by the owning domain transition. The kernel records
     * ordinary cancellation events in the same WAL transaction, before reference validation.
     * This is not permission to discard arbitrary dangling references or repair recovery.
     */
    default List<ScheduledAction> retiredBy(S previous, S next,
            io.farfrontier.palemirror.frontier.v3.api.FrontierEvent event,
            java.util.function.Supplier<List<ScheduledAction>> pending) {
        return List.of();
    }
}
