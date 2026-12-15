package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ResidentDeathAftermathTest {
    private static final WorldId WORLD = new WorldId("test:death-aftermath");
    private static final SubjectId PERSON = new SubjectId("resident:borrower"), HOME = new SubjectId("settlement:home"), ITEM = new SubjectId("item:tool");

    @ParameterizedTest
    @EnumSource(value = CanonicalOwnerId.Kind.class, names = {"CULTIVATION", "FORESTRY", "EXTRACTION", "SETTLEMENT_SECURITY"})
    void closedToolDisposalRequiresOnlyItsActualBorrowersRetirement(CanonicalOwnerId.Kind kind) {
        var controller = new CanonicalOwnerId(WORLD, kind, HOME);
        var activity = switch (kind) {
            case CULTIVATION -> ActorActivityKind.FIELD_HARVEST;
            case FORESTRY -> ActorActivityKind.FORESTRY;
            case EXTRACTION -> ActorActivityKind.EXTRACTION;
            case SETTLEMENT_SECURITY -> ActorActivityKind.GUARD;
            default -> throw new AssertionError(kind);
        };
        var itemKind = switch (kind) {
            case CULTIVATION -> "minecraft:iron_hoe";
            case FORESTRY -> "minecraft:iron_axe";
            case EXTRACTION -> "minecraft:iron_pickaxe";
            default -> "minecraft:iron_sword";
        };
        var authority = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON);
        var acquired = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(controller, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(activity, new SubjectId("activity:borrowed-tool"),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXACT_CUSTODY, ITEM);
        var store = new SubjectId("container:tools");
        var item = new ExactItemStack(ITEM, HOME, itemKind, 1, new InventoryCustody.ContainerSlot(store, 0), new ItemCondition(250, 19));
        var source = new ShipmentEndpoint.Storage(HOME, store, SurfaceAnchor.at(0, 64, 0), Optional.empty(), SurfaceAnchor.at(1, 64, 0));
        var loan = new ExactEquipmentChange.Reserve(owner, new OwnerOperationId(controller, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, acquired, source);
        // The admitted loan's published hand state. The disposal below executes the real typed owner transitions.
        var held = new ExactEquipmentState(owner, item.withCustody(new InventoryCustody.Actor(PERSON)), 1, Map.of(controller, Set.of(activity)),
                Map.of(controller, 1L), Optional.of(loan), Optional.empty(), Optional.empty(), Optional.empty(), MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(),
                RangedEquipmentUse.State.empty(), EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(), EquipmentGroundLoss.State.empty(),
                EquipmentContainerMove.State.empty(), EquipmentActorDrop.State.empty(), ColdEquipmentUse.State.empty(), Optional.empty());
        var physical = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
        var death = new ActorBodyDied(new ActorBodyId(PERSON, 1), new BodyPosition(0, 65, 0), FixedScalar.whole(1),
                Optional.empty(), Optional.of(acquired.successor()), "test:confirmed-fatality");
        var notice = new ResidentDeathNotice(authority, physical, 3, death.body()); var ticket = UUID.randomUUID();
        var bindings = new FrontierV3SecurityOwners.Bindings(WORLD);
        var consumer = new FrontierV3ResidentDeathResources(Map.of(), () -> bindings, () -> null, null);
        assertFalse(consumer.settleClosedEquipment(held, death, ticket, notice));
        var prepared = new EquipmentDeath.Prepared(owner, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE, 1),
                held.revision(), held.item(), loan.operation(), death, ticket, 1, UUID.randomUUID(), 1, death.expectedBody());
        var pending = recover(held.apply(prepared));
        assertFalse(consumer.settleClosedEquipment(pending, death, ticket, notice));
        var observed = new EquipmentDeath.Observed(prepared, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME, 2), UUID.randomUUID(), "a".repeat(64));
        var moved = recover(pending.apply(observed));
        assertFalse(consumer.settleClosedEquipment(moved, death, ticket, notice), "an observed drop has not closed its owner protocol");
        var closed = recover(moved.apply(new EquipmentDeath.Closed(observed, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED, 2))));
        assertEquals(kind != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, consumer.settleClosedEquipment(closed, death, ticket, notice),
                "only a guard requires a security owner publication after exact item disposal");
        assertFalse(consumer.settleClosedEquipment(closed, death, UUID.randomUUID(), notice));
        var otherDeath = new ActorBodyDied(new ActorBodyId(PERSON, 2), death.expectedBody(), death.expectedHealth(), death.observedBody(), death.expectedExecution(), death.cause());
        assertFalse(consumer.settleClosedEquipment(closed, otherDeath, ticket, notice));
        assertFalse(consumer.settleClosedEquipment(closed, death, ticket, new ResidentDeathNotice(authority, physical, 4, otherDeath.body())));
        assertEquals(1, closed.item().count()); assertEquals(19, closed.item().condition().damage());
        assertEquals(new InventoryCustody.WorldCarrier(prepared.carrier()), closed.item().custody());
    }
    private static ExactEquipmentState recover(ExactEquipmentState state) {
        return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(state));
    }
}
