package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import java.util.*;

/** Read-only quoted demand for price discovery, not shipment feasibility or spending authority. */
final class GoodsMarketDemand {
    static Map<String, FixedScalar> fundedBids(FrontierWorldState state, GoodsParticipant seller, long now) {
        var trade = state.companies().goodsTrade();
        var known = new HashSet<GoodsTradeParty>(); seller.known().forEach(peer -> known.add(peer.party()));
        var result = new TreeMap<String, FixedScalar>();
        for (var order : trade.orders().values()) {
            if (order.side() != GoodsTradeOrder.Side.BUY || !order.counterparty().equals(seller.party())
                    || !known.contains(order.party()) || order.expiresAtTick() <= now || order.availableQuantity() == 0) continue;
            var buyer = trade.participants().participants().get(order.party().id());
            if (buyer == null || !buyer.party().equals(order.party())
                    || buyer.known().stream().noneMatch(peer -> peer.party().equals(seller.party()))
                    || !GoodsParticipantStorage.eligible(state, buyer, order.containerId(), order.itemKind())) continue;
            long limit = Math.min(order.unitPriceLimit().raw(), state.inventory().economics().availableToReserve(order.party().id()).raw());
            if (limit > 0) result.merge(order.itemKind(), new FixedScalar(limit), (a, b) -> a.compareTo(b) >= 0 ? a : b);
        }
        // Alternative warehouses/peers are not additive cash or demand. One highest
        // bid prevents a poorer buyer from overriding an already compatible quote.
        return Map.copyOf(result);
    }
    private GoodsMarketDemand() { }
}
