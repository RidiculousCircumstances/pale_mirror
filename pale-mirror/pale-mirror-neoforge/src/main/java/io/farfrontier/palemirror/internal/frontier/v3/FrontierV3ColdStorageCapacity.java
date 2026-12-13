package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Read actual independent owners while the source generation excludes native
 * writes. Missing recovery or unsupported stack size is a wait, never free space. */
final class FrontierV3ColdStorageCapacity {
    private FrontierV3ColdStorageCapacity() { }
    /** The same complete exact image supplies both occupied slots and the lease witness.
     * Accepted manufacture births occupy space before directory recovery as well. */
    record Snapshot(ColdContainerCapacity capacity, ContainerExactImage exact) {
        Snapshot {
            Objects.requireNonNull(capacity); Objects.requireNonNull(exact);
            if (!capacity.source().owner().equals(exact.source()) || !capacity.source().container().equals(exact.container())
                    || !capacity.individualSlots().equals(exact.slots().keySet()))
                throw new IllegalArgumentException("container capacity and exact image have different inputs");
        }
    }
    static Optional<ColdContainerCapacity> capture(FrontierV3SecurityOwners.Bindings bindings, FrontierV3SecurityOwners.ResourceHandle stock,
            ResourceStockSource source, String incoming) { return capture(bindings, stock, source, Optional.of(incoming)).map(Snapshot::capacity); }
    static Optional<Snapshot> captureExact(FrontierV3SecurityOwners.Bindings bindings, FrontierV3SecurityOwners.ResourceHandle stock, ResourceStockSource source) {
        return capture(bindings, stock, source, Optional.empty());
    }
    private static Optional<Snapshot> capture(FrontierV3SecurityOwners.Bindings bindings, FrontierV3SecurityOwners.ResourceHandle stock, ResourceStockSource source, Optional<String> incoming) {
        if (!source.permitsCold()) return Optional.empty();
        var installed = stock.sources.get(source.container()); var read = stock.state().orElse(null);
        if (installed == null || read == null || !source.equals(read.sources().containers().get(source.container()))) return Optional.empty();
        for (var handle : bindings.containerEquipment(source.container())) {
            var item = handle.state().orElse(null); if (item == null || handle.failed()) return Optional.empty();
        }
        var exact = FrontierV3StockSourceProjection.currentExact(source.owner(), source.container(), bindings, read);
        var kinds = new HashSet<String>(); incoming.ifPresent(kinds::add);
        var ledger = read.resources();
        for (var section : installed.container().compartmentLayout().sections().keySet())
            for (var account : FungibleResourceCustodySupport.accountsAt(ledger, new ResourceCustody.Container(source.container(), section)))
                account.lotQuantities().keySet().forEach(id -> kinds.add(ledger.lots().get(id).itemKind()));
        if (kinds.stream().anyMatch(kind -> FrontierV3FungibleItemStacks.stack(kind, 1).getMaxStackSize() != 64)) return Optional.empty();
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(stock.owner.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, stock.owner.subject()),
                source, installed.container().compartmentLayout(), exact.slots().keySet());
        return Optional.of(new Snapshot(capacity, exact));
    }
}
