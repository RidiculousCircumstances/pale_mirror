package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ClinicalOwnerState.*;

/** Races across actual state/stock/body boundaries; no mock of the decision under test. */
class ClinicalOwnerWorkTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:clinical-owner"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final List<ResidentProfile> PEOPLE = BOOT.settlements().getFirst().residents().stream().limit(2).map(value -> HumanPopulation.initialProfile(BOOT, value, 0)).toList();
    private static final SubjectId PATIENT = PEOPLE.getFirst().id(), CARER = PEOPLE.getLast().id(), JOB = new SubjectId("clinical:test"), LOT = new SubjectId("lot:bandage"), ACCOUNT = new SubjectId("custody:bandage");
    private static final ClinicalRules RULES = ClinicalRules.initial();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }
    private static final CanonicalOwnerId CLINIC = owner(CanonicalOwnerId.Kind.CLINICAL, HOME), STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final SurfaceAnchor PATIENT_AT = SurfaceAnchor.at(0, 70, 0), CARER_AT = SurfaceAnchor.at(1, 70, 0);
    private static ResidentAuthorityChange.Acquire admission(SubjectId actor) {
        return new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), new OwnerOperationId(CLINIC, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.CLINICAL_CARE, JOB, ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    }
    private static ResidentAuthorityState authority(SubjectId actor, boolean active) {
        var state = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), Map.of(CLINIC, Set.of(ActorActivityKind.CLINICAL_CARE)))
                .withInitialProfile(PEOPLE.stream().filter(person -> person.id().equals(actor)).findFirst().orElseThrow());
        return active ? state.opened(admission(actor)).completed() : state;
    }
    private static ClinicalWorkReview.Person person(SubjectId actor, boolean active, int health) {
        var at = actor.equals(PATIENT) ? PATIENT_AT : CARER_AT;
        var location = ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        location = health == 0 ? location.deadAt(location.body()) : location.withObserved(location.body(), new ActorCondition(ActorLifeStatus.ALIVE, FixedScalar.whole(health)));
        var body = new ActorBodyOwnerState(new ActorBodyState(owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor), location, FencedRecoveryState.empty()), Optional.empty());
        var vacancy = health == 0 ? Optional.<ActorBodyTravel.Vacancy>empty() : Optional.of(new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        return new ClinicalWorkReview.Person(authority(actor, active), body, Optional.empty(), vacancy);
    }
    private static ResourceStockState stock(String kind) {
        var lot = new ResourceLot(LOT, HOME, kind, 2, "earned:test", List.of());
        var account = new CustodyAccount(ACCOUNT, new ResourceCustody.Actor(CARER), Map.of(LOT, 2), Map.of(), Optional.of(new ActorItemSlot.Pocket(0)));
        return OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(Map.of(LOT, lot), Map.of(), Map.of(ACCOUNT, account), Map.of()), Map.of(CLINIC, Set.of(ActorActivityKind.CLINICAL_CARE)));
    }
    private static Session session(Phase phase, Optional<Stock> use, WorkProgress work) {
        var patient = new Participant(Role.PATIENT, admission(PATIENT), PATIENT_AT, PATIENT_AT, Optional.empty());
        var carer = new Participant(Role.CARER, admission(CARER), CARER_AT, CARER_AT, Optional.empty());
        return new Session(JOB, Map.of(PATIENT, patient, CARER, carer), PATIENT, CARER, phase, Optional.empty(), ACCOUNT, Map.of(LOT, 1), use, work, 1, 0);
    }
    private static ClinicalOwnerState state(Session session) {
        return new ClinicalOwnerState(CLINIC, 1, Set.of(PATIENT, CARER), Map.of(PATIENT, ClinicalWound.observed(PATIENT, FixedScalar.whole(12), FixedScalar.whole(20), 0)),
                Map.of(), Optional.of(session), 1, 0, 0);
    }
    private static ClinicalWorkReview.Input input(ResourceStockState stock, Map<SubjectId, ClinicalWorkReview.Person> people, Optional<ResourceStockChange> action, Set<ResidentAuthorityChange> rejected, long tick) {
        var economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.MEDICAL, Set.of(CARER))));
        return new ClinicalWorkReview.Input(people, stock, economy, Optional.empty(), action, false, rejected, tick);
    }
    private static Map<SubjectId, ClinicalWorkReview.Person> people(int health) { return Map.of(PATIENT, person(PATIENT, true, health), CARER, person(CARER, true, 20)); }
    private static ResourceStockChange.Borrow borrow() { return new ResourceStockChange.Borrow(STOCK, new OwnerOperationId(CLINIC, OwnerOperationId.Kind.RESOURCE_BORROW, 1), CLINIC, new
            ResidentAuthorityState.Grant(admission(CARER), admission(CARER).successor())); }
    private static ClinicalOwnerState review(ClinicalOwnerState state, ClinicalWorkReview.Input input) {
        return ClinicalWorkReview.review(state, RULES, input).map(change -> ClinicalOwnerCodec.event(ClinicalOwnerCodec.event(change)).apply(state)).orElse(state);
    }
    @Test void recoveredSupplyKeepsItsExactSourceWhenAnotherStockSourceAppears() {
        var container = new SubjectId("container:retained-dressing");
        var source = new SubjectId("custody:retained-dressing");
        var lot = new ResourceLot(LOT, HOME, RULES.bandage(), 2, "earned:test", List.of());
        var account = new CustodyAccount(source, new ResourceCustody.Container(container), Map.of(LOT, 2), Map.of());
        var resources = new FungibleResourceLedger(Map.of(LOT, lot), Map.of(), Map.of(source, account), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, resources, Map.of(CLINIC, Set.of(ActorActivityKind.CLINICAL_CARE)));
        var supply = new ActorContainerItemOrder(JOB, CARER, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(source, account.custody(), ACCOUNT, new ResourceCustody.Actor(CARER),
                        Optional.empty(), RULES.bandage(), Map.of(LOT, 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(container), CARER_AT, new ActorItemSlot.Pocket(0), 1, 1);
        var selected = session(Phase.TO_SUPPLY, Optional.empty(), WorkProgress.pending(1, 0));
        var retained = new Session(selected.id(), selected.participants(), PATIENT, CARER, selected.phase(), Optional.of(supply),
                ACCOUNT, selected.lots(), selected.stock(), selected.work(), selected.harmRevision(), selected.changedAt());
        var restored = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(state(retained)));
        assertEquals(retained, restored.session().orElseThrow());
        var another = new SubjectId("container:new-dressing"); var anotherLot = new SubjectId("lot:new-dressing");
        var extra = new ResourceLot(anotherLot, HOME, RULES.bandage(), 64, "earned:later", List.of());
        var anotherAccount = new CustodyAccount(new SubjectId("custody:new-dressing"), new ResourceCustody.Container(another),
                Map.of(anotherLot, 64), Map.of());
        var changedResources = new FungibleResourceLedger(Map.of(LOT, lot, anotherLot, extra), Map.of(),
                Map.of(source, account, anotherAccount.id(), anotherAccount), Map.of());
        var changedStock = OwnedStockFixtures.fresh(STOCK, changedResources, stock.controllers());
        var arrived = review(restored, input(changedStock, people(12), Optional.empty(), Set.of(), 1));
        assertEquals(Phase.TAKE, arrived.session().orElseThrow().phase());
        var borrowing = review(arrived, input(changedStock, people(12), Optional.empty(), Set.of(), 2));
        var resumed = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(borrowing)).session().orElseThrow();
        assertEquals(Optional.of(supply), resumed.supply(), "recovery and new stock cannot rerank the retained instruction");
        assertEquals(CARER_AT, resumed.station(CARER));
        assertEquals(ACCOUNT, resumed.account()); assertEquals(Map.of(LOT, 1), resumed.lots());
        assertInstanceOf(ResourceStockChange.Borrow.class, resumed.stock().orElseThrow().request());
        assertEquals(2, changedStock.resources().accounts().get(source).lotQuantities().get(LOT));
    }

    @Test void asynchronousStockPreparationKeepsItsContinuationAndOneActualDebitDressesOnlyOnce() {
        var stock = stock(RULES.bandage());
        var state = state(session(Phase.TREAT, Optional.empty(), WorkProgress.pending(1, 0).resume(0, 1000, 1)));
        state = review(state, input(stock, people(12), Optional.empty(), Set.of(), 1));
        assertTrue(state.session().orElseThrow().work().complete());
        state = review(state, input(stock, people(12), Optional.empty(), Set.of(), 2));
        var access = assertInstanceOf(ResourceStockChange.Borrow.class, state.session().orElseThrow().stock().orElseThrow().request(),
                "completed attendance must advance to the debit, rather than endlessly changing its evaluation tick");
        stock = stock.apply(access);
        assertEquals(state, review(state, input(stock, people(12), Optional.empty(), Set.of(), 10)), "PLANNING must retain its exact loan rather than restart forever");
        var actor = person(CARER, true, 20); var consume = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(CLINIC, OwnerOperationId.Kind.RESOURCE_CONSUME, 1), access,
                new ResourceStockColdChange.Actor(actor.body(), actor.vacancy().orElseThrow()), stock.resources().accounts().get(ACCOUNT), Map.of(LOT, 1));
        state = review(state, input(stock, people(12), Optional.of(consume), Set.of(), 10));
        state = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(state));
        var consumed = stock.apply(consume); var after = review(state, input(consumed, people(12), Optional.empty(), Set.of(), 11));
        assertEquals(1, consumed.resources().totalQuantity(HOME, RULES.bandage())); assertEquals(1, after.dressings());
        assertEquals(RULES.coverageUnits(), after.wounds().get(PATIENT).dressed());
        assertEquals(after, review(after, input(consumed, people(12), Optional.of(consume), Set.of(), 12)));
        assertEquals(1, consumed.apply(consume).resources().totalQuantity(HOME, RULES.bandage()), "replayed input must never debit another bandage");
    }
    @Test void appliedDebitSettlesAfterCarerDeathAndRecoveryWithoutSpendingAgainOrRestartingWork() {
        var access = borrow(); var stock = stock(RULES.bandage()).apply(access);
        var carer = person(CARER, true, 20);
        var consume = new ResourceStockColdChange.Consume(STOCK, new OwnerOperationId(CLINIC, OwnerOperationId.Kind.RESOURCE_CONSUME, 1),
                access, new ResourceStockColdChange.Actor(carer.body(), carer.vacancy().orElseThrow()),
                stock.resources().accounts().get(ACCOUNT), Map.of(LOT, 1));
        var waiting = state(session(Phase.TREAT, Optional.of(new Stock(access)), new WorkProgress(1000, 1000, 0, 0, 0)));
        waiting = review(waiting, input(stock, people(12), Optional.of(consume), Set.of(), 1));
        assertEquals(consume, waiting.session().orElseThrow().stock().orElseThrow().request());
        var charged = stock.apply(consume); // Resource owner committed before the clinical owner saw its result.
        var deadBody = person(CARER, true, 0);
        var deadAuthority = deadBody.authority().died(new ResidentDeathNotice(deadBody.authority().owner(), deadBody.body().body().owner(),
                1, new ActorBodyId(CARER, 1)));
        var deadCarer = new ClinicalWorkReview.Person(deadAuthority, deadBody.body(), Optional.empty(), Optional.empty());
        var afterDeath = Map.of(PATIENT, person(PATIENT, true, 12), CARER, deadCarer);
        var restored = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(waiting));
        var settled = review(restored, input(charged, afterDeath, Optional.empty(), Set.of(), 2));
        assertEquals(Phase.CLEARING, settled.session().orElseThrow().phase());
        assertEquals(1, settled.dressings());
        var release = assertInstanceOf(ResourceStockChange.Release.class, settled.session().orElseThrow().stock().orElseThrow().request());
        assertEquals(1, charged.resources().totalQuantity(HOME, RULES.bandage()));
        var repeated = review(settled, input(charged, afterDeath, Optional.of(consume), Set.of(), 3));
        assertEquals(1, repeated.dressings());
        assertEquals(1, charged.apply(consume).resources().totalQuantity(HOME, RULES.bandage()));
        var released = charged.apply(release);
        var clearing = review(repeated, input(released, afterDeath, Optional.empty(), Set.of(), 4));
        var finishing = review(clearing, input(released, afterDeath, Optional.empty(), Set.of(), 5));
        assertEquals(Phase.RELEASING, finishing.session().orElseThrow().phase());
        var patient = afterDeath.get(PATIENT);
        var patientRelease = assertInstanceOf(ResidentAuthorityChange.Release.class,
                finishing.session().orElseThrow().participant(PATIENT).release().orElseThrow());
        var relinquishing = patient.authority().opened(patientRelease)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(patientRelease, ResidentAuthorityChange.Party.ACTIVITY, CLINIC))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(patientRelease, ResidentAuthorityChange.Party.PHYSICAL, patient.body().body().owner()));
        var detached = new ClinicalWorkReview.Person(relinquishing.completed(), patient.body(), patient.arrival(), patient.vacancy());
        var complete = review(finishing, input(released, Map.of(PATIENT, detached, CARER, deadCarer), Optional.empty(), Set.of(), 6));
        assertTrue(complete.session().isEmpty()); assertEquals(1, complete.dressings());
        assertFalse(deadCarer.alive()); assertTrue(deadAuthority.current().isEmpty());
        assertEquals(ActorLifeStatus.DEAD, deadCarer.body().body().location().condition().status());
        assertEquals(1, released.resources().totalQuantity(HOME, RULES.bandage()));
    }

    @Test void newInjuryOrDeathBeforeTheDebitReleasesTheLoanWithoutApplyingAnOldDressing() {
        var access = borrow(); var stock = stock(RULES.bandage()).apply(access);
        var state = state(session(Phase.TREAT, Optional.of(new Stock(access)), new WorkProgress(1000, 1000, 0, 0, 0)));
        for (int health : List.of(10, 0)) {
            var after = review(state, input(stock, people(health), Optional.empty(), Set.of(), 10));
            assertInstanceOf(ResourceStockChange.Release.class, after.session().orElseThrow().stock().orElseThrow().request());
            assertEquals(0, after.dressings()); assertEquals(2, stock.resources().totalQuantity(HOME, RULES.bandage()));
            if (health == 0) { assertFalse(after.wounds().containsKey(PATIENT)); assertFalse(after.recovery().containsKey(PATIENT)); }
            else assertEquals(2, after.wounds().get(PATIENT).harmRevision());
        }
    }
    @Test void failedHalfAdmissionCannotForgetTheOtherInFlightAcquire() {
        var state = state(session(Phase.ADMITTING, Optional.empty(), WorkProgress.pending(160, 0)));
        var inFlight = Map.of(PATIENT, person(PATIENT, false, 12), CARER, person(CARER, false, 20));
        var unchanged = review(state, input(stock(RULES.bandage()), inFlight, Optional.empty(), Set.of(admission(PATIENT)), 10));
        assertEquals(Phase.ADMITTING, unchanged.session().orElseThrow().phase(), "a late successful carer grant must still have a retained participant to release it");
        var resolved = review(unchanged, input(stock(RULES.bandage()), people(12), Optional.empty(), Set.of(admission(PATIENT)), 11));
        assertEquals(Phase.CLEARING, resolved.session().orElseThrow().phase());
    }
    @Test void anInterruptedProcedureNeverCreditsMoreThanItsLastAttendedLease() {
        var state = state(session(Phase.TREAT, Optional.empty(), WorkProgress.pending(200, 0).resume(0, 1000, 20)));
        var interrupted = Map.of(PATIENT, person(PATIENT, false, 12), CARER, person(CARER, true, 20));
        var after = review(state, input(stock(RULES.bandage()), interrupted, Optional.empty(), Set.of(), 100));
        assertEquals(20_000, after.session().orElseThrow().work().completedMilliWork());
        assertFalse(after.session().orElseThrow().work().running()); assertEquals(0, after.dressings());
    }
    @Test void reserveDemandSubtractsRealPersonalStockAndForgedRoleDeclarationsAreRejected() {
        var state = state(session(Phase.TREAT, Optional.empty(), WorkProgress.pending(200, 0)));
        assertEquals(1, OwnedClinicalDemand.bandages(RULES, state, PEOPLE, stock(RULES.bandage())), "two wound dressings plus one buffer less two carried bandages");
        var invalid = new Participant(Role.PATIENT, admission(CARER), CARER_AT, CARER_AT, Optional.empty());
        var valid = state.session().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> new Session(JOB, Map.of(PATIENT, valid.participant(PATIENT), CARER, invalid), PATIENT, CARER,
                Phase.TREAT, Optional.empty(), ACCOUNT, Map.of(LOT, 1), Optional.empty(), valid.work(), 1, 0));
    }
}
