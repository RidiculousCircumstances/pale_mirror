package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Fuel work follows actual food demand backed by real ingredients. Bare
 * hunger with no grain creates field demand, never an arbitrary timber order. */
public final class HouseholdFuelDemand {
    private HouseholdFuelDemand() { }
    /** Restore the food owner's next-load fuel buffer, bounded by unmet food
     * demand and real warehouse wheat. Current INPUT and courier cargo never
     * back this floor. One bakery receives it; other admitted orders keep their
     * material promises before any unallocated grain is used here. */
    public static long nextLoadBurnTicks(FrontierRuleset rules, HouseholdFoodDemand.Demand food, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, ProductionStationOwnerState recipient, Collection<ContainerRecord> containers, int speed) {
        var recipe = rules.production().require(BakeryRecipes.BREAD);
        if (!recipe.requiresCombustion() || food.breadMissing() == 0 || speed < 1) return 0;
        var bakeries = stations.stream().filter(value -> value.home().equals(stock.owner().subject())
                && value.owner().world().equals(stock.owner().world()) && OwnedProductionDemand.supports(rules.production(), value.station(), recipe))
                .sorted(Comparator.comparing(value -> value.station().id())).toList();
        if (bakeries.isEmpty() || !bakeries.getFirst().owner().equals(recipient.owner())) return 0;
        var stores = containers.stream().filter(container -> ResourceStorageSelection.permitsWithdrawal(container, stock.owner().subject(),
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        long wheat = stock.resources().accounts().values().stream().filter(account -> account.custody() instanceof ResourceCustody.Container source
                && source.section().equals(ContainerSectionId.STOCK) && stores.contains(source.containerId()))
                .mapToLong(account -> stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), "minecraft:wheat")).sum();
        long promised = 0;
        for (var station : stations) {
            if (!station.home().equals(stock.owner().subject()) || !station.owner().world().equals(stock.owner().world()))
                throw new IllegalArgumentException("foreign next-load fuel backing");
            promised = Math.addExact(promised, station.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed())
                    .map(ProductionOperation::outputQuantity).orElse(0));
            if (station.supply().isPresent()) {
                var order = station.supply().orElseThrow();
                if (!station.owner().equals(recipient.owner())) wheat = Math.max(0, wheat - order.materials().getOrDefault("minecraft:wheat", 0));
                if (order.recipe().equals(recipe.id())) promised = Math.addExact(promised, recipe.product().quantity() * (long) order.batches());
            }
        }
        // breadMissing has already deducted actual bread stock.
        long outstanding = Math.max(0, food.breadMissing() - promised);
        long batches = Math.min(ProductionBatchSizing.maximumRecipeBatches(recipe), Math.min(wheat / recipe.inputUnitsPerBatch(), Math.ceilDiv(outstanding, recipe.product().quantity())));
        return Math.multiplyExact(batches, Math.ceilDiv(Math.multiplyExact(rules.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits(), 1000L), speed));
    }
    public static long missingBurnTicks(FrontierRuleset rules, List<ResidentProfile> living, SettlementActivityState household,
            ResourceStockState stock, List<ProductionStationOwnerState> stations, Collection<ContainerRecord> containers, long tick) {
        var food = HouseholdFoodDemand.calculate(rules, living, household, stock, stations.size(), tick);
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
        var home = stock.owner().subject(); long grain = 0, backed = 0, committedInput = 0, wanted = 0;
        var fuelAccounts = new HashSet<>(inboundFuelAccounts); var grainAccounts = new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();
        for (var container : containers) if (ResourceStorageSelection.permitsWithdrawal(container, home, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
            for (var account : FungibleResourceCustodySupport.accountsAt(stock.resources(), new ResourceCustody.Container(container.id()))) { fuelAccounts.add(account.id()); grainAccounts.add(account.id()); }
        for (var station : stations) if (station.home().equals(home) && station.station().capability() == recipe.capability()) {
            fuelAccounts.add(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL)));
            grainAccounts.add(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT)));
        }
        for (var account : grainAccounts) if (stock.resources().accounts().containsKey(account)) grain = Math.addExact(grain, stock.resources().unclaimedQuantity(account, home, "minecraft:wheat"));
        for (var account : fuelAccounts) if (stock.resources().accounts().containsKey(account)) for (var fuel : rules.production().fuels()) backed = Math.addExact(backed,
                Math.multiplyExact(stock.resources().unclaimedQuantity(account, home, fuel.itemKind()), fuel.burnTicks()));
        for (var station : stations) {
            if (!station.home().equals(home) || !station.owner().world().equals(stock.owner().world())) throw new IllegalArgumentException("foreign bakery fuel demand");
            if (station.station().capability() != recipe.capability()) continue;
            backed = Math.addExact(backed, station.machine().burnRemaining(tick));
            var operation = station.machine().operation().filter(value -> value.recipeId().equals(recipe.id()) && !value.transformed()).orElse(null);
            if (operation == null) continue;
            int speed = station.worker().map(grant -> workers.get(grant.execution().actorId())).map(profile ->
                    ResidentWorkStatistics.speedPermille(profile, rules.workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE), rules.workCatalog())).orElse(1000);
            wanted = Math.addExact(wanted, ProductionFuelPolicy.remainingBurnTicks(rules.workCatalog(), recipe, station.machine(), speed, tick));
            committedInput = Math.addExact(committedInput, operation.inputQuantity());
        }
        long batches = Math.min(Math.floorDiv(Math.max(0, grain - committedInput), recipe.inputUnitsPerBatch()), Math.ceilDiv(food.breadMissing(), recipe.product().quantity()));
        wanted = Math.addExact(wanted, Math.multiplyExact(batches, recipe.nominalBurnTicksPerBatch(rules.workCatalog())));
        return Math.max(0, wanted - backed);
    }
}
