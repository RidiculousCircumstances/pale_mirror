package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Shared item/body/stock owners admit the declared cultivation controller without a guard assignment. */
class CultivationResourceAdmissionTest {
    @Test void independentFarmerCanBorrowToolAndStockButCannotImpersonateHouseholdOrAnotherFieldExecution() {
        var registration = ExactEquipmentOwnerRecoveryTest.registration(); var world = registration.owner().world();
        var original = ExactEquipmentOwnerRecoveryTest.fixture(registration, "field").declaration().source();
        var home = original.item().economicOwnerId(); var farmer = new SubjectId("resident:farmer"); var work = new SubjectId("field-work:one");
        var controller = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, home);
        var household = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, farmer),
                new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, work, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var vacant = ResidentAuthorityState.vacant(acquire.target(), Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST), household, Set.of(ActorActivityKind.MEAL)));
        var authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(vacant.opened(acquire).completed()));
        var grant = authority.current().orElseThrow(); assertTrue(authority.permitsActuation(grant.execution()));
        var item = new ExactItemStack(original.item().id(), home, "minecraft:stone_hoe", 1, original.item().custody(), new ItemCondition(131, 0));
        var seed = new ExactEquipmentGenesis(item, original.container(), original.surface(), original.warehouse().orElseThrow().custody());
        var initial = seed.initial(world); var claim = OwnedFieldEquipmentVisit.reserve(initial, grant, seed.container().storage().orElseThrow().endpoint(), 2);
        try (var equipmentRules = new ExactEquipmentRules(1); var stockRules = new ResourceStockRules(1)) {
            assertTrue(equipmentRules.admits(initial, claim));
            var heldClaim = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(initial.apply(claim)));
            var actuation = new ActorActuationId(new ActorBodyId(farmer, 1), grant.execution());
            var issue = OwnedFieldEquipmentVisit.transfer(heldClaim, grant, claim.operation(), actuation, claim.source(),
                    (InventoryCustody.ContainerSlot) item.custody(), seed.custody(), new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO),
                    PhysicalIntentKind.EQUIPMENT_ISSUE, 3, 10);
            assertTrue(equipmentRules.admits(heldClaim, issue)); assertFalse(heldClaim.nativePending());
            // Every declaration dimension is required before an item can dispatch a handoff.
            var visit = issue.visit();
            assertThrows(NullPointerException.class, () -> new EquipmentVisit(visit.direction(), null, visit.origin()));
            assertThrows(IllegalArgumentException.class, () -> visit.require(household, grant.execution()));
            assertThrows(IllegalArgumentException.class, () -> visit.require(controller,
                    new ActorExecutionId(farmer, ActorActivityKind.GUARD, work, grant.execution().generation())));
            for (var kind : List.of(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, ServiceAccessDemand.Kind.FORESTRY)) {
                var forgedVisit = new EquipmentVisit(visit.direction(), new EquipmentServiceRequest(
                        new ServiceAccessDemand.Identity(kind, work, farmer, seed.container().id()), 10), visit.origin());
                assertThrows(IllegalArgumentException.class, () -> forgedVisit.require(controller, grant.execution()));
            }
            for (var identity : List.of(
                    new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.FIELD_HARVEST, new SubjectId("field-work:other"), farmer, seed.container().id()),
                    new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.FIELD_HARVEST, work, new SubjectId("resident:other"), seed.container().id()))) {
                var forgedVisit = new EquipmentVisit(visit.direction(), new EquipmentServiceRequest(identity, 10), visit.origin());
                assertThrows(IllegalArgumentException.class, () -> forgedVisit.require(controller, grant.execution()));
            }
            assertEquals(issue, ExactEquipmentCodec.event(ExactEquipmentCodec.event(issue)));
            var legacy = ExactEquipmentCodec.event(issue); legacy[0] = 19;
            assertThrows(RuntimeException.class, () -> ExactEquipmentCodec.event(legacy));
            var transfer = heldClaim.apply(issue); assertTrue(transfer.nativePending());
            var physical = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, farmer);
            var observed = new ExactEquipmentChange.Observed(issue, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, 7),
                    ExactEquipmentChange.Outcome.APPLIED, UUID.randomUUID(), "a".repeat(64));
            var adopted = transfer.apply(observed); assertTrue(adopted.nativePending(), "body departure still waits for the exact native closure");
            var closed = adopted.apply(new ExactEquipmentChange.Closed(observed, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, 7)));
            assertFalse(closed.nativePending()); assertEquals(new InventoryCustody.Actor(farmer), closed.item().custody());
            assertEquals(ServiceAccessDemand.Kind.FIELD_HARVEST, issue.visit().service().identity().kind());
            // The same exact owner can serve an absent farmer from a real native
            // container without inventing an ActorActuationId or COLD lease.
            var sourceOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
            var loadingSource = ResourceStockSource.fresh(sourceOwner, seed.container().id()).begin(
                    new OwnerOperationId(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, home),
                        OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1), List.of(), ContainerExactImage.empty(sourceOwner, seed.container().id()));
            var nativeSource = loadingSource.loaded(loadingSource.loading().orElseThrow());
            var absentOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, farmer);
            var absentBody = new ActorBodyOwnerState(new ActorBodyState(absentOwner,
                    ActorLocation.standingOn(claim.source().station(), ActorKind.RESIDENT,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var absent = new ResourceStockColdChange.Actor(absentBody,
                    new ActorColdTravel.Vacancy(absentOwner, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var sourceIssue = new ExactEquipmentChange.SourceTransfer(initial.owner(), issue.operation(), claim.operation(), heldClaim.revision(), heldClaim.item(),
                    grant, absent, issue.visit(), issue.endpoint(), issue.slot(), issue.containerCustody(), nativeSource);
            assertTrue(equipmentRules.admits(heldClaim, sourceIssue));
            assertEquals(sourceIssue, ExactEquipmentCodec.event(ExactEquipmentCodec.event(sourceIssue)));
            var sourcePending = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(heldClaim.apply(sourceIssue)));
            assertEquals(item, sourcePending.item(), "preparation cannot take a native item before its observed container result");
            var sourceObserved = new ExactEquipmentChange.Observed(sourceIssue,
                    new OwnerOperationId(absentOwner, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, 8), ExactEquipmentChange.Outcome.APPLIED, UUID.randomUUID(), "b".repeat(64));
            var sourceTaken = sourcePending.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(sourceObserved)));
            assertTrue(sourceTaken.nativePending());
            assertEquals(new InventoryCustody.Actor(farmer), sourceTaken.item().custody());
            assertSame(sourceTaken, sourceTaken.apply(sourceObserved), "duplicate container receipt cannot issue another exact item");
            var sourceClosed = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(sourceTaken.apply(new ExactEquipmentChange.Closed(sourceObserved,
                    new OwnerOperationId(absentOwner, OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, 8)))));
            assertFalse(sourceClosed.nativePending()); assertEquals(item.condition(), sourceClosed.item().condition());
            var returnVisit = new EquipmentVisit(ActorContainerItemOrder.Direction.PLACE, issue.visit().service(), issue.visit().origin());
            var sourceReturn = new ExactEquipmentChange.SourceTransfer(initial.owner(), new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, 4),
                    claim.operation(), sourceClosed.revision(), sourceClosed.item(), grant, absent, returnVisit, issue.endpoint(), issue.slot(), issue.containerCustody(), nativeSource);
            assertTrue(equipmentRules.admits(sourceClosed, sourceReturn));
            var returnedObserved = new ExactEquipmentChange.Observed(sourceReturn, new OwnerOperationId(absentOwner, OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, 9),
                    ExactEquipmentChange.Outcome.APPLIED, UUID.randomUUID(), "c".repeat(64));
            var returned = sourceClosed.apply(sourceReturn).apply(returnedObserved).apply(new ExactEquipmentChange.Closed(returnedObserved,
                    new OwnerOperationId(absentOwner, OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, 9)));
            assertEquals(item, returned.item(), "source-only round trip preserves exact identity, quantity and durability");
            assertTrue(absentBody.body().recovery().current().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> new ExactEquipmentChange.SourceTransfer(initial.owner(), issue.operation(), claim.operation(), heldClaim.revision(), heldClaim.item(),
                    grant, absent, issue.visit(), issue.endpoint(), issue.slot(), issue.containerCustody(), loadingSource), "loading is readiness, never mutation authority");

            var differentAcquire = new ResidentAuthorityChange.Acquire(acquire.target(), acquire.operation(), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, new SubjectId("field-work:other"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var otherGrant = new ResidentAuthorityState.Grant(differentAcquire, differentAcquire.successor());
            assertThrows(IllegalArgumentException.class, () -> OwnedFieldEquipmentVisit.transfer(heldClaim, otherGrant, claim.operation(), actuation, claim.source(),
                    (InventoryCustody.ContainerSlot) item.custody(), seed.custody(), issue.visit().origin(), PhysicalIntentKind.EQUIPMENT_ISSUE, 4, 10));
            var stockOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
            var stock = OwnedStockFixtures.fresh(stockOwner, FungibleResourceLedger.empty(), Map.of(controller, Set.of(ActorActivityKind.FIELD_HARVEST)));
            var borrow = new ResourceStockChange.Borrow(stockOwner, new OwnerOperationId(controller, OwnerOperationId.Kind.RESOURCE_BORROW, 4), controller, grant);
            assertTrue(stockRules.admits(stock, borrow));
            var container = seed.container().id();
            var portion = new ActorContainerItemOrder.Portion.Fungible(new SubjectId("account:harvest"), new ResourceCustody.Actor(farmer),
                    new SubjectId("account:warehouse"), new ResourceCustody.Container(container), Optional.empty(), "minecraft:wheat", Map.of(new SubjectId("lot:harvest"), 2));
            var deposit = new ActorContainerItemOrder(work, farmer, ActorContainerItemOrder.Direction.PLACE, portion,
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(container), claim.source().station(), new ActorItemSlot.Pocket(0), 1, 1);
            assertDoesNotThrow(() -> ResourceStockTransferScope.require(borrow, deposit), "a farmer's deposit must not use meal TAKE-only admission");
            var foreign = new ActorContainerItemOrder(new SubjectId("field-work:other"), farmer, deposit.direction(), portion,
                    deposit.containerEndpoint(), deposit.station(), deposit.actorSlot(), 1, 1);
            assertThrows(IllegalArgumentException.class, () -> ResourceStockTransferScope.require(borrow, foreign));
            var borrowed = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(borrow)));
            assertEquals(borrow, borrowed.access().get(controller)); assertFalse(borrowed.access().containsKey(household));
            assertThrows(IllegalArgumentException.class, () -> new ResourceStockChange.Borrow(stockOwner, borrow.operation(), household, grant));
        }
        var forged = new ResidentAuthorityChange.Acquire(acquire.target(), new OwnerOperationId(household, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), acquire.activity(), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> vacant.opened(forged));
    }
}
