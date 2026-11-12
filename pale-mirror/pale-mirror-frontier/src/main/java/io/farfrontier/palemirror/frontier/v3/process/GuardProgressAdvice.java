package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Patrol, response, checkpoint and return choices share one owner-local preparation.
 * Initial staffing retains its separate migration work. */
final class GuardProgressAdvice {
    private GuardProgressAdvice() { }
    private record Clock(boolean watchingDone, boolean searchPauseDone, boolean searchSightingMatches, boolean beforeImpact) { }
    /** Observation refresh alone does not retire a still-legal positive station.
     * Current contact/expiry predicates and the tactical check validate the new sight. */
    private record Role(ActorExecutionId execution, long revision, SubjectId weapon, CombatPartyId party,
            CombatEnvelope engagement, SurfaceAnchor actor, UnitNavigationProfile navigation,
            Optional<SurfaceAnchor> station, CombatStyle style, CombatProfile profile, CombatUse use) {
        static Role of(CombatOrder order) {
            return new Role(order.execution(),order.revision(),order.weapon(),order.party(),order.engagement(),order.actorPosition(),
                    order.navigation(),order.station(),order.style(),order.profile(),order.use());
        }
    }
    private record Control(BodyPosition rawBody, BodyPosition asOfBody, ActorLifeStatus life, ActorKind kind,
            UnitNavigationProfile navigation, ActorExecution execution, Optional<AmbientActorLease> ambient,
            Optional<FencedRecoveryBinding> body, boolean sceneOwned, Optional<ActorMovement> movement,
            Optional<BodyPosition> checkpoint, Optional<MeleeStrike> strike, Optional<SecurityState.Response> response,
            Optional<Role> role, Optional<CombatTarget> preparingTarget, boolean contact, boolean investigating,
            boolean retainedTarget, boolean redirect, boolean holding, boolean deferred, boolean blocked,
            Optional<MeleePosition> position, Clock clock, List<ProtectedTarget> obligations, List<GuardDuty> peers,
            Optional<ActorDeparturePose> departurePose,boolean needsAmmunition) {
        static Control capture(FrontierWorldState state, GuardDuty duty, long tick) {
            var actor=duty.execution().actorId(); var location=state.actorLocations().get(actor);
            var movement=Optional.ofNullable(state.actorMovements().get(actor));
            var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick);
            var strike=Optional.ofNullable(state.combat().pending().get(duty.id()));
            boolean patrol=strike.isEmpty();
            var response=state.security().response(duty.id());
            var mission=duty.mission();
            return new Control(location.body(),patrol?ActorMovementProjection.bodyAt(state,actor,tick):location.body(),location.condition().status(),location.kind(),
                    location.navigationProfile(),state.actorExecutions().actors().get(actor),Optional.ofNullable(state.ambientLeases().get(actor)),
                    Optional.ofNullable(state.fencedRecovery().current().get(ActorBodyId.recoveryBindingId(actor))),
                    ActorExecutionCoordinator.sceneOwns(state,actor),movement,
                    patrol?movement.flatMap(move->ActorMovementInterruptionPlanner.checkpoint(state,move,tick)):Optional.empty(),strike,response,
                    patrol?order.map(Role::of):Optional.empty(),patrol?Optional.empty():order.map(CombatOrder::target),
                    patrol && GuardResponse.contact(state,duty,tick).isPresent(),patrol && GuardResponse.investigating(state,duty,tick),
                    patrol && GuardResponse.targetRetained(state,duty),patrol && GuardResponse.redirect(state,duty,tick),
                    patrol && order.filter(o->CombatPositioning.holding(state,o,tick)).isPresent(),
                    patrol && order.filter(o->state.combat().deferred(o,tick)).isPresent(),
                    patrol && movement.filter(move->move.context() instanceof ActorMovementContext.GuardMissionLeg)
                            .filter(move->GuardPatrolProcess.motionBlocked(state,duty,move,tick)).isPresent(),
                    patrol?Optional.ofNullable(state.combat().positions().get(duty.id())):Optional.empty(),
                    new Clock(patrol && mission.filter(m->m.watchUntil()>0 && tick>=m.watchUntil()).isPresent(),
                            patrol && mission.flatMap(GuardMission::search).filter(search->search.pauseUntil()>0 && tick>=search.pauseUntil()).isPresent(),
                            patrol && mission.flatMap(GuardMission::search).filter(search->sighting(state,duty).filter(contact->contact.revision()==search.sightingRevision()).isPresent()).isPresent(),
                            strike.filter(value->tick<value.impactAt(state.bootstrap().ruleset().melee())).isPresent()),
                    patrol?ProtectionObligations.read(state,duty.home()):List.of(),patrol?GuardEquipment.in(state,duty.home()):List.of(),location.departurePose(),
                    GuardAmmunition.needsSupply(state,duty));
        }
    }
    private record Geometry(Optional<PedestrianGeometryRevision> revision, ServiceBoundaryComposition.RestrictionInputs restrictions) {
        static Geometry capture(FrontierWorldState state, KnownPedestrianRouteKnowledge knowledge, Set<TerrainColumn> columns,
                Set<PedestrianGeometryRevision.Region> regions) {
            if(columns.isEmpty())return new Geometry(Optional.empty(),new ServiceBoundaryComposition.RestrictionInputs(Map.of()));
            return new Geometry(Optional.of(knowledge.geometry().regionalRevision().orElseThrow().restrictedTo(regions)),
                    ServiceBoundaryComposition.restrictionInputs(state,columns));
        }
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action) {
                throw new IllegalArgumentException("guard planning requires its execution instant");
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state,ScheduledAction action,SimInstant at) {
                return GuardWorkProcess.progress(state,action,at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
                if(!action.equals(GuardContinuation.progress(action.subject(),action.dueAt().ticks())) || at.compareTo(action.dueAt())<0)
                    throw new IllegalArgumentException("foreign or future guard preparation");
                var maneuverDuty=snapshot.strategicPlans().guards().get(action.subject());
                if(maneuverDuty!=null && snapshot.combat().maneuverOpen(maneuverDuty.id())) {
                    var owner=CombatComposition.CAPABILITIES.require(maneuverDuty.execution()).executionOwner(snapshot,maneuverDuty.execution());
                    return Optional.of(CombatManeuverProcess.advice(owner,ScheduledAdviceService.RESPONSIVE,GuardContinuation.urgency(snapshot,maneuverDuty),
                            snapshot,action,maneuverDuty.execution(),at,state->maneuverDuty.equals(state.strategicPlans().guards().get(maneuverDuty.id()))));
                }
                var pending=rangedWait(snapshot,action,at);
                if(pending.isPresent())return pending;
                var delegated=GuardEquipmentMovementAdvice.capture(snapshot,action,at);
                if(delegated.isPresent())return delegated;
                var equipment=GuardEquipmentSelectionAdvice.capture(snapshot,action,at);
                if(equipment.isPresent())return equipment;
                var execution=GuardEquipmentProgressAdvice.capture(snapshot,action,at);
                if(execution.isPresent())return execution;
                var ammunition=GuardAmmunitionSelectionAdvice.capture(snapshot,action,at);
                if(ammunition.isPresent())return ammunition;
                var admitted=patrolDuty(snapshot,action.subject()); if(admitted.isEmpty())return Optional.empty();
                return Optional.of(patrolAdvice(snapshot,action,at,admitted.orElseThrow(),state->true));
            }
        };
    }
    static ScheduledAdvisory<FrontierWorldState> patrolAdvice(FrontierWorldState snapshot,ScheduledAction action,SimInstant at,
            GuardDuty duty,java.util.function.Predicate<FrontierWorldState> admission) {
        var owner=CombatComposition.CAPABILITIES.require(duty.execution()).executionOwner(snapshot,duty.execution());
        var calculation=new GuardPatrolProcess.Preparation();
        var urgency=GuardContinuation.urgency(snapshot,duty);
        return ScheduledAdvisory.sliced(owner,ScheduledAdviceService.RESPONSIVE,urgency,()-> {
            var observed=PedestrianRoutePlanning.observe(calculation.reads(),()->GuardPatrolProcess.advance(snapshot,action,duty,at.ticks(),calculation));
            calculation.reads(observed.reads());
            if(observed.result().isEmpty())return Optional.empty();
            var prepared=observed.result().orElseThrow(); var decision=prepared.decision();
            var sight=decision.requiresSighting()?sighting(snapshot,duty):Optional.<SecurityState.Contact>empty();
            var columns=prepared.columns(); var regions=new HashSet<PedestrianGeometryRevision.Region>();
            for(var column:columns)for(int dx:new int[]{-4,0,4})for(int dz:new int[]{-4,0,4})
                regions.add(new PedestrianGeometryRevision.Region((column.x()+dx)>>4,(column.z()+dz)>>4));
            var footprint=Set.copyOf(regions);
            boolean needsKnowledge=!columns.isEmpty() || !observed.reads().completedReads().isEmpty() || prepared.position().isPresent();
            var knowledge=needsKnowledge?KnownPedestrianRouteKnowledge.forPublicJourney(snapshot,duty.home(),List.of()).forActor(snapshot,duty.execution().actorId()):null;
            var captured=Control.capture(snapshot,duty,at.ticks()); var terrain=Geometry.capture(snapshot,knowledge,columns,footprint);
            var reads=observed.reads().completedReads(); boolean pending=!observed.requests().isEmpty();
            return Optional.of(new ScheduledAdvisory.Completion<FrontierWorldState>() {
                private String rejection="NONE";
                @Override public String rejectionReason(){return rejection;}
                private Optional<ScheduledPreparation> reject(String reason){rejection=reason;return Optional.empty();}
                private boolean current(FrontierWorldState state,long tick) {
                    if(state.bootstrap()!=snapshot.bootstrap() || patrolDuty(state,duty.id()).filter(duty::equals).isEmpty()) {
                        rejection="GUARD_CONTROL"; return false;
                    }
                    if(!admission.test(state)) {rejection="GUARD_AMMUNITION_INPUTS";return false;}
                    var control=Control.capture(state,duty,tick);
                    if(!captured.equals(control)) {
                        rejection=captured.contact()!=control.contact() || !captured.response().equals(control.response())
                                || captured.investigating()!=control.investigating()?"GUARD_RESPONSE":"GUARD_INPUTS";
                        return false;
                    }
                    if(decision.requiresSighting() && !sight.equals(sighting(state,duty))) {rejection="GUARD_RESPONSE";return false;}
                    var currentKnowledge=needsKnowledge?KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId()):null;
                    if(!terrain.equals(Geometry.capture(state,currentKnowledge,columns,footprint))) {rejection="GUARD_POSITION_PATH";return false;}
                    for(var read:reads) {
                        var query=read.query();
                        if(!read.matches(currentKnowledge.routeRequest(query.start(),query.target(),query.extent()))) {rejection="GUARD_POSITION_PATH";return false;}
                    }
                    if(prepared.position().isPresent()) {
                        var position=prepared.position().orElseThrow();var order=CombatComposition.CAPABILITIES.current(state,duty.execution(),tick).orElseThrow();
                        if(position.choice().station().isPresent()) {
                            if(!position.acceptsPositive(state,order,currentKnowledge,tick)) {
                                rejection="GUARD_POSITION_PATH";return false;
                            }
                        } else if(!position.acceptsNegative(state,order,currentKnowledge,CombatComposition.CAPABILITIES.orders(state,tick),tick)) {
                            rejection="GUARD_NEGATIVE_INPUTS";return false;
                        }
                    }
                    return true;
                }
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState state,SimInstant now) {
                    if(!pending || now.compareTo(at)<0 || !current(state,now.ticks()))return Optional.empty();
                    long checkedAt=now.ticks();
                    // Contact expiry is owned by SecurityReview. Movement arrival,
                    // body/goal changes and the addressed route result wake this same action.
                    return Optional.of(ScheduledWait.passive(ScheduledHold.untimed(action,Set.of(duty.id(),duty.home(),duty.execution().actorId()),
                            later->current(later,checkedAt))));
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {
                    if(state.bootstrap()!=snapshot.bootstrap() || now.compareTo(at)<0)return reject("GUARD_BOOTSTRAP_TIME");
                    if(!decision.validAt(now.ticks()))return reject("GUARD_CLOCK");
                    if(!current(state,now.ticks()))return Optional.empty();
                    if(pending)return reject("GUARD_ROUTE_WAIT");
                    rejection="NONE";
                    return Optional.of(new ScheduledPreparation.Ready(()->decision.events(state,action,duty,now.ticks())));
                }
            });
        });
    }
    private static Optional<SecurityState.Contact> sighting(FrontierWorldState state,GuardDuty duty) {
        return state.security().response(duty.id()).map(response->state.security().contacts().get(response.contact()));
    }
    private record RangedWait(GuardDuty duty,Optional<RangedShot> shot,Optional<RangedSupply> supply) {
        static Optional<RangedWait> capture(FrontierWorldState state,SubjectId id) {
            var duty=state.strategicPlans().guards().get(id);
            // Match the progress prefix before consulting vitality or releasing
            // custody. A possibly-applied native effect still owns settlement.
            if(duty==null || state.combat().maneuverOpen(id) || state.combat().pending().containsKey(id)
                    || !state.combat().ranged().unsettled(id))return Optional.empty();
            return Optional.of(new RangedWait(duty,Optional.ofNullable(state.combat().ranged().pending().get(id)),
                    Optional.ofNullable(state.combat().ranged().supplies().get(id))));
        }
    }
    private static Optional<ScheduledAdvisory<FrontierWorldState>> rangedWait(FrontierWorldState snapshot,ScheduledAction action,SimInstant at) {
        var selected=RangedWait.capture(snapshot,action.subject());if(selected.isEmpty())return Optional.empty();
        var duty=selected.orElseThrow().duty();var owner=CombatComposition.CAPABILITIES.require(duty.execution()).executionOwner(snapshot,duty.execution());
        return Optional.of(ScheduledAdvisory.owned(owner,ScheduledAdviceService.RESPONSIVE,GuardContinuation.urgency(snapshot,duty),()->{
            var control=RangedWait.capture(snapshot,duty.id());
            var proof=ScheduledHold.<FrontierWorldState>untimed(action,Set.of(duty.id(),duty.execution().actorId(),duty.home()),
                    state->state.bootstrap()==snapshot.bootstrap() && control.equals(RangedWait.capture(state,duty.id())));
            return new ScheduledAdvisory.Completion<FrontierWorldState>() {
                @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState state,SimInstant now) {
                    return now.compareTo(at)>=0 && proof.current(state,now)?Optional.of(ScheduledWait.passive(proof)):Optional.empty();
                }
                @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState state,SimInstant now) {return Optional.empty();}
                @Override public String rejectionReason(){return "GUARD_RANGED_EFFECT_WAIT";}
            };
        }));
    }
    /** Exact direct patrol/windup subset of GuardWorkProcess.progress. No equipment
     * or ammunition discovery is silently admitted through this conditional capability. */
    private static Optional<GuardDuty> patrolDuty(FrontierWorldState state,SubjectId id) {
        var duty=state.strategicPlans().guards().get(id);
        if(duty==null || state.combat().maneuverOpen(id))return Optional.empty();
        if(state.combat().pending().containsKey(id))return Optional.of(duty);
        if(!SecurityDispatch.eligible(state,duty) || state.combat().ranged().unsettled(id) || GuardAuthority.equipmentPending(state,duty))return Optional.empty();
        var movement=state.actorMovements().get(duty.execution().actorId());
        return movement==null || movement.context() instanceof ActorMovementContext.GuardMissionLeg?Optional.of(duty):Optional.empty();
    }
}
