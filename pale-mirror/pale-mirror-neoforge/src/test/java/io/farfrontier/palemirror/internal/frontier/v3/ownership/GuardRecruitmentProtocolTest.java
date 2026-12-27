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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void medicalHandoffKeepsItsExactLoanThroughResumeOrDeath(boolean diesDuringCare) {
        var stockOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var clinic = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.CLINICAL, HOME);
        var base = offer(1, 0, 0);
        var crossbow = new ExactItemStack(ITEM, HOME, "minecraft:crossbow", 1, SWORD.custody(), new ItemCondition(465, 0));
        var proposal = new GuardRecruitmentOffer(SECURITY, base.operation(), base.duty(), RESIDENT, 0, EQUIPMENT,
                crossbow, 0, SOURCE, CombatMethod.CROSSBOW, 3, Optional.of(stockOwner));
        var home = security().opened(proposal); var pending = home.pending().orElseThrow();
        var authority = ResidentAuthorityState.vacant(RESIDENT, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD), clinic, Set.of(ActorActivityKind.CLINICAL_CARE)));
        authority = authority.opened(pending.acquire()).completed();
        home = home.reserved(proposal.operation()).appointed(proposal.operation(), pending.acquire().successor());
        var access = home.appointments().get(base.duty()).stock().orElseThrow().access();
        home = home.stockAccessObserved(base.duty(), access, true);
        var weapon = ExactEquipmentState.fresh(EQUIPMENT, crossbow, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD))).apply(pending.reserve());
        var take = transfer(weapon, pending.reserve(), home.lastOperationSequence() + 1, false);
        home = home.equipmentOpened(home.appointments().get(base.duty()).duty().revision(), take);
        var taken = closed(observed(take, ExactEquipmentChange.Outcome.APPLIED, 10, new UUID(7, 1)));
        weapon = weapon.apply(take).apply(taken.observed()).apply(taken); home = home.equipmentSettled(taken);
        var old = home.appointments().get(base.duty());
        var care = new ResidentAuthorityChange.Acquire(RESIDENT, new OwnerOperationId(clinic, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution),
                new ResidentAuthorityChange.Activity(ActorActivityKind.CLINICAL_CARE, new SubjectId("test:care"),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.CLINICAL_CARE).interruption()),
                ResidentAuthorityChange.Admission.SUSPEND, Optional.empty());
        assertTrue(ACTIVITY_RULES.admits(authority, care));
        authority = authority.opened(care);
        var release = new ResidentAuthorityChange.Release(RESIDENT, new OwnerOperationId(clinic, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), 2, care.successor());
        var resume = new ResidentAuthorityChange.Acquire(RESIDENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.ACTIVITY_RESUME,
                authority.acceptedSequences().get(SECURITY) + 1), 2, Optional.empty(), pending.acquire().activity(),
                ResidentAuthorityChange.Admission.RESUME, Optional.of(old.duty().execution()));
        var successor = new ResidentAuthorityState.Grant(resume, resume.successor());
        var tooEarly = home;
        assertThrows(IllegalArgumentException.class, () -> tooEarly.resumed(base.duty(), successor), "an active stock grant cannot survive into another generation");
        home = GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(new GuardRecruitmentEvent.SuspendedStock(base.duty(), care))).apply(home);
        assertEquals(GuardStockService.Phase.RELEASING, home.appointments().get(base.duty()).stock().orElseThrow().phase());
        var releasing = home;
        assertThrows(IllegalArgumentException.class, () -> releasing.resumed(base.duty(), successor), "a requested release is not its completion");
        home = home.stockReleaseObserved(base.duty(), home.appointments().get(base.duty()).stock().orElseThrow().release().orElseThrow());
        authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(care, ResidentAuthorityChange.Party.ACTIVITY, SECURITY))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(care, ResidentAuthorityChange.Party.PHYSICAL,
                        new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON))).completed();
        if (diesDuringCare) {
            var physical = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
            var death = new ActorBodyDied(new ActorBodyId(PERSON, 1), new BodyPosition(1, 74, 0), FixedScalar.whole(20),
                    Optional.empty(), authority.current().map(ResidentAuthorityState.Grant::execution), "test:clinical-interruption-death");
            var notice = new ResidentDeathNotice(RESIDENT, physical, 3, death.body());
            authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority.died(notice)));
            var drop = new EquipmentDeath.Prepared(EQUIPMENT, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_PREPARE, 1),
                    weapon.revision(), weapon.item(), pending.reserve().operation(), death, UUID.randomUUID(), 1, UUID.randomUUID(), 1, death.expectedBody());
            assertTrue(ITEM_RULES.admits(weapon, drop), "a clinical interruption cannot strand the original guard's borrowed weapon");
            weapon = weapon.apply(drop);
            var outcome = new EquipmentDeath.Observed(drop, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_OUTCOME, 2), UUID.randomUUID(), "a".repeat(64));
            var closedDeath = new EquipmentDeath.Closed(outcome, new OwnerOperationId(physical, OwnerOperationId.Kind.EQUIPMENT_DEATH_CLOSED, 2));
            weapon = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(weapon.apply(outcome).apply(closedDeath)));
            assertEquals(ActorActivityKind.CLINICAL_CARE, weapon.death().lastClosed().orElseThrow().observed().request().death().expectedExecution().orElseThrow().activityKind());
            var retired = GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(new GuardRecruitmentEvent.Died(base.duty(), authority.death().orElseThrow(), closedDeath))).apply(home);
            assertFalse(retired.appointments().containsKey(base.duty()));
            assertEquals(new InventoryCustody.WorldCarrier(drop.carrier()), weapon.item().custody());
            assertEquals(crossbow.condition(), weapon.item().condition());
            return;
        }
        authority = authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, clinic))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL,
                        new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON))).completed();
        assertTrue(ACTIVITY_RULES.admits(authority, resume));
        authority = authority.opened(resume);
        var acknowledgement = new ResidentAuthorityChange.Checkpoint(resume, ResidentAuthorityChange.Party.RESUMING_ACTIVITY, SECURITY);
        assertTrue(ACTIVITY_RULES.admits(authority, acknowledgement));
        authority = authority.checkpointed(acknowledgement).completed();
        var resumed = new GuardRecruitmentEvent.Resumed(base.duty(), authority.current().orElseThrow());
        home = GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(resumed)).apply(home);
        var next = home.appointments().get(base.duty());
        assertEquals(old.reservation(), next.reservation(), "the retained task keeps its exact weapon loan");
        assertEquals(resume.successor(), next.duty().execution());
        assertEquals(GuardStockService.Phase.ACQUIRING, next.stock().orElseThrow().phase());
        assertEquals(authority.current().orElseThrow(), next.stock().orElseThrow().access().activity());
        assertNotEquals(access, next.stock().orElseThrow().access());
        assertTrue(ExactEquipmentState.borrowerMatches(pending.reserve(), next.duty().execution()));
        var newAccess = next.stock().orElseThrow().access();
        home = home.stockAccessObserved(base.duty(), newAccess, true);
        var lot = new ResourceLot(new SubjectId("test:replacement-arrows"), HOME, "minecraft:arrow", 1, "test-input", List.of());
        var account = new CustodyAccount(new SubjectId("test:stored-arrows"), SOURCE.custody(), Map.of(lot.id(), 1), Map.of());
        var ledger = new FungibleResourceLedger(Map.of(lot.id(), lot), Map.of(), Map.of(account.id(), account), Map.of());
        var resources = OwnedStockFixtures.fresh(stockOwner, ledger, Map.of(SECURITY, Set.of(ActorActivityKind.GUARD))).apply(newAccess);
        var warehouse = ContainerRecord.storage(CONTAINER, HOME, 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(SOURCE, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var source = new ResourceStockGenesis.Source(warehouse, new ContainerSurface(CONTAINER, new BlockPosition(2, 74, 0), ContainerSurfaceStatus.ACTIVE), take.containerCustody());
        var order = new ActorContainerItemOrder(next.duty().id(), PERSON, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(account.id(), account.custody(), new SubjectId("test:new-magazine"),
                        new ResourceCustody.Actor(PERSON), Optional.empty(), "minecraft:arrow", Map.of(lot.id(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(CONTAINER), SOURCE.station(), new ActorItemSlot.Pocket(0),
                GuardDuty.Phase.RESUPPLYING.wireTag(), next.duty().revision() + 1);
        var selection = new GuardRecruitmentEvent.SupplySelected(next.duty().id(), next.duty().revision(),
                new io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply(next.duty().execution(), CombatMethod.CROSSBOW, HOME, order, Optional.empty()), SOURCE);
        var location = ActorLocation.standingOn(SOURCE.station(), ActorKind.RESIDENT, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        var body = new ActorActuationFacts(WORLD, PERSON, location, Optional.empty(), Optional.of(next.duty().execution()), true);
        assertTrue(GUARD_RULES.admitsSupply(new GuardSupplyPermission(home, selection, resources, weapon, body, Map.of(CONTAINER, source), 32)),
                "the actual supply rule must accept the same retained weapon loan after resumption");
        var staleBody = new ActorActuationFacts(WORLD, PERSON, location, Optional.empty(), Optional.of(old.duty().execution()), true);
        assertFalse(GUARD_RULES.admitsSupply(new GuardSupplyPermission(home, selection, resources, weapon, staleBody, Map.of(CONTAINER, source), 32)),
                "resumption does not revive the predecessor's body permission");
        var current = home;
        assertThrows(IllegalArgumentException.class, () -> resumed.apply(current), "a delayed old resumption cannot rebase the newer duty again");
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
        assertEquals(returned, state.lastClosedTransfer().orElseThrow().observed(), "bounded native receipt survives a subsequent family release");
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
        var retryVisit = visit(home, item, claim, true);
        assertTrue(GUARD_RULES.admits(home, retryVisit), "a fresh exact visit may resume a cancelled return");
        assertTrue(retryVisit.prepare(home.appointments().get(retryVisit.duty()).duty(), home.lastOperationSequence() + 1).operation().sequence()
                > home.appointments().get(retryVisit.duty()).lastEquipment().orElseThrow().attempt().afterReturn().orElseThrow().activity().operation().sequence(),
                "cancelled return must not reuse either reserved successor operation");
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
    /** Nobody is near: the item changes hands by its own owner and the guard follows the closed receipt. */
    @Test void unseenPickupStartsTheDutyAndUnseenReturnReleasesTheStoredLoan() {
        var proposal = offer(1, 0, 0); var home = security().opened(proposal); var claim = home.pending().orElseThrow().reserve();
        home = home.reserved(proposal.operation()).appointed(proposal.operation(), claim.activity().successor());
        var duty = home.appointments().keySet().iterator().next(); var item = equipment().apply(claim);
        var take = unseen(item, claim, ActorContainerItemOrder.Direction.TAKE); var taken = new ColdEquipmentUse.Closed(take, true);
        assertFalse(home.coldHandover(duty, new ColdEquipmentUse.Closed(take, false)), "an unused visit arms nobody");
        assertFalse(home.coldHandover(new SubjectId("test:other-guard"), taken));
        home = handled(home, duty, taken);
        assertEquals(GuardDuty.Phase.ON_DUTY, home.appointments().get(duty).duty().phase());
        assertTrue(home.lastOperationSequence() >= take.operation().sequence(), "the release must follow the pickup the item has accepted");
        assertFalse(home.coldHandover(duty, taken), "the retained receipt cannot arm the guard twice");
        home = home.returnSelected(ECONOMY, 1, duty, home.appointments().get(duty).duty().revision());
        assertFalse(home.coldHandover(duty, taken), "an old pickup is no return");
        item = item.apply(take); item = applied(item, take);
        var back = unseen(item, claim, ActorContainerItemOrder.Direction.PLACE);
        item = applied(item.apply(back), back);
        home = handled(home, duty, new ColdEquipmentUse.Closed(back, true));
        var release = home.appointments().get(duty).storedRecall().orElseThrow().release();
        assertEquals(release.activity().operation().sequence(), home.lastOperationSequence());
        assertTrue(ITEM_RULES.admits(item, release.loan()));
        assertTrue(item.apply(release.loan()).reservation().isEmpty());
        assertEquals(CONTAINER, assertInstanceOf(InventoryCustody.ContainerSlot.class, item.item().custody()).containerId(), "any free place of the same chest will do");
        assertEquals(SWORD, item.item().withCustody(SWORD.custody()));
    }
    private static GuardRecruitmentState handled(GuardRecruitmentState home, SubjectId duty, ColdEquipmentUse.Closed closed) {
        var event = new GuardRecruitmentEvent.ColdHandled(duty, closed);
        assertEquals(event, GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(event)));
        return GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(event.apply(home)));
    }
    private static ColdEquipmentUse.Prepared unseen(ExactEquipmentState item, ExactEquipmentChange.Reserve claim, ActorContainerItemOrder.Direction direction) {
        var chest = ContainerRecord.storage(CONTAINER, HOME, 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(SOURCE, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var stock = new ResourceStockGenesis(HOME, FungibleResourceLedger.empty(), List.of(new ResourceStockGenesis.Source(chest,
                new ContainerSurface(CONTAINER, new BlockPosition(3, 74, 0), ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(CONTAINER), CONTAINER, ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0,
                        PhysicalCustodyLeaseStatus.ACQUIRED, null)))).initial(WORLD);
        boolean taking = direction == ActorContainerItemOrder.Direction.TAKE;
        var exact = new ContainerExactImage(stock.owner(), CONTAINER, taking ? Map.of(3, new ContainerExactImage.Entry(item.owner(), item.item())) : Map.of());
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME),
                stock.sources().containers().get(CONTAINER), chest.compartmentLayout(), exact.slots().keySet());
        var physical = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(SOURCE.station(), ActorKind.RESIDENT,
                io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var vacancy = new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        return (ColdEquipmentUse.Prepared) ColdEquipmentUse.plan(stock, item, claim, new ResidentAuthorityState.Grant(claim.activity(), claim.activity().successor()),
                SOURCE, taking, body, vacancy, chest, capacity, exact).orElseThrow();
    }
    private static ExactEquipmentState applied(ExactEquipmentState item, ColdEquipmentUse.Prepared request) {
        var source = request.source().source();
        var lease = new ContainerColdLease(request.source(), source.leaseSequence() + 1);
        return item.apply(new ColdEquipmentUse.Applied(request, lease)).apply(new ColdEquipmentUse.Closed(request, true));
    }
    @Test void actualReturnedEquipmentReleasesItsLoanBeforeTheBodyCanBeHandedOff() {
        var proposal = offer(1, 0, 0); var home = security().opened(proposal); var claim = home.pending().orElseThrow().reserve();
        var authority = resident().opened(claim.activity()).completed();
        home = home.reserved(proposal.operation()).appointed(proposal.operation(), claim.activity().successor());
        var item = equipment().apply(claim); var takeVisit = visit(home, item, claim, false);
        var take = takeVisit.prepare(home.appointments().get(takeVisit.duty()).duty(), home.lastOperationSequence() + 1);
        home = home.equipmentOpened(takeVisit.dutyRevision(), take); item = item.apply(take);
        var taken = closed(observed(take, ExactEquipmentChange.Outcome.APPLIED, 30, new UUID(3, 0)));
        item = item.apply(taken.observed()).apply(taken); home = home.equipmentSettled(taken);
        var returnVisit = visit(home, item, claim, true);
        var returning = returnVisit.prepare(home.appointments().get(returnVisit.duty()).duty(), home.lastOperationSequence() + 1);
        home = home.equipmentOpened(returnVisit.dutyRevision(), returning);
        var reserved = home.appointments().get(returnVisit.duty()).equipmentTransfer().orElseThrow().afterReturn().orElseThrow();
        assertEquals(reserved.activity().operation().sequence(), home.lastOperationSequence(), "successor IDs must be reserved before the native return");
        home = GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home));
        item = item.apply(returning);
        for (var outcome : List.of(ExactEquipmentChange.Outcome.AMBIGUOUS, ExactEquipmentChange.Outcome.APPLIED)) {
            var unclosed = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(item.apply(observed(returning, outcome, 31, new UUID(3, 1)))));
            assertTrue(unclosed.nativePending(), "an observed return still needs exact native closure after recovery");
            var producer = claim.operation().producer();
            var premature = new ExactEquipmentChange.Release(unclosed.owner(), new OwnerOperationId(producer,
                    OwnerOperationId.Kind.EQUIPMENT_RELEASE, unclosed.acceptedSequences().getOrDefault(producer, 0L) + 1), claim.operation());
            assertThrows(IllegalArgumentException.class, () -> unclosed.apply(premature),
                    "neither ambiguous nor APPLIED-but-unclosed return may release the held equipment");
        }
        var returned = closed(observed(returning, ExactEquipmentChange.Outcome.APPLIED, 31, new UUID(3, 1)));
        item = item.apply(returned.observed()).apply(returned); home = home.equipmentSettled(returned);
        var waiting = home.appointments().get(returnVisit.duty()).retirement().orElseThrow();
        assertEquals(reserved, waiting);
        var foreignRelease = new ResidentAuthorityChange.Release(new CanonicalOwnerId(new WorldId("test:foreign-retirement"), CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON),
                waiting.activity().operation(), waiting.activity().expectedGeneration(), waiting.activity().execution());
        assertThrows(IllegalArgumentException.class, () -> new GuardRecruitmentState.Retirement(reserved.loan(), foreignRelease, reserved.phase()));
        var staleContact = new GuardEquipmentVisit(returnVisit.target(), returnVisit.duty(), home.appointments().get(returnVisit.duty()).duty().revision(),
                returnVisit.kind(), returnVisit.equipmentOwner(), returnVisit.expectedItem(), returnVisit.equipmentRevision(), returnVisit.reservation(),
                returnVisit.actuation(), returnVisit.endpoint(), returnVisit.slot(), returnVisit.custody(), returnVisit.actorPosition(), returnVisit.tick());
        assertFalse(GUARD_RULES.admits(home, staleContact), "retirement fences even an addressed late service contact");
        var tooEarly = home; var beforeLoan = waiting; assertThrows(IllegalArgumentException.class, () -> tooEarly.retired(returnVisit.duty(), beforeLoan));
        assertTrue(ITEM_RULES.admits(item, waiting.loan())); item = item.apply(waiting.loan()); assertTrue(item.reservation().isEmpty());
        home = home.retirementAdvanced(returnVisit.duty(), waiting, GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY);
        assertTrue(ACTIVITY_RULES.admits(authority, waiting.activity())); authority = authority.opened(waiting.activity());
        assertFalse(authority.permitsActuation(claim.activity().successor()));
        var activity = new ResidentAuthorityChange.Checkpoint(waiting.activity(), ResidentAuthorityChange.Party.ACTIVITY, SECURITY);
        assertTrue(ACTIVITY_RULES.admits(authority, activity)); authority = authority.checkpointed(activity);
        assertFalse(ACTIVITY_RULES.completes(authority), "family completion is no positive physical fence");
        var physical = new ResidentAuthorityChange.Checkpoint(waiting.activity(), ResidentAuthorityChange.Party.PHYSICAL,
                new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON));
        assertTrue(ACTIVITY_RULES.admits(authority, physical)); authority = authority.checkpointed(physical).completed();
        assertTrue(authority.current().isEmpty());
        waiting = home.appointments().get(returnVisit.duty()).retirement().orElseThrow();
        var retired = new GuardRecruitmentEvent.Retired(returnVisit.duty(), waiting);
        home = GuardRecruitmentCodec.event(GuardRecruitmentCodec.event(retired)).apply(home);
        assertTrue(home.appointments().isEmpty()); assertEquals(SWORD, item.item());
        assertTrue(GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(home)).appointments().isEmpty());
    }
    private static GuardEquipmentVisit visit(GuardRecruitmentState state, ExactEquipmentState item, ExactEquipmentChange.Reserve claim, boolean returning) {
        var duty = state.appointments().values().iterator().next().duty();
        var example = transfer(item, claim, state.lastOperationSequence() + 1, returning);
        return new GuardEquipmentVisit(SECURITY, duty.id(), duty.revision(), returning ? PhysicalIntentKind.EQUIPMENT_RETURN : PhysicalIntentKind.EQUIPMENT_ISSUE, EQUIPMENT, item.item(), item.revision(),
                claim.operation(), example.actuation(), SOURCE, example.slot(), example.containerCustody(), example.visit().origin(), 0);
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
        var service = new EquipmentServiceRequest(new ServiceAccessDemand.Identity(ServiceAccessDemand.Kind.GUARD_EQUIPMENT, duty, PERSON, CONTAINER), 0);
        var visit = new EquipmentVisit(returning ? ActorContainerItemOrder.Direction.PLACE : ActorContainerItemOrder.Direction.TAKE, service,
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO));
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(CONTAINER), CONTAINER, ReferenceContainerCustody.PROVIDER_ID, 3, 0, 0,
                PhysicalCustodyLeaseStatus.ACQUIRED, null);
        return new ExactEquipmentChange.Transfer(EQUIPMENT, new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_TRANSFER, sequence),
                claim.operation(), state.revision(), state.item(), new ActorActuationId(new ActorBodyId(PERSON, 7), claim.activity().successor()), visit, SOURCE, slot, custody);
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
