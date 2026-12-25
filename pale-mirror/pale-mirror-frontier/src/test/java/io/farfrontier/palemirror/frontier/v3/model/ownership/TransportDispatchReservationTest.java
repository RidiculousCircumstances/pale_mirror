package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

class TransportDispatchReservationTest {
    @Test void fundedTripReservesActualGoodsBeforeDepartureAndCancellationReturnsThemWithoutLoss() {
        var f = new Fixture(); var permit = f.offer.cargo().getFirst(); var lot = permit.claim().lotQuantities().keySet().iterator().next();
        var ledger = new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, OTHER, "minecraft:wheat", 64, "harvest", List.of())), Map.of(),
                Map.of(permit.sourceAccount(), new CustodyAccount(permit.sourceAccount(), permit.pickup().custody(), Map.of(lot, 64), Map.of())), Map.of());
        var basis = f.input(Map.of(GUIDE, END, PACK, END), Optional.empty());
        var stocks = new HashMap<>(basis.stocks());
        stocks.put(permit.source(), ResourceStockState.fresh(permit.source(), ledger, basis.stocks().get(permit.source()).controllers(),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(permit.source(), permit.pickup().containerId())))));
        var state = f.state.working(f.offer.phase(TransportJob.Phase.PROVISIONING), Optional.empty());
        for (int i = 0; i < 8 && state.job().orElseThrow().phase() != TransportJob.Phase.ASSEMBLING; i++) {
            state = advance(state, basis, stocks);
        }
        assertEquals(TransportJob.Phase.ASSEMBLING, state.job().orElseThrow().phase());
        var source = stocks.get(permit.source());
        assertNotNull(source.resources().claims().get(permit.claim().id()));
        assertEquals(0, source.resources().unclaimedQuantity(permit.sourceAccount(), OTHER, "minecraft:wheat"));
        assertEquals(64, source.resources().totalQuantity(OTHER, "minecraft:wheat"));
        assertTrue(state.job().orElseThrow().group().journey().isEmpty(), "stock must be secured while crew is still at home");
        state = state.working(state.job().orElseThrow().phase(TransportJob.Phase.CANCELLING), Optional.empty());
        for (int i = 0; i < 8 && !stocks.get(permit.destination()).cargo().entry(OWNER, permit.delivery()).terminal(); i++) state = advance(state, basis, stocks);
        assertFalse(stocks.get(permit.source()).resources().claims().containsKey(permit.claim().id()));
        assertEquals(ResourceCargoState.Phase.CANCELLED, stocks.get(permit.destination()).cargo().entry(OWNER, permit.delivery()).phase());
        assertEquals(64, stocks.get(permit.source()).resources().unclaimedQuantity(permit.sourceAccount(), OTHER, "minecraft:wheat"));
    }
    @Test void unavailableMerchandiseCancelsAtHomeInsteadOfStartingTheDistantJourney() {
        var f = new Fixture(); var basis = f.input(Map.of(GUIDE, END, PACK, END), Optional.empty());
        var before = f.state.working(f.offer.phase(TransportJob.Phase.PROVISIONING), Optional.empty());
        var reserving = TransportReview.review(before, basis).orElseThrow().apply(before);
        var refused = reserving.resource().orElseThrow();
        assertInstanceOf(ResourceCargoChange.Admit.class, refused);
        var input = new TransportReview.Input(basis.members(), basis.stocks(), Optional.empty(), basis.inventory(), Optional.of(refused), 100);
        var cancelled = TransportReview.review(reserving, input).orElseThrow().apply(reserving);
        assertEquals(TransportJob.Phase.CANCELLING, cancelled.job().orElseThrow().phase());
        assertTrue(cancelled.job().orElseThrow().group().journey().isEmpty());
    }
    private static TransportOwnerState advance(TransportOwnerState state, TransportReview.Input basis, Map<CanonicalOwnerId, ResourceStockState> stocks) {
        var input = new TransportReview.Input(basis.members(), stocks, Optional.empty(), basis.inventory(), Optional.empty(), 100);
        var before = state;
        state = TransportReview.review(state, input).map(change -> TransportOwnerCodec.event(TransportOwnerCodec.event(change)).apply(before)).orElse(state);
        if (state.resource().isPresent()) {
            var request = state.resource().orElseThrow(); var stock = stocks.get(request.target());
            stocks.put(request.target(), ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(request))));
        }
        return TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(state));
    }
}
