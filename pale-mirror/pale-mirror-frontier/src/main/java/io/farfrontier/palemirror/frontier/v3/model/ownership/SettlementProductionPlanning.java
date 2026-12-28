package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority;
import java.util.*;

/** One bounded economic decision over all installed stations. Work preparation
 * uses one material budget; station executors do not repeat this selection. */
public final class SettlementProductionPlanning {
    private SettlementProductionPlanning() { }
    /** Accepted execution declarations, not delivered or reserved stock. Phase,
     * movement and grant-generation churn do not change the promised pickup. */
    public record PickupCommitment(SubjectId job, EconomicResourceUse use, FungibleResourceCustodySupport.LotSelection source) { }
    /** Delivery dependencies exclude movement/phase revision churn, but include
     * accepted manifests and the exact remaining withdrawals through PLACE. */
    public record DeliveryCommitment(SubjectId job, EconomicResourceUse use, Map<SubjectId, Integer> manifest,
            List<FungibleResourceCustodySupport.LotSelection> pickups) {
        public DeliveryCommitment { manifest = Map.copyOf(manifest); pickups = List.copyOf(pickups); }
    }
    public static List<DeliveryCommitment> deliveryCommitments(Collection<LogisticsJob> jobs) {
        return jobs.stream().filter(job -> job.economicUse().isPresent())
                .filter(job -> job.pendingDestination(job.economicUse().orElseThrow().producer(),
                        job.economicUse().orElseThrow().destination(), job.economicUse().orElseThrow().item()))
                .sorted(Comparator.comparing(LogisticsJob::id).thenComparing(LogisticsJob::stop)).map(job -> {
                    var trip = ((LogisticsJob.Materials) job.cargo()).trip();
                    var pickups = job.pendingPickup() ? trip.pendingStops().stream().map(CargoTrip::material)
                            .map(portion -> new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities())).toList()
                            : List.<FungibleResourceCustodySupport.LotSelection>of();
                    return new DeliveryCommitment(job.id(), job.economicUse().orElseThrow(), CargoTrip.material(trip.place()).lotQuantities(), pickups);
                }).toList();
    }
    public static List<PickupCommitment> pickupCommitments(Collection<LogisticsJob> jobs) {
        return jobs.stream().filter(LogisticsJob::pendingPickup).filter(job -> job.economicUse().isPresent())
                .filter(job -> job.cargo() instanceof LogisticsJob.Materials)
                .sorted(Comparator.comparing(LogisticsJob::id).thenComparing(LogisticsJob::stop)).flatMap(job -> ((LogisticsJob.Materials) job.cargo()).trip()
                        .pendingStops().stream().map(CargoTrip::material).map(portion -> new PickupCommitment(job.id(), job.economicUse().orElseThrow(),
                            new FungibleResourceCustodySupport.LotSelection(portion.sourceAccountId(), portion.lotQuantities())))).toList();
    }
    /** Preserve the destination target for an accepted pickup with a live source. */
    static SettlementProductionPlan.Step retainPickups(SettlementProductionPlan.Step step, ResourceStockState stock, List<PickupCommitment> commitments) {
        if (step.phase() == SettlementProductionPlan.Phase.DISPATCH) return step;
        var applicable = commitments.stream().filter(value -> value.use().step().equals(step.id()) && value.use().producer().equals(step.producer()))
                .filter(value -> FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), value.source())).toList();
        var materials = new TreeMap<>(step.materials());
        var materialLoads = new TreeMap<String, Integer>();
        var fuelLoads = new TreeMap<String, Long>();
        for (var commitment : applicable) {
            var use = commitment.use();
            if (use.destination().equals(step.input()))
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
            long inTransit = fuelLoads.entrySet().stream().mapToLong(load -> Math.multiplyExact(load.getValue(), step.fuels().get(load.getKey()))).reduce(0L, Math::addExact);
            heat = Math.max(heat, Math.addExact(storedHeat, inTransit));
        }
        return new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(), step.phase(), step.input(), step.fuelPort(),
                materials, step.preparation(), step.fuels(), preferred, heat, step.currentHeat(), step.dependencies());
    }
    public static SettlementProductionPlan choose(FrontierRuleset rules, SettlementEconomyState economy,
            ResourceStockState stock, List<ContainerRecord> stores, List<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, SettlementActivityState activity, List<ProductionStationOwnerState> stations,
            Collection<LogisticsJob> couriers, OwnedProductionDemand.Result demand, long tick) {
        return choose(rules, economy, stock, stores, equipment, living, activity, stations, couriers,
                new OwnedProductionDemand.Execution(demand, Set.of()), tick);
    }
    public static SettlementProductionPlan choose(FrontierRuleset rules, SettlementEconomyState economy,
            ResourceStockState stock, List<ContainerRecord> stores, List<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, SettlementActivityState activity, List<ProductionStationOwnerState> stations,
            Collection<LogisticsJob> couriers, OwnedProductionDemand.Execution execution, long tick) {
        return choose(rules, economy, stock, stores, equipment, living, activity, stations, couriers, execution, tick, null);
    }
    public static SettlementProductionPlan choose(FrontierRuleset rules, SettlementEconomyState economy,
            ResourceStockState stock, List<ContainerRecord> stores, List<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, SettlementActivityState activity, List<ProductionStationOwnerState> stations,
            Collection<LogisticsJob> couriers, OwnedProductionDemand.Execution execution, long tick, StationDecision.Sink trace) {
        var demand = execution.demand();
        var selected = demand.chain().stream().collect(java.util.stream.Collectors.toMap(value -> value.process(), java.util.function.Function.identity()));
        var requests = demand.requests().stream().filter(request -> request.maintenance().isPresent() || selected.containsKey(request.recipe().id().value()))
                .map(request -> request.maintenance().isPresent() ? request : new OwnedProductionDemand.Request(request.recipe(),
                        Math.min(request.batches(), selected.get(request.recipe().id().value()).batches()), request.inputsReady())).toList();
        var remaining = new HashMap<String, Long>(); selected.forEach((id, process) -> remaining.put(id, process.batches()));
        var food = HouseholdFoodDemand.calculate(rules, List.copyOf(living), activity, stock, tick);
        var steps = new ArrayList<SettlementProductionPlan.Step>();
        var retained = new HashSet<SubjectId>();
        var ordered = stations.stream().sorted(Comparator.comparing(value -> value.station().id())).toList();
        var restorations = demand.capacityRestoration().keySet();
        var dependencies = selectedDependencies(demand);
        var recoveryPredecessors = recoveryPredecessors(dependencies, restorations);
        var priorities = priorities(rules, demand, dependencies);
        var forecastFuel = ProductionFuelArrivals.read(rules.production(), stock, ordered, couriers);
        var ranked = requests.stream()
                .sorted(Comparator.comparing((OwnedProductionDemand.Request request) -> priorities.get(request.recipe().product().itemKind()),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(request -> !restorations.contains(request.recipe().product().itemKind()))
                    .thenComparing(request -> !recoveryPredecessors.contains(request.recipe().product().itemKind()))).toList();
        var stationDemand = new OwnedProductionDemand.Result(ranked, demand.rawShortfalls(), demand.blocked(),
                demand.toolDeficits(), demand.supply(), demand.valuation(), demand.chain(), demand.targets(), demand.capacityRestoration(),
                demand.consumptions(), demand.sourcingSelections(), demand.independentFoodSupply(), demand.sourceCapacity(), demand.exportOrders(), demand.foodOutlook(), demand.workplaces(), demand.pendingAssessments());
        var priorOrders = new HashMap<CanonicalOwnerId, StationSupplyOrder>();
        var carried = new HashSet<SubjectId>();
        var repairTargets = new HashSet<SubjectId>();
        var lostTools = equipment.stream().filter(item -> item.retired() || !item.lastItem().economicOwnerId().equals(stock.owner().subject()))
                .map(item -> item.owner().subject()).collect(java.util.stream.Collectors.toSet());
        for (var state : ordered) {
            var prior = state.supply().filter(order -> stock.allocations().retains(state.owner(), order.output()))
                    .or(() -> stock.allocations().plan().flatMap(plan -> plan.step(state.owner()))
                            .flatMap(SettlementProductionPlan.Step::preparation)
                            .filter(order -> StationSupplyPlanning.accepts(rules, state) && order.sequence() == state.revision() + 1
                                    && stock.allocations().acceptsPreparation(order)))
                    .or(() -> economy.production().flatMap(plan -> plan.step(state.owner()))
                    .flatMap(SettlementProductionPlan.Step::preparation)
                    .filter(order -> StationSupplyPlanning.accepts(rules, state) && order.sequence() == state.revision() + 1))
                    // An unstarted ordinary order is not permanent ownership of
                    // this workplace. Follow today's selected production chain;
                    // machine work and exact-item maintenance close separately.
                    .filter(order -> {
                        if (execution.continuing().contains(order.output()) || retainOrder(state, order, demand, stock)) return true;
                        if (stillWanted(rules, state, order, demand, remaining)) { carried.add(order.output()); return true; }
                        return finishesBegun(rules, state, order, demand, equipment);
                    })
                    .filter(order -> order.maintenance().filter(item -> lostTools.contains(item.id())).isEmpty());
            prior.ifPresent(order -> {
                priorOrders.put(state.owner(), order);
                if (order.maintenance().isPresent()) repairTargets.add(order.output());
            });
            state.machine().operation().filter(operation -> rules.production().require(operation.recipeId()).outcome() instanceof ProductionRecipeOutcome.Repair)
                    .ifPresent(operation -> repairTargets.add(operation.outputId()));
        }
        for (var state : ordered) {
            var operation = state.machine().operation().orElse(null);
            if (operation != null) steps.add(step(rules, state, operation.outputId(), operation.recipeId(),
                    operation.transformed() ? SettlementProductionPlan.Phase.DISPATCH : SettlementProductionPlan.Phase.WORK,
                    Map.of(), Optional.empty(), stock, living, couriers, demand, food, stations, stores, tick));
            var order = priorOrders.get(state.owner());
            if (order != null) retained.add(order.output());
            if (order == null && StationSupplyPlanning.accepts(rules, state))
                order = StationSupplyPlanning.prepare(rules, state, stock, stores, equipment, living, stationDemand, tick, forecastFuel.availableHeat(), trace)
                        .filter(proposed -> proposed.maintenance().isEmpty() || repairTargets.add(proposed.output())).orElse(null);
            if (order != null) steps.add(step(rules, state, order.output(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                    order.materials(), Optional.of(order), stock, living, couriers, demand, food, stations, stores, tick));
        }
        var managed = new TreeSet<String>();
        rules.production().fuels().forEach(fuel -> managed.add(fuel.itemKind()));
        rules.production().recipes().forEach(recipe -> {
            managed.add(recipe.product().itemKind()); recipe.ingredients().forEach(input -> managed.addAll(input.acceptedItems()));
        });
        var warehouses = OwnedStockAvailability.supplyCustodies(economy.owner().subject(), stores).stream().map(ResourceCustody.Container::containerId)
                .collect(java.util.stream.Collectors.toSet());
        var commitments = pickupCommitments(couriers);
        var fuelsToProduce = demand.chain().stream().flatMap(process -> process.fuels().keySet().stream())
                .collect(java.util.stream.Collectors.toSet());
        var stationStates = ordered.stream().collect(java.util.stream.Collectors.toMap(ProductionStationOwnerState::owner, state -> state));
        var candidates = ProductionDeliveryContinuations.retain(rules, stock, steps, couriers, demand, equipment).stream()
                .map(step -> retainPickups(step, stock, commitments)).toList();
        var missingFirstInputs = new HashMap<SubjectId, Integer>();
        for (var step : candidates) if (step.phase() == SettlementProductionPlan.Phase.SUPPLY)
            missingFirstInputs.put(step.id(), missingFirstInputs(rules, step, stationStates.get(step.producer()), stock, living, couriers, tick));
        candidates = candidates.stream()
                .sorted(Comparator.comparing((SettlementProductionPlan.Step step) ->
                        priorities.get(rules.production().require(step.recipe()).product().itemKind()), Comparator.nullsLast(Comparator.naturalOrder()))
                        // At equal urgency, restore the exact tool that supplies the
                        // chain before allocating another batch's uncommitted fuel.
                        .thenComparing(step -> step.preparation().flatMap(StationSupplyOrder::maintenance).isEmpty()
                                || !restorations.contains(rules.production().require(step.recipe()).product().itemKind()))
                        .thenComparing(step -> step.phase() != SettlementProductionPlan.Phase.WORK)
                        .thenComparing(step -> !restorations.contains(rules.production().require(step.recipe()).product().itemKind()))
                        .thenComparing(step -> !recoveryPredecessors.contains(rules.production().require(step.recipe()).product().itemKind()))
                        .thenComparingInt(step -> missingFirstInputs.getOrDefault(step.id(), 0))
                        .thenComparing(step -> !retained.contains(step.id()))
                        .thenComparing(step -> !fuelsToProduce.contains(rules.production().require(step.recipe()).product().itemKind()))
                        .thenComparingLong(SettlementProductionPlan.Step::currentHeat)
                        .thenComparing(step -> step.id().value())).toList();
        var allocation = new SettlementWorkAllocation(stock, warehouses, managed, demand.workplaces(), execution.completionFuels());
        var feedstock = new HashSet<String>();
        demand.chain().forEach(process -> feedstock.addAll(process.inputs().keySet()));
        demand.workplaces().forEach(workplace -> feedstock.addAll(workplace.materials().keySet()));
        if (rules.labour().commonWork().isPresent()) allocation.burnStored(feedstock);
        allocation.retainPickups(candidates, commitments);
        var ready = new HashSet<SubjectId>();
        var staged = new HashSet<SubjectId>();
        var barred = new HashSet<SubjectId>();
        for (var step : candidates) {
            if (step.phase() == SettlementProductionPlan.Phase.DISPATCH || step.phase() == SettlementProductionPlan.Phase.RESTOCK) continue;
            if (step.phase() == SettlementProductionPlan.Phase.WORK) {
                if (allocation.resume(step)) ready.add(step.id());
                continue;
            }
            var order = step.preparation().orElseThrow();
            boolean existing = retained.contains(step.id());
            // The plan booked these batches as new ones, so a carried order uses up that allowance.
            boolean booked = !existing || carried.contains(step.id());
            int limit = !booked || order.maintenance().isPresent() ? order.batches()
                    : Math.toIntExact(Math.min(order.batches(), remaining.getOrDefault(step.recipe().value(), 0L)));
            if (order.maintenance().isEmpty()) limit = Math.min(limit, demand.definition().stream().flatMap(value -> value.completions().stream())
                    .filter(value -> value.output().equals(order.output()) && value.matches(stationStates.get(step.producer()), stock))
                    .mapToInt(ProductionCompletion::nextBatches).min().orElse(limit));
            var recipe = rules.production().require(step.recipe());
            var station = stationStates.get(step.producer());
            int speed = StationSupplyPlanning.provisioningSpeed(rules, recipe, living);
            if (speed == 0) continue;
            long perBatch = ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed);
            long backed = backedHeat(step.id(), step.fuels(), step.fuelPort(), station, couriers, tick);
            if (order.maintenance().isPresent() && step.fuelPort().isPresent()) backed -= station.machine().burnRemaining(tick);
            var leftover = leftoverFuel(rules, step, station, stock, couriers, perBatch, tick);
            if (!leftover.isEmpty()) allocation.topUpOnly(step.id(), leftover);
            var supplied = allocation.prepare(step, recipe, limit,
                    couriers, perBatch, backed, trace);
            if (supplied.isEmpty() && !leftover.isEmpty()) {
                barred.add(step.id()); allocation.withdraw(step.id());
                continue;
            }
            if (supplied.isEmpty()) {
                boolean repairCapacity = order.maintenance().isPresent() && restorations.contains(recipe.product().itemKind());
                if (limit > 0 && allocation.stageInputs(step, recipe, limit, couriers, perBatch, backed, repairCapacity, forecastFuel)) {
                    if (trace != null) trace.accept(new StationDecision(station.station().id().value(), recipe.id().value(), "TRANSPORT_ONLY",
                            Map.of("intentKey", order.intent().resultKey(), "limit", limit, "step", step.id().value())));
                    staged.add(step.id());
                    if (booked && order.maintenance().isEmpty())
                        remaining.merge(step.recipe().value(), -(long) limit, Math::addExact);
                }
                continue;
            }
            var batch = supplied.orElseThrow();
            ready.add(step.id());
            if (carried.contains(step.id())) remaining.merge(step.recipe().value(), -(long) batch.batches(), Math::addExact);
            if (existing || order.maintenance().isPresent()) continue;
            remaining.merge(step.recipe().value(), -(long) batch.batches(), Math::addExact);
            var resized = new StationSupplyOrder(order.producer(), order.sequence(), order.recipe(), batch.batches(),
                    batch.materials(), order.maintenance(), order.output());
            allocation.resize(step(rules, station, step.id(), step.recipe(), step.phase(), resized.materials(), Optional.of(resized),
                    stock, living, couriers, demand, food, stations, stores, tick), step);
        }
        var delivering = couriers.stream().filter(job -> job.phase() != LogisticsJob.Phase.CLEARING && job.phase() != LogisticsJob.Phase.RELEASING)
                .filter(job -> !job.pendingPickup() || job.cargo() instanceof LogisticsJob.Materials material && !material.trip().gathered().isEmpty())
                .flatMap(job -> job.economicUse().stream()).map(EconomicResourceUse::step).collect(java.util.stream.Collectors.toCollection(HashSet::new));
        stock.access().values().forEach(access -> access.economicUse().ifPresent(use -> delivering.add(use.step())));
        var executable = candidates.stream().filter(step -> !barred.contains(step.id())).filter(step -> step.phase() != SettlementProductionPlan.Phase.SUPPLY
                || ready.contains(step.id()) || staged.contains(step.id()) || allocation.hasPickup(step.id()) || delivering.contains(step.id())
                || execution.continuing().contains(step.id())
                || retained.contains(step.id()) && step.preparation().orElseThrow().maintenance().isPresent())
                .map(allocation::resized).toList();
        // A single unfinished operation can accumulate the residue. Do not take
        // heat from a finishable batch or start several equally stranded ones.
        executable.stream().filter(step -> step.phase() == SettlementProductionPlan.Phase.WORK && !ready.contains(step.id()))
                .anyMatch(allocation::reservePartialHeat);
        var finalSteps = new ArrayList<SettlementProductionPlan.Step>(executable.size());
        var equipmentStations = executable.stream().filter(step -> ready.contains(step.id())
                && rules.production().require(step.recipe()).outcome() instanceof ProductionRecipeOutcome.Individual)
                .collect(java.util.stream.Collectors.groupingBy(SettlementProductionPlan.Step::recipe, java.util.stream.Collectors.counting()));
        for (var step : executable) {
            if (ready.contains(step.id()) && step.preparation().flatMap(StationSupplyOrder::maintenance).isEmpty()) {
                var aggregate = selected.get(step.recipe().value());
                var stationKey = step.producer().subject(); var recipeKey = step.recipe();
                var target = rules.production().require(recipeKey).outcome() instanceof ProductionRecipeOutcome.Repair ? Optional.of(step.id()) : Optional.<SubjectId>empty();
                var local = ProductionWorkplace.find(demand.workplaces(), stationKey, recipeKey.value(), target);
                var process = local.map(value -> new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess(
                        value.recipe(), rules.production().require(recipeKey).product().itemKind(), value.batches(), value.materials(), value.fuels())).orElse(aggregate);
                if (process != null && equipmentStations.containsKey(step.recipe())) {
                    long share = local.isPresent() ? process.batches() : process.batches() / equipmentStations.get(step.recipe());
                    step = allocation.toolInputs(step, rules.production().require(step.recipe()), process.inputs(), share, couriers, executable, stationStates);
                }
                allocation.replenish(step, process == null ? Set.of() : process.fuels().keySet());
            }
            finalSteps.add(step);
        }
        // Once every selected step has its share, a trip that has to be made anyway also brings the next portions.
        // Repairs are no exception: the bench keeps what one tool leaves over for the next.
        rules.labour().commonWork().ifPresent(work -> finalSteps.replaceAll(step -> !ready.contains(step.id()) ? step
                : allocation.fillInputTrip(step, work.tripLoad(), finalSteps, stationStates, couriers)));
        int fuelLot = rules.goodsTrade().supplyPlanning().stationFuelLot();
        if (fuelLot > 0) {
            finalSteps.stream().filter(step -> ready.contains(step.id()) && step.recipe().equals(BakeryRecipes.BREAD))
                    .forEach(step -> allocation.fillFuelTrip(step, fuelLot, 1, feedstock, finalSteps, stationStates, couriers));
            // The other hearths come after the ovens and leave half of the free fuel in the store.
            rules.labour().commonWork().ifPresent(work -> finalSteps.stream()
                    .filter(step -> ready.contains(step.id()) && !step.recipe().equals(BakeryRecipes.BREAD))
                    .forEach(step -> allocation.fillFuelTrip(step, work.tripLoad(), 2, feedstock, finalSteps, stationStates, couriers)));
        }
        var withBuffers = ProductionDeliveryContinuations.retainBufferedInputs(stock, finalSteps, couriers, demand);
        // Revalidate the exact order *after* allocating the selected programme.
        // Holding identity during PLACE cannot renew TAKE or fund an operation.
        if (!couriers.isEmpty()) {
            withBuffers = withBuffers.stream().map(step -> {
                if (step.phase() != SettlementProductionPlan.Phase.RESTOCK) return step;
                var station = stationStates.get(step.producer());
                if (station == null || station.supply().isEmpty()) return step;
                var order = station.supply().orElseThrow();
                if (order.maintenance().isEmpty() || !order.output().equals(step.id())
                        || !order.recipe().equals(step.recipe())
                        || !stock.allocations().currentIntent(order.intent()).orElse(false)
                        || demand.workplaces().stream().anyMatch(work -> work.station().equals(station.station().id())
                                || work.maintenanceTarget().filter(order.output()::equals).isPresent())
                        || StationSupplyPlanning.provisioningSpeed(rules, rules.production().require(step.recipe()), living) == 0)
                    return step;
                var prior = stock.allocations().plan().orElseThrow().step(station.owner()).orElseThrow();
                if (!ProductionDeliveryContinuations.usefulRepairDelivery(rules, stock, prior, steps, couriers, demand, equipment))
                    return step;
                return new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(),
                        SettlementProductionPlan.Phase.SUPPLY, step.input(), step.fuelPort(), step.materials(),
                        Optional.of(order), step.fuels(), step.preferredFuel(), 0, 0, Map.of());
            }).toList();
        }
        if (trace != null) for (var station : ordered) {
            var order = station.supply().filter(value -> value.maintenance().isPresent()).orElse(null);
            if (order == null) continue;
            var next = withBuffers.stream().filter(step -> step.id().equals(order.output())).findFirst();
            trace.accept(new StationDecision(station.station().id().value(), order.recipe().value(), "REPAIR_REVIEW",
                    Map.of("step", order.output().value(), "intentKey", order.intent().resultKey(),
                            "stockRevision", stock.revision(), "stationRevision", station.revision(),
                            "continuing", execution.continuing().contains(order.output()),
                            "retained", retained.contains(order.output()), "delivering", delivering.contains(order.output()),
                            "nextPhase", next.map(step -> step.phase().name()).orElse("NONE"),
                            "nextProducer", next.map(step -> step.producer().subject().value()).orElse("NONE"),
                            "ready", ready.contains(order.output()))));
        }
        return new SettlementProductionPlan(economy.owner(), economy.production().map(SettlementProductionPlan::sequence).orElse(0L) + 1,
                warehouses, managed, withBuffers, demand.rawShortfalls(), demand.chain(), demand.supply(), demand.targets(), allocation.groups(), demand.consumptions(),
                demand.definition().map(value -> value.commitments().minimumUrgent()).orElse(List.of()),
                demand.definition().map(OwnedProductionDemand.Definition::sourceRequests).orElse(List.of()),
                demand.definition().flatMap(OwnedProductionDemand.Definition::materialProgramme));
    }

    private static boolean retainOrder(ProductionStationOwnerState station, StationSupplyOrder order,
            OwnedProductionDemand.Result demand, ResourceStockState stock) {
        return demand.definition().map(definition -> definition.completions().stream().anyMatch(completion ->
                        completion.preparation().filter(order::equals).isPresent() && completion.matches(station, stock)))
                .orElseGet(() -> station.supply().isEmpty() && stock.allocations().retains(station.owner(), order.output())
                        || ProductionWorkplace.find(demand.workplaces(), station.station().id(), order.recipe().value(), order.maintenance().map(ExactItemStack::id)).isPresent());
    }

    /** The search may book the batches of a waiting order as fresh ones of the same recipe. Withdrawing it then
     * only turns its couriers round before an equal order is given out. Another recipe chosen for this
     * workplace, or a plan without this one, still releases it. */
    private static boolean stillWanted(FrontierRuleset rules, ProductionStationOwnerState station, StationSupplyOrder order,
            OwnedProductionDemand.Result demand, Map<String, Long> remaining) {
        if (!rules.goodsTrade().supplyPlanning().keepsStationOrders() || order.maintenance().isPresent()
                || station.supply().filter(order::equals).isEmpty() || remaining.getOrDefault(order.recipe().value(), 0L) < 1) return false;
        var here = demand.workplaces().stream().filter(work -> work.station().equals(station.station().id())).toList();
        return here.isEmpty() || here.stream().anyMatch(work -> work.recipe().equals(order.recipe().value()));
    }

    /** Fuel lying in the hearth that cannot heat even one batch. Without more of its kind the order is released,
     * and the couriers empty the place for another fuel. */
    private static Set<String> leftoverFuel(FrontierRuleset rules, SettlementProductionPlan.Step step, ProductionStationOwnerState station,
            ResourceStockState stock, Collection<LogisticsJob> couriers, long perBatch, long tick) {
        if (rules.labour().commonWork().isEmpty() || step.fuelPort().isEmpty()) return Set.of();
        var port = step.fuelPort().orElseThrow(); var held = new TreeSet<String>(); long heat = station.machine().burnRemaining(tick);
        for (var fuel : step.fuels().entrySet()) {
            int count = present(stock, port, fuel.getKey());
            if (count == 0) continue;
            held.add(fuel.getKey());
            heat = Math.addExact(heat, Math.multiplyExact(fuel.getValue(), count + incoming(couriers, step.id(), station.owner(), port, fuel.getKey())));
        }
        return heat >= perBatch ? Set.of() : held;
    }

    /** A small shift of the forecast is no reason to undo goods already on their way. The begun order keeps its place
     * until this workplace has other work it can start now. It is served last, so the chosen chain
     * takes its materials first, and an order left without materials is still released. A begun repair is not exchanged
     * for that of another worn tool either, while its own tool is still there in the same condition. */
    private static boolean finishesBegun(FrontierRuleset rules, ProductionStationOwnerState station, StationSupplyOrder order,
            OwnedProductionDemand.Result demand, List<ExactEquipmentState> equipment) {
        if (rules.labour().commonWork().isEmpty() || station.supply().filter(order::equals).isEmpty()) return false;
        if (order.maintenance().isPresent()) return equipment.stream().flatMap(item -> item.currentItem().stream())
                .anyMatch(order::matchesMaintenance);
        if (!(rules.production().require(order.recipe()).outcome() instanceof ProductionRecipeOutcome.Fungible)) return false;
        var here = demand.workplaces().stream().filter(work -> work.station().equals(station.station().id()))
                .map(ProductionWorkplace::recipe).collect(java.util.stream.Collectors.toSet());
        return demand.requests().stream().noneMatch(request -> request.inputsReady() && !request.recipe().id().equals(order.recipe())
                && here.contains(request.recipe().id().value()));
    }

    /** Prefer the otherwise equally urgent first batch with fewer port
     * shortages. Warehouse supplies must still be allocated to that batch. */
    private static int missingFirstInputs(FrontierRuleset rules, SettlementProductionPlan.Step step, ProductionStationOwnerState station,
            ResourceStockState stock, Collection<ResidentProfile> workers, Collection<LogisticsJob> couriers, long tick) {
        var order = step.preparation().orElseThrow();
        var recipe = rules.production().require(order.recipe());
        var supplied = new TreeMap<String, Integer>();
        order.materials().forEach((item, limit) -> supplied.put(item,
                Math.min(limit, present(stock, step.input(), item) + incoming(couriers, step.id(), station.owner(), step.input(), item))));
        int missing = recipe.allocate(supplied, 1).isEmpty() ? 1 : 0;
        if (!recipe.requiresCombustion()) return missing;
        int speed = StationSupplyPlanning.provisioningSpeed(rules, recipe, workers);
        if (speed == 0) return Integer.MAX_VALUE;
        long heat = backedHeat(step.id(), step.fuels(), step.fuelPort(), station, couriers, tick);
        var port = step.fuelPort().orElseThrow();
        for (var fuel : step.fuels().entrySet())
            heat = Math.addExact(heat, Math.multiplyExact(fuel.getValue(), present(stock, port, fuel.getKey())));
        return heat < ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed) ? missing + 1 : missing;
    }

    /** The earliest downstream shortage also sets the priority of its selected inputs. */
    private static Map<String, SupplyPriority> priorities(FrontierRuleset rules, OwnedProductionDemand.Result demand,
            Map<String, Set<String>> inputs) {
        var priorities = new HashMap<String, SupplyPriority>();
        demand.supply().demands().forEach((item, need) -> {
            long missing = Math.addExact(need.purchase(), Math.addExact(need.production(), need.recoveryProduction()));
            if (missing == 0) return;
            var policy = rules.goodsTrade().supplyPlanning().commodities().get(item);
            priorities.put(item, SupplyPriority.from(missing, demand.targets().getOrDefault(item, missing),
                    Optional.of(need), policy == null ? 0 : policy.leadTicks()));
        });
        if (rules.goodsTrade().supplyPlanning().plansAhead())
            (rules.labour().commonWork().filter(io.farfrontier.palemirror.frontier.v3.model.work.WorkRules::scarceToolsFirst).isPresent()
                    ? scarceTools(rules, demand.toolDeficits()) : stoppedTrades(rules, demand.toolDeficits())).forEach((tool, urgency) -> priorities.merge(tool, urgency,
                    (first, second) -> first.compareTo(second) <= 0 ? first : second));
        demand.capacityRestoration().forEach((tool, consumers) ->
                consumers.forEach(consumer -> inputs.computeIfAbsent(consumer, ignored -> new TreeSet<>()).add(tool)));
        var changed = new ArrayDeque<>(priorities.keySet());
        while (!changed.isEmpty()) {
            String item = changed.removeFirst();
            var priority = priorities.get(item);
            for (String dependency : inputs.getOrDefault(item, Set.of())) {
                var previous = priorities.get(dependency);
                if (previous == null || priority.compareTo(previous) < 0) {
                    priorities.put(dependency, priority);
                    changed.addLast(dependency);
                }
            }
        }
        return priorities;
    }

    /** A trade without one usable tool stands still, so its tool goes before the spare of a trade that is working and
     * before goods made for the store. A repair adds no unit to the supply plan and would otherwise carry no urgency. */
    static Map<String, SupplyPriority> stoppedTrades(FrontierRuleset rules, List<EquipmentStockProjection.Deficit> deficits) {
        var result = new HashMap<String, SupplyPriority>();
        for (var deficit : deficits) {
            var need = deficit.demand();
            if (need.plannedWear() == 0 || deficit.missingUnits() < need.concurrentUnits()) continue;
            var urgency = new SupplyPriority(SupplyPriority.Tier.PRODUCTION, 0, need.concurrentUnits(), need.concurrentUnits());
            rules.tools().definitions().values().stream().filter(need::supports).forEach(tool -> result.put(tool.itemKind(), urgency));
        }
        return Map.copyOf(result);
    }

    /** Every trade that will run out of tools within its planned work, ranked by how much of that work has no tool.
     * One more hoe for another pair of hands used to tie with the last pickaxe, and a tie went by the item's name. */
    static Map<String, SupplyPriority> scarceTools(FrontierRuleset rules, List<EquipmentStockProjection.Deficit> deficits) {
        var result = new HashMap<>(stoppedTrades(rules, deficits));
        for (var deficit : deficits) {
            var need = deficit.demand();
            if (deficit.missingWear() == 0) continue;
            var urgency = new SupplyPriority(SupplyPriority.Tier.PRODUCTION, 0, deficit.missingWear(), need.plannedWear());
            rules.tools().definitions().values().stream().filter(need::supports).forEach(tool -> result.merge(tool.itemKind(), urgency,
                    (first, second) -> first.compareTo(second) <= 0 ? first : second));
        }
        return Map.copyOf(result);
    }

    private static Map<String, Set<String>> selectedDependencies(OwnedProductionDemand.Result demand) {
        var inputs = new HashMap<String, Set<String>>();
        for (var process : demand.chain()) {
            var dependencies = inputs.computeIfAbsent(process.product(), ignored -> new TreeSet<>());
            dependencies.addAll(process.inputs().keySet());
            dependencies.addAll(process.fuels().keySet());
        }
        return inputs;
    }

    /** At equal downstream urgency, complete selected prerequisites of productive
     * equipment before another consumer's competing new operation at the same
     * workplace. Only the already selected material chain can contribute. */
    private static Set<String> recoveryPredecessors(Map<String, Set<String>> inputs, Set<String> restorations) {
        var pending = new ArrayDeque<>(restorations.stream().filter(inputs::containsKey).toList());
        var reached = new HashSet<String>();
        while (!pending.isEmpty()) {
            var item = pending.removeFirst();
            if (reached.add(item)) inputs.getOrDefault(item, Set.of()).stream().filter(inputs::containsKey).forEach(pending::addLast);
        }
        return Set.copyOf(reached);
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
            int target = Math.max(0, quantity - incoming(couriers, id, station.owner(), input, kind));
            if (target > 0) outstanding.put(kind, target);
        });
        var fuels = new TreeMap<String, Long>();
        Optional<ResourceCustody.Container> fuelPort = Optional.empty(); long heat = 0, currentHeat = 0;
        Optional<String> preferred = Optional.empty();
        var dependencies = new TreeMap<String, Long>();
        var target = recipe.outcome() instanceof ProductionRecipeOutcome.Repair ? Optional.of(id) : Optional.<SubjectId>empty();
        var workplace = ProductionWorkplace.find(demand.workplaces(), station.station().id(), recipeId.value(), target);
        var branch = workplace.stream()
                .map(value -> new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess(value.recipe(), recipe.product().itemKind(), value.batches(), value.materials(), value.fuels()))
                .findFirst().or(() -> demand.chain().stream().filter(value -> value.process().equals(recipeId.value())).findFirst());
        branch.ifPresent(value -> { dependencies.putAll(value.inputs()); value.fuels().forEach((kind, count) -> dependencies.merge(kind, count, Math::addExact)); });
        if (recipe.requiresCombustion() && phase != SettlementProductionPlan.Phase.DISPATCH) {
            rules.production().fuelsFor(recipe, branch.map(value -> value.fuels().keySet()).orElse(Set.of())).forEach(fuel -> fuels.put(fuel.itemKind(), fuel.burnTicks()));
            fuelPort = Optional.of(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
            var port = fuelPort.orElseThrow();
            preferred = branch.flatMap(value -> value.fuels().keySet().stream().min(Comparator
                    .comparing((String kind) -> present(stock, port, kind) == 0)
                    .thenComparing(Comparator.comparingLong((String kind) -> value.fuels().get(kind)).reversed())
                    .thenComparing(Comparator.naturalOrder())));
            if (preferred.isEmpty()) preferred = stock.allocations().plan().flatMap(value -> value.step(station.owner()))
                    .filter(value -> value.recipe().equals(recipeId)).flatMap(SettlementProductionPlan.Step::preferredFuel);
            int speed = StationSupplyPlanning.provisioningSpeed(rules, recipe, living);
            if (speed > 0) {
                int batches = preparation.map(StationSupplyOrder::batches).orElse(1);
                // A repair vacancy is released on stationary supplies, which must
                // still be usable after the exact item returns and is transported.
                long backed = preparation.flatMap(StationSupplyOrder::maintenance).isPresent()
                        ? 0 : backedHeat(id, fuels, fuelPort, station, couriers, tick);
                currentHeat = Math.max(0, ProductionFuelPolicy.requiredBurnTicks(rules.workCatalog(), recipe, station.machine(), batches, speed, tick, 0) - backed);
                long floor = HouseholdFuelDemand.nextLoadBurnTicks(rules, food, stock, stations, station, stores, speed);
                if (recipe.id().equals(BakeryRecipes.BREAD) && workplace.isPresent())
                    floor = Math.max(floor, selectedBakeryFuelLoad(rules, food, demand, workplace.orElseThrow(), stations, recipe, speed));
                heat = Math.max(currentHeat, Math.max(0, ProductionFuelPolicy.requiredBurnTicks(rules.workCatalog(), recipe, station.machine(), batches, speed, tick, floor) - backed));
            }
        }
        if (phase == SettlementProductionPlan.Phase.WORK && recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                && demand.definition().filter(definition -> definition.completions().stream().noneMatch(completion ->
                        completion.operation().isPresent() && completion.output().equals(id) && completion.matches(station, stock))).isPresent()) {
            heat = 0; currentHeat = 0;
        }
        return new SettlementProductionPlan.Step(id, station.owner(), recipeId, phase, input, fuelPort,
                outstanding, preparation, fuels, preferred, heat, currentHeat, dependencies);
    }

    /** A funded bakery may stage one lead-time load of its selected future heat.
     * This remains an optional actual fuel allocation after mandatory groups,
     * never an ingredient grant or evidence of the next batch's availability. */
    private static long selectedBakeryFuelLoad(FrontierRuleset rules, HouseholdFoodDemand.Demand food,
            OwnedProductionDemand.Result demand, ProductionWorkplace selected, List<ProductionStationOwnerState> stations,
            ProductionRecipe recipe, int speed) {
        if (food.breadMissing() == 0 || selected.fuels().isEmpty()
                || demand.chain().stream().anyMatch(process -> process.inputs().keySet().stream().anyMatch(selected.fuels()::containsKey))
                || stations.stream().flatMap(station -> station.supply().stream())
                    .anyMatch(order -> order.materials().keySet().stream().anyMatch(selected.fuels()::containsKey))) return 0;
        long heat = selected.fuels().entrySet().stream().mapToLong(entry ->
                Math.multiplyExact(entry.getValue(), rules.production().requireFuel(entry.getKey()).burnTicks())).reduce(0, Math::addExact);
        long need = Math.multiplyExact(Math.ceilDiv(food.breadMissing(), recipe.product().quantity()),
                ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed));
        long lead = rules.goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks();
        return Math.min(heat, Math.min(need, lead));
    }
    private static long backedHeat(SubjectId step, Map<String, Long> fuels, Optional<ResourceCustody.Container> port,
            ProductionStationOwnerState station, Collection<LogisticsJob> couriers, long tick) {
        if (port.isEmpty()) return 0;
        long heat = station.machine().burnRemaining(tick);
        for (var fuel : fuels.entrySet()) heat = Math.addExact(heat, Math.multiplyExact(fuel.getValue(),
                incoming(couriers, step, station.owner(), port.orElseThrow(), fuel.getKey())));
        return heat;
    }

    static int incoming(Collection<LogisticsJob> jobs, SubjectId step, CanonicalOwnerId owner, ResourceCustody destination, String kind) {
        return Math.toIntExact(jobs.stream().filter(job -> job.pendingDestination(owner, destination, kind))
                .filter(job -> job.economicUse().filter(use -> use.step().equals(step) && use.producer().equals(owner)
                        && use.destination().equals(destination) && use.item().equals(kind)).isPresent())
                .mapToLong(job -> {
                    var trip = ((LogisticsJob.Materials) job.cargo()).trip();
                    return job.pendingPickup() ? trip.gathered().values().stream().mapToLong(Integer::longValue).sum()
                            : CargoTrip.material(trip.place()).quantity();
                }).sum());
    }
    static int present(ResourceStockState stock, ResourceCustody.Container custody, String kind) {
        var account = ContainerResourceAccounts.id(custody); return stock.resources().accounts().containsKey(account) ? stock.resources().unclaimedQuantity(account, stock.owner().subject(), kind) : 0;
    }
}
