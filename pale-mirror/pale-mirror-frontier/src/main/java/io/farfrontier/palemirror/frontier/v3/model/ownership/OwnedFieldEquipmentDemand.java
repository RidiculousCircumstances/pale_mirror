package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Cultivation declares known upcoming work; shared equipment economics supplies it. */
public final class OwnedFieldEquipmentDemand {
    private OwnedFieldEquipmentDemand() { }
    public static List<EquipmentDemand> read(FrontierRuleset rules, CultivationOwnerState field, List<ResidentProfile> living, Map<ResourceSiteKind, Long> missing, ResidentWorkPermissions permissions) {
        int workers = Math.toIntExact(Math.min(living.stream().filter(value -> value.capability(HumanCapability.AGRICULTURE) > 0).count(),
                permissions.workers(ResidentWorkKind.AGRICULTURE).size()));
        if (workers == 0) return List.of();
        var cells = new HashMap<ToolRequirement, Integer>(); var wear = new HashMap<ToolRequirement, Long>();
        var requirements = new HashMap<ToolRequirement, List<EquipmentRequirement>>(); var effort = new HashMap<ToolRequirement, Long>();
        var consumers = new HashMap<ToolRequirement, Set<String>>();
        for (var declaration : field.fields().declarations().entrySet()) {
            var cycle = field.fields().cycle(declaration.getKey()); var kind = declaration.getValue().kind(); var tool = kind.crop().harvestTool();
            boolean cropNeeded = missing.getOrDefault(kind, 0L) > 0;
            for (var cell : cycle.layout().cells()) {
                var condition = cycle.cell(cell.id());
                if (!condition.soil().cultivable() && !condition.soil().untilled()) continue;
                if (!FieldWorkDemand.allowed(cycle, cell.id(), cropNeeded) && condition.crop() != ResourceFieldCycle.Crop.GROWING) continue;
                cells.merge(tool, 1, Math::addExact);
                if (cropNeeded) {
                    var supported = consumers.computeIfAbsent(tool, ignored -> new TreeSet<>());
                    supported.add(kind.resourceKind());
                    if (kind == ResourceSiteKind.WHEAT_FIELD) supported.add(FoodCatalog.BREAD);
                }
                long labourWear = tool.wear();
                if (condition.soil().untilled()) labourWear = Math.addExact(labourWear, ResourceFieldCycle.Soil.catalog().step(condition.soil()).tool().wear());
                wear.merge(tool, labourWear, Math::addExact);
            }
            requirements.put(tool, List.copyOf(FieldEquipment.requirements(kind).alternatives().getFirst()));
            effort.merge(tool, rules.workCatalog().require(kind.resourceKind(), WorkOperation.HARVEST).workUnits(), Math::max);
        }
        var result = new ArrayList<EquipmentDemand>();
        for (var tool : cells.keySet().stream().sorted(Comparator.comparing(ToolRequirement::canonicalText)).toList())
            result.add(new EquipmentDemand("field:" + tool.canonicalText(), requirements.get(tool), Math.min(workers, cells.get(tool)),
                    Optional.of(new EquipmentDemand.Wear(wear.get(tool), Math.max(1, Math.ceilDiv(effort.get(tool), tool.wear())))),
                    EquipmentDemand.Acquisition.PRODUCE_LOCAL, consumers.getOrDefault(tool, Set.of()), Optional.empty()));
        return List.copyOf(result);
    }
}
