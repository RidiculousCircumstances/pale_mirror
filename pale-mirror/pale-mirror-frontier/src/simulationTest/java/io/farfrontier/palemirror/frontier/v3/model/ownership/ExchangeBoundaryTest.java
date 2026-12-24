package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.simulation.ExchangeBalance;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A captured permission and stationary COLD contacts. This isolates cross-owner
 * accounting from route choice and physical navigation. */
final class ExchangeBoundaryTest {
    private static ExchangeBalance read(TradeJourneyTest.Journey run) {
        return ExchangeBalance.observe(run.offer, run.source, run.destination, run.finance);
    }

    @Test void disconnectedQuotesCannotBorrowAcrossOwners() {
        var run = new TradeJourneyTest.Journey();
        var initial = read(run);
        var buyer = run.buyer;
        var seller = run.seller;
        for (int i = 0; i < 160; i++) {
            run.step(false);
            assertEquals(initial, read(run));
        }
        assertEquals(buyer, run.buyer);
        assertEquals(seller, run.seller);
        assertTrue(run.source.cargo().entries().isEmpty());
        assertTrue(run.destination.cargo().entries().isEmpty());
    }

    private static TradeJourneyTest.Journey rehydrate(TradeJourneyTest.Journey source) {
        var copy = new TradeJourneyTest.Journey();
        copy.tick = source.tick;
        copy.buyer = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(source.buyer));
        copy.seller = TradeOwnerCodec.snapshot(TradeOwnerCodec.snapshot(source.seller));
        copy.source = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(source.source));
        copy.destination = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(source.destination));
        copy.finance = FinanceOwnerCodec.snapshot(FinanceOwnerCodec.snapshot(source.finance));
        copy.authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(source.authority));
        assertEquals(read(source), read(copy));
        return copy;
    }

    @Test void recoveringBeforeAndAfterImportPreservesTheCarrierClaimAndSettlement() {
        var baseline = TradeJourneyTest.Journey.admitted();
        var checked = TradeJourneyTest.Journey.admitted();
        int barriers = 0;
        for (int turn = 0; turn < 160 && baseline.buyer.job().isPresent(); turn++) {
            baseline.step(false);
            checked.step(false);
            var sent = checked.source.cargo().latest(TradeJourneyTest.TRADE);
            if (sent.filter(entry -> entry.phase() == ResourceCargoState.Phase.EXPORTED).isPresent()) {
                checked = rehydrate(checked);
                barriers++;
            }
            assertEquals(baseline.buyer, checked.buyer);
            assertEquals(baseline.source, checked.source);
            assertEquals(baseline.destination, checked.destination);
            assertEquals(baseline.finance, checked.finance);
            assertEquals(baseline.authority, checked.authority);
            assertEquals(baseline.seller, checked.seller);
        }
        assertTrue(barriers >= 2);
        assertTrue(checked.buyer.job().isEmpty());
    }

    @Test void overlappingExportAndImportReceiptsNeverCreateASecondCarriedLot() {
        var run = TradeJourneyTest.Journey.admitted();
        var opening = read(run);
        assertEquals(6, opening.source());
        assertEquals(0, opening.destination());
        var openingStock = run.source;
        var emptyStock = run.destination;
        var initialMoney = run.finance;
        boolean inFlight = false, overlap = false, reserved = false;
        for (int tick = 0; tick < 160 && run.buyer.job().isPresent(); tick++) {
            run.step(false);
            var observed = read(run);
            observed.requireConserved(opening);
            var exported = run.source.cargo().latest(TradeJourneyTest.TRADE);
            var imported = run.destination.cargo().latest(TradeJourneyTest.TRADE);
            if (observed.held().raw() > 0) {
                reserved = true;
                assertEquals(opening.payer(), observed.payer());
                assertEquals(opening.payee(), observed.payee());
            }
            if (observed.detached() > 0) {
                inFlight = true;
                assertEquals(2, observed.detached());
                assertEquals(0, observed.destination());
            }
            if (exported.filter(value -> value.phase() == ResourceCargoState.Phase.EXPORTED).isPresent()
                    && imported.filter(value -> value.phase() == ResourceCargoState.Phase.IMPORTED).isPresent()) {
                overlap = true;
                assertEquals(0, observed.detached());
                assertEquals(2, observed.destination());
            }
        }
        assertTrue(run.buyer.job().isEmpty());
        assertTrue(inFlight && overlap && reserved);
        var end = read(run);
        assertEquals(4, end.source());
        assertEquals(2, end.destination());
        assertEquals(FixedScalar.ZERO, end.held());
        assertEquals(opening.payer().minus(run.offer.agreement().price()), end.payer());
        assertEquals(opening.payee().plus(run.offer.agreement().price()), end.payee());
        assertThrows(IllegalStateException.class, () -> ExchangeBalance.observe(run.offer, openingStock,
                run.destination, run.finance).requireConserved(opening));
        assertThrows(IllegalStateException.class, () -> ExchangeBalance.observe(run.offer, run.source,
                emptyStock, run.finance).requireConserved(opening));
        assertThrows(IllegalArgumentException.class, () -> ExchangeBalance.observe(run.offer, run.destination,
                run.source, initialMoney));
    }

    @Test void aRefusedMoneyHoldLeavesBothIsolatedStocksAndBalancesAtOpening() {
        var run = TradeJourneyTest.Journey.admitted();
        var opening = read(run);
        run.finish(true);
        assertEquals(opening, read(run));
    }
}
