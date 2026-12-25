package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Component crash/race evidence; native hand-to-ground evidence belongs to the live scenario. */
class EquipmentActorReturnRecoveryTest {
    private static final WorldId WORLD=new WorldId("test:actor-return");
    private static final SubjectId HOME=new SubjectId("town:home"),PERSON=new SubjectId("resident:guard"),DUTY=new SubjectId("duty:guard"),STORE=new SubjectId("container:store"),ITEM=new SubjectId("item:sword");
    private static final CanonicalOwnerId SECURITY=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME);
    private static final CanonicalOwnerId EQUIPMENT=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.EXACT_CUSTODY,ITEM);
    private record Basis(GuardRecruitmentState home,ExactEquipmentState item) { }
    private static Basis basis() {
        var source=new ShipmentEndpoint.Storage(HOME,STORE,SurfaceAnchor.at(1,63,0),Optional.empty(),SurfaceAnchor.at(1,63,0));
        var stored=new ExactItemStack(ITEM,HOME,"minecraft:iron_sword",1,new InventoryCustody.ContainerSlot(STORE,0),new ItemCondition(250,17));
        var economy=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,HOME);
        var resident=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.ACTOR_EXECUTION,PERSON);
        var offer=new GuardRecruitmentOffer(SECURITY,new OwnerOperationId(economy,OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER,1),DUTY,resident,0,EQUIPMENT,stored,0,source,CombatMethod.MELEE,1);
        var home=GuardRecruitmentState.fresh(SECURITY,FrontierRulesets.installed("frontier-v3-clinical-care-r35")).opened(offer);
        var reserve=home.pending().orElseThrow().reserve();home=home.reserved(offer.operation()).appointed(offer.operation(),reserve.activity().successor());
        var appointed=home.appointments().get(DUTY);var duty=appointed.duty().equipped().returning(source);
        home=new GuardRecruitmentState(SECURITY,home.policy(),home.revision()+1,home.acceptedOfferSequence(),home.lastOperationSequence(),
                Map.of(DUTY,new GuardRecruitmentState.Appointment(duty,EQUIPMENT,reserve.operation(),source)),Optional.empty(),home.lastSettled());
        var item=new ExactEquipmentState(EQUIPMENT,stored.withCustody(new InventoryCustody.Actor(PERSON)),1,Map.of(SECURITY,Set.of(ActorActivityKind.GUARD)),Map.of(SECURITY,1L),
                Optional.of(reserve),Optional.empty(),Optional.empty(),Optional.empty(),MeleeEquipmentUse.State.empty(),EquipmentDeath.State.empty(),RangedEquipmentUse.State.empty(),
                EquipmentGroundPickup.State.empty(),EquipmentPlayerToss.State.empty(),EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(),EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
        return new Basis(home,item);
    }
    private static EquipmentActorDrop.Prepared request(Basis basis) {
        return new EquipmentActorDrop.Prepared(EQUIPMENT,new OwnerOperationId(SECURITY,OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_PREPARE,basis.home().lastOperationSequence()+1),
                basis.item().revision(),basis.item().item(),basis.item().reservation().orElseThrow().operation(),
                new ActorActuationId(new ActorBodyId(PERSON,3),basis.home().appointments().get(DUTY).duty().execution()),11,UUID.randomUUID(),12,new BodyPosition(0,64,0));
    }
    private static ExactEquipmentState apply(ExactEquipmentRules rules,ExactEquipmentState item,ExactEquipmentChange event) {
        var decoded=ExactEquipmentCodec.event(ExactEquipmentCodec.event(event));assertTrue(rules.admits(item,decoded));
        var next=item.apply(decoded);assertSame(next,next.apply(decoded));return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));
    }
    private static GuardRecruitmentState apply(GuardRecruitmentState home,GuardRecruitmentEvent event) {
        return GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(event)).apply(home)));
    }
    private static EquipmentActorDrop.Observed observed(EquipmentActorDrop.Prepared request,ExactEquipmentChange.Outcome outcome,UUID ticket) {
        return new EquipmentActorDrop.Observed(request,new OwnerOperationId(EquipmentGroundPickup.publisher(EQUIPMENT),OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_OUTCOME,9),outcome,ticket,"b".repeat(64));
    }
    private static EquipmentActorDrop.Closed closed(EquipmentActorDrop.Observed observed) {
        return new EquipmentActorDrop.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_ACTOR_DROP_CLOSED,observed.operation().sequence()));
    }
    @Test void cancelledReturnKeepsTheLoanAndARecoveredSuccessfulRetryClosesItOnlyAfterNativeClosure() {
        var initial=basis();var request=request(initial);var home=apply(initial.home(),new GuardRecruitmentEvent.ReturnDisposalOpened(DUTY,initial.home().appointments().get(DUTY).duty().revision(),request));
        assertEquals(request,home.appointments().get(DUTY).returnDisposal().orElseThrow().request());
        try(var rules=new ExactEquipmentRules(1)) {
            var item=apply(rules,initial.item(),request);var release=home.appointments().get(DUTY).returnDisposal().orElseThrow().release().loan();
            assertFalse(rules.admits(item,release));
            var unused=observed(request,ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID());item=apply(rules,apply(rules,item,unused),closed(unused));
            home=apply(home,new GuardRecruitmentEvent.ReturnDisposalFinished(DUTY,request,Optional.of(closed(unused))));
            assertEquals(initial.item().item(),item.item());assertEquals(initial.item().reservation(),item.reservation());
            assertTrue(home.appointments().get(DUTY).storedRecall().isEmpty());assertFalse(rules.admits(item,release));
            var retry=request(new Basis(home,item));home=apply(home,new GuardRecruitmentEvent.ReturnDisposalOpened(DUTY,home.appointments().get(DUTY).duty().revision(),retry));
            item=apply(rules,item,retry);var ticket=UUID.randomUUID();var uncertain=observed(retry,ExactEquipmentChange.Outcome.AMBIGUOUS,ticket);
            item=apply(rules,item,uncertain);assertFalse(item.bodyCustodyReleased(PERSON));assertThrows(IllegalArgumentException.class,()->closed(uncertain));
            assertFalse(rules.admits(item,observed(retry,ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID())));
            var applied=observed(retry,ExactEquipmentChange.Outcome.APPLIED,ticket);item=apply(rules,item,applied);
            assertFalse(item.actorReturnDropped());assertFalse(item.bodyCustodyReleased(PERSON));
            var done=closed(applied);item=apply(rules,item,done);assertTrue(item.actorReturnDropped());assertTrue(item.bodyCustodyReleased(PERSON));
            home=apply(home,new GuardRecruitmentEvent.ReturnDisposalFinished(DUTY,retry,Optional.of(done)));
            var waiting=home.appointments().get(DUTY).storedRecall().orElseThrow();
            item=apply(rules,item,waiting.release().loan());assertTrue(item.reservation().isEmpty());assertEquals(retry.successor(),item.item());
            home=home.storedRecallAdvanced(DUTY,waiting,GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY);
            assertTrue(home.storedRecallRetired(DUTY,home.appointments().get(DUTY).storedRecall().orElseThrow()).appointments().isEmpty());
            assertFalse(rules.admits(item,applied));assertEquals(EquipmentDeath.State.empty(),item.death());
        }
    }
    @Test void wrongBorrowerAndStaleParentCannotAllocateAnExitOrReleaseHeldEquipment() {
        var initial=basis();var request=request(initial);var other=new SubjectId("resident:other");
        var forgedItem=request.expectedItem().withCustody(new InventoryCustody.Actor(other));
        var forgedExecution=new ActorExecutionId(other,request.actuation().execution().activityKind(),DUTY,request.actuation().execution().generation());
        var foreign=new EquipmentActorDrop.Prepared(EQUIPMENT,request.operation(),request.expectedRevision(),forgedItem,request.reservation(),
                new ActorActuationId(new ActorBodyId(other,3),forgedExecution),11,UUID.randomUUID(),12,request.position());
        try(var rules=new ExactEquipmentRules(1)) {assertFalse(rules.admits(initial.item(),foreign));}
        assertThrows(IllegalArgumentException.class,()->initial.home().returnDisposalOpened(DUTY,Long.MAX_VALUE,request));
        var old=ExactEquipmentCodec.snapshot(initial.item());old[0]=13;assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
        var oldHome=GuardRecruitmentCodec.snapshot(initial.home());oldHome[0]=9;assertThrows(java.io.UncheckedIOException.class,()->GuardRecruitmentCodec.snapshot(oldHome));
    }
}
