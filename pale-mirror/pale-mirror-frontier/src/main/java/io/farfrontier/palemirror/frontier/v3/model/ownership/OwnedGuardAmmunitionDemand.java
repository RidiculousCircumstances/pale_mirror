package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;

/** Security policy supplies demand only; the common production planner accounts
 * for stored, carried and promised stock exactly once. No jobs or quantities are owned here. */
public final class OwnedGuardAmmunitionDemand {
    private OwnedGuardAmmunitionDemand() { }
    public record Demand(int rangedGuards, long target) { }
    public static Demand read(FrontierRuleset rules, SettlementEconomyState economy, GuardRecruitmentState security) {
        if (!economy.owner().world().equals(security.owner().world()) || !economy.owner().subject().equals(security.owner().subject()))
            throw new IllegalArgumentException("ammunition demand has another settlement's security");
        int allocated = security.policy().rangedTarget(Math.min(security.policy().staffingLimit(), economy.guardTarget()));
        long active = security.appointments().values().stream().filter(value -> value.duty().method() == CombatMethod.CROSSBOW
                && value.duty().phase() != GuardDuty.Phase.RETURNING && value.storedDeath().isEmpty() && value.storedRecall().isEmpty()).count();
        int wanted = Math.max(allocated, Math.toIntExact(active));
        return new Demand(wanted, Math.multiplyExact((long) wanted, rules.ranged().reservePerGuard()));
    }
}
