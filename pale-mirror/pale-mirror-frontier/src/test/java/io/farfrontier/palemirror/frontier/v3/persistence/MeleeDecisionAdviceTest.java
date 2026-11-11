package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeleeDecisionAdviceTest {
    private static final WeaponProfile SWORD=new WeaponProfile("minecraft:iron_sword",6,13,3,1,CombatSkillId.SWORD);
    private static final ScheduledExecutionOwner OWNER=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:test"));
    private static CombatOrder order(int id){
        var execution=new ActorExecutionId(new SubjectId("resident:advice-"+id),ActorActivityKind.COURIER,new SubjectId("shipment:advice-"+id),1);
        var target=SurfaceAnchor.at(0,63,0);
        var enemy=new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(10,20),"pale_mirror:frontier_graybox");
        var profile=new CombatProfile(new CombatAttributes(50,50,50,50,50),Map.of(CombatSkillId.SWORD,100,CombatSkillId.EVASION,100,CombatSkillId.WEAPON_DEFENCE,100));
        var style=new CombatStyle(new CombatStyleId("test:advice"),"Advice",2200000,1,1,1,0,1,0,0,0);
        return new CombatOrder(execution,1,new SubjectId("item:advice-"+id),new CombatPartyId(OWNER.subject()),
                new CombatEnvelope(enemy,CombatEnvelope.Kind.SELF_DEFENCE,target,24),target,100,60,target.offset(3,0,0),UnitNavigationProfile.VILLAGER,
                Optional.empty(),style,profile,new CombatUse.Melee(CombatMethod.MELEE,CombatSkillId.SWORD,EnumSet.allOf(MeleeAttack.class),MeleeAttack.BASIC_CUT));
    }
    private static MeleeDecisionAdvice input(CombatState combat,CombatOrder order,long body,long target,long tick,double distance){
        return new MeleeDecisionAdvice(OWNER,combat,order,new ActorActuationId(new ActorBodyId(order.execution().actorId(),body),order.execution()),target,
                SWORD,new MeleeManeuvers.Facts(distance,0),tick,tick,MeleeRules.initial(),OptionalLong.empty(),EnumSet.allOf(MeleeManeuver.Kind.class),true);
    }
    @Test void replacementBodyRespawnedTargetExpiredResultAndRewoundClockCannotReuseAdvice(){
        var order=order(1);var state=CombatState.empty();var result=input(state,order,1,1,100,2.8).calculate();
        assertTrue(result.currentFor(input(state,order,1,1,101,2.81)),"ordinary movement within a tactical range must make progress");
        assertFalse(result.currentFor(input(state,order,2,1,101,2.8)));
        assertFalse(result.currentFor(input(state,order,1,2,101,2.8)));
        assertThrows(IllegalArgumentException.class,()->input(state,order,1,1,99,2.8),"an observation before its permission is invalid at capture");
        assertFalse(result.currentFor(input(state,order,1,1,101+2L*MeleeRules.initial().sensingInterval(),2.8)));
        assertFalse(result.currentFor(input(state,order,1,1,101,3.1)),"crossing contact range requires a fresh choice");
    }
    @Test void acceptedPendingStrikeOrNewReadinessCostInvalidatesAdviceButAnotherCombatantDoesNot(){
        var order=order(1);var state=CombatState.empty().observed(new CombatState.Armament(order.execution(),order.weapon(),SWORD));var request=input(state,order,1,1,100,2.8);var result=request.calculate();
        var strike=new MeleeStrike(order.owner(),order.revision(),request.observer(),order.target(),order.weapon(),new ItemCondition(250,0),SWORD,MeleeAttack.QUICK,1,101,100,order.profile(),List.of());
        assertFalse(result.currentFor(input(state.prepared(strike),order,1,1,101,2.8)));
        assertFalse(result.currentFor(input(state.spent(order.owner(),100,10,MeleeRules.initial()),order,1,1,101,2.8)));
        var foreign=order(2);
        assertTrue(result.currentFor(input(state.observed(new CombatState.Armament(foreign.execution(),foreign.weapon(),SWORD)),order,1,1,101,2.8)),
                "a publication for an unrelated combatant is not a global predecessor barrier");
    }
    @Test void aRecoveryDeadlineCrossingCannotRetainAnOldWaitRecommendation(){
        var order=order(1);var readyAt=101L;
        var state=new CombatState(Map.of(),Map.of(order.owner(),readyAt),Map.of(order.owner(),new CombatState.Armament(order.execution(),order.weapon(),SWORD)),Map.of(),Map.of(),Map.of(),Map.of());
        var result=input(state,order,1,1,100,2.8).calculate();
        assertEquals(MeleeDuelPolicy.Action.WAIT,result.choice().action());
        assertFalse(result.currentFor(input(state,order,1,1,readyAt,2.8)));
    }
    @Test void aNewHarmOrChangedPermissionCannotUseTheOldChoice(){
        var order=order(1);var state=CombatState.empty();var request=input(state,order,1,1,100,2.8);var result=request.calculate();
        var harmed=new MeleeDecisionAdvice(OWNER,state,order,request.observer(),1,SWORD,request.facts(),101,101,request.rules(),OptionalLong.of(101),request.allowed(),true);
        assertFalse(result.currentFor(harmed));
        var changed=new CombatOrder(order.execution(),2,order.weapon(),order.party(),order.engagement(),order.targetPosition(),order.observedAt(),order.lifetime(),
                order.actorPosition(),order.navigation(),order.station(),order.style(),order.profile(),order.use());
        assertFalse(result.currentFor(input(state,changed,1,1,101,2.8)));
        var foreignOwner=new MeleeDecisionAdvice(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:foreign")),state,order,request.observer(),1,SWORD,
                request.facts(),101,101,request.rules(),request.harmedAt(),request.allowed(),true);
        assertFalse(result.currentFor(foreignOwner));
    }
    @Test void renewedSightTimeDoesNotStarveAdviceButANewSwingDoes(){
        var order=order(1);var request=input(CombatState.empty(),order,1,1,100,2.8);
        var state=CombatState.empty().stance(new MeleeStance(request.observer(),order.target(),true,true,100,Optional.empty(),CombatThreatObservation.none()));
        var result=input(state,order,1,1,100,2.8).calculate();
        var renewed=state.stance(new MeleeStance(request.observer(),order.target(),true,true,101,Optional.empty(),CombatThreatObservation.none()));
        assertTrue(result.currentFor(input(renewed,order,1,1,101,2.81)));
        var swing=renewed.stance(new MeleeStance(request.observer(),order.target(),true,true,101,Optional.empty(),new CombatThreatObservation(101,-1,1)));
        assertTrue(result.currentFor(input(swing,order,1,1,101,2.81)),
                "a dated swing before its reaction threshold does not alter the chosen tactic; actual swing/range is rechecked");
        long reactsAt=101+CombatMechanics.reactionTicks(order.profile());
        var active=input(swing,order,1,1,reactsAt,2.81);
        assertEquals(Optional.of(MeleeDecisionAdvice.StanceChange.REACTION_TIME),result.input().stanceChange(active));
        assertFalse(result.currentFor(active),"crossing the defensive reaction threshold requires a fresh tactic");
    }
    @Test void techniqueOnlyObservationChangesDoNotDiscardTacticsButLostOpportunityDoes() {
        var order=order(1);var request=input(CombatState.empty(),order,1,1,100,2.8);
        var state=CombatState.empty().stance(new MeleeStance(request.observer(),order.target(),true,true,100,
                Optional.empty(),new CombatThreatObservation(-1,99,1)));
        var result=input(state,order,1,1,100,2.8).calculate();
        var refreshed=state.stance(new MeleeStance(request.observer(),order.target(),false,true,101,
                Optional.empty(),new CombatThreatObservation(-1,101,2)));
        assertTrue(result.currentFor(input(refreshed,order,1,1,101,2.8)),
                "holding and counter dates select the fresh weapon technique, not the cached tactical action");
        var revoked=refreshed.stance(new MeleeStance(request.observer(),order.target(),false,false,101,
                Optional.empty(),new CombatThreatObservation(-1,101,2)));
        assertEquals(Optional.of(MeleeDecisionAdvice.StanceChange.OPPORTUNITY),
                result.input().stanceChange(input(revoked,order,1,1,101,2.8)));
        assertFalse(result.currentFor(input(revoked,order,1,1,101,2.8)),
                "a changed opportunity still needs a new tactical calculation");
    }
    @Test void aDifferentObservedWeaponCannotReuseAnEarlierDuelRecommendation(){
        var request=input(CombatState.empty(),order(1),1,1,100,2.8);
        var replacement=new WeaponProfile("minecraft:diamond_sword",7,13,3,1,CombatSkillId.SWORD);
        var changed=new MeleeDecisionAdvice(request.owner(),request.combat(),request.order(),request.observer(),1,
                replacement,request.facts(),101,101,request.rules(),request.harmedAt(),request.allowed(),true);
        assertEquals(Optional.of(MeleeDecisionAdvice.Invalidation.WEAPON),request.calculate().invalidation(changed));
        assertFalse(request.calculate().currentFor(changed));
    }
    @Test void aPartnersNewFlankingReadinessRequiresNewEncounterArbitration(){
        var own=order(1);var partner=order(2);var rules=MeleeRules.initial();
        var state=CombatState.empty().enlisted(own,100,rules).enlisted(partner,100,rules);
        assertTrue(CombatFormation.pressureNeeded(state,own,100,rules));
        var result=input(state,own,1,1,100,2.8).calculate();
        var peer=new ActorActuationId(new ActorBodyId(partner.execution().actorId(),1),partner.execution());
        var ready=state.stance(new MeleeStance(peer,partner.target(),true,true,101,Optional.empty(),CombatThreatObservation.none()));
        assertFalse(CombatFormation.pressureNeeded(ready,own,101,rules));
        assertFalse(result.currentFor(input(ready,own,1,1,101,2.8)));
    }
    @Test void refreshingTheWaveDuringDeliveryDoesNotDiscardAStillLegalTacticalChoice(){
        var order=order(1);var rules=MeleeRules.initial();
        var state=CombatState.empty().enlisted(order,100,rules);
        var captured=input(state,order,1,1,100,2.8);
        var plan=state.engagements().get(CombatEngagement.Key.of(order));
        var wave=new CombatEngagement.Wave(order.targetPosition(),
                List.of(new CombatEngagement.Slot(captured.observer(),101,109,false)));
        var published=state.withEngagement(new CombatEngagement(plan.key(),plan.revision()+1,plan.anchor(),
                plan.axisX(),plan.axisZ(),plan.frameSince(),plan.participants(),plan.assemblySince(),Optional.of(wave)));
        assertFalse(plan.permits(order,captured.observer(),101,rules.engagements()));
        assertTrue(published.engagements().get(plan.key()).permits(order,captured.observer(),101,rules.engagements()));
        assertTrue(captured.calculate().currentFor(input(published,order,1,1,101,2.81)),
                "a wave grants only live strike admission; its publication cannot erase advice");
    }
}
