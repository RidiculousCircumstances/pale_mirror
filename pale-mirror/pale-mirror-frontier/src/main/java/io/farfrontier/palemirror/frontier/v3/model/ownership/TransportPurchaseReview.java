package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** Addressed commercial continuation at a visited supplier. Existing resource
 * commands retain physical effects; this policy never manufactures a receipt. */
public final class TransportPurchaseReview {
    private TransportPurchaseReview() { }
    public record Input(FinanceOwnerState finance, TradeOwnerState seller, Optional<TransportPurchase> offer, boolean preparing,
            Optional<FinanceChange> refusedMoney, Optional<TradeSaleChange> refusedSale, long budget) {
        public Input { Objects.requireNonNull(finance); Objects.requireNonNull(seller); Objects.requireNonNull(offer); Objects.requireNonNull(refusedMoney); Objects.requireNonNull(refusedSale);
            if (budget < 0) throw new IllegalArgumentException("negative road provisions authorization"); }
    }
    public static Optional<TransportOwnerState.Changed> review(TransportOwnerState state, TransportReview.Input physical, Input input) {
        var job = state.job().orElseThrow(); var purchase = job.purchase().orElse(null);
        if (!job.purchasing()) {
            if (job.phase() != TransportJob.Phase.REPLENISHING) return Optional.empty();
            if (input.preparing()) return Optional.empty();
            if (input.offer().isEmpty()) return resume(state, job);
            var offer = input.offer().orElseThrow(); offer.require(job);
            if (offer.phase() != TransportPurchase.Phase.FUNDING || offer.agreement().sequence() != state.revision() + 1
                    || offer.spentBefore() != (purchase == null ? 0 : purchase.spent()) || offer.spentBefore() + offer.agreement().price().raw() > input.budget()
                    || !offer.agreement().seller().equals(input.seller().owner()) || offer.agreement().expiresAt() <= physical.tick()
                    || offer.agreement().price().compareTo(input.finance().ledger().availableToReserve(state.owner().subject())) > 0
                    || !physical.members().get(offer.permit().actor()).authority().permitsActuation(offer.permit().carrier().execution())) return Optional.empty();
            return changed(state, job, offer);
        }
        if (purchase == null || !purchase.agreement().seller().equals(input.seller().owner()) || !input.finance().owner().world().equals(state.owner().world())) return Optional.empty();
        var source = physical.stock(purchase.permit().source()); var destination = physical.stock(purchase.permit().destination());
        var sent = source.cargo().entry(state.owner(), purchase.permit().delivery()); var received = destination.cargo().entry(state.owner(), purchase.permit().delivery());
        var member = physical.members().get(purchase.permit().actor());
        if (!member.authority().alive() && (purchase.phase() == TransportPurchase.Phase.RESERVING || purchase.phase() == TransportPurchase.Phase.TAKE))
            return phase(state, job, purchase, TransportPurchase.Phase.CANCELLING, physical.tick());
        switch (purchase.phase()) {
            case FUNDING -> {
                var hold = purchase.money(input.finance().owner());
                if (input.finance().accepted(hold)) return phase(state, job, purchase, member.authority().alive() ? TransportPurchase.Phase.CONSENT : TransportPurchase.Phase.CANCELLING, physical.tick());
                if (input.refusedMoney().equals(Optional.of(hold))) return phase(state, job, purchase, TransportPurchase.Phase.CANCELLING, physical.tick());
            }
            case CONSENT -> {
                var consent = purchase.sale();
                if (input.seller().accepted(consent)) return phase(state, job, purchase, member.authority().alive() ? TransportPurchase.Phase.RESERVING : TransportPurchase.Phase.CANCELLING, physical.tick());
                if (input.refusedSale().equals(Optional.of(consent)))
                    return phase(state, job, purchase, TransportPurchase.Phase.CANCELLING, physical.tick());
            }
            case RESERVING -> {
                if (sent == null) return stock(state, job, new ResourceCargoChange.Admit(source.owner(), operation(state, OwnerOperationId.Kind.CARGO_ADMIT), purchase.permit(), ResourceCargoChange.Role.SOURCE, primaryReceipts(job)));
                if (received == null) return stock(state, job, new ResourceCargoChange.Admit(destination.owner(), operation(state, OwnerOperationId.Kind.CARGO_ADMIT), purchase.permit(), ResourceCargoChange.Role.DESTINATION, primaryReceipts(job)));
                return phase(state, job, purchase, TransportPurchase.Phase.TAKE, physical.tick());
            }
            case TAKE -> {
                if (physical.inventory().unavailable() && !member.arrived(purchase.take().station()))
                    return phase(state, job, purchase, TransportPurchase.Phase.CANCELLING, physical.tick());
                return TransportReview.borrow(state, job, physical, purchase.take());
            }
            case EXPORTING -> {
                if (sent != null && (sent.phase() == ResourceCargoState.Phase.EXPORTED || sent.phase() == ResourceCargoState.Phase.FINISHED))
                    return phase(state, job, purchase, TransportPurchase.Phase.IMPORTING, physical.tick());
                return stock(state, job, new ResourceCargoChange.Export(source.owner(), operation(state, OwnerOperationId.Kind.CARGO_EXPORT), purchase.permit()));
            }
            case IMPORTING -> {
                if (received != null && received.phase() != ResourceCargoState.Phase.RESERVED) return phase(state, job, purchase, TransportPurchase.Phase.ACKNOWLEDGING, physical.tick());
                if (sent == null || sent.parcel().isEmpty()) return Optional.empty();
                return stock(state, job, new ResourceCargoChange.Import(destination.owner(), operation(state, OwnerOperationId.Kind.CARGO_IMPORT), purchase.permit(), sent.parcel().orElseThrow()));
            }
            case ACKNOWLEDGING -> {
                if (sent != null && sent.phase() == ResourceCargoState.Phase.FINISHED) return phase(state, job, purchase, TransportPurchase.Phase.PAYING, physical.tick());
                return stock(state, job, new ResourceCargoChange.Acknowledge(source.owner(), operation(state, OwnerOperationId.Kind.CARGO_ACKNOWLEDGE), purchase.permit()));
            }
            case PAYING -> {
                var payment = purchase.money(input.finance().owner());
                if (input.finance().accepted(payment)) return phase(state, job, purchase, TransportPurchase.Phase.RECEIVING, physical.tick());
                if (input.refusedMoney().equals(Optional.of(payment))) throw new IllegalStateException("retained provisions invoice lost its own escrow");
            }
            case RECEIVING -> {
                if (received != null && received.terminal()) return phase(state, job, purchase, TransportPurchase.Phase.SALE_RECEIPT, physical.tick());
                if (!member.authority().alive()) return stock(state, job, new ResourceCargoChange.Abandon(destination.owner(), operation(state, OwnerOperationId.Kind.CARGO_ABANDON),
                        purchase.permit(), member.authority().death().orElseThrow()));
                return stock(state, job, new ResourceCargoChange.ReceiveCarried(destination.owner(), operation(state, OwnerOperationId.Kind.CARGO_RECEIVE_CARRIED), purchase.permit()));
            }
            case SALE_RECEIPT -> {
                if (input.seller().accepted(purchase.sale())) return phase(state, job, purchase, TransportPurchase.Phase.RETIRING_PAID, physical.tick());
                if (input.refusedSale().equals(Optional.of(purchase.sale()))) throw new IllegalStateException("paid provisions lost their retained seller consent");
            }
            case CANCELLING -> {
                if (sent != null && (sent.phase() == ResourceCargoState.Phase.EXPORTED || source.resources().accounts().containsKey(purchase.permit().cargoAccount())))
                    return phase(state, job, purchase, TransportPurchase.Phase.EXPORTING, physical.tick());
                if (sent != null && !sent.terminal()) return stock(state, job, new ResourceCargoChange.Cancel(source.owner(), operation(state, OwnerOperationId.Kind.CARGO_CANCEL), purchase.permit(), ResourceCargoChange.Role.SOURCE));
                if (received != null && !received.terminal()) return stock(state, job, new ResourceCargoChange.Cancel(destination.owner(), operation(state, OwnerOperationId.Kind.CARGO_CANCEL),
                        purchase.permit(), ResourceCargoChange.Role.DESTINATION));
                var consent = input.seller().sales().get(state.owner());
                if (consent != null && consent.agreement().equals(purchase.agreement()) && consent.action() == TradeSaleChange.Action.RESERVE) return Optional.empty();
                return phase(state, job, purchase, TransportPurchase.Phase.REFUNDING, physical.tick());
            }
            case REFUNDING -> {
                if (!input.finance().ledger().reservations().containsKey(purchase.agreement().funds().id())) return phase(state, job, purchase, TransportPurchase.Phase.RETIRING_CANCELLED, physical.tick());
                if (input.refusedMoney().equals(Optional.of(purchase.money(input.finance().owner())))) throw new IllegalStateException("cancelled provisions lost their retained escrow");
            }
            case RETIRING_PAID, RETIRING_CANCELLED -> {
                if (sent != null) return stock(state, job, new ResourceCargoChange.Retire(source.owner(), operation(state, OwnerOperationId.Kind.CARGO_RETIRE), sent.permit(), ResourceCargoChange.Role.SOURCE));
                if (received != null) return stock(state, job, new ResourceCargoChange.Retire(destination.owner(), operation(state, OwnerOperationId.Kind.CARGO_RETIRE), received.permit(), ResourceCargoChange.Role.DESTINATION));
                return phase(state, job, purchase, purchase.phase() == TransportPurchase.Phase.RETIRING_PAID ? TransportPurchase.Phase.COMPLETE : TransportPurchase.Phase.CANCELLED, physical.tick());
            }
            default -> { }
        }
        return Optional.empty();
    }
    /** A consumed item cannot have its seller consent cancelled while the
     * source is still finishing custody/title handoff. */
    public static Optional<TradeSaleChange> sellerRequest(TransportPurchase purchase, Input commercial, TransportReview.Input physical) {
        if (purchase.phase() == TransportPurchase.Phase.CONSENT || purchase.phase() == TransportPurchase.Phase.SALE_RECEIPT) return Optional.of(purchase.sale());
        if (purchase.phase() != TransportPurchase.Phase.CANCELLING) return Optional.empty();
        var source = physical.stock(purchase.permit().source()); var destination = physical.stock(purchase.permit().destination());
        var sent = source.cargo().entry(purchase.agreement().buyer(), purchase.permit().delivery());
        var received = destination.cargo().entry(purchase.agreement().buyer(), purchase.permit().delivery());
        if (sent != null && !sent.terminal() || received != null && !received.terminal() || source.resources().accounts().containsKey(purchase.permit().cargoAccount())) return Optional.empty();
        var consent = commercial.seller().sales().get(purchase.agreement().buyer());
        return consent != null && consent.action() == TradeSaleChange.Action.RESERVE && consent.agreement().equals(purchase.agreement()) ? Optional.of(purchase.sale()) : Optional.empty();
    }
    private static Set<ResourceCargoState.Key> primaryReceipts(TransportJob job) {
        return job.cargo().stream().map(ResourceCargoState.Key::of).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private static OwnerOperationId operation(TransportOwnerState state, OwnerOperationId.Kind kind) { return new OwnerOperationId(state.owner(), kind, state.revision() + 1); }
    private static Optional<TransportOwnerState.Changed> stock(TransportOwnerState state, TransportJob job, ResourceStockChange request) { return TransportReview.request(state, job, request); }
    private static Optional<TransportOwnerState.Changed> phase(TransportOwnerState state, TransportJob job, TransportPurchase purchase, TransportPurchase.Phase next, long tick) {
        return changed(state, job, purchase.phase(next, tick));
    }
    private static Optional<TransportOwnerState.Changed> changed(TransportOwnerState state, TransportJob job, TransportPurchase next) {
        return TransportReview.changed(state, job.purchase(Optional.of(next)), Optional.empty());
    }
    public static Optional<TransportOwnerState.Changed> resume(TransportOwnerState state, TransportJob job) {
        return TransportReview.phase(state, job, job.itinerary() == io.farfrontier.palemirror.frontier.v3.model.TransportOrganization.Itinerary.DESTINATION_COLLECTION
                ? TransportJob.Phase.RESERVING : TransportJob.Phase.RETURNING);
    }
}
