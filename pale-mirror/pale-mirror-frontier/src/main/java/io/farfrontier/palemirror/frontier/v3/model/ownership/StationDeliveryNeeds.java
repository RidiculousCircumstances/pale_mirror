package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import java.util.*;

/** Production supplies neutral requests. Couriers receive no recipes or machine
 * clocks and cannot decide what this producer should manufacture. */
public final class StationDeliveryNeeds {
    private StationDeliveryNeeds() { }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick) {
        return read(rules, state, stock, stores, equipment, exterior, speed, tick, 0);
    }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick, long backedHeatFloor) {
        return read(rules, state, stock, stores, equipment, exterior, speed, tick, backedHeatFloor, Map.of());
    }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick,
            long backedHeatFloor, Map<String, Integer> successorInputs) {
        return read(rules, state, stock, stores, equipment, exterior, speed, tick, backedHeatFloor, successorInputs, List.of());
    }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick,
            long backedHeatFloor, Map<String, Integer> successorInputs, Collection<CargoDeliveryNeed> previous) {
        return read(rules, state, stock, stores, equipment, exterior, speed, tick, backedHeatFloor, successorInputs, previous, List.of());
    }
    public static List<CargoDeliveryNeed> read(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick,
            long backedHeatFloor, Map<String, Integer> successorInputs, Collection<CargoDeliveryNeed> previous, Collection<LogisticsJob> couriers) {
        var result = new ArrayList<>(readPorts(rules, state, stock, stores, equipment, exterior, speed, tick, backedHeatFloor, successorInputs, previous));
        reclaimMaintenanceTarget(state, stock, equipment, exterior, result);
        var accepted = stock.allocations().plan().flatMap(plan -> plan.step(state.owner()));
        reclaimReleasedInputs(rules, state, stock, exterior, speed, tick, couriers, result);
        if (accepted.isEmpty()) {
            return obligations(state, stock, StationReplenishmentSchedule.date(rules, state, stock, speed, tick,
                    prioritizeActiveHeat(rules, state, stock, tick, couriers, receivableFuel(rules, state, stock, speed, tick, result)), previous));
        }
        var step = accepted.orElseThrow();
        // A committed first batch can receive its materials and heat together.
        // Physical arrival is still required before binding the operation.
        var firstBatch = step.phase() == SettlementProductionPlan.Phase.SUPPLY && !stock.allocations().shortfalls().contains(step.id())
                ? state.supply().filter(order -> order.output().equals(step.id()))
                    .flatMap(order -> firstInputs(rules.production(), state, stock, order))
                : Optional.<Map<String, Integer>>empty();
        // Needs reach the courier in list order, so equal needs must not follow the hash order of one process.
        var assigned = stock.allocations().remaining().entrySet().stream()
                .filter(entry -> entry.getKey().producer().equals(state.owner()) && entry.getKey().step().equals(step.id()))
                .sorted(Comparator.comparing((Map.Entry<EconomicResourceUse, Long> entry) -> entry.getKey().destination().containerId())
                        .thenComparing(entry -> entry.getKey().item()).thenComparing(entry -> entry.getKey().destination().toString())).toList();
        for (var entry : assigned) {
            var use = entry.getKey();
            var target = use.destination().equals(step.input()) ? ActorContainerItemOrder.StationPort.INPUT : ActorContainerItemOrder.StationPort.FUEL;
            long carried = SettlementProductionPlanning.incoming(couriers, step.id(), state.owner(), use.destination(), use.item());
            long pinned = pinnedPickup(stock, use);
            long quantity = entry.getValue() + carried + pinned;
            long urgent = target == ActorContainerItemOrder.StationPort.FUEL
                    ? urgentFuel(rules, state, stock, speed, tick, use.item(), firstBatch.isPresent())
                    : firstBatch.map(inputs -> inputs.getOrDefault(use.item(), 0)).orElse(0);
            boolean priority = urgent > carried + pinned && couriers.stream()
                    .noneMatch(job -> job.pendingPickup() && job.economicUse().filter(use::equals).isPresent());
            // Ignition controls dispatch priority. The same trip can carry
            // more fuel already assigned to this batch, up to the port's stack.
            if (target == ActorContainerItemOrder.StationPort.FUEL) {
                var fuel = stock.resources().accounts().get(ContainerResourceAccounts.id(use.destination()));
                long compatible = fuel == null ? 0 : fuel.lotQuantities().entrySet().stream()
                        .filter(lot -> stock.resources().lots().get(lot.getKey()).itemKind().equals(use.item()))
                        .mapToLong(Map.Entry::getValue).sum();
                quantity = Math.min(quantity, Math.max(0, 64 - compatible));
            }
            if (quantity <= 0) continue;
            var rank = CargoDeliveryNeed.Priority.ROUTINE;
            if (priority) {
                rank = CargoDeliveryNeed.Priority.BLOCKING;
                if (Math.min(64, quantity) >= urgent && completesStationInputs(rules, state, stock, firstBatch, target, speed, tick))
                    rank = CargoDeliveryNeed.Priority.LAST_INPUT;
            }
            result.add(new CargoDeliveryNeed(state.owner(), id(state, 0, (target == ActorContainerItemOrder.StationPort.INPUT ? "input-" : "fuel-") + use.item()),
                    new CargoDeliveryNeed.Supply(port(state, target, exterior)), new CargoDeliveryNeed.Material(use.item(), Math.toIntExact(Math.min(64, quantity)),
                        Math.toIntExact(Math.min(Math.min(64, quantity), Math.max(1, urgent)))), rank));
        }
        return obligations(state, stock, StationReplenishmentSchedule.date(rules, state, stock, speed, tick,
                prioritizeActiveHeat(rules, state, stock, tick, couriers, receivableFuel(rules, state, stock, speed, tick, result)), previous));
    }
    /** Fuel of another kind waits for the slot only while the current work will
     * drain it. Until then the assignment stands, but there is nothing to carry.
     * A courier still on the way is no exception: the source would refuse it, and
     * the standing request would send it again at once. */
    private static List<CargoDeliveryNeed> receivableFuel(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            int speed, long tick, List<CargoDeliveryNeed> needs) {
        if (state.station().fuelSlot().isEmpty() || speed < 1) return needs;
        var fuel = state.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var requirement = Optional.of(StationFuelReceiving.Requirement.read(rules, state, speed, tick));
        return needs.stream().filter(need -> need.materialDestination().filter(fuel::equals).isEmpty()
                || !(need.payload() instanceof CargoDeliveryNeed.Material material)
                || StationFuelReceiving.decide(state, stock.resources(), material.kind(), requirement, rules.production(), tick)
                    != StationFuelReceiving.Decision.SELECT_STORAGE).toList();
    }
    /** The bench holds one tool. Until the finished one has left, a courier with the next could only carry it back. */
    private static boolean maintenanceSlotTaken(ProductionStationOwnerState state, StationSupplyOrder order,
            Collection<ExactEquipmentState> equipment) {
        if (order.maintenance().isEmpty() || state.station().maintenanceSlot().isEmpty()) return false;
        var slot = new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().maintenanceSlot().orElseThrow());
        return equipment.stream().flatMap(value -> value.currentItem().stream())
                .anyMatch(item -> item.custody().equals(slot) && !order.matchesMaintenance(item));
    }
    /** Cancellation may outlive the courier that placed the exact target. The
     * station keeps requesting its ordinary return until custody actually moves;
     * a review/restart never invents an item, a worker or a completed transfer. */
    private static void reclaimMaintenanceTarget(ProductionStationOwnerState state, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, List<CargoDeliveryNeed> result) {
        if (state.station().maintenanceSlot().isEmpty() || state.pending().isPresent()) return;
        var slot = new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().maintenanceSlot().orElseThrow());
        var accepted = stock.allocations().plan().flatMap(plan -> plan.step(state.owner()))
                .flatMap(SettlementProductionPlan.Step::preparation);
        for (var target : equipment) {
            var item = target.currentItem().orElse(null);
            if (item == null || !item.economicOwnerId().equals(state.home()) || !item.custody().equals(slot)
                    || target.nativePending() || target.reservation().isPresent()) continue;
            boolean preparing = accepted.filter(order -> order.matchesMaintenance(item)).isPresent()
                    || state.supply().filter(order -> order.matchesMaintenance(item)).isPresent();
            // If backing disappeared after the physical handoff, only an active
            // operation or in-flight reservation can keep the item locked.
            if (preparing && (stock.allocations().plan().isEmpty() || StationSupplyPlanning.maintenanceBacked(stock, target))
                    || state.machine().operation().flatMap(operation -> operation.inputCustody().maintenanceTarget())
                        .filter(value -> value.id().equals(item.id())).isPresent()) continue;
            result.add(new CargoDeliveryNeed(state.owner(), id(state, 0, "return-maintenance-" + item.id().value()),
                    new CargoDeliveryNeed.Collect(port(state, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, exterior)),
                    new CargoDeliveryNeed.Equipment(target.owner()), true));
        }
    }
    private static List<CargoDeliveryNeed> obligations(ProductionStationOwnerState station, ResourceStockState stock, List<CargoDeliveryNeed> needs) {
        var order = stock.allocations().plan().flatMap(plan -> plan.step(station.owner())).flatMap(SettlementProductionPlan.Step::preparation)
                .or(station::supply);
        var operation = station.machine().operation();
        var result = new ArrayList<CargoDeliveryNeed>();
        for (var need : needs) {
            Optional<OwnerIntentReference> intent = Optional.empty(); DeliveryObligation.Role role = DeliveryObligation.Role.STORAGE;
            var endpoint = need.route() instanceof CargoDeliveryNeed.Supply supply ? supply.receiving()
                    : need.route() instanceof CargoDeliveryNeed.Relocate move ? move.receiving()
                    : need.route() instanceof CargoDeliveryNeed.Collect collect ? collect.pickup() : null;
            if (endpoint instanceof ShipmentEndpoint.ProductionPort port) {
                // Released inputs return to storage. They are unrelated to the
                // active consuming intent, and TAKE rechecks residual rights.
                if (need.route() instanceof CargoDeliveryNeed.Collect
                        && (port.port() == ActorContainerItemOrder.StationPort.INPUT || port.port() == ActorContainerItemOrder.StationPort.FUEL)) {
                    result.add(need); continue;
                }
                switch (port.port()) {
                    case INPUT -> { role = DeliveryObligation.Role.INPUT; intent = order.map(StationSupplyOrder::intent); }
                    case FUEL -> {
                        role = DeliveryObligation.Role.FUEL;
                        intent = operation.filter(value -> !value.transformed()).flatMap(ProductionOperation::intent).or(() -> order.map(StationSupplyOrder::intent));
                    }
                    case MAINTENANCE_TARGET -> { role = DeliveryObligation.Role.EQUIPMENT; intent = order.map(StationSupplyOrder::intent); }
                    case OUTPUT -> {
                        role = DeliveryObligation.Role.OUTPUT;
                        var account = stock.resources().accounts().get(ContainerResourceAccounts.id(port.custody()));
                        if (account != null && account.lotQuantities().size() == 1) intent = operation
                                .filter(value -> value.transformed() && account.lotQuantities().containsKey(value.outputId())).flatMap(ProductionOperation::intent);
                    }
                }
            }
            if (intent.isPresent()) {
                String item = need.payload() instanceof CargoDeliveryNeed.Material material ? material.kind()
                        : ((CargoDeliveryNeed.Equipment) need.payload()).item().subject().value();
                int quantity = need.payload() instanceof CargoDeliveryNeed.Material material ? material.quantity() : 1;
                result.add(need.forObligation(new DeliveryObligation(intent.orElseThrow(), role, item, quantity)));
            } else result.add(need);
        }
        return List.copyOf(result);
    }
    private static boolean completesStationInputs(FrontierRuleset rules, ProductionStationOwnerState station,
            ResourceStockState stock, Optional<Map<String, Integer>> missing, ActorContainerItemOrder.StationPort port,
            int speed, long tick) {
        if (port == ActorContainerItemOrder.StationPort.FUEL)
            return missing.map(Map::isEmpty).orElse(false) && station.supply().filter(order -> order.maintenance().isEmpty()).isPresent() || station.machine().operation()
                    .filter(operation -> !operation.transformed() && operation.materialsPresent(stock.resources())).isPresent();
        if (missing.isEmpty() || missing.orElseThrow().size() != 1 || speed <= 0) return false;
        var order = station.supply().orElseThrow();
        if (order.maintenance().isPresent()) return false;
        var recipe = rules.production().require(order.recipe());
        return !recipe.requiresCombustion() || StationSupplyPlanning.heatAtPort(rules.production(), station, stock, tick)
                >= ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed);
    }

    private static long pinnedPickup(ResourceStockState stock, EconomicResourceUse use) {
        return stock.pending().values().stream().filter(pending -> pending.request().access().economicUse().equals(Optional.of(use)))
                .map(pending -> ResourceAllocationState.transfer(pending.request())).filter(Objects::nonNull)
                .filter(order -> order.direction() == ActorContainerItemOrder.Direction.TAKE
                        && order.portion() instanceof ActorContainerItemOrder.Portion.Fungible)
                .mapToLong(order -> ((ActorContainerItemOrder.Portion.Fungible) order.portion()).lotQuantities().values().stream()
                        .mapToLong(Integer::longValue).sum()).sum();
    }

    /** A fuel port holds one kind. A remainder too small for any batch here, with nothing in storage to add to it,
     * would keep every other fuel out for good. */
    private static boolean strandedFuel(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock, String item,
            int speed, long tick, Collection<LogisticsJob> couriers) {
        var port = state.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        if (couriers.stream().anyMatch(job -> job.pendingDestination(state.owner(), port, item))) return false;
        var batch = rules.production().recipes().stream().filter(ProductionRecipe::requiresCombustion)
                .filter(recipe -> rules.production().supports(state.station(), recipe))
                .mapToLong(recipe -> ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, Math.max(1, speed))).min();
        long unit = rules.production().fuels().stream().filter(fuel -> fuel.itemKind().equals(item)).mapToLong(ProductionCatalog.Fuel::burnTicks).findFirst().orElse(0);
        return batch.isPresent() && StationSupplyPlanning.heatAtPort(rules.production(), state, stock, tick)
                + Math.multiplyExact(stock.allocations().unassigned().getOrDefault(item, 0L), unit) < batch.orElseThrow();
    }
    private static void reclaimReleasedInputs(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock, SurfaceAnchor exterior,
            int speed, long tick, Collection<LogisticsJob> couriers, List<CargoDeliveryNeed> result) {
        if (stock.allocations().plan().isEmpty() || state.machine().operation().isPresent() || state.pending().isPresent()) return;
        var plan = stock.allocations().plan().orElseThrow();
        var accepted = plan.step(state.owner());
        if (accepted.isPresent() != state.supply().isPresent()
                || accepted.isPresent() && (accepted.orElseThrow().phase() != SettlementProductionPlan.Phase.SUPPLY
                    || !accepted.orElseThrow().preparation().equals(state.supply()))) return;
        var released = new EnumMap<ActorContainerItemOrder.StationPort, Map<String, Long>>(ActorContainerItemOrder.StationPort.class);
        for (var section : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.FUEL)) {
            if (section == ActorContainerItemOrder.StationPort.FUEL && state.station().fuelSlot().isEmpty()) continue;
            var account = stock.resources().accounts().get(ContainerResourceAccounts.id(state.station().custody(section)));
            if (account == null) continue;
            var quantities = new TreeMap<String, Long>();
            account.lotQuantities().keySet().stream().map(stock.resources().lots()::get).map(ResourceLot::itemKind).distinct().forEach(item -> {
                long available = stock.allocations().stationReclaimable(stock, state.station(), section, item);
                if (available > 0) quantities.put(item, available);
            });
            if (!quantities.isEmpty()) released.put(section, quantities);
        }
        if (released.isEmpty()) return;
        var wanted = new TreeMap<>(plan.shortfalls());
        // A selected recipe's input is not itself a shortage. Only a current
        // under-backed required allocation or the planner's net raw deficit
        // can justify moving a useful idle buffer back into shared storage.
        var targets = new HashMap<EconomicResourceUse, Long>();
        var steps = new HashMap<SubjectId, SettlementProductionPlan.Step>();
        plan.steps().forEach(step -> steps.put(step.id(), step));
        for (var group : plan.allocations()) {
            if (!group.required() || !stock.allocations().shortfalls().contains(group.step())) continue;
            var step = steps.get(group.step());
            group.materials().forEach((item, count) -> targets.merge(new EconomicResourceUse(step.id(), step.producer(), step.input(), item), count, Math::max));
            group.fuel().forEach((item, count) -> targets.merge(new EconomicResourceUse(step.id(), step.producer(), step.fuelPort().orElseThrow(), item), count, Math::max));
        }
        var missing = new HashMap<String, Long>();
        targets.forEach((use, count) -> {
            long covered = SettlementProductionPlanning.present(stock, use.destination(), use.item())
                    + stock.allocations().remaining().getOrDefault(use, 0L)
                    + SettlementProductionPlanning.incoming(couriers, use.step(), use.producer(), use.destination(), use.item())
                    + pinnedPickup(stock, use);
            missing.merge(use.item(), Math.max(0, count - covered), Math::addExact);
        });
        var kinds = new HashSet<String>();
        released.values().forEach(quantities -> kinds.addAll(quantities.keySet()));
        datedFuelShortfalls(state.owner(), stock, plan, couriers, kinds).forEach((item, count) -> missing.merge(item, count, Math::max));
        missing.forEach((item, count) -> wanted.merge(item,
                Math.max(0, count - stock.allocations().unassigned().getOrDefault(item, 0L)), Math::max));
        // An already requested collection from another idle station may close
        // this same shortage. Keep the current station's own request visible
        // so a courier on its way to that source need not start over.
        for (var job : couriers) {
            if (job.requester().equals(state.owner()) || job.economicUse().isPresent()
                    || job.phase() == LogisticsJob.Phase.CLEARING || job.phase() == LogisticsJob.Phase.RELEASING
                    || !(job.cargo() instanceof LogisticsJob.Materials materials)
                    || !(materials.trip().take().containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation source)
                    || source.port() != ActorContainerItemOrder.StationPort.INPUT && source.port() != ActorContainerItemOrder.StationPort.FUEL) continue;
            var portion = (ActorContainerItemOrder.Portion.Fungible) materials.trip().take().portion();
            long quantity = portion.lotQuantities().values().stream().mapToLong(Integer::longValue).sum();
            wanted.computeIfPresent(portion.itemKind(), (item, count) -> Math.max(0, count - quantity));
        }
        released.getOrDefault(ActorContainerItemOrder.StationPort.FUEL, Map.of()).forEach((item, count) -> {
            if (strandedFuel(rules, state, stock, item, speed, tick, couriers)) wanted.merge(item, count, Math::max);
        });
        if (wanted.isEmpty()) return;
        for (var section : released.entrySet()) {
            var pickup = port(state, section.getKey(), exterior);
            for (var entry : section.getValue().entrySet()) {
                String item = entry.getKey();
                long count = Math.min(wanted.getOrDefault(item, 0L), entry.getValue());
                int quantity = Math.toIntExact(Math.min(64, count));
                if (quantity > 0) {
                    result.add(new CargoDeliveryNeed(state.owner(),
                            id(state, 0, "reclaim-" + (section.getKey() == ActorContainerItemOrder.StationPort.INPUT ? "input-" : "fuel-") + item),
                            new CargoDeliveryNeed.Collect(pickup), new CargoDeliveryNeed.Material(item, quantity), true));
                    wanted.put(item, wanted.get(item) - quantity);
                }
            }
        }
    }
    /** Input staging can precede a fuel grant. A dated selected consumer with
     * physical ingredients can use released stock before a future output is
     * actually collected. Do not treat every future recipe as a shortage. */
    private static Map<String, Long> datedFuelShortfalls(CanonicalOwnerId source, ResourceStockState stock,
            SettlementProductionPlan plan, Collection<LogisticsJob> couriers, Set<String> kinds) {
        var progress = stock.allocations().materialProgress();
        if (plan.materialProgramme().isEmpty() || !plan.materialProgramme().equals(progress.programme()) || !progress.complete()) return Map.of();
        var programme = plan.materialProgramme().orElseThrow();
        var witness = programme.witness();
        var planned = new TreeMap<Integer, Long>();
        for (var transfer : witness.transfers()) {
            var supply = witness.supplies().get(transfer.source());
            var need = witness.requirements().get(transfer.consumer());
            if (supply.origin() == ProductionMaterialWitness.Origin.PRODUCTION && need.use() == ProductionMaterialWitness.Use.FUEL
                    && kinds.contains(need.item()) && need.scope().filter(source.subject().value()::equals).isEmpty())
                planned.merge(transfer.consumer(), transfer.quantity(), Math::addExact);
        }
        if (planned.isEmpty()) return Map.of();
        var events = new HashMap<String, ProductionMaterialWitness.Event>();
        witness.events().forEach(event -> events.put(event.id(), event));
        var fulfilled = progress.fulfilled();
        var first = new HashMap<String, Long>();
        for (var need : witness.requirements()) {
            if (need.use() != ProductionMaterialWitness.Use.FUEL || need.scope().isEmpty()) continue;
            var event = events.get(need.event().orElseThrow());
            if (fulfilled.getOrDefault(event.id(), 0L) < event.output())
                first.merge(need.scope().orElseThrow(), need.neededAt(), Math::min);
        }
        var targets = new HashMap<EconomicResourceUse, Long>();
        for (var entry : planned.entrySet()) {
            var need = witness.requirements().get(entry.getKey());
            if (first.getOrDefault(need.scope().orElse(""), Long.MAX_VALUE) != need.neededAt()) continue;
            var event = events.get(need.event().orElseThrow());
            if (fulfilled.getOrDefault(event.id(), 0L) >= event.output()) continue;
            if (!(programme.producers().get(event.id()) instanceof ProductionMaterialProgramme.Station station)) continue;
            var target = new CanonicalOwnerId(source.world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.station());
            var step = plan.steps().stream().filter(candidate -> candidate.producer().equals(target)
                    && candidate.phase() != SettlementProductionPlan.Phase.DISPATCH && candidate.recipe().value().equals(station.recipe())
                    && candidate.fuelPort().isPresent()).min(Comparator.comparing(candidate -> candidate.phase() == SettlementProductionPlan.Phase.RESTOCK)).orElse(null);
            if (step == null || witness.requirements().stream().filter(input -> input.use() == ProductionMaterialWitness.Use.INPUT
                    && input.event().equals(need.event())).anyMatch(input -> SettlementProductionPlanning.present(stock, step.input(), input.item())
                    < Math.ceilDiv(input.quantity(), event.batches()))) continue;
            long count = Math.min(entry.getValue(), Math.ceilDiv(Math.multiplyExact(need.quantity(),
                    event.output() - fulfilled.getOrDefault(event.id(), 0L)), event.output()));
            targets.merge(new EconomicResourceUse(step.id(), target, step.fuelPort().orElseThrow(), need.item()), count, Math::addExact);
        }
        var result = new TreeMap<String, Long>();
        targets.forEach((use, count) -> {
            long covered = SettlementProductionPlanning.present(stock, use.destination(), use.item());
            for (var step : plan.steps()) {
                if (!step.producer().equals(use.producer()) || step.phase() == SettlementProductionPlan.Phase.DISPATCH
                        || step.fuelPort().filter(use.destination()::equals).isEmpty()) continue;
                var assignment = new EconomicResourceUse(step.id(), use.producer(), use.destination(), use.item());
                covered += stock.allocations().remaining().getOrDefault(assignment, 0L)
                        + SettlementProductionPlanning.incoming(couriers, step.id(), use.producer(), use.destination(), use.item()) + pinnedPickup(stock, assignment);
            }
            result.merge(use.item(), Math.max(0, count - covered), Math::addExact);
        });
        return result;
    }

    private static long urgentFuel(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            int speed, long tick, String item, boolean backedInputs) {
        var operation = state.machine().operation().filter(value -> !value.transformed()).orElse(null);
        var supply = state.supply().orElse(null);
        if (operation == null && supply == null || speed < 1) return 0;
        var catalog = rules.production();
        var recipe = catalog.require(operation != null ? operation.recipeId() : supply.recipe());
        if (!recipe.requiresCombustion()) return 0;
        long heat = StationSupplyPlanning.heatAtPort(catalog, state, stock, tick);
        long required;
        if (operation != null) {
            if (!operation.materialsPresent(stock.resources())) return 0;
            var policy = rules.goodsTrade().supplyPlanning().commodities().get(recipe.product().itemKind());
            if (heat > (policy == null ? 0 : policy.leadTicks())) return 0;
            required = ProductionFuelPolicy.remainingBurnTicks(rules.workCatalog(), recipe, state.machine(), speed, tick);
        } else {
            if (!backedInputs && supply.readyBatch(recipe, stock, state.station(), state.home()).isEmpty()) return 0;
            required = ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed);
        }
        return Math.ceilDiv(Math.max(0, required - heat), catalog.requireFuel(item).burnTicks());
    }
    private static Optional<Map<String, Integer>> firstInputs(ProductionCatalog catalog,
            ProductionStationOwnerState state, ResourceStockState stock, StationSupplyOrder order) {
        var recipe = catalog.require(order.recipe());
        boolean space = recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                ? StationOutputCapacity.remaining(stock.resources(), state.station(), state.home(), recipe.product().itemKind()) >= recipe.product().quantity()
                : !stock.resources().accounts().containsKey(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
        if (!space) return Optional.empty();
        if (order.readyBatch(recipe, stock, state.station(), state.home()).isPresent()) return Optional.of(Map.of());
        var input = state.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        return recipe.allocate(order.materials(), 1).map(allocation -> {
            var missing = new TreeMap<String, Integer>();
            allocation.quantities().forEach((kind, count) -> {
                int quantity = count - SettlementProductionPlanning.present(stock, input, kind);
                if (quantity > 0) missing.put(kind, quantity);
            });
            return Map.copyOf(missing);
        });
    }

    private static List<CargoDeliveryNeed> prioritizeActiveHeat(FrontierRuleset rules, ProductionStationOwnerState station,
            ResourceStockState stock, long tick, Collection<LogisticsJob> couriers, List<CargoDeliveryNeed> needs) {
        var operation = station.machine().operation().orElse(null);
        if (operation == null || operation.transformed() || !rules.production().require(operation.recipeId()).requiresCombustion()
                || station.machine().burnRemaining(tick) > 0 || !operation.materialsPresent(stock.resources()))
            return List.copyOf(needs);
        var fuel = station.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var fuelAccount = stock.resources().accounts().get(ContainerResourceAccounts.id(fuel));
        if (fuelAccount != null && !fuelAccount.lotQuantities().isEmpty()) return List.copyOf(needs);
        boolean fuelDeliveryNeeded = needs.stream().filter(need -> need.materialDestination().filter(fuel::equals).isPresent())
                .anyMatch(need -> couriers.stream().noneMatch(need::acceptsPart));
        if (!fuelDeliveryNeeded) return List.copyOf(needs);
        // The running batch already holds its exact inputs. Refill the resource
        // that can resume it before creating extra courier work for its successor.
        // An admitted input courier retains its own request and custody.
        var input = station.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        return needs.stream().filter(need -> need.materialDestination().filter(input::equals).isEmpty()
                || couriers.stream().anyMatch(need::acceptsPart)).toList();
    }
    private static List<CargoDeliveryNeed> readPorts(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock,
            List<ContainerRecord> stores, Collection<ExactEquipmentState> equipment, SurfaceAnchor exterior, int speed, long tick,
            long backedHeatFloor, Map<String, Integer> successorInputs, Collection<CargoDeliveryNeed> previous) {
        var result = new ArrayList<CargoDeliveryNeed>(); var operation = state.machine().operation().orElse(null); var order = state.supply().orElse(null);
        if (operation != null && !operation.transformed() && operation.inputCustody().materials().isPresent() && !operation.materialsPresent(stock.resources()))
            return List.of(); // Wait for the matching station publication; admitted couriers continue independently.
        var targets = new TreeMap<String, Integer>();
        if (order != null) targets.putAll(order.materials());
        else if (!successorInputs.isEmpty() && operation != null && !operation.transformed()) operation.inputCustody().materials().ifPresent(materials ->
                materials.lots().forEach((lot, quantity) -> targets.merge(stock.resources().lots().get(lot).itemKind(), quantity, Math::addExact)));
        successorInputs.forEach((kind, quantity) -> {
            if (quantity < 0 || quantity > 64) throw new IllegalArgumentException("invalid successor input buffer");
            targets.merge(kind, quantity, Math::addExact);
        });
        var input = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        for (var material : targets.entrySet()) if (stock.allocations().plan().isEmpty()) {
            int present = stock.resources().accounts().containsKey(input) ? stock.resources().unclaimedQuantity(input, state.home(), material.getKey()) : 0;
            if (present < material.getValue()) result.add(new CargoDeliveryNeed(state.owner(), id(state, 0, "input-" + material.getKey()),
                    new CargoDeliveryNeed.Supply(port(state, ActorContainerItemOrder.StationPort.INPUT, exterior)),
                    new CargoDeliveryNeed.Material(material.getKey(), Math.min(64, material.getValue() - present))));
        }
        if (order != null && !maintenanceSlotTaken(state, order, equipment) && StationSupplyPlanning.readyForMaintenanceDelivery(rules, state, stock, order, speed)) {
            order.maintenance().ifPresent(target -> equipment.stream().filter(value -> value.owner().subject().equals(target.id()) && !value.nativePending() && value.reservation().isEmpty())
                    .flatMap(value -> value.currentItem().stream()).filter(order::matchesMaintenance)
                    .filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot slot
                            && !(slot.containerId().equals(state.station().containerId()) && slot.slot() == state.station().maintenanceSlot().orElse(-1)))
                    .forEach(item -> {
                        var slot = (InventoryCustody.ContainerSlot) item.custody();
                        stores.stream().filter(store -> store.id().equals(slot.containerId()) && ResourceStorageSelection.permitsWithdrawal(store, state.home(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                                .flatMap(store -> store.storage().stream()).forEach(storage -> result.add(new CargoDeliveryNeed(state.owner(), id(state, order.sequence(), "maintenance"),
                                        new CargoDeliveryNeed.Relocate(storage.endpoint(), port(state, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, exterior)),
                                        new CargoDeliveryNeed.Equipment(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id())))));
                    }));
        }
        var recipe = order != null ? rules.production().require(order.recipe()) : operation != null && !operation.transformed() ? rules.production().require(operation.recipeId()) : null;
        var previousFuel = previous.stream().filter(need -> need.requester().equals(state.owner())
                && need.route() instanceof CargoDeliveryNeed.Supply supply && supply.receiving() instanceof ShipmentEndpoint.ProductionPort port
                && port.spec().equals(state.station()) && port.port() == ActorContainerItemOrder.StationPort.FUEL)
                .flatMap(need -> need.payload() instanceof CargoDeliveryNeed.Material material ? java.util.stream.Stream.of(material.kind()) : java.util.stream.Stream.empty())
                .sorted().findFirst();
        if (recipe != null && stock.allocations().plan().isEmpty()) ProductionFuelPolicy.nextDelivery(rules.production(), rules.workCatalog(), recipe, state.machine(), state.station(), stock.resources(), state.home(), stores,
                order == null ? 1 : order.batches(), speed, tick, backedHeatFloor, previousFuel).ifPresent(fuel -> result.add(new CargoDeliveryNeed(state.owner(), id(state, 0, "fuel-" + fuel.item()),
                        new CargoDeliveryNeed.Supply(port(state, ActorContainerItemOrder.StationPort.FUEL, exterior)), new CargoDeliveryNeed.Material(fuel.item(), Math.toIntExact(fuel.quantity())))));
        var outputPort = port(state, ActorContainerItemOrder.StationPort.OUTPUT, exterior);
        var output = stock.resources().accounts().get(ContainerResourceAccounts.id(outputPort.custody()));
        if (output != null) {
            var kinds = new TreeSet<String>();
            output.lotQuantities().keySet().forEach(lot -> {
                var value = stock.resources().lots().get(lot);
                if (value.economicOwnerId().equals(state.home())) kinds.add(value.itemKind());
            });
            for (var kind : kinds) {
                int present = stock.resources().unclaimedQuantity(output.id(), state.home(), kind);
                boolean unblocksWork = outputBlocksProduction(rules.production(), state, stock);
                if (present > 0) result.add(new CargoDeliveryNeed(state.owner(), id(state, 0, "output-" + kind),
                        new CargoDeliveryNeed.Collect(outputPort), new CargoDeliveryNeed.Material(kind, Math.min(64, present)), unblocksWork));
            }
        }
        if (operation != null && operation.transformed()
                && !(rules.production().require(operation.recipeId()).outcome() instanceof ProductionRecipeOutcome.Fungible)) {
            equipment.stream().filter(value -> value.owner().subject().equals(operation.outputId()) && !value.nativePending() && value.reservation().isEmpty()
                    && value.currentItem().filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(state.station().containerId(), state.station().outputSlot()))).isPresent())
                    .forEach(value -> result.add(new CargoDeliveryNeed(state.owner(), operationId(state, operation, "exact-output"), new CargoDeliveryNeed.Collect(outputPort), new CargoDeliveryNeed.Equipment(value.owner()))));
        }
        return List.copyOf(result);
    }
    /** Dispatch and production have independent lifetimes. A compatible old
     * lot does not block rollover; only insufficient room for the next actual
     * result (or one batch of the staged successor) makes collection blocking.
     * Consumer loading urgency is declared separately by its consumption need. */
    private static boolean outputBlocksProduction(ProductionCatalog recipes, ProductionStationOwnerState state, ResourceStockState stock) {
        var operation = state.machine().operation().orElse(null);
        var recipe = operation != null && !operation.transformed() ? recipes.require(operation.recipeId())
                : state.supply().map(order -> recipes.require(order.recipe()))
                    .orElseGet(() -> operation == null ? null : recipes.require(operation.recipeId()));
        if (recipe == null) return false;
        if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible))
            return stock.resources().accounts().containsKey(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
        int required = operation != null && !operation.transformed() ? operation.outputQuantity() : recipe.product().quantity();
        return StationOutputCapacity.remaining(stock.resources(), state.station(), state.home(), recipe.product().itemKind()) < required;
    }
    private static ShipmentEndpoint.ProductionPort port(ProductionStationOwnerState state, ActorContainerItemOrder.StationPort port, SurfaceAnchor exterior) {
        return new ShipmentEndpoint.ProductionPort(state.home(), state.station(), port, exterior);
    }
    private static SubjectId operationId(ProductionStationOwnerState state, ProductionOperation operation, String purpose) {
        return new SubjectId("delivery:" + state.station().id().value().replace(':', '-') + "-" + operation.id().value().value().replace(':', '-') + "-" + purpose.replace(':', '-'));
    }
    private static SubjectId id(ProductionStationOwnerState state, long sequence, String purpose) {
        return new SubjectId("delivery:" + state.station().id().value().replace(':', '-') + "-" + sequence + "-" + purpose.replace(':', '-'));
    }
}
