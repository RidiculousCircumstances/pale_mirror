package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.SecurityDispatch;
import java.util.*;

/** Guard-owned positive tactical choice. Checkpoints, equipment and physical effects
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
                    var selected=CombatPositioning.plan(snapshot,order,knowledge,CombatComposition.CAPABILITIES.orders(snapshot,at.ticks()),at.ticks(),Set.of());
                    Optional<PedestrianPathProof> path=Optional.empty();
                    if(selected.station().isPresent())
                        path=Optional.of(PedestrianPathProof.from(knowledge.plannedBetween(order.actorPosition(),selected.station().orElseThrow())));
                    var prepared=path;
                    return new ScheduledAdvisory.Completion<>() {
                        private String rejection="NONE";
                        @Override public String rejectionReason(){return rejection;}
                        private Optional<ScheduledPreparation> reject(String reason){rejection=reason;return Optional.empty();}
                        @Override public Optional<ScheduledPreparation> revalidate(FrontierWorldState current,SimInstant now) {
                            rejection="NONE";
                            if(current.bootstrap()!=snapshot.bootstrap() || now.compareTo(at)<0)return reject("GUARD_BOOTSTRAP_TIME");
                            var next=tacticalDuty(current,action.subject());
                            if(next.isEmpty() || !next.orElseThrow().equals(duty))return reject("GUARD_CONTROL");
                            var currentOrder=GuardPatrolProcess.tacticalOrder(current,duty,now.ticks());
                            if(currentOrder.isEmpty() || !currentOrder.orElseThrow().target().equals(order.target()))return reject("GUARD_RESPONSE");
                            // Negative and external-route waits keep the exact current owner.
                            // No bounded search result is promoted to a permanent refusal.
                            if(prepared.isEmpty())return Optional.of(()->()->GuardWorkProcess.progress(current,action,now.ticks()));
                            var proof=prepared.orElseThrow();var fresh=currentOrder.orElseThrow();
                            var currentKnowledge=KnownPedestrianRouteKnowledge.forPublicJourney(current,duty.home(),List.of()).forActor(current,duty.execution().actorId());
                            if(!proof.origin().equals(fresh.actorPosition()) || !currentKnowledge.supportsPath(proof)
                                    || !MeleePositions.acceptsPrepared(current,fresh,currentKnowledge,proof.destination(),now.ticks()))return reject("GUARD_POSITION_PATH");
                            return Optional.of(new ScheduledPreparation.Ready(()->GuardPatrolProcess.selectedTactical(duty,fresh,proof.destination(),now.ticks())));
                        }
                    };
                }));
            }
        };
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
