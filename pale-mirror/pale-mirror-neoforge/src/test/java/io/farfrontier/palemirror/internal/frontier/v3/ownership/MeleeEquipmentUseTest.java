package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Resource-side races and durable retries only. These witnesses are test inputs,
 * not evidence of native damage, a functioning guard or actual PostgreSQL I/O.
 */
class MeleeEquipmentUseTest {
    private static final WorldId WORLD = new WorldId("test:melee-loan");
    private static final SubjectId HOME = new SubjectId("test:home"), PERSON = new SubjectId("test:person"),
            DUTY = new SubjectId("test:guard"), ITEM = new SubjectId("test:sword"), STORE = new SubjectId("test:store");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(WORLD, kind, subject); }
    private static final CanonicalOwnerId SECURITY = owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME),
            PHYSICAL = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON), EQUIPMENT = owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, ITEM);
    private static final ExactItemStack SWORD = new ExactItemStack(ITEM, HOME, "minecraft:iron_sword", 1,
            new InventoryCustody.ContainerSlot(STORE, 0), new ItemCondition(250, 0));
    private static final ShipmentEndpoint SOURCE = new ShipmentEndpoint.Storage(HOME, STORE, SurfaceAnchor.at(1, 63, 0), Optional.empty(), SurfaceAnchor.at(0, 63, 0));
    private static final ResidentAuthorityChange.Acquire ACQUIRE = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON),
            new OwnerOperationId(SECURITY, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2), 0, Optional.empty(),
            new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, DUTY, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
            ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    private static final ExactEquipmentChange.Reserve LOAN = new ExactEquipmentChange.Reserve(EQUIPMENT,
            new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, SWORD, ACQUIRE, SOURCE);
    private static final ActorActuationId ACTOR = new ActorActuationId(new ActorBodyId(PERSON, 7), ACQUIRE.successor());
    private static ExactEquipmentState held() { return held(0); }
    private static ExactEquipmentState held(int damage) {
        // Initial component input represents an already completed loan. Pickup
        // correctness belongs to the unchanged equipment transfer checks.
        return new ExactEquipmentState(EQUIPMENT, SWORD.withCondition(new ItemCondition(250, damage)).withCustody(new InventoryCustody.Actor(PERSON)), 1,
                Map.of(SECURITY, Set.of(ActorActivityKind.GUARD)), Map.of(SECURITY, 1L), Optional.of(LOAN),
                Optional.empty(), Optional.empty(), Optional.empty(), MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(), RangedEquipmentUse.State.empty(), EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(),
                EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
    }
    private static MeleeEquipmentUse.Prepared use(ExactEquipmentState item) {
        var profile = new CombatProfile(new CombatAttributes(50, 50, 50, 50, 50), Map.of(CombatSkillId.SWORD, 100, CombatSkillId.EVASION, 0, CombatSkillId.WEAPON_DEFENCE, 0));
        var strike = new MeleeStrike(DUTY, 1, ACTOR, new CombatTarget(CombatTarget.Kind.PLAYER, new UUID(1, 2), "minecraft:overworld"), ITEM,
                item.item().condition(), new WeaponProfile("minecraft:iron_sword", 6, 13, 3, 1, CombatSkillId.SWORD),
                MeleeAttack.BASIC_CUT, 1, 1, 0, profile, List.of());
        return new MeleeEquipmentUse.Prepared(EQUIPMENT, new OwnerOperationId(owner(CanonicalOwnerId.Kind.COMBAT, DUTY),
                OwnerOperationId.Kind.MELEE_EQUIPMENT_USE, 1), LOAN.operation(), item.revision(), item.item(), strike, 17);
    }
    private static MeleeEquipmentUse.Observed outcome(MeleeEquipmentUse.Prepared request, ExactEquipmentChange.Outcome outcome,
            Optional<MeleeOutcome> impact, UUID ticket) {
        return new MeleeEquipmentUse.Observed(request, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.MELEE_EQUIPMENT_OUTCOME, 12),
                outcome, impact, impact.map(request::conditionAfter), request.strike().preparedAt() + 10, ticket, "a".repeat(64));
    }
    private static ExactEquipmentState recover(ExactEquipmentState state) { return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(state)); }
    private static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange event) { return state.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(event))); }
    private static ExactEquipmentChange.Transfer returning(ExactEquipmentState state) {
        var service = new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, DUTY, PERSON, STORE), 0);
        var visit = new EquipmentVisit(ActorContainerItemOrder.Direction.PLACE, service,
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO));
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(STORE), STORE, ReferenceContainerCustody.PROVIDER_ID, 3, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        return new ExactEquipmentChange.Transfer(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, 3), LOAN.operation(),
                state.revision(), state.item(), ACTOR, visit, SOURCE, (InventoryCustody.ContainerSlot) SWORD.custody(), custody);
    }
    @Test void settledWeaponWearRecallsAFundedGuardButAnOutstandingImpactCannotReleaseItsLoan() {
        var policy = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var duty = new GuardDuty(DUTY, HOME, ACQUIRE.successor(), ITEM, SOURCE, GuardDuty.Phase.ON_DUTY, 1,
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.MELEE);
        var appointment = new GuardRecruitmentState.Appointment(duty, EQUIPMENT, LOAN.operation(), SOURCE);
        var home = new GuardRecruitmentState(SECURITY, GuardRecruitmentState.Policy.of(policy), 1, 1, 2,
                Map.of(DUTY, appointment), Optional.empty(), Optional.empty());
        var economy = new SettlementEconomyState(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), 1,
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD, Set.of(PERSON))), 1, 1, Optional.empty(), Optional.empty());
        try (var rules = new GuardRecruitmentRules(1); var equipment = new ExactEquipmentRules(1)) {
            var item = held(248);
            assertTrue(rules.recall(new GuardRecruitmentRules.RecallInput(home, economy, appointment, Optional.of(item)), policy.tools()).isEmpty(),
                    "funded guard still has a serviceable weapon before its last usable hit");
            var request = use(item); assertTrue(equipment.admits(item, request)); item = apply(item, request);
            var impact = outcome(request, ExactEquipmentChange.Outcome.APPLIED, Optional.of(MeleeOutcome.HIT), new UUID(8, 9));
            assertTrue(equipment.admits(item, impact)); item = apply(item, impact);
            assertTrue(rules.recall(new GuardRecruitmentRules.RecallInput(home, economy, appointment, Optional.of(item)), policy.tools()).isEmpty(),
                    "observed wear does not release an unfinished native impact");
            item = apply(item, new MeleeEquipmentUse.Closed(impact, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.MELEE_EQUIPMENT_CLOSED, 12)));
            assertEquals(Optional.of(GuardRecruitmentRules.RecallPurpose.RETURN_ISSUED),
                    rules.recall(new GuardRecruitmentRules.RecallInput(home, economy, appointment, Optional.of(item)), policy.tools()));
            assertTrue(rules.recall(new GuardRecruitmentRules.RecallInput(home, economy, appointment, Optional.empty()), policy.tools()).isEmpty(),
                    "an absent resource publication cannot establish wear or authorize return");
        }
    }
    @Test void lostAcknowledgementsAndRecoveryCannotWearTwiceOrReturnBeforeNativeClosure() {
        try (var rules = new ExactEquipmentRules(1)) {
            var state = held(); var request = use(state); assertTrue(rules.admits(state, request));
            state = recover(apply(state, request));
            assertEquals(0, state.item().condition().damage()); assertFalse(rules.admits(state, returning(state)));
            var impact = outcome(request, ExactEquipmentChange.Outcome.APPLIED, Optional.of(MeleeOutcome.HIT), new UUID(5, 6));
            assertTrue(rules.admits(state, impact)); state = recover(apply(state, impact));
            assertEquals(1, state.item().condition().damage()); assertEquals(state, apply(state, request)); assertEquals(state, apply(state, impact));
            var beforeClosure = state; assertFalse(rules.admits(state, returning(state)));
            assertThrows(IllegalArgumentException.class, () -> beforeClosure.apply(returning(beforeClosure)));
            var closed = new MeleeEquipmentUse.Closed(impact, new OwnerOperationId(PHYSICAL, OwnerOperationId.Kind.MELEE_EQUIPMENT_CLOSED, 12));
            assertTrue(rules.admits(state, closed)); state = recover(apply(state, closed));
            assertEquals(1, state.item().condition().damage()); assertTrue(state.meleeUse().pending().isEmpty());
            assertEquals(state, apply(state, closed)); assertEquals(state, apply(state, impact));
            assertTrue(rules.admits(state, returning(state)), "eligible return must progress after its dependency closes");
            var returning = apply(state, returning(state)); assertEquals(returning, apply(returning, impact));
            var unsupported = ExactEquipmentCodec.snapshot(state); unsupported[0] = 2;
            assertThrows(java.io.UncheckedIOException.class, () -> ExactEquipmentCodec.snapshot(unsupported));
        }
    }
    @Test void ambiguityCannotBecomeSuccessFromAnotherTicketAndPositiveCancellationSpendsNothing() {
        try (var rules = new ExactEquipmentRules(1)) {
            var request = use(held()); var pending = apply(held(), request); var ticket = new UUID(7, 8);
            var unknown = outcome(request, ExactEquipmentChange.Outcome.AMBIGUOUS, Optional.empty(), ticket);
            pending = recover(apply(pending, unknown)); assertEquals(0, pending.item().condition().damage());
            var foreign = outcome(request, ExactEquipmentChange.Outcome.APPLIED, Optional.of(MeleeOutcome.HIT), new UUID(9, 10));
            var retained = pending; assertFalse(rules.admits(retained, foreign)); assertThrows(IllegalArgumentException.class, () -> retained.apply(foreign));
            var cancelled = outcome(request, ExactEquipmentChange.Outcome.UNUSED, Optional.of(MeleeOutcome.CANCELLED), ticket);
            assertTrue(rules.admits(retained, cancelled)); var resolved = recover(apply(retained, cancelled));
            assertEquals(0, resolved.item().condition().damage());
            assertFalse(rules.admits(resolved, outcome(request, ExactEquipmentChange.Outcome.APPLIED, Optional.of(MeleeOutcome.HIT), ticket)));
            var wrong = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, new SubjectId("test:other-person"));
            assertThrows(IllegalArgumentException.class, () -> new MeleeEquipmentUse.Observed(request,
                    new OwnerOperationId(wrong, OwnerOperationId.Kind.MELEE_EQUIPMENT_OUTCOME, 12), cancelled.outcome(), cancelled.impact(), cancelled.condition(), cancelled.atTick(), ticket, "a".repeat(64)));
        }
    }
}
