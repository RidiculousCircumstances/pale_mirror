package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.rest.RestTimetable;
import java.util.Collection;
import java.util.Optional;

/** Shared resident-life gate for speculative worker selection and final work
 * review. This owns no task, stock, appointment or activity grant. */
public final class OrdinaryWorkReadiness {
    private OrdinaryWorkReadiness() { }
    public enum Reason { PERMITTED, OUTSIDE_WORK_WINDOW, HOUSEHOLD_MEMBER_NOT_OBSERVED, MEAL_IN_PROGRESS, RESTING, NEEDS_REST }
    /** Whether the settlement works now, who the person is, and whether sleep or time off comes first. */
    public record Admission(boolean open, Optional<SettlementActivityState.Person> member, boolean needsRest) {
        public boolean checked() { return member.isPresent() && open; }
        public Reason reason() {
            return !open ? Reason.OUTSIDE_WORK_WINDOW
                    : member.isEmpty() ? Reason.HOUSEHOLD_MEMBER_NOT_OBSERVED
                    : member.orElseThrow().meal().isPresent() ? Reason.MEAL_IN_PROGRESS
                    : member.orElseThrow().rest().filter(HouseholdRest::occupies).isPresent() ? Reason.RESTING : needsRest ? Reason.NEEDS_REST : Reason.PERMITTED;
        }
        public boolean permitted() { return reason() == Reason.PERMITTED; }
        /** Wanting rest stops a person from starting work, never the work they already do: the household pauses that when they really go. */
        public boolean permits(boolean working) { return permitted() || working && reason() == Reason.NEEDS_REST; }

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
        boolean needsRest = life.rest().isPresent() && member.filter(value -> {
            var rest = life.rest().orElseThrow(); var hours = RestTimetable.of(person.id(), life.dayTicks(), rest);
            return value.fatigue().filter(fatigue -> hours.sleepy(fatigue, rest, tick)).isPresent()
                    || value.recreation().filter(recreation -> hours.wantsLeisure(recreation, false, rest, tick)).isPresent();
        }).isPresent();
        return new Admission(SettlementDailySchedule.from(life).admitsWork(tick), member, needsRest);
    }
    /** Someone asleep or at leisure, or who should be, is offered no new work of any kind. */
    public static boolean needsRest(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person, long tick) {
        var admission = admission(rules, household, person, tick);
        return admission.needsRest() || admission.member().flatMap(SettlementActivityState.Person::rest).filter(HouseholdRest::occupies).isPresent();
    }
    public static final int RESTED_PERMILLE = 1_000;
    /** How fast this person works now compared with a rested one. Tiredness is the only thing that slows them. */
    public static int fitnessPermille(FrontierRuleset rules, SettlementActivityState household, SubjectId person, long tick) {
        return rules.residentLife().rest().flatMap(rest -> Optional.ofNullable(household).map(home -> home.people().get(person)).flatMap(SettlementActivityState.Person::fatigue)
                .filter(fatigue -> tick >= fatigue.evaluatedTick()).map(fatigue -> switch (fatigue.through(tick, rest).level(rest)) {
                    case RESTED -> RESTED_PERMILLE; case TIRED -> rest.tiredWorkPermille(); case VERY_TIRED, EXHAUSTED -> rest.veryTiredWorkPermille();
                })).orElse(RESTED_PERMILLE);
    }
    /** Food that is really there comes before bed, unless the person can no longer stand. */
    public static boolean mealBeforeRest(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person,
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
