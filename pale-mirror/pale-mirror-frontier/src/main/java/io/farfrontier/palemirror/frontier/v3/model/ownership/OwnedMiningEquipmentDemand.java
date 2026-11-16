package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Exact admitted cuts declare their own remaining tool work, including
 * prerequisite dirt/stone. There is no unrelated stock of spare picks. */
public final class OwnedMiningEquipmentDemand {
    private OwnedMiningEquipmentDemand() { }
    public static List<EquipmentDemand> read(FrontierRuleset rules, ExtractionOwnerState mines, List<ResidentProfile> living, Map<String, Long> missing) {
        int workers = Math.toIntExact(Math.min(living.stream().filter(value -> value.capability(HumanCapability.EXTRACTION) > 0).count(),
                rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers()));
        if (workers == 0) return List.of();
        var wear = new HashMap<ToolRequirement, Long>(); var effort = new HashMap<ToolRequirement, Long>(); var uses = new HashMap<ToolRequirement, Integer>();
        for (var source : mines.sources().values()) {
            if (source.deposit().site().layout().cells().stream().noneMatch(cell -> source.deposit().cells().get(cell.id()).disposition() == ExtractionDeposit.Disposition.PRESENT
                    && cell.definition().coldOutput().stream().anyMatch(output -> missing.getOrDefault(output.itemKind(), 0L) > 0))) continue;
            for (var cell : source.deposit().site().layout().cells()) {
                if (source.deposit().cells().get(cell.id()).disposition() != ExtractionDeposit.Disposition.PRESENT) continue;
                var tool = cell.definition().toolRequirement(); wear.merge(tool, (long) tool.wear(), Math::addExact); uses.merge(tool, 1, Math::addExact);
                effort.merge(tool, rules.workCatalog().require(cell.definition().before().kind(), WorkOperation.EXTRACT).workUnits(), Math::max);
            }
        }
        var result = new ArrayList<EquipmentDemand>();
        for (var tool : wear.keySet().stream().sorted(Comparator.comparing(ToolRequirement::canonicalText)).toList())
            result.add(new EquipmentDemand("mining:" + tool.canonicalText(), List.of(tool), Math.min(workers, uses.get(tool)), wear.get(tool),
                    Math.max(1, Math.ceilDiv(effort.get(tool), tool.wear()))));
        return List.copyOf(result);
    }
}
