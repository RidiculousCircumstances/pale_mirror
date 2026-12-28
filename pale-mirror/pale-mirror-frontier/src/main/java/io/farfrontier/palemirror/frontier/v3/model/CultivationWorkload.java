package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.model.supply.RenewableWorkForecast;
import java.util.*;

/** One captured cultivation assessment for staffing, equipment and supply candidates.
 * Upcoming admitted crops require tool renewal but do not create current labour.
 * Candidate workers and equipment needs are intentions, never execution grants. */
public record CultivationWorkload(Staffing staffing, List<ResidentProfile> potentialWorkers,
                                  List<EquipmentDemand> equipmentNeeds) {
    private static final RenewableWorkForecast.Memo RENEWAL = new RenewableWorkForecast.Memo(32);

    public record Staffing(long workTicks, int cells, int targetWorkers, Map<String, Integer> operations) {
        public Staffing { operations = Map.copyOf(operations); }
        public Staffing(long workTicks, int cells, int targetWorkers) { this(workTicks, cells, targetWorkers, Map.of()); }
    }
    /** Current execution work, distinct from potential capacity/equipment demand. */
    public record ExecutionScope(Map<SubjectId, Set<ResourceFieldLayout.CellId>> harvestCells, Set<SubjectId> activeWorkers,
            Map<SubjectId, Set<ResourceFieldLayout.CellId>> occupied) {
        public ExecutionScope(Map<SubjectId, Set<ResourceFieldLayout.CellId>> harvestCells, Set<SubjectId> activeWorkers) {
            this(harvestCells, activeWorkers, Map.of());
        }
        public ExecutionScope {
            var copy = new HashMap<SubjectId, Set<ResourceFieldLayout.CellId>>();
            harvestCells.forEach((site, cells) -> copy.put(site, Set.copyOf(cells)));
            occupied = occupied.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
            harvestCells = Map.copyOf(copy); activeWorkers = Set.copyOf(activeWorkers);
        }
        public boolean permits(SubjectId site, ResourceFieldLayout.CellId cell) { return harvestCells.getOrDefault(site, Set.of()).contains(cell); }
    }

    public CultivationWorkload {
        Objects.requireNonNull(staffing);
        potentialWorkers = List.copyOf(potentialWorkers); equipmentNeeds = List.copyOf(equipmentNeeds);
    }
    public static Map<ResourceSiteKind, List<BlockPosition>> receivingStores(FrontierRuleset rules, SubjectId home,
                                                                          Collection<ContainerRecord> containers) {
        var result = new EnumMap<ResourceSiteKind, List<BlockPosition>>(ResourceSiteKind.class);
        for (var crop : rules.fields().crops()) result.put(crop.kind(), containers.stream()
                .filter(store -> ResourceStorageSelection.permits(store, home, crop.kind().resourceKind(),
                        Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                .map(store -> store.storage().orElseThrow().endpoint().station().support()).distinct().toList());
        return Map.copyOf(result);
    }
    public static CultivationWorkload assess(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, SubjectId home, List<ResidentProfile> living,
            Map<ResourceSiteKind, Long> missing, ResidentWorkPermissions permissions,
            Map<ResourceSiteKind, List<BlockPosition>> stores, Map<Region, SurveyedTerrain> surveys) {
        return assess(bootstrap, schedule, fields, home, living, missing, permissions, stores, surveys, Optional.empty());
    }
    public static CultivationWorkload admitted(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, SubjectId home, List<ResidentProfile> living,
            Map<ResourceSiteKind, Long> missing, ResidentWorkPermissions permissions,
            Map<ResourceSiteKind, List<BlockPosition>> stores, Map<Region, SurveyedTerrain> surveys, ExecutionScope scope) {
        return assess(bootstrap, schedule, fields, home, living, missing, permissions, stores, surveys, Optional.of(scope));
    }
    private static CultivationWorkload assess(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, SubjectId home, List<ResidentProfile> living,
            Map<ResourceSiteKind, Long> missing, ResidentWorkPermissions permissions,
            Map<ResourceSiteKind, List<BlockPosition>> stores, Map<Region, SurveyedTerrain> surveys, Optional<ExecutionScope> execution) {
        var rules = bootstrap.ruleset(); var workKind = ResidentWorkKind.AGRICULTURE;
        var policy = rules.labour().entries().get(workKind);
        var workers = living.stream().filter(worker -> worker.settlementId().equals(home)
                && worker.capability(HumanCapability.AGRICULTURE) > 0).toList();
        long dailyWork = SupplyPlanningWindow.dailyWork(schedule);
        if (policy == null || workers.isEmpty() || dailyWork == 0)
            return new CultivationWorkload(new Staffing(0, 0, 0), List.of(), List.of());
        var forecasts = new EnumMap<ResourceSiteKind, FieldWorkForecast>(ResourceSiteKind.class);
        var cells = new HashMap<ToolRequirement, Integer>(); var wear = new HashMap<ToolRequirement, Long>();
        var requirements = new HashMap<ToolRequirement, List<EquipmentRequirement>>();
        var effort = new HashMap<ToolRequirement, Long>(); var consumers = new HashMap<ToolRequirement, Set<String>>();
        var operations = new TreeMap<String, Integer>();
        var renewable = new HashMap<ToolRequirement, List<RenewableWorkForecast.Source>>();
        var instrumentedWork = new HashMap<ToolRequirement, Map<Long, Long>>();
        long horizon = rules.goodsTrade().supplyPlanning().economics().map(value -> Math.multiplyExact(schedule.dayTicks(), value.horizonDays())).orElse(schedule.dayTicks());
        long readyWork = 0; int readyCells = 0;
        for (var declaration : fields.declarations().values()) {
            if (!declaration.settlementId().equals(home)) continue;
            var phase = fields.site(declaration.id()).phase();
            if (phase == ResourceSitePhase.DESTROYED || phase == ResourceSitePhase.CONFLICT) continue;
            var cycle = fields.cycle(declaration.id()); var kind = declaration.kind(); var tool = kind.crop().harvestTool();
            boolean cropNeeded = missing.getOrDefault(kind, 0L) > 0;
            for (var cell : cycle.layout().cells()) {
                var condition = cycle.cell(cell.id());
                if (execution.isPresent() && (execution.get().occupied().getOrDefault(declaration.id(), Set.of()).contains(cell.id())
                        || condition.crop() == ResourceFieldCycle.Crop.GROWING
                        || condition.crop() == ResourceFieldCycle.Crop.MATURE && !execution.orElseThrow().permits(declaration.id(), cell.id()))) continue;
                if (condition.workAccessBlocked() || cycle.pendingPlayerBreaks().containsKey(cell.id())
                        || !condition.soil().cultivable() && !condition.soil().untilled()
                        || FieldAgronomy.yield(bootstrap, kind, cell.crop(), surveys) <= 0) continue;
                boolean actionable = FieldWorkDemand.allowed(cycle, cell.id(), execution.isPresent()
                        ? execution.orElseThrow().permits(declaration.id(), cell.id()) : cropNeeded);
                if (!actionable && condition.crop() != ResourceFieldCycle.Crop.GROWING) continue;
                cells.merge(tool, 1, Math::addExact);
                long neededWear = tool.wear();
                if (condition.soil().untilled()) neededWear = Math.addExact(neededWear,
                        ResourceFieldCycle.Soil.catalog().step(condition.soil()).tool().wear());
                wear.merge(tool, neededWear, Math::addExact);
                if (cropNeeded) {
                    var supported = consumers.computeIfAbsent(tool, ignored -> new TreeSet<>());
                    supported.add(kind.resourceKind());
                    if (kind == ResourceSiteKind.WHEAT_FIELD) supported.add(FoodCatalog.BREAD);
                }
                if (fields.hasPendingCellMutation(declaration.id(), cell.id())
                        || stores.getOrDefault(kind, List.of()).isEmpty()) continue;
                var forecast = forecasts.computeIfAbsent(kind, crop -> new FieldWorkForecast(bootstrap, schedule,
                        workers, crop, Optional.empty(), stores.get(kind), surveys));
                var source = forecast.source(new FieldSupplyCapacity.Cell(cell.crop(), condition,
                        cycle.sowing().cells().contains(cell.id()), kind));
                if (execution.isEmpty() && cropNeeded) {
                    renewable.computeIfAbsent(tool, ignored -> new ArrayList<>()).add(source);
                    // Size the future equipped crew from a complete harvest
                    // wave, including currently growing cells. Today's lack
                    // of a ripe cell must not erase the upcoming tool demand.
                    var dated = instrumentedWork.computeIfAbsent(tool, ignored -> new TreeMap<>());
                    long maturity = source.planted() ? source.remainingGrowth() : Math.addExact(source.preparation(), source.fullGrowth());
                    // Whoever cuts a cell sows it again at once, and holds the tool all that time.
                    long visit = rules.labour().equipsWholeCrew() && source.renew() ? Math.addExact(source.harvest(), source.repeatPreparation()) : source.harvest();
                    if (maturity < horizon) dated.merge(maturity / schedule.dayTicks(), visit, Math::addExact);
                    if (source.preparationWear() > 0) dated.merge(0L, source.preparation(), Math::addExact);
                }
                if (!actionable) continue;
                readyWork = Math.addExact(readyWork, condition.crop() == ResourceFieldCycle.Crop.MATURE
                        ? Math.addExact(source.harvest(), source.renew() ? source.repeatPreparation() : 0) : source.preparation());
                readyCells = Math.incrementExact(readyCells);
                if (execution.isPresent()) operations.merge(kind.name() + "/" + cycle.expectedWorkOutcome(cell.id()).name(), 1, Math::addExact);
            }
            requirements.put(tool, List.copyOf(FieldEquipment.requirements(kind).alternatives().getFirst()));
            effort.merge(tool, rules.workCatalog().require(kind.resourceKind(), WorkOperation.HARVEST).workUnits(), Math::max);
        }
        boolean followsWork = execution.isPresent() && rules.labour().crewsFollowWork();
        // A crew that clears the ready cells within half a shift; those at work are part of it.
        long desired = followsWork ? Math.ceilDiv(readyWork, rules.labour().crewTicks(dailyWork))
                : Math.max(policy.targetWorkers(), Math.ceilDiv(readyWork, dailyWork));
        int target = Math.toIntExact(Math.min(Math.min(readyCells, workers.size()),
                Math.min(ResidentWorkPermissions.MAX_WORKERS_PER_KIND, desired)));
        if (followsWork) target = Math.max(target, Math.min(workers.size(), execution.orElseThrow().activeWorkers().size()));
        else if (execution.isPresent()) target = Math.min(Math.min(workers.size(), ResidentWorkPermissions.MAX_WORKERS_PER_KIND),
                target + execution.orElseThrow().activeWorkers().size());
        boolean mayStaff = rules.goodsTrade().supplyPlanning().economics().isPresent();
        long equippedTicks = rules.labour().equipsWholeCrew() ? rules.labour().crewTicks(dailyWork) : dailyWork;
        var equippedCrew = new HashMap<ToolRequirement, Integer>();
        instrumentedWork.forEach((tool, windows) -> equippedCrew.put(tool, Math.toIntExact(Math.min(Math.min(workers.size(), ResidentWorkPermissions.MAX_WORKERS_PER_KIND),
                Math.max(1, Math.max(policy.targetWorkers(), Math.ceilDiv(windows.values().stream().mapToLong(Long::longValue).max().orElse(0), equippedTicks)))))));
        int futureCrew = equippedCrew.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int limit = mayStaff ? Math.max(futureCrew, Math.max(target, Math.max(permissions.workers(workKind).size(), policy.targetWorkers())))
                : permissions.workers(workKind).size();
        var candidates = workers.stream().filter(worker -> mayStaff || permissions.permits(workKind, worker.id()))
                .sorted(Comparator.comparingInt((ResidentProfile worker) -> permissions.permits(workKind, worker.id()) ? 0 : 1)
                        .thenComparing(Comparator.comparingInt((ResidentProfile worker) -> worker.capability(HumanCapability.AGRICULTURE)).reversed())
                        .thenComparing(ResidentProfile::id)).limit(limit).toList();
        // A renewed plot can consume several uses of the same tool. The
        // dated aggregate includes its first harvest, so never add it to
        // the one-pass estimate. This does not grant a quota or a worker.
        if (!candidates.isEmpty()) rules.goodsTrade().supplyPlanning().economics().ifPresent(policyWindow -> {
            renewable.forEach((tool, sources) -> {
                int crew = Math.min(candidates.size(), sources.size());
                var curve = RENEWAL.forecast(sources, crew, schedule.dayTicks(), dailyWork, horizon).wear();
                if (!curve.isEmpty()) wear.merge(tool, curve.getLast().units(), Math::max);
            });
        });
        var equipment = new ArrayList<EquipmentDemand>();
        if (!candidates.isEmpty()) for (var tool : cells.keySet().stream().sorted(Comparator.comparing(ToolRequirement::canonicalText)).toList())
            equipment.add(new EquipmentDemand("field:" + tool.canonicalText(), requirements.get(tool), Math.min(Math.min(candidates.size(), cells.get(tool)), equippedCrew.getOrDefault(tool, candidates.size())),
                    Optional.of(new EquipmentDemand.Wear(wear.get(tool), Math.max(1, Math.ceilDiv(effort.get(tool), tool.wear())))),
                    EquipmentDemand.Acquisition.PRODUCE_LOCAL, consumers.getOrDefault(tool, Set.of()),
                    Optional.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FIELD_HARVEST)));
        return new CultivationWorkload(new Staffing(readyWork, readyCells, target, operations), candidates, equipment);
    }
}
