package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Business admission runs in its settlement turn. Existing exact policy
 * fallbacks remain explicit migration debt; a refusal never invokes that lane. */
final class ResidentActivityOwnerAdvice {
    private ResidentActivityOwnerAdvice() { }

    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,
            ScheduledAction action, SimInstant at) {
        if (!action.equals(ResidentActivityProcess.review(action.subject(), action.dueAt().ticks())) || at.compareTo(action.dueAt()) < 0)
            throw new IllegalArgumentException("resident admission has a foreign action or clock");
        var resident = snapshot.humanPopulation().resident(action.subject());
        if (resident == null) return Optional.empty();
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, resident.settlementId());
        return Optional.of(ScheduledAdvisory.sliced(owner, new java.util.function.Supplier<>() {
            private ScheduledAdvisory<FrontierWorldState> selected;
            private ScheduledAdvisory.Completion<FrontierWorldState> completed;
            private boolean initialized;
            @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> get() {
                if (completed != null) return Optional.of(completed);
                if (!initialized) {
                    initialized = true;
                    var admission = ResidentActivityProcess.admission(snapshot, action);
                    if (admission instanceof ResidentActivityAdmission.Waiting waiting) {
                        completed = ScheduledAdvisory.Completion.waiting(ResidentActivityProcess.preparedAdmissionHold(snapshot, action, waiting));
                        return Optional.of(completed);
                    }
                    selected = ResidentServiceExitAdvice.capture(snapshot, action, at)
                            .or(() -> ResidentMealSelectionAdvice.capture(snapshot, action, at)).orElse(null);
                    if (selected != null && !owner.equals(selected.executionOwner()))
                        throw new IllegalArgumentException("resident choice changed its declared settlement owner");
                    if (selected == null) {
                        completed = (current, now) -> {
                            if (current.bootstrap() != snapshot.bootstrap() || now.compareTo(at) < 0
                                    || !resident.equals(current.humanPopulation().resident(action.subject()))) return Optional.empty();
                            // This still requires exact policy preparation. Recheck
                            // business admission there, never in the host classifier.
                            return Optional.of(() -> {
                                var currentAdmission = ResidentActivityProcess.admission(current, action);
                                var events = currentAdmission instanceof ResidentActivityAdmission.Waiting
                                        ? List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Rescheduled(action.id(), action)))
                                        : ResidentActivityProcess.plan(current, action, now.ticks());
                                return () -> events;
                            });
                        };
                        return Optional.of(completed);
                    }
                }
                var result = selected.advance();
                result.ifPresent(value -> completed = value);
                return result;
            }
        }));
    }
}
