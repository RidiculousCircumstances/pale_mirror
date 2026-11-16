package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import java.util.*;

/** Finite known tree work, never an arbitrary stock of spare axes. */
public final class OwnedForestryEquipmentDemand {
    private OwnedForestryEquipmentDemand() { }
    public static List<EquipmentDemand> read(FrontierRuleset rules, ForestryOwnerState forest, List<ResidentProfile> living, long missingLogs) {
        long logs = Math.min(missingLogs, forest.sources().values().stream().mapToLong(value -> value.tree().remaining()).sum());
        int workers = Math.toIntExact(Math.min(living.stream().filter(value -> value.capability(HumanCapability.EXTRACTION) > 0).count(),
                Math.min(rules.forestry().workersPerSettlement(), forest.sources().values().stream().filter(value -> value.tree().remaining() > 0).count())));
        workers = Math.toIntExact(Math.min(workers, logs));
        if (logs == 0 || workers == 0) return List.of();
        long effort = rules.forestry().harvests().stream().mapToLong(value -> rules.workCatalog().require(value.logKind(), WorkOperation.EXTRACT).workUnits()).max().orElseThrow();
        return List.of(new EquipmentDemand("forestry", List.of(rules.forestry().tool()), workers, Math.multiplyExact(logs, rules.forestry().tool().wear()),
                Math.max(1, Math.ceilDiv(effort, rules.forestry().tool().wear()))));
    }
}
