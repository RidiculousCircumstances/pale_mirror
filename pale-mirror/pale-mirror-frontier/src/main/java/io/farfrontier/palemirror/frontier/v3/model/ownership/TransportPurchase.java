package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One bounded stop purchase. Finance and stock own the actual money/items;
 * the transport consumer retains consent, continuation and spent permission. */
public record TransportPurchase(TradeAgreement agreement, ResourceCargoPermit permit, ActorContainerItemOrder take, Phase phase, long spentBefore, long reviewedAt) {
    public enum Phase {
        FUNDING(1), CONSENT(2), RESERVING(3), TAKE(4), EXPORTING(5), IMPORTING(6), ACKNOWLEDGING(7), PAYING(8), RECEIVING(9), SALE_RECEIPT(10),
        COMPLETE(11), CANCELLING(12), REFUNDING(13), CANCELLED(14), RETIRING_PAID(15), RETIRING_CANCELLED(16);
        private final int tag; Phase(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Phase require(int tag) { for (var value : values()) if (value.tag == tag) return value; throw new IllegalArgumentException("unknown transport purchase phase"); }
    }
    public TransportPurchase {
        Objects.requireNonNull(agreement); Objects.requireNonNull(permit); Objects.requireNonNull(take); Objects.requireNonNull(phase);
        if (!(agreement.delivery() instanceof TradeAgreement.Provisions provisions) || !(permit.receipt() instanceof ResourceCargoPermit.Carried receipt)
                || !agreement.buyer().equals(permit.carrier().controller()) || !agreement.seller().subject().equals(permit.source().subject())
                || !agreement.buyer().subject().equals(permit.destination().subject()) || !provisions.parcel().equals(permit.delivery())
                || !provisions.mission().equals(permit.carrier().execution().activityOwnerId()) || !provisions.recipient().equals(permit.actor()) || !provisions.pocket().equals(receipt.pocket())
                || !agreement.item().equals(permit.claim().itemKind()) || agreement.quantity() != permit.claim().quantity()
                || take.direction() != ActorContainerItemOrder.Direction.TAKE || !take.ownerId().equals(provisions.mission()) || !take.actorId().equals(permit.actor())
                || !take.station().equals(permit.pickup().station()) || !take.containerEndpoint().containerId().equals(permit.pickup().containerId()) || !take.actorSlot().equals(receipt.pocket())
                || !take.portion().equals(new ActorContainerItemOrder.Portion.Fungible(permit.sourceAccount(), permit.pickup().custody(), permit.cargoAccount(), permit.carriedCustody(),
                    Optional.of(permit.claim().id()), agreement.item(), permit.claim().lotQuantities())) || spentBefore < 0 || reviewedAt < 0)
            throw new IllegalArgumentException("transport purchase lost its actual payer, mission, recipient or exact food allocation");
        Math.addExact(spentBefore, agreement.price().raw());
    }
    public void require(TransportJob job) {
        require(job.id(), job.controller(), job.provisions());
    }
    void require(io.farfrontier.palemirror.frontier.v3.api.SubjectId mission, CanonicalOwnerId controller,
            io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning.Plan provisions) {
        if (!agreement.buyer().equals(controller) || !permit.carrier().execution().activityOwnerId().equals(mission)
                || !provisions.members().containsKey(permit.actor()) || !agreement.item().equals(provisions.foodKind()))
            throw new IllegalArgumentException("road purchase belongs to another mission or human provisions policy");
    }
    public boolean active() { return phase != Phase.COMPLETE && phase != Phase.CANCELLED; }
    public long spent() { return Math.addExact(spentBefore, phase == Phase.RECEIVING || phase == Phase.SALE_RECEIPT || phase == Phase.RETIRING_PAID || phase == Phase.COMPLETE ? agreement.price().raw() : 0); }
    public TransportPurchase phase(Phase next, long tick) { return new TransportPurchase(agreement, permit, take, next, spentBefore, tick); }
    public TransportPurchase resumed(ResidentAuthorityState.Grant grant) { return new TransportPurchase(agreement, permit.withCarrier(grant), take, phase, spentBefore, reviewedAt); }
    public FinanceChange money(CanonicalOwnerId finance) {
        return switch (phase) {
            case FUNDING -> new FinanceChange.Hold(finance, operation(OwnerOperationId.Kind.FINANCE_HOLD), agreement.funds());
            case PAYING -> new FinanceChange.Settle(finance, operation(OwnerOperationId.Kind.FINANCE_SETTLE), agreement.funds());
            case REFUNDING -> new FinanceChange.Cancel(finance, operation(OwnerOperationId.Kind.FINANCE_CANCEL), agreement.funds());
            default -> throw new IllegalStateException("purchase is not awaiting money");
        };
    }
    public TradeSaleChange sale() {
        return new TradeSaleChange(agreement, switch (phase) {
            case CONSENT -> TradeSaleChange.Action.RESERVE; case SALE_RECEIPT -> TradeSaleChange.Action.COMPLETE;
            case CANCELLING -> TradeSaleChange.Action.CANCEL; default -> throw new IllegalStateException("purchase is not awaiting seller consent");
        }, reviewedAt);
    }
    private OwnerOperationId operation(OwnerOperationId.Kind kind) { return new OwnerOperationId(agreement.buyer(), kind, agreement.sequence()); }
}
