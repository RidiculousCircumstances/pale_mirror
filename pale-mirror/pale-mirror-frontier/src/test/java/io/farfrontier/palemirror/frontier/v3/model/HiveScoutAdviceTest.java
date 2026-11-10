package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HiveScoutAdviceTest {
    private record Fixture(FrontierWorldState state,Bioform scout,ScheduledAction action) { }
    private static Fixture fixture() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:owned-scout-preparation"),91L));
        var hive = state.bootstrap().hive();
        var scout = hive.bioforms().stream().filter(Bioform::isScout)
                .filter(s -> HivePhysiologySupport.initiallyDeployed(hive,s)).findFirst().orElseThrow();
        if (HiveScoutPatrolProcess.active(state,scout.id()).isEmpty())
            state = HiveScoutPatrolProcess.reduceStarted(state,state.bootstrap().hive().id(),HiveScoutPatrolProcess.start(state,scout.id()));
        return new Fixture(state,scout,HiveScoutPatrolProcess.patrol(scout.id(),1,100));
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> choice(Fixture f) {
        var planner = FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner();
        var advice = planner.advice(f.state(),f.action(),new SimInstant(100)).orElseThrow();
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.HIVE,f.scout().hiveId()),advice.executionOwner());
        return advice.prepare();
    }
    @Test void independentResidentMotionDoesNotInvalidateTheHiveLegAndTheActualAdvanceSurvivesRecovery() {
        var f=fixture();var completed=choice(f);var state=f.state();
        assertNotEquals(state.actorLocations().get(f.scout().id()).supportingSurface(),HiveScoutPatrolProcess.journey(state,f.scout().id()).target());
        var resident=state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var foreign=state.withActorBody(resident,state.actorLocations().get(resident).body().offset(1,0,0));
        long searches=HiveGroundNavigation.scoutRouteStatistics().searches();
        var preparation=completed.revalidate(foreign,new SimInstant(101)).orElseThrow();
        assertInstanceOf(ScheduledPreparation.Ready.class,preparation);
        var events=preparation.prepare().get();assertTrue(events.stream().anyMatch(e -> e.payload() instanceof ScoutPatrolAdvanced));
        var advanced=new ModelEventDriver().apply(foreign,events,101);
        assertEquals(searches,HiveGroundNavigation.scoutRouteStatistics().searches(),"fresh planning and actual reduction must not repeat a prepared search");
        assertEquals(foreign.actorLocations().get(resident),advanced.actorLocations().get(resident));
        assertEquals(HiveScoutPatrolProcess.journey(state,f.scout().id()).target(),advanced.actorLocations().get(f.scout().id()).supportingSurface());
        assertEquals(state.inventory(),advanced.inventory());
        assertEquals(advanced,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(advanced)));
        assertTrue(completed.revalidate(advanced,new SimInstant(102)).isEmpty(),"an obsolete leg cannot move the newer journey again");
        assertEquals("SCOUT_CONTROL",completed.rejectionReason());
    }
    @Test void aRetainedChoiceRestoresItsPositivePathAfterOtherQueriesEvictTheSharedMemo() {
        var f=fixture();var completed=choice(f);var state=f.state();var ground=KnownPedestrianGround.forFrontier(state);
        // More independent positive queries than the bounded shared memo can
        // retain; these are geometry reads, never movements of the actual scout.
        for(int x=-480;x<-400;x++) {
            var point=ground.at(x,-480);assertNotNull(point);
            HiveGroundNavigation.scoutRoute(state,f.scout(),point,point);
        }
        long searches=HiveGroundNavigation.scoutRouteStatistics().searches();
        var events=completed.revalidate(state,new SimInstant(101)).orElseThrow().prepare().get();
        var advanced=new ModelEventDriver().apply(state,events,101);
        assertEquals(HiveScoutPatrolProcess.journey(state,f.scout().id()).target(),advanced.actorLocations().get(f.scout().id()).supportingSurface());
        assertEquals(searches,HiveGroundNavigation.scoutRouteStatistics().searches(),"publication after eviction reuses the retained complete choice");
    }
    @Test void laterPhysicalCustodyCannotPublishAColdBodyMove() {
        var f=fixture();var completed=choice(f);var physical=ActorBodyAuthority.demand(f.state(),f.scout().id());
        assertFalse(ActorExecutionCoordinator.coldAvailable(physical,f.scout().id()));
        assertTrue(completed.revalidate(physical,new SimInstant(101)).isEmpty());
        assertEquals("SCOUT_PHYSICAL_CUSTODY",completed.rejectionReason());
        var planner=FrontierWorldRuntimeDefinition.configuration(physical.bootstrap()).scheduledPlanner();
        assertTrue(planner.advice(physical,f.action(),new SimInstant(101)).isEmpty());
        assertTrue(HiveScoutPatrolProcess.plan(physical,f.action()).stream().noneMatch(e -> e.payload() instanceof ScoutPatrolAdvanced));
    }
    @Test void aCompletedPathCannotHideCurrentUnknownPhysicalDamage() {
        var f=fixture();var state=f.state();var target=HiveScoutPatrolProcess.journey(state,f.scout().id()).target();
        var origin=state.actorLocations().get(f.scout().id()).supportingSurface();
        var retained=HiveGroundNavigation.prepareScoutRoute(state,f.scout(),origin,target);var completed=choice(f);
        var changed=state.recordPhysicalDelta(new PhysicalDelta(target.support(),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"fixture:scout-support-withdrawn"));
        assertFalse(retained.remember(changed));
        assertTrue(completed.revalidate(changed,new SimInstant(101)).isEmpty());assertEquals("SCOUT_GEOMETRY",completed.rejectionReason());
        assertThrows(HiveGroundNavigation.RouteUnavailable.class,()->HiveGroundNavigation.scoutRoute(changed,f.scout(),origin,target));
        assertEquals(target,HiveGroundNavigation.scoutRoute(state,f.scout(),origin,target).getLast(),"later input cannot poison the retained predecessor");
    }
    @Test void foreignRoleForgedIdentityAndFutureDeadlineFailBeforeOwnerDispatch() {
        var f=fixture();var planner=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner();
        assertThrows(IllegalArgumentException.class,()->planner.advice(f.state(),f.action(),new SimInstant(99)));
        var forged=new ScheduledAction(new ScheduleId("schedule:forged-scout-1"),f.action().dueAt(),0,f.scout().id(),f.action().kind(),1);
        assertThrows(IllegalArgumentException.class,()->planner.advice(f.state(),forged,new SimInstant(100)));
        var defender=f.state().bootstrap().hive().bioforms().stream().filter(Bioform::isDefender).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class,()->planner.advice(f.state(),HiveScoutPatrolProcess.patrol(defender.id(),1,100),new SimInstant(100)));
    }
}
