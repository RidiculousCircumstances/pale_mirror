package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.math.BigInteger;
import java.util.*;

/** Independent publications adapted to existing supply/chain allocation. No jobs,
 * reservations, resource creation or second dependency solver live here. */
public final class OwnedProductionDemand {
    public record Input(FrontierRuleset rules, SubjectId home, ResourceStockState stock, List<ContainerRecord> stores,
            List<EquipmentDemand> equipmentNeeds, List<ExactEquipmentState> equipment, SettlementActivityState activities,
            List<ProductionStationOwnerState> stations, List<ResidentProfile> workers, Map<String, Long> consumableTargets,
            List<SupplyPlanner.Process> sources, long tick) {
        public Input {
            stores = List.copyOf(stores); equipmentNeeds = List.copyOf(equipmentNeeds); equipment = List.copyOf(equipment);
            stations = List.copyOf(stations); workers = List.copyOf(workers); consumableTargets = Map.copyOf(consumableTargets); sources = List.copyOf(sources);
            if (tick < 0 || !stock.owner().subject().equals(home) || !activities.owner().equals(new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home))
                    || stations.stream().anyMatch(value -> !value.home().equals(home) || !value.owner().world().equals(stock.owner().world()))
                    || workers.stream().anyMatch(value -> !value.settlementId().equals(home)) || consumableTargets.values().stream().anyMatch(value -> value < 0))
                throw new IllegalArgumentException("production demand has foreign or negative facts");
        }
    }
    public record Request(ProductionRecipe recipe, long batches, boolean inputsReady) { }
    public record Result(List<Request> requests, Map<String, Long> rawShortfalls, Map<String, String> blocked,
            List<EquipmentStockProjection.Deficit> toolDeficits, SupplyPlanner.Plan supply) {
        public Result { requests = List.copyOf(requests); rawShortfalls = Map.copyOf(rawShortfalls); blocked = Map.copyOf(blocked); toolDeficits = List.copyOf(toolDeficits); }
    }
    private final Input input;
    private final Map<String, Integer> available;
    private final Map<String, Long> incoming = new HashMap<>(), promised = new HashMap<>(), references = new TreeMap<>();
    private final Map<SubjectId, EquipmentStockProjection.Unit> equipment = new LinkedHashMap<>();
    private final List<ProductionRecipe> recipes;
    private final List<SupplyPlanner.Process> processes;
    private final Map<String, Long> costs;
    private OwnedProductionDemand(Input input) {
        this.input = input; available = OwnedStockAvailability.stored(input.stock(), input.stores());
        input.rules().goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).forEach(value -> references.put(value.itemKind(), value.minimumSellPrice().raw()));
        collectCoverage();
        recipes = input.rules().production().recipes().stream().filter(value -> !(value.outcome() instanceof ProductionRecipeOutcome.Repair))
                .filter(value -> value.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC || input.workers().stream().anyMatch(worker -> worker.capability(HumanCapability.INDUSTRY) > 0))
                .filter(value -> input.stations().stream().anyMatch(station -> supports(input.rules().production(), station.station(), value)))
                .sorted(Comparator.comparing(value -> value.id().value())).toList();
        var baseline = recipes.stream().map(value -> process(value, ProductionRecipeInputs.select(value, kind -> references.get(kind)))).toList();
        var candidates = new ArrayList<>(input.sources()); candidates.addAll(baseline);
        var coveredMaterials = present(); incoming.forEach((kind, quantity) -> coveredMaterials.merge(kind, quantity, Math::addExact));
        promised.forEach((kind, quantity) -> coveredMaterials.merge(kind, quantity, Math::addExact));
        var reachable = ProductionReachability.items(candidates, coveredMaterials, Map.of(), Long.MAX_VALUE);
        var selected = new ArrayList<SupplyPlanner.Process>();
        for (var recipe : recipes) {
            var materials = recipe.allocate(available, 1).map(ProductionMaterialAllocation::quantities).orElseGet(() -> ProductionRecipeInputs.select(recipe,
                    kind -> reachable.contains(kind) ? references.get(kind) : Math.addExact(references.values().stream().mapToLong(Long::longValue).max().orElseThrow(), references.get(kind))));
            selected.add(process(recipe, materials, reachable));
        }
        processes = new ArrayList<>(input.sources()); processes.addAll(materialAlternatives(selected, reachable));
        costs = SourcingValuation.costs(processes.stream().map(ProductionCost::from).toList(), references, List.of(),
                input.rules().goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick());
    }
    private List<SupplyPlanner.Process> materialAlternatives(List<SupplyPlanner.Process> candidates, Set<String> reachable) {
        var capacity = new ProductionChainAllocation(candidates, present(), Map.of(), labour(candidates), Map.of(), referencesForPresent());
        var groups = candidates.stream().collect(java.util.stream.Collectors.groupingBy(SupplyPlanner.Process::product, TreeMap::new, java.util.stream.Collectors.toList()));
        var result = new ArrayList<SupplyPlanner.Process>();
        for (var group : groups.entrySet()) {
            long quantity = Math.incrementExact(present().get(group.getKey()));
            var backed = group.getValue().stream().filter(process -> capacity.allocate(group.getKey(), quantity, Long.MAX_VALUE, Set.of(process.id())).quantity() == quantity).toList();
            var attainable = group.getValue().stream().filter(process -> reachable.containsAll(process.inputs().keySet())).toList();
            // Prefer a recipe chain backed by present raw stock. Undated cargo
            // selects an attainable alternative but never makes it executable.
            result.addAll(!backed.isEmpty() ? backed : !attainable.isEmpty() ? attainable : group.getValue());
        }
        return result;
    }
    private Map<String, Long> present() {
        var result = new TreeMap<String, Long>(); input.rules().goodsTrade().supplyPlanning().commodities().keySet().forEach(kind -> result.put(kind, (long) available.getOrDefault(kind, 0)));
        return result;
    }
    private void collectCoverage() {
        for (var state : input.equipment()) state.currentItem().filter(item -> item.economicOwnerId().equals(input.home())
                && (item.custody() instanceof InventoryCustody.ContainerSlot || item.custody() instanceof InventoryCustody.Actor)
                && input.rules().tools().find(item.itemKind()).isPresent()).ifPresent(item -> equipment.put(item.id(), new EquipmentStockProjection.Unit(item.id(), item.itemKind(), item.condition())));
        var stored = input.stores().stream().filter(value -> ResourceStorageSelection.permitsWithdrawal(value, input.home(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                .map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        for (var account : input.stock().resources().accounts().values()) {
            if (!(account.custody() instanceof ResourceCustody.Actor) && !(account.custody() instanceof ResourceCustody.Container container
                    && container.section().equals(ContainerSectionId.OUTPUT) && !stored.contains(container.containerId()))) continue;
            var kinds = account.lotQuantities().keySet().stream().map(id -> input.stock().resources().lots().get(id).itemKind()).collect(java.util.stream.Collectors.toSet());
            for (var kind : kinds) incoming.merge(kind, (long) input.stock().resources().unclaimedQuantity(account.id(), input.home(), kind), Math::addExact);
        }
        var operations = new LinkedHashMap<ProductionOperation.Id, ProductionOperation>();
        input.activities().people().values().stream().flatMap(person -> person.production().stream())
                .filter(job -> job.stage() != SettlementActivityState.Stage.CLEARING && job.stage() != SettlementActivityState.Stage.RELEASING)
                .forEach(job -> operations.put(job.operation().id(), job.operation()));
        input.stations().stream().flatMap(station -> station.machine().operation().stream()).forEach(operation -> operations.put(operation.id(), operation));
        for (var operation : operations.values()) {
            var recipe = input.rules().production().require(operation.recipeId());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual) {
                var tool = input.rules().tools().require(recipe.product().itemKind());
                equipment.putIfAbsent(operation.outputId(), new EquipmentStockProjection.Unit(operation.outputId(), tool.itemKind(), tool.pristine()));
            } else if (!operation.transformed()) promised.merge(recipe.product().itemKind(), (long) operation.outputQuantity(), Math::addExact);
        }
    }
    private SupplyPlanner.Process process(ProductionRecipe recipe, Map<String, Integer> materials) { return process(recipe, materials, Set.of()); }
    private SupplyPlanner.Process process(ProductionRecipe recipe, Map<String, Integer> materials, Set<String> reachable) {
        var work = input.rules().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
        boolean automatic = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC;
        long duration = work.workUnits(); var labour = new TreeMap<String, Long>();
        if (!automatic) input.workers().stream().filter(worker -> worker.capability(HumanCapability.INDUSTRY) > 0)
                .forEach(worker -> labour.put(worker.id().value(), (long) input.rules().residentLife().workTicks()));
        var fuels = new TreeMap<String, Long>();
        if (recipe.requiresCombustion()) input.rules().production().fuels().forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
        if (fuels.keySet().stream().anyMatch(reachable::contains)) fuels.keySet().removeIf(kind -> !reachable.contains(kind));
        int maximum = Math.toIntExact(Math.max(1, Math.ceilDiv(input.rules().goodsTrade().supplyPlanning().maximumOrderItems(), recipe.product().quantity())));
        return new SupplyPlanner.Process(recipe.id().value(), recipe.product().itemKind(), recipe.product().quantity(), materials,
                recipe.nominalBurnTicksPerBatch(input.rules().workCatalog()), fuels, heat(recipe), duration, duration, maximum,
                automatic ? 0 : duration, labour);
    }
    private long heat(ProductionRecipe recipe) {
        if (!recipe.requiresCombustion()) return 0;
        return input.stations().stream().filter(station -> supports(input.rules().production(), station.station(), recipe)).mapToLong(station -> {
            long heat = station.machine().burnRemaining(input.tick());
            var fuel = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
            if (input.stock().resources().accounts().containsKey(fuel)) for (var kind : input.rules().production().fuels())
                heat = Math.addExact(heat, Math.multiplyExact(kind.burnTicks(), input.stock().resources().unclaimedQuantity(fuel, input.home(), kind.itemKind())));
            return heat;
        }).max().orElse(0);
    }
    public static Result calculate(Input input) { return new OwnedProductionDemand(input).calculate(); }
    private Result calculate() {
        var units = equipment.values().stream().sorted(Comparator.comparingInt((EquipmentStockProjection.Unit value) -> value.condition().remaining()).reversed()
                .thenComparing(EquipmentStockProjection.Unit::id)).toList();
        var deficits = EquipmentStockProjection.deficits(input.rules().tools(), units, input.equipmentNeeds());
        var targets = new TreeMap<>(input.consumableTargets()); var blocked = new TreeMap<String, String>();
        var capacity = new ProductionChainAllocation(processes, present(), Map.of(), labour(), Map.of(), referencesForPresent());
        for (var deficit : deficits) {
            var candidates = recipes.stream().filter(recipe -> recipe.outcome() instanceof ProductionRecipeOutcome.Individual
                    && deficit.demand().supports(input.rules().tools().require(recipe.product().itemKind())) && useful(recipe, deficit.demand()) > 0).toList();
            var feasible = new HashSet<ProductionRecipe.Id>();
            for (var recipe : candidates) if (capacity.allocate(recipe.product().itemKind(), 1, Long.MAX_VALUE, Set.of(recipe.id().value())).quantity() == 1) feasible.add(recipe.id());
            // Lost productive units must be restorable from actual inputs. A
            // forecast supplier cannot provide the fuel needed to equip itself.
            var ready = new HashSet<ProductionRecipe.Id>();
            if (deficit.immediate()) for (var recipe : candidates) if (input.stations().stream()
                    .anyMatch(station -> ready(input.rules(), input.stock(), input.stores(), station, recipe, 1000, input.tick()))) ready.add(recipe.id());
            var selected = candidates.stream().min((a, b) -> {
                int immediate = Boolean.compare(ready.contains(b.id()), ready.contains(a.id())); if (immediate != 0) return immediate;
                int backed = Boolean.compare(feasible.contains(b.id()), feasible.contains(a.id())); if (backed != 0) return backed;
                int cost = BigInteger.valueOf(costs.get(a.id().value())).multiply(BigInteger.valueOf(useful(b, deficit.demand())))
                        .compareTo(BigInteger.valueOf(costs.get(b.id().value())).multiply(BigInteger.valueOf(useful(a, deficit.demand()))));
                return cost != 0 ? cost : a.id().value().compareTo(b.id().value());
            });
            if (selected.isEmpty()) { blocked.put(deficit.demand().pool(), "NO_LOCAL_MANUFACTURE_CAPABILITY"); continue; }
            var recipe = selected.orElseThrow(); targets.merge(recipe.product().itemKind(), Math.max(deficit.missingUnits(), Math.ceilDiv(deficit.missingWear(), useful(recipe, deficit.demand()))), Math::addExact);
        }
        var facts = new TreeMap<String, SupplyPlanner.Stock>();
        input.rules().goodsTrade().supplyPlanning().commodities().forEach((kind, policy) -> facts.put(kind, new SupplyPlanner.Stock(available.getOrDefault(kind, 0), incoming.getOrDefault(kind, 0L),
                promised.getOrDefault(kind, 0L), targets.getOrDefault(kind, 0L), 0, 0, 1, policy)));
        var plan = new SupplyPlanner().plan(facts, processes, List.of(), new SourcingMarket(0, 0, costs, List.of()));
        var byId = recipes.stream().collect(java.util.stream.Collectors.toMap(recipe -> recipe.id().value(), recipe -> recipe));
        var requests = new ArrayList<Request>(); var raw = new TreeMap<String, Long>();
        for (var entry : plan.demands().entrySet()) {
            var demand = entry.getValue(); var recipe = demand.process().map(byId::get).orElse(null);
            if (recipe != null && demand.production() + demand.recoveryProduction() > 0)
                requests.add(new Request(recipe, Math.ceilDiv(Math.addExact(demand.production(), demand.recoveryProduction()), recipe.product().quantity()),
                        plan.backedRecipes().getOrDefault(recipe.id().value(), 0L) > 0 || input.stations().stream().anyMatch(station ->
                            ready(input.rules(), input.stock(), input.stores(), station, recipe, 1000, input.tick()))));
            else if (recipe == null) {
                long missing = Math.max(demand.purchase(), Math.addExact(demand.production(), demand.recoveryProduction()));
                if (missing > 0) raw.put(entry.getKey(), missing);
            }
        }
        requests.sort(Comparator.comparing(Request::inputsReady).reversed().thenComparing(value -> value.recipe().id().value()));
        return new Result(requests, raw, blocked, deficits, plan);
    }
    private Map<String, Long> labour() { return labour(processes); }
    private static Map<String, Long> labour(List<SupplyPlanner.Process> processes) {
        var result = new TreeMap<String, Long>(); processes.forEach(process -> process.labourCapacity().forEach(result::putIfAbsent)); return result;
    }
    private Map<String, Long> referencesForPresent() {
        var result = new TreeMap<String, Long>(); present().keySet().forEach(kind -> result.put(kind, Objects.requireNonNull(references.get(kind), "missing material valuation " + kind))); return result;
    }
    private long useful(ProductionRecipe recipe, EquipmentDemand demand) {
        var tool = input.rules().tools().require(recipe.product().itemKind()); return demand.usableWear(tool, tool.pristine());
    }
    public static Map<String, Integer> materialsAt(ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationSpec station) {
        var result = new TreeMap<>(OwnedStockAvailability.stored(stock, stores)); var resources = stock.resources();
        var account = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT));
        if (resources.accounts().containsKey(account)) resources.accounts().get(account).lotQuantities().keySet().stream().map(id -> resources.lots().get(id).itemKind()).distinct()
                .forEach(kind -> result.merge(kind, resources.unclaimedQuantity(account, stock.owner().subject(), kind), Math::addExact));
        return result;
    }
    public static boolean ready(FrontierRuleset rules, ResourceStockState stock, Collection<ContainerRecord> stores, ProductionStationOwnerState station,
            ProductionRecipe recipe, int speed, long tick) {
        if (station.machine().operation().isPresent() || station.machine().outputAdmission().isPresent() || !supports(rules.production(), station.station(), recipe)) return false;
        var materials = recipe.allocate(materialsAt(stock, stores, station.station()), 1); if (materials.isEmpty()) return false;
        if (!recipe.requiresCombustion()) return true;
        var available = new TreeMap<>(OwnedStockAvailability.stored(stock, stores)); var resources = stock.resources(); var home = stock.owner().subject();
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        materials.orElseThrow().quantities().forEach((kind, count) -> {
            long held = resources.accounts().containsKey(input) ? resources.unclaimedQuantity(input, home, kind) : 0;
            available.computeIfPresent(kind, (key, quantity) -> Math.max(0, quantity - Math.max(0, count - Math.toIntExact(held))));
        });
        var fuel = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
        long heat = station.machine().burnRemaining(tick);
        for (var definition : rules.production().fuels()) {
            long quantity = available.getOrDefault(definition.itemKind(), 0);
            if (resources.accounts().containsKey(fuel)) quantity = Math.addExact(quantity, resources.unclaimedQuantity(fuel, home, definition.itemKind()));
            heat = Math.addExact(heat, Math.multiplyExact(quantity, definition.burnTicks()));
        }
        return heat >= ProductionFuelPolicy.remainingBurnTicks(rules.workCatalog(), recipe, station.machine(), speed, tick);
    }
    public static boolean supports(ProductionCatalog catalog, ProductionStationSpec station, ProductionRecipe recipe) {
        var equipment = catalog.requireEquipment(station.equipmentType());
        return station.capability() == recipe.capability() && equipment.capabilities().contains(recipe.capability()) && equipment.processingModes().contains(recipe.processingMode());
    }
}
