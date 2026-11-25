package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvasionReviewAdviceTest {
    private record Fixture(FrontierWorldState state,SubjectId actor,SurfaceAnchor origin) { }
    private static Fixture stairThreat() {
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:sliced-safety"),421L));
        var home=state.bootstrap().settlements().getFirst();var actor=home.residents().getLast().id();
        var origin=state.actorLocations().get(actor).supportingSurface().offset(40,0,0);
        var cells=new HashMap<BlockPosition,NavigationObservation>();
        for(int x=-17;x<0;x++)for(int z=-17;z<=17;z++) {
            cells.put(origin.support().offset(x,1,z),NavigationObservation.known(NavigationCell.SOLID));
            for(int y=2;y<=4;y++)cells.put(origin.support().offset(x,y,z),NavigationObservation.known(NavigationCell.AIR));
        }
        var observed=new ArrayList<>(cells.entrySet());
        for(int start=0;start<observed.size();start+=128) {
            var batch=new HashMap<BlockPosition,NavigationObservation>();
            observed.subList(start,Math.min(observed.size(),start+128)).forEach(e->batch.put(e.getKey(),e.getValue()));
            state=new NavigationGeometryObserved(state.navigationGeometry().revision(),batch).apply(state,NavigationGeometryObserved.OWNER);
        }
        var presence=state.actorExecutions().next(actor,ActorActivityKind.PRESENCE,actor);
        state=ActorExecutionComposition.LIFECYCLE.prepareBegin(state,presence,100).commit(state,FrontierWorldStateUpdate.begin());
        var lease=AmbientActorProcess.nextLease(state,actor,new SimInstant(100));
        state=AmbientLeaseStateProcess.prepare(state,lease);state=ModeledActorBodyFacts.present(state,actor);
        state=AmbientLeaseStateProcess.transition(state,actor,AmbientLeaseStatus.HOT);
        state=EvasionTransitions.apply(state,actor,new EvasionEvent.Threatened(home.id(),ActorBodyAuthority.current(state,actor),
                new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(23,45),"pale_mirror:frontier_graybox"),origin,Optional.of(origin.offset(1,0,0))),101);
        return new Fixture(state,actor,origin);
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> prepare(Fixture f) {
        var action=EvasionProcess.at(f.actor(),102);
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner();
        var advice=planner.advice(f.state(),action,new SimInstant(102)).orElseThrow();
        assertEquals(ScheduledAdviceService.RESPONSIVE, advice.executionService());
        assertEquals(ScheduledExecutionUrgency.COMBAT,advice.executionUrgency());
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,f.state().humanPopulation().resident(f.actor()).settlementId()),advice.executionOwner());
        assertTrue(advice.advance().isEmpty(),"a complete interaction diamond must yield before it becomes a movement choice");
        for(int turn=0;turn<1000;turn++) {
            var result=advice.advance();if(result.isPresent())return result.orElseThrow();
        }
        throw new AssertionError("finite safety choice did not finish");
    }
    @Test void slicedSafetyCrossesARealStepButRejectsADamagedSelectedEdgeAndAnUnsafeNewThreat() {
        var f=stairThreat();var state=f.state();var completion=prepare(f);
        var publication=completion.revalidate(state,new SimInstant(103)).orElseThrow();
        assertInstanceOf(ScheduledPreparation.Ready.class,publication);
        var events=publication.prepare().get();
        var movement=events.stream().map(ProposedEvent::payload).filter(ActorMovementStarted.class::isInstance)
                .map(ActorMovementStarted.class::cast).findFirst().orElseThrow().movement();
        var destination=movement.order().legalStations().getFirst();
        assertEquals(f.origin().y()+1,destination.y(),"the chosen escape must actually climb the observed step");
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,state.humanPopulation().resident(f.actor()).settlementId(),List.of()).forActor(state,f.actor());
        var route=knowledge.plannedBetween(f.origin(),destination);
        assertTrue(route.stream().anyMatch(p->p.y()!=f.origin().y()));
        var blocked=state.recordPhysicalDelta(new PhysicalDelta(route.get(route.size()/2).support().offset(0,1,0),
                PhysicalDeltaKind.UNKNOWN_SCAR,Optional.empty(),Optional.empty(),"fixture:damaged-safety-edge"));
        assertTrue(completion.revalidate(blocked,new SimInstant(103)).isEmpty(),"a captured escape cannot cross a newly unknown body edge");
        assertEquals("SAFETY_PATH",completion.rejectionReason());
        var episode=state.combat().evasions().get(f.actor());
        var newThreat=EvasionTransitions.apply(state,f.actor(),new EvasionEvent.Perceived(ActorBodyAuthority.current(state,f.actor()),episode.id(),
                episode.observedAt(),f.origin(),destination,true),103);
        assertTrue(completion.revalidate(newThreat,new SimInstant(104)).isEmpty(),"the old destination cannot lead into newly observed danger");
        assertEquals("SAFETY_THREAT_OR_DESTINATION",completion.rejectionReason());
        assertEquals(state.inventory(),blocked.inventory());assertEquals(state.actorLocations(),blocked.actorLocations());
        assertTrue(state.combat().evasions().get(f.actor()).execution().isEmpty(),"a worker preview cannot acquire the actor");
        var accepted=new ModelEventDriver().apply(state,events,103);
        assertEquals(ActorActivityKind.SAFETY,accepted.actorExecutions().actors().get(f.actor()).current().orElseThrow().activityKind());
        assertEquals(state.inventory(),accepted.inventory());
        var codec=new FrontierWorldStateCodec();assertEquals(accepted,codec.decode(codec.encode(accepted)));
        assertTrue(completion.revalidate(accepted,new SimInstant(104)).isPresent(),"the next current review may retain the already useful leg");
    }
    @Test void unresolvedRoutesReturnToTheirOwnerWithoutLiveWorkerAcquisitionOrInventedMovement() throws Exception {
        var f=stairThreat();var action=EvasionProcess.at(f.actor(),102);var state=f.state();
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);
                var wakeBinding=PedestrianPlanningContinuations.bind(waits)) {
            var completion=planner.advice(state,action,new SimInstant(102)).orElseThrow().prepare();
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()),"private preparation cannot acquire a live route calculation");
            var publication=completion.revalidate(state,new SimInstant(103)).orElseThrow();
            var events=publication.prepare().get();
            assertTrue((routes.pendingCount() + routes.deferredCount())>0,"only the validated owning continuation acquires the external wait");
            assertTrue(events.stream().noneMatch(e->e.payload() instanceof ActorMovementStarted),"pending route evidence is not a walking permission");
        }
    }
    @Test void aNegativePreparedSearchCannotTurnIntoAnUnpreparedMovementWhenItsRouteFinishes() throws Exception {
        var f=stairThreat();var action=EvasionProcess.at(f.actor(),102);var state=f.state();
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);
                var wakeBinding=PedestrianPlanningContinuations.bind(waits)) {
            var completion=planner.advice(state,action,new SimInstant(102)).orElseThrow().prepare();
            completion.revalidate(state,new SimInstant(103)).orElseThrow();
            assertTrue((routes.pendingCount() + routes.deferredCount())>0,"accepted negative preparation still acquires its declared external dependency");
            for(int i=0;i<1000 && (routes.pendingCount() + routes.deferredCount())>0;i++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()),"the finite declared route really completed before the second delivery");
            var events=completion.revalidate(state,new SimInstant(104)).orElseThrow().prepare().get();
            assertTrue(events.stream().noneMatch(e->e.payload() instanceof EvasionEvent.Destination || e.payload() instanceof ActorMovementStarted),
                    "a completed external dependency needs fresh prepared destination validation, not a full new search during publication");
            assertTrue(events.stream().anyMatch(e->e.payload() instanceof ScheduleEffect.Rescheduled),"the addressed owner remains runnable");
        }
    }
    @Test void anAddressedRouteWakeResumesTheRetainedSearchInsteadOfRepeatingItsNegativeResult() throws Exception {
        var f=stairThreat();var initial=f.state();var episode=initial.combat().evasions().get(f.actor());
        var execution=initial.actorExecutions().next(f.actor(),ActorActivityKind.SAFETY,episode.id());
        var state=EvasionTransitions.apply(initial,f.actor(),new EvasionEvent.Started(f.actor(),episode.id(),execution),102);
        var action=EvasionProcess.at(f.actor(),103);
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);
                var wakeBinding=PedestrianPlanningContinuations.bind(waits)) {
            var completion=planner.advice(state,action,new SimInstant(103)).orElseThrow().prepare();
            var first=completion.revalidate(state,new SimInstant(104)).orElseThrow().prepare().get();
            assertTrue(first.stream().noneMatch(e->e.payload() instanceof ActorMovementStarted));
            assertTrue(waits.waitingCount()>0,"the exact external route wait really retained its continuation");
            for(int i=0;i<1000 && (routes.pendingCount() + routes.deferredCount())>0;i++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()));
            waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
            var resumed=planner.advice(state,action,new SimInstant(104)).orElseThrow().prepare();
            var events=resumed.revalidate(state,new SimInstant(104)).orElseThrow().prepare().get();
            assertTrue(events.stream().anyMatch(e->e.payload() instanceof EvasionEvent.Destination));
            assertTrue(events.stream().anyMatch(e->e.payload() instanceof ActorMovementStarted),"completed route evidence must lead to a fresh validated escape, not another cached negative wait");
        }
    }
    @Test void retainedIncidentScopeCannotBeReclassifiedFromTheResidentsCurrentHome() {
        var f=stairThreat();var state=f.state();var previous=state.combat().evasions().get(f.actor());
        var retainedHome=state.bootstrap().settlements().getLast().id();
        // A retained incident can outlive a resident's migration. Its declared
        // scope remains the old security owner's relationship, not today's home.
        var retained=new Evasion(previous.id(),previous.actor(),retainedHome,previous.threat(),previous.threatPosition(),
                previous.incidentPosition(),previous.observedAt(),previous.quietUntil(),previous.revision(),previous.execution(),previous.station());
        state=state.withChanges(FrontierWorldStateUpdate.begin().combat(state.combat().withEvasion(retained)));
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var action=EvasionProcess.at(f.actor(),102);
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,retainedHome),
                planner.advice(state,action,new SimInstant(102)).orElseThrow().executionOwner());
        var foreign=new Evasion(previous.id(),previous.actor(),state.bootstrap().hive().id(),previous.threat(),previous.threatPosition(),
                previous.incidentPosition(),previous.observedAt(),previous.quietUntil(),previous.revision(),previous.execution(),previous.station());
        var invalid=state.withChanges(FrontierWorldStateUpdate.begin().combat(state.combat().withEvasion(foreign)));
        assertThrows(IllegalArgumentException.class,()->planner.advice(invalid,action,new SimInstant(102)),
                "a declared non-settlement scope must fail before owner dispatch");
    }
    @Test void unrelatedMotionCannotInvalidateAChoiceAndQuietExpiryCannotPublishItsOldStart() {
        var f=stairThreat();var completion=prepare(f);var state=f.state();
        var other=state.bootstrap().settlements().getLast().residents().getFirst().id();
        var moved=state.withActorBody(other,state.actorLocations().get(other).body().offset(1,0,0));
        assertInstanceOf(ScheduledPreparation.Ready.class,completion.revalidate(moved,new SimInstant(103)).orElseThrow());
        var late=completion.revalidate(state,new SimInstant(state.combat().evasions().get(f.actor()).quietUntil())).orElseThrow().prepare().get();
        assertTrue(late.stream().anyMatch(e->e.payload() instanceof EvasionEvent.Ended));
        assertTrue(late.stream().noneMatch(e->e.payload() instanceof EvasionEvent.Started || e.payload() instanceof ActorMovementStarted));
    }
}
