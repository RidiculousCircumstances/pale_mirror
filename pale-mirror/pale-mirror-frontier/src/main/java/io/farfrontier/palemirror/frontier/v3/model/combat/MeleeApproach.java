package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.CombatComposition;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.Optional;

/** The exact registered navigation parent used by both admission and native guidance. */
public final class MeleeApproach {
    public static Optional<MovementOrder> parent(FrontierWorldState state,ActorExecutionId execution){
        var movement=state.actorMovements().get(execution.actorId());
        if(movement!=null){
            if(movement.coldTravel().isPresent() || !movement.executionId().equals(execution)
                    || !CombatComposition.CAPABILITIES.require(execution).permitsApproach(state,movement))return Optional.empty();
            return Optional.of(movement.order());
        }
        return ActorExecutionComposition.CAPABILITIES.require(execution.activityKind()).navigationOrder(state,execution)
                .or(()->CombatComposition.CAPABILITIES.require(execution).approachOrder(state,execution));
    }
    /** Extra technique range is usable only while its necessary locomotion is actually owned. */
    public static boolean permits(FrontierWorldState state,CombatOrder order,WeaponProfile weapon,MeleeAttack attack,double distance,MeleeRules rules){
        return MeleeTactics.opportunity(weapon,attack,distance,rules)
                && (distance<=CombatMechanics.reach(weapon,attack) || attack.guidesApproach() && parent(state,order.execution()).isPresent());
    }
    private MeleeApproach(){}
}
