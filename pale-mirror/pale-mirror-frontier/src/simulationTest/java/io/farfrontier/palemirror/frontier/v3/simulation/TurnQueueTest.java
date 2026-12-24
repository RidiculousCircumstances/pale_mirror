package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TurnQueueTest {
    @Test void sameTimeTransportHonoursLanesAndRetainsLateReplies() {
        var log = new ArrayList<String>();
        var q = new TurnQueue(10, 8);
        q.post(10, TurnQueue.Lane.REVIEW, "second", () -> log.add("review"));
        q.post(10, TurnQueue.Lane.PUBLISH, "first", () -> {
            log.add("publish");
            q.post(10, TurnQueue.Lane.RECEIPT, "first", () -> {
                log.add("receipt");
                q.post(10, TurnQueue.Lane.PUBLISH, "first", () -> log.add("next publication"));
            });
        });
        q.post(11, TurnQueue.Lane.REVIEW, "first", () -> log.add("tomorrow"));
        assertEquals(4, q.closeTurn(10, 4));
        assertEquals(List.of("publish", "receipt", "review", "next publication"), log);
        assertEquals(11, q.due());
        assertThrows(IllegalArgumentException.class, () -> q.post(9, TurnQueue.Lane.INPUT, "late", () -> {}));
        assertEquals(1, q.closeTurn(11, 1));
    }

    @Test void aFutureReceiptLimitsTheEmptyIntervalEvenWhenTheHeadIsLateInTheLaneOrder() {
        var q = new TurnQueue(0, 1);
        q.post(3000, TurnQueue.Lane.RECEIPT, "storage", () -> {});
        assertThrows(IllegalArgumentException.class, () -> q.skipEmptyUntil(3001));
        assertEquals(0, q.frontier().committed());
        q.skipEmptyUntil(3000);
        assertEquals(1, q.closeTurn(3000, 1));
        assertEquals(3001, q.frontier().committed());
    }

    @Test void noProgressBudgetStopsAtTheUnconsumedHead() {
        var q = new TurnQueue(2, 2);
        q.post(2, TurnQueue.Lane.REVIEW, "extraction", () -> {});
        q.post(2, TurnQueue.Lane.REVIEW, "transfer", () -> {});
        assertThrows(TurnQueue.Limit.class, () -> q.closeTurn(2, 1));
        assertEquals(1, q.size());
        assertEquals(2, q.due());
    }

    @Test void committedAndPublishedRevisionsHaveSeparateRecoveryBoundaries() {
        var world = new WorldId("test:offline-owner");
        var home = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, new SubjectId("home:one"));
        var actor = new SubjectId("resident:one");
        var life = FrontierRulesets.production().residentLife();
        var genesis = SettlementActivityState.fresh(home, List.of(actor), life);
        var mailbox = new OwnerMailbox<SettlementActivityState, SettlementActivityState.Changed>(
                genesis, SettlementActivityState::revision, (before, change) -> change.apply(before));
        var key = new OwnerMailbox.Key(home, 1);
        var before = genesis.people().get(actor);
        long deadline = before.nutrition().nextThresholdTick(life, 1000);
        var changed = new SettlementActivityState.Changed(genesis.revision(), actor, new SettlementActivityState.Person(
                before.nutrition().accrueThrough(deadline, life, 1000), before.starvation(), before.meal(), before.mealsConsumed(),
                before.production()), genesis.stock());
        var row = mailbox.decide(key, 0, state -> Optional.of(changed));
        assertEquals(0, mailbox.view().revision());
        assertThrows(IllegalStateException.class, () -> mailbox.acknowledge(row));
        assertEquals(row, mailbox.decide(key, 0, state -> fail("persisted twice")));
        mailbox.publish(row);
        assertEquals(1, mailbox.view().revision());
        mailbox.publish(row);
        mailbox.acknowledge(row);
        mailbox.acknowledge(row);
        var stale = mailbox.decide(new OwnerMailbox.Key(home, 2), 0, state -> fail("stale capture"));
        assertEquals(OwnerMailbox.Outcome.STALE, stale.outcome());
        mailbox.publish(stale);
        mailbox.acknowledge(stale);
        assertEquals(OwnerMailbox.Outcome.ALREADY_RECEIVED, mailbox.decide(key, 0, state -> fail("late duplicate")).outcome());
        assertEquals(1, mailbox.view().revision());
    }

    @Test void aLostOrLateDeliveryFailsAtTheBodyDeadlineEvenWithAnotherResidentReady() {
        var map = new WorkshopMap(0, false);
        var owner = new WorkshopReview(map);
        var request = owner.propose();
        owner.publish(request);
        owner.acknowledge(request);
        var stock = owner.stock();
        owner.acknowledge(request);
        assertSame(stock, owner.stock());
        owner.staff();
        try (var shift = new QuarryShift(map, owner)) {
            assertTrue(shift.offer());
            shift.admit();
            var arrival = shift.startJourney();
            var traveller = shift.body();
            var lot = traveller.travel().orElseThrow().journey().order().ownerId().value();
            var q = new TurnQueue(0, 3);
            q.post(1, TurnQueue.Lane.REVIEW, "nutrition", () -> fail("unrelated activity"));
            var lost = assertThrows(IllegalStateException.class, () -> shift.verifyArrival(q));
            assertTrue(lost.getMessage().contains("deadline " + arrival + " "));
            assertTrue(lost.getMessage().contains(lot));
            q.post(arrival + 1, TurnQueue.Lane.REVIEW, "mine", () -> fail("late arrival was delivered"));
            var late = assertThrows(IllegalStateException.class, () -> shift.verifyArrival(q));
            assertEquals(lost.getMessage(), late.getMessage());
            assertSame(traveller, shift.body());
            q.post(arrival, TurnQueue.Lane.REVIEW, "mine", () -> {});
            shift.verifyArrival(q);
        }
    }

    @Test void aMidwayCheckpointFencesTheObsoleteArrivalReceipt() {
        var home = new WorkshopMap(0, false);
        var review = new WorkshopReview(home);
        var packet = review.propose();
        review.publish(packet);
        review.acknowledge(packet);
        review.staff();
        try (var shift = new QuarryShift(home, review)) {
            assertTrue(shift.offer());
            shift.admit();
            var departure = shift.body();
            shift.startJourney();
            var custody = shift.body().travel().orElseThrow();
            var origin = departure.body().location().supportingSurface();
            var route = new ArrayList<SurfaceAnchor>();
            for (int i = 0; i <= 300; i++) route.add(origin.offset(i, 0, 0));
            var previous = custody.journey().order();
            var movement = new MovementOrder(previous.ownerId(), previous.actorId(), previous.goalOrdinal(),
                    previous.goalRevision(), List.of(route.getLast()), previous.capability(), MovementOrder.ArrivalPolicy.EXACT_STATION);
            var path = new TimedKnownRoute(movement, route, 1000, 10, custody.grant().execution().generation());
            var body = departure.body().owner();
            var invalidEpoch = new TimedKnownRoute(movement, route, 1000, 10, path.authorityEpoch() + 1);
            assertThrows(IllegalArgumentException.class, () -> new ActorBodyTravel(custody.grant(), invalidEpoch, custody.vacancy()));
            var offer = new ActorBodyTravel(custody.grant(), path, custody.vacancy());
            var journey = departure.apply(new ActorBodyOwnerEvent(body, new UUID(8, 1), departure.sequence(),
                    new ActorBodyOwnerEvent.TravelStarted(offer)), home.world.bounds());
            assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.TravelCheckpointed(offer, 2200, 121));
            var arrival = new ActorBodyOwnerEvent(body, new UUID(8, 3), journey.sequence(),
                    new ActorBodyOwnerEvent.TravelCheckpointed(offer, 4000, 300));
            var afterRestart = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(journey));
            assertEquals(journey, afterRestart);
            var complete = journey.apply(arrival, home.world.bounds());
            assertEquals(complete, afterRestart.apply(arrival, home.world.bounds()));
            assertEquals(route.getLast(), complete.body().location().supportingSurface());
            assertSame(complete, complete.apply(arrival, home.world.bounds()));
            var stop = new ActorBodyOwnerEvent(body, new UUID(8, 2), journey.sequence(),
                    new ActorBodyOwnerEvent.TravelCheckpointed(offer, 2200, path.indexAt(2200)));
            var halted = journey.apply(stop, home.world.bounds());
            assertEquals(route.get(120), halted.body().location().supportingSurface());
            assertTrue(halted.travel().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> halted.apply(arrival, home.world.bounds()));
        }
    }

    @Test void movementAndDatedLabourUseProductionClocks() {
        var actor = new SubjectId("resident:road");
        var surfaces = new ArrayList<SurfaceAnchor>();
        for (int x=0; x <= 300; x++) surfaces.add(SurfaceAnchor.at(x, 63, 0));
        var order = new MovementOrder(actor, actor, 1, 1, List.of(surfaces.getLast()), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var route = new TimedKnownRoute(order, surfaces, 1000, 10, 1);
        assertEquals(4000, route.arrivalTick());
        assertEquals(surfaces.get(120), route.surfaceAt(2200));
        assertFalse(route.arrivedBy(3999));
        var schedule = SettlementDailySchedule.from(FrontierRulesets.production().residentLife());
        long closing = schedule.nextWindowBoundaryAfter(0);
        for (long units : new long[]{9,10,11}) {
            var labour = WorkProgress.pending(units, closing - 10).resume(closing - 10, 1000, closing);
            assertEquals(units <= 10, labour.pause(closing).complete());
            assertEquals(labour.completedAt(closing), labour.completedAt(closing + 10));
        }
    }
}
