package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.TransportJourneyTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Lost inputs/full receivers through actual stock transitions and snapshot
 * recovery. Explicit COLD positions isolate protocol, not native pathfinding. */
class TransportRecoveryTest {
    private static SubjectId id(String value) { return new SubjectId("test:" + value); }
    private static OwnerOperationId op(OwnerOperationId.Kind kind, long sequence) { return new OwnerOperationId(OWNER, kind, sequence); }
    private static ResourceStockState stock(CanonicalOwnerId owner, FungibleResourceLedger resources, List<SubjectId> stores, TransportJob job) {
        var controllers = owner.subject().equals(HOME) ? Map.of(OWNER, Set.of(ActorActivityKind.GROUP_MEMBER))
                : Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, owner.subject()), Set.of(ActorActivityKind.MEAL));
        return ResourceStockState.fresh(owner, resources, controllers,
                ResourceStockSources.fresh(stores.stream().map(container -> ResourceStockSource.fresh(owner, container)).toList()),
                Map.of(job.asset().orElseThrow().containerId(), job.asset().orElseThrow().release(MISSION)));
    }
    private static TransportOwnerState step(TransportOwnerState state, TransportReview.Input input) {
        var change = TransportReview.review(state, input);
        if (change.isPresent()) state = TransportOwnerCodec.event(TransportOwnerCodec.event(change.orElseThrow())).apply(state);
        return TransportOwnerCodec.snapshot(TransportOwnerCodec.snapshot(state));
    }
    private static TransportReview.Input input(Fixture f, Map<CanonicalOwnerId, ResourceStockState> stocks, TransportReview.Inventory inventory,
            Optional<ResourceStockChange> refused, Optional<ActorContainerItemOrder> provision, Optional<ShipmentEndpoint> receiving) {
        var original = f.input(Map.of(PACK, END, GUIDE, END), Optional.empty());
        return new TransportReview.Input(original.members(), stocks, Optional.empty(), inventory, refused, 100, provision, receiving);
    }
    @Test void vanishedFoodAllocationIsReplacedAndLoadedOnceWithoutChangingDispatchIdentity() {
        var f = new Fixture(); var original = f.offer; var depot = id("food-replacement"); var lot = id("food-lot"); var personal = id("personal-food");
        var replacement = new ActorContainerItemOrder(MISSION, GUIDE, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(new ResourceCustody.Container(depot)), new ResourceCustody.Container(depot),
                    personal, new ResourceCustody.Actor(GUIDE), Optional.empty(), FoodCatalog.BREAD, Map.of(lot, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), END, new ActorItemSlot.Pocket(1), 3, 1);
        var missing = id("vanished-food");
        var oldPortion = new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(new ResourceCustody.Container(missing)), new ResourceCustody.Container(missing),
                personal, new ResourceCustody.Actor(GUIDE), Optional.empty(), FoodCatalog.BREAD, Map.of(id("vanished-lot"), 2));
        var old = new ActorContainerItemOrder(MISSION, GUIDE, replacement.direction(), oldPortion, new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(missing), END, replacement.actorSlot(), 1, 1);
        var plan = new ExpeditionProvisioning.Plan(FoodCatalog.BREAD, 100, Map.of(GUIDE, new ExpeditionProvisioning.PersonalSupply(GUIDE, 2, 2)), 0, 1,
                ExpeditionProvisioning.Transport.PACK_ANIMAL, ExpeditionProvisioning.Refusal.NONE);
        var offer = new TransportJob(original.id(), original.requester(), original.requestId(), original.itinerary(), original.group(), original.admissions(), Map.of(), original.asset(),
                original.home(), original.source(), original.destination(), plan, List.of(old), original.cargo(), original.cargoSlots(), TransportJob.Phase.ADMITTING, 0, 1);
        var account = new CustodyAccount(((ActorContainerItemOrder.Portion.Fungible) replacement.portion()).sourceAccountId(), new ResourceCustody.Container(depot), Map.of(lot, 2), Map.of());
        var home = stock(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, HOME, FoodCatalog.BREAD, 2, "finite-input", List.of())),
                Map.of(), Map.of(account.id(), account), Map.of()), List.of(missing, depot), offer);
        var permit = offer.cargo().getFirst(); var goodsLot = permit.claim().lotQuantities().keySet().iterator().next();
        var goodsAccount = new CustodyAccount(permit.sourceAccount(), permit.pickup().custody(), Map.of(goodsLot, 64), Map.of());
        var source = stock(permit.source(), new FungibleResourceLedger(Map.of(goodsLot, new ResourceLot(goodsLot, OTHER, "minecraft:wheat", 64, "harvest", List.of())),
                Map.of(), Map.of(goodsAccount.id(), goodsAccount), Map.of()), List.of(permit.pickup().containerId()), offer);
        // This recovery case starts after the funded merchandise admission.
        source = source.apply(new ResourceCargoChange.Admit(source.owner(), op(OwnerOperationId.Kind.CARGO_ADMIT, 1), permit, ResourceCargoChange.Role.SOURCE));
        home = home.apply(new ResourceCargoChange.Admit(home.owner(), op(OwnerOperationId.Kind.CARGO_ADMIT, 1), permit, ResourceCargoChange.Role.DESTINATION));
        var stocks = new HashMap<>(Map.of(source.owner(), source, home.owner(), home));
        var state = f.state.working(offer.phase(TransportJob.Phase.PROVISIONING), Optional.empty());
        assertTrue(TransportReview.review(state, input(f, stocks, TransportReview.Inventory.waiting(), Optional.empty(), Optional.empty(), Optional.empty())).isEmpty());
        state = step(state, input(f, stocks, TransportReview.Inventory.waiting(), Optional.empty(), Optional.of(replacement), Optional.empty()));
        assertTrue(state.job().orElseThrow().matchesRequest(offer)); assertEquals(List.of(old), state.job().orElseThrow().declaredSupplies());
        for (int i = 0; i < 12 && state.job().orElseThrow().phase() == TransportJob.Phase.PROVISIONING; i++) {
            var inventory = TransportReview.Inventory.waiting();
            if (state.resource().orElse(null) instanceof ResourceStockChange.Borrow borrow && home.accepted(borrow)) {
                var order = TransportReview.order(state.job().orElseThrow(), input(f, stocks, inventory, Optional.empty(), Optional.empty(), Optional.empty()));
                var cold = input(f, stocks, inventory, Optional.empty(), Optional.empty(), Optional.empty()).members().get(GUIDE).cold().orElseThrow();
                var transfer = new ResourceStockColdChange.Transfer(home.owner(), op(OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), borrow, cold, order,
                        home.sources().containers().get(depot), Optional.empty());
                inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.of(transfer), false);
            }
            state = step(state, input(f, stocks, inventory, Optional.empty(), Optional.empty(), Optional.empty()));
            if (state.resource().isPresent()) {
                var request = state.resource().orElseThrow(); if (request instanceof ResourceCargoChange.Admit) break; home = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(home.apply(request))); assertSame(home,
                    home.apply(request)); stocks.put(home.owner(), home);
            }
        }
        assertEquals(TransportJob.Phase.ASSEMBLING, state.job().orElseThrow().phase());
        assertTrue(state.resource().isEmpty());
        assertEquals(ResourceCargoState.Phase.RESERVED, stocks.get(permit.source()).cargo().entry(OWNER, permit.delivery()).phase());
        assertEquals(2, home.resources().accounts().get(personal).lotQuantities().get(lot)); assertFalse(home.resources().accounts().containsKey(account.id()));
        assertEquals(2, home.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertTrue(home.access().isEmpty());
    }
    @Test void rejectedReceiverDoesNotChangeMissionUntilStockAcceptsThenGoodsUnloadAtReplacement() {
        var f = new Fixture(); var offer = f.offer; var permit = offer.cargo().getFirst(); var overflow = id("overflow");
        var lot = permit.claim().lotQuantities().keySet().iterator().next();
        var sourceAccount = new CustodyAccount(permit.sourceAccount(), permit.pickup().custody(), Map.of(lot, 64), Map.of());
        var source = stock(permit.source(), new FungibleResourceLedger(Map.of(lot, new ResourceLot(lot, OTHER, "minecraft:wheat", 64, "finite-input", List.of())), Map.of(),
                Map.of(sourceAccount.id(), sourceAccount), Map.of()), List.of(permit.pickup().containerId()), offer);
        var home = stock(permit.destination(), FungibleResourceLedger.empty(), List.of(permit.receiving().containerId(), overflow), offer);
        source = source.apply(new ResourceCargoChange.Admit(source.owner(), op(OwnerOperationId.Kind.CARGO_ADMIT, 1), permit, ResourceCargoChange.Role.SOURCE));
        home = home.apply(new ResourceCargoChange.Admit(home.owner(), op(OwnerOperationId.Kind.CARGO_ADMIT, 1), permit, ResourceCargoChange.Role.DESTINATION));
        var stocks = new HashMap<>(Map.of(source.owner(), source, home.owner(), home));
        var takeRead = f.input(Map.of(PACK, ZERO, GUIDE, END), Optional.empty());
        var take = TransportReview.order(offer.phase(TransportJob.Phase.TAKE), new TransportReview.Input(takeRead.members(), stocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 1));
        var access = new ResourceStockChange.Borrow(source.owner(), op(OwnerOperationId.Kind.RESOURCE_BORROW, 1), OWNER, permit.carrier()); source = source.apply(access);
        source = source.apply(new ResourceStockColdChange.Transfer(source.owner(), op(OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access, takeRead.members().get(PACK).cold().orElseThrow(), take,
                source.sources().containers().get(permit.pickup().containerId()), Optional.empty()));
        source = source.apply(new ResourceStockChange.Release(source.owner(), op(OwnerOperationId.Kind.RESOURCE_RELEASE, 2), access));
        source = source.apply(new ResourceCargoChange.Export(source.owner(), op(OwnerOperationId.Kind.CARGO_EXPORT, 1), permit));
        home = home.apply(new ResourceCargoChange.Import(home.owner(), op(OwnerOperationId.Kind.CARGO_IMPORT, 1), permit, source.cargo().entry(OWNER, permit.delivery()).parcel().orElseThrow()));
        source = source.apply(new ResourceCargoChange.Acknowledge(source.owner(), op(OwnerOperationId.Kind.CARGO_ACKNOWLEDGE, 1), permit));
        stocks.put(source.owner(), source); stocks.put(home.owner(), home);
        var stagedJourney = new io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Journey(END,
                List.of(ZERO, STEP, END), 2, Map.of(PACK, ZERO, GUIDE, STEP));
        var stagingProbe = f.state.working(offer.phase(TransportJob.Phase.TO_DESTINATION).journey(offer.group().start(1, stagedJourney)), Optional.empty());
        var outside = f.input(Map.of(PACK, ZERO, GUIDE, STEP), Optional.empty());
        var stagedInput = new TransportReview.Input(outside.members(), stocks, Optional.empty(), TransportReview.Inventory.waiting(), Optional.empty(), 10);
        stagingProbe = step(stagingProbe, stagedInput);
        assertEquals(TransportJob.Phase.PLACE, stagingProbe.job().orElseThrow().phase());
        stagingProbe = step(stagingProbe, stagedInput);
        assertTrue(stagingProbe.resource().isEmpty(), "public staging cannot authorize unloading before the actual carrier reaches its exact port");
        assertEquals(offer.cargo(), stagingProbe.job().orElseThrow().cargo());
        stagingProbe = step(stagingProbe, input(f, stocks, TransportReview.Inventory.waiting(), Optional.empty(), Optional.empty(), Optional.empty()));
        assertInstanceOf(ResourceStockChange.Borrow.class, stagingProbe.resource().orElseThrow());
        var active = offer.group().start(1, new io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Journey(END, List.of(ZERO, STEP, END), 2, Map.of(PACK, END, GUIDE, STEP)));
        var state = f.state.working(offer.phase(TransportJob.Phase.TO_DESTINATION).journey(active), Optional.empty());
        var receiver = new ShipmentEndpoint.Storage(HOME, overflow, STEP, Optional.empty(), STEP);
        state = step(state, input(f, stocks, TransportReview.Inventory.waiting(), Optional.empty(), Optional.empty(), Optional.of(receiver)));
        var rejected = state.resource().orElseThrow(); assertEquals(permit, state.job().orElseThrow().cargo().getFirst());
        state = step(state, input(f, stocks, TransportReview.Inventory.waiting(), Optional.of(rejected), Optional.empty(), Optional.empty()));
        assertEquals(permit, state.job().orElseThrow().cargo().getFirst());
        state = step(state, input(f, stocks, TransportReview.Inventory.waiting(), Optional.empty(), Optional.empty(), Optional.of(receiver)));
        var accepted = (ResourceCargoChange.Retarget) state.resource().orElseThrow(); home = home.apply(accepted); stocks.put(home.owner(), home);
        state = step(state, input(f, stocks, TransportReview.Inventory.waiting(), Optional.empty(), Optional.empty(), Optional.empty()));
        assertEquals(receiver, state.job().orElseThrow().cargo().getFirst().receiving()); assertTrue(state.job().orElseThrow().matchesRequest(offer));
        assertTrue(state.job().orElseThrow().group().journey().isEmpty()); assertEquals(STEP, TransportReview.target(state.job().orElseThrow()));
        assertSame(home, home.apply(accepted));
        for (int i = 0; i < 18 && state.job().orElseThrow().phase() != TransportJob.Phase.RETURNING; i++) {
            var inventory = TransportReview.Inventory.waiting();
            var arrived = f.input(Map.of(PACK, STEP, GUIDE, ZERO), Optional.empty());
            var journey = state.job().orElseThrow().travelling() && state.job().orElseThrow().group().journey().isEmpty()
                    ? Optional.of(new io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Journey(STEP, List.of(ZERO, STEP), 1, Map.of(PACK, STEP, GUIDE, ZERO)))
                    : Optional.<io.farfrontier.palemirror.frontier.v3.model.group.UnitGroup.Journey>empty();
            if (state.resource().orElse(null) instanceof ResourceStockChange.Borrow borrow && home.accepted(borrow)) {
                var order = TransportReview.order(state.job().orElseThrow(), input(f, stocks, inventory, Optional.empty(), Optional.empty(), Optional.empty()));
                var cold = arrived.members().get(PACK).cold().orElseThrow();
                inventory = new TransportReview.Inventory(Optional.empty(), Optional.empty(), Optional.of(new ResourceStockColdChange.Transfer(home.owner(), op(OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), borrow,
                        cold, order, home.sources().containers().get(overflow), Optional.of(new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME),
                            home.sources().containers().get(overflow), ContainerCompartmentLayout.stock(1), Set.of())))), false);
            }
            state = step(state, new TransportReview.Input(arrived.members(), stocks, journey, inventory, Optional.empty(), 100));
            if (state.resource().isPresent()) { home = home.apply(state.resource().orElseThrow()); stocks.put(home.owner(), home); }
        }
        assertEquals(TransportJob.Phase.RETURNING, state.job().orElseThrow().phase()); assertTrue(home.resources().claims().isEmpty()); assertTrue(home.access().isEmpty());
        assertEquals(64, home.resources().unclaimedQuantity(ContainerResourceAccounts.id(new ResourceCustody.Container(overflow)), HOME, "minecraft:wheat"));
        assertTrue(source.resources().lots().isEmpty()); assertFalse(home.resources().accounts().containsKey(permit.cargoAccount()));
    }
}
