package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceStockRecoveryTest {
    private static final WorldId WORLD=new WorldId("test:stock-recovery");
    private static final SubjectId HOME=new SubjectId("settlement:stock");
    private static final CanonicalOwnerId OWNER=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,HOME);
    private static final CanonicalOwnerId SECURITY=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,HOME);
    private record Client(SubjectId actor,ResourceStockChange.Borrow access,PhysicalStackBinding binding) {
        ResourceStockChange.Consume use(long sequence,PhysicalStackBinding current) {
            return new ResourceStockChange.Consume(OWNER,new OwnerOperationId(access.client(),OwnerOperationId.Kind.RESOURCE_CONSUME,sequence),access,
                    new ActorActuationId(new ActorBodyId(actor,1),access.activity().execution()),current,Map.of(current.lotQuantities().keySet().iterator().next(),1));
        }
    }
    private static ResidentAuthorityState.Grant grant(SubjectId actor,CanonicalOwnerId controller,SubjectId duty) {
        var request=new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.ACTOR_EXECUTION,actor),
                new OwnerOperationId(controller,OwnerOperationId.Kind.ACTIVITY_ACQUIRE,1),0,Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD,duty,ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT,Optional.empty());
        return new ResidentAuthorityState.Grant(request,request.successor());
    }
    private static Client client(int ordinal) {
        var actor=new SubjectId("resident:stock-"+ordinal);var duty=new SubjectId("guard:stock-"+ordinal);
        var access=new ResourceStockChange.Borrow(OWNER,new OwnerOperationId(SECURITY,OwnerOperationId.Kind.RESOURCE_BORROW,ordinal),
                new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.COMBAT,duty),grant(actor,SECURITY,duty));
        var binding=new PhysicalStackBinding(new SubjectId("binding:stock-"+ordinal),new SubjectId("account:stock-"+ordinal),
                new PhysicalStackAddress.ActorPocket(actor,ActorBodyId.entityId(WORLD,actor),7),1,"minecraft:arrow",
                Map.of(new SubjectId("lot:stock-"+ordinal),5),Map.of());
        return new Client(actor,access,binding);
    }
    private static ResourceStockState initial(Client... clients) {
        var lots=new HashMap<SubjectId,ResourceLot>();var accounts=new HashMap<SubjectId,CustodyAccount>();var bindings=new HashMap<SubjectId,PhysicalStackBinding>();
        for(var client:clients) {
            var binding=client.binding();var lot=binding.lotQuantities().keySet().iterator().next();
            lots.put(lot,new ResourceLot(lot,HOME,binding.itemKind(),5,"earned",List.of()));
            accounts.put(binding.accountId(),new CustodyAccount(binding.accountId(),new ResourceCustody.Actor(client.actor()),binding.lotQuantities(),Map.of(),Optional.of(new ActorItemSlot.Pocket(7))));
            bindings.put(binding.id(),binding);
        }
        return ResourceStockState.fresh(OWNER,new FungibleResourceLedger(lots,Map.of(),accounts,bindings),Map.of(SECURITY,Set.of(ActorActivityKind.GUARD)));
    }
    private static ResourceStockState persisted(ResourceStockState state,ResourceStockChange event) {
        var decoded=ResourceStockCodec.event(ResourceStockCodec.event(event));assertEquals(event,decoded);
        var next=state.apply(decoded);var recovered=ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(next));assertEquals(next,recovered);
        return recovered;
    }
    private static ResourceStockChange.Observed outcome(ResourceStockChange.Consume request,ResourceStockChange.Outcome outcome,UUID ticket) {
        return new ResourceStockChange.Observed(request,new OwnerOperationId(new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.PHYSICAL_EXECUTION,request.actuation().body().actorId()),OwnerOperationId.Kind.RESOURCE_OUTCOME,request.operation().sequence()),
                outcome,outcome==ResourceStockChange.Outcome.APPLIED?request.remaining():List.of(),List.of(),ticket,"a".repeat(64));
    }
    private static ResourceStockChange.Closed close(ResourceStockChange.Observed outcome) {
        return new ResourceStockChange.Closed(outcome,new OwnerOperationId(outcome.operation().producer(),OwnerOperationId.Kind.RESOURCE_CLOSED,outcome.operation().sequence()));
    }
    private static int quantity(ResourceStockState state){return state.resources().lots().values().stream().mapToInt(ResourceLot::quantity).sum();}

    @Test void recoveryKeepsAmbiguousClientAsleepWhileAnotherSpendsAndOldCallbacksCannotSpendAgain() {
        var a=client(1);var b=client(2);var state=initial(a,b);
        state=persisted(persisted(state,a.access()),b.access());
        var first=a.use(1,a.binding());var second=b.use(1,b.binding());
        state=persisted(persisted(state,first),second);
        var ticket=UUID.randomUUID();var ambiguous=outcome(first,ResourceStockChange.Outcome.AMBIGUOUS,ticket);
        state=persisted(state,ambiguous);assertEquals(10,quantity(state));
        var secondApplied=outcome(second,ResourceStockChange.Outcome.APPLIED,UUID.randomUUID());
        state=persisted(persisted(state,secondApplied),close(secondApplied));
        assertEquals(9,quantity(state));assertEquals(Set.of(a.access().client()),state.pending().keySet());
        var waiting=state;
        assertThrows(IllegalArgumentException.class,()->waiting.apply(outcome(first,ResourceStockChange.Outcome.APPLIED,UUID.randomUUID())),"a different native ticket cannot resolve ambiguous spending");
        var applied=outcome(first,ResourceStockChange.Outcome.APPLIED,ticket);
        state=persisted(persisted(state,applied),close(applied));assertEquals(8,quantity(state));
        assertSame(state,state.apply(applied));assertSame(state,state.apply(close(applied)));
        var current=state.resources().bindingsAtAccount(a.binding().accountId()).getFirst();
        var later=a.use(2,current);state=persisted(state,later);
        assertSame(state,state.apply(applied),"late old success is idempotent even with the next shot pending");
        assertEquals(8,quantity(state));assertEquals(later,state.pending().get(a.access().client()).request());
        var unused=outcome(later,ResourceStockChange.Outcome.UNUSED,UUID.randomUUID());
        state=persisted(persisted(state,unused),close(unused));assertEquals(8,quantity(state));assertTrue(state.pending().isEmpty());
        byte[] incompatible=ResourceStockCodec.snapshot(state);incompatible[0]=0;
        assertThrows(IllegalArgumentException.class,()->ResourceStockCodec.snapshot(incompatible));
    }

    @Test void matchingReleasedCounterCannotAcknowledgeAnotherStockOwnerAndNativeBodyCannotBeSubstituted() {
        var a=client(1);var state=persisted(initial(a),a.access());
        var release=new ResourceStockChange.Release(OWNER,new OwnerOperationId(SECURITY,OwnerOperationId.Kind.RESOURCE_RELEASE,2),a.access());
        state=persisted(state,release);
        var foreignOwner=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,new SubjectId("settlement:other"));
        var foreignController=new CanonicalOwnerId(WORLD,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,foreignOwner.subject());
        var foreignAccess=new ResourceStockChange.Borrow(foreignOwner,new OwnerOperationId(foreignController,OwnerOperationId.Kind.RESOURCE_BORROW,1),a.access().client(),
                grant(a.actor(),foreignController,a.access().client().subject()));
        var foreignRelease=new ResourceStockChange.Release(foreignOwner,new OwnerOperationId(foreignController,OwnerOperationId.Kind.RESOURCE_RELEASE,2),foreignAccess);
        assertFalse(state.accepted(foreignRelease));var released=state;
        assertThrows(IllegalArgumentException.class,()->released.apply(foreignRelease));
        var forged=new PhysicalStackBinding(a.binding().id(),a.binding().accountId(),new PhysicalStackAddress.ActorPocket(a.actor(),UUID.randomUUID(),7),1,"minecraft:arrow",a.binding().lotQuantities(),Map.of());
        assertThrows(IllegalArgumentException.class,()->a.use(1,forged));
    }
}
