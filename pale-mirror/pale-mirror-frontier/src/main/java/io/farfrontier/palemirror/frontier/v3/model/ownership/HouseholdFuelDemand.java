package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Fuel work follows actual food demand backed by real ingredients. Bare
 * hunger with no grain creates field demand, never an arbitrary timber order. */
public final class HouseholdFuelDemand {
    private record StationRemainder(long grain, long heat) { }
    private HouseholdFuelDemand() { }
    /** Restore the food owner's next-load fuel buffer, bounded by unmet food
     * demand and real unallocated warehouse/INPUT wheat. Current operation inputs
     * and courier forecasts are not successor backing. Ovens share only the
     * unallocated warehouse pool; delivered surplus backs its own oven. */
    public static long nextLoadBurnTicks(FrontierRuleset rules, HouseholdFoodDemand.Demand food, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, ProductionStationOwnerState recipient, Collection<ContainerRecord> containers, int speed) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        if (!recipe.requiresCombustion() || speed < 1) return 0;
        int batches = HouseholdFoodBuffer.backedSuccessorBatches(rules, food, stock, stations, recipient, containers);
        return Math.multiplyExact(batches, Math.ceilDiv(Math.multiplyExact(rules.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits(), 1000L), speed));
    }

    public static long missingBurnTicks(FrontierRuleset rules, List<ResidentProfile> living, SettlementActivityState household,
            ResourceStockState stock, List<ProductionStationOwnerState> stations, Collection<ContainerRecord> containers, long tick) {
        var food = HouseholdFoodDemand.calculate(rules, living, household, stock, tick);
        var workers = living.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(ResidentProfile::id, value -> value));
        var inbound = new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();
        household.people().values().stream().flatMap(person -> person.production().stream()).forEach(job ->
                java.util.stream.Stream.concat(job.materials().stream(), job.refuelling().stream()).forEach(trip -> inbound.add(((ActorContainerItemOrder.Portion.Fungible) trip.take().portion()).destinationAccountId())));
        return missingBurnTicks(rules, food, stock, stations, containers, inbound, workers, tick);
    }
    public static long missingBurnTicks(FrontierRuleset rules, HouseholdFoodDemand.Demand food, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, Collection<ContainerRecord> containers, Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> inboundFuelAccounts,
            Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResidentProfile> workers, long tick) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        if (!recipe.requiresCombustion() || food.breadMissing() == 0) return 0;
        var home = stock.owner().subject();
        var stores = new HashSet<SubjectId>();
        for (var container : containers) if (ResourceStorageSelection.permitsWithdrawal(container, home, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
            for (var account : FungibleResourceCustodySupport.accountsAt(stock.resources(), new ResourceCustody.Container(container.id()))) stores.add(account.id());
        long mobileGrain = stores.stream().mapToLong(account -> stock.resources().unclaimedQuantity(account, home, "minecraft:wheat")).sum();
        var mobileFuel = new HashSet<>(stores); mobileFuel.addAll(inboundFuelAccounts);
        long perBatch = recipe.nominalBurnTicksPerBatch(rules.workCatalog());
        int grainPerBatch = recipe.inputUnitsPerBatch();
        long parkedBatches = 0, completeHeatBatches = 0, runningShortfall = 0;
        var partialHeat = new ArrayList<Long>();
        var remainders = new ArrayList<StationRemainder>();
        for (var station : stations) {
            if (!station.home().equals(home) || !station.owner().world().equals(stock.owner().world())) throw new IllegalArgumentException("foreign bakery fuel demand");
            if (station.station().capability() != recipe.capability()) continue;
            long grain = SettlementProductionPlanning.present(stock, station.station().custody(ActorContainerItemOrder.StationPort.INPUT), "minecraft:wheat");
            long heat = StationSupplyPlanning.heatAtPort(rules.production(), station, stock, tick);
            mobileFuel.remove(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL)));
            var operation = station.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed()).orElse(null);
            if (operation != null) {
                int speed = station.worker().map(grant -> workers.get(grant.execution().actorId())).map(profile ->
                        ResidentWorkStatistics.speedPermille(profile, rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE), rules.workCatalog())).orElse(1000);
                long current = ProductionFuelPolicy.remainingBurnTicks(rules.workCatalog(), recipe, station.machine(), speed, tick);
                runningShortfall = Math.addExact(runningShortfall, Math.max(0, current - heat));
                heat = Math.max(0, heat - current);
                if (operation.materialsPresent(stock.resources())) grain = Math.max(0, grain - operation.inputQuantity());
            }
            long batches = grain / grainPerBatch;
            parkedBatches = Math.addExact(parkedBatches, batches);
            long parkedNeed = Math.multiplyExact(batches, perBatch);
            // Port stock is tied to its station. Heat left over there can only
            // complement ingredients still transferable from shared storage.
            long matchedHeat = Math.min(heat, parkedNeed);
            completeHeatBatches = Math.addExact(completeHeatBatches, matchedHeat / perBatch);
            if (matchedHeat % perBatch > 0) partialHeat.add(matchedHeat % perBatch);
            remainders.add(new StationRemainder(grain % grainPerBatch, Math.max(0, heat - parkedNeed)));
        }
        var spareHeat = new ArrayList<Long>();
        remainders.sort(Comparator.comparingLong(StationRemainder::grain).thenComparingLong(StationRemainder::heat).reversed());
        // Fill partial batches from shared storage first. Two partial lots at
        // different ports cannot combine without a physical transfer.
        for (var remainder : remainders) {
            long heat = remainder.heat();
            long missingGrain = grainPerBatch - remainder.grain();
            if (remainder.grain() > 0 && mobileGrain >= missingGrain) {
                mobileGrain -= missingGrain;
                parkedBatches++;
                if (heat >= perBatch) completeHeatBatches++;
                else if (heat > 0) partialHeat.add(heat);
                heat = Math.max(0, heat - perBatch);
            }
            if (heat > 0) spareHeat.add(heat);
        }
        long mobileBatches = mobileGrain / grainPerBatch;
        long batches = Math.min(Math.addExact(parkedBatches, mobileBatches), Math.ceilDiv(food.breadMissing(), recipe.product().quantity()));
        spareHeat.sort(Comparator.reverseOrder());
        for (long heat : spareHeat) {
            long supplied = Math.min(mobileBatches, Math.ceilDiv(heat, perBatch));
            mobileBatches -= supplied;
            long matchedHeat = Math.min(heat, Math.multiplyExact(supplied, perBatch));
            completeHeatBatches = Math.addExact(completeHeatBatches, matchedHeat / perBatch);
            if (matchedHeat % perBatch > 0) partialHeat.add(matchedHeat % perBatch);
        }
        long unheatedBatches = Math.max(0, batches - completeHeatBatches);
        partialHeat.sort(Comparator.reverseOrder());
        long backing = partialHeat.stream().limit(unheatedBatches).mapToLong(Long::longValue).sum();
        long fuel = 0;
        for (var account : mobileFuel) if (stock.resources().accounts().containsKey(account)) for (var definition : rules.production().fuels())
            fuel = Math.addExact(fuel, Math.multiplyExact(stock.resources().unclaimedQuantity(account, home, definition.itemKind()), definition.burnTicks()));
        long successorShortfall = Math.multiplyExact(unheatedBatches, perBatch) - backing;
        return Math.max(0, Math.addExact(runningShortfall, successorShortfall) - fuel);
    }
}
