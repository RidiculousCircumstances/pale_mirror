package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Cultivation declares known upcoming work; shared equipment economics supplies it. */
public final class OwnedFieldEquipmentDemand {
    private OwnedFieldEquipmentDemand() { }
    /** The economic plan can staff the field after selecting it. Existing work
     * permissions remain authoritative when admitting a real worker. */
    public static List<ResidentProfile> potentialWorkers(FrontierRuleset rules, List<ResidentProfile> living,
            ResidentWorkPermissions permissions) {
        var work = ResidentWorkKind.AGRICULTURE;
        var rule = rules.labour().entries().get(work);
        boolean mayStaff = rule != null && rules.goodsTrade().supplyPlanning().economics().isPresent();
        int permitted = permissions.workers(work).size();
        int limit = mayStaff ? Math.max(permitted, rule.targetWorkers()) : permitted;
        return living.stream().filter(worker -> worker.capability(HumanCapability.AGRICULTURE) > 0)
                .filter(worker -> mayStaff || permissions.permits(work, worker.id()))
                .sorted(Comparator.comparingInt((ResidentProfile worker) -> permissions.permits(work, worker.id()) ? 0 : 1)
                        .thenComparing(Comparator.comparingInt((ResidentProfile worker) -> worker.capability(HumanCapability.AGRICULTURE)).reversed())
                        .thenComparing(ResidentProfile::id)).limit(limit).toList();
    }
    public static List<EquipmentDemand> read(FrontierRuleset rules, CultivationOwnerState field, List<ResidentProfile> living, Map<ResourceSiteKind, Long> missing, ResidentWorkPermissions permissions) {
        int workers = potentialWorkers(rules, living, permissions).size();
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
