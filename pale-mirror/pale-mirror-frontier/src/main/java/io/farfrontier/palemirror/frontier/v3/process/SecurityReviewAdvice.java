package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** All response alternatives, including no available defender, belong to the home actor. */
final class SecurityReviewAdvice {
    private SecurityReviewAdvice() { }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                throw new IllegalArgumentException("security review requires its execution instant");
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                return SecurityProcessModule.review(state, action, at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                if (!SecurityReview.at(action.subject(), action.dueAt().ticks()).equals(action) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future security review");
                FrontierWorldStateSupport.settlement(state.bootstrap(), action.subject());
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, action.subject());
                return Optional.of(ScheduledAdvisory.owned(owner, ScheduledAdviceService.RESPONSIVE, ScheduledExecutionUrgency.COMBAT, () -> {
                    var selected = SecurityAllocation.prepare(SecurityAllocation.inputs(state, action.subject(), at.ticks()), at.ticks());
                    return new ScheduledAdvisory.Completion<>() {
                        private String rejection = "NONE";
                        @Override public String rejectionReason() { return rejection; }
                        private Optional<ScheduledPreparation> reject(String reason) { rejection = reason; return Optional.empty(); }
                        @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current, SimInstant now) {
                            if (current.bootstrap() != state.bootstrap()) return reject("SECURITY_BOOTSTRAP");
                            if (!selected.timeValid(now.ticks())) return reject("SECURITY_KNOWLEDGE_WINDOW");
                            if (!selected.matches(current, now.ticks())) return reject("SECURITY_LOCAL_INPUTS");
                            rejection = "NONE";
                            return Optional.of(new ScheduledPreparation.Ready(() -> SecurityProcessModule.selectedReview(action, selected, now.ticks())));
                        }
                    };
                }));
            }
        };
    }
}
