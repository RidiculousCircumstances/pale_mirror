package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.simulation.ExchangeBalance;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A captured permission and stationary COLD contacts. This isolates cross-owner
 * accounting from route choice and physical navigation. */
final class ExchangeBoundaryTest {
    private static ExchangeBalance read(TradeJourneyTest.Journey run) {
        return ExchangeBalance.observe(run.offer, run.source, run.destination, run.finance);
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
