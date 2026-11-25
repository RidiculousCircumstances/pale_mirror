package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardProgressAdviceTest {
    private static final class Base { static final FrontierWorldState STATE=GuardDutyTest.armed(); }
    private record Fixture(FrontierWorldState state,GuardDuty duty,ScheduledAction action,CombatTarget target) { }
    private static Fixture fixture(boolean raised) {
        var state=Base.STATE;var duty=state.strategicPlans().guards().values().iterator().next();
        var actor=duty.execution().actorId();
        // Establish the ordinary retained patrol post before any threat exists.
        state=new ModelEventDriver().apply(state,GuardWorkProcess.progress(state,GuardContinuation.progress(duty.id(),21000),21000),21000);
        duty=state.strategicPlans().guards().get(duty.id());assertTrue(duty.mission().isPresent());
        var home=FrontierWorldStateSupport.settlement(state.bootstrap(),duty.home());
        var origin=DeclaredRouteFixtures.openStreet(state,home);
        state=state.withActorBody(actor,origin.standingBody());
        if(raised) {
            var cells=new ArrayList<Map.Entry<BlockPosition,NavigationObservation>>();
            for(int x=1;x<=6;x++)for(int z=-5;z<=5;z++) {
                cells.add(Map.entry(origin.support().offset(x,1,z),NavigationObservation.known(NavigationCell.SOLID)));
                for(int y=2;y<=4;y++)cells.add(Map.entry(origin.support().offset(x,y,z),NavigationObservation.known(NavigationCell.AIR)));
            }
            for(int from=0;from<cells.size();from+=128) {
                var batch=new HashMap<BlockPosition,NavigationObservation>();
                cells.subList(from,Math.min(from+128,cells.size())).forEach(e->batch.put(e.getKey(),e.getValue()));
                state=new NavigationGeometryObserved(state.navigationGeometry().revision(),batch).apply(state,NavigationGeometryObserved.OWNER);
            }
        }
        state=ActorBodyAuthority.demand(state,actor);var body=ActorBodyAuthority.current(state,actor);state=ActorBodyAuthority.running(state,body);
        var actuation=new ActorActuationId(body,duty.execution());
        var target=new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(66,19),"pale_mirror:frontier_graybox");
        var point=origin.offset(3,raised?1:0,0);
        state=SecurityTransitions.apply(state,duty.home(),new SecurityEvent.Incident(duty.home(),body,target,origin.support(),Optional.empty(),1),21001);
        state=SecurityTransitions.apply(state,duty.home(),new SecurityEvent.Seen(actuation,new SecurityState.Contact(duty.home(),target,point.support(),21002,1),origin.support()),21002);
        state=new SecurityResponsesAllocated(duty.home(),SecurityAllocation.prepare(SecurityAllocation.inputs(state,duty.home(),21002),21002),21002).apply(state,duty.home(),21002);
        state=CombatTransitions.apply(state,duty.id(),new CombatEvent.WeaponObserved(actuation,duty.weapon(),
                new WeaponProfile("minecraft:iron_sword",6,13,3,1,CombatSkillId.SWORD)),21002,CombatComposition.CAPABILITIES);
        return new Fixture(state,duty,GuardContinuation.progress(duty.id(),21003),target);
    }
    private static ScheduledAdvisory<FrontierWorldState> advice(Fixture f) {
        var planner=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner();
        var value=planner.advice(f.state(),f.action(),new SimInstant(21003)).orElseThrow();
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,f.duty().home()),value.executionOwner());
        assertEquals(ScheduledAdviceService.RESPONSIVE,value.executionService());
        assertEquals(ScheduledExecutionUrgency.COMBAT,value.executionUrgency());return value;
    }
    private static GuardMissionSelected selected(List<ProposedEvent> events) {
        return events.stream().map(ProposedEvent::payload).filter(GuardMissionSelected.class::isInstance).map(GuardMissionSelected.class::cast).findFirst().orElseThrow();
    }
    @Test void realContactCheckpointsReversiblePatrolBeforePreparingOneStrike() {
        var f=fixture(false);var state=f.state();var duty=f.duty();var actor=duty.execution().actorId();
        var move=new ActorMovement(duty.missionOrder(),21003,
                new ActorMovementContext.GuardMissionLeg(duty.id(),duty.revision()),duty.execution());
        state=ActorMovementProcess.reduceStarted(state,actor,new ActorMovementStarted(move));
        var body=ActorBodyAuthority.current(state,actor);var actuation=new ActorActuationId(body,duty.execution());
        var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),21003).orElseThrow();
        state=state.withChanges(FrontierWorldStateUpdate.begin().combat(state.combat().enlisted(order,21003,state.bootstrap().ruleset().melee())));
        state=CombatTransitions.apply(state,duty.id(),new CombatEvent.StanceObserved(
                new MeleeStance(actuation,f.target(),true,true,21003,Optional.empty(),CombatThreatObservation.none())),
                21003,CombatComposition.CAPABILITIES);
        assertFalse(CombatComposition.CAPABILITIES.require(duty.execution()).permitsApproach(state,move),
                "the patrol is not a combat route");
        var weapon=state.inventory().items().get(duty.weapon());
        var strike=new MeleeStrike(duty.id(),duty.revision(),actuation,f.target(),duty.weapon(),weapon.condition(),
                state.combat().armaments().get(duty.id()).profile(),MeleeAttack.BASIC_CUT,1,21004,21003,order.profile(),List.of());
        var id=new CommandId("test:patrol-contact");
        var command=new FrontierCommand(FrontierCommand.SCHEMA_VERSION,id,state.bootstrap().worldId(),Revision.ZERO,
                new SimInstant(21003),FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,CauseChain.root(id),new CombatEvent.Prepared(strike));
        var plan=FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).commandPlanner().plan(state,command);
        var accepted=assertInstanceOf(CommandPlan.Accepted.class,plan,plan.toString());
        assertInstanceOf(ActorMovementInterrupted.class,accepted.events().getFirst().payload());
        var following=new ModelEventDriver().apply(state,accepted.events(),21003);
        assertFalse(following.actorMovements().containsKey(actor));
        assertEquals(strike,following.combat().pending().get(duty.id()));
        assertEquals(state.actorLocations().get(actor).body(),following.actorLocations().get(actor).body(),
                "checkpointing cannot teleport or claim patrol arrival");
        var staleMove=new ActorMovement(move.order(),move.issuedAtTick(),
                new ActorMovementContext.GuardMissionLeg(duty.id(),duty.revision()+1),duty.execution());
        assertFalse(CombatComposition.CAPABILITIES.require(duty.execution()).permitsManeuverInterruption(state,staleMove,order),
                "a stale provider revision cannot become a contact interruption");
        var original=state;
        assertThrows(IllegalArgumentException.class,()->original.withChanges(
                FrontierWorldStateUpdate.begin().actorMovements(Map.of(actor,staleMove))),
                "the complete declaration is already rejected at its first state boundary");
    }
    @Test void postStrikeRecoveryCannotHoldAnOutdatedContactOrPreventTheNextIntercept(){
        var f=fixture(false);var state=f.state();var duty=f.duty();
        var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),21003).orElseThrow();
        var body=new ActorActuationId(ActorBodyAuthority.current(state,duty.execution().actorId()),duty.execution());
        var armament=state.combat().armaments().get(duty.id());var rules=state.bootstrap().ruleset().melee();
        var strike=new MeleeStrike(duty.id(),duty.revision(),body,f.target(),duty.weapon(),state.inventory().items().get(duty.weapon()).condition(),
                armament.profile(),MeleeAttack.OVERHEAD,1,20981,20980,order.profile(),List.of());
        var combat=state.combat().prepared(strike).completed(strike,21002,rules,MeleeOutcome.MISS)
                .stance(new MeleeStance(body,f.target(),true,true,21003,Optional.empty(),CombatThreatObservation.none()));
        state=state.withChanges(FrontierWorldStateUpdate.begin().combat(combat));
        assertTrue(combat.recovering(duty.id(),21003));assertTrue(MeleePositions.holding(state,order,21003));
        var released=combat.stance(new MeleeStance(body,f.target(),false,false,21003,Optional.empty(),CombatThreatObservation.none()));
        state=state.withChanges(FrontierWorldStateUpdate.begin().combat(released));
        assertFalse(MeleePositions.holding(state,order,21003),"a fresh loss of contact must release pursuit during weapon recovery");
        var changed=new Fixture(state,duty,f.action(),f.target());
        var events=advice(changed).prepare().revalidate(state,new SimInstant(21004)).orElseThrow().prepare().get();
        assertEquals(Optional.of(f.target()),selected(events).mission().response(),"the real guard continuation must select its next intercept");
        var following=new ModelEventDriver().apply(state,events,21004);
        assertEquals(released.nextAttack(),following.combat().nextAttack());
        assertEquals(state.actorLocations(),following.actorLocations(),"planning cannot move the body or grant arrival");
        var expired=state.withChanges(FrontierWorldStateUpdate.begin().combat(combat));
        assertFalse(MeleePositions.holding(expired,order,21003+3L*rules.sensingInterval()+1),"recovery cannot renew an expired observation");
    }
    @Test void outsideReachRequiresAnOwnedInterceptWhileRealContactNeverRequiresANewRoute(){
        var f=fixture(false);var state=f.state();
        var order=CombatComposition.CAPABILITIES.current(state,f.duty().execution(),21003).orElseThrow();
        var weapon=state.combat().armaments().get(order.owner()).profile();var rules=state.bootstrap().ruleset().melee();
        assertTrue(state.actorMovements().isEmpty());assertTrue(MeleeApproach.parent(state,order.execution()).isEmpty(),"a patrol bookmark cannot become a combat approach");
        assertTrue(MeleeTactics.opportunity(weapon,MeleeAttack.LUNGE,3.49,rules));
        assertFalse(MeleeApproach.permits(state,order,weapon,MeleeAttack.LUNGE,3.49,rules));
        assertTrue(MeleeApproach.permits(state,order,weapon,MeleeAttack.QUICK,2.8,rules));
        var events=advice(f).prepare().revalidate(state,new SimInstant(21004)).orElseThrow().prepare().get();
        var following=new ModelEventDriver().apply(state,events,21004);
        var fresh=CombatComposition.CAPABILITIES.current(following,f.duty().execution(),21004).orElseThrow();
        assertTrue(MeleeApproach.parent(following,fresh.execution()).isPresent(),"the retained intercept remains a legal parent after semantic arrival");
        assertTrue(MeleeApproach.permits(following,fresh,weapon,MeleeAttack.LUNGE,3.49,rules));
        assertFalse(MeleeApproach.permits(following,fresh,weapon,MeleeAttack.LUNGE,8,rules),"an owned route does not extend technique or damage reach");
        assertEquals(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,f.duty().home()),
                CombatComposition.CAPABILITIES.require(fresh.execution()).executionOwner(following,fresh.execution()));
    }
    @Test void unrelatedResidentMotionDoesNotDiscardThePositionAndFreshReductionCannotReuseTheOldAppointment() {
        var f=fixture(false);var completed=advice(f).prepare();
        var other=f.state().bootstrap().settlements().getLast().residents().getLast().id();
        var changed=f.state().withActorBody(other,f.state().actorLocations().get(other).body().offset(1,0,0));
        var publication=completed.revalidate(changed,new SimInstant(21004)).orElseThrow();assertInstanceOf(ScheduledPreparation.Ready.class,publication);
        var events=publication.prepare().get();var selection=selected(events);
        assertEquals(f.duty().revision(),selection.expectedRevision());
        var reduced=new ModelEventDriver().apply(changed,events,21004);
        assertEquals(Optional.of(f.target()),reduced.strategicPlans().guards().get(f.duty().id()).mission().orElseThrow().response());
        assertEquals(changed.inventory(),reduced.inventory());assertEquals(changed.actorLocations(),reduced.actorLocations(),"a position choice never moves a body");
        assertEquals(21004,reduced.combat().positions().get(f.duty().id()).atTick());
        assertEquals(reduced,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(reduced)));
        assertTrue(completed.revalidate(reduced,new SimInstant(21005)).isEmpty());assertEquals("GUARD_CONTROL",completed.rejectionReason());
    }
    @Test void aPreparedThreeDimensionalContactCannotHideLaterDamageOrAWithdrawnWeapon() {
        var f=fixture(true);var completion=advice(f).prepare();
        var events=completion.revalidate(f.state(),new SimInstant(21004)).orElseThrow().prepare().get();var point=selected(events).mission().station();
        var order=CombatComposition.CAPABILITIES.current(f.state(),f.duty().execution(),21004).orElseThrow();
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(f.state(),f.duty().home(),List.of()).forActor(f.state(),f.duty().execution().actorId());
        var route=knowledge.plannedBetween(order.actorPosition(),point);
        assertTrue(route.stream().anyMatch(p->p.y()!=order.actorPosition().y()),"the positive choice must actually cross the observed step");
        var damaged=f.state().recordPhysicalDelta(new PhysicalDelta(point.support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"fixture:tactical-contact-damaged"));
        assertTrue(completion.revalidate(damaged,new SimInstant(21004)).isEmpty());assertEquals("GUARD_POSITION_PATH",completion.rejectionReason());
        var sword=f.state().inventory().items().get(f.duty().weapon());
        var disarmed=f.state().withInventory(f.state().inventory().moveObservedItem(sword.id(),sword.custody(),new InventoryCustody.Player(new UUID(77,99))));
        assertTrue(completion.revalidate(disarmed,new SimInstant(21004)).isEmpty());assertEquals("GUARD_CONTROL",completion.rejectionReason());
        var replacement=FrontierWorldRuntimeDefinition.configuration(disarmed.bootstrap()).scheduledPlanner().advice(disarmed,f.action(),new SimInstant(21004)).orElseThrow().prepare();
        var next=replacement.revalidate(disarmed,new SimInstant(21004)).orElseThrow().prepare().get();
        assertTrue(next.stream().noneMatch(event->event.payload() instanceof GuardMissionSelected),"a disarmed guard cannot publish another patrol choice");
        assertTrue(next.stream().anyMatch(event->event.payload() instanceof GuardDutyEvent.Changed || event.payload() instanceof ScheduleEffect.Rescheduled),"the equipment owner must replace the weapon or wait for actual stock");
    }
    @Test void laterSpaceClaimOrExpiredContactCannotBeOverwrittenByThePreparedChoice() {
        var f=fixture(false);var completion=advice(f).prepare();
        var point=selected(completion.revalidate(f.state(),new SimInstant(21004)).orElseThrow().prepare().get()).mission().station();
        var peer=f.state().strategicPlans().guards().values().stream().filter(d->!d.id().equals(f.duty().id())).findFirst().orElseThrow();
        var order=CombatComposition.CAPABILITIES.current(f.state(),peer.execution(),21004).orElseThrow();
        var claimed=f.state().withChanges(FrontierWorldStateUpdate.begin().combat(f.state().combat().positioned(order,Optional.of(point),MeleePosition.Reason.RESERVED,21004,f.state().bootstrap().ruleset().melee())));
        assertTrue(completion.revalidate(claimed,new SimInstant(21004)).isEmpty());assertEquals("GUARD_POSITION_PATH",completion.rejectionReason());
        long expired=21002+f.state().bootstrap().ruleset().security().contactLifetime()+1;
        assertTrue(completion.revalidate(f.state(),new SimInstant(expired)).isEmpty());assertEquals("GUARD_RESPONSE",completion.rejectionReason());
    }
    @Test void routeWaitingCannotBecomeAnAbsentPositionOrAReadyPublication() throws Exception {
        var f=fixture(false);
        try(var ignored=PedestrianRoutePlanning.bind((geometry,start,target)->new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,List.of(),0,0,"fixture:pending-tactical-route"))) {
            var observations=PedestrianRoutePlanning.observe(()->advice(f).prepare());
            assertFalse(observations.requests().isEmpty());
            var wait=observations.result().hold(f.state(),new SimInstant(21004)).orElseThrow();
            assertEquals(f.action(),wait.proof().action(),"unfinished routing retains its actual due generation");
            assertTrue(wait.proof().stillHeld().test(f.state()));
            assertTrue(observations.result().revalidate(f.state(),new SimInstant(21004)).isEmpty(),
                    "route waiting grants neither a walking goal nor an exact-worker fallback");
        }
    }
    @Test void forgedActionOrFutureExecutionFailsBeforeOwnerDispatch() {
        var f=fixture(false);var planner=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap()).scheduledPlanner();
        assertThrows(IllegalArgumentException.class,()->planner.advice(f.state(),f.action(),new SimInstant(21002)));
        var forged=new ScheduledAction(new ScheduleId("schedule:forged-guard"),f.action().dueAt(),f.action().priority(),f.action().subject(),f.action().kind(),f.action().weight());
        assertThrows(IllegalArgumentException.class,()->planner.advice(f.state(),forged,new SimInstant(21003)));
    }
    @Test void actualKernelPublishesTheCheckedPositionWithoutEnteringABusyExactWorker() {
        var f=fixture(false);var base=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap());
        var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){throw new AssertionError("checked position entered the unavailable exact worker");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation preparation) {
                assertInstanceOf(ScheduledPreparation.Ready.class,preparation);
                return ScheduledActionPlanner.super.beginPreparation(preparation);
            }
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),f.state(),new SimInstant(21002),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(f.action()),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var result=engine.advanceTo(new SimInstant(21004),new WorkBudget(1,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,result.status().kind(),result.status().toString());
        var after=engine.canonicalState().state();
        assertEquals(Optional.of(f.target()),after.strategicPlans().guards().get(f.duty().id()).mission().orElseThrow().response());
        assertEquals(21003,after.combat().positions().get(f.duty().id()).atTick(),"publication uses this action's fresh kernel instant");
        assertEquals(f.state().inventory(),after.inventory());assertEquals(f.state().actorLocations(),after.actorLocations());
    }
    @Test void kernelRouteWaitResumesTheSameGuardActionAndNeverEntersTheExactWorker() throws Exception {
        var f=fixture(false);var base=FrontierWorldRuntimeDefinition.configuration(f.state().bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){throw new AssertionError("guard route wait entered exact preparation");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation p){assertInstanceOf(ScheduledPreparation.Ready.class,p);return ScheduledActionPlanner.super.beginPreparation(p);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),f.state(),new SimInstant(21002),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(f.action()),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var waits=new PedestrianPlanningWakeIndex();
        try(var routes=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(routes);var wakeBinding=PedestrianPlanningContinuations.bind(waits)) {
            var before=engine.canonicalState();
            var waiting=engine.advanceTo(new SimInstant(21004),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,waiting.status().kind(),waiting.status().toString());
            assertEquals(before.state(),engine.canonicalState().state(),"unfinished routing performs no tactical or movement transition");
            assertTrue(engine.retainsScheduledAction(f.action()));assertFalse(engine.hasPendingCalculation());
            assertTrue((routes.pendingCount() + routes.deferredCount())>0);assertTrue(waits.waitingCount()>0);
            for(int slice=0;slice<2000 && (routes.pendingCount() + routes.deferredCount())>0;slice++) routes.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK,()->true);
            assertEquals(0,(routes.pendingCount() + routes.deferredCount()),"the bounded declared query must reach an actual route result");
            waits.changed(routes.drainChanges(),PedestrianRoutePlanning::readFact);
            assertTrue(waits.ready(new SimInstant(21004),engine::retainsScheduledAction).contains(f.action()));
            assertTrue(engine.signalScheduledReadiness(f.action()),"route delivery must awaken the parked canonical action");
            waits.resumed(f.action(),f.action());
            var resumed=engine.advanceTo(new SimInstant(21004),new WorkBudget(1,1000));
            assertEquals(EngineStatus.Kind.ACTIVE,resumed.status().kind(),resumed.status().toString());
            assertEquals(Optional.of(f.target()),engine.canonicalState().state().strategicPlans().guards().get(f.duty().id()).mission().orElseThrow().response());
            assertEquals(f.state().actorLocations(),engine.canonicalState().state().actorLocations(),"a selected intercept is not a physical arrival");
            assertFalse(engine.retainsScheduledAction(f.action()),"accepted position must retire the old due generation");
        }
    }

    @Test void completedNoPathPublishesItsCurrentFailureWithoutReplanningOnTheWriter() throws Exception {
        var f=fixture(false);ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try(var ignored=PedestrianRoutePlanning.bind((geometry,start,target)->new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH,List.of(),1,1,"fixture:completed-no-path"))) {
            completed=advice(f).prepare();
        }
        var other=f.state().bootstrap().settlements().getLast().residents().getLast().id();
        var current=f.state().withActorBody(other,f.state().actorLocations().get(other).body().offset(1,0,0));
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,start,target)->{throw new AssertionError("negative publication started another route search");})) {
            var publication=completed.revalidate(current,new SimInstant(21004)).orElseThrow();
            assertInstanceOf(ScheduledPreparation.Ready.class,publication);
            var events=publication.prepare().get();
            var position=events.stream().map(ProposedEvent::payload).filter(CombatEvent.PositionPlanned.class::isInstance)
                    .map(CombatEvent.PositionPlanned.class::cast).findFirst().orElseThrow();
            assertTrue(position.station().isEmpty());assertEquals(MeleePosition.Reason.NO_PATH,position.reason());
            var after=new ModelEventDriver().apply(current,events,21004);
            assertEquals(21004,after.combat().positions().get(f.duty().id()).atTick());
            assertEquals(current.actorLocations(),after.actorLocations());assertEquals(current.inventory(),after.inventory());
        }
        var order=CombatComposition.CAPABILITIES.current(current,f.duty().execution(),21004).orElseThrow();
        var changed=current.recordPhysicalDelta(new PhysicalDelta(order.targetPosition().support().offset(0,1,0),PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"fixture:negative-contact-changed"));
        assertTrue(completed.revalidate(changed,new SimInstant(21004)).isEmpty(),"changed geometry must retire the completed negative evidence");
    }

    @Test void slicedManeuverRetainsItsRouteWaitAndAdmitsOnlyCurrentTerrain() throws Exception {
        var f=fixture(true);var state=f.state();long tick=21003;
        var order=CombatComposition.CAPABILITIES.current(state,f.duty().execution(),tick).orElseThrow();
        var actuation=new ActorActuationId(ActorBodyAuthority.current(state,order.execution().actorId()),order.execution());
        var request=new CombatEvent.ManeuverRequested(actuation,order.target(),order.actorPosition(),new MeleeManeuvers.Facts(8.8,0.2,false));
        var search=new CombatManeuverPreparation.Search(state,request,tick);
        CombatManeuverPreparation.Result result=null;boolean waited=false;
        var waits=new PedestrianPreparationWaitIndex();
        var key=new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,f.duty().home()),new CommandId("test:prepared-maneuver"));
        try(var planner=new CooperativePedestrianPlanner();var binding=PedestrianRoutePlanning.bind(planner)) {
            for(int slices=0;slices<2000 && result==null;slices++) {
                var step=PedestrianRoutePlanning.prepare(planner.readView(),waits.reads(key),()->search.advance(16));
                waits.retain(key,step);
                if(!step.observation().requests().isEmpty()) {
                    waited=true;assertTrue(step.observation().result().isEmpty(),"PLANNING suspends the same intention, never becomes NO_PATH");
                    var actor=order.execution().actorId();var location=state.actorLocations().get(actor);
                    var pose=new ActorDeparturePose(actuation.body(),new NavigationContact(location.supportingSurface(),
                            location.body().x()+.55,location.body().y(),location.body().z()+.5));
                    var changedPose=state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(
                            state.actorLocations(),actor,location.withPhysicalObservation(location.body(),location.condition(),Optional.of(pose)))));
                    assertTrue(KnownPedestrianRouteKnowledge.sameGeometryInputs(state,changedPose),"only this actor's contact changed");
                    assertFalse(search.geometryCurrent(changedPose),"the native continuation must discard this cursor before readdressing its route wait");
                    assertThrows(IllegalStateException.class,()->search.refresh(changedPose,tick+1));
                    var prior=step.observation().requests().getFirst();
                    assertFalse(prior.sameDemand(search.currentRequest(changedPose,prior)),"contact evidence is part of the demand scope");
                    waits.changed(step.acquire(waits.reads(key)),planner::readFact);
                    for(int n=0;n<100 && !waits.ready(key);n++) {
                        planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK*2);waits.changed(planner.drainChanges(),planner::readFact);
                    }
                    assertTrue(waits.ready(key),"a registered query must have an addressed next event");
                }
                result=step.observation().result().orElse(null);
            }
        }
        assertTrue(waited,"preparation="+result);assertNotNull(result);var prepared=result.command().orElseThrow(()->new AssertionError(resultReason(search)));
        var id=new CommandId("test:prepared-maneuver-admit");
        var command=new FrontierCommand(FrontierCommand.SCHEMA_VERSION,id,state.bootstrap().worldId(),Revision.ZERO,
                new SimInstant(tick),FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,CauseChain.root(id),prepared);
        var planner=FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).commandPlanner();
        var plan=assertInstanceOf(CommandPlan.Accepted.class,planner.plan(state,command));
        assertTrue(plan.events().stream().anyMatch(event->event.payload() instanceof CombatEvent.ManeuverSelected));
        assertEquals(state.actorLocations(),f.state().actorLocations(),"worker preparation cannot move a native or canonical body");
        var driver=new ModelEventDriver();var selectedState=driver.apply(state,plan.events(),tick);
        var maneuver=selectedState.combat().maneuvers().get(f.duty().id());assertNotEquals(MeleeManeuver.Kind.BLOCK,maneuver.kind());
        var launched=CombatTransitions.apply(selectedState,f.duty().id(),new CombatEvent.ManeuverLaunched(actuation,maneuver.attemptOrdinal()),tick+1,CombatComposition.CAPABILITIES);
        var continuation=GuardContinuation.progress(f.duty().id(),tick+2);
        var advice=FrontierWorldRuntimeDefinition.configuration(launched.bootstrap()).scheduledPlanner().advice(launched,continuation,new SimInstant(tick+2)).orElseThrow();
        assertEquals(ScheduledExecutionUrgency.COMBAT,advice.executionUrgency());var completed=advice.prepare();
        long expiry=tick+1+launched.bootstrap().ruleset().melee().maneuvers().travelTicks(maneuver.kind());
        assertTrue(completed.revalidate(launched,new SimInstant(expiry)).isEmpty(),"a delayed launch must become closure, never start an expired maneuver");
        var unrelated=f.state().bootstrap().settlements().getLast().residents().getLast().id();
        var other=launched.withActorBody(unrelated,launched.actorLocations().get(unrelated).body().offset(1,0,0));
        var ready=completed.revalidate(other,new SimInstant(tick+3)).orElseThrow();assertInstanceOf(ScheduledPreparation.Ready.class,ready);
        var moving=driver.apply(other,ready.prepare().get(),tick+3);var move=moving.actorMovements().get(order.execution().actorId());
        assertNotNull(move);assertEquals(tick+3,move.issuedAtTick());assertEquals(maneuver.order(),move.order());
        var departed=ActorBodyAuthority.released(moving,actuation.body());assertTrue(ActorExecutionCoordinator.coldAvailable(departed,order.execution().actorId()));
        assertTrue(completed.revalidate(departed,new SimInstant(tick+4)).isEmpty(),"a departed body cannot receive the old maneuver launch");
        var movementAction=ActorMovementProcess.progress(move,tick+4);
        var waiting=FrontierWorldRuntimeDefinition.configuration(departed.bootstrap()).scheduledPlanner().advice(departed,movementAction,new SimInstant(tick+4)).orElseThrow().prepare();
        var waitEvents=waiting.revalidate(departed,new SimInstant(tick+5)).orElseThrow().prepare().get();
        var stillCold=driver.apply(departed,waitEvents,tick+5);
        assertEquals(departed.actorLocations(),stillCold.actorLocations(),"COLD bookkeeping cannot execute a physical combat maneuver");
        assertEquals(move,stillCold.actorMovements().get(order.execution().actorId()));
        var departureAction=GuardContinuation.progress(f.duty().id(),tick+6);
        var departure=FrontierWorldRuntimeDefinition.configuration(stillCold.bootstrap()).scheduledPlanner().advice(stillCold,departureAction,new SimInstant(tick+6)).orElseThrow().prepare();
        var closedCold=driver.apply(stillCold,departure.revalidate(stillCold,new SimInstant(tick+7)).orElseThrow().prepare().get(),tick+7);
        assertFalse(closedCold.actorMovements().containsKey(order.execution().actorId()));
        assertFalse(closedCold.combat().maneuverOpen(f.duty().id()),"body departure releases the maneuver through its own continuation");
        var closingAction=GuardContinuation.progress(f.duty().id(),expiry);
        var closing=FrontierWorldRuntimeDefinition.configuration(moving.bootstrap()).scheduledPlanner().advice(moving,closingAction,new SimInstant(expiry)).orElseThrow().prepare();
        var observed=moving.withActorBody(order.execution().actorId(),order.actorPosition().offset(0,0,1).standingBody());
        var closure=closing.revalidate(observed,new SimInstant(expiry+2)).orElseThrow();
        var finished=driver.apply(observed,closure.prepare().get(),expiry+2);
        assertFalse(finished.actorMovements().containsKey(order.execution().actorId()));
        assertEquals(observed.actorLocations(),finished.actorLocations(),"maneuver closure uses the present body, never the preparation's checkpoint");
        assertEquals(expiry+2,finished.combat().maneuvers().get(f.duty().id()).closedAt());
        assertEquals(state.inventory(),finished.inventory(),"movement lifecycle cannot issue damage or weapon wear");
        assertEquals(finished,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(finished)));
        var staleBody=new ActorActuationId(new ActorBodyId(actuation.body().actorId(),actuation.body().physicalEpoch()+1),actuation.execution());
        var staleRequest=new CombatEvent.ManeuverRequested(staleBody,request.target(),request.origin(),request.facts());
        var stalePayload=new CombatEvent.ManeuverPrepared(staleRequest,prepared.kind(),prepared.route());
        var staleCommand=new FrontierCommand(FrontierCommand.SCHEMA_VERSION,id,state.bootstrap().worldId(),Revision.ZERO,
                new SimInstant(tick),FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,CauseChain.root(id),stalePayload);
        assertInstanceOf(CommandPlan.Rejected.class,planner.plan(state,staleCommand),"late completion from an old body cannot acquire movement");
        var before=state;
        assertThrows(IllegalArgumentException.class,()->CombatTransitions.apply(before,order.owner(),prepared,tick,CombatComposition.CAPABILITIES),
                "prepared command ingress must never become a retained reducer event");
        var obstacle=prepared.station().support().offset(0,1,0);
        var changed=new NavigationGeometryObserved(state.navigationGeometry().revision(),Map.of(obstacle,NavigationObservation.known(NavigationCell.SOLID)))
                .apply(state,NavigationGeometryObserved.OWNER);
        assertInstanceOf(CommandPlan.Rejected.class,planner.plan(changed,command),"a prepared proof never authorizes a newly blocked endpoint");
        assertFalse(search.geometryCurrent(changed));
    }
    @Test void bodyAdmissionReleasesTheExactPatrolCheckpointWaitWithoutAWorldGeometryChange() {
        var f=fixture(false);var duty=f.duty();long tick=21003;var actor=duty.execution().actorId();
        var movement=new ActorMovement(duty.missionOrder(),21000,new ActorMovementContext.GuardMissionLeg(duty.id(),duty.revision()),duty.execution());
        var state=f.state().withChanges(FrontierWorldStateUpdate.begin().actorMovements(Map.of(actor,movement)));
        var lease=new AmbientActorLease(actor,state.actorLocations().get(actor).body(),new SimInstant(tick),1,AmbientLeaseStatus.PREPARED,
                AmbientGoalKind.ACTOR_MOVEMENT,movement.order().legalStations().getFirst().standingBody());
        var leases=new LinkedHashMap<>(state.ambientLeases());leases.put(actor,lease);
        state=state.withChanges(FrontierWorldStateUpdate.begin().ambientLeases(leases));
        var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick).orElseThrow();
        var request=new CombatEvent.ManeuverRequested(new ActorActuationId(ActorBodyAuthority.current(state,actor),duty.execution()),
                order.target(),order.actorPosition(),new MeleeManeuvers.Facts(8.8,0.2,false));
        var search=new CombatManeuverPreparation.Search(state,request,tick);
        assertEquals(CombatManeuverPreparation.Disposition.CHECKPOINT_WAIT,search.advance(1).orElseThrow().disposition());
        assertTrue(search.checkpointCurrent(state,tick+1));
        var other=state.actorLocations().keySet().stream().filter(id->!id.equals(actor)).findFirst().orElseThrow();
        var unrelated=new LinkedHashMap<>(leases);unrelated.put(other,new AmbientActorLease(other,state.actorLocations().get(other).body(),
                new SimInstant(tick),1,AmbientLeaseStatus.CLOSED,AmbientGoalKind.PATROL,state.actorLocations().get(other).body()));
        assertTrue(search.checkpointCurrent(state.withChanges(FrontierWorldStateUpdate.begin().ambientLeases(unrelated)),tick+1),"another actor's admission is not this checkpoint dependency");
        leases.put(actor,new AmbientActorLease(actor,lease.handoffBody(),lease.handoffInstant(),lease.revision(),AmbientLeaseStatus.HOT,lease.goal(),lease.goalBody()));
        var admitted=state.withChanges(FrontierWorldStateUpdate.begin().ambientLeases(leases));
        assertSame(state.navigationGeometry(),admitted.navigationGeometry());
        assertFalse(search.checkpointCurrent(admitted,tick+1),"the exact HOT receipt must wake a parked maneuver even with identical geometry");
        var resumed=new CombatManeuverPreparation.Search(admitted,request,tick+1);
        assertNotEquals(CombatManeuverPreparation.Disposition.CHECKPOINT_WAIT,resumed.advance(1).map(CombatManeuverPreparation.Result::disposition).orElse(null));
        assertEquals(state.actorLocations(),admitted.actorLocations(),"readiness does not manufacture movement or arrival");
    }
    private static String resultReason(CombatManeuverPreparation.Search search) { return search.advance(1).map(CombatManeuverPreparation.Result::reason).orElse("unfinished"); }

    @Test void aFreshSightingDoesNotDiscardAStillLegalPreparedPositivePosition() {
        var f=fixture(false);var completed=advice(f).prepare();
        var order=CombatComposition.CAPABILITIES.current(f.state(),f.duty().execution(),21003).orElseThrow();
        var actuation=new ActorActuationId(ActorBodyAuthority.current(f.state(),f.duty().execution().actorId()),f.duty().execution());
        var refreshed=SecurityTransitions.apply(f.state(),f.duty().home(),new SecurityEvent.Seen(actuation,
                new SecurityState.Contact(f.duty().home(),f.target(),order.targetPosition().support(),21004,2),order.actorPosition().support()),21004);
        var result=completed.revalidate(refreshed,new SimInstant(21004)).orElseThrow(()->new AssertionError(completed.rejectionReason()));
        var after=new ModelEventDriver().apply(refreshed,result.prepare().get(),21004);
        assertEquals(Optional.of(f.target()),after.strategicPlans().guards().get(f.duty().id()).mission().orElseThrow().response());
        assertEquals(21004,after.combat().positions().get(f.duty().id()).atTick());
    }

    @Test void theKernelInterruptsItsActualPatrolAndThenChoosesTheResponseWithoutAnExactWorker() {
        var f=fixture(false);var actor=f.duty().execution().actorId();
        var move=new ActorMovement(f.duty().missionOrder(),21000,
                new ActorMovementContext.GuardMissionLeg(f.duty().id(),f.duty().revision()),f.duty().execution());
        var state=ActorMovementProcess.reduceStarted(f.state(),actor,new ActorMovementStarted(move));
        var base=FrontierWorldRuntimeDefinition.configuration(state.bootstrap());var actual=base.scheduledPlanner();
        var checked=new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s,ScheduledAction a){return actual.plan(s,a);}
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s,ScheduledAction a,SimInstant t){return actual.advice(s,a,t);}
            public ScheduledCalculation begin(FrontierWorldState s,ScheduledAction a,SimInstant t){throw new AssertionError("patrol handoff entered exact preparation");}
            public ScheduledCalculation beginPreparation(ScheduledPreparation p){assertInstanceOf(ScheduledPreparation.Ready.class,p);return ScheduledActionPlanner.super.beginPreparation(p);}
        };
        var engine=FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(),state,new SimInstant(21002),
                base.commandPlanner(),checked,base.reducer(),base.stateCodec(),base.projectionMapper(),base.limits(),List.of(f.action(),ActorMovementProcess.progress(move,21020)),
                base.transactionCommitter(),base.stateValidator(),base.executionMetrics(),base.kernelQuarantineReporter()));
        var interrupted=engine.advanceTo(new SimInstant(21004),new WorkBudget(1,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,interrupted.status().kind(),interrupted.status().toString());
        var checkpoint=engine.canonicalState().state();
        assertFalse(checkpoint.actorMovements().containsKey(actor));
        assertEquals(state.actorLocations(),checkpoint.actorLocations(),"interruption is a checkpoint, not patrol arrival");
        assertEquals(state.strategicPlans(),checkpoint.strategicPlans(),"interruption retains the exact post bookmark");
        var resumed=engine.advanceTo(new SimInstant(21006),new WorkBudget(1,1000));
        assertEquals(EngineStatus.Kind.ACTIVE,resumed.status().kind(),resumed.status().toString());
        assertEquals(Optional.of(f.target()),engine.canonicalState().state().strategicPlans().guards().get(f.duty().id()).mission().orElseThrow().response());
        assertEquals(state.inventory(),engine.canonicalState().state().inventory());
    }

    @Test void postSelectionYieldsItsCpuCursorAndWatchRecoveryKeepsTheOriginalDeadline() throws Exception {
        var state=Base.STATE;var duty=state.strategicPlans().guards().values().iterator().next();
        // The shared equipped fixture may already retain a post. Exercise a new
        // patrol selection, rather than its cheap departure/watch continuation.
        duty=new GuardDuty(duty.id(),duty.home(),duty.execution(),duty.weapon(),duty.source(),duty.phase(),duty.revision(),duty.method());
        state=state.withStrategicPlans(state.strategicPlans().withGuard(duty));
        var home=FrontierWorldStateSupport.settlement(state.bootstrap(),duty.home());
        state=state.withActorBody(duty.execution().actorId(),DeclaredRouteFixtures.openStreet(state,home).standingBody());
        var planner=FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var action=GuardContinuation.progress(duty.id(),21000);
        var work=planner.advice(state,action,new SimInstant(21000)).orElseThrow();
        assertEquals(ScheduledAdviceService.RESPONSIVE,work.executionService(),"ordinary patrol retains its independent reserve rights");
        assertEquals(ScheduledExecutionUrgency.ORDINARY,work.executionUrgency(),"peaceful post search is not a combat response");
        assertTrue(work.advance().isEmpty(),"actual post geometry must yield before finishing its whole search");
        ScheduledAdvisory.Completion<FrontierWorldState> completed=null;
        // Even when the prefix consumes every CPU grant, the nested service
        // flood must get the single guaranteed step, rather than its parent.
        try(var revoked=PreparationSliceBudget.bind(()->false)) {
            for(int turn=0;turn<100000 && completed==null;turn++)completed=work.advance().orElse(null);
        }
        assertNotNull(completed,"the same bounded computation must eventually choose a post");
        var other=state.bootstrap().settlements().getLast().residents().getLast().id();
        state=state.withActorBody(other,state.actorLocations().get(other).body().offset(1,0,0));
        List<ProposedEvent> events;
        try(var forbidden=PedestrianRoutePlanning.bind((geometry,start,target)->{throw new AssertionError("post publication searched again");})) {
            events=completed.revalidate(state,new SimInstant(21009)).orElseThrow().prepare().get();
        }
        var driver=new ModelEventDriver();state=driver.apply(state,events,21009);
        duty=state.strategicPlans().guards().get(duty.id());long clock=21010;
        state=driver.apply(state,GuardWorkProcess.progress(state,GuardContinuation.progress(duty.id(),clock),clock),clock);
        var actor=duty.execution().actorId();
        for(int turn=0;turn<16 && state.actorMovements().containsKey(actor);turn++) {
            var movement=state.actorMovements().get(actor);
            clock=Math.max(clock+1,movement.coldTravel().map(TimedKnownRoute::arrivalTick).orElse(clock+1));
            state=driver.apply(state,ActorMovementProcess.plan(state,ActorMovementProcess.progress(movement,clock),clock),clock);
        }
        assertFalse(state.actorMovements().containsKey(actor));
        var watchAction=GuardContinuation.progress(duty.id(),clock+1);
        var watch=planner.advice(state,watchAction,new SimInstant(clock+1)).orElseThrow().prepare();
        long published=clock+5;
        state=driver.apply(state,watch.revalidate(state,new SimInstant(published)).orElseThrow().prepare().get(),published);
        var watching=state.strategicPlans().guards().get(duty.id()).mission().orElseThrow();
        assertEquals(published+state.bootstrap().ruleset().security().watchTicks(),watching.watchUntil());
        var codec=new FrontierWorldStateCodec();state=codec.decode(codec.encode(state));
        var waiting=GuardContinuation.progress(duty.id(),watching.watchUntil()-1);
        var deadline=planner.advice(state,waiting,waiting.dueAt()).orElseThrow().prepare();
        var retained=deadline.revalidate(state,waiting.dueAt()).orElseThrow().prepare().get();
        assertEquals(watching.watchUntil(),assertInstanceOf(ScheduleEffect.Rescheduled.class,retained.getFirst().payload()).replacement().dueAt().ticks());
        assertTrue(deadline.revalidate(state,new SimInstant(watching.watchUntil())).isEmpty(),"an expired watch cannot be published as another wait");
    }

}
