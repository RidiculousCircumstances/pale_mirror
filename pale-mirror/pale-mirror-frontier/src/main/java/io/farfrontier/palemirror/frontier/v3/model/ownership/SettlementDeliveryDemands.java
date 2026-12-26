package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.AuthoredStoragePlan;
import java.util.*;

/** Everything one home currently wants carried, read from published owners in COLD and native hosts. */
public final class SettlementDeliveryDemands {
    private SettlementDeliveryDemands() { }
    public record Input(FrontierBootstrap bootstrap, CanonicalOwnerId owner, ResourceStockState resources, List<ProductionStationOwnerState> stations,
            List<ContainerRecord> stores, List<ExactEquipmentState> equipment, Optional<SettlementActivityState> household,
            Optional<SettlementProductionPlan> economy, List<ResidentProfile> living, Map<SubjectId, Integer> speeds, List<CargoDeliveryNeed> exports,
            Set<SubjectId> buffers, List<CargoDeliveryNeed> previous, List<LogisticsJob> couriers, long tick) { }
    public record Result(List<CargoDeliveryNeed> deliveries, Map<SubjectId, StationFuelReceiving.Requirement> fuel) { }

    public static Set<SubjectId> buffers(FrontierBootstrap bootstrap, Collection<ResourceSite> fields, Collection<ContainerRecord> stores) {
        var ids = new HashSet<>(LocalBufferDeliveries.fieldContacts(fields, stores));
        ids.addAll(AuthoredStoragePlan.cropBuffers(bootstrap));
        return Set.copyOf(ids);
    }
    public static Map<SubjectId, Integer> speeds(FrontierRuleset rules, List<ProductionStationOwnerState> stations, List<ResidentProfile> living,
            java.util.function.Function<SubjectId, ResidentProfile> profiles) {
        var speeds = new HashMap<SubjectId, Integer>();
        for (var station : stations) {
            var order = station.supply().orElse(null);
            if (order != null) {
                int speed = StationSupplyPlanning.provisioningSpeed(rules, rules.production().require(order.recipe()), living);
                if (speed > 0) speeds.put(station.station().id(), speed);
            } else station.worker().ifPresent(worker -> {
                var recipe = rules.production().require(station.machine().operation().orElseThrow().recipeId());
                speeds.put(station.station().id(), StationSupplyPlanning.attendanceSpeed(rules, recipe.id(), profiles.apply(worker.execution().actorId())));
            });
        }
        return speeds;
    }
    /** Food already where residents fetch it. Loaves still at an oven are what the collection decides about. */
    /** Free goods in the warehouses, for every kind that may wait at its station for a lot. */
    static Map<String, Integer> warehoused(ResourceStockState stock, Collection<ContainerRecord> stores, Set<String> kinds) {
        var home = stock.owner().subject(); var result = new HashMap<String, Integer>();
        for (var store : stores) {
            if (!ResourceStorageSelection.permitsWithdrawal(store, home, Set.of(ResourceStorageRole.WAREHOUSE))) continue;
            var custody = store.storage().orElseThrow().endpoint().custody();
            for (var account : stock.resources().accounts().values()) if (account.custody().equals(custody))
                for (var kind : kinds) result.merge(kind, stock.resources().unclaimedQuantity(account.id(), home, kind), Math::addExact);
        }
        return Map.copyOf(result);
    }
    public static Result read(Input input) {
        var resources = input.resources(); var stations = input.stations(); var stores = input.stores(); var items = input.equipment();
        var household = input.household(); var economy = input.economy(); var living = input.living(); var speeds = input.speeds();
        var exportDemands = input.exports(); var localBuffers = input.buffers(); var previousDemands = input.previous();
        var courierManifests = input.couriers(); long tick = input.tick();
        var result = new ArrayList<CargoDeliveryNeed>();
        result.addAll(exportDemands);
        var staging = ConsumptionStagingNeeds.read(input.bootstrap(), resources, stores);
        result.addAll(staging);
        var heat = new HashMap<SubjectId, StationFuelReceiving.Requirement>();
        var food = household.map(value -> HouseholdFoodDemand.calculate(input.bootstrap().ruleset(), living, value, resources, tick));
        for (var station : stations) {
            var facility = FrontierWorldStateSupport.settlement(input.bootstrap(), station.home()).structures().stream().filter(value -> value.id().equals(station.station().facilityId())).findFirst().orElseThrow();
            int speed = speeds.getOrDefault(station.station().id(), 1000);
            long fuelFloor = food.map(value -> HouseholdFuelDemand.nextLoadBurnTicks(input.bootstrap().ruleset(), value, resources, stations, station, stores, speed)).orElse(0L);
            var order = station.supply().orElse(null);
            var recipe = order != null ? input.bootstrap().ruleset().production().require(order.recipe()) : station.machine().operation()
                    .filter(operation -> !operation.transformed()).map(operation -> input.bootstrap().ruleset().production().require(operation.recipeId())).orElse(null);
            long required = recipe == null ? 0 : ProductionFuelPolicy.requiredBurnTicks(input.bootstrap().ruleset().workCatalog(), recipe,
                    station.machine(), order == null ? 1 : order.batches(), speed, tick, 0);
            heat.put(station.station().id(), new StationFuelReceiving.Requirement(StationFuelReceiving.Plan.read(station), required));
            int nextBatches = food.map(value -> HouseholdFoodBuffer.nextBatches(input.bootstrap().ruleset(), value, resources, stations, station, stores)).orElse(0);
            var nextInput = nextBatches == 0 ? Map.<String, Integer>of() : Map.of("minecraft:wheat", Math.multiplyExact(nextBatches,
                    input.bootstrap().ruleset().production().require(BakeryRecipes.BREAD).inputUnitsPerBatch()));
            result.addAll(StationDeliveryNeeds.read(input.bootstrap().ruleset(), station, resources, stores, items,
                    SettlementWorkshopServicePort.forWorkplace(facility, station.station().workplaceId()).exteriorApproach(), speed, tick, fuelFloor, nextInput, previousDemands, courierManifests));
        }
        var bread = Map.of(FoodCatalog.BREAD, HouseholdFoodDemand.breadConsumption(input.bootstrap().ruleset(), living, tick)
                .over(input.bootstrap().ruleset().residentLife().dayTicks()));
        var fetched = OutputCollection.worthwhile(input.bootstrap().ruleset(), result, warehoused(resources, stores,
                input.bootstrap().ruleset().goodsTrade().supplyPlanning().collectionLots().keySet()), bread,
                previousDemands, courierManifests, tick);
        result = new ArrayList<>(fetched);
        if (food.isPresent() && economy.isPresent()) {
            var crops = new TreeMap<String, Long>();
            OwnedCropDemand.deliveryBatches(input.bootstrap().ruleset(), economy.orElseThrow(), food.orElseThrow())
                    .forEach((crop, batch) -> crops.put(crop.resourceKind(), (long) batch.buffer()));
            result.addAll(LocalBufferDeliveries.read(input.owner(), resources, stores, localBuffers, items, courierManifests, result, crops));
        }
        return new Result(ConsumptionStagingNeeds.coordinateCollections(result, staging, courierManifests, resources.allocations()), heat);
    }
}
