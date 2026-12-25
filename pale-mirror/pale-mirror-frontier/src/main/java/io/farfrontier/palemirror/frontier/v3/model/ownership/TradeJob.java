package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One buyer-owned journey. Custody and money are retained by their own owners;
 * these references describe the exact obligations this process awaits. */
public record TradeJob(TradeAgreement agreement, ResidentAuthorityChange.Acquire admission, ResourceCargoPermit cargo,
        ActorContainerItemOrder take, Optional<ActorContainerItemOrder> place, SurfaceAnchor returnTo, Phase phase,
        Optional<ResidentAuthorityChange> release, boolean cancelled, long sequence, long transition) {
    public enum Phase {
        ADMITTING(1), FUNDING(2), RESERVING(3), TO_SOURCE(4), TAKE(5), EXPORTING(6), IMPORTING(7), ACKNOWLEDGING(8),
        TO_DESTINATION(9), PLACE(10), RECEIPT(11), PAYING(12), CANCELLING(13), REFUNDING(14), CLEARING(15), RELEASING(16), CONSENT(17);
        private final int tag; Phase(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Phase require(int tag) { for (var phase : values()) if (phase.tag == tag) return phase; throw new IllegalArgumentException("unknown trade phase"); }
    }
    public TradeJob {
        Objects.requireNonNull(agreement); Objects.requireNonNull(admission); Objects.requireNonNull(cargo); Objects.requireNonNull(take);
        Objects.requireNonNull(place); Objects.requireNonNull(returnTo); Objects.requireNonNull(phase); Objects.requireNonNull(release);
        if (!(cargo.receipt() instanceof ResourceCargoPermit.Stored) || !(agreement.delivery() instanceof TradeAgreement.Courier)
                || !agreement.buyer().equals(admission.operation().producer()) || admission.activity().kind() != ActorActivityKind.TRADE_TRANSPORT
                || !cargo.delivery().equals(agreement.id()) || !cargo.carrier().request().equals(admission)
                || !cargo.claim().itemKind().equals(agreement.item()) || cargo.claim().quantity() != agreement.quantity()
                || !cargo.source().subject().equals(agreement.seller().subject()) || !cargo.destination().subject().equals(agreement.buyer().subject())
                || !take.actorId().equals(admission.target().subject()) || take.direction() != ActorContainerItemOrder.Direction.TAKE
                || !take.ownerId().equals(admission.activity().owner()) || !take.station().equals(cargo.pickup().station())
                || !take.portion().itemKind().equals(agreement.item()) || take.portion().quantity() != agreement.quantity()
                || !(take.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                || !portion.sourceAccountId().equals(cargo.sourceAccount()) || !portion.destinationAccountId().equals(cargo.cargoAccount())
                || !portion.claimId().equals(Optional.of(cargo.claim().id())) || !portion.lotQuantities().equals(cargo.claim().lotQuantities())
                || sequence < 1 || transition < 1 || release.filter(value -> !value.target().equals(admission.target()) || !value.operation().producer().equals(admission.operation().producer())
                        || !(value instanceof ResidentAuthorityChange.Release released && released.execution().equals(admission.successor())
                            || value instanceof ResidentAuthorityChange.Retire retired && retired.continuation().equals(admission.successor()))).isPresent())
            throw new IllegalArgumentException("trade job changed its retained deal, carrier, cargo or release");
        place.ifPresent(order -> {
            if (!order.actorId().equals(take.actorId()) || !order.ownerId().equals(take.ownerId()) || order.direction() != ActorContainerItemOrder.Direction.PLACE
                    || !order.portion().itemKind().equals(agreement.item()) || order.portion().quantity() != agreement.quantity())
                throw new IllegalArgumentException("trade placement changed its retained cargo");
        });
    }
    public SubjectId actor() { return admission.target().subject(); }
    public SubjectId id() { return admission.activity().owner(); }
    public SurfaceAnchor target() {
        return switch (phase) {
            case TO_SOURCE, TAKE -> cargo.pickup().station();
            case TO_DESTINATION, PLACE, RECEIPT, PAYING -> place.map(ActorContainerItemOrder::station).orElse(cargo.receiving().station());
            case CLEARING, RELEASING, CANCELLING, REFUNDING -> returnTo;
            default -> cargo.pickup().station();
        };
    }
    public io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder movementOrder() {
        return new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(id(), actor(), phase.tag(), transition, List.of(target()),
                TraversalCapability.PEDESTRIAN, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION);
    }
    public TradeJob phase(Phase next) { return copy(admission, cargo, place, next, release, cancelled); }
    public TradeJob cancelling() { return copy(admission, cargo, place, Phase.CANCELLING, release, true); }
    public TradeJob placement(ActorContainerItemOrder order) { return copy(admission, cargo, Optional.of(order), phase, release, cancelled); }
    public TradeJob receiver(ResourceCargoPermit permit, ActorContainerItemOrder order) { return copy(admission, permit, Optional.of(order), Phase.TO_DESTINATION, release, cancelled); }
    public TradeJob releasing(ResidentAuthorityChange value) { return copy(admission, cargo, place, Phase.RELEASING, Optional.of(value), cancelled); }
    public TradeJob resumed(ResidentAuthorityState.Grant value) {
        return copy(value.request(), cargo.withCarrier(value), place, phase == Phase.RELEASING ? Phase.CLEARING : phase, Optional.empty(), cancelled);
    }
    public TradeJob copy(ResidentAuthorityChange.Acquire grant, ResourceCargoPermit permit, Optional<ActorContainerItemOrder> placement,
            Phase stage, Optional<ResidentAuthorityChange> releasing, boolean aborted) {
        return new TradeJob(agreement, grant, permit, take, placement, returnTo, stage, releasing, aborted, sequence, Math.incrementExact(transition));
    }
}
