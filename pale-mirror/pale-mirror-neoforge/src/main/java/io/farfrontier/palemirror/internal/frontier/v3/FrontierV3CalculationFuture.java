package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** The existing executor future with its immutable result address. */
class FrontierV3CalculationFuture<T> extends CompletableFuture<T> {
    private final OwnerCalculationDependency identity;
    FrontierV3CalculationFuture(OwnerCalculationDependency identity) { this.identity = Objects.requireNonNull(identity); }
    final OwnerCalculationDependency identity() { return identity; }
}
