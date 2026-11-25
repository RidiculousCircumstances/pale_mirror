package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One bounded economic decision over all installed stations. Work preparation
 * uses one material budget; station executors do not repeat this selection. */
public final class SettlementProductionPlanning {
    private SettlementProductionPlanning() { }
    /** Accepted execution declarations, not delivered or reserved stock. Phase,
     * movement and grant-generation churn do not change the promised pickup. */
    public record PickupCommitment(SubjectId job, EconomicResourceUse use, FungibleResourceCustodySupport.LotSelection source) { }
    public static List<PickupCommitment> pickupCommitments(Collection<LogisticsJob> jobs) {
        return jobs.stream().filter(LogisticsJob::pendingPickup).filter(job -> job.economicUse().isPresent())
                .filter(job -> job.cargo() instanceof LogisticsJob.Materials)
                .sorted(Comparator.comparing(LogisticsJob::id)).map(job -> {
                    var portion = (ActorContainerItemOrder.Portion.Fungible) ((LogisticsJob.Materials) job.cargo()).trip().take().portion();
                    return new PickupCommitment(job.id(), job.economicUse().orElseThrow(),
                            new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities()));
                }).toList();
    }
    /** Keep an already accepted compatible pickup executable while the actual
     * source exists. The stock owner still allocates finite quantities and gives
     * conversion inputs precedence over fuel; this cannot reserve absent stock. */
    static SettlementProductionPlan.Step retainPickups(SettlementProductionPlan.Step step, ResourceStockState stock, List<PickupCommitment> commitments) {
        if (step.phase() == SettlementProductionPlan.Phase.DISPATCH) return step;
        var applicable = commitments.stream().filter(value -> value.use().step().equals(step.id()) && value.use().producer().equals(step.producer()))
                .filter(value -> FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), value.source())).toList();
        var materials = new TreeMap<>(step.materials());
        var materialLoads = new TreeMap<String, Integer>();
        var fuelLoads = new TreeMap<String, Long>();
        for (var commitment : applicable) {
            var use = commitment.use();
            if (use.destination().equals(step.input()) && materials.containsKey(use.item()))
                materialLoads.merge(use.item(), commitment.source().quantity(), Math::addExact);
            if (step.fuelPort().filter(use.destination()::equals).isPresent() && step.fuels().containsKey(use.item()))
                fuelLoads.merge(use.item(), (long) commitment.source().quantity(), Math::addExact);
        }
        materialLoads.forEach((kind, count) -> materials.merge(kind, Math.addExact(present(stock, step.input(), kind), count), Math::max));
        var preferred = step.preferredFuel(); long heat = step.heat();
        if (!fuelLoads.isEmpty()) {
            preferred = Optional.of(preferred.filter(fuelLoads::containsKey).orElseGet(fuelLoads::firstKey));
            long storedHeat = step.fuels().entrySet().stream().mapToLong(fuel -> Math.multiplyExact(fuel.getValue(),
                    present(stock, step.fuelPort().orElseThrow(), fuel.getKey()))).reduce(0L, Math::addExact);
            heat = Math.max(heat, Math.addExact(storedHeat, Math.multiplyExact(fuelLoads.get(preferred.orElseThrow()), step.fuels().get(preferred.orElseThrow()))));
        }
        return new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(), step.phase(), step.input(), step.fuelPort(),
                materials, step.preparation(), step.fuels(), preferred, heat, step.currentHeat(), step.dependencies());
    }
    public static SettlementProductionPlan choose(FrontierRuleset rules, SettlementEconomyState economy,
            ResourceStockState stock, List<ContainerRecord> stores, List<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, SettlementActivityState activity, List<ProductionStationOwnerState> stations,
            Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand, long tick) {
        var selected = demand.chain().stream().collect(java.util.stream.Collectors.toMap(value -> value.process(), java.util.function.Function.identity()));
        var requests = demand.requests().stream().filter(request -> request.maintenance().isPresent() || selected.containsKey(request.recipe().id().value()))
                .map(request -> request.maintenance().isPresent() ? request : new OwnedProductionDemand.Request(request.recipe(),
                        Math.min(request.batches(), selected.get(request.recipe().id().value()).batches()), request.inputsReady())).toList();
        var accepted = new OwnedProductionDemand.Result(requests, demand.rawShortfalls(), demand.blocked(), demand.toolDeficits(), demand.supply(), demand.valuation(), demand.chain(), demand.targets());
        var remaining = new HashMap<String, Long>(); selected.forEach((id, process) -> remaining.put(id, process.batches()));
        var budget = new TreeMap<>(OwnedStockAvailability.stored(stock, stores));
        var food = HouseholdFoodDemand.calculate(rules, List.copyOf(living), activity, stock, tick);
        var steps = new ArrayList<SettlementProductionPlan.Step>();
        var ordered = stations.stream().sorted(Comparator.comparing(value -> value.station().id())).toList();
        // Retained orders are commitments, including material still in transit.
        for (var state : ordered) state.supply().or(() -> economy.production().flatMap(plan -> plan.step(state.owner()))
                .flatMap(SettlementProductionPlan.Step::preparation).filter(order -> state.canPrepare() && order.sequence() == state.revision() + 1)).ifPresent(order -> {
            order.materials().forEach((kind, quantity) -> budget.computeIfPresent(kind, (ignored, count) -> Math.max(0,
                    count - Math.max(0, quantity - present(stock, state.station().custody(ActorContainerItemOrder.StationPort.INPUT), kind)
                        - incoming(couriers, state.owner(), state.station().custody(ActorContainerItemOrder.StationPort.INPUT), kind)))));
        });
        for (var state : ordered) {
            var operation = state.machine().operation().orElse(null);
            if (operation != null) steps.add(step(rules, state, operation.outputId(), operation.recipeId(),
                    operation.transformed() ? SettlementProductionPlan.Phase.DISPATCH : SettlementProductionPlan.Phase.WORK,
                    Map.of(), Optional.empty(), stock, living, couriers, demand, food, stations, stores, tick));
            var order = state.supply().orElse(null);
            if (order == null && state.canPrepare()) order = economy.production().flatMap(plan -> plan.step(state.owner()))
                    .flatMap(SettlementProductionPlan.Step::preparation).filter(retained -> retained.sequence() == state.revision() + 1).orElse(null);
            if (order == null && state.canPrepare()) {
                var candidates = accepted.requests().stream().filter(request -> request.maintenance().isPresent() || remaining.getOrDefault(request.recipe().id().value(), 0L) > 0)
                        .map(request -> request.maintenance().isPresent() ? request : new OwnedProductionDemand.Request(request.recipe(),
                                Math.min(request.batches(), remaining.get(request.recipe().id().value())), request.inputsReady())).toList();
                var stationDemand = new OwnedProductionDemand.Result(candidates, accepted.rawShortfalls(), accepted.blocked(), accepted.toolDeficits(), accepted.supply(), accepted.valuation(), accepted.chain(), accepted.targets());
                var proposed = StationSupplyPlanning.prepare(rules, state, stock, stores, equipment, living, stationDemand, tick);
                if (proposed.isPresent()) {
                    order = fit(rules.production().require(proposed.orElseThrow().recipe()), proposed.orElseThrow(), budget, stock, state.station()).orElse(null);
                    if (order != null && order.maintenance().isEmpty()) remaining.merge(order.recipe().value(), -(long) order.batches(), Math::addExact);
                }
            }
            if (order != null) steps.add(step(rules, state, order.output(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                    order.materials(), Optional.of(order), stock, living, couriers, demand, food, stations, stores, tick));
        }
        var managed = new TreeSet<String>();
        // External consumers may use only the free residue acknowledged by the
        // stock owner. A new output cannot slip into that residue before review.
        rules.production().fuels().forEach(fuel -> managed.add(fuel.itemKind()));
        rules.production().recipes().forEach(recipe -> {
            managed.add(recipe.product().itemKind()); recipe.ingredients().forEach(input -> managed.addAll(input.acceptedItems()));
        });
        var commitments = pickupCommitments(couriers);
        var executable = steps.stream().map(step -> retainPickups(step, stock, commitments)).toList();
        return new SettlementProductionPlan(economy.owner(), economy.production().map(SettlementProductionPlan::sequence).orElse(0L) + 1,
                stores.stream().filter(store -> ResourceStorageSelection.permitsWithdrawal(store, economy.owner().subject(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                        .map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet()), managed, executable, demand.rawShortfalls(), demand.chain(), demand.supply(), demand.targets());
    }
    private static Optional<StationSupplyOrder> fit(ProductionRecipe recipe, StationSupplyOrder proposed, Map<String, Integer> budget,
            ResourceStockState stock, ProductionStationSpec station) {
        var available = new TreeMap<>(budget);
        var port = stock.resources().accounts().get(ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT)));
        if (port != null) for (var lot : port.lotQuantities().keySet()) {
            String kind = stock.resources().lots().get(lot).itemKind();
            available.put(kind, Math.addExact(budget.getOrDefault(kind, 0), stock.resources().unclaimedQuantity(port.id(), stock.owner().subject(), kind)));
        }
        for (int count = proposed.batches(); count > 0; count--) {
            var materials = recipe.allocate(available, count); if (materials.isEmpty()) continue;
            materials.orElseThrow().quantities().forEach((kind, quantity) -> budget.computeIfPresent(kind, (ignored, amount) -> Math.max(0,
                    amount - Math.max(0, quantity - present(stock, station.custody(ActorContainerItemOrder.StationPort.INPUT), kind)))));
            return Optional.of(new StationSupplyOrder(proposed.producer(), proposed.sequence(), proposed.recipe(), count,
                    materials.orElseThrow().quantities(), proposed.maintenance(), proposed.output()));
        }
        return Optional.empty();
    }
    private static SettlementProductionPlan.Step step(FrontierRuleset rules, ProductionStationOwnerState station, SubjectId id, ProductionRecipe.Id recipeId,
            SettlementProductionPlan.Phase phase, Map<String, Integer> materials, Optional<StationSupplyOrder> preparation,
            ResourceStockState stock, Collection<ResidentProfile> living, Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand,
            HouseholdFoodDemand.Demand food, List<ProductionStationOwnerState> stations, List<ContainerRecord> stores, long tick) {
        var recipe = rules.production().require(recipeId);
        var input = station.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var targets = new TreeMap<>(materials);
        if (phase != SettlementProductionPlan.Phase.DISPATCH && recipe.product().itemKind().equals(FoodCatalog.BREAD)
                && (station.supply().isPresent() || station.machine().operation().filter(operation -> !operation.transformed()).isPresent())) {
            if (station.supply().isEmpty()) station.machine().operation().filter(operation -> operation.materialsPresent(stock.resources()))
                    .flatMap(operation -> operation.inputCustody().materials()).ifPresent(bound ->
                    bound.lots().forEach((lot, count) -> targets.merge(stock.resources().lots().get(lot).itemKind(), count, Math::addExact)));
            int next = HouseholdFoodBuffer.nextBatches(rules, food, stock, stations, station, stores);
            if (next > 0) targets.merge("minecraft:wheat", Math.multiplyExact(next, recipe.inputUnitsPerBatch()), Math::addExact);
        }
        var outstanding = new TreeMap<String, Integer>();
        targets.forEach((kind, quantity) -> {
            int target = Math.max(0, quantity - incoming(couriers, station.owner(), input, kind));
            if (target > 0) outstanding.put(kind, target);
        });
        var fuels = new TreeMap<String, Long>();
        Optional<ResourceCustody.Container> fuelPort = Optional.empty(); long heat = 0, currentHeat = 0;
        Optional<String> preferred = Optional.empty();
        var dependencies = new TreeMap<String, Long>();
        var branch = demand.chain().stream().filter(value -> value.process().equals(recipeId.value())).findFirst();
        branch.ifPresent(value -> { dependencies.putAll(value.inputs()); value.fuels().forEach((kind, count) -> dependencies.merge(kind, count, Math::addExact)); });
        if (recipe.requiresCombustion() && phase != SettlementProductionPlan.Phase.DISPATCH) {
            rules.production().fuels().forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
            fuelPort = Optional.of(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
            preferred = branch.flatMap(value -> value.fuels().keySet().stream().sorted().findFirst());
            if (preferred.isEmpty()) preferred = stock.allocations().plan().flatMap(value -> value.step(station.owner()))
                    .filter(value -> value.recipe().equals(recipeId)).flatMap(SettlementProductionPlan.Step::preferredFuel);
            int speed = StationSupplyPlanning.provisioningSpeed(rules, recipe, living);
            if (speed > 0) {
                int batches = preparation.map(StationSupplyOrder::batches).orElse(1);
                long incomingHeat = 0;
                for (var fuel : fuels.entrySet()) incomingHeat = Math.addExact(incomingHeat, Math.multiplyExact(fuel.getValue(), incoming(couriers, station.owner(), fuelPort.orElseThrow(), fuel.getKey())));
                long backed = Math.addExact(station.machine().burnRemaining(tick), incomingHeat);
                currentHeat = Math.max(0, ProductionFuelPolicy.requiredBurnTicks(rules.workCatalog(), recipe, station.machine(), batches, speed, tick, 0) - backed);
                long floor = HouseholdFuelDemand.nextLoadBurnTicks(rules, food, stock, stations, station, stores, speed);
                heat = Math.max(currentHeat, Math.max(0, ProductionFuelPolicy.requiredBurnTicks(rules.workCatalog(), recipe, station.machine(), batches, speed, tick, floor) - backed));
            }
        }
        return new SettlementProductionPlan.Step(id, station.owner(), recipeId, phase, input, fuelPort,
                outstanding, preparation, fuels, preferred, heat, currentHeat, dependencies);
    }
    private static int incoming(Collection<LogisticsJob> jobs, CanonicalOwnerId owner, ResourceCustody destination, String kind) {
        return Math.toIntExact(jobs.stream().filter(job -> !job.pendingPickup() && job.pendingDestination(owner, destination, kind))
                .map(job -> (LogisticsJob.Materials) job.cargo()).mapToLong(cargo -> ((ActorContainerItemOrder.Portion.Fungible) cargo.trip().place().portion())
                        .lotQuantities().values().stream().mapToLong(Integer::longValue).sum()).sum());
    }
    private static int present(ResourceStockState stock, ResourceCustody.Container custody, String kind) {
        var account = ContainerResourceAccounts.id(custody); return stock.resources().accounts().containsKey(account) ? stock.resources().unclaimedQuantity(account, stock.owner().subject(), kind) : 0;
    }
}
