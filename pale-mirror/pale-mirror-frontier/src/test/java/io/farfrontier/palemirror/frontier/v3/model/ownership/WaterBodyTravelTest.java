package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WaterBodyTravelTest {
    private static final SubjectId ACTOR=new SubjectId("test:swimmer"),HOME=new SubjectId("test:home"),DUTY=new SubjectId("test:walk");
    private static final WorldId WORLD=new WorldId("test:water-body");
    private static final CanonicalOwnerId OWNER=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.PHYSICAL_EXECUTION,ACTOR);
    private static final WorldBounds BOUNDS=new WorldBounds(-10,-10,30,30);
    private static final UnitNavigationProfile PROFILE=new UnitNavigationProfile(600000,1950000,1,1,Set.of(TraversalCapability.PEDESTRIAN,TraversalCapability.SWIMMING),true);
    private static final NavigationContact ENTRY=new NavigationContact(SurfaceAnchor.at(0,63,0),.5,64,.5),EXIT=new NavigationContact(SurfaceAnchor.at(5,63,0),5.5,64,.5);
    private static final WaterCrossing CROSSING=new WaterCrossing(ENTRY,EXIT,PROFILE,java.util.stream.IntStream.rangeClosed(1,4).mapToObj(x->new BlockPosition(x,63,0)).toList(),4);
    private static ActorBodyOwnerState fresh(){return new ActorBodyOwnerState(new ActorBodyState(OWNER,ActorLocation.standingOn(ENTRY.support(),ActorKind.RESIDENT,PROFILE),FencedRecoveryState.empty()),Optional.empty());}
    private static ActorBodyOwnerState apply(ActorBodyOwnerState state,ActorBodyOwnerEvent.Change change){
        var event=new ActorBodyOwnerEvent(OWNER,UUID.randomUUID(),state.sequence(),change);
        return state.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(event)),BOUNDS);
    }
    private static ActorBodyOwnerState restored(ActorBodyOwnerState state){return ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state));}
    private static ActorBodyTravel departure(){
        var controller=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME);
        var request=new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.ACTOR_EXECUTION,ACTOR),
                new OwnerOperationId(controller,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,DUTY,ActorActivityCapability.Interruption.RETAIN_CONTINUATION),ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        var grant=new ResidentAuthorityState.Grant(request,request.successor());
        var order=new MovementOrder(DUTY,ACTOR,1,1,List.of(SurfaceAnchor.at(8,63,0)),TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.EXACT_STATION);
        return new ActorBodyTravel(grant,WaterJourney.depart(order,CROSSING,100,.25,grant.execution().generation()),
                new ActorBodyTravel.Vacancy(OWNER,ActorBodyTravel.Vacancy.Kind.NEVER_CREATED,0,0,0));
    }

    @Test void intermediateExitAndRetreatShoreRemainProtectedWithoutInventingASwimmingFloor() {
        var moving = restored(apply(fresh(), new ActorBodyOwnerEvent.TravelStarted(departure())));
        assertTrue(moving.retainsSupport(EXIT.support().support(), 110));
        assertTrue(moving.retainsSupport(ENTRY.support().support(), 110));
        assertFalse(moving.retainsSupport(new BlockPosition(2, 63, 0), 110), "water transit cannot invent a support below its position");
        var paused = restored(apply(moving, new ActorBodyOwnerEvent.WaterPaused(moving.travel().orElseThrow(), 110)));
        assertTrue(paused.retainsSupport(EXIT.support().support(), 999));
        assertTrue(paused.retainsSupport(ENTRY.support().support(), 999));
    }
    @Test void nativeCustodyAndRecoveryPreserveTheSameCrossingAndFractionalPosition(){
        var moving=apply(fresh(),new ActorBodyOwnerEvent.TravelStarted(departure()));
        var before=moving.poseAt(110).point();
        var paused=restored(apply(moving,new ActorBodyOwnerEvent.WaterPaused(moving.travel().orElseThrow(),110)));
        assertEquals(before,paused.poseAt(999).point());
        assertEquals(Optional.of(before),paused.body().location().coldTransitPoint());
        assertThrows(IllegalStateException.class,()->paused.body().location().contact());
        var incarnation=new ActorBodyId(ACTOR,1);
        var prepared=apply(paused,new ActorBodyOwnerEvent.Prepared(incarnation));
        var location=prepared.body().location();var observed=ActorDeparturePose.transit(incarnation,before);
        var live=apply(prepared,new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(incarnation,location.body(),location.condition().health(),observed.position(),
                location.condition().health(),location.departurePose(),Optional.of(observed))));
        assertEquals(before,live.poseAt(999).point(),"native residence must not also run a virtual clock");
        assertDoesNotThrow(()->new ResourceStockLayout.Actor(incarnation,live),"native inventory observation remains available during swimming");
        var actual=new TravelCorridor.Point(before.x()+.07,before.y()-.03,before.z()+.04);
        var nativePose=ActorDeparturePose.transit(incarnation,actual);var at=live.body().location();
        var saved=restored(apply(live,new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(incarnation,at.body(),at.condition().health(),nativePose.position(),
                at.condition().health(),Optional.empty(),at.departurePose(),Optional.of(nativePose)))));
        assertEquals(actual,saved.poseAt(999).point());
        var absence=new ActorBodyTravel.Vacancy(OWNER,ActorBodyTravel.Vacancy.Kind.FENCED_SAVED,1,1,1);
        var resumed=restored(apply(saved,new ActorBodyOwnerEvent.WaterResumed(saved.travel().orElseThrow(),absence,200)));
        assertEquals(actual,resumed.poseAt(200).point(),"resume starts at the actual native point, not a rounded cell or projection");
        assertEquals(CROSSING,((WaterJourney)resumed.travel().orElseThrow().journey()).crossing());
        assertEquals(4,((WaterJourney)resumed.travel().orElseThrow().journey()).crossing().waterDistance());
        var again=restored(apply(resumed,new ActorBodyOwnerEvent.WaterPaused(resumed.travel().orElseThrow(),201)));
        assertEquals(resumed.poseAt(201).point(),again.poseAt(999).point());
        assertEquals(CROSSING,((WaterJourney)again.travel().orElseThrow().journey()).crossing());
        var onward=apply(again,new ActorBodyOwnerEvent.WaterResumed(again.travel().orElseThrow(),absence,210));
        var travel=onward.travel().orElseThrow();
        var landed=restored(apply(onward,new ActorBodyOwnerEvent.WaterLanded(travel,EXIT,travel.journey().arrivalTick())));
        assertTrue(landed.travel().isEmpty());assertEquals(EXIT,landed.body().location().contact());
        assertFalse(travel.journey().order().arrivedAt(EXIT.support()),"shore arrival does not finish the original activity");
        assertThrows(IllegalArgumentException.class,()->apply(landed,new ActorBodyOwnerEvent.WaterPaused(travel,travel.journey().arrivalTick())));
    }
    @Test void nativeAdmissionCannotRaceTheColdClockAndElapsedTimeCannotInventAnEarlyLanding(){
        var state=apply(fresh(),new ActorBodyOwnerEvent.TravelStarted(departure()));
        assertThrows(IllegalArgumentException.class,()->apply(state,new ActorBodyOwnerEvent.Prepared(new ActorBodyId(ACTOR,1))));
        assertThrows(IllegalArgumentException.class,()->apply(state,new ActorBodyOwnerEvent.WaterLanded(state.travel().orElseThrow(),EXIT,101)));
    }
    @Test void returnToEntrySurvivesRestartAndDoesNotCompleteTheActivity(){
        var moving=apply(fresh(),new ActorBodyOwnerEvent.TravelStarted(departure()));
        var paused=apply(moving,new ActorBodyOwnerEvent.WaterPaused(moving.travel().orElseThrow(),110));
        var actual=paused.poseAt(110).point();
        var returning=restored(apply(paused,new ActorBodyOwnerEvent.WaterRetreated(paused.travel().orElseThrow(),111)));
        var water=(WaterJourney)returning.travel().orElseThrow().journey();
        assertEquals(actual,water.pointAt(111));assertEquals(ENTRY,water.targetShore());
        assertEquals(CROSSING,water.crossing());assertEquals(departure().journey().order(),water.order());
        var absence=new ActorBodyTravel.Vacancy(OWNER,ActorBodyTravel.Vacancy.Kind.NEVER_CREATED,0,0,0);
        var resumed=restored(apply(returning,new ActorBodyOwnerEvent.WaterResumed(returning.travel().orElseThrow(),absence,120)));
        var travel=resumed.travel().orElseThrow();
        var landed=apply(resumed,new ActorBodyOwnerEvent.WaterLanded(travel,ENTRY,travel.journey().arrivalTick()));
        assertEquals(ENTRY,landed.body().location().contact());assertTrue(landed.travel().isEmpty());
        assertFalse(travel.journey().order().arrivedAt(ENTRY.support()));
    }
}
