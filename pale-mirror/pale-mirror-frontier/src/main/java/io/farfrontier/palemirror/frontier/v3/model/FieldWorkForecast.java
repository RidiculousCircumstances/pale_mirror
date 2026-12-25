package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.supply.RenewableWorkForecast;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;

/** One agriculture-owned estimate for capacity, land comparison and restart reserves.
 * Travel is a geometric cost estimate, never a path or confirmed delivery. */
final class FieldWorkForecast {
    private record PreparationCost(WorkOperation operation, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement tool, int effortPermille) { }
    private static final ImmutableKeyedInputView<SubjectId, List<ResidentProfile>> VALUATION_WORKERS =
            new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    private final FrontierBootstrap bootstrap;
    private final Map<Region, SurveyedTerrain> surveys;
    private final ResourceSiteKind kind;
    private final SettlementDailySchedule schedule;
    private final List<BlockPosition> stores;
    private final long sowTicks, harvestTicks, distanceFactor;
    private final Map<ResourceFieldCycle.Soil, Long> preparationTicks;

    /** One immutable input view per assessment, shared by every candidate cell. */
    FieldWorkForecast(FrontierWorldState state, SubjectId home, List<ResidentProfile> workers) {
        this(state, home, workers, true);
    }
    FieldWorkForecast(FrontierWorldState state, SubjectId home, List<ResidentProfile> workers, boolean equipmentBacked) {
        this(state, home, workers, equipmentBacked, storagePositions(state, home));
    }
    FieldWorkForecast(FrontierWorldState state, SubjectId home, List<ResidentProfile> workers, boolean equipmentBacked,
            List<BlockPosition> storagePositions) {
        this(state, home, workers, state.bootstrap().ruleset().fields().cultivationCrop(), equipmentBacked, storagePositions);
    }
    FieldWorkForecast(FrontierWorldState state, SubjectId home, List<ResidentProfile> workers,
            ResourceSiteKind kind, boolean equipmentBacked, List<BlockPosition> storagePositions) {
        this(state.bootstrap(), state.humanPopulation().schedule(home), workers, kind, equipmentBacked ? Optional.of(EquipmentProductiveCapacity.items(state, home, workers.stream().map(ResidentProfile::id)
                .collect(java.util.stream.Collectors.toSet()), FieldEquipment.requirements(kind))) : Optional.empty(), storagePositions);
    }
    FieldWorkForecast(FrontierBootstrap bootstrap, SettlementDailySchedule schedule, List<ResidentProfile> workers,
            ResourceSiteKind kind, List<BlockPosition> storagePositions) {
        this(bootstrap, schedule, workers, kind, Optional.empty(), storagePositions);
    }
    FieldWorkForecast(FrontierBootstrap bootstrap, SettlementDailySchedule schedule, List<ResidentProfile> workers,
            ResourceSiteKind kind, List<ExactItemStack> equipment, List<BlockPosition> storagePositions) {
        this(bootstrap, schedule, workers, kind, Optional.of(List.copyOf(equipment)), storagePositions);
    }
    private FieldWorkForecast(FrontierBootstrap bootstrap, SettlementDailySchedule schedule, List<ResidentProfile> workers,
            ResourceSiteKind kind, Optional<List<ExactItemStack>> equipmentState, List<BlockPosition> storagePositions) {
        this(bootstrap, schedule, workers, kind, equipmentState, storagePositions, Map.of());
    }
    FieldWorkForecast(FrontierBootstrap bootstrap, SettlementDailySchedule schedule, List<ResidentProfile> workers,
            ResourceSiteKind kind, Optional<List<ExactItemStack>> equipmentState, List<BlockPosition> storagePositions,
            Map<Region, SurveyedTerrain> surveys) {
        this(bootstrap, schedule, workers, kind, equipmentState, storagePositions, surveys, OptionalInt.empty());
    }
    FieldWorkForecast(FrontierBootstrap bootstrap, SettlementDailySchedule schedule, List<ResidentProfile> workers,
            ResourceSiteKind kind, Optional<List<ExactItemStack>> equipmentState, List<BlockPosition> storagePositions,
            Map<Region, SurveyedTerrain> surveys, OptionalInt prospectiveSpeed) {
        this(bootstrap, schedule, workers, workers, kind, equipmentState, storagePositions, surveys, prospectiveSpeed);
    }
    FieldWorkForecast(FrontierBootstrap bootstrap, SettlementDailySchedule schedule, List<ResidentProfile> workers,
            List<ResidentProfile> sowingWorkers, ResourceSiteKind kind, Optional<List<ExactItemStack>> equipmentState, List<BlockPosition> storagePositions,
            Map<Region, SurveyedTerrain> surveys, OptionalInt prospectiveSpeed) {
        this.surveys = Map.copyOf(surveys);
        this.kind = Objects.requireNonNull(kind); this.bootstrap = Objects.requireNonNull(bootstrap); this.schedule = Objects.requireNonNull(schedule);
        sowTicks = duration(bootstrap, equipmentState, prospectiveSpeed, kind, sowingWorkers, WorkOperation.SOW, null, 1000);
        harvestTicks = duration(bootstrap, equipmentState, prospectiveSpeed, kind, workers, WorkOperation.HARVEST, kind.crop().harvestTool(), 1000);
        var stages = new HashMap<PreparationCost, Long>();
        var preparations = new HashMap<ResourceFieldCycle.Soil, Long>();
        for (var soil : ResourceFieldCycle.Soil.catalog().soils()) if (soil.untilled()) {
            long total = ResourceFieldCycle.Soil.catalog().path(soil).stream().mapToLong(step -> stages.computeIfAbsent(new PreparationCost(step.operation(), step.tool(), step.effortPermille()),
                    key -> duration(bootstrap, equipmentState, prospectiveSpeed, kind, workers, key.operation(), key.tool(), key.effortPermille()))).reduce(0L, Math::addExact);
            preparations.put(soil, total);
        }
        preparationTicks = Map.copyOf(preparations);
        stores = List.copyOf(storagePositions);
        distanceFactor = bootstrap.ruleset().goodsTrade().supplyPlanning().sourcing()
                .map(rules -> rules.provisionalDistancePermille()).orElse(1000);
    }
    static List<ResidentProfile> workers(FrontierWorldState state, SubjectId home) {
        return workers(state, home, state.bootstrap().ruleset().fields().cultivationCrop());
    }
    static List<ResidentProfile> workers(FrontierWorldState state, SubjectId home, ResourceSiteKind kind) {
        var definition = state.bootstrap().ruleset().workCatalog().require(kind.resourceKind(), WorkOperation.HARVEST);
        var assignments = HumanAssignmentProjection.compile(state);
        var candidates = SupplyLabourCapacity.candidates(state, home, ResidentWorkKind.AGRICULTURE, definition.capability(),
                r -> assignments.assignment(r.id()).kind() == HumanAssignmentKind.FIELD_HARVEST).stream()
                .filter(r -> !assignments.assignment(r.id()).active()
                        || assignments.assignment(r.id()).kind() == HumanAssignmentKind.FIELD_HARVEST).toList();
        var equipment = EquipmentProductiveCapacity.items(state, home, candidates.stream().map(ResidentProfile::id)
                .collect(java.util.stream.Collectors.toSet()), FieldEquipment.requirements(kind));
        return candidates.stream().limit(equipment.size()).toList();
    }
    /** Shared read boundary for permitted-field wear and renewal timing. No
     * current task, body writer or production commitment is granted here. */
    record PlanningInputs(List<ResidentProfile> workers, List<BlockPosition> stores, List<Object> keys) {
        PlanningInputs { workers = List.copyOf(workers); stores = List.copyOf(stores); keys = List.copyOf(keys); }
    }
    static PlanningInputs permittedInputs(FrontierWorldState state, SubjectId home) {
        var permissions = SettlementWorkPolicy.permissions(state, home);
        var workers = permissions.workers(ResidentWorkKind.AGRICULTURE).stream()
                .filter(id -> state.actorLocations().get(id).condition().status() == ActorLifeStatus.ALIVE)
                .map(id -> state.humanPopulation().resident(id)).toList();
        var stores = state.bootstrap().ruleset().fields().crops().stream()
                .flatMap(policy -> storagePositions(state, home, policy.kind()).stream()).distinct().toList();
        var equipment = workers.isEmpty() ? List.<ExactItemStack>of() : EquipmentProductiveCapacity.items(state, home,
                workers.stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet()), FieldEquipment.requirements(state));
        var sites = state.resourceSites(); var local = sites.siteIdsIn(home);
        var keys = new ArrayList<Object>();
        Collections.addAll(keys, permissions, state.humanPopulation().schedule(home), local);
        for (var id : local) {
            var site = sites.site(id);
            // Renewal treats unknown initial soil differently from an established field.
            keys.add(site.phase()); keys.add(site.growthEpoch() == 0); keys.add(sites.cycle(id));
        }
        keys.addAll(workers); keys.addAll(stores); keys.addAll(equipment);
        return new PlanningInputs(workers, stores, keys);
    }
    static List<BlockPosition> storagePositions(FrontierWorldState state, SubjectId home) {
        return storagePositions(state, home, state.bootstrap().ruleset().fields().cultivationCrop());
    }
    static List<BlockPosition> storagePositions(FrontierWorldState state, SubjectId home, ResourceSiteKind kind) {
        var participant = state.companies().goodsTrade().participants().participants().get(home);
        return GoodsParticipantStorage.positions(state, participant, kind.resourceKind());
    }
    static List<ResidentProfile> valuationWorkers(FrontierWorldState state, SubjectId home) {
        return valuationWorkers(state, home, state.bootstrap().ruleset().fields().cultivationCrop());
    }
    static List<ResidentProfile> valuationWorkers(FrontierWorldState state, SubjectId home, ResourceSiteKind kind) {
        var keys = new ArrayList<>(SupplyLabourCapacity.potentialInputs(state, home)); keys.add(kind);
        return VALUATION_WORKERS.get(state.bootstrap(), home, keys, () -> {
            var definition = state.bootstrap().ruleset().workCatalog().require(kind.resourceKind(), WorkOperation.HARVEST);
            return SupplyLabourCapacity.potential(state, home, ResidentWorkKind.AGRICULTURE, definition.capability());
        });
    }
    boolean productive(FieldSupplyCapacity.Cell cell) {
        return FieldAgronomy.yield(bootstrap,cell.kind(),cell.crop(),surveys)>0;
    }
    RenewableWorkForecast.Source source(FieldSupplyCapacity.Cell cell) {
        if (cell.kind() != kind) throw new IllegalArgumentException("crop forecast received a different field crop");
        var condition = cell.condition();
        boolean planted = condition.crop() == ResourceFieldCycle.Crop.MATURE || condition.crop() == ResourceFieldCycle.Crop.GROWING;
        long growthStage = Math.multiplyExact(FieldAgronomy.growthPeriods(bootstrap, cell.crop(), surveys),
                bootstrap.ruleset().cadence().resourceGrowthStageInterval());
        int yield = FieldAgronomy.yield(bootstrap, kind, cell.crop(), surveys);
        long travel = travel(cell.crop(), yield);
        long sow = Math.addExact(sowTicks, travel);
        return new RenewableWorkForecast.Source(yield,
                planted ? 0 : Math.addExact(sow, preparationTicks.getOrDefault(condition.soil(), 0L)),
                Math.addExact(harvestTicks, travel),
                Math.multiplyExact(ResourceSiteLifecycle.MATURE_STAGE - condition.growthStage(), growthStage),
                Math.multiplyExact(ResourceSiteLifecycle.MATURE_STAGE, growthStage), sow, planted, cell.renew(),
                planted || !condition.soil().untilled() ? 0 : ResourceFieldCycle.Soil.catalog().path(condition.soil()).stream()
                        .mapToLong(step -> step.tool().wear()).reduce(0, Math::addExact), kind.crop().harvestTool().wear());
    }
    /** Potential recurring output, independent of current growth stage.
     * This is not a dated release or a reservation of shared workers. */
    io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate renewal(FieldSupplyCapacity.Cell cell) {
        if (SupplyPlanningWindow.dailyWork(schedule) == 0)
            return io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO;
        var source = source(cell);
        long period = Math.addExact(source.fullGrowth(), SupplyPlanningWindow.completionDelay(schedule,
                Math.addExact(source.harvest(), source.repeatPreparation())));
        return io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.of(source.yield(), period);
    }
    /** Same per-unit labour used by the dated source, without simulating growth or releases. */
    long unitLabour(FieldSupplyCapacity.Cell cell) {
        if (cell.kind() != kind) throw new IllegalArgumentException("crop valuation received a different field crop");
        int yield = FieldAgronomy.yield(bootstrap, kind, cell.crop(), surveys);
        long travel = travel(cell.crop(), yield);
        long sow = Math.addExact(sowTicks, travel);
        boolean planted = cell.condition().crop() == ResourceFieldCycle.Crop.MATURE
                || cell.condition().crop() == ResourceFieldCycle.Crop.GROWING;
        long preparation = planted ? 0 : Math.addExact(sow, preparationTicks.getOrDefault(cell.condition().soil(), 0L));
        return Math.ceilDiv(Math.addExact(Math.addExact(harvestTicks, travel),
                Math.max(preparation, cell.renew() ? sow : 0)), yield);
    }
    long lead(FieldSupplyCapacity.Cell cell) {
        var source = source(cell);
        if (SupplyPlanningWindow.dailyWork(schedule) == 0) return Long.MAX_VALUE;
        return Math.addExact(source.remainingGrowth(), SupplyPlanningWindow.completionDelay(schedule,
                Math.addExact(source.preparation(), source.harvest())));
    }
    private static long duration(FrontierBootstrap bootstrap, Optional<List<ExactItemStack>> equipmentState, OptionalInt prospectiveSpeed, ResourceSiteKind kind, List<ResidentProfile> workers, WorkOperation operation,
            io.farfrontier.palemirror.frontier.v3.model.tooling.ToolRequirement requirement, int effortPermille) {
        var catalog = bootstrap.ruleset().workCatalog(); var definition = catalog.require(kind.resourceKind(), operation);
        int speed = workerSpeed(bootstrap, kind, workers, operation);
        if (requirement != null && !workers.isEmpty()) {
            final int workerSpeed = speed;
            if (prospectiveSpeed.isPresent()) {
                speed = io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate.combine(workerSpeed, prospectiveSpeed.getAsInt());
            } else if (equipmentState.isPresent()) {
                var equipment = equipmentState.orElseThrow();
                speed = equipment.stream().mapToInt(item -> io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate.speedPermille(
                        workerSpeed, bootstrap.ruleset().tools(), item, requirement)).min().orElse(speed);
            } else speed = bootstrap.ruleset().tools().definitions().values().stream().filter(tool -> tool.supports(requirement))
                    .mapToInt(tool -> Math.toIntExact(Math.max(1, (long) workerSpeed * tool.speedPermille() / 1000))).min().orElse(speed);
        }
        return Math.ceilDiv(Math.multiplyExact(Math.ceilDiv(Math.multiplyExact(definition.workUnits(), effortPermille), 1000), 1000L), speed);
    }
    static int workerSpeed(FrontierBootstrap bootstrap, ResourceSiteKind kind, List<ResidentProfile> workers, WorkOperation operation) {
        var catalog = bootstrap.ruleset().workCatalog(); var definition = catalog.require(kind.resourceKind(), operation);
        return workers.stream().mapToInt(worker -> ResidentWorkStatistics.speedPermille(worker, definition, catalog))
                .min().orElse(catalog.minSpeedPermille());
    }
    private long travel(BlockPosition crop, int yield) {
        long distance = stores.stream()
                .mapToLong(p -> Math.abs((long) p.x() - crop.x()) + Math.abs((long) p.y() - crop.y())
                        + Math.abs((long) p.z() - crop.z())).min().orElse(0);
        long roundTrip = Math.ceilDiv(Math.multiplyExact(Math.multiplyExact(distance, 2), distanceFactor), 1000);
        // Adjacent-cell walking plus the cell's share of a full hand's return trip.
        long edges = Math.addExact(1, Math.ceilDiv(Math.multiplyExact(roundTrip, yield), 64));
        return Math.multiplyExact(edges, bootstrap.ruleset().resourceHarvestColdTravelTicksPerEdge());
    }
}
