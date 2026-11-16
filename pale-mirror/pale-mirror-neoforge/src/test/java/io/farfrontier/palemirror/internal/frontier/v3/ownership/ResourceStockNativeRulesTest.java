package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceStockNativeRulesTest {
    @Test void declaredMiningClientCanBorrowAndReleaseThroughTheActualRulesWithoutReplacingARetainedLoan() {
        var world = new WorldId("test:stock-mining-client"); var home = new SubjectId("settlement:mine");
        var stock = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var mine = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXTRACTION, home);
        var actor = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:miner"));
        var activity = new ResidentAuthorityChange.Acquire(actor, new OwnerOperationId(mine, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.EXTRACTION, new SubjectId("mining-work:one"),
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(activity, activity.successor());
        var state = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(stock, FungibleResourceLedger.empty(), Map.of(mine, Set.of(ActorActivityKind.EXTRACTION)));
        var borrow = new ResourceStockChange.Borrow(stock, new OwnerOperationId(mine, OwnerOperationId.Kind.RESOURCE_BORROW, 1), mine, grant);
        var borrowed = state.apply(borrow);
        try (var rules = new ResourceStockRules(1)) {
            assertTrue(rules.admits(state, borrow), "model-declared extraction access must also be accepted by the real Drools boundary");
            var competing = new ResourceStockChange.Borrow(stock, new OwnerOperationId(mine, OwnerOperationId.Kind.RESOURCE_BORROW, 2), mine, grant);
            assertFalse(rules.admits(borrowed, competing));
            var release = new ResourceStockChange.Release(stock, new OwnerOperationId(mine, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), borrow);
            assertTrue(rules.admits(borrowed, release));
            var released = borrowed.apply(release);
            assertTrue(rules.admits(released, new ResourceStockChange.Borrow(stock, new OwnerOperationId(mine, OwnerOperationId.Kind.RESOURCE_BORROW, 3), mine, grant)));
            assertFalse(rules.admits(released, borrow), "release cannot recycle the older access sequence");
        }
    }
    @Test void compiledRulesAdmitExactContinuationButNotCompetingPermissionOrRecycledNativeSequence() {
        var world=new WorldId("test:stock-native-rules");var home=new SubjectId("settlement:stock");
        var owner=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.RESOURCE_CUSTODY,home);
        var physical=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION,home);
        var security=new CanonicalOwnerId(world,CanonicalOwnerId.Kind.SETTLEMENT_SECURITY,home);
        var lotId=new SubjectId("lot:arrows");var accountId=new SubjectId("account:drop");var entity=UUID.randomUUID();
        var account=new CustodyAccount(accountId,new ResourceCustody.Ground(entity,new BlockPosition(0,65,0)),Map.of(lotId,4),Map.of());
        var binding=new PhysicalStackBinding(new SubjectId("binding:drop"),accountId,new PhysicalStackAddress.WorldEntity(entity),1,"minecraft:arrow",Map.of(lotId,4),Map.of());
        var resources=new FungibleResourceLedger(Map.of(lotId,new ResourceLot(lotId,home,"minecraft:arrow",4,"earned",List.of())),Map.of(),Map.of(accountId,account),Map.of(binding.id(),binding));
        var state=io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(owner,resources,Map.of(security,Set.of(ActorActivityKind.GUARD)));
        var effect=new ResourceStockNativeEffect.GroundExit(account,binding,1,ResourceStockNativeEffect.Exit.DESTROYED,Optional.empty(),binding.lotQuantities(),Optional.of(ResourceStockNativeEffect.Removal.KILLED));
        var request=state.prepareNative(UUID.randomUUID(),effect,"a".repeat(64),0);
        try(var rules=new ResourceStockRules(1)) {
            assertTrue(rules.admits(state,request));state=state.apply(request);
            var competing=new ResourceStockNativeChange.Prepared(owner,new OwnerOperationId(owner,OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE,2),effect,UUID.randomUUID(),"b".repeat(64));
            assertFalse(rules.admits(state,competing));
            var ambiguous=new ResourceStockNativeChange.Observed(request,new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME,71),
                    ResourceStockChange.Outcome.AMBIGUOUS,request.intentId(),request.fingerprint());
            assertTrue(rules.admits(state,ambiguous));state=state.apply(ambiguous);assertEquals(4,state.resources().lots().get(lotId).quantity());
            var applied=new ResourceStockNativeChange.Observed(request,ambiguous.operation(),ResourceStockChange.Outcome.APPLIED,request.intentId(),request.fingerprint());
            assertTrue(rules.admits(state,applied));state=state.apply(applied);assertTrue(state.resources().accounts().isEmpty());
            var closed=new ResourceStockNativeChange.Closed(applied,new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED,71));
            assertTrue(rules.admits(state,closed));state=state.apply(closed);
            var acknowledged=new ResourceStockNativeChange.Acknowledged(closed,new OwnerOperationId(physical,OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED,71));
            assertTrue(rules.admits(state,acknowledged));state=state.apply(acknowledged);
            assertEquals(1,state.nativeEffects().admitted());assertTrue(state.nativeEffects().closed().isEmpty());assertFalse(rules.admits(state,request));
        }
    }
}
