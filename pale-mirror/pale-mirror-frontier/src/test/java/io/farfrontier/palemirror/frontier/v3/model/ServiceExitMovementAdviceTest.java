package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ServiceExitMovementAdviceTest {
    private static final class Base { static final FrontierWorldState STATE=GuardDutyTest.armed(); }
    private record Fixture(FrontierWorldState state,ActorMovement movement,ScheduledAction action,ServicePointId point,SubjectId other) { }
    private static Fixture fixture(boolean retained) {
        var state=retained?Base.STATE:FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:service-exit-advice"),421));
        var home=state.bootstrap().settlements().getFirst();
        // The standalone visitor belongs to a different settlement from the
        // service point; clearance belongs to the declared host, not residence.
        var host=retained?home:state.bootstrap().settlements().getLast();
        var duty=retained?state.strategicPlans().guards().values().iterator().next():null;
        var actor=retained?duty.execution().actorId():home.residents().getFirst().id();
        var point=ServiceBoundaryComposition.declaration(state,FrontierWorldState.depotId(host.id())).identity();
        var geometry=ServiceBoundaryComposition.geometry(state,point);
        state=state.withActorBody(actor,geometry.station().standingBody());
        ActorMovement movement;
        if(retained)movement=ResourceAccessClearance.select(state,point.containerId(),duty.execution(),21001).orElseThrow();
        else {
            var targets=KnownServiceExitNavigation.exitStations(state,host.id(),point.containerId(),actor,geometry.station());
            assertFalse(targets.isEmpty());
            var order=new MovementOrder(actor,actor,0,21002,targets.subList(0,Math.min(targets.size(),MovementOrder.MAX_LEGAL_STATIONS)),
                    TraversalCapability.PEDESTRIAN,MovementOrder.ArrivalPolicy.ANY_DECLARED_STATION);
            movement=new ActorMovement(order,21001,new ActorMovementContext.ServiceExit(point),state.actorExecutions().next(actor,ActorActivityKind.SERVICE_EXIT,actor));
        }
        state=ActorMovementProcess.reduceStarted(state,actor,new ActorMovementStarted(movement));
        var other=(retained?state.bootstrap().settlements().getLast():home).residents().getLast().id();
        return new Fixture(state,movement,ActorMovementProcess.progress(movement,21002),point,other);
    }
    private static ScheduledAdvisory<FrontierWorldState> advice(Fixture f) {
        var result=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner().advice(f.state(),f.action(),new SimInstant(21002)).orElseThrow();
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,f.point().settlementId()),result.executionOwner());
        return result;
    }
    private static List<ProposedEvent> publish(ScheduledAdvisory.Completion<FrontierWorldState> completion,FrontierWorldState state,long tick) {
        return completion.revalidate(state,new SimInstant(tick)).orElseThrow(()->new AssertionError(completion.rejectionReason())).prepare().get();
    }
    private static ActorMovementColdAdvanced advanced(List<ProposedEvent> events) {
        return events.stream().map(ProposedEvent::payload).filter(ActorMovementColdAdvanced.class::isInstance)
                .map(ActorMovementColdAdvanced.class::cast).findFirst().orElseThrow();
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void outgoingPermissionSurvivesForeignMotionAndArrivalKeepsItsDeadlineAndCaller(boolean retained) throws Exception {
        var f=fixture(retained);var completion=advice(f).prepare();
        var current=f.state().withActorBody(f.other(),f.state().actorLocations().get(f.other()).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("service exit publication searched again");})) {
            events=publish(completion,current,21009);
        }
        assertTrue(advanced(events).plannedRoute().isPresent());assertEquals(21009,advanced(events).atTick());
        var driver=new ModelEventDriver();var travelling=driver.apply(current,events,21009);
        var movement=travelling.actorMovements().get(f.action().subject());var travel=movement.coldTravel().orElseThrow();
        assertEquals(21009,travel.departedAtTick());assertEquals(current.inventory(),travelling.inventory());
        assertEquals(current.actorLocations(),travelling.actorLocations(),"departure grants no arrival");
        var codec=new FrontierWorldStateCodec();travelling=codec.decode(codec.encode(travelling));
        var planner=FrontierWorldRuntimeDefinition.configuration(travelling.bootstrap()).scheduledPlanner();
        var due=ActorMovementProcess.progress(movement,travel.arrivalTick());
        var arrival=planner.advice(travelling,due,new SimInstant(travel.arrivalTick())).orElseThrow().prepare();
        assertEquals(travel.arrivalTick(),travelling.actorMovements().get(f.action().subject()).coldTravel().orElseThrow().arrivalTick());
        var finished=driver.apply(travelling,publish(arrival,travelling,travel.arrivalTick()+3),travel.arrivalTick()+3);
        assertEquals(travel.route().getLast().standingBody(),finished.actorLocations().get(f.action().subject()).body());
        long clock=travel.arrivalTick()+3;
        // One declared journey can checkpoint several overlapping service
        // boundaries before it reaches a legal semantic goal.
        for(int turn=0;turn<16 && finished.actorMovements().containsKey(f.action().subject());turn++) {
            var following=finished.actorMovements().get(f.action().subject());
            clock=Math.max(clock+1,following.coldTravel().map(TimedKnownRoute::arrivalTick).orElse(clock+1));
            var next=ActorMovementProcess.progress(following,clock);
            var prepared=planner.advice(finished,next,new SimInstant(clock)).orElseThrow().prepare();
            finished=driver.apply(finished,publish(prepared,finished,clock),clock);
        }
        assertFalse(finished.actorMovements().containsKey(f.action().subject()));
        assertTrue(f.movement().order().arrivedAt(finished.actorLocations().get(f.action().subject()).supportingSurface()));
        assertEquals(retained?Optional.of(f.movement().executionId()):Optional.empty(),finished.actorExecutions().actors().get(f.action().subject()).current());
        assertEquals(current.inventory(),finished.inventory());
    }
    @Test void newlyClaimedDestinationAndPhysicalCustodyRejectTheFormerVacancyProof() {
        var f=fixture(false);var completion=advice(f).prepare();
        var target=advanced(publish(completion,f.state(),21003)).plannedRoute().orElseThrow().route().getLast();
        var occupied=f.state().withActorBody(f.other(),target.standingBody());
        assertTrue(completion.revalidate(occupied,new SimInstant(21003)).isEmpty());
        assertEquals("MOVEMENT_INPUTS",completion.rejectionReason());
        assertTrue(completion.revalidate(ActorBodyAuthority.demand(f.state(),f.action().subject()),new SimInstant(21003)).isEmpty());
        assertTrue(completion.revalidate(f.state().withActorBody(f.action().subject(),f.state().actorLocations().get(f.action().subject()).body().offset(1,0,0)),
                new SimInstant(21003)).isEmpty());
    }
    @Test void aNewDistantServiceDemandCannotInvalidateAStillLegalSelectedClearance() throws Exception {
        var f=fixture(true);var home=f.state().humanPopulation().resident(f.other()).settlementId();
        var pantry=CommunalDiningPlan.initialFoodStorage(f.state().bootstrap(),home);
        var stocked=AutomaticStationProductionTest.supply(f.state(),f.state().inventory().containers().get(pantry),"minecraft:bread",8,"exit-foreign-food");
        var point=ServiceBoundaryComposition.geometry(stocked,ServiceBoundaryComposition.declaration(stocked,pantry).identity());
        stocked=stocked.withActorBody(f.other(),point.station().standingBody());
        var basis=new Fixture(stocked,f.movement(),f.action(),f.point(),f.other());
        var completion=advice(basis).prepare();
        var meal=ResidentMealProcess.selectSourceAtYield(stocked,f.other(),102000).orElseThrow();
        var changed=ResidentMealProcess.reduceStarted(stocked,f.other(),meal);
        assertTrue(ServiceAccessCapabilities.current(changed,pantry).stream().anyMatch(d->d.readyToEnter() || d.physicallyAdmitted()),
                "the foreign activity must actually change the clearance query's former global service mask");
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("foreign service demand caused a writer search");})) {
            events=publish(completion,changed,102001);
        }
        assertTrue(advanced(events).plannedRoute().isPresent());assertEquals(102001,advanced(events).atTick());
    }
    @Test void aCompletedNegativeExitDoesNotSearchAgainAndLocalGeometryRetiresItsProof() throws Exception {
        var f=fixture(false);ScheduledAdvisory.Completion<FrontierWorldState> completion;
        try(var noPath=PedestrianRoutePlanning.bind((geometry,from,to)->new PedestrianRouteResult(
                PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"test:completed-exit-no-path"))) {
            completion=advice(f).prepare();
        }
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,from,to)->{throw new AssertionError("negative exit was recomputed on writer");})) {
            assertInstanceOf(ScheduleEffect.Rescheduled.class,publish(completion,f.state(),21005).getFirst().payload());
        }
        var target=f.movement().order().legalStations().getFirst();
        var changed=f.state().recordPhysicalDelta(new PhysicalDelta(target.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"test:exit-negative-geometry-changed"));
        assertTrue(completion.revalidate(changed,new SimInstant(21005)).isEmpty());
    }
    @Test void theKernelKeepsTheSameStandaloneActionAcrossActualRouteReadinessWithoutAnExactWorker() throws Exception {
        var f=fixture(false);var base=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){throw new AssertionError("service exit entered exact worker");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation p){assertInstanceOf(ScheduledPreparation.Ready.class,p);return ScheduledActionPlanner.super.beginPreparation(p);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),f.state(),new SimInstant(21001),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(f.action()),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);var wake=PedestrianPlanningContinuations.bind(waits)) {
            var waiting=engine.advanceTo(new SimInstant(21002),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,waiting.status().kind(),waiting.status().toString());
            assertEquals(f.state(),engine.canonicalState().state());assertTrue(engine.retainsScheduledAction(f.action()));
            assertFalse(engine.hasPendingCalculation());assertTrue(waits.waitingCount()>0);assertTrue((routes.pendingCount() + routes.deferredCount())>0);
            for(int slice=0;slice<2000 && (routes.pendingCount() + routes.deferredCount())>0;slice++)routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()));waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
            assertTrue(waits.ready(new SimInstant(21002),engine::retainsScheduledAction).contains(f.action()));
            assertTrue(engine.signalScheduledReadiness(f.action()));waits.resumed(f.action(),f.action());
            var resumed=engine.advanceTo(new SimInstant(21002),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,resumed.status().kind(),resumed.status().toString());
            assertTrue(engine.canonicalState().state().actorMovements().get(f.action().subject()).coldTravel().isPresent());
            assertFalse(engine.retainsScheduledAction(f.action()));
        }
    }
}
