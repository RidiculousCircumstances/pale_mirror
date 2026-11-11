package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.SecurityDispatch;
import java.util.*;

/** Guard-owned tactical choice, including a checked negative or route wait.
 * Checkpoints, equipment and physical effects
 * keep their existing owners; no old events or execution clocks cross publication. */
final class GuardProgressAdvice {
    private GuardProgressAdvice() { }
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
                var patrol=tacticalDuty(snapshot,action.subject());
                if(patrol.isEmpty())return Optional.empty();
                var duty=patrol.orElseThrow();var request=GuardPatrolProcess.tacticalOrder(snapshot,duty,at.ticks());
                if(request.isEmpty())return Optional.empty();
                FrontierWorldStateSupport.settlement(snapshot.bootstrap(),duty.home());
                var owner=CombatComposition.CAPABILITIES.require(duty.execution()).executionOwner(snapshot,duty.execution());
                return Optional.of(ScheduledAdvisory.owned(owner,ScheduledAdviceService.RESPONSIVE,()-> {
                    var order=request.orElseThrow();
                    var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(snapshot,duty.home(),List.of()).forActor(snapshot,duty.execution().actorId());
                    var position=PreparedMeleePosition.prepare(snapshot,order,knowledge,CombatComposition.CAPABILITIES.orders(snapshot,at.ticks()),at.ticks());
                    var selected=position.choice();
                    Optional<PedestrianPathProof> path=Optional.empty();
                    if(selected.station().isPresent())
                        path=Optional.of(PedestrianPathProof.from(knowledge.plannedBetween(order.actorPosition(),selected.station().orElseThrow())));
                    var prepared=path;
                    return new ScheduledAdvisory.Completion<>() {
                        private String rejection="NONE";
                        @Override public String rejectionReason(){return rejection;}
                        @Override public Optional<ScheduledWait<FrontierWorldState>> hold(FrontierWorldState current,SimInstant now) {
                            if(prepared.isPresent() || !position.awaitingRoutes() || now.compareTo(at)<0
                                    || !negativeStillHeld(current,snapshot.bootstrap(),duty,position,now.ticks())) return Optional.empty();
                            var bootstrap=current.bootstrap();long checkedAt=now.ticks();
                            // Contact expiry belongs to the retained SecurityReview clock,
                            // which withdraws/changes the exact response and wakes this duty.
                            // Route readiness is subscribed by the existing planning wrapper.
                            return Optional.of(ScheduledWait.passive(new ScheduledHold<>(action,Set.of(duty.id(),duty.home(),duty.execution().actorId()),
                                    later->negativeStillHeld(later,bootstrap,duty,position,checkedAt))));
                        }
                        private Optional<ScheduledPreparation> reject(String reason){rejection=reason;return Optional.empty();}
                        @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current,SimInstant now) {
                            rejection="NONE";
                            if(current.bootstrap()!=snapshot.bootstrap() || now.compareTo(at)<0)return reject("GUARD_BOOTSTRAP_TIME");
                            var next=tacticalDuty(current,action.subject());
                            if(next.isEmpty() || !next.orElseThrow().equals(duty))return reject("GUARD_CONTROL");
                            var currentOrder=GuardPatrolProcess.tacticalOrder(current,duty,now.ticks());
                            if(currentOrder.isEmpty() || !currentOrder.orElseThrow().target().equals(order.target()))return reject("GUARD_RESPONSE");
                            var fresh=currentOrder.orElseThrow();
                            var currentKnowledge=KnownPedestrianRouteKnowledge.forPublicJourney(current,duty.home(),List.of()).forActor(current,duty.execution().actorId());
                            if(prepared.isEmpty()) {
                                if(!position.acceptsNegative(current,fresh,currentKnowledge,CombatComposition.CAPABILITIES.orders(current,now.ticks()),now.ticks()))
                                    return reject("GUARD_NEGATIVE_INPUTS");
                                if(position.awaitingRoutes())return reject("GUARD_ROUTE_WAIT");
                                return Optional.of(new ScheduledPreparation.Ready(()->GuardPatrolProcess.selectedFailure(action,duty,fresh,selected,now.ticks(),
                                        current.bootstrap().ruleset().melee().sensingInterval())));
                            }
                            var proof=prepared.orElseThrow();
                            if(!proof.origin().equals(fresh.actorPosition()) || !currentKnowledge.supportsPath(proof)
                                    || !MeleePositions.acceptsPrepared(current,fresh,currentKnowledge,proof.destination(),now.ticks()))return reject("GUARD_POSITION_PATH");
                            return Optional.of(new ScheduledPreparation.Ready(()->GuardPatrolProcess.selectedTactical(duty,fresh,proof.destination(),now.ticks())));
                        }
                    };
                }));
            }
        };
    }
    private static boolean negativeStillHeld(FrontierWorldState state,FrontierBootstrap bootstrap,GuardDuty duty,
            PreparedMeleePosition position,long tick) {
        if(state.bootstrap()!=bootstrap || tacticalDuty(state,duty.id()).filter(duty::equals).isEmpty())return false;
        var order=GuardPatrolProcess.tacticalOrder(state,duty,tick);if(order.isEmpty())return false;
        var knowledge=KnownPedestrianRouteKnowledge.forPublicJourney(state,duty.home(),List.of()).forActor(state,duty.execution().actorId());
        return position.acceptsNegative(state,order.orElseThrow(),knowledge,CombatComposition.CAPABILITIES.orders(state,tick),tick);
    }
    /** Strict subset of GuardWorkProcess.progress's direct ON_DUTY branch.
     * A movement, pending effect, release, lost sword or different weapon method
     * goes through that family's existing interruption/equipment protocol. */
    private static Optional<GuardDuty> tacticalDuty(FrontierWorldState state,SubjectId id) {
        var duty=state.strategicPlans().guards().get(id);
        if(duty==null || duty.method()!=CombatMethod.MELEE || !SecurityDispatch.eligible(state,duty)
                || state.combat().maneuverOpen(id) || state.combat().pending().containsKey(id) || state.combat().ranged().unsettled(id)
                || GuardAuthority.equipmentPending(state,duty) || state.actorMovements().containsKey(duty.execution().actorId()))return Optional.empty();
        return Optional.of(duty);
    }
}
