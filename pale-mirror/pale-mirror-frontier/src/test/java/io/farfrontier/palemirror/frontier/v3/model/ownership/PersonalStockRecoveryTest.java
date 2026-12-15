package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyUnloaded;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

class PersonalStockRecoveryTest {
    private static final WorldId WORLD = new WorldId("test:personal-stock");
    private static final SubjectId ACTOR = new SubjectId("resident:carrier"), OTHER = new SubjectId("resident:other");
    private static final SubjectId HOME = new SubjectId("settlement:home"), ACCOUNT = new SubjectId("custody:personal"), LOT = new SubjectId("lot:personal");
    private static final WorldBounds BOUNDS = new WorldBounds(-10, -10, 20, 20);

    static Stream<ActorItemSlot> slots() {
        return Stream.of(new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.MAIN),
                new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.OFF), new ActorItemSlot.Pocket(0));
    }
    @ParameterizedTest @MethodSource("slots")
    void personalLayoutRequiresItsLiveBodyDeclaredSlotAndCurrentEpoch(ActorItemSlot slot) {
        var live = body(1, true); var id = new ActorBodyId(ACTOR, 1);
        var account = new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(ACTOR), Map.of(LOT, 7), Map.of(), Optional.of(slot));
        var ledger = FungibleResourceLedger.empty().issue(new ResourceLot(LOT, HOME, "minecraft:wheat", 7, "earned", List.of()), account);
        var address = address(slot, ACTOR, ActorBodyId.entityId(WORLD, ACTOR));
        var observed = List.of(new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 7));
        var layout = new ResourceStockLayout(account, List.of(), new ResourceStockLayout.Actor(id, live), observed);
        var bound = layout.apply(ledger);
        assertEquals(ledger.accounts(), bound.accounts()); assertEquals(ledger.lots(), bound.lots());
        assertEquals(address, bound.bindingsAtAccount(ACCOUNT).getFirst().address());
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockLayout.Actor(id, body(1, false)));
        var at = live.body().location();
        var dead = live.apply(new ActorBodyOwnerEvent(live.body().owner(), UUID.randomUUID(), live.sequence(),
                new ActorBodyOwnerEvent.Observed(new ActorBodyDied(id, at.body(), at.condition().health(),
                        Optional.of(at.body()), Optional.empty(), "test:confirmed-death"))), BOUNDS);
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockLayout.Actor(id, dead));
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockLayout.Actor(new ActorBodyId(OTHER, 1), live));
        for (var foreign : List.of(address(slot, ACTOR, UUID.randomUUID()), address(slot, OTHER, ActorBodyId.entityId(WORLD, OTHER)),
                address(slot instanceof ActorItemSlot.Pocket ? new ActorItemSlot.Pocket(1) : new ActorItemSlot.Pocket(0), ACTOR, ActorBodyId.entityId(WORLD, ACTOR)))) {
            assertThrows(IllegalArgumentException.class, () -> new ResourceStockLayout(account, List.of(), layout.source(),
                    List.of(new FungiblePhysicalObservation.Stack(foreign, "minecraft:wheat", 7))));
        }
        var newer = new ResourceStockLayout(account, bound.bindingsAtAccount(ACCOUNT),
                new ResourceStockLayout.Actor(new ActorBodyId(ACTOR, 2), body(2, true)), observed).apply(bound);
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockLayout(account, newer.bindingsAtAccount(ACCOUNT), layout.source(), observed).apply(newer));
        assertEquals(bound.accounts(), newer.accounts()); assertEquals(bound.lots(), newer.lots());
        assertEquals(2, newer.bindingsAtAccount(ACCOUNT).getFirst().authorityEpoch());
    }

    @Test void savedBodyVacancyReleasesOnlyTheSelectedPersonalAccountAcrossRecovery() {
        var offhand = new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.OFF);
        var account = new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(ACTOR), Map.of(LOT, 7), Map.of(), Optional.of(offhand));
        var food = new SubjectId("custody:food"); var bread = new SubjectId("lot:food");
        var foreign = new SubjectId("custody:foreign"); var ore = new SubjectId("lot:foreign");
        var ledger = FungibleResourceLedger.empty().issue(new ResourceLot(LOT, HOME, "minecraft:wheat", 7, "earned", List.of()), account)
                .issue(new ResourceLot(bread, HOME, FoodCatalog.BREAD, 2, "earned", List.of()),
                        new CustodyAccount(food, new ResourceCustody.Actor(ACTOR), Map.of(bread, 2), Map.of(), Optional.of(new ActorItemSlot.Pocket(0))))
                .issue(new ResourceLot(ore, HOME, "minecraft:iron_ingot", 3, "earned", List.of()),
                        new CustodyAccount(foreign, new ResourceCustody.Actor(OTHER), Map.of(ore, 3), Map.of(), Optional.of(offhand)));
        for (var entry : Map.of(ACCOUNT, address(offhand, ACTOR, ActorBodyId.entityId(WORLD, ACTOR)),
                food, address(new ActorItemSlot.Pocket(0), ACTOR, ActorBodyId.entityId(WORLD, ACTOR)),
                foreign, address(offhand, OTHER, ActorBodyId.entityId(WORLD, OTHER))).entrySet()) {
            var held = ledger.accounts().get(entry.getKey());
            var lot = held.lotQuantities().keySet().iterator().next();
            ledger = ledger.rebind(held.id(), 1, FungiblePhysicalObservation.bind(ledger, held.id(), 1,
                    List.of(new FungiblePhysicalObservation.Stack(entry.getValue(), ledger.lots().get(lot).itemKind(), held.lotQuantities().get(lot)))));
        }
        var live = body(1, true); var at = live.body().location();
        var unloaded = live.apply(new ActorBodyOwnerEvent(live.body().owner(), UUID.randomUUID(), live.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyUnloaded(new ActorBodyId(ACTOR, 1), at.body(), at.condition().health(), at.body(), at.condition().health(),
                        Optional.empty(), Optional.empty(), Optional.empty()))), BOUNDS);
        var saved = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(unloaded));
        var stock = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var recovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(ResourceStockState.fresh(stock, ledger, Map.of(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME),
                Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of())))).resources();
        var vacancy = new ActorBodyTravel.Vacancy(live.body().owner(), ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1);
        assertThrows(IllegalArgumentException.class, () -> ActorCarriedResources.releaseSavedBindings(recovered, ACCOUNT, live, vacancy));
        assertThrows(IllegalArgumentException.class, () -> ActorCarriedResources.releaseSavedBindings(recovered, ACCOUNT, saved,
                new ActorBodyTravel.Vacancy(saved.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> ActorCarriedResources.releaseSavedBindings(recovered, foreign, saved, vacancy));
        var released = ActorCarriedResources.releaseSavedBindings(recovered, ACCOUNT, saved, vacancy);
        assertTrue(released.bindingsAtAccount(ACCOUNT).isEmpty());
        assertSame(released, ActorCarriedResources.releaseSavedBindings(released, ACCOUNT, saved, vacancy));
        assertEquals(recovered.bindingsAtAccount(food), released.bindingsAtAccount(food));
        assertEquals(recovered.bindingsAtAccount(foreign), released.bindingsAtAccount(foreign));
        assertEquals(recovered.accounts(), released.accounts()); assertEquals(recovered.lots(), released.lots());
        assertEquals(saved, ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(saved)));
    }

    private static PhysicalStackAddress address(ActorItemSlot slot, SubjectId actor, UUID entity) {
        return switch (slot) {
            case ActorItemSlot.Hand hand -> new PhysicalStackAddress.ActorHand(actor, entity, hand.hand());
            case ActorItemSlot.Pocket pocket -> new PhysicalStackAddress.ActorPocket(actor, entity, pocket.index());
            default -> throw new IllegalArgumentException("personal slot required");
        };
    }
    private static ActorBodyOwnerState body(long epoch, boolean running) {
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var state = new ActorBodyOwnerState(new ActorBodyState(owner, ActorLocation.standingOn(SurfaceAnchor.at(0, 64, 0), ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        for (long current = 1; current <= epoch; current++) {
            var id = new ActorBodyId(ACTOR, current);
            state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Prepared(id)), BOUNDS);
            if (current == epoch && !running) return state;
            var at = state.body().location();
            state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                    new ActorBodyPresent(id, at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), BOUNDS);
            if (current < epoch) state = state.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Observed(
                    new ActorBodyUnloaded(id, at.body(), at.condition().health(), at.body(), at.condition().health(),
                            Optional.empty(), Optional.empty(), Optional.empty()))), BOUNDS);
        }
        return state;
    }
}
