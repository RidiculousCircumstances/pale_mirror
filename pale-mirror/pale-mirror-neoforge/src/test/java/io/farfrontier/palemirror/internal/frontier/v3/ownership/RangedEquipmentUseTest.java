package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.GuardMission;
import io.farfrontier.palemirror.frontier.v3.model.security.ProtectedTarget;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Component inputs and crash cuts between peer acknowledgements, not native shooting evidence. */
class RangedEquipmentUseTest {
    private static final WorldId WORLD = new WorldId("test:ranged-peers");
    private static final SubjectId HOME = new SubjectId("settlement:ranged"), PERSON = new SubjectId("resident:ranged"),
            DUTY = new SubjectId("guard:ranged"), ITEM = new SubjectId("item:crossbow"), STORE = new SubjectId("store:ranged"),
            LOT = new SubjectId("lot:arrows"), ACCOUNT = new SubjectId("account:arrows");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(WORLD, kind, id); }
    private static final CanonicalOwnerId SECURITY = owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME),
            COMBAT = owner(CanonicalOwnerId.Kind.COMBAT, DUTY), STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME),
            EQUIPMENT = owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, ITEM), PHYSICAL = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
    private static OwnerOperationId op(CanonicalOwnerId owner, OwnerOperationId.Kind kind, long sequence) { return new OwnerOperationId(owner, kind, sequence); }
    private static final ResidentAuthorityChange.Acquire ACTIVITY = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON),
            op(SECURITY, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2), 0, Optional.empty(),
            new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, DUTY, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
            ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    private static final ActorActuationId BODY = new ActorActuationId(new ActorBodyId(PERSON, 7), ACTIVITY.successor());
    private static final ResourceStockChange.Borrow ACCESS = new ResourceStockChange.Borrow(STOCK,
            op(SECURITY, OwnerOperationId.Kind.RESOURCE_BORROW, 3), COMBAT, new ResidentAuthorityState.Grant(ACTIVITY, BODY.execution()));
    private static final ExactItemStack STORED = new ExactItemStack(ITEM, HOME, "minecraft:crossbow", 1,
            new InventoryCustody.ContainerSlot(STORE, 0), new ItemCondition(465, 0));
    private static final ShipmentEndpoint SOURCE = new ShipmentEndpoint.Storage(HOME, STORE, SurfaceAnchor.at(1,63,0), Optional.empty(), SurfaceAnchor.at(0,63,0));
    private static final ExactEquipmentChange.Reserve LOAN = new ExactEquipmentChange.Reserve(EQUIPMENT,
            op(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, STORED, ACTIVITY, SOURCE);
    private static final PhysicalStackBinding BINDING = new PhysicalStackBinding(new SubjectId("binding:arrows"), ACCOUNT,
            new PhysicalStackAddress.ActorPocket(PERSON, ActorBodyId.entityId(WORLD, PERSON), 0), 7, "minecraft:arrow", Map.of(LOT, 5), Map.of());
    private static ExactEquipmentState held() {
        return new ExactEquipmentState(EQUIPMENT, STORED.withCustody(new InventoryCustody.Actor(PERSON)), 1,
                Map.of(SECURITY, Set.of(ActorActivityKind.GUARD)), Map.of(SECURITY, 1L), Optional.of(LOAN), Optional.empty(),
                Optional.empty(), Optional.empty(), MeleeEquipmentUse.State.empty(), EquipmentDeath.State.empty(), RangedEquipmentUse.State.empty(), EquipmentGroundPickup.State.empty(), EquipmentPlayerToss.State.empty(),
                EquipmentGroundLoss.State.empty(),EquipmentContainerMove.State.empty(), io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop.State.empty(),
                io.farfrontier.palemirror.frontier.v3.model.ownership.ColdEquipmentUse.State.empty(), java.util.Optional.empty());
    }
    private static ResourceStockState stock() {
        var resources = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, "minecraft:arrow", 5, "earned", List.of())), Map.of(),
                Map.of(ACCOUNT, new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(PERSON), Map.of(LOT, 5), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)))), Map.of(BINDING.id(), BINDING));
        return io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(STOCK, resources, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD))).apply(ACCESS);
    }
    private static RangedEquipmentUse.Prepared request(ExactEquipmentState item, PhysicalStackBinding binding, long ordinal) {
        var profile = new CombatProfile(new CombatAttributes(50,50,50,50,50), Map.of(CombatSkillId.CROSSBOW, 100,
                CombatSkillId.EVASION, 0, CombatSkillId.WEAPON_DEFENCE, 0));
        var shot = new RangedShot(BODY, CombatMethod.CROSSBOW, 1, ITEM, item.item().condition(),
                new CombatTarget(CombatTarget.Kind.PLAYER, new UUID(1,2), "minecraft:overworld"), 17, ACCOUNT, LOT, "minecraft:arrow", binding,
                ordinal, 10, profile, RangedTechnique.ORDINARY, SurfaceAnchor.at(0,63,0));
        var consume = new ResourceStockChange.Consume(STOCK, op(COMBAT, OwnerOperationId.Kind.RESOURCE_CONSUME, ordinal), ACCESS, BODY, binding, Map.of(LOT, 1));
        return new RangedEquipmentUse.Prepared(EQUIPMENT, op(COMBAT, OwnerOperationId.Kind.RANGED_EQUIPMENT_USE, ordinal), LOAN.operation(), item.revision(), item.item(), shot, consume, 19);
    }
    private static RangedEquipmentUse.Observed outcome(RangedEquipmentUse.Prepared request, ResourceStockChange.Outcome outcome, UUID ticket) {
        var ammo = new ResourceStockChange.Observed(request.ammunition(), op(PHYSICAL, OwnerOperationId.Kind.RESOURCE_OUTCOME, request.operation().sequence()), outcome,
                outcome == ResourceStockChange.Outcome.APPLIED ? request.ammunition().remaining() : List.of(), List.of(), ticket, "a".repeat(64));
        return new RangedEquipmentUse.Observed(request, op(PHYSICAL, OwnerOperationId.Kind.RANGED_EQUIPMENT_OUTCOME, request.operation().sequence()), ammo, 50);
    }
    private static ExactEquipmentState recover(ExactEquipmentState state) { return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(state)); }
    private static ResourceStockState recover(ResourceStockState state) { return ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(state)); }
    private static ExactEquipmentState apply(ExactEquipmentState state, ExactEquipmentChange change) { return recover(state.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(change)))); }
    private static ExactEquipmentChange.Transfer returning(ExactEquipmentState state) {
        var service = new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, DUTY, PERSON, STORE), 0);
        var intent = new PhysicalIntent(new PhysicalIntentId("test:return-crossbow"), PhysicalIntentKind.EQUIPMENT_RETURN, PhysicalIntentStatus.PREPARED, HOME,
                PhysicalIntentRoleBinding.guardEquipmentReturn(DUTY, PERSON, ITEM, STORE), new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO), 0,
                PhysicalPostcondition.EQUIPMENT_RETURNED_OBSERVED, Optional.empty(), Optional.of(new PhysicalContainerSlot(STORE, 0)), Optional.empty(),
                PhysicalIntentLifecycleOwner.GUARD_DUTY, Optional.empty(), Optional.of(service));
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(STORE), STORE, ReferenceContainerCustody.PROVIDER_ID, 3, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        return new ExactEquipmentChange.Transfer(EQUIPMENT, op(SECURITY, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, 4), LOAN.operation(), state.revision(), state.item(), BODY,
                intent, SOURCE, (InventoryCustody.ContainerSlot) STORED.custody(), custody);
    }
    @Test void recoveryBetweenParticipantAcknowledgementsCannotSpendOrWearTwiceOrReleaseTheWeaponEarly() {
        try (var rules = new ExactEquipmentRules(1)) {
          for (boolean stockFirst : List.of(true, false)) {
            var item = held(); var stock = stock(); var request = request(item, BINDING, 1);
            assertTrue(rules.admits(item, request)); item = apply(item, request); stock = recover(stock.apply(request.ammunition()));
            var emitted = outcome(request, ResourceStockChange.Outcome.APPLIED, new UUID(5,6));
            // Either peer may acknowledge before a process crash; the other retains its exact unfinished request.
            if (stockFirst) stock = recover(stock.apply(emitted.ammunition()));
            else item = apply(item, emitted);
            item = recover(item); stock = recover(stock);
            assertEquals(stockFirst ? 4 : 5, stock.resources().lots().get(LOT).quantity());
            assertEquals(stockFirst ? 0 : 1, item.item().condition().damage());
            assertTrue(item.combatPending()); assertFalse(rules.admits(item, returning(item)));
            item = apply(item, emitted); stock = recover(stock.apply(emitted.ammunition()));
            assertEquals(1, item.item().condition().damage());
            assertEquals(item, apply(item, emitted)); assertEquals(stock, stock.apply(emitted.ammunition()));
            assertFalse(rules.admits(item, returning(item)));
            var closed = new RangedEquipmentUse.Closed(emitted, op(PHYSICAL, OwnerOperationId.Kind.RANGED_EQUIPMENT_CLOSED, 1));
            item = apply(item, closed); stock = recover(stock.apply(new ResourceStockChange.Closed(emitted.ammunition(), op(PHYSICAL, OwnerOperationId.Kind.RESOURCE_CLOSED, 1))));
            assertEquals(1, item.item().condition().damage()); assertFalse(item.combatPending()); assertTrue(rules.admits(item, returning(item)));
            assertEquals(item, apply(item, emitted)); assertEquals(item, apply(item, closed));
            var next = request(item, stock.resources().bindingsAtAccount(ACCOUNT).getFirst(), 2);
            item = apply(item, next); stock = recover(stock.apply(next.ammunition()));
            assertEquals(item, apply(item, emitted)); assertEquals(stock, stock.apply(emitted.ammunition()));
            assertEquals(next, item.rangedUse().pending().orElseThrow().request());
          }
        }
    }
    @Test void ambiguityNeedsTheSameNativeTicketAndCancellationPreservesBothParticipants() {
        try (var rules = new ExactEquipmentRules(1)) {
            var request = request(held(), BINDING, 1); var ticket = new UUID(8,9);
            var item = apply(held(), request); var stock = recover(stock().apply(request.ammunition()));
            var ambiguous = outcome(request, ResourceStockChange.Outcome.AMBIGUOUS, ticket);
            item = apply(item, ambiguous); stock = recover(stock.apply(ambiguous.ammunition()));
            var wrong = outcome(request, ResourceStockChange.Outcome.APPLIED, new UUID(9,10));
            var waitingItem = item; var waitingStock = stock;
            assertFalse(rules.admits(item, wrong)); assertThrows(IllegalArgumentException.class, () -> waitingItem.apply(wrong));
            assertThrows(IllegalArgumentException.class, () -> waitingStock.apply(wrong.ammunition()));
            var unused = outcome(request, ResourceStockChange.Outcome.UNUSED, ticket);
            assertTrue(rules.admits(item, unused)); item = apply(item, unused); stock = recover(stock.apply(unused.ammunition()));
            assertEquals(0, item.item().condition().damage()); assertEquals(5, stock.resources().lots().get(LOT).quantity());
            assertFalse(rules.admits(item, outcome(request, ResourceStockChange.Outcome.APPLIED, ticket)));
            assertThrows(IllegalArgumentException.class, () -> new RangedEquipmentUse.Closed(ambiguous, op(PHYSICAL, OwnerOperationId.Kind.RANGED_EQUIPMENT_CLOSED, 1)));
            var wrongConsume = new ResourceStockChange.Consume(STOCK, op(COMBAT, OwnerOperationId.Kind.RESOURCE_CONSUME, 2), ACCESS, BODY, BINDING, Map.of(LOT, 1));
            assertThrows(IllegalArgumentException.class, () -> new RangedEquipmentUse.Prepared(EQUIPMENT, request.operation(), LOAN.operation(),
                    request.expectedRevision(), request.expectedItem(), request.shot(), wrongConsume, request.attackerIncarnation()));
            var inventedAfter = new ResourceStockChange.Observed(request.ammunition(), unused.ammunition().operation(), ResourceStockChange.Outcome.APPLIED,
                    List.of(), List.of(), ticket, "a".repeat(64));
            assertThrows(IllegalArgumentException.class, () -> new RangedEquipmentUse.Observed(request,
                    unused.operation(), inventedAfter, unused.atTick()), "weapon wear cannot acknowledge a different arrow postimage");
            byte[] obsolete = ExactEquipmentCodec.snapshot(item); obsolete[0] = 5;
            assertThrows(java.io.UncheckedIOException.class, () -> ExactEquipmentCodec.snapshot(obsolete));
        }
    }
    private static OwnedCombatEvent.RangedPrepared preparation(RangedEquipmentUse.Prepared request, long revision) {
        var shot = request.shot();
        var sight = new RangedStance(shot.attacker(), shot.target(), shot.origin().offset(11,0,0), true, true, true, false, false, false, -1, shot.preparedAt());
        return new OwnedCombatEvent.RangedPrepared(request, revision, sight);
    }
    private static OwnedCombatState persist(OwnedCombatState state, OwnedCombatEvent event) {
        var decoded = OwnedCombatCodec.event(OwnedCombatCodec.event(event)); assertEquals(event, decoded);
        var next = decoded.apply(state, MeleeRules.initial(), RangedRules.initial());
        var recovered = OwnedCombatCodec.snapshot(OwnedCombatCodec.snapshot(next)); assertEquals(next, recovered);
        return recovered;
    }
    @Test void recoveredCombatWaitCannotSkipPeerPreparationOrCloseOnlyOneParticipant() {
        var request = request(held(), BINDING, 1); var emitted = outcome(request, ResourceStockChange.Outcome.APPLIED, new UUID(10,11));
        var state = persist(OwnedCombatState.fresh(COMBAT), preparation(request, 0));
        var waitingStock = state;
        assertThrows(IllegalArgumentException.class, () -> persist(waitingStock, new OwnedCombatEvent.RangedObserved(emitted)));
        state = persist(state, new OwnedCombatEvent.RangedPhase(request, OwnedRangedCombat.Phase.WEAPON));
        var waitingWeapon = state;
        assertThrows(IllegalArgumentException.class, () -> persist(waitingWeapon, new OwnedCombatEvent.RangedRefused(request)),
                "once stock accepted, refusal cannot silently abandon its pending consumption");
        state = persist(state, new OwnedCombatEvent.RangedPhase(request, OwnedRangedCombat.Phase.READY));
        state = persist(state, new OwnedCombatEvent.RangedObserved(emitted));
        assertTrue(state.busy()); assertEquals(Optional.of(emitted), state.ranged().pending().orElseThrow().observed());
        var stockClosed = new ResourceStockChange.Closed(emitted.ammunition(), op(PHYSICAL, OwnerOperationId.Kind.RESOURCE_CLOSED, 1));
        assertThrows(IllegalArgumentException.class, () -> new OwnedRangedCombat.Completion(emitted, stockClosed, Optional.empty()));
        var both = new OwnedRangedCombat.Completion(emitted, stockClosed,
                Optional.of(new RangedEquipmentUse.Closed(emitted, op(PHYSICAL, OwnerOperationId.Kind.RANGED_EQUIPMENT_CLOSED, 1))));
        var unsealed = state;
        assertThrows(IllegalArgumentException.class, () -> persist(unsealed, new OwnedCombatEvent.RangedClosed(both)),
                "resource acknowledgements cannot bypass closure of the native effect journal");
        state = persist(state, new OwnedCombatEvent.RangedNativeClosed(emitted));
        state = persist(state, new OwnedCombatEvent.RangedClosed(both));
        assertFalse(state.busy()); assertEquals(1, state.lastAttempt()); assertEquals(62, state.mechanics().ranged().nextAttack().get(DUTY));
        assertEquals(state, persist(state, new OwnedCombatEvent.RangedClosed(both)));
        assertEquals(state, persist(state, new OwnedCombatEvent.RangedObserved(emitted)));
        var closed = state;
        assertThrows(IllegalArgumentException.class, () -> persist(closed, preparation(request, closed.revision())), "attempt numbers never restart");
    }
    @Test void weaponRefusalRetainsStockUntilPositiveNonEmissionAndCannotBecomeAShot() {
        var request = request(held(), BINDING, 1);
        var state = persist(OwnedCombatState.fresh(COMBAT), preparation(request, 0));
        state = persist(state, new OwnedCombatEvent.RangedPhase(request, OwnedRangedCombat.Phase.WEAPON));
        state = persist(state, new OwnedCombatEvent.RangedPhase(request, OwnedRangedCombat.Phase.WEAPON_REFUSED));
        assertTrue(state.busy()); var withdrawing = state;
        var emitted = outcome(request, ResourceStockChange.Outcome.APPLIED, new UUID(11,12));
        assertThrows(IllegalArgumentException.class, () -> persist(withdrawing, new OwnedCombatEvent.RangedObserved(emitted)));
        var unused = outcome(request, ResourceStockChange.Outcome.UNUSED, new UUID(12,13));
        state = persist(state, new OwnedCombatEvent.RangedObserved(unused));
        state = persist(state, new OwnedCombatEvent.RangedNativeClosed(unused));
        var closed = new ResourceStockChange.Closed(unused.ammunition(), op(PHYSICAL, OwnerOperationId.Kind.RESOURCE_CLOSED, 1));
        state = persist(state, new OwnedCombatEvent.RangedClosed(new OwnedRangedCombat.Completion(unused, closed, Optional.empty())));
        assertFalse(state.busy()); assertTrue(state.mechanics().ranged().followups().isEmpty());
        assertEquals(1, state.lastAttempt());
    }
    @Test void localRangedRulesRequireTheCurrentExecutionAndUnclaimedCurrentPocket() {
        var base = request(held(), BINDING, 1); var shot = base.shot(); var point = shot.origin(); var targetPosition = point.offset(11, 0, 0);
        var style = CombatStyleCatalog.standard().forBirth(1, PERSON);
        var skills = new EnumMap<ResidentSkill, Integer>(ResidentSkill.class); for (var skill : ResidentSkill.values()) skills.put(skill, 50);
        var profile = new ResidentProfile(PERSON, new SubjectId("household:ranged"), HOME, ResidentRole.GUARD, "Archer", 0, skills, style, shot.actorProfile());
        var authority = ResidentAuthorityState.vacant(ACTIVITY.target(), Map.of(SECURITY, Set.of(ActorActivityKind.GUARD)))
                .withInitialProfile(profile).opened(ACTIVITY).completed();
        var mission = new GuardMission(ProtectedTarget.Kind.SETTLEMENT, HOME, point, 0, 0, GuardMission.Stage.PATROL).responding(point, shot.target());
        var duty = new GuardDuty(DUTY, HOME, BODY.execution(), ITEM, SOURCE, GuardDuty.Phase.ON_DUTY, 1, CombatMethod.CROSSBOW, Optional.of(mission));
        var order = new CombatOrder(BODY.execution(), 1, ITEM, new CombatPartyId(HOME),
                new CombatEnvelope(shot.target(), CombatEnvelope.Kind.SELF_DEFENCE, point, 24), targetPosition, 10, 60, point,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER, Optional.of(point), CombatStyleCatalog.standard().require(style),
                shot.actorProfile(), new CombatUse.Crossbow(CombatMethod.CROSSBOW, CombatSkillId.CROSSBOW, "minecraft:arrow"));
        var sight = new RangedStance(BODY, shot.target(), targetPosition, true, true, true, false, false, false, -1, 10);
        var technique = RangedTactics.choose(RangedState.empty(), order, sight, 10, RangedRules.initial());
        var selected = new RangedShot(shot.attacker(), shot.method(), shot.ownerRevision(), shot.weapon(), shot.before(), shot.target(), shot.targetIncarnation(),
                shot.ammunitionAccount(), shot.ammunitionLot(), shot.ammunition(), shot.binding(), shot.attemptOrdinal(), shot.preparedAt(), shot.actorProfile(), technique, shot.origin());
        var request = new RangedEquipmentUse.Prepared(base.target(), base.operation(), base.reservation(), base.expectedRevision(), base.expectedItem(), selected,
                base.ammunition(), base.attackerIncarnation());
        var permission = new OwnedCombatRules.RangedPermission(duty, authority, held(), stock(), order, sight, 10);
        try (var rules = new OwnedCombatRules(1)) {
            var combat = OwnedCombatState.fresh(COMBAT);
            assertTrue(rules.admits(combat, request, 0, permission, RangedRules.initial()));
            var release = new ResidentAuthorityChange.Release(authority.owner(), op(SECURITY, OwnerOperationId.Kind.ACTIVITY_RELEASE, 4),
                    authority.generation(), BODY.execution());
            assertFalse(rules.admits(combat, request, 0, new OwnedCombatRules.RangedPermission(duty, authority.opened(release), held(), stock(), order, sight, 10), RangedRules.initial()));
            var busyStock = stock().apply(request.ammunition());
            assertFalse(rules.admits(combat, request, 0, new OwnedCombatRules.RangedPermission(duty, authority, held(), busyStock, order, sight, 10), RangedRules.initial()));
            var hidden = new RangedStance(BODY, shot.target(), targetPosition, false, false, true, false, false, false, -1, 10);
            assertFalse(rules.admits(combat, request, 0, new OwnedCombatRules.RangedPermission(duty, authority, held(), stock(), order, hidden, 10), RangedRules.initial()));
        }
    }
}
