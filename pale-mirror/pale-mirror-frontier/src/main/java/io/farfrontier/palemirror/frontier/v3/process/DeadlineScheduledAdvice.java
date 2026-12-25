package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import java.util.*;
import java.util.function.*;

/** Conditional publication for an explicitly deadline-clocked domain operation.
 * The producer supplies its complete immutable inputs, including negative reads.
 * This capability does not apply to a policy which must decide at publication time. */
final class DeadlineScheduledAdvice {
    private DeadlineScheduledAdvice() { }

    static <S, I> ScheduledAdvisory<S> capture(ScheduledExecutionOwner owner, S snapshot,
            ScheduledAction action, SimInstant admittedAt, Function<S, I> inputs,
            Supplier<List<ProposedEvent>> planning) {
        Objects.requireNonNull(owner); Objects.requireNonNull(snapshot);
        Objects.requireNonNull(action); Objects.requireNonNull(admittedAt);
        Objects.requireNonNull(inputs); Objects.requireNonNull(planning);
        if (admittedAt.compareTo(action.dueAt()) < 0)
            throw new IllegalArgumentException("deadline calculation admitted before its due instant");
        return ScheduledAdvisory.owned(owner, () -> {
            I captured = Objects.requireNonNull(inputs.apply(snapshot), "complete deadline inputs");
            var events = List.copyOf(planning.get());
            return new ScheduledAdvisory.Completion<S>() {
                private String rejection = "NONE";
                @Override public Optional<ScheduledPreparation> revalidate(S current, SimInstant at) {
                    // The exact due action is fenced separately by the kernel. Its
                    // domain clock remains dueAt; neither payloads nor successor
                    // deadlines are edited to match the publication clock.
                    if (at.compareTo(admittedAt) < 0) { rejection = "TIME_REVERSED"; return Optional.empty(); }
                    if (!captured.equals(inputs.apply(current))) { rejection = "INPUTS_CHANGED"; return Optional.empty(); }
                    rejection = "NONE";
                    return Optional.of(new ScheduledPreparation.Ready(() -> events));
                }
                @Override public String rejectionReason() { return rejection; }
            };
        });
    }
}
