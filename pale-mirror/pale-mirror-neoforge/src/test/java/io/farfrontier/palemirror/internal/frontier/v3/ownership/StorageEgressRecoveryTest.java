package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source loss must preserve cancellation/ambiguity and finish the real borrowing controller's retirement. */
class StorageEgressRecoveryTest {
    private static final WorldId WORLD=new WorldId("test:storage-egress");
    private static final SubjectId HOME=new SubjectId("town:owner"),CONTAINER=new SubjectId("container:store"),PERSON=new SubjectId("resident:guard");
    private static final CanonicalOwnerId SECURITY=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME);
    private static final CanonicalOwnerId ECONOMY=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,HOME);
    private static EquipmentContainerMove.Storage storage() {
        var station=SurfaceAnchor.at(1,63,0);var endpoint=new ShipmentEndpoint.Storage(HOME,CONTAINER,station,Optional.empty(),station);
        var record=ContainerRecord.storage(CONTAINER,HOME,27,StorageBlockKind.CHEST,new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE));
        return new EquipmentContainerMove.Storage(record,new ContainerSurface(CONTAINER,new BlockPosition(0,64,0),ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(CONTAINER),CONTAINER,ReferenceContainerCustody.PROVIDER_ID,1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null),
                EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS);
    }
    private static ExactEquipmentState persist(ExactEquipmentRules rules,ExactEquipmentState state,ExactEquipmentChange event) {
        var decoded=ExactEquipmentCodec.event(ExactEquipmentCodec.event(event));assertEquals(event,decoded);assertTrue(rules.admits(state,decoded));
        var next=state.apply(decoded);assertSame(next,next.apply(decoded));return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(next));
    }
    private static EquipmentContainerMove.DropPrepared prepare(ExactEquipmentState item) {
        return new EquipmentContainerMove.DropPrepared(item.owner(),new OwnerOperationId(EquipmentPlayerToss.publisher(item.owner()),
                OwnerOperationId.Kind.EQUIPMENT_CONTAINER_DROP_PREPARE,item.revision()+1),item.revision(),item.item(),storage(),3,item.reservation(),UUID.randomUUID(),4,new BlockPosition(0,64,0),
                new EquipmentContainerMove.ProviderRemoval(EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS,UUID.randomUUID(),1,1));
    }
    private static EquipmentContainerMove.Observed observe(EquipmentContainerMove.DropPrepared request,long sequence,ExactEquipmentChange.Outcome outcome,UUID ticket) {
        return new EquipmentContainerMove.Observed(request,new OwnerOperationId(request.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_OUTCOME,sequence),outcome,ticket,"a".repeat(64));
    }
    private static EquipmentContainerMove.Closed close(EquipmentContainerMove.Observed observed) {
        return new EquipmentContainerMove.Closed(observed,new OwnerOperationId(observed.operation().producer(),OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_CLOSED,observed.operation().sequence()));
    }
    @Test void storedLoanSurvivesCancelledDestructionAndOnlyItsProvenEgressAllowsEconomicControllerRetirement() {
        var owner=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.EXACT_CUSTODY,new SubjectId("item:sword"));
        var sword=new ExactItemStack(owner.subject(),HOME,"minecraft:iron_sword",1,new InventoryCustody.ContainerSlot(CONTAINER,0),new ItemCondition(250,12));
        var resident=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.ACTOR_EXECUTION,PERSON);
        var offer=new GuardRecruitmentOffer(SECURITY,new OwnerOperationId(ECONOMY,OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER,1),
                new SubjectId("duty:guard"),resident,0,owner,sword,0,storage().container().storage().orElseThrow().endpoint(),CombatMethod.MELEE,1);
        var home=GuardRecruitmentState.fresh(SECURITY,FrontierRulesets.installed("frontier-v3-clinical-care-r35")).opened(offer);
        var claim=home.pending().orElseThrow().reserve();home=home.reserved(offer.operation()).appointed(offer.operation(),claim.activity().successor());
        var permissions=new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD,Map.of(PERSON,1)),Map.of());
        var policy=new SettlementEconomyState(ECONOMY,1,permissions,1,1,Optional.empty(),Optional.empty());
        try(var rules=new ExactEquipmentRules(1);var guardRules=new GuardRecruitmentRules(1)) {
            var item=persist(rules,ExactEquipmentState.fresh(owner,sword,Map.of(SECURITY,Set.of(ActorActivityKind.GUARD))),claim);
            var request=prepare(item);item=persist(rules,item,request);
            var substituted=new EquipmentContainerMove.DropPrepared(request.target(),request.operation(),request.expectedRevision(),request.expectedItem(),request.storage(),
                    request.storageIncarnation(),request.expectedReservation(),request.carrier(),request.carrierIncarnation(),request.position(),
                    new EquipmentContainerMove.ProviderRemoval(request.removal().authority(),UUID.randomUUID(),request.removal().sequence(),request.removal().chunkIncarnation()));
            assertFalse(rules.admits(item,observe(substituted,10,ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID())),"another provider's parent cannot settle this prepared departure");
            var original=request;
            assertThrows(IllegalArgumentException.class,()->new EquipmentContainerMove.DropPrepared(original.target(),original.operation(),original.expectedRevision(),original.expectedItem(),
                    original.storage(),original.storageIncarnation(),original.expectedReservation(),original.carrier(),original.carrierIncarnation(),original.position(),
                    new EquipmentContainerMove.ProviderRemoval(EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER,original.removal().ticket(),1,1)));
            var unused=observe(request,10,ExactEquipmentChange.Outcome.UNUSED,UUID.randomUUID());item=persist(rules,persist(rules,item,unused),close(unused));
            assertEquals(sword,item.item());assertEquals(Optional.of(claim),item.reservation());assertFalse(item.storedSourceLost());
            assertTrue(guardRules.recall(new GuardRecruitmentRules.RecallInput(home,policy,home.appointments().get(offer.duty()),Optional.of(item)),
                    FrontierRulesets.installed("frontier-v3-clinical-care-r35").tools()).isEmpty());
            assertFalse(rules.admits(item,observe(request,10,ExactEquipmentChange.Outcome.APPLIED,unused.nativeTicket())));
            request=prepare(item);item=persist(rules,item,request);var ticket=UUID.randomUUID();
            var ambiguous=observe(request,11,ExactEquipmentChange.Outcome.AMBIGUOUS,ticket);item=persist(rules,item,ambiguous);
            assertEquals(sword,item.item());assertEquals(Optional.of(claim),item.reservation());assertThrows(IllegalArgumentException.class,()->close(ambiguous));
            assertFalse(rules.admits(item,observe(request,11,ExactEquipmentChange.Outcome.APPLIED,UUID.randomUUID())));
            var applied=observe(request,11,ExactEquipmentChange.Outcome.APPLIED,ticket);item=persist(rules,item,applied);
            assertFalse(item.storedSourceLost(),"the borrowed source cannot be released before native closure");
            assertFalse(item.bodyCustodyReleased(PERSON),"an unfinished native departure cannot authorize corpse-resource completion");
            item=persist(rules,item,close(applied));assertTrue(item.storedSourceLost());assertEquals(request.successor(),item.item());
            assertEquals(Optional.of(claim),item.reservation(),"native execution does not impersonate the borrowing controller");
            assertEquals(Optional.of(GuardRecruitmentRules.RecallPurpose.RELEASE_UNISSUED),guardRules.recall(
                    new GuardRecruitmentRules.RecallInput(home,policy,home.appointments().get(offer.duty()),Optional.of(item)),
                    FrontierRulesets.installed("frontier-v3-clinical-care-r35").tools()),"staffing demand still wants this guard; positive source loss is its own recall cause");
            assertTrue(item.bodyCustodyReleased(PERSON));
            var notice=new ResidentDeathNotice(resident,new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.PHYSICAL_EXECUTION,PERSON),3,
                    new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(PERSON,1));
            var deathRelease=new ExactEquipmentChange.Release(owner,new OwnerOperationId(SECURITY,OwnerOperationId.Kind.EQUIPMENT_RELEASE,home.lastOperationSequence()+1),claim.operation());
            var waiting=new GuardRecruitmentState.StoredDeath(notice,deathRelease);
            var deathHome=new GuardRecruitmentEvent.StoredDeathOpened(offer.duty(),home.appointments().get(offer.duty()).duty().revision(),waiting).apply(home);
            deathHome=GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(deathHome));
            var outsideCorpse=persist(rules,item,deathRelease);
            assertEquals(item.item(),outsideCorpse.item(),"death after storage egress must not generate a second ground carrier");
            assertTrue(outsideCorpse.bodyCustodyReleased(PERSON));assertEquals(EquipmentDeath.State.empty(),outsideCorpse.death());
            assertTrue(new GuardRecruitmentEvent.StoredDeathFinished(offer.duty(),waiting).apply(deathHome).appointments().isEmpty());
            var release=new ExactEquipmentChange.Release(owner,new OwnerOperationId(SECURITY,OwnerOperationId.Kind.EQUIPMENT_RELEASE,home.lastOperationSequence()+1),claim.operation());
            item=persist(rules,item,release);assertTrue(item.reservation().isEmpty());assertFalse(item.storedSourceLost());assertEquals(sword.condition(),item.item().condition());
            assertFalse(rules.admits(item,applied));var old=ExactEquipmentCodec.snapshot(item);old[0]=12;
            assertThrows(java.io.UncheckedIOException.class,()->ExactEquipmentCodec.snapshot(old));
        }
    }
    private static ResourceStockState persist(ResourceStockRules rules,ResourceStockState state,ResourceStockChange event) {
        var decoded=ResourceStockCodec.event(ResourceStockCodec.event(event));assertEquals(event,decoded);assertTrue(rules.admits(state,decoded));
        var next=state.apply(decoded);
        if(!(decoded instanceof ResourceStockNativeChange.Acknowledged))assertSame(next,next.apply(decoded));
        return ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(next));
    }
    @Test void accountWideDropConservesMixedSlotsAndAnUncertainPrefixCannotBecomeAnotherPermission() {
        var owner=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,HOME);var account=new SubjectId("account:store");
        var wheat=new SubjectId("lot:wheat");var coal=new SubjectId("lot:coal");
        var a=new PhysicalStackBinding(new SubjectId("binding:wheat"),account,new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(CONTAINER,1)),1,"minecraft:wheat",Map.of(wheat,64),Map.of());
        var b=new PhysicalStackBinding(new SubjectId("binding:coal"),account,new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(CONTAINER,2)),1,"minecraft:coal",Map.of(coal,8),Map.of());
        var expected=new CustodyAccount(account,new ResourceCustody.Container(CONTAINER),Map.of(wheat,64,coal,8),Map.of());
        var resources=new FungibleResourceLedger(Map.of(wheat,new ResourceLot(wheat,HOME,"minecraft:wheat",64,"earned",List.of()),coal,new ResourceLot(coal,HOME,"minecraft:coal",8,"earned",List.of())),
                Map.of(),Map.of(account,expected),Map.of(a.id(),a,b.id(),b));
        var portions=List.of(new ResourceStockNativeEffect.DropPortion(1,30,UUID.randomUUID(),5,new BlockPosition(0,64,0)),
                new ResourceStockNativeEffect.DropPortion(1,34,UUID.randomUUID(),6,new BlockPosition(0,64,0)),new ResourceStockNativeEffect.DropPortion(2,8,UUID.randomUUID(),7,new BlockPosition(0,64,0)));
        var removal=new EquipmentContainerMove.ProviderRemoval(EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS,UUID.randomUUID(),1,1);
        var effect=new ResourceStockNativeEffect.ContainerDrop(expected,List.of(a,b),storage(),3,portions,removal);
        var state=io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(owner,resources,Map.of(SECURITY,Set.of(ActorActivityKind.GUARD)));
        try(var rules=new ResourceStockRules(1)) {
        var request=state.prepareNative(UUID.randomUUID(),effect,"b".repeat(64),0);state=persist(rules,state,request);
        var physical=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,HOME);var ticket=UUID.randomUUID();
        var unknown=new ResourceStockNativeChange.Observed(request,new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME,21),ResourceStockChange.Outcome.AMBIGUOUS,ticket,request.fingerprint());
        state=persist(rules,state,unknown);assertEquals(resources,state.resources());assertFalse(state.nativeEffects().available(Set.of(account)));
        var unresolved=state;assertThrows(IllegalArgumentException.class,()->unresolved.apply(new ResourceStockNativeChange.Observed(request,unknown.operation(),ResourceStockChange.Outcome.APPLIED,UUID.randomUUID(),request.fingerprint())));
        var applied=new ResourceStockNativeChange.Observed(request,unknown.operation(),ResourceStockChange.Outcome.APPLIED,ticket,request.fingerprint());state=persist(rules,state,applied);
        var closed=new ResourceStockNativeChange.Closed(applied,new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED,21));state=persist(rules,state,closed);
        assertFalse(state.resources().accounts().containsKey(account));
        assertEquals(72,state.resources().accounts().values().stream().mapToInt(value->value.lotQuantities().values().stream().mapToInt(Integer::intValue).sum()).sum());
        assertEquals(3,state.resources().accounts().size());assertEquals(Map.of(wheat,64,coal,8),state.resources().lots().entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,e->e.getValue().quantity())));
        var acknowledged=new ResourceStockNativeChange.Acknowledged(closed,new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED,21));state=persist(rules,state,acknowledged);
        var finished=state;assertThrows(IllegalArgumentException.class,()->finished.apply(request));
        assertThrows(IllegalArgumentException.class,()->new ResourceStockNativeEffect.ContainerDrop(expected,List.of(a,b),storage(),3,portions.subList(0,2),removal));
        assertThrows(IllegalArgumentException.class,()->new ResourceStockNativeEffect.ContainerDrop(expected,List.of(a,b),storage(),3,List.of(portions.getFirst(),portions.getFirst(),portions.getLast()),removal));
        }
    }
}
