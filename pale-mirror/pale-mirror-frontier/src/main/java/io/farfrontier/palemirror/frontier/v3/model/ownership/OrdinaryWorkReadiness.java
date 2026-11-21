package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Collection;

/** Shared resident-life gate for speculative worker selection and final work
 * review. This owns no task, stock, appointment or activity grant. */
public final class OrdinaryWorkReadiness {
    private OrdinaryWorkReadiness() { }
    public record Observation(boolean householdKnown, SettlementDailySchedule.Window window, boolean hungry, boolean foodStockAbsent, boolean mealAdmitted) {
        public boolean checked() { return householdKnown && window == SettlementDailySchedule.Window.WORK; }
        public boolean permitted() { return checked() && !mealAdmitted; }
    }
    public static Observation read(FrontierRuleset rules, SettlementActivityState household, ResidentProfile person,
            FungibleResourceLedger stock, Collection<ContainerRecord> containers, long tick) {
        var window = SettlementDailySchedule.from(rules.residentLife()).windowAt(tick);
        if (household != null && !household.owner().subject().equals(person.settlementId()))
            throw new IllegalArgumentException("ordinary work read lost its resident household");
        var activity = household == null ? null : household.people().get(person.id());
        if (activity == null || window != SettlementDailySchedule.Window.WORK) return new Observation(activity != null, window, false, false, activity != null && activity.meal().isPresent());
        boolean hungry = activity.nutrition().accrueThrough(tick, rules.residentLife(), person.characteristics().effectiveMetabolismPermille(tick)).wantsFood(rules.residentLife());
        boolean absent = hungry && ResidentMealOpportunity.foodStockAbsent(stock, person.settlementId(), person.id(), rules.residentLife().foods(), containers);
        // Stock quantity is not an executable meal. The household attempts meal
        // admission first and the authority handoff owns safe work interruption.
        // A pending/refused food route cannot hold the very work that supplies it.
        return new Observation(true, window, hungry, absent, activity.meal().isPresent());
    }
}
