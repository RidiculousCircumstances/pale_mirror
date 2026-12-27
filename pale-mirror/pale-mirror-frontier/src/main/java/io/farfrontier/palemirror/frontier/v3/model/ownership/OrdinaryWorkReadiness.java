package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.rest.RestTimetable;
import java.util.Collection;
import java.util.Optional;

/** Shared resident-life gate for speculative worker selection and final work
 * review. This owns no task, stock, appointment or activity grant. */
public final class OrdinaryWorkReadiness {
    private OrdinaryWorkReadiness() { }
    public enum Reason { PERMITTED, OUTSIDE_WORK_WINDOW, HOUSEHOLD_MEMBER_NOT_OBSERVED, MEAL_IN_PROGRESS, ASLEEP, NEEDS_SLEEP }
    /** Whether the settlement works now, who the person is, and whether they should be in bed instead. */
    public record Admission(boolean open, Optional<SettlementActivityState.Person> member, boolean sleepy) {
        public boolean checked() { return member.isPresent() && open; }
        public Reason reason() {
            return !open ? Reason.OUTSIDE_WORK_WINDOW
                    : member.isEmpty() ? Reason.HOUSEHOLD_MEMBER_NOT_OBSERVED
                    : member.orElseThrow().meal().isPresent() ? Reason.MEAL_IN_PROGRESS
                    : member.orElseThrow().sleep().filter(HouseholdSleep::occupies).isPresent() ? Reason.ASLEEP : sleepy ? Reason.NEEDS_SLEEP : Reason.PERMITTED;
        }
        public boolean permitted() { return reason() == Reason.PERMITTED; }

        public Observation observe(FrontierRuleset rules, ResidentProfile person, FungibleResourceLedger stock,
                Collection<ContainerRecord> containers, long tick) {
            boolean hungry = checked() && member.orElseThrow().nutrition()
                    .accrueThrough(tick, rules.residentLife(), person.characteristics().effectiveMetabolismPermille(tick))
                    .wantsFood(rules.residentLife());
            boolean absent = hungry && ResidentMealOpportunity.foodStockAbsent(stock, person.settlementId(), person.id(),
                    rules.residentLife().foods(), containers);
            return new Observation(this, hungry, absent);
        }
    }
    /** Same clock predicate for execution and explanation before any worker exists. */
    public static OwnerAdmissionDecision workWindow(FrontierRuleset.ResidentLife rules, CanonicalOwnerId owner, long revision, long tick) {
        var schedule = SettlementDailySchedule.from(rules);
        if (schedule.admitsWork(tick)) return OwnerAdmissionDecision.permitted(tick);
        var wait = new OwnerWait(new OwnerReviewDependency(new OwnerVersionDependency(java.util.Map.of(owner, revision)),
                java.util.OptionalLong.of(schedule.workStart(tick))), OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE,
                Reason.OUTSIDE_WORK_WINDOW.name(), tick);
        return new OwnerAdmissionDecision(OwnerAdmissionDecision.State.WAITING, Reason.OUTSIDE_WORK_WINDOW.name(),
                Optional.of(wait), tick, java.util.Map.of());
    }
    public record Observation(Admission admission, boolean hungry, boolean foodStockAbsent) {
        public boolean permitted() { return admission.permitted(); }
    }
    public static Admission admission(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person, long tick) {
        if (household != null && !household.owner().subject().equals(person.settlementId()))
            throw new IllegalArgumentException("ordinary work read lost its resident household");
        var life = rules.residentLife(); var member = Optional.ofNullable(household == null ? null : household.people().get(person.id()));
        boolean sleepy = life.rest().isPresent() && member.flatMap(SettlementActivityState.Person::fatigue)
                .filter(fatigue -> RestTimetable.of(person.id(), life.dayTicks(), life.rest().orElseThrow()).sleepy(fatigue, life.rest().orElseThrow(), tick)).isPresent();
        return new Admission(SettlementDailySchedule.from(life).admitsWork(tick), member, sleepy);
    }
    /** Someone in bed, or who should be there, is offered no new work of any kind. */
    public static boolean needsSleep(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person, long tick) {
        var admission = admission(rules, household, person, tick);
        return admission.sleepy() || admission.member().flatMap(SettlementActivityState.Person::sleep).filter(HouseholdSleep::occupies).isPresent();
    }
    /** Food that is really there comes before bed, unless the person can no longer stand. */
    public static boolean mealBeforeSleep(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person,
            FungibleResourceLedger stock, Collection<ContainerRecord> containers, long tick) {
        var observed = read(rules, household, person, stock, containers, tick);
        return observed.hungry() && !observed.foodStockAbsent() && observed.admission().member().flatMap(SettlementActivityState.Person::fatigue)
                .filter(fatigue -> fatigue.through(tick, rules.residentLife().rest().orElseThrow()).restUnits() > 0).isPresent();
    }
    public static Observation read(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person,
            FungibleResourceLedger stock, Collection<ContainerRecord> containers, long tick) {
        return admission(rules, household, person, tick).observe(rules, person, stock, containers, tick);
    }
}
