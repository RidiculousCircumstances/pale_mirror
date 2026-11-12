package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/** Owner-issued read proof that this exact action remains held. The predicate
 * must cover every canonical/time/external dependency of the refusal. Missing
 * proof means reevaluate, never infer a reusable hold from wake addresses. */
public record ScheduledHold<S>(ScheduledAction action, Set<SubjectId> wakeKeys, Optional<SimInstant> recheckAt, Predicate<S> stillHeld) {
    public ScheduledHold {
        Objects.requireNonNull(action, "held action");
        wakeKeys = Set.copyOf(Objects.requireNonNull(wakeKeys, "hold wake keys"));
        Objects.requireNonNull(recheckAt, "hold time boundary");
        if (recheckAt.filter(boundary -> boundary.compareTo(action.dueAt()) <= 0).isPresent())
            throw new IllegalArgumentException("hold time boundary must follow its action deadline");
        Objects.requireNonNull(stillHeld, "hold validity");
    }
    /** The owner explicitly declares that passage of time cannot change this refusal. */
    public static <S> ScheduledHold<S> untimed(ScheduledAction action, Set<SubjectId> keys, Predicate<S> stillHeld) {
        return new ScheduledHold<>(action, keys, Optional.empty(), stillHeld);
    }
    /** An earlier semantic boundary invalidates the proof without consuming or
     * rebasing the canonical due action. Recovery rebuilds this disposable wait. */
    public static <S> ScheduledHold<S> until(ScheduledAction action, Set<SubjectId> keys, SimInstant boundary, Predicate<S> stillHeld) {
        return new ScheduledHold<>(action, keys, Optional.of(boundary), stillHeld);
    }
    public boolean current(S state, SimInstant at) {
        return recheckAt.map(boundary -> at.compareTo(boundary) < 0).orElse(true) && stillHeld.test(state);
    }
}
