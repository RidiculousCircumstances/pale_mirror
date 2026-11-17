package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Selected economic consent and bounded invoice. It promises neither a
 * delivered item nor that a source remains available until stock reserves it. */
public record TradeAgreement(SubjectId id, CanonicalOwnerId buyer, GoodsTradeParty buyingParty,
        CanonicalOwnerId seller, GoodsTradeParty sellingParty, String item, int quantity, FixedScalar unitPrice,
        FixedScalar transportCost, long sequence, long quotedAt, long expiresAt) {
    public TradeAgreement {
        Objects.requireNonNull(id); Objects.requireNonNull(buyer); Objects.requireNonNull(seller); Objects.requireNonNull(buyingParty); Objects.requireNonNull(sellingParty);
        Objects.requireNonNull(item); Objects.requireNonNull(unitPrice); Objects.requireNonNull(transportCost);
        if (buyer.kind() != CanonicalOwnerId.Kind.TRADE || seller.kind() != CanonicalOwnerId.Kind.TRADE || !buyer.world().equals(seller.world()) || buyer.equals(seller)
                || !buyer.subject().equals(buyingParty.id()) || !seller.subject().equals(sellingParty.id())
                || buyingParty.kind() != EconomicOwnerKind.SETTLEMENT_TREASURY || sellingParty.kind() != EconomicOwnerKind.SETTLEMENT_TREASURY
                || sequence < 1 || quantity < 1 || quantity > 64 || unitPrice.raw() <= 0 || transportCost.raw() < 0 || quotedAt < 0 || expiresAt <= quotedAt)
            throw new IllegalArgumentException("trade agreement lost its complete participant declarations or bounded economical lot");
        unitPrice.multiply(quantity);
    }
    public FixedScalar price() { return unitPrice.multiply(quantity); }
    public FixedScalar landedCost() { return price().plus(transportCost); }
    public FinancialReservation funds() {
        return new FinancialReservation(new SubjectId("reservation:" + id.value().replace(':', '-')), buyingParty.id(), sellingParty.id(), id, price());
    }
}
