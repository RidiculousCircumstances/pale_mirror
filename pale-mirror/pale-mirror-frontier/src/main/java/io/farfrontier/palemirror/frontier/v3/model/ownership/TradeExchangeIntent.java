package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import java.util.*;

/** Retained commercial goal, not cash, inventory or a future transport permit.
 * Quotations may change while the exact admitted sale keeps its continuation. */
public record TradeExchangeIntent(SubjectId saleBuyer, String saleItem, int saleQuantity,
        SubjectId purchaseSeller, String purchaseItem, int purchaseQuantity, long proposedAt, long reviewBy,
        long expectedPayment, long expectedArrival, Optional<SubjectId> sale, boolean settled,
        Optional<SubjectId> purchase, int received, int purchaseReceived) {
    public TradeExchangeIntent {
        Objects.requireNonNull(saleBuyer); Objects.requireNonNull(purchaseSeller); Objects.requireNonNull(sale); Objects.requireNonNull(purchase);
        if (saleItem.isBlank() || purchaseItem.isBlank() || saleItem.equals(purchaseItem) || saleQuantity < 1 || purchaseQuantity < 1
                || proposedAt < 0 || expectedPayment < proposedAt || expectedArrival <= expectedPayment || reviewBy < expectedArrival
                || received < 0 || received > purchaseQuantity || purchaseReceived < 0 || purchaseReceived > 4096
                || settled && sale.isEmpty() || purchase.isPresent() && !settled)
            throw new IllegalArgumentException("invalid retained exchange goal");
    }
    public static TradeExchangeIntent planned(EconomicExchangePlanning.Cycle cycle, long now, long horizon) {
        var lane = cycle.sale().order().lane();
        return new TradeExchangeIntent(lane.buyer(), lane.item(), cycle.sale().quantity(), cycle.purchase().seller(), cycle.purchase().item(),
                cycle.quantity(), now, Math.max(now + horizon, cycle.arrivalTick()), cycle.sale().receiptTick().orElseThrow(), cycle.arrivalTick(),
                Optional.empty(), false, Optional.empty(), 0, 0);
    }
    public boolean awaitingSale() { return !settled; }
    public boolean complete() { return received == purchaseQuantity; }
    public Optional<TradeExchangeIntent> sale(TradeSaleChange change) {
        var agreement = change.agreement();
        if (!agreement.buyer().subject().equals(saleBuyer) || !agreement.item().equals(saleItem)
                || agreement.quotedAt() < proposedAt || agreement.quantity() > saleQuantity
                || sale.filter(id -> !id.equals(agreement.id())).isPresent()) return Optional.of(this);
        return switch (change.action()) {
            case RESERVE -> Optional.of(copy(Optional.of(agreement.id()), false, purchase, received, purchaseReceived));
            case COMPLETE -> sale.filter(agreement.id()::equals).isEmpty() ? Optional.of(this)
                    : Optional.of(copy(sale, true, purchase, received, purchaseReceived));
            case CANCEL -> sale.filter(agreement.id()::equals).isEmpty() ? Optional.of(this) : Optional.empty();
        };
    }
    public TradeExchangeIntent purchasing(TradeAgreement agreement) {
        if (!settled || !agreement.item().equals(purchaseItem)) return this;
        return copy(sale, true, Optional.of(agreement.id()), received, 0);
    }
    /** FINISHED destination receipts only. Lost cargo may be payable but never feeds a resident. */
    public TradeExchangeIntent delivered(TradeAgreement agreement, int actual) {
        if (purchase.filter(agreement.id()::equals).isEmpty()) return this;
        if (actual < purchaseReceived || actual > agreement.quantity()) throw new IllegalArgumentException("invalid exchange delivery");
        int total = Math.min(purchaseQuantity, Math.addExact(received, actual - purchaseReceived));
        return copy(sale, settled, purchase, total, actual);
    }
    public TradeExchangeIntent releasedPurchase() { return complete() ? this : copy(sale, settled, Optional.empty(), received, 0); }
    private TradeExchangeIntent copy(Optional<SubjectId> nextSale, boolean paid, Optional<SubjectId> nextPurchase, int total, int delivered) {
        return new TradeExchangeIntent(saleBuyer, saleItem, saleQuantity, purchaseSeller, purchaseItem, purchaseQuantity, proposedAt, reviewBy,
                expectedPayment, expectedArrival, nextSale, paid, nextPurchase, total, delivered);
    }
}
