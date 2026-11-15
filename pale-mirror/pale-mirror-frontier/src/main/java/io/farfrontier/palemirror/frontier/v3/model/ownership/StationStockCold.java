package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** Atomic station consequence while its actual source is detached. The latest
 * exact receipt per installed station survives retries and whole-point recovery. */
public record StationStockCold(CanonicalOwnerId target, OwnerOperationId operation, StationStockUse use,
        ResourceStockSource source) implements ResourceStockChange {
    public StationStockCold {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(use); Objects.requireNonNull(source);
        if (target.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !operation.producer().equals(use.producer())
                || operation.kind() != OwnerOperationId.Kind.RESOURCE_STATION_USE || !target.world().equals(use.producer().world())
                || !source.owner().equals(target) || !source.container().equals(use.station().containerId()) || !source.permitsCold()
                || use instanceof StationStockUse.Fuel fuel && fuel.burn().authorityEpoch() != 0)
            throw new IllegalArgumentException("COLD station consequence lost its declared producer or detached source");
    }
}
