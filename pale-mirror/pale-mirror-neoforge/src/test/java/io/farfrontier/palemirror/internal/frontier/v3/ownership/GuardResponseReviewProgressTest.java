package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Dated dispatch may tolerate walking, but cannot revive a revoked loan/body or overwrite a newer threat. */
class GuardResponseReviewProgressTest {
    private record Basis(GuardRecruitmentState home, Map<SubjectId, ActorActuationFacts> bodies,
            Map<SubjectId, ExactEquipmentState> equipment, ResidentWorkPermissions work, SecurityRules policy) { }
    private static Basis basis() {
        var world = new WorldId("test:dispatch"); var home = new SubjectId("test:home");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home);
        var appointments = new LinkedHashMap<SubjectId, GuardRecruitmentState.Appointment>();
        var bodies = new LinkedHashMap<SubjectId, ActorActuationFacts>(); var equipment = new LinkedHashMap<SubjectId, ExactEquipmentState>();
        for (int i = 0; i < 6; i++) {
            var person = new SubjectId("test:person" + i); var guard = new SubjectId("test:guard" + i); var item = new SubjectId("test:item" + i);
            var source = new ShipmentEndpoint.Storage(home, new SubjectId("test:store" + i), SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(0, 70, 0));
            var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, person),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 3L * i + 2), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, guard, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var stored = new ExactItemStack(item, home, "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(source.containerId(), 0), new ItemCondition(250, 0));
            var resource = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, item);
            var loan = new ExactEquipmentChange.Reserve(resource, new OwnerOperationId(owner, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 3L * i + 1), 0, stored, acquire, source);
            // Initial unit state: already issued equipment. No native transfer outcome is asserted by this test.
            equipment.put(item, new ExactEquipmentState(resource, stored.withCustody(new InventoryCustody.Actor(person)), 1,
                    Map.of(owner, Set.of(ActorActivityKind.GUARD)), Map.of(owner, loan.operation().sequence()), Optional.of(loan), Optional.of(loan),
                    Optional.empty(), Optional.empty(), MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(), RangedEquipmentUse.State.empty(),
                    EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(),
                    EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty()));
            var duty = new GuardDuty(guard, home, acquire.successor(), item, source, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.MELEE);
            appointments.put(guard, new GuardRecruitmentState.Appointment(duty, resource, loan.operation(), (duty).source()));
            var binding = new FencedRecoveryBinding(ActorBodyId.recoveryBindingId(person), FencedRecoveryAsset.BODY, person, 0, 1,
                    FencedRecoveryPhase.RUNNING, true, 0, FencedRecoveryDisposition.INSPECT, "unit-initial-body");
            bodies.put(person, new ActorActuationFacts(world, person, ActorLocation.standingOn(SurfaceAnchor.at(10 * i, 70, 0), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                    Optional.of(binding), Optional.of(acquire.successor()), true));
        }
        var target = new CombatTarget(CombatTarget.Kind.HOSTILE_MOB, new UUID(1, 2), "test:world");
        var knowledge = SecurityState.empty().observed(new SecurityState.Contact(home, target, new BlockPosition(1, 70, 0), 100, 1));
        var state = new GuardRecruitmentState(owner, new GuardRecruitmentState.Policy(6, 0), 1, 6, 18, appointments, Optional.empty(), Optional.empty(), knowledge, Optional.empty());
        return new Basis(state, Map.copyOf(bodies), Map.copyOf(equipment), new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD, bodies.keySet())), SecurityRules.initial());
    }
    private static SecurityAllocation allocation(Basis basis, GuardRecruitmentState state, long tick) {
        var defenders = state.appointments().values().stream().sorted(Comparator.comparing(value -> value.duty().id())).map(value -> {
            var awaiting = state.security().response(value.duty().id()).filter(response ->
                    !value.duty().mission().flatMap(GuardMission::response).equals(Optional.of(response.contact().target())));
            return new SecurityAllocation.Defender(value.duty(), basis.bodies().get(value.duty().execution().actorId()).location().supportingSurface(), true, awaiting);
        }).toList();
        var cursor = new SecurityAllocation.Calculation(new SecurityAllocation.Inputs(state.owner().subject(), basis.policy(), SurfaceAnchor.at(0, 70, 0),
                java.util.stream.IntStream.range(0, 6).mapToObj(index -> new CombatReactionPolicy.Area(SurfaceAnchor.at(index * 50, 70, 0), 64)).toList(), defenders, GuardResponseReviewPermission.knowledge(state), true, 10), tick);
        assertTrue(cursor.advance(PreparationSliceBudget.bounded(1)).isEmpty(), "one grant must not run the whole roster");
        for (int turn = 0; turn < 1000; turn++) {
            var result = cursor.advance(PreparationSliceBudget.bounded(2)); if (result.isPresent()) return result.orElseThrow();
        }
        throw new AssertionError("bounded dispatch did not make progress");
    }
    @Test void recoveryRetainsAssignmentsWhileChangedParticipantsAndKnowledgeFailClosed() {
        var basis = basis(); var state = basis.home(); var selection = allocation(basis, state, 100);
        assertEquals(Set.of(new SubjectId("test:guard0"), new SubjectId("test:guard1")), selection.responsesAt(100).keySet());
        var moved = new LinkedHashMap<>(basis.bodies());
        moved.replaceAll((actor, body) -> new ActorActuationFacts(body.world(), actor, body.location().withBody(body.location().supportingSurface().offset(2, 0, 0).standingBody()),
                body.body(), body.execution(), body.executionAdmitted()));
        try (var rules = new GuardRecruitmentRules(1)) {
            assertTrue(rules.admitsResponseReview(new GuardResponseReviewPermission(state, selection, basis.bodies(), moved, basis.equipment(), basis.work(), 101)));
            assertFalse(rules.admitsResponseReview(new GuardResponseReviewPermission(state, selection, basis.bodies(), moved, basis.equipment(), basis.work(), 121)), "historical pose observations have a finite age");
            var missing = new LinkedHashMap<>(moved); missing.remove(new SubjectId("test:person0"));
            assertFalse(rules.admitsResponseReview(new GuardResponseReviewPermission(state, selection, basis.bodies(), missing, basis.equipment(), basis.work(), 101)));
            var withoutLoan = new LinkedHashMap<>(basis.equipment()); withoutLoan.remove(new SubjectId("test:item0"));
            assertFalse(rules.admitsResponseReview(new GuardResponseReviewPermission(state, selection, basis.bodies(), moved, withoutLoan, basis.work(), 101)));
            var actor = new SubjectId("test:person0"); var old = moved.get(actor);
            var replaced = new LinkedHashMap<>(moved); var binding = old.body().orElseThrow();
            replaced.put(actor, new ActorActuationFacts(old.world(), actor, old.location(), Optional.of(new FencedRecoveryBinding(binding.bindingId(), binding.asset(), actor,
                    0, 2, binding.phase(), true, 0, binding.nextAction(), "unit-successor-body")), old.execution(), true));
            assertFalse(rules.admitsResponseReview(new GuardResponseReviewPermission(state, selection, basis.bodies(), replaced, basis.equipment(), basis.work(), 101)));
            var contact = state.security().contacts().values().iterator().next(); var execution = old.execution().orElseThrow();
            var fresh = state.sighted(new ActorActuationId(new ActorBodyId(actor, 1), execution), contact.target(), contact.position().offset(1, 0, 0), old.location().supportingSurface().support(), 101);
            assertFalse(rules.admitsResponseReview(new GuardResponseReviewPermission(fresh, selection, basis.bodies(), moved, basis.equipment(), basis.work(), 101)));
            var event = new GuardRecruitmentEvent.ResponsesAllocated(selection.responsesAt(101), 1, 101, 400, 100);
            var encoded = GuardRecruitmentCodec.event(event);
            state = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.event(encoded).apply(state)));
            assertEquals(event.responses(), state.security().responses());
            assertThrows(RuntimeException.class, () -> GuardRecruitmentCodec.event(Arrays.copyOf(encoded, encoded.length - 1)));
            var pending = allocation(basis, state, 102);
            assertTrue(rules.admitsResponseReview(new GuardResponseReviewPermission(state, pending, basis.bodies(), basis.bodies(), basis.equipment(), basis.work(), 102)));
            var inputs = pending.inputs();
            var missingPending = new SecurityAllocation.Inputs(inputs.home(), inputs.rules(), inputs.anchor(), inputs.areas(),
                    inputs.defenders().stream().map(value -> new SecurityAllocation.Defender(value.duty(), value.position(), value.eligible())).toList(),
                    inputs.knowledge(), inputs.coverageEnabled(), inputs.travelTicksPerEdge());
            var undeclared = SecurityAllocation.prepare(missingPending, 102);
            assertFalse(rules.admitsResponseReview(new GuardResponseReviewPermission(state, undeclared, basis.bodies(), basis.bodies(), basis.equipment(), basis.work(), 102)),
                    "the independent owner requires the exact live pending grant declaration");
            var expired = allocation(basis, state, 501);
            assertTrue(rules.admitsResponseReview(new GuardResponseReviewPermission(state, expired, basis.bodies(), basis.bodies(), basis.equipment(), basis.work(), 501)));
            state = new GuardRecruitmentEvent.ResponsesAllocated(expired.responsesAt(501), 1, 501, 400, 100).apply(state);
            assertTrue(state.security().contacts().isEmpty()); assertTrue(state.security().responses().isEmpty()); assertEquals(6, state.appointments().size());
        }
    }
}
