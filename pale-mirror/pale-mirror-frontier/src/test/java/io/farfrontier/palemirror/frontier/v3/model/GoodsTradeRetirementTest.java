package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.GoodsParticipantProcess;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class GoodsTradeRetirementTest {
    @Test void terminalFillRetiresBeforeItsSharedUnexpiredOfferWithoutReopeningFilledQuantity() {
        var state = GoodsTradeTest.initial(); var sell = GoodsTradeTest.sellOrder();
        var shared = new GoodsTradeOrder(sell.id(), sell.party(), sell.side(), sell.containerId(), sell.itemKind(),
                90, 0, sell.unitPriceLimit(), sell.expiresAtTick());
        state = GoodsTradeTest.factForFamily(state, shared.party().id(), new GoodsTradeOrderPlaced(shared), 0, "goods-trade");
        var buy = GoodsTradeTest.buyOrder();
        state = GoodsTradeTest.factForFamily(state, buy.party().id(), new GoodsTradeOrderPlaced(buy), 0, "goods-trade");
        var reservation = GoodsTradeTest.reservation();
        state = GoodsTradeTest.factForFamily(state, shared.party().id(), reservation, 0, "goods-trade");
        var contract = reservation.contract(); var claim = contract.outstandingClaims().keySet().iterator().next();
        var live = state;
        var retirement = new GoodsTradeRetired(java.util.Set.of(), java.util.Set.of(contract.id()));
        assertThrows(IllegalArgumentException.class, () -> GoodsTradeTest.factForFamily(live, GoodsTradeMarketIdentity.OWNER,
                retirement, 1, "goods-trade"));
        state = GoodsTradeTest.factForFamily(state, shared.party().id(), new GoodsTradeCancelled(new GoodsTradeDisposition(
                new SubjectId("receipt:closed-shared-fill"), contract.id(), contract.revision(), claim, contract.quantity(),
                GoodsTradeDisposition.Reason.CANCELLED_BEFORE_LOADING)), 1, "goods-trade");
        var before = state;
        assertTrue(GoodsTradeRetention.collect(before, 2).orElseThrow().contractIds().contains(contract.id()));
        var after = GoodsTradeTest.factForFamily(state, GoodsTradeMarketIdentity.OWNER, retirement, 2, "goods-trade");
        assertFalse(GoodsTradeRetention.collect(after, 2).map(value -> value.contractIds().contains(contract.id())).orElse(false));
        assertTrue(GoodsTradeRetention.collect(before, 2).orElseThrow().contractIds().contains(contract.id()),
                "revisiting a retained branch must use its current commercial obligations");
        assertDoesNotThrow(() -> FrontierWorldStateTransitionValidator.INSTANCE.validateTransition(before, after));
        assertEquals(before.inventory(), after.inventory());
        var offer = after.companies().goodsTrade().orders().get(shared.id());
        assertEquals(60, offer.retiredCommittedQuantity()); assertEquals(30, offer.availableQuantity());
        assertEquals(90, offer.commit(30).committedQuantity());
        assertThrows(IllegalArgumentException.class, () -> offer.commit(31));
        assertTrue(after.companies().goodsTrade().contracts().isEmpty());
        var codec = new FrontierWorldStateCodec(); assertEquals(after, codec.decode(codec.encode(after)));
    }

}
