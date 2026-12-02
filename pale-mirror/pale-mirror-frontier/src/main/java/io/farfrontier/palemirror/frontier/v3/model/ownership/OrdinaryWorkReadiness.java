package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Collection;
import java.util.Optional;

/** Shared resident-life gate for speculative worker selection and final work
 * review. This owns no task, stock, appointment or activity grant. */
public final class OrdinaryWorkReadiness {
    private OrdinaryWorkReadiness() { }
    public record Admission(SettlementDailySchedule.Window window, Optional<SettlementActivityState.Person> member) {
        public boolean checked() { return member.isPresent() && window == SettlementDailySchedule.Window.WORK; }
        public boolean permitted() { return checked() && member.orElseThrow().meal().isEmpty(); }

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
    public record Observation(Admission admission, boolean hungry, boolean foodStockAbsent) {
        public boolean permitted() { return admission.permitted(); }
    }
    public static Admission admission(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person, long tick) {
        if (household != null && !household.owner().subject().equals(person.settlementId()))
            throw new IllegalArgumentException("ordinary work read lost its resident household");
        var window = SettlementDailySchedule.from(rules.residentLife()).windowAt(tick);
        return new Admission(window, Optional.ofNullable(household == null ? null : household.people().get(person.id())));
    }
    public static Observation read(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person,
            FungibleResourceLedger stock, Collection<ContainerRecord> containers, long tick) {
        return admission(rules, household, person, tick).observe(rules, person, stock, containers, tick);
    }
}
