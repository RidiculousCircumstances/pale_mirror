package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;

/** Unclaimed local storage inputs, not personal cargo or route/admission authority.
 * Planning and diagnostics share this projection; actual withdrawal retains its own owner checks. */
public final class OwnedStockAvailability {
    private OwnedStockAvailability() { }
    // Each registered settlement supplies its full and active immutable declaration lists.
    private static final ImmutableSnapshotView<SubjectId, Set<ResourceCustody.Container>> SUPPLY_CUSTODIES =
            new ImmutableSnapshotView<>(2 * SimulationCapacity.MAX_SETTLEMENTS, 4);
    /** Identity avoids hashing the resource ledger on every recipe trial. The
     * list is copied before keying, so mutable caller lists cannot reuse a view. */
    private record ProjectionKey(ResourceStockState stock, List<ContainerRecord> containers, boolean pickup)
            implements ProductionPlanningContinuation.ValueKey<Map<String, Integer>> {
        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(stock) + System.identityHashCode(containers)) + Boolean.hashCode(pickup);
        }
        @Override public boolean equals(Object other) {
            return other instanceof ProjectionKey key && stock == key.stock && containers == key.containers && pickup == key.pickup;
        }
    }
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
        return projection(stock, containers, false);
    }
    /** Maximum withdrawable quantity in one current source account. */
    public static Map<String, Integer> singlePickup(ResourceStockState stock, Collection<ContainerRecord> containers) {
        return projection(stock, containers, true);
    }
    /** Finite free sources shared by economic budgeting and physical supply.
     * INPUT/FUEL remain committed to their station; only finished OUTPUT is
     * interchangeable with warehouse stock. This grants no withdrawal. */
    public static Set<ResourceCustody.Container> supplyCustodies(SubjectId home, Collection<ContainerRecord> containers) {
        var captured = List.copyOf(containers);
        // A mutable or transient collection must not retain a cached declaration image.
        if (captured != containers || ProductionCaptureParity.reference()) return readSupplyCustodies(home, captured);
        return SUPPLY_CUSTODIES.get(captured, home, () -> readSupplyCustodies(home, captured));
    }
    private static Set<ResourceCustody.Container> readSupplyCustodies(SubjectId home, Collection<ContainerRecord> containers) {
        var result = new HashSet<ResourceCustody.Container>();
        for (var container : containers) {
            if (ResourceStorageSelection.permitsWithdrawal(container, home,
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                result.add((ResourceCustody.Container) container.storage().orElseThrow().endpoint().custody());
            if (container.ownerId().equals(home)) container.productionStation()
                    .map(station -> station.custody(ActorContainerItemOrder.StationPort.OUTPUT)).ifPresent(result::add);
        }
        return Set.copyOf(result);
    }
    private static Map<String, Integer> projection(ResourceStockState stock, Collection<ContainerRecord> containers, boolean pickup) {
        if (!ProductionPlanningContinuation.active()) return project(stock, containers, pickup);
        var captured = List.copyOf(containers);
        return ProductionPlanningContinuation.prepared(new ProjectionKey(stock, captured, pickup), () -> project(stock, captured, pickup));
    }
    private static Map<String, Integer> project(ResourceStockState stock, Collection<ContainerRecord> containers, boolean pickup) {
        var home = stock.owner().subject();
        var stores = supplyCustodies(home, containers);
        var result = new TreeMap<String, Integer>();
        for (var account : stock.resources().accounts().values()) if (stores.contains(account.custody())) {
            var kinds = new TreeSet<String>();
            account.lotQuantities().keySet().forEach(id -> kinds.add(stock.resources().lots().get(id).itemKind()));
            for (var kind : kinds) {
                int quantity = stock.resources().unclaimedQuantity(account.id(), home, kind);
                result.merge(kind, quantity, pickup ? Math::max : Math::addExact);
            }
        }
        return Map.copyOf(result);
    }
}
