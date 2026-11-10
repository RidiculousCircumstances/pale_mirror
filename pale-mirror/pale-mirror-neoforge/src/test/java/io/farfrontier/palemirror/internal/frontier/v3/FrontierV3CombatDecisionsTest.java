package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3CombatDecisionsTest {
    private static MeleeDecisionAdvice input(int id){
        var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT,new SubjectId("settlement:batch"));
        var execution=new ActorExecutionId(new SubjectId("resident:batch-"+id),ActorActivityKind.COURIER,new SubjectId("shipment:batch-"+id),1);
        var point=SurfaceAnchor.at(0,63,0);var enemy=new CombatTarget(CombatTarget.Kind.PLAYER,new UUID(30,40),"pale_mirror:frontier_graybox");
        var profile=new CombatProfile(new CombatAttributes(50,50,50,50,50),Map.of(CombatSkillId.SWORD,100,CombatSkillId.EVASION,100,CombatSkillId.WEAPON_DEFENCE,100));
        var style=new CombatStyle(new CombatStyleId("test:batch"),"Batch",2200000,1,1,1,0,1,0,0,0);
        var order=new CombatOrder(execution,1,new SubjectId("item:batch-"+id),new CombatPartyId(owner.subject()),new CombatEnvelope(enemy,CombatEnvelope.Kind.SELF_DEFENCE,point,24),
                point,100,60,point.offset(3,0,0),UnitNavigationProfile.VILLAGER,Optional.empty(),style,profile,
                new CombatUse.Melee(CombatMethod.MELEE,CombatSkillId.SWORD,EnumSet.allOf(MeleeAttack.class),MeleeAttack.BASIC_CUT));
        return new MeleeDecisionAdvice(owner,CombatState.empty(),order,new ActorActuationId(new ActorBodyId(execution.actorId(),1),execution),1,
                new WeaponProfile("minecraft:iron_sword",6,13,3,1,CombatSkillId.SWORD),MeleeAttack.QUICK,new MeleeManeuvers.Facts(2.8,0),100,100,
                MeleeRules.initial(),OptionalLong.empty(),EnumSet.allOf(MeleeManeuver.Kind.class),true);
    }
    @Test void aFullFacilityDoesNotRetainAHiddenQueueOrPreventLaterAdmission(){
        var inbox=new FrontierV3CombatDecisions();var input=input(1);
        assertTrue(inbox.recommendation(input).isEmpty());inbox.capture(input);
        inbox.flush((owner,work)->Optional.empty());
        // The next actual sensing pass retries; no ghost pending token survived refusal.
        inbox.capture(input);
        inbox.flush((owner,work)->Optional.of(CompletableFuture.completedFuture(work.stream().map(java.util.function.Supplier::get).toList())));
        inbox.poll(101,101);assertTrue(inbox.recommendation(input).isPresent());
        inbox.poll(101+2L*input.rules().sensingInterval(),101+2L*input.rules().sensingInterval());assertTrue(inbox.recommendation(input).isEmpty());inbox.capture(input);
    }
    @Test void sameEncounterBatchesFightersButNeitherQueuesAgainNorPublishesAnAction(){
        var inbox=new FrontierV3CombatDecisions();var a=input(1);var b=input(2);
        var future=new CompletableFuture<List<MeleeDecisionAdvice.Recommendation>>();
        inbox.capture(a);inbox.capture(b);
        inbox.flush((owner,work)->{
            assertEquals(a.owner(),owner);assertEquals(2,work.size());return Optional.of(future);
        });
        inbox.capture(a);inbox.capture(b);assertTrue(inbox.recommendation(a).isEmpty());assertTrue(inbox.recommendation(b).isEmpty());
        inbox.flush((owner,work)->{fail("unfinished encounter must not acquire another batch");return Optional.empty();});
        future.complete(List.of(a.calculate(),b.calculate()));inbox.poll(101,101);
        assertTrue(inbox.recommendation(a).isPresent());assertTrue(inbox.recommendation(b).isPresent());
        assertTrue(a.combat().pending().isEmpty());assertTrue(b.combat().pending().isEmpty());
    }
    @Test void epochClosureCancelsOutstandingRecommendationsAndANewEpochStartsEmpty(){
        var input=input(1);var old=new FrontierV3CombatDecisions();var future=new CompletableFuture<List<MeleeDecisionAdvice.Recommendation>>();
        old.capture(input);old.flush((owner,work)->Optional.of(future));old.close();
        assertTrue(future.isCancelled());assertFalse(future.complete(List.of(input.calculate())));
        var next=new FrontierV3CombatDecisions();next.poll(101,101);assertTrue(next.recommendation(input).isEmpty());
    }
    @Test void failedComputationIsExplicitInsteadOfAnInfiniteEmptyWait(){
        var inbox=new FrontierV3CombatDecisions();inbox.capture(input(1));
        inbox.flush((owner,work)->Optional.of(CompletableFuture.failedFuture(new IllegalStateException("fixture:combat-failure"))));
        var failure=assertThrows(CompletionException.class,()->inbox.poll(101,101));
        assertEquals("fixture:combat-failure",failure.getCause().getMessage());
    }
    @Test void completedFightersCanActWhileTheNextCaptureWindowHasDifferentFighters(){
        var inbox=new FrontierV3CombatDecisions();var first=input(1);
        for(int i=1;i<=32;i++)inbox.capture(input(i));
        inbox.flush((owner,work)->Optional.of(CompletableFuture.completedFuture(work.stream().map(java.util.function.Supplier::get).toList())));
        inbox.poll(101,101);
        assertTrue(inbox.readyExecutions().contains(first.order().execution()),"completion delivery must not depend on another full roster rotation");
        for(int i=33;i<=64;i++)inbox.capture(input(i));
        assertTrue(inbox.recommendation(first).isPresent());
        assertFalse(inbox.readyExecutions().contains(first.order().execution()),"one recommendation is consumed once");
        inbox.flush((owner,work)->{
            assertEquals(32,work.size());
            assertTrue(work.stream().map(java.util.function.Supplier::get).noneMatch(value->value.input().order().execution().equals(first.order().execution())),
                    "applying a result cannot occupy the next capture window");
            return Optional.empty();
        });
    }
    @Test void physicalTimeExpiresAdviceEvenWhenTheSimulationClockIsWaiting(){
        var inbox=new FrontierV3CombatDecisions();var input=input(1);inbox.capture(input);
        inbox.flush((owner,work)->Optional.of(CompletableFuture.completedFuture(work.stream().map(java.util.function.Supplier::get).toList())));
        inbox.poll(100,100+2L*input.rules().sensingInterval()+1);
        assertTrue(inbox.readyExecutions().isEmpty());
        assertTrue(inbox.recommendation(input).isEmpty());
    }
    @Test void completionBetweenSensingIntervalsIsAvailableWithoutAnotherCapture(){
        var inbox=new FrontierV3CombatDecisions();var input=input(1);
        var future=new CompletableFuture<List<MeleeDecisionAdvice.Recommendation>>();
        inbox.capture(input);inbox.flush((owner,work)->Optional.of(future));
        inbox.poll(100,100);assertTrue(inbox.readyExecutions().isEmpty());
        future.complete(List.of(input.calculate()));inbox.poll(101,101);
        var current=new MeleeDecisionAdvice(input.owner(),input.combat(),input.order(),input.observer(),1,input.weapon(),input.attack(),
                new MeleeManeuvers.Facts(2.81,0),101,101,input.rules(),input.harmedAt(),input.allowed(),true);
        assertTrue(inbox.recommendation(current).isPresent(),"consume on the next owner turn while the capture interval is still closed");
        assertTrue(inbox.recommendation(current).isEmpty(),"readiness notification cannot duplicate a recommendation");
    }
}
