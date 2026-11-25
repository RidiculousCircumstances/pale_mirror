package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Production-owned preparation. It promises one finite economically requested
 * batch. An attendant may approach that promise while logistics supplies it;
 * binding an executable operation still requires actual input and heat. */
public final class StationSupplyPlanning {
    private StationSupplyPlanning() { }
    public static boolean requiresWorker(ProductionCatalog recipes, ProductionStationOwnerState station) {
        return station.supply().filter(order -> recipes.require(order.recipe()).processingMode() == ProductionRecipe.ProcessingMode.ATTENDED).isPresent();
    }
    public static int provisioningSpeed(FrontierRuleset rules, ProductionRecipe recipe, Collection<ResidentProfile> workers) {
        if (recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC) return 1000;
        var definition = rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
        return workers.stream().filter(worker -> worker.capability(HumanCapability.INDUSTRY) > 0)
                .mapToInt(worker -> ResidentWorkStatistics.speedPermille(worker, definition, rules.workCatalog())).min().orElse(0);
    }
    /** Active appointments occupy capacity; each independently supplied idle
     * station needs an additional worker, rather than competing with that count. */
    public static int workerTarget(FrontierRuleset rules, Collection<ProductionStationOwnerState> stations,
            ResourceStockState stock, Collection<ExactEquipmentState> equipment,
            Collection<ResidentProfile> living, Set<SubjectId> occupiedStations, int retained, long tick) {
        if (retained < 0 || retained > ResidentWorkPermissions.MAX_WORKERS_PER_KIND || occupiedStations.size() > retained)
            throw new IllegalArgumentException("invalid retained production workforce");
        long waiting = stations.stream().filter(station -> !occupiedStations.contains(station.station().id()))
                .filter(station -> station.pending().isEmpty() && station.machine().operation().filter(operation -> !operation.transformed()).isEmpty())
                .filter(station -> station.supply().filter(order -> {
                    var recipe = rules.production().require(order.recipe());
                    int speed = provisioningSpeed(rules, recipe, living);
                    return recipe.processingMode() == ProductionRecipe.ProcessingMode.ATTENDED && speed > 0
                            && (approachable(rules, station) || ready(rules, station, stock, equipment, speed, tick));
                }).isPresent()).map(station -> station.station().id()).distinct().count();
        return Math.max(retained, Math.toIntExact(Math.min(Math.addExact(retained, waiting),
                ResidentWorkPermissions.MAX_WORKERS_PER_KIND)));
    }
    public static boolean approachable(FrontierRuleset rules, ProductionStationOwnerState station) {
        return station.pending().isEmpty() && station.machine().operation().filter(operation -> !operation.transformed()).isEmpty()
                && station.supply().filter(order -> order.maintenance().isEmpty()
                    && rules.production().require(order.recipe()).processingMode() == ProductionRecipe.ProcessingMode.ATTENDED).isPresent();
    }
    /** An arrival binds the current supplied batches, not the earlier promise's
     * quantities or a warehouse/courier account. Start rechecks this exact plan. */
    public static ProductionOperation bind(FrontierRuleset rules, ProductionStationOwnerState state, ResourceStockState stock, SubjectId work) {
        return bind(rules.production(), state, stock, work);
    }
    public static ProductionOperation bind(ProductionCatalog recipes, ProductionStationOwnerState state, ResourceStockState stock, SubjectId work) {
        var order = state.supply().orElseThrow();
        if (order.maintenance().isPresent()) throw new IllegalArgumentException("maintenance retains its own target admission");
        var recipe = recipes.require(order.recipe());
        var batch = order.readyBatch(recipe, stock, state.station(), state.home()).orElseThrow();
        var account = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        var lots = new TreeMap<SubjectId, Integer>();
        batch.materials().forEach((kind, quantity) -> FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account, state.home(), kind, quantity).orElseThrow()
                .lotQuantities().forEach((id, count) -> lots.merge(id, count, Math::addExact)));
        return new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:station-" + state.station().id().value().replace(':', '-') + "-" + order.sequence())),
                state.station().id(), work, recipe.id(), new ProductionOperation.FungibleInput(account, lots, Map.of()), order.output(),
                Math.multiplyExact(recipe.inputUnitsPerBatch(), batch.batches()), Math.multiplyExact(recipe.product().quantity(), batch.batches()),
                Optional.empty(), false, new ProductionOperation.SettlementInitiator(state.home()), Optional.empty());
    }
    public static boolean ready(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            Collection<ExactEquipmentState> equipment, int speed, long tick) {
        var order = station.supply().orElse(null);
        if (order == null || station.machine().operation().filter(operation -> !operation.transformed()).isPresent() || station.pending().isPresent()
                || order.readyBatch(rules.production().require(order.recipe()), stock, station.station(), station.home()).isEmpty()) return false;
        if (order.maintenance().isPresent()) {
            var target = order.maintenance().orElseThrow();
            if (equipment.stream().noneMatch(value -> value.owner().subject().equals(target.id()) && !value.nativePending() && value.reservation().isEmpty()
                    && value.currentItem().filter(item -> item.custody().equals(new InventoryCustody.ContainerSlot(station.station().containerId(), station.station().maintenanceSlot().orElseThrow()))).isPresent())) return false;
        }
        var recipe = rules.production().require(order.recipe()); if (!recipe.requiresCombustion()) return true;
        long heat = station.machine().burnRemaining(tick);
        var account = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
        if (stock.resources().accounts().containsKey(account)) for (var fuel : rules.production().fuels())
            heat = Math.addExact(heat, Math.multiplyExact(stock.resources().unclaimedQuantity(account, station.home(), fuel.itemKind()), fuel.burnTicks()));
        // Starting consumes one real fuel unit; subsequent deliveries replenish
        // the same operation as it advances. Requiring the entire batch in this
        // single slot deadlocks a first fuel kind against a different next one.
        return heat > 0;
    }
    public static Optional<StationSupplyOrder> prepare(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock,
            List<ContainerRecord> stores, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers, OwnedProductionDemand.Result demand, long tick) {
        if (!station.canPrepare()) return Optional.empty();
        for (var request : demand.requests()) {
            if (!request.inputsReady() || !OwnedProductionDemand.supports(rules.production(), station.station(), request.recipe())) continue;
            if (station.machine().operation().isPresent() && !(request.recipe().outcome() instanceof ProductionRecipeOutcome.Fungible)) continue;
            if (request.maintenance().filter(item -> !OwnedProductionDemand.maintenanceStationAvailable(equipment, station.station(), item)).isPresent()) continue;
            int speed = provisioningSpeed(rules, request.recipe(), workers); if (speed == 0) continue;
            int batches = OwnedProductionDemand.executableBatches(rules, stock, stores, station, request.recipe(), request.batches(), speed, tick);
            if (batches < 1) continue;
            var allocation = request.recipe().allocate(OwnedProductionDemand.materialsAt(stock, stores, station.station()), batches).orElseThrow();
            var output = request.maintenance().map(ExactItemStack::id).orElseGet(() -> new SubjectId("lot:station-" + station.owner().subject().value().replace(':', '-') + "-" + (station.revision() + 1)));
            var order = new StationSupplyOrder(station.owner(), station.revision() + 1, request.recipe().id(), batches, allocation.quantities(), request.maintenance(), output);
            order.require(rules.production(), station.station()); return Optional.of(order);
        }
        return Optional.empty();
    }
}
