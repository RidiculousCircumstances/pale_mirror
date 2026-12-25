package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Public asks available to a known buyer. Expiry/current stock remain caller checks. */
final class GoodsSaleQuotes {
    private static final ImmutableGroupView<SubjectId, GoodsTradeOrder, GoodsTradeParty> SALES = new ImmutableGroupView<>();
    static List<GoodsTradeOrder> forBuyer(GoodsTradeState trade, GoodsTradeParty buyer) {
        var participant = trade.participants().participants().get(buyer.id());
        if (participant == null || !participant.party().equals(buyer)) throw new IllegalArgumentException("quote reader lacks its exact buyer");
        var result = new ArrayList<GoodsTradeOrder>();
        for (var known : participant.known()) {
            if (known.party().id().equals(buyer.id())) continue;
            var seller = trade.participants().participants().get(known.party().id());
            if (seller == null || !GoodsBuyerDemand.mutuallyKnown(seller, participant)) continue;
            result.addAll(SALES.unorderedRows(GoodsSaleQuotes.class, trade.orders(), order ->
                    order.side() == GoodsTradeOrder.Side.SELL ? Set.of(order.party()) : Set.of(), seller.party()));
        }
        return result.stream().sorted(Comparator.comparing(GoodsTradeOrder::unitPriceLimit).thenComparing(GoodsTradeOrder::id)).toList();
    }
    private GoodsSaleQuotes() { }
}
