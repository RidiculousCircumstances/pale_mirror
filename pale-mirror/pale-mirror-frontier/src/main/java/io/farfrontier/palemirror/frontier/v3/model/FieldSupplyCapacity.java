package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionCost;
import io.farfrontier.palemirror.frontier.v3.model.supply.RenewableWorkForecast;
import io.farfrontier.palemirror.frontier.v3.model.supply.EquipmentTimeline;
import io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity;
import java.util.*;

/** Field owner supplies finite biological capacity and labour separately; never starts work or routes. */
public final class FieldSupplyCapacity implements SupplyCapacityPort {
    public static String processId(SubjectId home, ResourceSiteKind kind) {
        return "field-capacity:" + home.value() + ":" + kind.wireTag();
    }
    private static final ImmutableKeyedInputView<SubjectId, List<Cell>> CELLS =
            new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    private static final ImmutableKeyedInputView<SubjectId, List<ProductionCost>> VALUATIONS =
            new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    private static final ImmutableKeyedInputView<SubjectId, io.farfrontier.palemirror.frontier.v3.model.supply.RenewableWorkForecast.Memo>
            FORECASTS = new ImmutableKeyedInputView<>(SimulationCapacity.MAX_SETTLEMENTS);
    /** A considered cultivation option is not admitted land, incoming stock or a production commitment. */
    record Cell(BlockPosition crop, ResourceFieldCycle.CellState condition, boolean renew, ResourceSiteKind kind) {
        Cell { Objects.requireNonNull(crop); Objects.requireNonNull(condition); Objects.requireNonNull(kind); }
    }
    /** Same physical input and prefixes as the published source process. */
    public record Quote(SupplyPlanner.Process process, Map<SubjectId, Long> layouts, int minimumWorkerSpeed,
            List<io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit> harvestWear) {
        public Quote { layouts = Map.copyOf(layouts); harvestWear = List.copyOf(harvestWear); }
    }
    public record Capacity(List<SupplyPlanner.Process> processes, Map<ResourceSiteKind, Quote> quotes,
            List<EquipmentTimeline.Expansion> expansions) {
        public Capacity(List<SupplyPlanner.Process> processes, Map<ResourceSiteKind, Quote> quotes) {
            this(processes, quotes, List.of());
        }
        public Capacity { processes = List.copyOf(processes); quotes = Map.copyOf(quotes); expansions = List.copyOf(expansions); }
        public static final Capacity EMPTY = new Capacity(List.of(), Map.of());
    }
    @Override public Key key() { return Key.FIELD; }
    @Override public List<SupplyPlanner.Process> read(FrontierWorldState state, SubjectId home, Map<String, SupplyPlanner.Stock> stocks,
                                                    SupplyPlanningWindow window) {
        return assess(state, home, stocks, window, cells(state, home));
    }
    @Override public List<ProductionCost> valuation(FrontierWorldState state, SubjectId home, Map<String, SupplyPlanner.Stock> stocks) {
        if (!FieldAgronomy.supportsEconomicPlanning(state.bootstrap())
                || SupplyPlanningWindow.dailyWork(state.humanPopulation().schedule(home)) == 0) return List.of();
        if (state.bootstrap().ruleset().tools().definitions().values().stream().noneMatch(tool ->
                FieldEquipment.requirements(state).alternatives().stream().anyMatch(group -> group.stream().allMatch(requirement -> requirement.supports(tool))))) return List.of();
        var workers = state.bootstrap().ruleset().fields().crops().stream()
                .flatMap(policy -> FieldWorkForecast.valuationWorkers(state, home, policy.kind()).stream()).distinct().toList();
        if (workers.isEmpty()) return List.of();
        var stores = state.bootstrap().ruleset().fields().crops().stream()
                .flatMap(policy -> FieldWorkForecast.storagePositions(state, home, policy.kind()).stream()).distinct().toList();
        var inputs = new ArrayList<>(SupplyLabourCapacity.potentialInputs(state, home));
        var sites = state.resourceSites(); var local = sites.siteIdsIn(home);
        inputs.add(local);
        for (var id : local) {
            inputs.add(sites.site(id)); inputs.add(sites.cycle(id)); inputs.addAll(sites.cellMutationInputs(id));
        }
        // The provider resolves current fixed/mobile positions and eligibility.
        // Other residents' movement and foreign market prices are not travel costs.
        inputs.addAll(stores);
        return VALUATIONS.getPublished(state.bootstrap(), home, inputs, () -> valueInstalled(state, home));
    }
    private static List<ProductionCost> valueInstalled(FrontierWorldState state, SubjectId home) {
        var result = new ArrayList<ProductionCost>();
        for (var policy : state.bootstrap().ruleset().fields().crops()) {
            var kind = policy.kind(); var workers = FieldWorkForecast.valuationWorkers(state, home, kind);
            if (workers.isEmpty()) continue;
            var estimate = new FieldWorkForecast(state, home, workers, kind, false, FieldWorkForecast.storagePositions(state, home, kind));
            var labour = cells(state, home).stream().filter(cell -> cell.kind() == kind).filter(FieldSupplyCapacity::productive)
                    .mapToLong(estimate::unitLabour).max();
            if (labour.isPresent()) result.add(new ProductionCost("field-capacity:" + home.value() + ":" + kind.wireTag(),
                    kind.resourceKind(), 1, Map.of(), 0, Map.of(), labour.getAsLong(), 1));
        }
        return List.copyOf(result);
    }
    static List<Cell> installedCells(FrontierWorldState state,SubjectId home) { return cells(state,home); }
    private static List<Cell> cells(FrontierWorldState state, SubjectId home) {
        var sites = state.resourceSites(); var local = sites.siteIdsIn(home);
        var inputs = new ArrayList<Object>(); inputs.add(local);
        for (var id : local) {
            inputs.add(sites.site(id).phase()); inputs.add(sites.cycle(id)); inputs.addAll(sites.cellMutationInputs(id));
        }
        return CELLS.get(state.bootstrap(), home, inputs, () -> readCells(state, home));
    }
    private static List<Cell> readCells(FrontierWorldState state, SubjectId home) {
        var cells = new ArrayList<Cell>();
        for (var id : state.resourceSites().siteIdsIn(home)) {
            var site = state.resourceSites().site(id);
            if (site.phase() == ResourceSitePhase.DESTROYED || site.phase() == ResourceSitePhase.CONFLICT) continue;
            var cycle = state.resourceSites().cycle(site.siteId());
            for (var cell : cycle.layout().cells()) {
                var value = cycle.cell(cell.id());
                if (value.workAccessBlocked() || state.resourceSites().hasPendingCellMutation(site.siteId(), cell.id())) continue;
                cells.add(new Cell(cell.crop(), value, cycle.sowing().cells().contains(cell.id()), state.resourceSite(id).kind()));
            }
        }
        return List.copyOf(cells);
    }

    static List<SupplyPlanner.Process> assess(FrontierWorldState state, SubjectId home,
            Map<String, SupplyPlanner.Stock> stocks, SupplyPlanningWindow window, List<Cell> cells) {
        var result = new ArrayList<SupplyPlanner.Process>();
        for (var policy : state.bootstrap().ruleset().fields().crops()) {
            var selected = cells.stream().filter(cell -> cell.kind() == policy.kind()).toList();
            if (!selected.isEmpty()) result.addAll(assessCrop(state, home, stocks, window, selected, policy.kind()));
        }
        return List.copyOf(result);
    }
    private static List<SupplyPlanner.Process> assessCrop(FrontierWorldState state, SubjectId home,
            Map<String, SupplyPlanner.Stock> stocks, SupplyPlanningWindow window, List<Cell> cells, ResourceSiteKind kind) {
        var workers = FieldWorkForecast.workers(state, home, kind);
        if (cells.size() > ResourceFieldLayout.MAX_CELLS || cells.stream().map(Cell::crop).distinct().count() != cells.size())
            throw new IllegalArgumentException("field capacity option has duplicate or unbounded land");
        if (!FieldAgronomy.supportsEconomicPlanning(state.bootstrap())) return List.of();
        if (workers.isEmpty()) return List.of();
        var schedule = state.humanPopulation().schedule(home);
        long workWindow = SupplyPlanningWindow.dailyWork(schedule);
        if (workWindow == 0) return List.of();
        var estimate = new FieldWorkForecast(state, home, workers, kind, true, FieldWorkForecast.storagePositions(state, home, kind));
        var equipment = EquipmentProductiveCapacity.items(state, home, workers.stream().map(ResidentProfile::id)
                .collect(java.util.stream.Collectors.toSet()), FieldEquipment.requirements(kind));
        return assessCrop(state.bootstrap(), home, window, cells, kind, workers, workers.size(), schedule, estimate, equipment,
                stocks.get(kind.resourceKind()).promisedProduction(), OptionalLong.empty()).processes();
    }
    /** Independent-owner facts for already admitted land. No survey candidates,
     * future equipment or unassigned workers become dated supply here. */
    public static List<SupplyPlanner.Process> read(FrontierBootstrap bootstrap, SubjectId home, ResourceSiteState fields,
            List<ResidentProfile> workers, List<ExactItemStack> equipment, Map<ResourceSiteKind, List<BlockPosition>> stores,
            Map<String, Long> promised, SupplyPlanningWindow window) {
        return read(bootstrap, home, fields, workers, equipment, stores, promised, window, Map.of(), OptionalLong.empty());
    }
    public static List<SupplyPlanner.Process> read(FrontierBootstrap bootstrap, SubjectId home, ResourceSiteState fields,
            List<ResidentProfile> workers, List<ExactItemStack> equipment, Map<ResourceSiteKind, List<BlockPosition>> stores,
            Map<String, Long> promised, SupplyPlanningWindow window, Map<Region, SurveyedTerrain> surveys, OptionalLong tick) {
        return quote(bootstrap, home, fields, workers, equipment, stores, promised, window, surveys, tick).processes();
    }
    public static Capacity quote(FrontierBootstrap bootstrap, SubjectId home, ResourceSiteState fields,
            List<ResidentProfile> workers, List<ExactItemStack> equipment, Map<ResourceSiteKind, List<BlockPosition>> stores,
            Map<String, Long> promised, SupplyPlanningWindow window, Map<Region, SurveyedTerrain> surveys, OptionalLong tick) {
        return quote(bootstrap, home, fields, workers, equipment, stores, promised, window, surveys, tick, Set.of());
    }
    public static Capacity quote(FrontierBootstrap bootstrap, SubjectId home, ResourceSiteState fields,
            List<ResidentProfile> workers, List<ExactItemStack> equipment, Map<ResourceSiteKind, List<BlockPosition>> stores,
            Map<String, Long> promised, SupplyPlanningWindow window, Map<Region, SurveyedTerrain> surveys, OptionalLong tick, Set<BlockPosition> occupied) {
        if (!FieldAgronomy.supportsEconomicPlanning(bootstrap)) return Capacity.EMPTY;
        if (workers.stream().anyMatch(worker -> !worker.settlementId().equals(home))
                || fields.declarations().values().stream().anyMatch(field -> !field.settlementId().equals(home))
                || equipment.stream().anyMatch(item -> !item.economicOwnerId().equals(home)))
            throw new IllegalArgumentException("field forecast received foreign owner facts");
        var schedule = SettlementDailySchedule.from(bootstrap.ruleset().residentLife());
        var result = new ArrayList<SupplyPlanner.Process>();
        var expansions = new ArrayList<EquipmentTimeline.Expansion>();
        var quotes = new EnumMap<ResourceSiteKind, Quote>(ResourceSiteKind.class);
        for (var policy : bootstrap.ruleset().fields().crops()) {
            var kind = policy.kind(); var cells = new ArrayList<Cell>();
            var layouts = new TreeMap<SubjectId, Long>();
            for (var declaration : fields.declarations().values()) {
                if (declaration.kind() != kind) continue;
                var phase = fields.site(declaration.id()).phase();
                if (phase == ResourceSitePhase.CONFLICT || phase == ResourceSitePhase.DESTROYED) continue;
                var cycle = fields.cycle(declaration.id());
                layouts.put(declaration.id(), cycle.layout().revision());
                for (var cell : cycle.layout().cells()) if (!fields.hasPendingCellMutation(declaration.id(), cell.id()))
                    cells.add(new Cell(cell.crop(), cycle.cell(cell.id()), cycle.sowing().cells().contains(cell.id()), kind));
            }
            var eligible = workers.stream().filter(worker -> worker.capability(HumanCapability.AGRICULTURE) > 0).toList();
            var ids = eligible.stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet());
            var tools = equipment.stream().filter(item -> FieldEquipment.requirements(kind).serviceable(bootstrap.ruleset().tools(), item))
                    .filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot
                            || item.custody() instanceof InventoryCustody.Actor actor && ids.contains(actor.actorId())).toList();
            var heldBy = tools.stream().map(ExactItemStack::custody).filter(InventoryCustody.Actor.class::isInstance)
                    .map(InventoryCustody.Actor.class::cast).map(InventoryCustody.Actor::actorId).collect(java.util.stream.Collectors.toSet());
            eligible = eligible.stream().sorted(Comparator.comparingInt((ResidentProfile worker) -> heldBy.contains(worker.id()) ? 0 : 1)
                    .thenComparing(ResidentProfile::id)).toList();
            var depots = stores.getOrDefault(kind, List.of());
            if (cells.isEmpty() || eligible.isEmpty() || depots.isEmpty() || SupplyPlanningWindow.dailyWork(schedule) == 0) continue;
            long availablePositions = tools.stream().filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot).count() + heldBy.size();
            var crew = eligible.stream().limit(availablePositions).toList();
            Map<BlockPosition, Integer> first = Map.of();
            long committed = promised.getOrDefault(kind.resourceKind(), 0L);
            if (!crew.isEmpty()) {
                var estimate = new FieldWorkForecast(bootstrap, schedule, crew, eligible, kind, Optional.of(tools), depots, surveys, OptionalInt.empty());
                var assessed = assessCrop(bootstrap, home, window, cells, kind, eligible, crew.size(), schedule, estimate, tools, committed, tick);
                result.addAll(assessed.processes());
                first = assessed.firstRecipe();
                for (var process : assessed.processes()) quotes.put(kind, new Quote(process, layouts,
                        FieldWorkForecast.workerSpeed(bootstrap, kind, crew, WorkOperation.HARVEST), assessed.harvestWear()));
            }
            // Keep actual assignments with their owner. The original forecast may still use
            // its entire land unless this branch consumes a replacement partition.
            if (eligible.size() <= crew.size() || committed > 0 || tick.isEmpty()) continue;
            var firstRecipe = first;
            var movable = cells.stream().filter(cell -> !occupied.contains(cell.crop())).filter(FieldSupplyCapacity::productive)
                    .sorted(Comparator.comparingInt((Cell cell) -> firstRecipe.getOrDefault(cell.crop(), Integer.MAX_VALUE))
                            .thenComparing(cell -> cell.crop().x()).thenComparing(cell -> cell.crop().z())).toList();
            if (movable.isEmpty()) continue;
            var rates = bootstrap.ruleset().tools().definitions().values().stream()
                    .filter(tool -> FieldEquipment.requirements(kind).alternatives().stream()
                            .anyMatch(group -> group.stream().allMatch(requirement -> requirement.supports(tool))))
                    .map(tool -> tool.speedPermille()).distinct().sorted(Comparator.reverseOrder()).limit(3).toList();
            int positions = Math.min(2, Math.min(movable.size(), eligible.size() - crew.size()));
            int end = movable.size();
            for (int slot = 0; slot < positions; slot++) {
                int begin = crew.isEmpty() ? (slot == 0 && positions > 1 ? end / 2 : 0)
                        : Math.ceilDiv(movable.size() * crew.size(), crew.size() + slot + 1);
                // Include all untouched cells in the first branch even if the original crew is large.
                if (slot == 0 && !crew.isEmpty()) {
                    while (begin > 0 && !firstRecipe.containsKey(movable.get(begin - 1).crop())) begin--;
                }
                if (begin >= end) continue;
                var part = movable.subList(begin, end);
                end = begin;
                var extra = List.of(eligible.get(crew.size() + slot));
                String position = processId(home, kind) + "/additional" + (slot == 0 ? "" : "/" + slot);
                int overlap = part.stream().map(Cell::crop).filter(firstRecipe::containsKey).mapToInt(firstRecipe::get).min().orElse(0);
                for (int rate : rates) {
                    var estimate = new FieldWorkForecast(bootstrap, schedule, extra, kind, Optional.empty(), depots, surveys, OptionalInt.of(rate));
                    var quote = assessCrop(bootstrap, home, window, part, kind, extra, extra.size(), schedule, estimate, List.of(), 0, tick);
                    for (var p : quote.processes()) {
                        var finite = new FiniteProductionCapacity(Map.of(position, 0L), p.finite().orElseThrow().requirements().getFirst().cumulative());
                        var process = new SupplyPlanner.Process(position + "/" + rate, p.product(), p.outputPerBatch(),
                                p.inputs(), p.burnTicksPerBatch(), p.fuels(), p.availableFuelTicks(), p.firstOutputDelayTicks(),
                                p.operationTicks(), p.maximumBatches(), p.labourTicksPerOperation(), p.labourCapacity(),
                                p.recipesPerOperation(), p.releases(), Optional.of(finite), p.labourLimits(), p.labourScopes());
                        var partition = new EquipmentTimeline.Partition(processId(home, kind), overlap,
                                orderedCells(part, estimate).stream().map(estimate::source).toList(), window.ticks());
                        expansions.add(new EquipmentTimeline.Expansion(position, rate, process, Optional.of(partition)));
                    }
                }
            }
        }
        return new Capacity(result, quotes, expansions);
    }
    private record Assessment(List<SupplyPlanner.Process> processes,
            List<io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit> harvestWear, Map<BlockPosition, Integer> firstRecipe) {
        private static final Assessment EMPTY = new Assessment(List.of(), List.of(), Map.of());
    }
    private static Assessment assessCrop(FrontierBootstrap bootstrap, SubjectId home, SupplyPlanningWindow window,
            List<Cell> cells, ResourceSiteKind kind, List<ResidentProfile> workers, int equippedWorkers, SettlementDailySchedule schedule,
            FieldWorkForecast estimate, List<ExactItemStack> equipment, long promised, OptionalLong tick) {
        if (cells.size() > ResourceFieldLayout.MAX_CELLS || cells.stream().map(Cell::crop).distinct().count() != cells.size())
            throw new IllegalArgumentException("field capacity option has duplicate or unbounded land");
        var ordered = orderedCells(cells, estimate);
        var sources = ordered.stream().map(estimate::source).toList();
        if (sources.isEmpty()) return Assessment.EMPTY;
        long labour = labour(sources), workWindow = SupplyPlanningWindow.dailyWork(schedule);
        var memo = FORECASTS.get(bootstrap, home, List.of(bootstrap), () -> new RenewableWorkForecast.Memo(4));
        var forecast = tick.isPresent() ? memo.forecast(sources, workers.size(), equippedWorkers, schedule, tick.getAsLong(), window.ticks())
                : memo.forecast(sources, workers.size(), equippedWorkers, schedule.dayTicks(), workWindow, window.ticks());
        var releases = new ArrayList<SupplyPlanner.OutputRelease>();
        var wear = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit>();
        var labourLimits = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit>();
        var harvestWear = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit>();
        for (int index = 0; index < forecast.releases().size(); index++) {
            var release = forecast.releases().get(index); long available = release.recipes() - promised;
            if (available > 0) {
                releases.add(new SupplyPlanner.OutputRelease(release.afterTicks(), Math.toIntExact(available)));
            }
        }
        var dispatched = new HashMap<BlockPosition, Integer>();
        forecast.firstRecipe().forEach((i, recipe) -> dispatched.put(ordered.get(i).crop(), recipe));
        if (releases.isEmpty()) return new Assessment(List.of(), List.of(), dispatched);
        for (var prefix : forecast.wear()) if (prefix.recipes() > promised)
            wear.add(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(Math.toIntExact(prefix.recipes() - promised), prefix.units()));
        for (var prefix : forecast.harvestWear()) if (prefix.recipes() > promised)
            harvestWear.add(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(Math.toIntExact(prefix.recipes() - promised), prefix.units()));
        // A remote optional cell cannot price every earlier nearby harvest.
        // Keep the same committed-output offset as the dated/wear prefixes;
        // growing time and unrelated preparation do not occupy this labour.
        for (var prefix : forecast.labour()) if (prefix.recipes() > promised)
            labourLimits.add(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(Math.toIntExact(prefix.recipes() - promised), prefix.units()));
        var usable = new TreeMap<String, Long>();
        equipment.forEach(item -> usable.put(item.id().value(), (long) Math.max(0,
                item.condition().remaining() - bootstrap.ruleset().tools().require(item.itemKind()).maintenanceReserve())));
        if (equipment.isEmpty()) usable.put(processId(home, kind) + "/additional", 0L);
        var finite = new FiniteProductionCapacity(usable, wear);
        var capacity = new TreeMap<String, Long>(); long work = window.workTicks(schedule);
        var equipped = workers.subList(0, equippedWorkers).stream().map(worker -> worker.id().value()).collect(java.util.stream.Collectors.toSet());
        equipped.forEach(worker -> capacity.put(worker, work));
        var scopes = new ArrayList<SupplyPlanner.Process.LabourScope>();
        if (forecast.bareLabour().getLast().units() > 0) {
            var bare = workers.subList(equippedWorkers, workers.size()).stream().map(worker -> worker.id().value()).collect(java.util.stream.Collectors.toSet());
            bare.forEach(worker -> capacity.put(worker, work));
            var equippedLimits = new ArrayList<FiniteProductionCapacity.Limit>();
            var bareLimits = new ArrayList<FiniteProductionCapacity.Limit>();
            for (int index = 0; index < forecast.labour().size(); index++) {
                var prefix = forecast.labour().get(index);
                if (prefix.recipes() <= promised) continue;
                int recipes = Math.toIntExact(prefix.recipes() - promised);
                long bareWork = forecast.bareLabour().get(index).units();
                equippedLimits.add(new FiniteProductionCapacity.Limit(recipes, prefix.units() - bareWork));
                bareLimits.add(new FiniteProductionCapacity.Limit(recipes, bareWork));
            }
            scopes.add(new SupplyPlanner.Process.LabourScope(equipped, equippedLimits));
            scopes.add(new SupplyPlanner.Process.LabourScope(bare, bareLimits));
        }
        long period = Math.max(1, Math.ceilDiv(Math.multiplyExact(labour, schedule.dayTicks()),
                Math.multiplyExact(workWindow, capacity.size())));
        return new Assessment(List.of(new SupplyPlanner.Process(processId(home, kind), kind.resourceKind(), 1,
                Map.of(), 0, Map.of(), 0, releases.getFirst().afterTicks(), period,
                releases.getLast().recipes(), labour, capacity, 1, releases, Optional.of(finite), labourLimits, scopes)), harvestWear, dispatched);
    }
    private static List<Cell> orderedCells(List<Cell> cells, FieldWorkForecast estimate) {
        return cells.stream().filter(FieldSupplyCapacity::productive).filter(estimate::productive).sorted(Comparator.comparingInt((Cell c) -> c.condition().crop() == ResourceFieldCycle.Crop.MATURE ? 0
                : c.condition().crop() == ResourceFieldCycle.Crop.GROWING ? 1 : 2)
                .thenComparingInt(c -> c.crop().x()).thenComparingInt(c -> c.crop().z()).thenComparingInt(c -> c.crop().y()))
                .toList();
    }
    private static boolean productive(Cell cell) {
        var value = cell.condition();
        return !value.workAccessBlocked() && value.soil().cultivable()
                && (value.crop() == ResourceFieldCycle.Crop.MATURE || value.crop() == ResourceFieldCycle.Crop.GROWING
                    || cell.renew() && value.crop() == ResourceFieldCycle.Crop.ABSENT);
    }
    private static long labour(List<RenewableWorkForecast.Source> sources) {
        return sources.stream().mapToLong(source -> Math.ceilDiv(Math.addExact(source.harvest(),
                Math.max(source.preparation(), source.renew() ? source.repeatPreparation() : 0)), source.yield())).max().orElseThrow();
    }
    @Override public List<SupplyPlanner.Dependency> dependencies(FrontierWorldState state, SubjectId home,
            Map<String, SupplyPlanner.Stock> stocks) { return List.of(); }

}
