package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.Objects;

/** Neutral delivery request. The requesting domain declares the complete route
 * policy and payload; logistics never needs its recipe, station job or role. */
public record CargoDeliveryNeed(CanonicalOwnerId requester, SubjectId id, Route route, Payload payload) {
    /** Request identity may roll over while a courier still owns the same destination. */
    public boolean coveredBy(LogisticsJob job) {
        if (job.requester().equals(requester) && job.request().equals(id)) return true;
        if (payload instanceof Equipment item && job.cargo() instanceof LogisticsJob.Equipment carried) return item.item().equals(carried.item());
        var destination = route instanceof Supply supply ? supply.receiving() : route instanceof Relocate move ? move.receiving() : null;
        return destination != null && payload instanceof Material material
                && job.pendingDestination(requester, destination.custody(), material.kind());
    }
    public sealed interface Route permits Supply, Collect, Relocate { SubjectId home(); }
    public record Supply(ShipmentEndpoint receiving) implements Route {
        public Supply { Objects.requireNonNull(receiving); }
        public SubjectId home() { return receiving.settlementId(); }
    }
    public record Collect(ShipmentEndpoint pickup) implements Route {
        public Collect { Objects.requireNonNull(pickup); }
        public SubjectId home() { return pickup.settlementId(); }
    }
    public record Relocate(ShipmentEndpoint pickup, ShipmentEndpoint receiving) implements Route {
        public Relocate { if (!pickup.settlementId().equals(receiving.settlementId())) throw new IllegalArgumentException("foreign cargo receiver"); }
        public SubjectId home() { return pickup.settlementId(); }
    }
    public sealed interface Payload permits Material, Equipment { }
    public record Material(String kind, int quantity) implements Payload {
        public Material { Objects.requireNonNull(kind); if (kind.isBlank() || quantity < 1 || quantity > 64) throw new IllegalArgumentException("cargo exceeds one stack"); }
    }
    public record Equipment(CanonicalOwnerId item) implements Payload {
        public Equipment { if (item.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY) throw new IllegalArgumentException("cargo is not an exact item"); }
    }
    public CargoDeliveryNeed {
        Objects.requireNonNull(requester); Objects.requireNonNull(id); Objects.requireNonNull(route); Objects.requireNonNull(payload);
        if (payload instanceof Equipment item && !item.item().world().equals(requester.world())) throw new IllegalArgumentException("foreign exact cargo");
    }
}
