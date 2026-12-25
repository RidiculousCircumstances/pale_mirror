package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Selected economic consent and bounded invoice. It promises neither a
 * delivered item nor that a source remains available until stock reserves it. */
public record TradeAgreement(SubjectId id, CanonicalOwnerId buyer, GoodsTradeParty buyingParty,
        CanonicalOwnerId seller, GoodsTradeParty sellingParty, String item, int quantity, FixedScalar unitPrice,
        FixedScalar transportCost, long sequence, long quotedAt, long expiresAt, Delivery delivery) {
    public sealed interface Delivery permits Courier, Group, Provisions { }
    public enum Courier implements Delivery { INSTANCE }
    public record Group(CanonicalOwnerId owner, SubjectId mission, List<SubjectId> parcels, OptionalLong deliveryTicks) implements Delivery {
        public Group(CanonicalOwnerId owner, SubjectId mission, List<SubjectId> parcels) {
            this(owner, mission, parcels, OptionalLong.empty());
        }
        public Group {
            Objects.requireNonNull(owner); Objects.requireNonNull(mission); parcels = List.copyOf(parcels);
            if (deliveryTicks.isPresent() && deliveryTicks.getAsLong() <= 0) throw new IllegalArgumentException("nonpositive delivery duration");
            if (owner.kind() != CanonicalOwnerId.Kind.TRANSPORT || parcels.isEmpty() || parcels.size() > ResourceCargoState.MAX_PARCELS || parcels.stream().distinct().count() != parcels.size())
                throw new IllegalArgumentException("trade group contract lost its explicit dispatcher, mission or parcel manifest");
        }
    }
    public record Provisions(SubjectId mission, SubjectId parcel, SubjectId recipient, ActorItemSlot.Pocket pocket) implements Delivery {
        public Provisions { Objects.requireNonNull(mission); Objects.requireNonNull(parcel); Objects.requireNonNull(recipient); Objects.requireNonNull(pocket); }
    }
    public TradeAgreement(SubjectId id, CanonicalOwnerId buyer, GoodsTradeParty buyingParty, CanonicalOwnerId seller, GoodsTradeParty sellingParty,
            String item, int quantity, FixedScalar unitPrice, FixedScalar transportCost, long sequence, long quotedAt, long expiresAt) {
        this(id, buyer, buyingParty, seller, sellingParty, item, quantity, unitPrice, transportCost, sequence, quotedAt, expiresAt, Courier.INSTANCE);
    }
    public TradeAgreement {
        Objects.requireNonNull(id); Objects.requireNonNull(buyer); Objects.requireNonNull(seller); Objects.requireNonNull(buyingParty); Objects.requireNonNull(sellingParty);
        Objects.requireNonNull(item); Objects.requireNonNull(unitPrice); Objects.requireNonNull(transportCost); Objects.requireNonNull(delivery);
        boolean purchaser = delivery instanceof Provisions ? buyer.kind() == CanonicalOwnerId.Kind.TRANSPORT : buyer.kind() == CanonicalOwnerId.Kind.TRADE;
        if (!purchaser || seller.kind() != CanonicalOwnerId.Kind.TRADE || !buyer.world().equals(seller.world()) || buyer.subject().equals(seller.subject())
                || !buyer.subject().equals(buyingParty.id()) || !seller.subject().equals(sellingParty.id())
                || buyingParty.kind() != EconomicOwnerKind.SETTLEMENT_TREASURY || sellingParty.kind() != EconomicOwnerKind.SETTLEMENT_TREASURY
                || sequence < 1 || quantity < 1 || quantity > (delivery instanceof Group group ? group.parcels().size() * 64 : 64)
                || delivery instanceof Group group && (!group.owner().world().equals(buyer.world()) || !group.owner().subject().equals(buyer.subject()) && !group.owner().subject().equals(seller.subject()))
                || unitPrice.raw() <= 0 || transportCost.raw() < 0 || quotedAt < 0 || expiresAt <= quotedAt)
            throw new IllegalArgumentException("trade agreement lost its complete participant declarations or bounded economical lot");
        unitPrice.multiply(quantity);
    }
    public FixedScalar price() { return unitPrice.multiply(quantity); }
    public FixedScalar landedCost() { return price().plus(transportCost); }
    public FinancialReservation funds() {
        return new FinancialReservation(new SubjectId("reservation:" + id.value().replace(':', '-')), buyingParty.id(), sellingParty.id(), id, price());
    }
}
