package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorColdTravelTest {
    private static final SubjectId ACTOR = new SubjectId("test:traveller"), HOME = new SubjectId("test:home"), DUTY = new SubjectId("test:duty");
    private static final WorldId WORLD = new WorldId("test:cold-body");
    private static final CanonicalOwnerId BODY = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
    private static final WorldBounds BOUNDS = new WorldBounds(-10, -10, 30, 30);
    private static final List<SurfaceAnchor> ROUTE = List.of(SurfaceAnchor.at(0, 73, 0), SurfaceAnchor.at(1, 73, 0), SurfaceAnchor.at(1, 74, 1));
    private static ActorBodyOwnerState fresh() {
        return new ActorBodyOwnerState(new ActorBodyState(BODY, ActorLocation.standingOn(ROUTE.getFirst(), ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
    }
    private static ActorBodyOwnerEvent event(ActorBodyOwnerState state, ActorBodyOwnerEvent.Change change) {
        return new ActorBodyOwnerEvent(BODY, UUID.randomUUID(), state.sequence(), change);
    }
    private static ActorBodyTravel travel(ActorBodyTravel.Vacancy vacancy) {
        var controller = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME);
        var request = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, DUTY, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(request, request.successor());
        var order = new MovementOrder(DUTY, ACTOR, 1, 1, List.of(ROUTE.getLast()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        return new ActorBodyTravel(grant, new TimedKnownRoute(order, ROUTE, 100, 4, grant.execution().generation()), vacancy);
    }

    @Test void supportRemovalCannotOvertakeAnAdmittedFutureStepAndRecoveryKeepsTheRemainingContacts() {
        var initial = fresh();
        var journey = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(journey)), BOUNDS);
        assertTrue(moving.retainsSupport(ROUTE.get(1).support(), 100));
        assertFalse(initial.retainsSupport(ROUTE.get(1).support(), 100));
        assertFalse(moving.retainsSupport(ROUTE.get(1).support().offset(0, -1, 0), 100));
        var recovered = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(moving));
        assertTrue(recovered.retainsSupport(ROUTE.get(1).support(), 104));
        assertFalse(recovered.retainsSupport(ROUTE.getFirst().support(), 104));
        assertFalse(recovered.retainsSupport(ROUTE.get(1).support(), 108));
        assertTrue(recovered.retainsSupport(ROUTE.getLast().support(), 108));
    }
    @Test void virtualWaypointContinuesAfterWaitingWithoutInventingContactOrSkippingTravelTime() {
        var initial = fresh();
        var base = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var first = new TravelCorridor("test:geography", List.of(new TravelCorridor.Point(.5, 74, .5),
                new TravelCorridor.Point(10.5, 78, .5)), List.of(10d));
        var journey = new GeographicJourney(base.journey().order(), TravelTrajectory.depart(first, 100, .25),
                base.grant().execution().generation(), false);
        var transit = new ActorBodyTravel(base.grant(), journey, base.vacancy());
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(transit)), BOUNDS);
        assertFalse(moving.retainsSupport(SurfaceAnchor.at(5, 75, 0).support(), 120),
                "a geographic point cannot invent a supporting block below transit");
        assertFalse(moving.retainsSupport(ROUTE.getFirst().support(), 120), "the departed historical support is not the current pose");
        assertTrue(moving.retainsSupport(ROUTE.getLast().support(), 120), "the admitted landing remains a conservative dependency");
        var paused = moving.apply(event(moving, new ActorBodyOwnerEvent.GeographicPaused(transit, 140)), BOUNDS);
        var expected = paused.travel().orElseThrow();
        var next = new TravelCorridor("test:geography", List.of(first.points().getLast(), new TravelCorridor.Point(18.5, 80, .5)), List.of(20d));
        // A route became ready 60 ticks after arrival. That wait must not move the body.
        var onward = new GeographicJourney(journey.order(), TravelTrajectory.depart(next, 200, .5), journey.authorityEpoch(), false);
        var receipt = event(paused, new ActorBodyOwnerEvent.GeographicContinued(expected, onward));
        var continued = paused.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(receipt)), BOUNDS);
        continued = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(continued));
        assertEquals(initial.body(), continued.body(), "a virtual waypoint is not a new native support or incarnation");
        assertEquals(paused.poseAt(199).point(), continued.poseAt(200).point());
        assertEquals(new TravelCorridor.Point(14.5, 79, .5), continued.poseAt(220).point());
        assertEquals(next.points().getLast(), continued.poseAt(240).point());
        assertSame(continued, continued.apply(receipt, BOUNDS));
        assertFalse(continued.travel().orElseThrow().journey().order().arrivedAt(continued.body().location().supportingSurface()));
        var pausedAgain = continued.apply(event(continued, new ActorBodyOwnerEvent.GeographicPaused(continued.travel().orElseThrow(), 220)), BOUNDS);
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(SurfaceAnchor.at(14, 78, 0), 14.5, 79, .5);
        var landed = pausedAgain.apply(event(pausedAgain, new ActorBodyOwnerEvent.GeographicLanded(pausedAgain.travel().orElseThrow(), contact)), BOUNDS);
        assertEquals(contact, landed.body().location().contact());
        assertTrue(landed.travel().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> landed.apply(event(landed, receipt.change()), BOUNDS), "late completion cannot restart landed travel");
        var interrupted = moving.apply(event(moving, new ActorBodyOwnerEvent.GeographicPaused(transit, 120)), BOUNDS);
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.GeographicContinued(interrupted.travel().orElseThrow(), onward),
                "partial interruptions require an actual landing, not a jump to the waypoint");
        var backwardsClock = new GeographicJourney(journey.order(), TravelTrajectory.depart(next, 139, .5), journey.authorityEpoch(), false);
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.GeographicContinued(expected, backwardsClock));
    }

    @Test void retainedGeographicHistoryHasAContactHandoffBeforeItsOwnerEnvelopeCanOverflow() {
        var initial = fresh(); var base = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        int limit = ActorBodyTravel.MAX_GEOGRAPHIC_HISTORY_POINTS;
        var points = java.util.stream.IntStream.range(0, limit)
                .mapToObj(index -> new TravelCorridor.Point(.5 + index * .001, 74 + (index % 7) * .01, .5)).toList();
        var path = new TravelCorridor("test:geography", points, Collections.nCopies(limit - 1, .01));
        var journey = new GeographicJourney(base.journey().order(), TravelTrajectory.depart(path, 100, .25), base.grant().execution().generation(), false);
        var transit = new ActorBodyTravel(base.grant(), journey, base.vacancy());
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(transit)), BOUNDS);
        var paused = moving.apply(event(moving, new ActorBodyOwnerEvent.GeographicPaused(transit, journey.arrivalTick())), BOUNDS);
        assertEquals(paused, ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(paused)));
        var piece = new TravelCorridor(path.geography(), List.of(points.getLast(), new TravelCorridor.Point(10.5, 74, .5)), List.of(10d));
        assertFalse(ActorBodyOwnerEvent.GeographicContinued.canAppend(paused.travel().orElseThrow(), piece));
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.GeographicContinued(paused.travel().orElseThrow(),
                new GeographicJourney(journey.order(), TravelTrajectory.depart(piece, 500, .25), journey.authorityEpoch(), false)));
        // Exhausting virtual history still permits the ordinary exact-contact handoff.
        var endpoint = points.getLast();
        var support = SurfaceAnchor.at((int) Math.floor(endpoint.x()), 73, 0);
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(support, endpoint.x(), 74, .5);
        var landed = paused.apply(event(paused, new ActorBodyOwnerEvent.GeographicLanded(paused.travel().orElseThrow(), contact)), BOUNDS);
        assertTrue(landed.travel().isEmpty());
        assertEquals(contact, landed.body().location().contact());
    }

    @Test void geographicInterruptionAndSnapshotKeepFractionalPoseUntilConfirmedLanding() {
        var initial = fresh();
        var vacancy = new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var local = travel(vacancy);
        var corridor = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor("test:geography",
                List.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(.5, 74, .5),
                        new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(10.5, 74, .5)), List.of(10.0));
        var route = new GeographicJourney(local.journey().order(),
                io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(corridor, 100, .25),
                local.grant().execution().generation(), false);
        var travel = new ActorBodyTravel(local.grant(), route, vacancy);
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(travel)), BOUNDS);
        assertInstanceOf(ActorBodyPose.Transit.class, moving.poseAt(107));
        assertEquals(2.25, moving.poseAt(107).point().x());
        assertEquals(initial.body().location(), moving.body().location(), "historical support is not the moving pose");
        assertThrows(IllegalArgumentException.class, () -> moving.apply(event(moving, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(ACTOR, 1))), BOUNDS));
        var pause = event(moving, new ActorBodyOwnerEvent.GeographicPaused(travel, 107));
        var paused = moving.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(pause)), BOUNDS);
        paused = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(paused));
        assertEquals(moving.poseAt(107).point(), paused.poseAt(10_000).point(), "a saved interrupted journey cannot keep moving");
        assertEquals(initial.body().location().condition(), paused.body().location().condition());
        var retained = paused.travel().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.GeographicLanded(retained,
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(SurfaceAnchor.at(2, 73, 0), 2.5, 74, .5)),
                "landing cannot snap a fractional pose to the cell centre");
        var contact = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(SurfaceAnchor.at(2, 73, 0), 2.25, 74, .5);
        var landing = event(paused, new ActorBodyOwnerEvent.GeographicLanded(retained, contact));
        var landed = paused.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(landing)), BOUNDS);
        landed = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(landed));
        assertTrue(landed.travel().isEmpty());
        assertEquals(contact, ((ActorBodyPose.Supported) landed.poseAt(10_000)).contact());
        assertEquals(Optional.of(contact), landed.body().location().coldContact());
        assertTrue(landed.body().location().departurePose().isEmpty(), "model contact does not fabricate native incarnation evidence");
        var restored = landed;
        assertThrows(IllegalArgumentException.class, () -> restored.apply(pause, BOUNDS), "a late pause cannot restart or relocate the completed handoff");
        var edge = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(SurfaceAnchor.at(1, 73, 0), 2.25, 74, .5);
        var edgeLanding = event(paused, new ActorBodyOwnerEvent.GeographicLanded(retained, edge));
        var overhang = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(paused.apply(
                ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(edgeLanding)), BOUNDS)));
        assertEquals(edge.support().standingBody(), overhang.body().location().body(), "the integer anchor follows the actual supporting block");
        assertEquals(edge.support(), overhang.body().location().supportingSurface(), "support may lie under the footprint edge");
        assertEquals(edge, ((ActorBodyPose.Supported) overhang.poseAt(10_000)).contact());
        assertEquals(initial.body().location().condition(), overhang.body().location().condition());
        var offFootprint = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(SurfaceAnchor.at(0, 73, 0), 2.25, 74, .5);
        assertThrows(IllegalArgumentException.class, () -> initial.body().location().withColdContact(offFootprint),
                "a remote support cannot be attached to an unchanged body centre");
    }
    @Test void obsoleteForecastRetiresAtItsActualDepartureWithoutArrivalOrCustodyChange() {
        var initial=fresh();var base=travel(new ActorBodyTravel.Vacancy(BODY,ActorBodyTravel.Vacancy.Kind.NEVER_CREATED,0,0,0));
        var corridor=new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor("test:old-policy",
                List.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(.5,74,.5),
                        new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(10.5,74,.5)),List.of(10.0));
        var journey=new GeographicJourney(base.journey().order(),io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(corridor,100,.25),base.grant().execution().generation(),false);
        var transit=new ActorBodyTravel(base.grant(),journey,base.vacancy());
        var moving=initial.apply(event(initial,new ActorBodyOwnerEvent.TravelStarted(transit)),BOUNDS);
        var paused=moving.apply(event(moving,new ActorBodyOwnerEvent.GeographicPaused(transit,120)),BOUNDS);
        var change=event(paused,new ActorBodyOwnerEvent.GeographicInvalidated(paused.travel().orElseThrow(),"test:new-policy"));
        var retired=ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(paused.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(change)),BOUNDS)));
        assertEquals(initial.body(),retired.body());assertTrue(retired.travel().isEmpty());
        assertFalse(base.journey().order().arrivedAt(retired.body().location().supportingSurface()));
        assertThrows(IllegalArgumentException.class,()->new ActorBodyOwnerEvent.GeographicInvalidated(transit,"test:old-policy"));
        assertThrows(IllegalArgumentException.class,()->retired.apply(event(retired,change.change()),BOUNDS));
    }
    @Test void unresolvedForecastBecomesATimedLocalApproachWithoutAwardingArrivalOrMovingASavedOrigin() {
        var initial = fresh(); var base = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var corridor = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor("test:geography",
                List.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(.5, 74, .5),
                        new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(10.5, 74, .5)), List.of(10.0));
        var geographic = new GeographicJourney(base.journey().order(),
                io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory.depart(corridor, 100, .25),
                base.grant().execution().generation(), false);
        var transit = new ActorBodyTravel(base.grant(), geographic, base.vacancy());
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(transit)), BOUNDS);
        var paused = moving.apply(event(moving, new ActorBodyOwnerEvent.GeographicPaused(transit, 107)), BOUNDS);
        var expected = paused.travel().orElseThrow();
        var entry = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(SurfaceAnchor.at(1, 73, 0), 1.5, 74, .5);
        var path = List.of(entry.support(), SurfaceAnchor.at(2, 73, 0), SurfaceAnchor.at(2, 73, 1), ROUTE.getLast());
        var order = ActorMovement.segmentOrder(base.journey().order(), path.getLast());
        var local = new ActorBodyTravel(base.grant(), new TimedKnownRoute(order, path, 110, 4, base.grant().execution().generation()), base.vacancy());
        var change = event(paused, new ActorBodyOwnerEvent.GeographicApproached(expected, 1, entry, local));
        var approached = paused.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(change)), BOUNDS);
        approached = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(approached));
        assertEquals(local, approached.travel().orElseThrow());
        assertEquals(entry, approached.body().location().contact());
        assertFalse(local.journey().arrivedBy(110), "a validated approach still takes real game time");
        assertFalse(order.arrivedAt(approached.body().location().supportingSurface()));
        assertEquals(initial.body().location().condition(), approached.body().location().condition());
        assertEquals(initial.body().recovery(), approached.body().recovery());
        assertSame(approached, approached.apply(change, BOUNDS));
        var arrived = approached.apply(event(approached, new ActorBodyOwnerEvent.TravelCheckpointed(local, local.journey().arrivalTick(), path.size() - 1)), BOUNDS);
        assertTrue(arrived.travel().isEmpty()); assertEquals(path.getLast(), arrived.body().location().supportingSurface());
        var wrongEntry = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(entry.support(), 1.75, 74, .5);
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.GeographicApproached(expected, 1, wrongEntry, local));
        var atOrigin = moving.apply(event(moving, new ActorBodyOwnerEvent.GeographicPaused(transit, 100)), BOUNDS);
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.GeographicApproached(atOrigin.travel().orElseThrow(), 0,
                initial.body().location().contact(), local), "the actual saved origin cannot be shifted by virtual progress resolution");
        assertThrows(IllegalArgumentException.class, () -> arrived.apply(change, BOUNDS), "a late refinement cannot reopen a completed approach");
    }

    @Test void unsupportedNativeDepartureSettlesBeforeResumingItsRetainedTask() {
        var state = fresh(); var id = new ActorBodyId(ACTOR, 1);
        state = state.apply(event(state, new ActorBodyOwnerEvent.Prepared(id)), BOUNDS);
        var at = state.body().location();
        state = state.apply(event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(id, at.body(), at.condition().health(),
                at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), BOUNDS);
        var live = state; var airborne = at.body().offset(0, 1, 0);
        var formerContact = new ActorDeparturePose(id, new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(
                airborne.supportingSurface(), .5, airborne.y(), .5));
        state = state.apply(event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(id, at.body(), at.condition().health(),
                airborne, at.condition().health(), Optional.empty(), Optional.empty(), Optional.of(formerContact)))), BOUNDS);
        var vacancy = new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1);
        var settle = event(state, new ActorBodyOwnerEvent.ColdSettled(vacancy, airborne, ROUTE.getFirst()));
        var landed = state.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(settle)), BOUNDS);
        var restored = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(landed));
        assertEquals(at.body(), restored.body().location().body());
        assertEquals(at.condition(), restored.body().location().condition());
        assertEquals(state.body().recovery(), restored.body().recovery());
        assertTrue(restored.body().location().departurePose().isEmpty());
        assertTrue(restored.travel().isEmpty(), "settling is not travel or task arrival");
        assertSame(restored, restored.apply(settle, BOUNDS));
        assertThrows(IllegalArgumentException.class, () -> restored.apply(event(restored, settle.change()), BOUNDS),
                "a stale airborne pose cannot settle twice after the original receipt");
        assertThrows(IllegalArgumentException.class, () -> live.apply(event(live, settle.change()), BOUNDS),
                "native custody cannot be moved by COLD settling");
        var journey = travel(vacancy);
        var moving = restored.apply(event(restored, new ActorBodyOwnerEvent.TravelStarted(journey)), BOUNDS);
        assertFalse(journey.journey().order().arrivedAt(moving.body().location().supportingSurface()));
        var arrived = moving.apply(event(moving, new ActorBodyOwnerEvent.TravelCheckpointed(journey,
                journey.journey().arrivalTick(), ROUTE.size() - 1)), BOUNDS);
        assertEquals(ROUTE.getLast(), arrived.body().location().supportingSurface());
    }
    @Test void settlingCannotInterruptTravelOrJumpToAnotherColumnOrBeyondTheDropProfile() {
        var initial = fresh(); var vacancy = new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var pose = initial.body().location().body();
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.ColdSettled(vacancy, pose, SurfaceAnchor.at(1, 72, 0)));
        assertThrows(IllegalArgumentException.class, () -> initial.apply(event(initial,
                new ActorBodyOwnerEvent.ColdSettled(vacancy, pose, SurfaceAnchor.at(0, 68, 0))), BOUNDS));
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(travel(vacancy))), BOUNDS);
        assertThrows(IllegalArgumentException.class, () -> moving.apply(event(moving,
                new ActorBodyOwnerEvent.ColdSettled(vacancy, pose, SurfaceAnchor.at(0, 72, 0))), BOUNDS));
    }
    @Test void recoveredSlopedTravelMustCheckpointElapsedPositionBeforePhysicalBirth() {
        var initial = fresh(); var travel = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var started = event(initial, new ActorBodyOwnerEvent.TravelStarted(travel));
        var moving = initial.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(started)), BOUNDS);
        var recovered = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(moving));
        var longPath = java.util.stream.IntStream.range(0, TimedKnownRoute.MAX_SURFACES).mapToObj(index -> SurfaceAnchor.at(index, 73 + index % 2, 0)).toList();
        var longGoal = new MovementOrder(DUTY, ACTOR, 1, 1, List.of(longPath.getLast()), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var longTravel = new ActorBodyTravel(travel.grant(), new TimedKnownRoute(longGoal, longPath, 100, 4, 1), travel.vacancy());
        var longState = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(longTravel)), new WorldBounds(-10, -10, 5000, 30));
        var encoded = ActorBodyOwnerCodec.snapshot(longState);
        assertTrue(encoded.length <= 32 * 1024, "the maximum retained path and exact retry receipt fit the existing record bound");
        assertEquals(longState, ActorBodyOwnerCodec.snapshot(encoded));
        assertEquals(travel, recovered.travel().orElseThrow()); assertEquals(ROUTE.getFirst(), recovered.body().location().supportingSurface());
        assertEquals(ROUTE.get(1), ((TimedKnownRoute) travel.journey()).surfaceAt(105)); assertEquals(ROUTE.getLast(), ((TimedKnownRoute) travel.journey()).surfaceAt(108));
        assertThrows(IllegalArgumentException.class, () -> recovered.apply(event(recovered, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(ACTOR, 1))), BOUNDS));
        assertThrows(IllegalArgumentException.class, () -> new ActorBodyOwnerEvent.TravelCheckpointed(travel, 103, 1));
        var checkpoint = event(recovered, new ActorBodyOwnerEvent.TravelCheckpointed(travel, 105, 1));
        var stopped = recovered.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(checkpoint)), BOUNDS);
        assertEquals(ROUTE.get(1), stopped.body().location().supportingSurface()); assertTrue(stopped.travel().isEmpty());
        assertSame(stopped, stopped.apply(checkpoint, BOUNDS));
        var prepared = stopped.apply(event(stopped, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(ACTOR, 1))), BOUNDS);
        assertEquals(ROUTE.get(1), prepared.body().location().supportingSurface());
        assertThrows(IllegalArgumentException.class, () -> prepared.apply(event(prepared, new ActorBodyOwnerEvent.TravelStarted(travel)), BOUNDS));
    }
    @Test void longGoalSurvivesRecoveryAtAnIntermediateBodyCheckpointWithoutAwardingFinalArrival() {
        var initial = fresh();
        var authority = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var destination = SurfaceAnchor.at(5000, 73, 0);
        var goal = new MovementOrder(DUTY, ACTOR, 1, 7, List.of(destination), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var first = java.util.stream.IntStream.range(0, TimedKnownRoute.MAX_SURFACES)
                .mapToObj(x -> SurfaceAnchor.at(x, 73, 0)).toList();
        var segment = ActorMovement.segmentOrder(goal, first.getLast());
        assertTrue(ActorMovement.sameGoalIdentity(segment, goal));
        assertFalse(ActorMovement.sameGoalIdentity(segment, new MovementOrder(DUTY, ACTOR, 1, 8,
                List.of(destination), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION)),
                "a revised activity goal cannot inherit an old body trajectory");
        var leg = new ActorBodyTravel(authority.grant(), new TimedKnownRoute(segment, first, 100, 4,
                authority.grant().execution().generation()), authority.vacancy());
        var bounds = new WorldBounds(-10, -10, 6000, 30);
        var moving = initial.apply(event(initial, new ActorBodyOwnerEvent.TravelStarted(leg)), bounds);
        var recovered = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(moving));
        var stopped = recovered.apply(event(recovered, new ActorBodyOwnerEvent.TravelCheckpointed(
                leg, leg.journey().arrivalTick(), first.size() - 1)), bounds);
        assertFalse(goal.arrivedAt(stopped.body().location().supportingSurface()));
        assertTrue(stopped.travel().isEmpty(), "only the completed prefix has been consumed");
        var rest = java.util.stream.IntStream.rangeClosed(first.getLast().x(), destination.x())
                .mapToObj(x -> SurfaceAnchor.at(x, 73, 0)).toList();
        var last = new ActorBodyTravel(authority.grant(), new TimedKnownRoute(ActorMovement.segmentOrder(goal, destination),
                rest, leg.journey().arrivalTick(), 4, authority.grant().execution().generation()), authority.vacancy());
        var continued = stopped.apply(event(stopped, new ActorBodyOwnerEvent.TravelStarted(last)), bounds);
        var oldLegAtNewSequence = event(continued, new ActorBodyOwnerEvent.TravelCheckpointed(leg, leg.journey().arrivalTick(), first.size() - 1));
        assertThrows(IllegalArgumentException.class, () -> continued.apply(oldLegAtNewSequence, bounds),
                "a fresh envelope cannot authorize completion of the preceding trajectory");
        assertEquals(Optional.of(last), continued.travel()); assertEquals(stopped.body().location(), continued.body().location());
        var arrived = continued.apply(event(continued, new ActorBodyOwnerEvent.TravelCheckpointed(
                last, last.journey().arrivalTick(), rest.size() - 1)), bounds);
        assertTrue(goal.arrivedAt(arrived.body().location().supportingSurface()));
    }
    @Test void onlyExactRetiredBodyMayResumeColdAndLateIncarnationCannotMoveIt() {
        var state = fresh(); var id = new ActorBodyId(ACTOR, 1);
        state = state.apply(event(state, new ActorBodyOwnerEvent.Prepared(id)), BOUNDS);
        var at = state.body().location();
        state = state.apply(event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(id, at.body(), at.condition().health(),
                at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), BOUNDS);
        var running = state;
        var virgin = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> running.apply(event(running, new ActorBodyOwnerEvent.TravelStarted(virgin)), BOUNDS));
        var unloaded = new ActorBodyUnloaded(id, at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty(), Optional.empty());
        var saved = state.apply(event(state, new ActorBodyOwnerEvent.Observed(unloaded)), BOUNDS);
        var recovered = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(saved));
        assertTrue(recovered.body().recovery().current().isEmpty());
        assertEquals(FencedRecoveryDisposition.RESUME_COLD, recovered.body().recovery().tombstones().get(ActorBodyId.recoveryBindingId(ACTOR)).disposition());
        var wrong = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 2, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> recovered.apply(event(recovered, new ActorBodyOwnerEvent.TravelStarted(wrong)), BOUNDS));
        var motion = travel(new ActorBodyTravel.Vacancy(BODY, ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1));
        var resumed = recovered.apply(event(recovered, new ActorBodyOwnerEvent.TravelStarted(motion)), BOUNDS);
        assertThrows(IllegalArgumentException.class, () -> resumed.apply(event(resumed, new ActorBodyOwnerEvent.Observed(unloaded)), BOUNDS));
        assertThrows(IllegalArgumentException.class, () -> recovered.apply(event(recovered, new ActorBodyOwnerEvent.Prepared(id)), BOUNDS));
    }
}
