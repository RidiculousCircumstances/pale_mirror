package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Recovery sequences, competing permissions and real quantity consequences;
 * no native-effect or graphical acceptance is claimed by these pure checks. */
class ResourceStockNativeRecoveryTest {
    private static final WorldId WORLD=new WorldId("test:native-stock");
    private static final SubjectId HOME=new SubjectId("settlement:native-stock");
    private static final SubjectId ACTOR=new SubjectId("resident:archer");
    private static final CanonicalOwnerId OWNER=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,HOME);
    private static final CanonicalOwnerId SECURITY=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME);
    private static final CanonicalOwnerId PHYSICAL=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,HOME);
    private record Stock(CustodyAccount account,PhysicalStackBinding binding,ResourceLot lot) { }
    private static Stock stack(String name,ResourceCustody custody,PhysicalStackAddress address,int quantity) {
        var lot=new SubjectId("lot:"+name);var account=new SubjectId("account:"+name);
        var presentation=address instanceof PhysicalStackAddress.ActorPocket pocket?Optional.<ActorItemSlot>of(new ActorItemSlot.Pocket(pocket.slot())):Optional.<ActorItemSlot>empty();
        return new Stock(new CustodyAccount(account,custody,Map.of(lot,quantity),Map.of(),presentation),
                new PhysicalStackBinding(new SubjectId("binding:"+name),account,address,1,"minecraft:arrow",Map.of(lot,quantity),Map.of()),
                new ResourceLot(lot,HOME,"minecraft:arrow",quantity,"earned",List.of()));
    }
    private static Stock carried(SubjectId actor,int quantity) {
        return stack(actor.value().replace(':','-'),new ResourceCustody.Actor(actor),new PhysicalStackAddress.ActorPocket(actor,ActorBodyId.entityId(WORLD,actor),7),quantity);
    }
    private static Stock ground(String name,int quantity) {
        var entity=UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return stack(name,new ResourceCustody.Ground(entity,new BlockPosition(1,65,1)),new PhysicalStackAddress.WorldEntity(entity),quantity);
    }
    private static ResourceStockState initial(Stock... stocks) {
        var lots=new HashMap<SubjectId,ResourceLot>();var accounts=new HashMap<SubjectId,CustodyAccount>();var bindings=new HashMap<SubjectId,PhysicalStackBinding>();
        for(var stock:stocks){lots.put(stock.lot().id(),stock.lot());accounts.put(stock.account().id(),stock.account());bindings.put(stock.binding().id(),stock.binding());}
        return io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(OWNER,new FungibleResourceLedger(lots,Map.of(),accounts,bindings),Map.of(SECURITY,Set.of(ActorActivityKind.GUARD)));
    }
    private static ResourceStockState persist(ResourceStockState state,ResourceStockChange change) {
        var decoded=ResourceStockCodec.event(ResourceStockCodec.event(change));assertEquals(change,decoded);
        var next=state.apply(decoded);var recovered=ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(next));assertEquals(next,recovered);return recovered;
    }
    private static ResourceStockNativeChange.Prepared prepare(long sequence,ResourceStockNativeEffect effect) {
        return new ResourceStockNativeChange.Prepared(OWNER,new OwnerOperationId(OWNER,OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE,sequence),effect,UUID.randomUUID(),"a".repeat(64));
    }
    private static ResourceStockNativeEffect.CorpseDrop drop(Stock source) {
        var death=new ActorBodyDied(new ActorBodyId(ACTOR,1),new BodyPosition(1,65,1),FixedScalar.whole(20),Optional.empty(),Optional.empty(),"ordinary native damage");
        return new ResourceStockNativeEffect.CorpseDrop(source.account(),source.binding(),death,UUID.randomUUID(),1,1,
                new ResourceCustody.Ground(UUID.randomUUID(),new BlockPosition(1,65,1)),2);
    }
    private static ResourceStockNativeChange.Observed observed(ResourceStockNativeChange.Prepared request,ResourceStockChange.Outcome outcome,UUID ticket) {
        return new ResourceStockNativeChange.Observed(request,new OwnerOperationId(PHYSICAL,OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME,request.operation().sequence()),outcome,ticket,"a".repeat(64));
    }
    private static ResourceStockNativeChange.Closed closed(ResourceStockNativeChange.Observed observed) {
        return new ResourceStockNativeChange.Closed(observed,new OwnerOperationId(PHYSICAL,OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED,observed.operation().sequence()));
    }
    private static ResourceStockNativeChange.Acknowledged acknowledge(ResourceStockNativeChange.Terminal closed) {
        return new ResourceStockNativeChange.Acknowledged(closed,new OwnerOperationId(closed.operation().producer(),OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED,closed.operation().sequence()));
    }
    private static ResourceStockState finish(ResourceStockState state,ResourceStockNativeChange.Prepared request) {
        state=persist(state,request);var result=observed(request,ResourceStockChange.Outcome.APPLIED,request.intentId());
        return persist(persist(state,result),closed(result));
    }
    private static int quantity(ResourceStockState state){return state.resources().lots().values().stream().mapToInt(ResourceLot::quantity).sum();}

    @Test void ambiguousCorpseDoesNotBlockAnotherAccountAndRecoveryPreservesDropPickupMergeAndLoss() {
        var a=carried(ACTOR,32);var b=carried(new SubjectId("resident:other"),5);var other=ground("other-drop",4);
        var state=initial(a,b,other);var intention=UUID.randomUUID();var effect=drop(a);
        var first=state.prepareNative(intention,effect,"a".repeat(64),0);var ticket=UUID.randomUUID();
        state=persist(persist(state,first),observed(first,ResourceStockChange.Outcome.AMBIGUOUS,ticket));
        assertEquals(41,quantity(state));assertFalse(state.nativeEffects().available(Set.of(a.account().id())));
        assertEquals(first,state.prepareNative(intention,effect,"a".repeat(64),0),"a lost admission reply retains the same owner-allocated operation");
        assertThrows(IllegalArgumentException.class,()->drop(b),"a foreign actor cannot substitute its body in the disposition");
        var independent=prepare(2,new ResourceStockNativeEffect.GroundExit(other.account(),other.binding(),1,
                ResourceStockNativeEffect.Exit.PLAYER_PICKUP,Optional.of(UUID.randomUUID()),Map.of(other.lot().id(),1),Optional.empty()));
        state=finish(state,independent);assertEquals(40,quantity(state));assertTrue(state.nativeEffects().pending().containsKey(1L));
        var ambiguous=state;
        assertThrows(IllegalArgumentException.class,()->ambiguous.apply(observed(first,ResourceStockChange.Outcome.APPLIED,UUID.randomUUID())));
        var applied=observed(first,ResourceStockChange.Outcome.APPLIED,ticket);state=persist(persist(state,applied),closed(applied));
        assertEquals(40,quantity(state));assertFalse(state.resources().accounts().containsKey(a.account().id()));
        assertSame(state,state.apply(applied));assertSame(state,state.apply(closed(applied)));
        var carrier=((ResourceStockNativeEffect.CorpseDrop)first.effect()).destination().entityId();
        var account=new SubjectId("custody:world-"+carrier);var binding=state.resources().bindingsAtAccount(account).getFirst();
        var pickup=prepare(3,new ResourceStockNativeEffect.GroundExit(state.resources().accounts().get(account),binding,2,
                ResourceStockNativeEffect.Exit.PLAYER_PICKUP,Optional.of(UUID.randomUUID()),Map.of(a.lot().id(),12),Optional.empty()));
        state=persist(state,pickup);state=persist(state,acknowledge(closed(applied)));
        assertEquals(pickup,state.nativeEffects().pending().get(3L).request(),"late death acknowledgement cannot clear the newer pickup");
        var nextPending=state;
        assertThrows(IllegalArgumentException.class,()->nextPending.prepareNative(intention,effect,"a".repeat(64),0),"an old proposal cannot be re-admitted after acknowledgement");
        assertThrows(IllegalArgumentException.class,()->nextPending.apply(applied),"retired old result cannot spend or close the newer pickup");
        assertThrows(IllegalArgumentException.class,()->nextPending.nativeEffects().apply(first),"replay fence survives removal of the old closed reply");
        state=finish(state,pickup);assertEquals(28,quantity(state));
        var from=state.resources().bindingsAtAccount(other.account().id()).getFirst();var to=state.resources().bindingsAtAccount(account).getFirst();
        var merge=prepare(4,new ResourceStockNativeEffect.GroundHandoff(state.resources().accounts().get(other.account().id()),from,1,
                new ResourceStockNativeEffect.GroundDestination(state.resources().accounts().get(account),to,2)));
        state=finish(state,merge);assertEquals(23,state.resources().bindingsAtAccount(account).getFirst().quantity());assertEquals(28,quantity(state));
        assertFalse(state.resources().accounts().containsKey(other.account().id()));
        binding=state.resources().bindingsAtAccount(account).getFirst();
        state=finish(state,prepare(5,new ResourceStockNativeEffect.GroundExit(state.resources().accounts().get(account),binding,2,
                ResourceStockNativeEffect.Exit.DESTROYED,Optional.empty(),binding.lotQuantities(),Optional.of(ResourceStockNativeEffect.Removal.DISCARDED))));
        assertEquals(5,quantity(state));assertFalse(state.resources().accounts().containsKey(account));
        var recovered=state;assertThrows(IllegalArgumentException.class,()->recovered.apply(first),"acknowledged old permission cannot be re-admitted");
        var incompatible=ResourceStockCodec.snapshot(state);incompatible[0]=3;
        assertThrows(IllegalArgumentException.class,()->ResourceStockCodec.snapshot(incompatible));
    }

    @Test void wrongDeclarationsAndCompetingBorrowedEffectCannotObtainNativePermission() {
        var source=carried(ACTOR,32);var state=initial(source);var drop=prepare(1,drop(source));
        var controller=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME);
        var acquire=new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.ACTOR_EXECUTION,ACTOR),
                new OwnerOperationId(controller,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,new SubjectId("guard:archer"),ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        var grant=new ResidentAuthorityState.Grant(acquire,acquire.successor());var client=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.COMBAT,grant.execution().activityOwnerId());
        var access=new ResourceStockChange.Borrow(OWNER,new OwnerOperationId(controller,OwnerOperationId.Kind.RESOURCE_BORROW,1),client,grant);
        state=persist(state,access);
        var spend=new ResourceStockChange.Consume(OWNER,new OwnerOperationId(client,OwnerOperationId.Kind.RESOURCE_CONSUME,1),access,
                new ActorActuationId(new ActorBodyId(ACTOR,1),grant.execution()),source.binding(),Map.of(source.lot().id(),1));
        var borrowed=persist(state,spend);assertThrows(IllegalArgumentException.class,()->borrowed.apply(drop));
        var dying=persist(state,drop);assertThrows(IllegalArgumentException.class,()->dying.apply(spend));
        assertThrows(IllegalArgumentException.class,()->new ResourceStockNativeChange.Prepared(OWNER,new OwnerOperationId(PHYSICAL,OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE,1),drop.effect(),drop.intentId(),drop.fingerprint()));
        assertThrows(IllegalArgumentException.class,()->new ResourceStockNativeChange.Observed(drop,new OwnerOperationId(controller,OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME,1),
                ResourceStockChange.Outcome.APPLIED,UUID.randomUUID(),"a".repeat(64)));
        var foreign=new CanonicalOwnerId(new WorldId("test:foreign"),CanonicalOwnerId.Kind.RESOURCE_CUSTODY,HOME);
        assertThrows(IllegalArgumentException.class,()->new ResourceStockNativeChange.Prepared(foreign,
                new OwnerOperationId(foreign,OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE,1),drop.effect(),drop.intentId(),drop.fingerprint()));
        var altered=new ResourceStockNativeEffect.CorpseDrop(source.account(),source.binding(),((ResourceStockNativeEffect.CorpseDrop)drop.effect()).death(),UUID.randomUUID(),1,1,
                new ResourceCustody.Ground(UUID.randomUUID(),new BlockPosition(1,65,1)),2);
        assertThrows(IllegalArgumentException.class,()->dying.apply(prepare(1,altered)),"same sequence cannot replace the exact admitted fatality/carrier");
        assertThrows(IllegalArgumentException.class,()->closed(observed(drop,ResourceStockChange.Outcome.AMBIGUOUS,drop.intentId())));
    }

    @Test void partialGroundToContainerTransferRequiresItsExactLeaseTitleAndBothLayouts() {
        var source=ground("hopper-source",32);var containerId=new SubjectId("container:stock");
        var target=stack("hopper-target",new ResourceCustody.Container(containerId),
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(containerId,0)),4);
        var state=initial(source,target);
        var lease=new PhysicalCustodyLease(new SubjectId("scope:stock"),containerId,new SubjectId("provider:stock"),1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null);
        var destination=new ResourceStockNativeEffect.ContainerDestination(target.account(),List.of(target.binding()),
                new ResourceStockLayout.Container(OWNER,(ResourceCustody.Container)target.account().custody(),lease),
                List.of(new FungiblePhysicalHandoff.SlotAmount(target.binding().address(),28)));
        var handoff=prepare(1,new ResourceStockNativeEffect.GroundHandoff(source.account(),source.binding(),1,destination));
        state=finish(state,handoff);
        assertEquals(36,quantity(state));assertEquals(4,state.resources().bindingsAtAccount(source.account().id()).getFirst().quantity());
        assertEquals(32,state.resources().bindingsAtAccount(target.account().id()).getFirst().quantity());
        var publisher=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,new SubjectId("settlement:foreign"));
        var foreignDestination=new ResourceStockNativeEffect.ContainerDestination(target.account(),List.of(target.binding()),
                new ResourceStockLayout.Container(publisher,(ResourceCustody.Container)target.account().custody(),lease),destination.slots());
        assertThrows(IllegalArgumentException.class,()->prepare(2,new ResourceStockNativeEffect.GroundHandoff(source.account(),source.binding(),1,foreignDestination)));
        assertThrows(IllegalArgumentException.class,()->new ResourceStockLayout.Container(OWNER,(ResourceCustody.Container)target.account().custody(),lease.release(0,0)));
        var foreignLot=new ResourceLot(target.lot().id(),new SubjectId("settlement:foreign"),"minecraft:arrow",4,"foreign",List.of());
        var foreignTitle=initial(source,new Stock(target.account(),target.binding(),foreignLot));
        assertThrows(IllegalArgumentException.class,()->foreignTitle.apply(handoff));
        var bytes=ResourceStockCodec.event(handoff);bytes[2]=99;
        assertThrows(IllegalArgumentException.class,()->ResourceStockCodec.event(bytes));
    }
    @Test void cancellationBeforeNativeRegistrationCannotSpendAndOldAcknowledgementCannotClearItsSuccessor() {
        var source=ground("unregistered",4);var state=initial(source);
        var effect=new ResourceStockNativeEffect.GroundExit(source.account(),source.binding(),1,ResourceStockNativeEffect.Exit.PLAYER_PICKUP,
                Optional.of(UUID.randomUUID()),source.binding().lotQuantities(),Optional.empty());
        var request=state.prepareNative(UUID.randomUUID(),effect,"a".repeat(64),0);state=persist(state,request);
        var unused=new ResourceStockNativeChange.UnusedBeforeNative(request,new OwnerOperationId(OWNER,OwnerOperationId.Kind.RESOURCE_NATIVE_UNUSED,request.operation().sequence()));
        state=persist(state,unused);assertEquals(4,quantity(state));assertSame(state,state.apply(unused));
        var next=state.prepareNative(UUID.randomUUID(),effect,"a".repeat(64),1);state=persist(state,next);
        state=persist(state,acknowledge(unused));assertEquals(next,state.nativeEffects().pending().get(2L).request());
        var current=state;
        assertThrows(IllegalArgumentException.class,()->current.apply(observed(request,ResourceStockChange.Outcome.APPLIED,UUID.randomUUID())));
        assertThrows(IllegalArgumentException.class,()->current.prepareNative(request.intentId(),effect,request.fingerprint(),0));
        assertEquals(4,quantity(state));assertEquals(source.binding(),state.resources().bindings().get(source.binding().id()));
    }
    @Test void playerMayTakeOnlyTheFreeRemainderOfAnAcceptedCargoClaim() {
        var basis = new TradeJourneyTest.Journey(); var state = basis.source;
        var owner = state.owner(); var box = TradeJourneyTest.SOURCE;
        var physical = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, owner.subject());
        state = persist(state, ResourceStockOperatorWithdrawal.prepare(state, box, "minecraft:coal", 2).orElseThrow());
        var permit = basis.offer.cargo();
        state = persist(state, new ResourceCargoChange.Admit(owner,
                new OwnerOperationId(TradeJourneyTest.TRADE, OwnerOperationId.Kind.CARGO_ADMIT, 1), permit, ResourceCargoChange.Role.SOURCE));
        var source = state.sources().containers().get(box);
        state = persist(state, new ResourceStockSourceChange.BeginLoad(source,
                new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, state.revision() + 1), ContainerExactImage.empty(owner, box)));
        var loading = state.sources().containers().get(box);
        var account = state.resources().accounts().get(permit.sourceAccount());
        var lease = new PhysicalCustodyLease(new SubjectId("scope:claimed-player-stock"), box, new SubjectId("provider:stock"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var layout = new ResourceStockLayout.Container(owner, (ResourceCustody.Container) account.custody(), lease);
        var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(box, 0));
        state = persist(state, new ResourceStockSourceChange.Loaded(loading,
                new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_SOURCE_LOADED, loading.generation()),
                List.of(new ResourceStockLayout(account, List.of(), layout,
                        List.of(new FungiblePhysicalObservation.Stack(address, "minecraft:coal", 4))))));
        account = state.resources().accounts().get(permit.sourceAccount());
        var bindings = state.resources().bindingsAtAccount(account.id()); var player = UUID.randomUUID();
        var denied = new PlayerStockContainerMove(layout, Optional.of(account), bindings,
                List.of(new FungiblePhysicalObservation.Stack(address, "minecraft:coal", 1)), player, UUID.randomUUID(),
                1, 1, 1, 1, 0, 0, "b".repeat(64), "c".repeat(64));
        var before = state;
        var refusal = assertThrows(IllegalArgumentException.class, () -> denied.apply(owner, before.resources()));
        assertEquals("stock departure touches a claim without a source-loss replan", refusal.getMessage());
        assertEquals(4, state.resources().totalQuantity(owner.subject(), "minecraft:coal"));
        assertEquals(permit.claim(), state.resources().claims().get(permit.claim().id()));
        var allowed = new PlayerStockContainerMove(layout, Optional.of(account), bindings,
                List.of(new FungiblePhysicalObservation.Stack(address, "minecraft:coal", 2)), player, UUID.randomUUID(),
                1, 1, 1, 1, 0, 0, "b".repeat(64), "c".repeat(64));
        var request = new ResourceStockNativeChange.Prepared(owner,
                new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE, 1), allowed, UUID.randomUUID(), "a".repeat(64));
        state = persist(state, request);
        assertEquals(4, state.resources().totalQuantity(owner.subject(), "minecraft:coal"), "preview does not move stock");
        var applied = new ResourceStockNativeChange.Observed(request,
                new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, 1), ResourceStockChange.Outcome.APPLIED, request.intentId(), "a".repeat(64));
        state = persist(state, applied);
        var closed = new ResourceStockNativeChange.Closed(applied,
                new OwnerOperationId(physical, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, 1));
        state = persist(state, closed); state = persist(state, acknowledge(closed));
        assertEquals(2, state.resources().totalQuantity(owner.subject(), "minecraft:coal"));
        assertEquals(permit.claim(), state.resources().claims().get(permit.claim().id()));
        assertEquals(Map.of(permit.claim().id(), 2), state.resources().accounts().get(account.id()).claimQuantities());
        assertEquals(ResourceCargoState.Phase.RESERVED, state.cargo().entry(TradeJourneyTest.TRADE, permit.delivery()).phase());
        assertTrue(state.nativeEffects().available(allowed.accounts()));
    }

    @Test void firstPlayerGiftIsPreviewedWithoutCreditAndItsRecoveredObservationCreditsExactlyOnce() {
        var container=new SubjectId("container:first-player-gift");
        var holder=new ResourceCustody.Container(container);
        var lease=new PhysicalCustodyLease(new SubjectId("scope:first-player-gift"),container,new SubjectId("provider:stock"),1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null);
        var source=new ResourceStockSource(OWNER,container,0,ResourceStockSource.Phase.HOT,List.of(),ContainerExactImage.empty(OWNER,container),Optional.empty(),0,Optional.empty());
        var state=ResourceStockState.fresh(OWNER,FungibleResourceLedger.empty(),Map.of(SECURITY,Set.of(ActorActivityKind.GUARD)),ResourceStockSources.fresh(List.of(source)));
        var after=List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container,4)),"minecraft:wheat",64));
        var move=new PlayerStockContainerMove(new ResourceStockLayout.Container(OWNER,holder,lease),Optional.empty(),List.of(),after,
                UUID.randomUUID(),UUID.randomUUID(),1,1,1,1,27,0,"b".repeat(64),"c".repeat(64));
        var request=prepare(1,move);state=persist(state,request);
        assertEquals(0,state.resources().totalQuantity(HOME,"minecraft:wheat"),"preparation is not a donation");
        assertFalse(state.nativeEffects().available(Set.of(move.sourceAccount())),"the vacant account address is reserved too");
        var observation=observed(request,ResourceStockChange.Outcome.APPLIED,UUID.randomUUID());state=persist(state,observation);
        assertEquals(64,state.resources().totalQuantity(HOME,"minecraft:wheat"));
        assertSame(state,state.apply(observation),"a repeated acknowledgement cannot create a second lot");
        state=persist(state,closed(observation));state=persist(state,acknowledge(closed(observation)));
        assertEquals(64,state.resources().totalQuantity(HOME,"minecraft:wheat"));assertTrue(state.nativeEffects().available(move.accounts()));
        var stale=state;assertThrows(IllegalArgumentException.class,()->move.apply(OWNER,stale.resources()));
    }
    @Test void cancelledPlayerGiftDoesNotCreateStockOrFenceTheNextNativeOperation() {
        var container=new SubjectId("container:cancelled-player-gift");var holder=new ResourceCustody.Container(container);
        var lease=new PhysicalCustodyLease(new SubjectId("scope:cancelled-player-gift"),container,new SubjectId("provider:stock"),1,0,0,PhysicalCustodyLeaseStatus.ACQUIRED,null);
        var source=new ResourceStockSource(OWNER,container,0,ResourceStockSource.Phase.HOT,List.of(),ContainerExactImage.empty(OWNER,container),Optional.empty(),0,Optional.empty());
        var state=ResourceStockState.fresh(OWNER,FungibleResourceLedger.empty(),Map.of(SECURITY,Set.of(ActorActivityKind.GUARD)),ResourceStockSources.fresh(List.of(source)));
        var move=new PlayerStockContainerMove(new ResourceStockLayout.Container(OWNER,holder,lease),Optional.empty(),List.of(),
                List.of(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container,0)),"minecraft:wheat",3)),
                UUID.randomUUID(),UUID.randomUUID(),1,1,1,1,27,0,"b".repeat(64),"c".repeat(64));
        var request=prepare(1,move);state=persist(state,request);
        var observation=observed(request,ResourceStockChange.Outcome.UNUSED,UUID.randomUUID());state=persist(state,observation);state=persist(state,closed(observation));
        assertTrue(state.resources().lots().isEmpty());assertTrue(state.nativeEffects().available(move.accounts()));
        state=persist(state,prepare(2,move));assertEquals(1,state.nativeEffects().pending().size());
    }

}
