package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode;
import java.util.*;

/** Production stages one economic order. An appointment requires a batch
 * supported by current inventory or loaded deliveries. Arrival binds actual lots. */
public final class StationSupplyPlanning {
    /** Resource admission can precede publication of station staging. Preserve
     * that exact authorized order across this handoff; it already occupies the
     * programme allowance and cannot become another additional recipe. */
    public static Optional<StationSupplyOrder> promisedOrder(ProductionStationOwnerState station, ResourceStockState stock) {
        return station.supply().or(() -> stock.allocations().plan().flatMap(plan -> plan.step(station.owner())
                .flatMap(SettlementProductionPlan.Step::preparation)
                .filter(order -> station.canPrepareNext() && order.sequence() == station.revision() + 1 && plan.authorizesPreparation(order))));
    }
    /** Whether the town may plan the next work of this station now. */
    public static boolean accepts(FrontierRuleset rules, ProductionStationOwnerState station) {
        return rules.goodsTrade().supplyPlanning().fillsStations() ? station.canPrepareNext() : station.canPrepare();
    }
    /** A tool cannot be finished while the last one still lies where it would go. */
    private static boolean awaitsCollection(FrontierRuleset rules, ProductionStationOwnerState station, StationSupplyOrder order) {
        return station.machine().operation().filter(operation -> operation.inputCustody() instanceof ProductionOperation.RepairInput
                || !(rules.production().require(order.recipe()).outcome() instanceof ProductionRecipeOutcome.Fungible)).isPresent();
    }
    public record Staffing(int target, Map<SubjectId, Long> timeToOutput) {
        public Staffing { timeToOutput = Map.copyOf(timeToOutput); }
    }
    private StationSupplyPlanning() { }
    /** A current loaded manifest and its body-owned arrival estimate. It is
     * preparation advice; neither custody nor a station clock is advanced. */
    public record Delivery(LogisticsJob job, long arrivalTick) {
        public Delivery { Objects.requireNonNull(job); if (arrivalTick < 0 || job.pendingPickup()) throw new IllegalArgumentException("delivery is not loaded"); }
    }
    public static OptionalLong approachReadyAt(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, int speed, long tick, List<LogisticsJob> arrived, List<Delivery> deliveries) {
        var order = station.supply().orElse(null);
        return order == null ? OptionalLong.empty() : approachOrderAt(rules, station, stock, equipment, speed, tick, arrived, deliveries, order);
    }
    /** The caller checks the exact published or resource-authorized successor. A loaded
     * manifest supports travel and continued attendance only. */
    static OptionalLong approachOrderAt(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, int speed, long tick, List<LogisticsJob> arrived, List<Delivery> deliveries,
            StationSupplyOrder order) {
        if (speed <= 0) return OptionalLong.empty();
        if (readyForOrder(rules, station, stock, equipment, speed, tick, arrived, order)) return OptionalLong.of(tick);
        if (order.maintenance().isPresent() || rules.production().require(order.recipe()).processingMode() != ProductionRecipe.ProcessingMode.ATTENDED
                || !stock.allocations().retains(station.owner(), order.output()) || station.pending().isPresent()
                || station.machine().operation().filter(operation -> !operation.transformed()).isPresent()
                || awaitsCollection(rules, station, order)) return OptionalLong.empty();
        var recipe = rules.production().require(order.recipe());
        if (recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                ? StationOutputCapacity.remaining(stock.resources(), station.station(), station.home(), recipe.product().itemKind()) < recipe.product().quantity()
                : stock.resources().accounts().containsKey(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT))))
            return OptionalLong.empty();
        var quantities = new TreeMap<String, Integer>();
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        order.materials().keySet().forEach(kind -> quantities.put(kind, stock.resources().accounts().containsKey(input)
                ? Math.toIntExact(stock.resources().unclaimedQuantity(input, station.home(), kind)) : 0));
        long incomingHeat = 0;
        long neededHeat = ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed);
        long grace = approachWaitTicks(rules, order.recipe());
        var counted = new HashSet<SubjectId>();
        for (var delivery : deliveries.stream().sorted(Comparator.comparingLong(Delivery::arrivalTick)).toList()) {
            var job = delivery.job();
            if (delivery.arrivalTick() + grace < tick || !(job.cargo() instanceof LogisticsJob.Materials material)
                    || job.economicUse().filter(use -> use.step().equals(order.output()) && stock.allocations().retainsDelivery(use)).isEmpty()) continue;
            var load = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
            if (!job.pendingDestination(station.owner(), load.destinationCustody(), load.itemKind()) || !counted.add(load.sourceAccountId())) continue;
            var account = stock.resources().accounts().get(load.sourceAccountId());
            if (account == null || !account.custody().equals(new ResourceCustody.Actor(job.actor()))
                    || load.lotQuantities().entrySet().stream().anyMatch(entry -> account.lotQuantities().getOrDefault(entry.getKey(), 0) < entry.getValue()
                        || !stock.resources().lots().get(entry.getKey()).economicOwnerId().equals(station.home()))) continue;
            int quantity = load.quantity();
            if (load.destinationCustody().equals(station.station().custody(ActorContainerItemOrder.StationPort.INPUT)) && order.materials().containsKey(load.itemKind()))
                quantities.merge(load.itemKind(), quantity, Math::addExact);
            else if (station.station().fuelSlot().isPresent() && load.destinationCustody().equals(station.station().custody(ActorContainerItemOrder.StationPort.FUEL)))
                incomingHeat += rules.production().fuels().stream().filter(fuel -> fuel.itemKind().equals(load.itemKind())).mapToLong(fuel -> fuel.burnTicks() * quantity).sum();
            long arrival = Math.max(tick, delivery.arrivalTick());
            if (heatAtPort(rules.production(), station, stock, arrival) + incomingHeat >= neededHeat
                    && recipe.allocate(quantities, 1).isPresent()) return OptionalLong.of(arrival);
        }
        return OptionalLong.empty();
    }
    public static long approachWaitTicks(FrontierRuleset rules, ProductionRecipe.Id recipe) {
        var policy = rules.goodsTrade().supplyPlanning().commodities().get(rules.production().require(recipe).product().itemKind());
        return policy == null ? rules.residentLife().workTicks() : Math.max(1, policy.leadTicks());
    }
    public static boolean requiresWorker(ProductionCatalog recipes, ProductionStationOwnerState station) {
        return station.parkedOperation(recipes).isPresent()
                || station.supply().filter(order -> recipes.require(order.recipe()).processingMode() == ProductionRecipe.ProcessingMode.ATTENDED).isPresent();
    }
    public static boolean parkedReady(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock, int speed, long tick) {
        var operation = station.parkedOperation(rules.production()).orElse(null);
        if (operation == null || speed <= 0 || ProductionStationReview.boundInputs(station, stock, operation).isEmpty()) return false;
        var recipe = rules.production().require(operation.recipeId());
        long required = ProductionFuelPolicy.remainingBurnTicks(rules.workCatalog(), recipe, station.machine(), speed, tick);
        return required == 0 || heatAtPort(rules.production(), station, stock, tick) >= required;
    }
    /** The slowest pace at which a batch may burn here: what a hearth must hold depends on who comes to tend it. */
    static int slowestHearth(FrontierRuleset rules, ProductionStationOwnerState station, Collection<ResidentProfile> workers) {
        return rules.production().recipes().stream().filter(ProductionRecipe::requiresCombustion).filter(recipe -> rules.production().supports(station.station(), recipe))
                .mapToInt(recipe -> provisioningSpeed(rules, recipe, workers)).filter(speed -> speed > 0).min().orElse(1000);
    }
    public static int provisioningSpeed(FrontierRuleset rules, ProductionRecipe recipe, Collection<ResidentProfile> workers) {
        if (recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC) return 1000;
        return attendanceSpeeds(rules, recipe, workers).min().orElse(0);
    }
    private static java.util.stream.IntStream attendanceSpeeds(FrontierRuleset rules, ProductionRecipe recipe, Collection<ResidentProfile> workers) {
        var definition = rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
        return workers.stream().filter(worker -> worker.capability(HumanCapability.INDUSTRY) > 0)
                .mapToInt(worker -> ResidentWorkStatistics.speedPermille(worker, definition, rules.workCatalog()));
    }
    /** Active appointments occupy capacity; each independently supplied idle
     * station needs an additional worker, rather than competing with that count. */
    public static int workerTarget(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations,
            ResourceStockState stock, Collection<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, Set<SubjectId> occupiedStations, int retained, long tick) {
        return workerTarget(rules, stations, stock, equipment, living, occupiedStations, retained, tick, List.of());
    }
    public static int workerTarget(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations,
            ResourceStockState stock, Collection<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, Set<SubjectId> occupiedStations, int retained, long tick, List<LogisticsJob> arrivedSupplies) {
        return staffing(rules, stations, stock, equipment, living, Map.of(), occupiedStations, retained, tick, arrivedSupplies).target();
    }
    public static Staffing staffing(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations,
            ResourceStockState stock, Collection<ExactEquipmentState> equipment,
            Collection<ResidentProfile> candidates, Map<SubjectId, SurfaceAnchor> positions, Set<SubjectId> occupiedStations,
            int retained, long tick, List<LogisticsJob> arrivedSupplies) {
        return staffing(rules, stations, stock, equipment, candidates, positions, occupiedStations, retained, tick, arrivedSupplies, List.of());
    }
    public static Staffing staffing(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations,
            ResourceStockState stock, Collection<ExactEquipmentState> equipment,
            Collection<ResidentProfile> candidates, Map<SubjectId, SurfaceAnchor> positions, Set<SubjectId> occupiedStations,
            int retained, long tick, List<LogisticsJob> arrivedSupplies, List<Delivery> approaching) {
        return staffing(rules, stations, stock, equipment, candidates, positions, occupiedStations, retained, tick, arrivedSupplies, approaching, Map.of());
    }
    public static Staffing staffing(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations,
            ResourceStockState stock, Collection<ExactEquipmentState> equipment,
            Collection<ResidentProfile> candidates, Map<SubjectId, SurfaceAnchor> positions, Set<SubjectId> occupiedStations,
            int retained, long tick, List<LogisticsJob> arrivedSupplies, List<Delivery> approaching, Map<SubjectId, Long> availableAfter) {
        if (retained < 0 || retained > ResidentWorkPermissions.MAX_WORKERS_PER_KIND || occupiedStations.size() > retained)
            throw new IllegalArgumentException("invalid retained production workforce");
        var waiting = new HashSet<SubjectId>();
        var completion = new HashMap<SubjectId, Long>();
        for (var station : stations) {
            var id = station.station().id();
            if (occupiedStations.contains(id) || waiting.contains(id)
                    || !readyForStaffing(rules, station, stock, equipment, candidates, tick, arrivedSupplies, approaching)) continue;
            waiting.add(id);
            var parked = station.parkedOperation(rules.production());
            var recipe = rules.production().require(parked.map(ProductionOperation::recipeId).orElseGet(() -> station.supply().orElseThrow().recipe()));
            var def = rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
            var work = Math.multiplyExact(def.workUnits(), 1000L);
            var target = station.station().workerStation();
            for (var worker : candidates) {
                if (worker.capability(HumanCapability.INDUSTRY) == 0) continue;
                int speed = ResidentWorkStatistics.speedPermille(worker, def, rules.workCatalog());
                var suppliedAt = parked.isPresent()
                        ? parkedReady(rules, station, stock, speed, tick) ? OptionalLong.of(tick) : OptionalLong.empty()
                        : approachReadyAt(rules, station, stock, equipment, speed, tick, arrivedSupplies, approaching);
                if (suppliedAt.isEmpty()) continue;
                var position = positions.getOrDefault(worker.id(), target);
                long walk = (long) Math.ceil(position.manhattanDistance(target)
                        / ResidentWalkingPace.read(rules, worker, LocomotionMode.WALK).blocksPerTick());
                long atPort = Math.addExact(availableAfter.getOrDefault(worker.id(), 0L), walk);
                long elapsed = Math.addExact(Math.max(atPort, suppliedAt.orElseThrow() - tick), Math.ceilDiv(work, speed));
                completion.merge(worker.id(), elapsed, Math::min);
            }
        }
        int additions = Math.min(waiting.size(), completion.size());
        return new Staffing(Math.min(retained + additions, ResidentWorkPermissions.MAX_WORKERS_PER_KIND), completion);
    }
    public static boolean readyForStaffing(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, Collection<ResidentProfile> living, long tick, List<LogisticsJob> arrivedSupplies) {
        return readyForStaffing(rules, station, stock, equipment, living, tick, arrivedSupplies, List.of());
    }
    public static boolean readyForStaffing(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, Collection<ResidentProfile> living, long tick, List<LogisticsJob> arrivedSupplies, List<Delivery> approaching) {
        var parked = station.parkedOperation(rules.production());
        if (parked.isPresent()) return parkedReady(rules, station, stock,
                attendanceSpeeds(rules, rules.production().require(parked.orElseThrow().recipeId()), living).max().orElse(0), tick);
        return station.supply().filter(order -> {
            var recipe = rules.production().require(order.recipe());
            if (recipe.processingMode() != ProductionRecipe.ProcessingMode.ATTENDED) return false;
            // Publish a staffing need when a real worker could run one batch.
            // Conservative purchase reserves still use provisioningSpeed;
            // the exact appointee rechecks their speed before admission.
            int speed = attendanceSpeeds(rules, recipe, living).max().orElse(0);
            return speed > 0 && approachReadyAt(rules, station, stock, equipment, speed, tick, arrivedSupplies, approaching).isPresent();
        }).isPresent();
    }
    public static int attendanceSpeed(FrontierRuleset rules, ProductionRecipe.Id recipe, ResidentProfile worker) {
        var definition = rules.workCatalog().require(rules.production().require(recipe).product().itemKind(), WorkOperation.PRODUCE);
        return ResidentWorkStatistics.speedPermille(worker, definition, rules.workCatalog());
    }
    /** An arrival binds the current supplied batches, not the earlier promise's
     * quantities or a warehouse/courier account. Start rechecks this exact plan. */
    public static ProductionOperation bind(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock, SubjectId work) {
        return bind(rules.production(), state, stock, work);
    }
    public static ProductionOperation bind(ProductionCatalog recipes, ProductionStationOwnerState state, ResourceStockState stock, SubjectId work) {
        var order = state.supply().orElseThrow();
        var batch = admittedOrder(stock, order).readyBatch(recipes.require(order.recipe()), stock.resources(), state.station(), state.home()).orElseThrow();
        return bind(recipes, state, stock, work, batch);
    }
    static ProductionOperation bind(ProductionCatalog recipes, ProductionStationOwnerState state, ResourceStockState stock, SubjectId work,
            StationSupplyOrder.ReadyBatch batch) {
        var order = state.supply().orElseThrow();
        var admitted = admittedOrder(stock, order);
        if (batch.batches() > admitted.batches() || batch.materials().entrySet().stream().anyMatch(entry -> entry.getValue() > admitted.materials().getOrDefault(entry.getKey(), 0)))
            throw new IllegalArgumentException("station batch exceeds its admitted first operation");
        if (order.maintenance().isPresent()) throw new IllegalArgumentException("maintenance retains its own target admission");
        var recipe = recipes.require(order.recipe());
        var account = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        var lots = new TreeMap<SubjectId, Integer>();
        batch.materials().forEach((kind, quantity) -> FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account, state.home(), kind, quantity).orElseThrow()
                .lotQuantities().forEach((id, count) -> lots.merge(id, count, Math::addExact)));
        return new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:station-" + state.station().id().value().replace(':', '-') + "-" + order.sequence())),
                state.station().id(), work, recipe.id(), new ProductionOperation.FungibleInput(account, lots, Map.of()), order.output(),
                Math.multiplyExact(recipe.inputUnitsPerBatch(), batch.batches()), Math.multiplyExact(recipe.product().quantity(), batch.batches()),
                Optional.empty(), false, new ProductionOperation.SettlementInitiator(state.home()), Optional.empty(), Optional.of(order.intent()));
    }
    public static boolean ready(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, int speed, long tick) {
        return ready(rules, station, stock, equipment, speed, tick, List.of());
    }
    public static boolean ready(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, int speed, long tick, List<LogisticsJob> arrivedSupplies) {
        var order = station.supply().orElse(null);
        return order != null && readyForOrder(rules, station, stock, equipment, speed, tick, arrivedSupplies, order);
    }
    /** Reads a specific order; callers must establish its published or current
     * resource-authorized identity. This does not stage or bind that order. */
    static boolean readyForOrder(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, int speed, long tick, List<LogisticsJob> arrivedSupplies, StationSupplyOrder order) {
        if (!stock.allocations().retains(station.owner(), order.output())
                || station.machine().operation().filter(operation -> !operation.transformed()).isPresent() || station.pending().isPresent()
                || awaitsCollection(rules, station, order)
                || suppliedBatch(rules.workCatalog(), rules.production(), station, stock, speed, tick,
                    order.maintenance().isEmpty() ? arrivedSupplies : List.of(), order).isEmpty()) return false;
        if (order.maintenance().isPresent()) {
            var target = order.maintenance().orElseThrow();
            if (equipment.stream().noneMatch(value -> value.owner().subject().equals(target.id()) && !value.nativePending() && value.reservation().isEmpty()
                    && value.currentItem().filter(order::matchesMaintenance).filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(station.station().containerId(), station.station().maintenanceSlot().orElseThrow()))).isPresent())) return false;
        }
        return true;
    }
    /** A single future tool can cover demand while its assigned inputs travel.
     * A station declaration alone has neither spent nor secured those inputs. */
    static boolean backsIndividualOutput(FrontierRuleset rules, ProductionStationOwnerState station,
            ResourceStockState stock, Collection<ResidentProfile> workers, long tick) {
        var order = station.supply().orElseThrow();
        if (stock.allocations().plan().isPresent() && stock.allocations().acceptsPreparation(order)) return true;
        var recipe = rules.production().require(order.recipe());
        int speed = provisioningSpeed(rules, recipe, workers);
        return speed > 0 && suppliedBatch(rules.workCatalog(), rules.production(), station, stock, speed, tick).isPresent();
    }
    static Optional<StationSupplyOrder.ReadyBatch> suppliedBatch(WorkCatalog work, ProductionCatalog catalog, ProductionStationOwnerState station,
            ResourceStockState stock, int speed, long tick) {
        return suppliedBatch(work, catalog, station, stock, speed, tick, List.of());
    }
    static Optional<StationSupplyOrder.ReadyBatch> suppliedBatch(WorkCatalog work, ProductionCatalog catalog, ProductionStationOwnerState station,
            ResourceStockState stock, int speed, long tick, List<LogisticsJob> couriers) {
        return suppliedBatch(work, catalog, station, stock, speed, tick, couriers, station.supply().orElseThrow());
    }
    /** Read physical backing for an already resource-authorized order before
     * station publication. This does not stage or start the order. */
    static Optional<StationSupplyOrder.ReadyBatch> suppliedBatch(WorkCatalog work, ProductionCatalog catalog, ProductionStationOwnerState station,
            ResourceStockState stock, int speed, long tick, List<LogisticsJob> couriers, StationSupplyOrder order) {
        var recipe = catalog.require(order.recipe());
        long perBatch = ProductionFuelPolicy.batchBurnTicks(work, recipe, speed);
        var admitted = admittedOrder(stock, order);
        if (perBatch == 0) return admitted.readyBatch(recipe, stock.resources(), station.station(), station.home());
        long heat = heatAtPort(catalog, station, stock, tick);
        // An already arrived courier can use the slot as soon as ignition
        // empties it. A warehouse assignment or a walk still in progress
        // cannot authorize a batch's first irreversible step.
        if (heat > 0 && heat < perBatch)
            heat += waitingFuel(catalog, station, stock, order, couriers);
        int supported = (int) Math.min(admitted.batches(), heat / perBatch);
        return supported == 0 ? Optional.empty() : admitted.readyBatch(recipe, stock.resources(), station.station(), station.home(), supported);
    }
    static StationSupplyOrder admittedOrder(ResourceStockState stock, StationSupplyOrder order) {
        return stock.allocations().plan().flatMap(plan -> plan.operationAdmission(order))
                .map(admission -> new StationSupplyOrder(order.producer(), order.sequence(), order.recipe(), Math.min(order.batches(), admission.operationBatches()),
                        admission.operationMaterials(), order.maintenance(), order.output())).orElse(order);
    }
    private static long waitingFuel(ProductionCatalog catalog, ProductionStationOwnerState station, ResourceStockState stock,
            StationSupplyOrder order, List<LogisticsJob> couriers) {
        var port = station.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        long heat = 0;
        var counted = new HashSet<SubjectId>();
        for (var job : couriers) {
            if (job.pendingPickup() || !(job.cargo() instanceof LogisticsJob.Materials material)) continue;
            var load = (ActorContainerItemOrder.Portion.Fungible) material.trip().place().portion();
            if (!job.pendingDestination(station.owner(), port, load.itemKind())
                    || job.economicUse().filter(use -> use.step().equals(order.output())).isEmpty()
                    || counted.contains(load.sourceAccountId())
                    || !FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), new FungibleResourceCustodySupport.LotSelection(load.sourceAccountId(), load.lotQuantities()))) continue;
            var fuel = catalog.fuels().stream().filter(candidate -> candidate.itemKind().equals(load.itemKind())).findFirst();
            if (fuel.isEmpty()) continue;
            counted.add(load.sourceAccountId());
            heat = Math.addExact(heat, Math.multiplyExact(fuel.orElseThrow().burnTicks(), load.lotQuantities().values().stream().mapToLong(Integer::longValue).sum()));
        }
        return heat;
    }
    /** Book the job while the exact tool is still in use. Release it at the
     * next safe boundary only when the workshop has the stationary supplies. */
    public static boolean maintenanceBacked(ResourceStockState stock, SubjectId item) {
        return maintenanceBacked(stock, item, Optional.empty());
    }
    static boolean maintenanceBacked(ResourceStockState stock, ExactEquipmentState owner) {
        if (owner.nativePending() || owner.retired() || owner.maintenance().isPresent()) return false;
        return maintenanceBacked(stock, owner.owner().subject(), owner.currentItem());
    }
    private static boolean maintenanceBacked(ResourceStockState stock, SubjectId item, Optional<ExactItemStack> actual) {
        var allocation = stock.allocations();
        var step = allocation.plan().stream().flatMap(plan -> plan.steps().stream())
                .filter(value -> value.id().equals(item) && value.preparation().filter(order ->
                        order.maintenance().isPresent() && allocation.acceptsPreparation(order)).isPresent()).findFirst().orElse(null);
        if (step == null) return false;
        var order = step.preparation().orElseThrow();
        if (actual.isPresent() && !order.matchesMaintenance(actual.get())) return false;
        if (order.materials().entrySet().stream().anyMatch(input ->
                SettlementProductionPlanning.present(stock, step.input(), input.getKey()) < input.getValue())) return false;
        if (step.fuelPort().isEmpty()) return true;
        return step.currentHeat() > 0 && fuelAtPort(stock, step.fuelPort().orElseThrow(), step.fuels()) >= step.currentHeat();
    }

    /** Do not lock an otherwise usable exact tool in a cold station. A repair
     * shipment starts from physical ingredients and an unlit load that survives transit. */
    static boolean readyForMaintenanceDelivery(FrontierRuleset rules, ProductionStationOwnerState station,
            ResourceStockState stock, StationSupplyOrder order, int speed) {
        var recipe = rules.production().require(order.recipe());
        if (order.maintenance().isEmpty() || !stock.allocations().acceptsPreparation(order) || speed <= 0
                || order.readyBatch(recipe, stock, station.station(), station.home()).isEmpty()) return false;
        long required = ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed);
        return required == 0 || fuelAtPort(rules.production(), station, stock) >= required;
    }

    public static long heatAtPort(ProductionCatalog catalog, ProductionStationOwnerState station, ResourceStockState stock, long tick) {
        return station.station().fuelSlot().isEmpty() ? 0
                : Math.addExact(station.machine().burnRemaining(tick), fuelAtPort(catalog, station, stock));
    }

    static long fuelAtPort(ProductionCatalog catalog, ProductionStationOwnerState station, ResourceStockState stock) {
        var account = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
        if (!stock.resources().accounts().containsKey(account)) return 0;
        long heat = 0;
        for (var fuel : catalog.fuels())
            heat = Math.addExact(heat, Math.multiplyExact(stock.resources().unclaimedQuantity(account, station.home(), fuel.itemKind()), fuel.burnTicks()));
        return heat;
    }

    private static long fuelAtPort(ResourceStockState stock, ResourceCustody.Container port, Map<String, Long> fuels) {
        long heat = 0;
        for (var fuel : fuels.entrySet())
            heat = Math.addExact(heat, Math.multiplyExact(SettlementProductionPlanning.present(stock, port, fuel.getKey()), fuel.getValue()));
        return heat;
    }
    public static Optional<StationSupplyOrder> prepare(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            List<ContainerRecord> stores, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers, OwnedProductionDemand.Result demand, long tick) {
        return prepare(rules, station, stock, stores, equipment, workers, demand, tick, 0);
    }
    static Optional<StationSupplyOrder> prepare(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            List<ContainerRecord> stores, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers, OwnedProductionDemand.Result demand,
            long tick, long forecastHeat) {
        return prepare(rules, station, stock, stores, equipment, workers, demand, tick, forecastHeat, null);
    }
    static Optional<StationSupplyOrder> prepare(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            List<ContainerRecord> stores, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers, OwnedProductionDemand.Result demand,
            long tick, long forecastHeat, StationDecision.Sink trace) {
        if (!accepts(rules, station)) return Optional.empty();
        for (var request : demand.requests()) {
            var recipe = request.recipe();
            var workplace = ProductionWorkplace.find(demand.workplaces(), station.station().id(), recipe.id().value(),
                    request.maintenance().map(ExactItemStack::id));
            if (workplace.isEmpty()) continue;
            var selected = workplace.orElseThrow();
            var actualMaterials = OwnedProductionDemand.materialsAt(stock, stores, station.station());
            long selectedBatches = selected.availableBatches(actualMaterials, Math.min(request.batches(), selected.nextOperationBatches()));
            if (trace != null) {
                var stored = OwnedStockAvailability.stored(stock, stores);
                var local = new TreeMap<String,Long>();
                selected.materials().keySet().forEach(kind -> local.put(kind,
                        (long) actualMaterials.getOrDefault(kind, 0) - stored.getOrDefault(kind, 0)));
                trace.accept(new StationDecision(station.station().id().value(), recipe.id().value(),
                        selectedBatches == 0 ? "NO_SELECTED_INPUT" : "WORKPLACE",
                        Map.of("request", request.batches(), "workplaceLimit", selected.nextOperationBatches(),
                                "availableBatches", selectedBatches, "atPort", local, "stockRevision", stock.revision(),
                                "stored", selected.materials().keySet().stream().collect(java.util.stream.Collectors.toMap(
                                        kind -> kind, kind -> stored.getOrDefault(kind, 0))))));
            }
            if (selectedBatches < 1) continue;
            boolean restore = request.maintenance().isPresent() && demand.capacityRestoration().containsKey(recipe.product().itemKind());
            // Aggregate warehouse readiness is only a hint: this station may
            // already hold all ingredients in its INPUT port. executableBatches
            // below checks its current materials and heat before admission.
            if (!rules.production().supports(station.station(), recipe)) continue;
            if (!rules.goodsTrade().supplyPlanning().fillsStations() && station.machine().operation().isPresent() && !(request.recipe().outcome() instanceof ProductionRecipeOutcome.Fungible)) continue;
            if (request.maintenance().filter(item -> !OwnedProductionDemand.maintenanceStationAvailable(equipment, station.station(), item)).isPresent()) continue;
            int speed = provisioningSpeed(rules, request.recipe(), workers); if (speed == 0) continue;
            int batches = OwnedProductionDemand.executableBatches(rules, stock, stores, station, request.recipe(), Math.min(request.batches(), selectedBatches), speed, tick, 0, trace, selected.fuels().keySet());
            if (batches == 0 && recipe.requiresCombustion()) {
                long future = restore ? ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed) : forecastHeat;
                batches = OwnedProductionDemand.executableBatches(rules, stock, stores, station, recipe, 1, speed, tick, future, trace, selected.fuels().keySet());
            }
            if (batches < 1) continue;
            var chosenMaterials = request.recipe().allocate(selected.restrictMaterials(actualMaterials, batches), batches);
            if (chosenMaterials.isEmpty()) continue; // Changed stock requires another economic review, not ingredient substitution.
            var allocation = chosenMaterials.orElseThrow();
            var output = request.maintenance().map(ExactItemStack::id).orElseGet(() -> new SubjectId("lot:station-" + station.owner().subject().value().replace(':', '-') + "-" + (station.revision() + 1)));
            var order = new StationSupplyOrder(station.owner(), station.revision() + 1, request.recipe().id(), batches, allocation.quantities(), request.maintenance(), output);
            order.require(rules.production(), station.station()); return Optional.of(order);
        }
        return Optional.empty();
    }
}
