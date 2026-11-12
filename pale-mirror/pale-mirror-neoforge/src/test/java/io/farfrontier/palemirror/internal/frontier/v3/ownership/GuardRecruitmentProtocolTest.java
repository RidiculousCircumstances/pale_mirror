package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Business races and recovery boundaries. Native delivery and physical pickup require their own evidence. */
class GuardRecruitmentProtocolTest {
    private static final WorldId WORLD = new WorldId("test:guard-protocol");
    private static final SubjectId HOME = new SubjectId("test:home"), PERSON = new SubjectId("test:person"), ITEM = new SubjectId("test:sword");
    private static final CanonicalOwnerId SECURITY = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME);
    private static final CanonicalOwnerId ECONOMY = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
    private static final CanonicalOwnerId WORK = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId RESIDENT = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON);
    private static final CanonicalOwnerId EQUIPMENT = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXACT_CUSTODY, ITEM);
    private static final SubjectId CONTAINER = new SubjectId("test:store");
    private static final ExactItemStack SWORD = new ExactItemStack(ITEM, HOME, "minecraft:iron_sword", 1,
            new InventoryCustody.ContainerSlot(CONTAINER, 3), new ItemCondition(250, 0));
    private static final ShipmentEndpoint SOURCE = new ShipmentEndpoint.Storage(HOME, CONTAINER, SurfaceAnchor.at(2, 73, 0), Optional.empty(), SurfaceAnchor.at(1, 73, 0));
    private static final FrontierRuleset POLICY = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
    private static final ExactEquipmentRules ITEM_RULES = new ExactEquipmentRules(1);
    private static final GuardRecruitmentRules GUARD_RULES = new GuardRecruitmentRules(1);
    private static final ResidentAuthorityRules ACTIVITY_RULES = new ResidentAuthorityRules(1);
    @AfterAll static void closeRules() { ITEM_RULES.close(); GUARD_RULES.close(); ACTIVITY_RULES.close(); }
    private static GuardRecruitmentState security() { return GuardRecruitmentState.fresh(SECURITY, POLICY); }
    private static ExactEquipmentState equipment() {
        return ExactEquipmentState.fresh(EQUIPMENT, SWORD, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD), WORK, Set.of(ActorActivityKind.PRODUCTION)));
    }
    private static ResidentAuthorityState resident() {
        return ResidentAuthorityState.vacant(RESIDENT, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD), WORK, Set.of(ActorActivityKind.PRODUCTION)));
    }
    private static GuardRecruitmentOffer offer(long sequence, long generation, long itemRevision) {
        return new GuardRecruitmentOffer(SECURITY, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, sequence),
                new SubjectId("test:guard"), RESIDENT, generation, EQUIPMENT, SWORD, itemRevision, SOURCE, CombatMethod.MELEE, 1);
    }
    @Test void economicOfferCannotEnableAnUnfundedGuardFamily() {
        var disabled = GuardRecruitmentState.fresh(SECURITY, FrontierRulesets.production());
        assertEquals(0, disabled.policy().staffingLimit());
        assertFalse(GUARD_RULES.admits(disabled, POLICY.tools(), offer(1, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> disabled.opened(offer(1, 0, 0)));
    }
    @Test void competingWorkAndGuardCannotBothReserveTheSameSword() {
        var draft = security().opened(offer(1, 0, 0)).pending().orElseThrow();
        var work = new ResidentAuthorityChange.Acquire(RESIDENT, new OwnerOperationId(WORK, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("test:work"),
                ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var competing = new ExactEquipmentChange.Reserve(EQUIPMENT, new OwnerOperationId(WORK, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, SWORD, work, SOURCE);
        assertTrue(ITEM_RULES.admits(equipment(), draft.reserve())); assertTrue(ITEM_RULES.admits(equipment(), competing));
        var claimed = equipment().apply(draft.reserve());
        assertFalse(ITEM_RULES.admits(claimed, competing)); assertThrows(IllegalArgumentException.class, () -> claimed.apply(competing));
        assertEquals(SWORD, claimed.item(), "reservation must not create an actor-held copy or alter count/condition");
        assertSame(claimed, claimed.apply(draft.reserve()));
    }
    @Test void crashBetweenPeerCommitAndAcknowledgementResumesTheSameClaimAndGrant() {
        var home = security(); var proposal = offer(1, 0, 0);
        assertTrue(GUARD_RULES.admits(home, POLICY.tools(), proposal)); home = home.opened(proposal);
        var retained = home.pending().orElseThrow(); var claimed = equipment().apply(retained.reserve());
        var recovered = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home));
        var resource = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(claimed));
        assertEquals(retained, recovered.pending().orElseThrow()); assertSame(resource, resource.apply(retained.reserve()));
        home = recovered.reserved(proposal.operation());
        assertTrue(ACTIVITY_RULES.admits(resident(), retained.acquire()));
        var granted = resident().opened(retained.acquire()).completed();
        home = home.appointed(proposal.operation(), granted.current().orElseThrow().execution());
        var done = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home));
        assertTrue(done.pending().isEmpty()); assertEquals(GuardDuty.Phase.EQUIPPING, done.appointments().values().iterator().next().duty().phase());
        assertEquals(resource.item(), SWORD); assertInstanceOf(InventoryCustody.ContainerSlot.class, resource.item().custody());
        assertEquals(retained.reserve().operation(), done.appointments().values().iterator().next().reservation());
        assertFalse(GUARD_RULES.admits(done, POLICY.tools(), offer(2, 1, 1)), "a full or occupied appointment cannot recruit again");
    }
    @Test void busyResidentRefusalCompensatesOnlyTheExactClaimAndPreservesWork() {
        var home = security().opened(offer(1, 1, 0)); var attempt = home.pending().orElseThrow();
        var work = new ResidentAuthorityChange.Acquire(RESIDENT, new OwnerOperationId(WORK, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0,
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("test:work"),
                ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var busy = resident().opened(work).completed();
        var claimed = equipment().apply(attempt.reserve()); home = home.reserved(attempt.offer().operation());
        assertFalse(ACTIVITY_RULES.admits(busy, attempt.acquire()));
        var waiting = home.compensating(attempt.offer().operation()); waiting = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(waiting));
        assertEquals(attempt.release(), waiting.pending().orElseThrow().release());
        assertTrue(ITEM_RULES.admits(claimed, attempt.release())); var released = claimed.apply(attempt.release());
        var done = waiting.released(attempt.offer().operation());
        assertTrue(done.appointments().isEmpty()); assertFalse(done.lastSettled().orElseThrow().appointed());
        assertEquals(work.successor(), busy.current().orElseThrow().execution()); assertTrue(released.reservation().isEmpty()); assertEquals(SWORD, released.item());
        var later = done.opened(offer(2, 1, released.revision())).pending().orElseThrow();
        assertTrue(later.reserve().operation().sequence() > attempt.release().operation().sequence());
        var newClaim = released.apply(later.reserve());
        assertFalse(ITEM_RULES.admits(newClaim, attempt.release()), "late compensation must not free a successor's claim");
        assertThrows(IllegalArgumentException.class, () -> newClaim.apply(attempt.release()));
        assertEquals(later.reserve(), newClaim.reservation().orElseThrow());
    }
    @Test void pickupCannotFreeTheLoanAndLateNativeClosureCannotUndoItsReturn() {
        var claim = security().opened(offer(1, 0, 0)).pending().orElseThrow().reserve();
        var state = equipment().apply(claim); var take = transfer(state, claim, 4, false);
        assertTrue(ITEM_RULES.admits(state, take)); state = roundTrip(state.apply(take));
        var release = new ExactEquipmentChange.Release(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 7), claim.operation());
        assertFalse(ITEM_RULES.admits(state, release)); var waiting = state;
        assertThrows(IllegalArgumentException.class, () -> waiting.apply(release));
        var taken = observed(take, ExactEquipmentChange.Outcome.APPLIED, 11, new UUID(1, 11));
        assertTrue(ITEM_RULES.admits(state, taken)); state = roundTrip(state.apply(taken));
        assertEquals(new InventoryCustody.Actor(PERSON), state.item().custody()); assertTrue(state.transfer().orElseThrow().resolved());
        assertFalse(ITEM_RULES.admits(state, release), "canonical pickup alone does not settle the native journal");
        var closed = closed(taken); assertTrue(ITEM_RULES.admits(state, closed)); state = roundTrip(state.apply(closed));
        assertFalse(ITEM_RULES.admits(state, release), "held equipment cannot abandon its loan");
        var giveBack = transfer(state, claim, 5, true); state = roundTrip(state.apply(giveBack)); var returning = state;
        assertSame(returning, returning.apply(closed)); assertSame(returning, returning.apply(taken));
        assertSame(returning, returning.apply(claim), "the current loan still acknowledges its exact reservation after native progress");
        assertEquals(giveBack, returning.transfer().orElseThrow().request(), "old acknowledgements cannot close the new return");
        var returned = observed(giveBack, ExactEquipmentChange.Outcome.APPLIED, 12, new UUID(1, 12));
        state = roundTrip(state.apply(returned)); state = roundTrip(state.apply(closed(returned)));
        assertEquals(SWORD, state.item()); assertTrue(ITEM_RULES.admits(state, release)); state = state.apply(release);
        assertTrue(state.reservation().isEmpty()); assertTrue(state.transfer().isEmpty());
        assertEquals(returned, state.lastSettled().orElseThrow().observed(), "bounded native receipt survives a subsequent family release");
    }
    @Test void ambiguousPickupRetainsItsSourceAndCanResolveOnlyTheSameNativeAttempt() {
        var claim = security().opened(offer(1, 0, 0)).pending().orElseThrow().reserve();
        var state = equipment().apply(claim); var take = transfer(state, claim, 4, false); state = state.apply(take);
        var ambiguous = observed(take, ExactEquipmentChange.Outcome.AMBIGUOUS, 11, new UUID(1, 11));
        assertTrue(ITEM_RULES.admits(state, ambiguous)); state = roundTrip(state.apply(ambiguous)); assertEquals(SWORD, state.item());
        assertThrows(IllegalArgumentException.class, () -> closed(ambiguous));
        var otherAttempt = observed(take, ExactEquipmentChange.Outcome.APPLIED, 12, new UUID(1, 12));
        assertFalse(ITEM_RULES.admits(state, otherAttempt)); var unresolved = state;
        assertThrows(IllegalArgumentException.class, () -> unresolved.apply(otherAttempt));
        var unused = observed(take, ExactEquipmentChange.Outcome.UNUSED, 11, ambiguous.nativeTicket());
        assertTrue(ITEM_RULES.admits(state, unused)); state = roundTrip(state.apply(unused)); state = roundTrip(state.apply(closed(unused)));
        assertEquals(SWORD, state.item()); assertTrue(state.transfer().isEmpty());
        var retry = transfer(state, claim, 5, false); assertTrue(ITEM_RULES.admits(state, retry));
        byte[] encoded = ExactEquipmentCodec.event(closed(unused));
        assertEquals(closed(unused), ExactEquipmentCodec.event(encoded));
        assertThrows(RuntimeException.class, () -> ExactEquipmentCodec.event(Arrays.copyOf(encoded, encoded.length - 1)));
        encoded[0] = 1; assertThrows(RuntimeException.class, () -> ExactEquipmentCodec.event(encoded), "old owner format requires a fresh world");
        assertThrows(IllegalArgumentException.class, () -> new ExactEquipmentChange.Observed(take,
                new OwnerOperationId(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, new SubjectId("test:other-body")),
                    OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, 11), ExactEquipmentChange.Outcome.APPLIED, new UUID(1, 11), "a".repeat(64)));
    }
    @Test void securityRetainsItsOwnEquipmentOperationAndRequiresTheExactClosedOutcome() {
        var home = security().opened(offer(1, 0, 0)); var claim = home.pending().orElseThrow().reserve();
        home = home.reserved(offer(1, 0, 0).operation()); home = home.appointed(offer(1, 0, 0).operation(), claim.activity().successor());
        var item = equipment().apply(claim); var visit = visit(home, item, claim, false);
        assertTrue(GUARD_RULES.admits(home, visit));
        var request = visit.prepare(home.appointments().get(visit.duty()).duty(), home.lastOperationSequence() + 1);
        var opened = new GuardRecruitmentEvent.EquipmentOpened(visit.dutyRevision(), request);
        assertEquals(opened, GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(opened)));
        home = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(opened.apply(home)));
        assertEquals(visit, GuardEquipmentVisit.of(home.appointments().get(visit.duty()).equipmentTransfer().orElseThrow()));
        assertEquals(GuardDuty.Phase.EQUIPPING, home.appointments().get(visit.duty()).duty().phase(), "sending the request cannot invent an armed guard");
        assertFalse(GUARD_RULES.admits(home, visit), "only protocol duplicate acknowledgement, not a fresh allocation, is permitted");
        item = item.apply(request); var applied = observed(request, ExactEquipmentChange.Outcome.APPLIED, 21, new UUID(2, 1));
        item = item.apply(applied); var done = closed(applied); item = item.apply(done);
        home = home.equipmentSettled(done); assertEquals(GuardDuty.Phase.ON_DUTY, home.appointments().get(visit.duty()).duty().phase());
        var returning = visit(home, item, claim, true); assertTrue(GUARD_RULES.admits(home, returning));
        var next = returning.prepare(home.appointments().get(visit.duty()).duty(), home.lastOperationSequence() + 1);
        assertTrue(next.operation().sequence() > request.operation().sequence());
        home = home.equipmentOpened(returning.dutyRevision(), next); var waiting = home;
        assertThrows(IllegalArgumentException.class, () -> waiting.equipmentSettled(done), "old pickup closure must not finish a new return");
        home = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home));
        assertEquals(next, home.appointments().get(visit.duty()).equipmentTransfer().orElseThrow().request());
        var unused = closed(observed(next, ExactEquipmentChange.Outcome.UNUSED, 22, new UUID(2, 2)));
        home = home.equipmentSettled(unused);
        assertEquals(GuardDuty.Phase.RETURNING, home.appointments().get(visit.duty()).duty().phase(), "unused return keeps the loan obligation open");
        assertTrue(GUARD_RULES.admits(home, visit(home, item, claim, true)), "a fresh exact visit may resume a cancelled return");
    }
    @Test void refusedEquipmentRequestCannotBeReusedAsANewOperationOrInventPickup() {
        var proposal = offer(1, 0, 0); var home = security().opened(proposal); var claim = home.pending().orElseThrow().reserve();
        home = home.reserved(proposal.operation()).appointed(proposal.operation(), claim.activity().successor());
        var item = equipment().apply(claim); var visit = visit(home, item, claim, false);
        var request = visit.prepare(home.appointments().get(visit.duty()).duty(), home.lastOperationSequence() + 1);
        home = home.equipmentOpened(visit.dutyRevision(), request).equipmentRefused(request);
        home = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home));
        var appointment = home.appointments().get(visit.duty());
        assertEquals(GuardRecruitmentState.EquipmentResult.REFUSED, appointment.lastEquipment().orElseThrow().result());
        assertEquals(GuardDuty.Phase.EQUIPPING, appointment.duty().phase());
        assertFalse(GUARD_RULES.admits(home, visit), "a stale visit cannot allocate another operation after explicit refusal");
        var fresh = visit(home, item, claim, false); assertTrue(GUARD_RULES.admits(home, fresh));
        assertTrue(fresh.prepare(appointment.duty(), home.lastOperationSequence() + 1).operation().sequence() > request.operation().sequence());
        var missing = new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, claim.operation().sequence() + 1);
        var forged = new GuardEquipmentVisit(fresh.target(), fresh.duty(), fresh.dutyRevision(), fresh.kind(), fresh.equipmentOwner(), fresh.expectedItem(),
                fresh.equipmentRevision(), missing, fresh.actuation(), fresh.endpoint(), fresh.slot(), fresh.custody(), fresh.actorPosition(), fresh.tick());
        assertFalse(GUARD_RULES.admits(home, forged));
    }
    private static GuardEquipmentVisit visit(GuardRecruitmentState state, ExactEquipmentState item, ExactEquipmentChange.Reserve claim, boolean returning) {
        var duty = state.appointments().values().iterator().next().duty();
        var example = transfer(item, claim, state.lastOperationSequence() + 1, returning);
        return new GuardEquipmentVisit(SECURITY, duty.id(), duty.revision(), example.intent().kind(), EQUIPMENT, item.item(), item.revision(),
                claim.operation(), example.actuation(), SOURCE, example.slot(), example.containerCustody(), example.intent().origin(), 0);
    }
    private static ExactEquipmentState roundTrip(ExactEquipmentState state) { return ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(state)); }
    private static ExactEquipmentChange.Observed observed(ExactEquipmentChange.Transfer request, ExactEquipmentChange.Outcome outcome, long nativeSequence, UUID ticket) {
        return new ExactEquipmentChange.Observed(request, new OwnerOperationId(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON),
                OwnerOperationId.Kind.EQUIPMENT_NATIVE_OUTCOME, nativeSequence), outcome, ticket, "a".repeat(64));
    }
    private static ExactEquipmentChange.Closed closed(ExactEquipmentChange.Observed observed) {
        return new ExactEquipmentChange.Closed(observed, new OwnerOperationId(observed.operation().producer(), OwnerOperationId.Kind.EQUIPMENT_NATIVE_CLOSED, observed.operation().sequence()));
    }
    private static ExactEquipmentChange.Transfer transfer(ExactEquipmentState state, ExactEquipmentChange.Reserve claim, long sequence, boolean returning) {
        var duty = claim.activity().activity().owner(); var slot = (InventoryCustody.ContainerSlot) SWORD.custody();
        var roles = returning ? PhysicalIntentRoleBinding.guardEquipmentReturn(duty, PERSON, ITEM, CONTAINER)
                : PhysicalIntentRoleBinding.guardEquipmentIssue(duty, PERSON, ITEM, CONTAINER);
        var service = new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, duty, PERSON, CONTAINER), 0);
        var intent = new PhysicalIntent(new PhysicalIntentId("test:equipment-transfer-" + sequence),
                returning ? PhysicalIntentKind.EQUIPMENT_RETURN : PhysicalIntentKind.EQUIPMENT_ISSUE, PhysicalIntentStatus.PREPARED, HOME, roles,
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO), 0,
                returning ? PhysicalPostcondition.EQUIPMENT_RETURNED_OBSERVED : PhysicalPostcondition.EQUIPMENT_ISSUED_OBSERVED,
                Optional.empty(), returning ? Optional.of(new PhysicalContainerSlot(CONTAINER, slot.slot())) : Optional.empty(), Optional.empty(),
                PhysicalIntentLifecycleOwner.GUARD_DUTY, Optional.empty(), Optional.of(service));
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(CONTAINER), CONTAINER, ReferenceContainerCustody.PROVIDER_ID, 3, 0, 0,
                PhysicalCustodyLeaseStatus.ACQUIRED, null);
        return new ExactEquipmentChange.Transfer(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, sequence),
                claim.operation(), state.revision(), state.item(), new ActorActuationId(new ActorBodyId(PERSON, 7), claim.activity().successor()), intent, SOURCE, slot, custody);
    }
    @Test void foreignSourceStalePreimageAndBrokenCapabilityCannotInventARecruitment() {
        var home = security(); var proposal = offer(1, 0, 0); var attempt = home.opened(proposal).pending().orElseThrow();
        var changed = new ExactEquipmentChange.Reserve(EQUIPMENT, attempt.reserve().operation(), 1, SWORD, attempt.acquire(), SOURCE);
        assertFalse(ITEM_RULES.admits(equipment(), changed));
        var wrongSlot = SWORD.withCustody(new InventoryCustody.ContainerSlot(new SubjectId("test:other-store"), 3));
        var foreign = new ExactEquipmentChange.Reserve(EQUIPMENT, attempt.reserve().operation(), 0, wrongSlot, attempt.acquire(), SOURCE);
        assertFalse(ITEM_RULES.admits(equipment(), foreign));
        var broken = SWORD.withCondition(new ItemCondition(250, 250));
        var badOffer = new GuardRecruitmentOffer(SECURITY, proposal.operation(), proposal.duty(), RESIDENT, 0, EQUIPMENT, broken, 0, SOURCE, CombatMethod.MELEE, 1);
        assertFalse(GUARD_RULES.admits(home, POLICY.tools(), badOffer));
        assertThrows(IllegalArgumentException.class, () -> new GuardRecruitmentOffer(SECURITY,
                new OwnerOperationId(WORK, OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER, 1), proposal.duty(), RESIDENT, 0, EQUIPMENT, SWORD, 0, SOURCE, CombatMethod.MELEE, 1));
        assertThrows(IllegalArgumentException.class, () -> home.reserved(proposal.operation()), "a peer reply cannot create its missing durable intent");
        byte[] bytes = GuardRecruitmentCodec.snapshot(home.opened(proposal));
        assertThrows(RuntimeException.class, () -> GuardRecruitmentCodec.snapshot(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(RuntimeException.class, () -> ExactEquipmentCodec.event(Arrays.copyOf(ExactEquipmentCodec.event(attempt.reserve()), 2)));
    }
}
