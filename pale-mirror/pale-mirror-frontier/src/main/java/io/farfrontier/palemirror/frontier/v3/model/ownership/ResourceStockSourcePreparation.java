package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.FungibleContainerLayout;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Transient preparation result, before a native effect has been admitted.
 * Readiness waits retain the visit; a rejected plan returns its unused loan. */
public record ResourceStockSourcePreparation(Status status, Optional<ResourceStockSourceTransfer> request) {
    public enum Status { PREPARED, WAITING, CAPACITY_UNAVAILABLE }
    public ResourceStockSourcePreparation {
        Objects.requireNonNull(status); Objects.requireNonNull(request);
        if ((status == Status.PREPARED) != request.isPresent()) throw new IllegalArgumentException("source preparation lost its result");
    }
    public static ResourceStockSourcePreparation waiting() {
        return new ResourceStockSourcePreparation(Status.WAITING, Optional.empty());
    }
    public static ResourceStockSourcePreparation preview(Supplier<ResourceStockSourceTransfer> preparation) {
        try { return new ResourceStockSourcePreparation(Status.PREPARED, Optional.of(preparation.get())); }
        catch (FungibleContainerLayout.CapacityUnavailable full) {
            return new ResourceStockSourcePreparation(Status.CAPACITY_UNAVAILABLE, Optional.empty());
        }
    }
    public boolean unavailable() { return status == Status.CAPACITY_UNAVAILABLE; }
}
