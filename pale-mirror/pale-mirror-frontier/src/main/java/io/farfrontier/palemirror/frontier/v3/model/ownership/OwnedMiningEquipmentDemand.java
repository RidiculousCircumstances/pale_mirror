package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Exact admitted cuts declare their own remaining tool work, including
 * prerequisite dirt/stone. There is no unrelated stock of spare picks. */
public final class OwnedMiningEquipmentDemand {
    private OwnedMiningEquipmentDemand() { }
    private static final class Work {
        ToolRequirement tool;
        long wear, effort;
        final Set<SubjectId> sources = new HashSet<>();
        Work(ToolRequirement tool) { this.tool = tool; }
        void add(ToolRequirement operation, long units, SubjectId source) {
            tool = new ToolRequirement(tool.ability(), Math.max(tool.minimumGrade(), operation.minimumGrade()), Math.max(tool.wear(), operation.wear()));
            wear = Math.addExact(wear, operation.wear()); effort = Math.max(effort, units); sources.add(source);
        }
    }
    public static List<EquipmentDemand> read(FrontierRuleset rules, ExtractionOwnerState mines, List<ResidentProfile> living, Map<String, Long> missing) {
        int workers = Math.toIntExact(Math.min(living.stream().filter(value -> value.capability(HumanCapability.EXTRACTION) > 0).count(),
                rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers()));
        if (workers == 0) return List.of();
        // A pick services sequential weaker cuts in the same work family. The
        // catalogue gaining a wooden pick must not split that one physical use
        // into independently reserved stone/iron-cut pools.
        var work = new HashMap<String, Work>();
        for (var source : mines.sources().values()) {
            if (!OwnedMiningWork.needed(source.deposit(), missing)) continue;
            for (var cell : source.deposit().site().layout().cells()) {
                if (source.deposit().cells().get(cell.id()).disposition() != ExtractionDeposit.Disposition.PRESENT) continue;
                var tool = cell.definition().toolRequirement();
                work.computeIfAbsent(tool.ability(), ignored -> new Work(tool)).add(tool,
                        rules.workCatalog().require(cell.definition().before().kind(), WorkOperation.EXTRACT).workUnits(), source.deposit().site().id());
            }
        }
        var result = new ArrayList<EquipmentDemand>();
        for (var value : work.values().stream().sorted(Comparator.comparing(entry -> entry.tool.canonicalText())).toList())
            result.add(new EquipmentDemand("mining:" + value.tool.canonicalText(), List.of(value.tool), Math.min(workers, value.sources.size()), value.wear,
                    Math.max(1, Math.ceilDiv(value.effort, value.tool.wear()))));
        return List.copyOf(result);
    }
}
