package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Component evidence for resource fencing/recovery; native drop and persistence require the server scenario. */
class EquipmentDeathTest {
    private static final WorldId WORLD = new WorldId("test:death");
    private static final SubjectId PERSON = new SubjectId("test:person"), HOME = new SubjectId("test:home"), ITEM = new SubjectId("test:sword"), DUTY = new SubjectId("test:guard");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final CanonicalOwnerId EQUIPMENT = owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, ITEM), SECURITY = owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME),
            PHYSICAL = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
    private static final ResidentAuthorityChange.Acquire ACTIVITY = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON),
            new OwnerOperationId(SECURITY, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2), 0, Optional.empty(),
            new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, DUTY, ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    private static ExactEquipmentState held() {
        var store = new SubjectId("test:store");
        var item = new ExactItemStack(ITEM, HOME, "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(store, 0), new ItemCondition(250, 19));
        var source = new ShipmentEndpoint.Storage(HOME, store, SurfaceAnchor.at(0, 63, 0), Optional.empty(), SurfaceAnchor.at(1, 63, 0));
        var loan = new ExactEquipmentChange.Reserve(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, item, ACTIVITY, source);
        return new ExactEquipmentState(EQUIPMENT, item.withCustody(new InventoryCustody.Actor(PERSON)), 1, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD)),
                Map.of(SECURITY, 1L), Optional.of(loan), Optional.empty(), Optional.empty(), Optional.empty(), MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(), RangedEquipmentUse.State.empty(),
                EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(),
                EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
    }
    private static EquipmentDeath.Prepared request(ExactEquipmentState state) {
        var death = new ActorBodyDied(new ActorBodyId(PERSON, 3), new BodyPosition(1, 64, 0), FixedScalar.whole(1),
                Optional.empty(), Optional.of(ACTIVITY.successor()), "test:ordinary-native-death");
        return new EquipmentDeath.Prepared(EQUIPMENT, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE, 7), state.revision(),
                state.item(), state.reservation().orElseThrow().operation(), death, new UUID(1, 2), 11, new UUID(3, 4), 17, death.expectedBody());
    }
    private static ExactEquipmentState recover(ExactEquipmentState state) { return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(state)); }
    private static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange event) {
        return recover(state.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(event))));
    }
    @Test void recoveryAndDuplicateAcknowledgementsPreserveOneWornItemAndReleaseOnlyAfterNativeClosure() {
        try (var rules = new ExactEquipmentRules(1)) {
            var initial = held(); var request = request(initial); assertTrue(rules.admits(initial, request));
            var pending = apply(initial, request); assertEquals(initial.item(), pending.item()); assertTrue(pending.reservation().isPresent());
            var observed = new EquipmentDeath.Observed(request, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME, 8), new UUID(5, 6), "a".repeat(64));
            assertTrue(rules.admits(pending, observed)); var moved = apply(pending, observed);
            assertEquals(new InventoryCustody.WorldCarrier(request.carrier()), moved.item().custody());
            assertEquals(19, moved.item().condition().damage()); assertEquals(1, moved.item().count()); assertTrue(moved.reservation().isPresent());
            assertEquals(moved, apply(moved, request)); assertEquals(moved, apply(moved, observed));
            var forged = new EquipmentDeath.Observed(request, observed.operation(), new UUID(7, 8), observed.nativeFingerprint());
            assertFalse(rules.admits(moved, forged)); assertThrows(IllegalArgumentException.class, () -> moved.apply(forged));
            var closed = new EquipmentDeath.Closed(observed, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED, 8));
            assertTrue(rules.admits(moved, closed)); var done = apply(moved, closed);
            assertTrue(done.reservation().isEmpty()); assertTrue(done.death().pending().isEmpty()); assertEquals(moved.item(), done.item());
            assertEquals(done, apply(done, closed)); assertEquals(done, apply(done, observed)); assertEquals(done, apply(done, request));
        }
    }
    @Test void foreignBorrowerAndPrematureClosureCannotDisposeTheHandOrFreeItsLoan() {
        try (var rules = new ExactEquipmentRules(1)) {
            var initial = held(); var request = request(initial); var pending = apply(initial, request);
            var observed = new EquipmentDeath.Observed(request, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME, 8), new UUID(5, 6), "a".repeat(64));
            var closed = new EquipmentDeath.Closed(observed, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED, 8));
            assertFalse(rules.admits(pending, closed)); assertThrows(IllegalArgumentException.class, () -> pending.apply(closed));
            var release = new ExactEquipmentChange.Release(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 3), request.reservation());
            assertFalse(rules.admits(pending, release)); assertThrows(IllegalArgumentException.class, () -> pending.apply(release));
            var foreign = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, new SubjectId("test:foreign"));
            assertThrows(IllegalArgumentException.class, () -> new EquipmentDeath.Prepared(EQUIPMENT,
                    new OwnerOperationId(foreign, OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE, 7), request.expectedRevision(), request.expectedItem(), request.reservation(),
                    request.death(), request.fatalityTicket(), request.sourceIncarnation(), request.carrier(), request.carrierIncarnation(), request.position()));
            assertEquals(initial.item(), pending.item()); assertEquals(initial.reservation(), pending.reservation());
        }
    }    @Test void storedDeathReleasesOnlyItsOriginalLoanAndCannotConsumeOrDropTheStoredSword() {
        var loan = held().reservation().orElseThrow();
        var item = ExactEquipmentState.fresh(EQUIPMENT, loan.expectedItem(), Map.of(SECURITY, Set.of(ActorActivityKind.GUARD))).apply(loan);
        var duty = new GuardDuty(DUTY, HOME, ACTIVITY.successor(), ITEM, loan.source(),
                GuardDuty.Phase.EQUIPPING, 1, io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE);
        var home = new GuardRecruitmentState(SECURITY, new GuardRecruitmentState.Policy(1, 0), 1, 1, 3,
                Map.of(DUTY, new GuardRecruitmentState.Appointment(duty, EQUIPMENT, loan.operation(), (duty).source())), Optional.empty(), Optional.empty());
        var notice = new ResidentDeathNotice(ACTIVITY.target(), PHYSICAL, 2, new ActorBodyId(PERSON, 3));
        var release = new ExactEquipmentChange.Release(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 4), loan.operation());
        var waiting = new GuardRecruitmentState.StoredDeath(notice, release);
        var opened = new GuardRecruitmentEvent.StoredDeathOpened(DUTY, 1, waiting);
        var decoded = io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec.event(
                io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec.event(opened));
        var pending = decoded.apply(home);
        pending = io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec.snapshot(pending));
        assertTrue(pending.appointments().containsKey(DUTY)); assertTrue(item.reservation().isPresent());
        var slot = (InventoryCustody.ContainerSlot) item.item().custody();
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(slot.containerId()), slot.containerId(), ReferenceContainerCustody.PROVIDER_ID,
                1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var staleVisit = new GuardEquipmentVisit(SECURITY, DUTY, 1, PhysicalIntentKind.EQUIPMENT_ISSUE, EQUIPMENT, item.item(), item.revision(), loan.operation(),
                new ActorActuationId(new ActorBodyId(PERSON, 3), ACTIVITY.successor()), loan.source(), slot, custody,
                new FixedPosition(FixedScalar.ZERO, FixedScalar.whole(64), FixedScalar.ZERO), 1);
        try (var guardRules = new GuardRecruitmentRules(1)) {
            assertFalse(guardRules.admits(pending, staleVisit), "an in-flight pre-death visit must be refused before persistence, without restarting its owner");
        }
        var other = new SubjectId("test:other-resident");
        var foreign = new ResidentDeathNotice(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, other), owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, other), 2, new ActorBodyId(other, 3));
        assertThrows(IllegalArgumentException.class, () -> home.storedDeathOpened(DUTY, 1, new GuardRecruitmentState.StoredDeath(foreign, release)));
        var wrong = new ExactEquipmentChange.Release(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 4),
                new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 2));
        assertThrows(IllegalArgumentException.class, () -> home.storedDeathOpened(DUTY, 1, new GuardRecruitmentState.StoredDeath(notice, wrong)));
        try (var rules = new ExactEquipmentRules(1)) {
            assertTrue(rules.admits(item, release)); var released = apply(item, release);
            assertEquals(item.item(), released.item()); assertTrue(released.item().custody() instanceof InventoryCustody.ContainerSlot);
            assertTrue(released.reservation().isEmpty()); assertEquals(1, released.item().count());
            var done = new GuardRecruitmentEvent.StoredDeathFinished(DUTY, waiting).apply(pending);
            assertTrue(done.appointments().isEmpty()); assertEquals(released, apply(released, release));
        }
    }

}
