package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import java.util.*;

/** Security declares funded capability places; shared equipment coverage and
 * production choose between present weapons, manufacture and same-item repair. */
public final class OwnedGuardEquipmentDemand {
    private OwnedGuardEquipmentDemand() { }
    public static List<EquipmentDemand> read(SettlementEconomyState economy, GuardRecruitmentState security) {
        if (!economy.owner().world().equals(security.owner().world()) || !economy.owner().subject().equals(security.owner().subject()))
            throw new IllegalArgumentException("weapon demand has another settlement's security");
        int funded = Math.min(security.policy().staffingLimit(), economy.permissions().workers(ResidentWorkKind.GUARD).size());
        int ranged = security.policy().rangedTarget(funded);
        var result = new ArrayList<EquipmentDemand>();
        for (var method : CombatMethod.values()) {
            int allocated = method == CombatMethod.CROSSBOW ? ranged : funded - ranged;
            long retained = security.appointments().values().stream().filter(value -> value.duty().method() == method
                    && value.duty().phase() != GuardDuty.Phase.RETURNING && value.storedDeath().isEmpty() && value.storedRecall().isEmpty()).count();
            int count = Math.max(allocated, Math.toIntExact(retained));
            if (count > 0) result.add(new EquipmentDemand("guard-" + method.name().toLowerCase(Locale.ROOT),
                    List.of(GuardEquipment.capability(method)), count, Optional.empty(), EquipmentDemand.Acquisition.PRODUCE_LOCAL));
        }
        return List.copyOf(result);
    }
}
