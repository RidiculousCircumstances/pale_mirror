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
