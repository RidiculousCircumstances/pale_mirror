package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
/** Owner-addressed guard work, not a per-tick actor poll. */
public final class GuardContinuation {
    public static final String REVIEW = "frontier.guard.review", PROGRESS = "frontier.guard.progress";
    /** The same declared response keeps its urgency through goal choice, route
     * preparation, external waits and publication. Peaceful patrol is ordinary. */
    public static ScheduledExecutionUrgency urgency(FrontierWorldState state,GuardDuty duty) {
        return state.combat().pending().containsKey(duty.id()) || state.combat().ranged().pending().containsKey(duty.id())
                || state.combat().maneuverOpen(duty.id()) || state.security().response(duty.id()).isPresent()
                || duty.mission().flatMap(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::response).isPresent()
                ?ScheduledExecutionUrgency.COMBAT:ScheduledExecutionUrgency.ORDINARY;
    }
    public static ScheduledAction review(SubjectId home, long tick) {
        return new ScheduledAction(new ScheduleId("schedule:guard-review-" + home.value().replace(':', '-')),
                new SimInstant(tick), 1, home, REVIEW, 1);
    }
    public static ScheduledAction progress(SubjectId duty, long tick) {
        return new ScheduledAction(new ScheduleId("schedule:guard-progress-" + duty.value().replace(':', '-')),
                new SimInstant(tick), 1, duty, PROGRESS, 1);
    }
    public static ProposedEvent wake(SubjectId duty, long tick) {
        return new ProposedEvent(duty, new ScheduleEffect.ReconsiderationRequested(progress(duty, tick + 1)));
    }
    private GuardContinuation() { }
}
