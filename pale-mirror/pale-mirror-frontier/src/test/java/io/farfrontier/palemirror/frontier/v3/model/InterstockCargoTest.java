package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Semantic ownership counterexamples, not native-game evidence. */
class InterstockCargoTest {
    private static final WorldId WORLD = new WorldId("test:interstock");
    private static final SubjectId SELLER = new SubjectId("settlement:seller"), BUYER = new SubjectId("settlement:buyer"), ACTOR = new SubjectId("resident:courier");
    private static final SubjectId SOURCE = new SubjectId("container:seller"), RECEIVER = new SubjectId("container:buyer"), LOT = new SubjectId("lot:finite-coal"), CHILD = new SubjectId("lot:purchased-coal");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final CanonicalOwnerId TRADE = owner(CanonicalOwnerId.Kind.TRADE, BUYER), FROM = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SELLER), TO = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, BUYER);
    private static final ResourceCargoPermit PERMIT = permit();
    private static ResourceCargoPermit permit() {
        var acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR), new OwnerOperationId(TRADE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0,
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.TRADE_TRANSPORT, new SubjectId("work:trade"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var pickup = new ShipmentEndpoint.Storage(SELLER, SOURCE, SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(0, 70, 0));
        var receiving = new ShipmentEndpoint.Storage(BUYER, RECEIVER, SurfaceAnchor.at(9, 74, 0), Optional.empty(), SurfaceAnchor.at(9, 74, 0));
        return new ResourceCargoPermit(new SubjectId("trade:one"), FROM, TO, new ResidentAuthorityState.Grant(acquire, acquire.successor()),
                ContainerResourceAccounts.id(new ResourceCustody.Container(SOURCE)), new SubjectId("custody:trade-courier"),
                new ClaimAllocation(new SubjectId("claim:trade"), acquire.activity().owner(), SELLER, "minecraft:coal", 2, Map.of(LOT, 2), ClaimPurpose.GOODS_TRADE), pickup, receiving, Map.of(LOT, CHILD));
    }
    private static OwnerOperationId operation(OwnerOperationId.Kind kind) { return new OwnerOperationId(TRADE, kind, 1); }
    private static ResourceStockState source() {
        var account = new CustodyAccount(PERMIT.sourceAccount(), new ResourceCustody.Container(SOURCE), Map.of(LOT, 6), Map.of());
        return ResourceStockState.fresh(FROM, new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, SELLER, "minecraft:coal", 6, "finite-input", List.of())), Map.of(), Map.of(account.id(), account), Map.of()),
                Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, SELLER), Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(FROM, SOURCE))));
    }
    private static ResourceStockState receiver() {
        return ResourceStockState.fresh(TO, FungibleResourceLedger.empty(), Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, BUYER), Set.of(ActorActivityKind.MEAL)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(TO, RECEIVER))));
    }
    private static ResourceStockState ledger(ResourceStockState state, FungibleResourceLedger value) {
        return new ResourceStockState(state.owner(), state.revision(), value, state.sources(), state.controllers(), state.access(), state.accessSequences(), state.operationSequences(),
                state.pending(), state.closed(), state.unattempted(), state.cold(), state.stationUses(), state.nativeEffects(), state.extractions(), state.cargo());
    }
    private static ActorContainerItemOrder take() {
        return new ActorContainerItemOrder(PERMIT.carrier().execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(PERMIT.sourceAccount(), PERMIT.pickup().custody(), PERMIT.cargoAccount(), new ResourceCustody.Actor(ACTOR),
                        Optional.of(PERMIT.claim().id()), "minecraft:coal", Map.of(LOT, 2)),
                PERMIT.pickup().pickupPort(), PERMIT.pickup().station(), new ActorItemSlot.Pocket(0), 1, 1);
    }
    @Test void carriedSplitKeepsActualLineageAndBindingsAndCannotBeImportedTwiceOrUsedBeforeReceipt() {
        for (boolean bound : List.of(false, true)) {
            var sender = source().apply(new ResourceCargoChange.Admit(FROM, operation(OwnerOperationId.Kind.CARGO_ADMIT), PERMIT, ResourceCargoChange.Role.SOURCE));
            assertEquals(Set.of(FROM, TO), sender.cargo().retainedCustodians(ACTOR));
            assertEquals(Set.of(ACTOR), sender.cargo().carriers()); assertTrue(sender.cargo().pinnedActors().isEmpty());
            assertTrue(sender.cargo().retainedCustodians(new SubjectId("resident:other")).isEmpty());
            var carried = sender.resources().previewUnboundActorTransfer(take());
            if (bound) carried = carried.rebind(PERMIT.cargoAccount(), 7, List.of(new PhysicalStackBinding(new SubjectId("binding:pocket"), PERMIT.cargoAccount(),
                    new PhysicalStackAddress.ActorPocket(ACTOR, ActorBodyId.entityId(WORLD, ACTOR), 0), 7, "minecraft:coal", Map.of(LOT, 2), Map.of(PERMIT.claim().id(), 2))));
            sender = ledger(sender, carried);
            var export = new ResourceCargoChange.Export(FROM, operation(OwnerOperationId.Kind.CARGO_EXPORT), PERMIT); sender = sender.apply(export);
            assertSame(sender, sender.apply(export)); assertEquals(4, sender.resources().totalQuantity(SELLER, "minecraft:coal"));
            assertTrue(sender.cargo().pinnedActors().contains(ACTOR)); var parcel = sender.cargo().latest(TRADE).orElse(null).parcel().orElseThrow();
            assertEquals(List.of(LOT), parcel.lots().get(CHILD).lineage()); assertEquals(bound ? 1 : 0, parcel.bindings().size());
            var buyer = receiver().apply(new ResourceCargoChange.Admit(TO, operation(OwnerOperationId.Kind.CARGO_ADMIT), PERMIT, ResourceCargoChange.Role.DESTINATION));
            var imported = new ResourceCargoChange.Import(TO, operation(OwnerOperationId.Kind.CARGO_IMPORT), PERMIT, parcel); buyer = buyer.apply(imported);
            assertSame(buyer, buyer.apply(imported)); assertEquals(2, buyer.resources().totalQuantity(BUYER, "minecraft:coal"));
            assertEquals(0, buyer.resources().unclaimedQuantity(PERMIT.cargoAccount(), BUYER, "minecraft:coal"));
            var pending = buyer; assertThrows(IllegalArgumentException.class, () -> pending.apply(new ResourceCargoChange.Complete(TO, operation(OwnerOperationId.Kind.CARGO_COMPLETE), PERMIT)));
            assertEquals(sender, ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(sender))); assertEquals(buyer, ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(buyer)));
            sender = sender.apply(new ResourceCargoChange.Acknowledge(FROM, operation(OwnerOperationId.Kind.CARGO_ACKNOWLEDGE), PERMIT));
            assertTrue(sender.cargo().pinnedActors().isEmpty()); assertTrue(sender.cargo().retainedCustodians(ACTOR).isEmpty()); assertTrue(sender.cargo().carriers().isEmpty()); var retired = sender;
                    assertThrows(IllegalArgumentException.class, () -> retired.apply(export));
            assertThrows(IllegalArgumentException.class, () -> parcel.attach(pending.resources()));
        }
    }
    @Test void cancellationAfterPickupCannotRefundAwayTheCarriedAllocation() {
        var initial = source().apply(new ResourceCargoChange.Admit(FROM, operation(OwnerOperationId.Kind.CARGO_ADMIT), PERMIT, ResourceCargoChange.Role.SOURCE));
        var cancel = new ResourceCargoChange.Cancel(FROM, operation(OwnerOperationId.Kind.CARGO_CANCEL), PERMIT, ResourceCargoChange.Role.SOURCE);
        var carried = ledger(initial, initial.resources().previewUnboundActorTransfer(take()));
        assertThrows(IllegalArgumentException.class, () -> carried.apply(cancel));
        var cancelled = initial.apply(cancel); assertEquals(6, cancelled.resources().unclaimedQuantity(PERMIT.sourceAccount(), SELLER, "minecraft:coal"));
        var oldSchema = ResourceStockCodec.snapshot(cancelled); oldSchema[0] = 15;
        assertThrows(IllegalArgumentException.class, () -> ResourceStockCodec.snapshot(oldSchema));
    }
    @Test void moneyHoldRejectsOvercommitStaleSettlementAndDoublePaymentAcrossCheckpoint() {
        var finance = owner(CanonicalOwnerId.Kind.FINANCE, new SubjectId("finance:treasuries"));
        var money = new EconomicLedger(Map.of(BUYER, new EconomicAccount(BUYER, EconomicOwnerKind.SETTLEMENT_TREASURY, EconomicAccountStatus.ACTIVE, FixedScalar.whole(10), FixedScalar.ZERO),
                SELLER, new EconomicAccount(SELLER, EconomicOwnerKind.SETTLEMENT_TREASURY, EconomicAccountStatus.ACTIVE, FixedScalar.ZERO, FixedScalar.ZERO)));
        var initial = new FinanceOwnerState(finance, 0, money, Map.of());
        var costly = new FinancialReservation(new SubjectId("reservation:too-much"), BUYER, SELLER, PERMIT.delivery(), FixedScalar.whole(11));
        assertThrows(IllegalArgumentException.class, () -> initial.apply(new FinanceChange.Hold(finance, operation(OwnerOperationId.Kind.FINANCE_HOLD), costly)));
        var funds = new FinancialReservation(new SubjectId("reservation:trade"), BUYER, SELLER, PERMIT.delivery(), FixedScalar.whole(7));
        var held = initial.apply(new FinanceChange.Hold(finance, operation(OwnerOperationId.Kind.FINANCE_HOLD), funds));
        assertEquals(FixedScalar.whole(3), held.ledger().availableToReserve(BUYER));
        assertThrows(IllegalArgumentException.class, () -> held.apply(new FinanceChange.Hold(finance, new OwnerOperationId(TRADE, OwnerOperationId.Kind.FINANCE_HOLD, 2), costly)));
        var restored = FinanceOwnerCodec.snapshot(FinanceOwnerCodec.snapshot(held));
        var settle = new FinanceChange.Settle(finance, operation(OwnerOperationId.Kind.FINANCE_SETTLE), funds); var paid = restored.apply(settle);
        assertEquals(FixedScalar.whole(3), paid.ledger().require(BUYER).balance()); assertEquals(FixedScalar.whole(7), paid.ledger().require(SELLER).balance()); assertSame(paid, paid.apply(settle));
        assertThrows(IllegalArgumentException.class, () -> paid.apply(new FinanceChange.Cancel(finance, operation(OwnerOperationId.Kind.FINANCE_CANCEL), funds)));
    }
}
