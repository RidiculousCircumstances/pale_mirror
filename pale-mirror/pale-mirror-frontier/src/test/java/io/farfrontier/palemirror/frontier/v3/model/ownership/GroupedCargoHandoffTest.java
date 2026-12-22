package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure custody sequence; no claim of a native journey or physical loading. */
class GroupedCargoHandoffTest {
    private static final WorldId WORLD = new WorldId("test:grouped-cargo");
    private static final SubjectId SELLER = new SubjectId("test:seller"), BUYER = new SubjectId("test:buyer"), PACK = new SubjectId("test:pack");
    private static final SubjectId FROM = new SubjectId("test:source"), TO = new SubjectId("test:receiver"), CHEST = new SubjectId("test:chest"), LOT = new SubjectId("test:wheat");
    private static final CanonicalOwnerId SOURCE = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, SELLER), DESTINATION = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, BUYER);
    private static final CanonicalOwnerId TRANSPORT = owner(CanonicalOwnerId.Kind.TRANSPORT, BUYER);
    private static final TransportAsset ASSET = new TransportAsset(PACK, BUYER, TransportAsset.Kind.CHEST_DONKEY, CHEST, 15, SurfaceAnchor.at(0, 64, 0), Optional.empty());
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(WORLD, kind, subject); }
    private static ResourceCargoPermit permit(int index) {
        var mission = new SubjectId("test:mission");
        var acquire = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, PACK), op(OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, mission,
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var claim = new ClaimAllocation(new SubjectId("test:claim-" + index), mission, SELLER, "minecraft:wheat", 64, Map.of(LOT, 64), ClaimPurpose.GOODS_TRADE);
        var pickup = new ShipmentEndpoint.Storage(SELLER, FROM, SurfaceAnchor.at(0, 64, 0), Optional.empty(), SurfaceAnchor.at(0, 64, 0));
        var receiving = new ShipmentEndpoint.Storage(BUYER, TO, SurfaceAnchor.at(8, 64, 0), Optional.empty(), SurfaceAnchor.at(8, 64, 0));
        return new ResourceCargoPermit(new SubjectId("test:parcel-" + index), SOURCE, DESTINATION, new ResidentAuthorityState.Grant(acquire, acquire.successor()),
                ContainerResourceAccounts.id(new ResourceCustody.Container(FROM)), new SubjectId("test:cargo-" + index), claim, pickup, receiving,
                Map.of(LOT, new SubjectId("test:purchased-" + index)), Optional.of(CHEST));
    }
    private static OwnerOperationId op(OwnerOperationId.Kind kind, long sequence) { return new OwnerOperationId(TRANSPORT, kind, sequence); }
    private static ResourceStockState state(CanonicalOwnerId owner, SubjectId warehouse, FungibleResourceLedger ledger) {
        return ResourceStockState.fresh(owner, ledger, Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, owner.subject()), Set.of(ActorActivityKind.MEAL)),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(owner, warehouse))), Map.of(CHEST, ASSET));
    }
    private static ActorContainerItemOrder take(ResourceCargoPermit permit) {
        return new ActorContainerItemOrder(permit.carrier().execution().activityOwnerId(), PACK, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(permit.sourceAccount(), permit.pickup().custody(), permit.cargoAccount(), permit.carriedCustody(),
                    Optional.of(permit.claim().id()), permit.claim().itemKind(), permit.claim().lotQuantities()), permit.pickup().pickupPort(), permit.pickup().station(), new ActorItemSlot.AttachedStorage(CHEST), 1, 1);
    }
    private static ResourceStockState transfer(ResourceStockState stock, ResourceCargoPermit permit, ActorContainerItemOrder order, long sequence) {
        var access = new ResourceStockChange.Borrow(stock.owner(), op(OwnerOperationId.Kind.RESOURCE_BORROW, 2 * sequence - 1), TRANSPORT, permit.carrier());
        stock = stock.apply(access);
        var physical = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PACK);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(order.station(), ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY),
                FencedRecoveryState.empty()), Optional.empty());
        var vacancy = new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var source = stock.sources().containers().get(order.containerEndpoint().containerId());
        var capacity = order.direction() == ActorContainerItemOrder.Direction.TAKE ? Optional.<ColdContainerCapacity>empty()
                : Optional.of(new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, stock.owner().subject()), source, ContainerCompartmentLayout.stock(9), Set.of()));
        var change = new ResourceStockColdChange.Transfer(stock.owner(), op(OwnerOperationId.Kind.RESOURCE_TRANSFER, sequence), access,
                new ResourceStockColdChange.Actor(body, vacancy), order, source, capacity);
        stock = stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(change)));
        return stock.apply(new ResourceStockChange.Release(stock.owner(), op(OwnerOperationId.Kind.RESOURCE_RELEASE, 2 * sequence), access));
    }
    @Test void twoParcelsShareOneMissionWithoutForcingFirstDeliveryAndRecoveryCannotDuplicateEither() {
        var lot = new ResourceLot(LOT, SELLER, "minecraft:wheat", 128, "harvest", List.of());
        var account = new CustodyAccount(ContainerResourceAccounts.id(new ResourceCustody.Container(FROM)), new ResourceCustody.Container(FROM), Map.of(LOT, 128), Map.of());
        var source = state(SOURCE, FROM, new FungibleResourceLedger(Map.of(LOT, lot), Map.of(), Map.of(account.id(), account), Map.of()));
        var receiver = state(DESTINATION, TO, FungibleResourceLedger.empty()); var permits = List.of(permit(0), permit(1));
        for (int i = 0; i < permits.size(); i++) {
            var p = permits.get(i);
            source = source.apply(new ResourceCargoChange.Admit(SOURCE, op(OwnerOperationId.Kind.CARGO_ADMIT, i + 1), p, ResourceCargoChange.Role.SOURCE));
            receiver = receiver.apply(new ResourceCargoChange.Admit(DESTINATION, op(OwnerOperationId.Kind.CARGO_ADMIT, i + 1), p, ResourceCargoChange.Role.DESTINATION));
        }
        assertEquals(2, source.cargo().entries().size());
        for (int i = 0; i < permits.size(); i++) {
            var p = permits.get(i); source = transfer(source, p, take(p), i + 1);
            var export = new ResourceCargoChange.Export(SOURCE, op(OwnerOperationId.Kind.CARGO_EXPORT, i + 1), p);
            source = source.apply(export);
            source = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(source));
            assertSame(source, source.apply(export));
            var exportedEntry = source.cargo().entry(TRANSPORT, p.delivery());
            assertEquals(ResourceCargoState.Phase.EXPORTED, exportedEntry.phase());
            assertEquals(ResourceCargoState.Phase.RESERVED, receiver.cargo().entry(TRANSPORT, p.delivery()).phase());
            var parcel = exportedEntry.parcel().orElseThrow();
            assertEquals(Optional.of(PACK), parcel.attachedActor());
            assertEquals(128, source.resources().totalQuantity(SELLER, "minecraft:wheat")
                    + receiver.resources().totalQuantity(BUYER, "minecraft:wheat") + parcel.quantity());
            var arrival = new ResourceCargoChange.Import(DESTINATION, op(OwnerOperationId.Kind.CARGO_IMPORT, i + 1), p, parcel);
            receiver = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(receiver.apply(arrival)));
            assertSame(receiver, receiver.apply(arrival));
            assertEquals(ResourceCargoState.Phase.IMPORTED, receiver.cargo().entry(TRANSPORT, p.delivery()).phase());
            assertEquals(ResourceCargoState.Phase.EXPORTED, source.cargo().entry(TRANSPORT, p.delivery()).phase());
            assertEquals(128, source.resources().totalQuantity(SELLER, "minecraft:wheat")
                    + receiver.resources().totalQuantity(BUYER, "minecraft:wheat"));
            var acknowledged = new ResourceCargoChange.Acknowledge(SOURCE, op(OwnerOperationId.Kind.CARGO_ACKNOWLEDGE, i + 1), p);
            source = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(source.apply(acknowledged)));
            assertSame(source, source.apply(acknowledged));
            assertEquals(ResourceCargoState.Phase.FINISHED, source.cargo().entry(TRANSPORT, p.delivery()).phase());
            assertTrue(source.cargo().entry(TRANSPORT, p.delivery()).parcel().isEmpty());
            assertEquals(ResourceCargoState.Phase.IMPORTED, receiver.cargo().entry(TRANSPORT, p.delivery()).phase());
        }
        assertEquals(2, receiver.cargo().entries().values().stream().filter(entry -> entry.phase() == ResourceCargoState.Phase.IMPORTED).count());
        assertEquals(128, receiver.resources().lots().values().stream().mapToInt(ResourceLot::quantity).sum()); assertTrue(source.resources().lots().isEmpty());
        var first = permits.getFirst(); var parcel = receiver.cargo().entry(TRANSPORT, first.delivery()).parcel().orElseThrow();
        var warehouse = new ResourceCustody.Container(TO);
        var place = new ActorContainerItemOrder(first.carrier().execution().activityOwnerId(), PACK, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(first.cargoAccount(), first.carriedCustody(), ContainerResourceAccounts.id(warehouse), warehouse,
                    Optional.of(first.claim().id()), "minecraft:wheat", parcel.account().lotQuantities()), first.receiving().receivingPort(), first.receiving().station(), new ActorItemSlot.AttachedStorage(CHEST), 2, 1);
        receiver = transfer(receiver, first, place, 1);
        var complete = new ResourceCargoChange.Complete(DESTINATION, op(OwnerOperationId.Kind.CARGO_COMPLETE, 1), first);
        receiver = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(receiver.apply(complete)));
        assertSame(receiver, receiver.apply(complete));
        assertEquals(ResourceCargoState.Phase.FINISHED, receiver.cargo().entry(TRANSPORT, first.delivery()).phase());
        assertEquals(ResourceCargoState.Phase.IMPORTED, receiver.cargo().entry(TRANSPORT, permits.getLast().delivery()).phase());
        receiver = receiver.apply(new ResourceCargoChange.Admit(DESTINATION, op(OwnerOperationId.Kind.CARGO_ADMIT, 3), permit(2), ResourceCargoChange.Role.DESTINATION));
        var recovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(receiver));
        assertNull(recovered.cargo().entry(TRANSPORT, first.delivery()));
        assertThrows(IllegalArgumentException.class, () -> recovered.apply(new ResourceCargoChange.Admit(DESTINATION, op(OwnerOperationId.Kind.CARGO_ADMIT, 1), first, ResourceCargoChange.Role.DESTINATION)));
        assertEquals(128, recovered.resources().lots().values().stream().mapToInt(ResourceLot::quantity).sum());
    }
    @Test void resumedCarrierRebindsEveryParcelUsingDistinctOperationsWithoutChangingTheirQuantity() {
        var template = permit(0).carrier().request(); var human = new SubjectId("test:human-carrier");
        var request = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, human), template.operation(), template.expectedGeneration(),
                template.predecessor(), template.activity(), template.admission(), template.continuation());
        var old = new ResidentAuthorityState.Grant(request, request.successor());
        var permits = List.of(permit(0), permit(1)).stream().map(value -> new ResourceCargoPermit(value.delivery(), value.source(), value.destination(), old,
                value.sourceAccount(), value.cargoAccount(), value.claim(), value.pickup(), value.receiving(), value.splitLots())).toList();
        var p0 = permits.getFirst(); var p1 = permits.getLast();
        var mealOwner = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, BUYER);
        var authority = ResidentAuthorityState.vacant(old.request().target(), Map.of(TRANSPORT, Set.of(ActorActivityKind.GROUP_MEMBER), mealOwner, Set.of(ActorActivityKind.MEAL)))
                .opened(old.request()).completed();
        var body = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, human);
        var meal = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(mealOwner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), authority.generation(), Optional.of(old.execution()),
                new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, new SubjectId("test:temporary-meal"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        authority = authority.opened(meal).checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.ACTIVITY, TRANSPORT))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(meal, ResidentAuthorityChange.Party.PHYSICAL, body)).completed();
        assertTrue(authority.resumption(TRANSPORT, old.execution()).isEmpty());
        var release = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(mealOwner, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), authority.generation(), meal.successor());
        authority = authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, mealOwner))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, body)).completed();
        assertTrue(authority.current().isEmpty()); assertEquals(old, authority.continuations().getFirst());
        assertTrue(authority.resumption(mealOwner, old.execution()).isEmpty());
        var resume = authority.resumption(TRANSPORT, old.execution()).orElseThrow();
        authority = authority.opened(resume).checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, TRANSPORT))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.PHYSICAL, body)).completed();
        var grant = authority.current().orElseThrow(); assertTrue(authority.permitsActuation(grant.execution()));
        var lot = new ResourceLot(LOT, SELLER, "minecraft:wheat", 128, "finite-input", List.of());
        var account = new CustodyAccount(p0.sourceAccount(), p0.pickup().custody(), Map.of(LOT, 128), Map.of());
        var source = state(SOURCE, FROM, new FungibleResourceLedger(Map.of(LOT, lot), Map.of(), Map.of(account.id(), account), Map.of()));
        int index = 0;
        for (var original : List.of(p0, p1)) {
            source = source.apply(new ResourceCargoChange.Admit(SOURCE, op(OwnerOperationId.Kind.CARGO_ADMIT, ++index), original, ResourceCargoChange.Role.SOURCE));
            var rebound = new ResourceCargoChange.Rebind(SOURCE, op(OwnerOperationId.Kind.CARGO_REBIND, 30 + index), original.withCarrier(grant), ResourceCargoChange.Role.SOURCE, old.execution().generation());
            source = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(source.apply(ResourceStockCodec.event(ResourceStockCodec.event(rebound)))));
            assertSame(source, source.apply(rebound));
        }
        assertEquals(2, source.cargo().entries().size());
        assertTrue(source.cargo().entries().values().stream().allMatch(entry -> entry.permit().carrier().equals(grant)));
        assertEquals(128, source.resources().totalQuantity(SELLER, "minecraft:wheat"));
    }

}
