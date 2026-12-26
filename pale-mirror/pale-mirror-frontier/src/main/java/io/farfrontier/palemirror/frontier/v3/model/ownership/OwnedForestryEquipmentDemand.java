package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.EquipmentDemand;
import java.util.*;

/** Finite known tree work, never an arbitrary stock of spare axes. */
public final class OwnedForestryEquipmentDemand {
    private OwnedForestryEquipmentDemand() { }
    public static List<EquipmentDemand> read(FrontierRuleset rules, ForestryOwnerState forest, List<ResidentProfile> living, long missingLogs, boolean continuingIndustry) {
        if (missingLogs <= 0 && !continuingIndustry) return List.of();
        var trees = forest.sources().values().stream().filter(value -> value.tree().remaining() > 0 && value.tree().remaining() <= rules.forestry().cargoItems())
                .sorted(Comparator.comparing(value -> value.tree().declaration().id())).toList();
        int workers = Math.toIntExact(Math.min(living.stream().filter(value -> value.capability(HumanCapability.EXTRACTION) > 0).count(),
                Math.min(rules.labour().equippedHands(ResidentWorkKind.FORESTRY, missingLogs), trees.size())));
        if (!continuingIndustry) workers = Math.toIntExact(Math.min(workers, missingLogs));
        if (workers == 0) return List.of();
        long logs = 0; int batches = 0, largest = 0;
        for (var source : trees) {
            logs = Math.addExact(logs, source.tree().remaining()); largest = Math.max(largest, source.tree().remaining()); batches++;
            if (logs >= missingLogs && batches >= workers) break;
        }
        var operation = new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement(rules.forestry().tool().ability(),
                rules.forestry().tool().minimumGrade(), Math.multiplyExact(largest, rules.forestry().tool().wear()));
        long effort = rules.forestry().harvests().stream().mapToLong(value -> rules.workCatalog().require(value.logKind(), WorkOperation.EXTRACT).workUnits()).max().orElseThrow();
        // Continuing industry retains one executable batch per worker after
        // funded current work. This is wear capacity, not an extra axe count.
        long planned = continuingIndustry ? Math.addExact(logs, Math.multiplyExact((long) workers, largest)) : logs;
        return List.of(new EquipmentDemand("forestry", List.of(operation), workers, Math.multiplyExact(planned, rules.forestry().tool().wear()),
                Math.max(1, Math.ceilDiv(effort, rules.forestry().tool().wear()))));
    }
}
