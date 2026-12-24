package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.simulation.ExchangeBalance;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A captured agreement tested with both isolated accounting and physical COLD travel. */
final class ExchangeBoundaryTest {
    private static ExchangeBalance read(TradeJourneyTest.Journey run) {
        return ExchangeBalance.observe(run.offer, run.source, run.destination, run.finance);
    }

    @Test void coldTransferWaitsForTheBodyAtBothDeclaredPorts() {
        var carrier = FrontierWorldState.initial(TradeJourneyTest.BOOT);
        var centre = new SurfaceAnchor(TradeJourneyTest.BOOT.settlements().getFirst().anchor());
        var from = centre.offset(8, 0, 3);
        var to = centre.offset(13, 0, 3);
        var run = new TradeJourneyTest.Journey(from, to);
        run.buyer = run.buyer.working(Optional.of(run.offer), Optional.empty(), Optional.empty(), Optional.empty());
        var ledger = read(run);
        var actor = TradeJourneyTest.BODY;
        var body = new ActorBodyOwnerState(new ActorBodyState(actor, ActorLocation.standingOn(centre, ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var nav = KnownPedestrianRouteKnowledge.forPublicJourney(carrier, TradeJourneyTest.BUYER, List.of())
                .forProfile(UnitNavigationProfile.VILLAGER);
        var legs = new ArrayList<TradeJob.Phase>();
        for (int turns = 0; turns < 160 && run.buyer.job().isPresent(); turns++) {
            var job = run.buyer.job().orElseThrow();
            var start = body.body().location().supportingSurface();
            if (!start.equals(job.target()) && Set.of(TradeJob.Phase.TO_SOURCE,
                    TradeJob.Phase.TO_DESTINATION, TradeJob.Phase.CLEARING).contains(job.phase())) {
                var balance = read(run);
                if (job.phase() == TradeJob.Phase.TO_DESTINATION) {
                    assertEquals(4, balance.source());
                    var inHand = run.destination.resources().accounts().get(job.cargo().cargoAccount());
                    assertEquals(job.cargo().carriedCustody(), inHand.custody());
                    assertEquals(2, inHand.lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
                    assertEquals(0, run.destination.resources().unclaimedQuantity(job.cargo().cargoAccount(),
                            TradeJourneyTest.BUYER, job.agreement().item()));
                    assertEquals(0, balance.detached());
                }
                var grant = run.authority.current().orElseThrow();
                assertTrue(run.authority.permitsActuation(grant.execution()));
                var steps = nav.localPlaceBetween(TradeJourneyTest.BUYER, start, job.target());
                var speed = ResidentWalkingPace.read(TradeJourneyTest.BOOT.ruleset(), TradeJourneyTest.PERSON, LocomotionMode.WALK);
                long stride = Math.max(1L, (long) Math.ceil(1.0 / speed.blocksPerTick()));
                var clock = new TimedKnownRoute(job.movementOrder(), steps, run.tick, stride, grant.execution().generation());
                var empty = new ActorBodyTravel.Vacancy(actor, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
                var trip = new ActorBodyTravel(grant, clock, empty);
                var bounds = TradeJourneyTest.BOOT.bounds();
                body = body.apply(new ActorBodyOwnerEvent(actor, new UUID(7, body.sequence() + 1), body.sequence(),
                        new ActorBodyOwnerEvent.TravelStarted(trip)), bounds);
                legs.add(job.phase());
                var retained = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(body));
                assertTrue(clock.arrivalTick() > run.tick + 1);
                run.tick = clock.arrivalTick() - 1;
                run.step(false, Optional.of(retained));
                assertEquals(balance, read(run));
                assertEquals(job.phase(), run.buyer.job().orElseThrow().phase());
                var arrival = new ActorBodyOwnerEvent(actor, new UUID(7, retained.sequence() + 1), retained.sequence(),
                        new ActorBodyOwnerEvent.TravelCheckpointed(trip, run.tick, clock.indexAt(run.tick)));
                body = retained.apply(arrival, bounds);
                assertSame(body, body.apply(arrival, bounds));
                assertEquals(job.target(), body.body().location().supportingSurface());
            }
            run.step(false, Optional.of(body));
            read(run).requireConserved(ledger);
        }
        assertEquals(List.of(TradeJob.Phase.TO_SOURCE, TradeJob.Phase.TO_DESTINATION, TradeJob.Phase.CLEARING), legs);
        assertTrue(run.buyer.job().isEmpty());
        assertEquals(4, read(run).source());
        assertEquals(2, read(run).destination());
        assertEquals(0, read(run).detached());
        assertEquals(FixedScalar.ZERO, read(run).held());
        assertTrue(run.authority.current().isEmpty());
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
