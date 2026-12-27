package io.farfrontier.palemirror.frontier.v3.model.security;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import java.util.*;

/** When a guard may turn in, and what gets one out of bed. The household decides about sleep; this states the needs of the watch. */
public final class GuardRelief {
    /** A relief that does not come is not waited for longer than this. */
    static final long PATIENCE_TICKS = 1_000;
    private GuardRelief() { }

    public static Optional<GuardShift> shift(GuardRecruitmentState security, SubjectId actor) {
        return duty(security, actor).flatMap(GuardDuty::shift);
    }
    /** Only the guards of the current shift are sent to a new post; the others hold theirs until they turn in. */
    public static boolean onWatch(GuardDuty duty, FrontierRuleset.ResidentLife life, long tick) {
        return duty.shift().isEmpty() || life.rest().isEmpty() || hours(duty, life).at(tick) == RestTimetable.Hours.DUTY;
    }
    /** True while the watch needs this guard awake: danger is near, or the guards of the next shift are still in bed. */
    public static boolean needs(GuardRecruitmentState security, SettlementActivityState household, SubjectId actor, FrontierRuleset.ResidentLife life,
            SecurityRules rules, long tick) {
        var duty = duty(security, actor).orElse(null);
        if (duty == null) return false;
        var person = Optional.ofNullable(household.people().get(actor)); var rest = person.flatMap(SettlementActivityState.Person::rest);
        boolean asleep = rest.filter(HouseholdRest::sleeping).isPresent();
        // Nobody can be kept up for ever: an exhausted guard lies down even in danger and is not roused until fit to stand.
        if (life.rest().isPresent() && person.flatMap(SettlementActivityState.Person::fatigue).map(fatigue -> fatigue.through(tick, life.rest().orElseThrow()).restUnits())
                .filter(units -> units < (asleep ? life.rest().orElseThrow().veryTiredBelowUnits() : 1)).isPresent()) return false;
        if (alarm(security, rules, tick)) return true;
        // Once in bed a guard sleeps the shift's hours out; the timetable alone calls to the next watch.
        if (rest.isPresent()) return false;
        if (duty.shift().isEmpty() || life.rest().isEmpty()) return false;
        var own = hours(duty, life);
        if (own.sinceDuty(tick) > PATIENCE_TICKS) return false;
        return security.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty).filter(other -> other.shift().isPresent() && !other.id().equals(duty.id()))
                .filter(other -> hours(other, life).at(tick) == RestTimetable.Hours.DUTY)
                .anyMatch(other -> Optional.ofNullable(household.people().get(other.execution().actorId())).flatMap(SettlementActivityState.Person::rest).filter(HouseholdRest::occupies).isPresent());
    }
    /** Every guard comes out when an enemy has been seen lately or is being answered. */
    public static boolean alarm(GuardRecruitmentState security, SecurityRules rules, long tick) {
        var home = security.owner().subject();
        return !security.security().responsesIn(home).isEmpty()
                || security.security().contactsIn(home).stream().anyMatch(contact -> contact.current(tick, rules.investigationTicks()));
    }
    private static RestTimetable hours(GuardDuty duty, FrontierRuleset.ResidentLife life) {
        return RestTimetable.of(duty.execution().actorId(), duty.shift(), life.dayTicks(), life.rest().orElseThrow());
    }
    private static Optional<GuardDuty> duty(GuardRecruitmentState security, SubjectId actor) {
        return security.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty).filter(duty -> duty.execution().actorId().equals(actor)).findFirst();
    }
}
