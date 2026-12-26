package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TurnQueueTest {
    @Test void aGrantWithoutAMessageInvalidatesThePreviousIdleCensus() {
        var map = new WorkshopMap(0, false);
        var review = new WorkshopReview(map);
        var ticket = review.propose();
        review.publish(ticket);
        review.acknowledge(ticket);
        review.staff();
        try (var shift = new QuarryShift(map, review)) {
            var history = new WorkshopDays(map);
            var queue = new TurnQueue(1, 8);
            history.observe(0, shift.household, shift.ledger());
            assertTrue(history.idle());
            assertTrue(shift.offer());
            shift.admit();
            assertEquals(Long.MAX_VALUE, queue.due());
            assertTrue(shift.authority().current().isPresent());
            assertFalse(history.idle());
            assertThrows(IllegalArgumentException.class, () -> history.observeIdleUntil(10, shift.household));
        }
    }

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

    @Test void anIndependentSignalPreemptsSleepAndCancelsAnAlreadyQueuedDeadline() {
        var map = new WorkshopMap(0, false);
        var review = new WorkshopReview(map);
        var opening = review.opening();
        while (!opening.advance()) assertTrue(opening.progress().visits() < 256);
        var signal = new TurnQueue(10, 8);
        var seen = new ArrayList<String>();
        // The delayed owner is already scheduled. Reload and invalidate its
        // captured decision through another lane on the same settlement key.
        var home = map.home.value();
        signal.post(10, TurnQueue.Lane.REVIEW, home, () -> {
            assertTrue(review.accept(opening).isEmpty());
            seen.add("declined");
        });
        signal.post(10, TurnQueue.Lane.INPUT, home, () -> {
            review.staff();
            seen.add("changed");
            signal.post(10, TurnQueue.Lane.RESUME, home, () -> {
                assertFalse(opening.current());
                seen.add("resumed");
            });
        });
        assertThrows(IllegalArgumentException.class, () -> signal.skipEmptyUntil(11));
        assertEquals(3, signal.closeTurn(10, 4));
        assertEquals(List.of("changed", "resumed", "declined"), seen);
        assertTrue(review.economy().production().isEmpty());
        assertSame(map.stock, review.stock());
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

    @Test void aRecordedColdGrantMustAlsoNameTheCurrentTaskSegment() {
        var map = new WorkshopMap(0, false);
        var owner = new WorkshopReview(map);
        var selection = owner.propose();
        owner.publish(selection);
        owner.acknowledge(selection);
        owner.staff();
        try (var shift = new QuarryShift(map, owner)) {
            assertTrue(shift.offer());
            shift.admit();
            shift.startJourney();
            var actor = shift.body();
            var cursor = (TimedKnownRoute) actor.travel().orElseThrow().journey();
            var initial = FrontierWorldState.initial(map.world);
            var inventory = initial.inventory();
            var stores = new HashMap<>(inventory.containers());
            stores.put(map.warehouse, map.stores.getFirst());
            var surfaces = new HashMap<>(inventory.surfaces());
            surfaces.put(map.warehouse, new ContainerSurface(map.warehouse,
                    map.floor.support().offset(0, 1, 0), ContainerSurfaceStatus.ACTIVE));
            var carrier = initial.withInventory(new ExactInventory(stores, inventory.items(), inventory.cargo(),
                    inventory.playerItems(), inventory.worldCarrierItems(), inventory.conflicts(), surfaces,
                    inventory.economics(), inventory.fungibleResources(), inventory.occupiedSlots()));
            var proof = new ArchiveJobLink(List.of(shift.state()), carrier);
            var paired = proof.read(actor, shift.authority(), cursor, 0);
            assertEquals("ORDER_AND_GRANT_PAIRED", paired.get("status"));
            var order = cursor.order();
            var stale = new MovementOrder(order.ownerId(), order.actorId(), order.goalOrdinal(),
                    order.goalRevision() + 1, order.legalStations(), order.capability(), order.arrivalPolicy());
            var changed = new TimedKnownRoute(stale, cursor.route(), cursor.departedAtTick(),
                    cursor.ticksPerEdge(), cursor.authorityEpoch());
            assertEquals("SEGMENT_KEY_MISMATCH", proof.read(actor, shift.authority(), changed, 0).get("status"));
            assertEquals("UNSUPPORTED_TASK_PROJECTION", new ArchiveJobLink(List.of(), FrontierWorldState.initial(map.world))
                    .read(actor, shift.authority(), cursor, 0).get("status"));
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

    @Test void aPendingNativeWriteFencesTheOlderSurveyOnTheRemainingRoute() {
        var genesis = AuthoredTerrain.plain(FrontierRulesets.installed("frontier-v3-natural-twelve-r43"), false);
        var home = genesis.settlements().getFirst().anchor();
        var start = new SurfaceAnchor(home);
        var target = new SurfaceAnchor(home.offset(1, 0, 0));
        var actor = new SubjectId("resident:projection");
        var order = new MovementOrder(actor, actor, 1, 1, List.of(target), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var path = new TimedKnownRoute(order, List.of(start, target), 0, 10, 1);
        var profile = UnitNavigationProfile.VILLAGER;
        var before = ArchiveRouteCoverage.read(genesis, NavigationGeometryState.empty(), profile, path, 0);
        assertEquals(0, before.missingPositions());
        assertEquals(1, before.links());
        assertEquals(2, before.terrainContactPrefix());
        var carrier = FrontierWorldState.initial(genesis);
        var baseline = ArchiveRouteCoverage.contacts(KnownPedestrianRouteKnowledge.forFrontier(carrier),
                profile, path, 0);
        assertEquals("CONTACTS_OBSERVED", baseline.get("publicProjection"), baseline.toString());
        var town = genesis.settlements().getFirst();
        var resident = town.residents().getFirst().id();
        var local = ArchiveRouteCoverage.publicControl(carrier, resident, profile, path, 0);
        assertEquals(town.id().value(), local.get("declaredHome"));
        assertTrue(local.containsKey("publicAccess"));
        assertFalse(ArchiveRouteCoverage.publicControl(carrier, actor, profile, path, 0).containsKey("publicAccess"));
        assertTrue(before.firstUnprovedContact().isEmpty());
        var interrupted = new NavigationGeometryState(1, Map.of(target.support(),
                NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)));
        var receipt = ArchiveRouteCoverage.read(genesis, interrupted, profile, path, 0);
        var changed = carrier.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(interrupted));
        var fenced = ArchiveRouteCoverage.contacts(KnownPedestrianRouteKnowledge.forFrontier(changed),
                profile, path, 0);
        assertEquals("ADDITIONAL_FACTS_REQUIRED", fenced.get("publicProjection"), fenced.toString());
        assertTrue(fenced.containsKey("firstRejected"));
        assertEquals(1, receipt.recordedUnknowns());
        assertEquals(0, receipt.terrainContactPrefix(), "the source clearance query already touches the pending support");
        assertEquals(start, receipt.firstUnprovedContact().getFirst().anchor());
        assertEquals(0L, fenced.get("firstRejectedSurfaceTick"));
        assertEquals(0L, fenced.get("remainingTicksToSurface"));
        assertEquals(List.of(target.support()), receipt.firstMissing());
        assertEquals(1, receipt.sampledBySource().get("OBSERVED_WRITE_PENDING"));
        var reached = ArchiveRouteCoverage.read(genesis, interrupted, profile, path, 10);
        assertEquals(1, reached.fromIndex());
        assertEquals(0, reached.links());
        assertEquals(1, reached.recordedUnknowns());
        assertEquals(0, reached.terrainContactPrefix());
        var obstructed = new NavigationGeometryState(1, Map.of(target.support(),
                NavigationObservation.known(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.AIR)));
        var knownAir = ArchiveRouteCoverage.read(genesis, obstructed, profile, path, 0);
        assertEquals(0, knownAir.missingPositions(), "known empty air is a complete reading");
        assertEquals(1, knownAir.terrainContactPrefix(), "the old target has lost its support");
        assertEquals("NO_SAFE_CONTACT", knownAir.firstUnprovedContact().getFirst().obstruction());
        var gate = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(
                io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.FULL, true, Optional.empty(),
                Optional.of(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.EMPTY));
        var closed = new NavigationGeometryState(1, Map.of(target.support().offset(0, 1, 0), NavigationObservation.known(gate)));
        var transit = ArchiveRouteCoverage.read(genesis, closed, profile, path, 0);
        assertEquals(1, transit.rawContactPrefix());
        assertEquals(2, transit.terrainContactPrefix());
        var noAccess = new UnitNavigationProfile(profile.widthMicros(), profile.heightMicros(), profile.stepUpBlocks(),
                profile.dropBlocks(), profile.capabilities(), false);
        assertEquals(1, ArchiveRouteCoverage.read(genesis, closed, noAccess, path, 0).terrainContactPrefix());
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

    @Test void aLongRunKeepsOnlyItsLastWakes() {
        var turns = new RecentTurns(3);
        for (long tick = 1; tick <= 2; tick++) turns.add(new TurnQueue.Wake(tick, 0, TurnQueue.Lane.REVIEW, "probe", tick, 0));
        assertEquals(java.util.List.of(1L, 2L), turns.stream().map(TurnQueue.Wake::tick).toList());
        for (long tick = 3; tick <= 8; tick++) turns.add(new TurnQueue.Wake(tick, 0, TurnQueue.Lane.REVIEW, "probe", tick, 0));
        assertEquals(java.util.List.of(6L, 7L, 8L), turns.stream().map(TurnQueue.Wake::tick).toList());
        assertEquals(8, turns.total());
    }
}
