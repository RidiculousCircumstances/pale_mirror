package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

/** Unclaimed local storage inputs, not personal cargo or route/admission authority.
 * Planning and diagnostics share this projection; actual withdrawal retains its own owner checks. */
public final class OwnedStockAvailability {
    private OwnedStockAvailability() { }
    /** Actual consumer sources under the common withdrawal policy. Finished
     * output is opt-in; machine inputs/fuel, foreign ownership and claims never
     * become available merely because a consumer needs the item. Both forecast
     * and load preparation can use the same finite source/account projection. */
    public static List<ResourceStorageSelection.Source> withdrawable(FrontierBootstrap bootstrap,
            SubjectId home, FungibleResourceLedger resources,
            Collection<ContainerRecord> containers, String item, boolean productionOutput) {
        return withdrawable(bootstrap, home, resources, containers, item, productionOutput, Map.of());
    }
    public static List<ResourceStorageSelection.Source> withdrawable(FrontierBootstrap bootstrap,
            SubjectId home, FungibleResourceLedger resources,
            Collection<ContainerRecord> containers, String item, boolean productionOutput,
            Map<SubjectId, Map<SubjectId, Integer>> unavailable) {
        return withdrawable(bootstrap, home, resources, containers, item, productionOutput, unavailable, Optional.empty());
    }
    public static List<ResourceStorageSelection.Source> withdrawable(FrontierBootstrap bootstrap,
            SubjectId home, FungibleResourceLedger resources, Collection<ContainerRecord> containers, String item, boolean productionOutput,
            Map<SubjectId, Map<SubjectId, Integer>> unavailable, Optional<ResourceConsumptionCommitment.Use> consumer) {
        var endpoints = new HashMap<ResourceCustody, ShipmentEndpoint>();
        for (var container : containers) {
            var custodies = new ArrayList<ResourceCustody>();
            container.storage().ifPresent(storage -> custodies.add(storage.endpoint().custody()));
            container.productionStation().ifPresent(station -> custodies.add(station.custody(ActorContainerItemOrder.StationPort.OUTPUT)));
            for (var custody : custodies) ShipmentEndpointComposition.withdrawal(bootstrap, container, home, custody, productionOutput)
                    .ifPresent(endpoint -> endpoints.put(custody, endpoint));
        }
        var sources = new ArrayList<ResourceStorageSelection.Source>();
        for (var account : resources.accounts().values()) {
            var endpoint = endpoints.get(account.custody());
            if (endpoint == null) continue;
            int quantity = consumer.map(use -> ResourceConsumptionPlanning.quantity(resources, use, account.id(), item, unavailable.getOrDefault(account.id(), Map.of())))
                    .orElseGet(() -> FungibleResourceCustodySupport.unclaimedQuantity(resources, account.id(), home, item, unavailable.getOrDefault(account.id(), Map.of())));
            if (quantity > 0) sources.add(new ResourceStorageSelection.Source(endpoint, account.id(), quantity));
        }
        return List.copyOf(sources);
    }
    public static Map<String, Integer> stored(ResourceStockState stock, Collection<ContainerRecord> containers) {
        return project(stock, containers, Math::addExact);
    }
    /** Maximum withdrawable quantity in one current source account. */
    public static Map<String, Integer> singlePickup(ResourceStockState stock, Collection<ContainerRecord> containers) {
        return project(stock, containers, Math::max);
    }
    private static Map<String, Integer> project(ResourceStockState stock, Collection<ContainerRecord> containers, java.util.function.IntBinaryOperator combine) {
        var home = stock.owner().subject();
        var stores = containers.stream().filter(container -> ResourceStorageSelection.permitsWithdrawal(container, home,
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(ContainerRecord::id).collect(java.util.stream.Collectors.toSet());
        var result = new TreeMap<String, Integer>();
        for (var account : stock.resources().accounts().values()) if (account.custody() instanceof ResourceCustody.Container container && stores.contains(container.containerId())) {
            var kinds = new TreeSet<String>();
            account.lotQuantities().keySet().forEach(id -> kinds.add(stock.resources().lots().get(id).itemKind()));
            for (var kind : kinds) result.merge(kind, stock.resources().unclaimedQuantity(account.id(), home, kind), (left, right) -> combine.applyAsInt(left, right));
        }
        return Map.copyOf(result);
    }
}
