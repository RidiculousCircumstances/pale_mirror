package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Installed machine authority. Worker grants are relationships, not copied
 * resident state; quantities remain exclusively in the declared stock owner. */
public record ProductionStationOwnerState(CanonicalOwnerId owner, SubjectId home, ProductionStationSpec station, long revision,
        ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker, Optional<Effect> pending, long nextReviewTick) {
    public record Effect(UUID intent, StationStockUse use, Optional<StationStockCold> cold, Optional<StationStockNative> hot, boolean adopted) {
        public Effect {
            Objects.requireNonNull(intent); Objects.requireNonNull(use); Objects.requireNonNull(cold); Objects.requireNonNull(hot);
            if (cold.isPresent() == hot.isPresent() || cold.filter(value -> !value.use().equals(use)).isPresent() || hot.filter(value -> !value.use().equals(use)).isPresent())
                throw new IllegalArgumentException("station effect lost its exact material consequence or representation");
        }
        public Effect acknowledged() { return new Effect(intent, use, cold, hot, true); }
    }
    public record Changed(long expectedRevision, ProductionStations.Machine machine, Optional<ResidentAuthorityState.Grant> worker, Optional<Effect> pending, long nextReviewTick) {
        public ProductionStationOwnerState apply(ProductionStationOwnerState state) {
            if (expectedRevision != state.revision()) throw new IllegalArgumentException("stale station transition");
            return new ProductionStationOwnerState(state.owner(), state.home(), state.station(), Math.incrementExact(state.revision()), machine, worker, pending, nextReviewTick);
        }
    }
    public ProductionStationOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(home); Objects.requireNonNull(station); Objects.requireNonNull(machine); Objects.requireNonNull(worker); Objects.requireNonNull(pending);
        if (owner.kind() != CanonicalOwnerId.Kind.PRODUCTION_STATION || !owner.subject().equals(station.id()) || !machine.stationId().equals(station.id()) || revision < 0 || nextReviewTick < 0
                || !(machine.outputAuthority() instanceof ProductionOutputAuthority.Independent independent) || !independent.producer().equals(owner)
                || machine.operation().isPresent() != worker.isPresent()) throw new IllegalArgumentException("station state has a foreign machine, producer or worker relationship");
        worker.ifPresent(value -> {
            if (value.execution().activityKind() != ActorActivityKind.PRODUCTION || value.controller().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                    || !value.controller().world().equals(owner.world()) || !value.controller().subject().equals(home)
                    || !machine.operation().orElseThrow().orderId().equals(value.execution().activityOwnerId()))
                throw new IllegalArgumentException("station attendance belongs to another production job or household");
        });
        pending.ifPresent(value -> {
            if (!value.use().producer().equals(owner) || !value.use().station().equals(station) || machine.operation().isEmpty())
                throw new IllegalArgumentException("station continuation has a foreign material producer");
        });
    }
    public static ProductionStationOwnerState fresh(WorldRegistration registration, SubjectId home, ProductionStationSpec station) {
        var owner = new CanonicalOwnerId(registration.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.id());
        return new ProductionStationOwnerState(owner, home, station, 0, ProductionStations.Machine.installed(station.id())
                .assignOutput(new ProductionOutputAuthority.Independent(registration, owner)), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
    }
    public Changed started(ProductionOperation operation, ResidentAuthorityState.Grant grant, long tick) {
        if (pending.isPresent() || machine.operation().isPresent()) throw new IllegalArgumentException("station already has retained work");
        return new Changed(revision, machine.start(operation), Optional.of(grant), Optional.empty(), tick);
    }
    public boolean adopted(UUID intent, StationStockUse use) {
        return pending.filter(value -> value.intent().equals(intent) && value.use().equals(use) && value.adopted()).isPresent()
                && (!(use instanceof StationStockUse.Manufacture) || machine.outputAdmission().filter(ProductionOutputAdmission::acknowledged).isPresent());
    }
}
