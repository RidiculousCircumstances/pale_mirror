package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
    private static ClinicalWorkReview.Person hotPerson(SubjectId actor, SurfaceAnchor station) {
        var source = person(actor, true, actor.equals(PATIENT) ? 12 : 20); var owner = source.body().body().owner();
        var original = source.body().body();
        var body = new ActorBodyOwnerState(new ActorBodyState(owner, original.location().withBody(station.standingBody()), original.recovery()), Optional.empty());
        var id = new ActorBodyId(actor, 1);
        body = body.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Prepared(id)), BOOT.bounds());
        var at = body.body().location();
        body = body.apply(new ActorBodyOwnerEvent(owner, UUID.randomUUID(), body.sequence(), new ActorBodyOwnerEvent.Observed(
                new ActorBodyPresent(id, at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), BOOT.bounds());
        var permit = new ActorActuationId(id, source.authority().current().orElseThrow().execution());
        return new ClinicalWorkReview.Person(source.authority(), body, Optional.of(new ActorStationArrival(new ActorHotObservation(permit, body.sequence()), station)), Optional.empty());
    }
    @Test void woundRecoveryAdvancesOnlyAfterItsExactBodyAcknowledgementAndCannotHealTwice() {
        var patient = person(PATIENT, false, 12);
        var initial = new ClinicalOwnerState(CLINIC, 1, Set.of(PATIENT, CARER),
                Map.of(PATIENT, ClinicalWound.observed(PATIENT, FixedScalar.whole(12), FixedScalar.whole(20), 0)), Map.of(), Optional.empty(), 0, 0, 0);
        var participants = Map.of(PATIENT, patient, CARER, person(CARER, false, 20));
        var waiting = review(initial, input(stock(RULES.bandage()), participants, Optional.empty(), Set.of(), RULES.reviewTicks()));
        var recovery = waiting.recovery().get(PATIENT); assertNotNull(recovery);
        assertTrue(recovery.after().compareTo(recovery.before()) > 0);
        assertEquals(initial.wounds(), waiting.wounds(), "a proposed health change cannot credit the wound clock");
        waiting = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(waiting));
        var event = new ActorBodyOwnerEvent(patient.body().body().owner(), BodyOperationIdentity.of(recovery.target(), recovery.operation()),
                patient.body().sequence(), new ActorBodyOwnerEvent.ColdRecovered(recovery, patient.vacancy().orElseThrow()));
        var body = patient.body().apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(event)), BOOT.bounds());
        body = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(body));
        assertEquals(recovery.after(), body.body().location().condition().health()); assertSame(body, body.apply(event, BOOT.bounds()));
        var acknowledged = new ClinicalWorkReview.Person(patient.authority(), body, Optional.empty(), patient.vacancy());
        var confirmedPeople = Map.of(PATIENT, acknowledged, CARER, participants.get(CARER));
        var confirmed = review(waiting, input(stock(RULES.bandage()), confirmedPeople, Optional.empty(), Set.of(), recovery.throughTick()));
        confirmed = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(confirmed));
        assertTrue(confirmed.recovery().isEmpty()); assertEquals(recovery.throughTick(), confirmed.wounds().get(PATIENT).evaluatedAt());
        assertEquals(recovery.after().raw(), confirmed.wounds().get(PATIENT).observedHealth());
        var repeated = review(confirmed, input(stock(RULES.bandage()), confirmedPeople, Optional.empty(), Set.of(), recovery.throughTick()));
        assertEquals(confirmed.wounds(), repeated.wounds()); assertTrue(repeated.recovery().isEmpty()); assertEquals(0, repeated.dressings());
    }
    @Test void hotCareNeedsBothExactArrivalWitnessesAndDistinctNearbyStationsBeforeAttendance() {
        var patient = hotPerson(PATIENT, PATIENT_AT); var carer = hotPerson(CARER, CARER_AT);
        var current = Map.of(PATIENT, patient, CARER, carer);
        var session = session(Phase.TO_PATIENT, Optional.empty(), WorkProgress.pending(200, 0));
        var original = state(session); var supplies = stock(RULES.bandage());
        assertTrue(ClinicalWorkReview.contact(session, input(supplies, current, Optional.empty(), Set.of(), 0)));
        var admitted = review(original, input(supplies, current, Optional.empty(), Set.of(), 0));
        assertEquals(Phase.TREAT, admitted.session().orElseThrow().phase()); assertEquals(0, admitted.dressings());
        var attending = review(admitted, input(supplies, current, Optional.empty(), Set.of(), 0));
        assertTrue(attending.session().orElseThrow().work().running());
        assertEquals(0, attending.session().orElseThrow().work().completedAt(0));
        for (var actor : List.of(PATIENT, CARER)) {
            var person = current.get(actor); var witness = person.arrival().orElseThrow(); var permit = witness.observation().actuation();
            var execution = permit.execution();
            var foreignExecution = new ActorActuationId(permit.body(), new ActorExecutionId(actor, execution.activityKind(), execution.activityOwnerId(), execution.generation() + 1));
            var invalid = List.of(Optional.<ActorStationArrival>empty(),
                    Optional.of(new ActorStationArrival(new ActorHotObservation(permit, person.body().sequence() - 1), witness.station())),
                    Optional.of(new ActorStationArrival(new ActorHotObservation(new ActorActuationId(new ActorBodyId(actor, 2), execution), person.body().sequence()), witness.station())),
                    Optional.of(new ActorStationArrival(new ActorHotObservation(foreignExecution, person.body().sequence()), witness.station())),
                    Optional.of(new ActorStationArrival(witness.observation(), witness.station().offset(1, 0, 0))));
            for (var arrival : invalid) {
                var people = new HashMap<>(current); people.put(actor, new ClinicalWorkReview.Person(person.authority(), person.body(), arrival, Optional.empty()));
                var input = input(supplies, people, Optional.empty(), Set.of(), 0);
                assertFalse(ClinicalWorkReview.contact(session, input));
                var refused = review(original, input); assertEquals(Phase.TO_PATIENT, refused.session().orElseThrow().phase());
                assertFalse(refused.session().orElseThrow().work().running()); assertTrue(refused.session().orElseThrow().stock().isEmpty()); assertEquals(0, refused.dressings());
            }
        }
        for (var station : List.of(PATIENT_AT, PATIENT_AT.offset(3, 0, 0))) {
            var shifted = new Participant(Role.CARER, admission(CARER), station, station, Optional.empty());
            var wrongContact = new Session(JOB, Map.of(PATIENT, session.participant(PATIENT), CARER, shifted), PATIENT, CARER,
                    session.phase(), session.supply(), session.account(), session.lots(), session.stock(), session.work(), session.harmRevision(), 0);
            var people = Map.of(PATIENT, patient, CARER, hotPerson(CARER, station));
            assertFalse(ClinicalWorkReview.contact(wrongContact, input(supplies, people, Optional.empty(), Set.of(), 0)), "coincident or distant participants cannot prove care contact");
            assertEquals(Phase.TO_PATIENT, review(state(wrongContact), input(supplies, people, Optional.empty(), Set.of(), 0)).session().orElseThrow().phase());
        }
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

    @ParameterizedTest @EnumSource(Role.class)
    void nativeDressingAfterParticipantDeathWaitsForItsExactClosedReceiptWithoutResurrection(Role killed) {
        var access = borrow(); var patient = hotPerson(PATIENT, PATIENT_AT); var carer = hotPerson(CARER, CARER_AT);
        var participants = Map.of(PATIENT, patient, CARER, carer);
        var binding = new PhysicalStackBinding(new SubjectId("binding:native-bandages"), ACCOUNT,
                new PhysicalStackAddress.ActorPocket(CARER, ActorBodyId.entityId(BOOT.worldId(), CARER), 0), 1,
                RULES.bandage(), Map.of(LOT, 2), Map.of());
        var resources = stock(RULES.bandage()).resources().rebind(ACCOUNT, 1, List.of(binding));
        var stock = OwnedStockFixtures.fresh(STOCK, resources, Map.of(CLINIC, Set.of(ActorActivityKind.CLINICAL_CARE))).apply(access);
        var consume = new ResourceStockChange.Consume(STOCK, new OwnerOperationId(CLINIC, OwnerOperationId.Kind.RESOURCE_CONSUME, 1),
                access, carer.arrival().orElseThrow().observation().actuation(), binding, Map.of(LOT, 1));
        var waiting = state(session(Phase.TREAT, Optional.of(new Stock(access)), new WorkProgress(1000, 1000, 0, 0, 0)));
        waiting = review(waiting, input(stock, participants, Optional.of(consume), Set.of(), 1));
        assertEquals(consume, waiting.session().orElseThrow().stock().orElseThrow().request());
        stock = stock.apply(consume);
        var victim = killed == Role.PATIENT ? PATIENT : CARER; var original = participants.get(victim); var at = original.body().body().location();
        var death = new ActorBodyDied(new ActorBodyId(victim, 1), at.body(), at.condition().health(), Optional.empty(),
                original.authority().current().map(ResidentAuthorityState.Grant::execution), "test:pending-native-dressing");
        var body = original.body().apply(new ActorBodyOwnerEvent(original.body().body().owner(), UUID.randomUUID(), original.body().sequence(),
                new ActorBodyOwnerEvent.Observed(death)), BOOT.bounds());
        var authority = original.authority().died(new ResidentDeathNotice(original.authority().owner(), body.body().owner(), body.sequence(), death.body()));
        var dead = new ClinicalWorkReview.Person(authority, body, Optional.empty(), Optional.empty());
        var afterDeath = new HashMap<>(participants); afterDeath.put(victim, dead);
        waiting = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(waiting));
        var retained = review(waiting, input(stock, afterDeath, Optional.empty(), Set.of(), 2));
        assertEquals(consume, retained.session().orElseThrow().stock().orElseThrow().request()); assertEquals(0, retained.dressings());
        var publisher = consume.physicalPublisher(); var ticket = UUID.randomUUID(); var fingerprint = "c".repeat(64);
        var outcomeId = new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_OUTCOME, 1);
        var uncertain = new ResourceStockChange.Observed(consume, outcomeId, ResourceStockChange.Outcome.AMBIGUOUS, List.of(), List.of(), ticket, fingerprint);
        stock = stock.apply(uncertain);
        retained = review(retained, input(stock, afterDeath, Optional.empty(), Set.of(), 2));
        assertEquals(consume, retained.session().orElseThrow().stock().orElseThrow().request()); assertEquals(0, retained.dressings());
        assertEquals(2, stock.resources().totalQuantity(HOME, RULES.bandage()));
        var applied = new ResourceStockChange.Observed(consume, outcomeId, ResourceStockChange.Outcome.APPLIED, consume.remaining(), List.of(), ticket, fingerprint);
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(applied)));
        retained = ClinicalOwnerCodec.snapshot(ClinicalOwnerCodec.snapshot(review(retained, input(stock, afterDeath, Optional.empty(), Set.of(), 2))));
        assertEquals(consume, retained.session().orElseThrow().stock().orElseThrow().request(), "a positive native debit is not its terminal closure");
        assertEquals(0, retained.dressings()); assertEquals(1, stock.resources().totalQuantity(HOME, RULES.bandage()));
        var closed = new ResourceStockChange.Closed(applied, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_CLOSED, 1));
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(closed)));
        var settled = review(retained, input(stock, afterDeath, Optional.empty(), Set.of(), 3));
        assertEquals(Phase.CLEARING, settled.session().orElseThrow().phase());
        assertEquals(killed == Role.PATIENT ? 0 : 1, settled.dressings());
        if (killed == Role.PATIENT) { assertFalse(settled.wounds().containsKey(PATIENT)); assertFalse(settled.recovery().containsKey(PATIENT)); }
        else assertEquals(RULES.coverageUnits(), settled.wounds().get(PATIENT).dressed());
        var release = assertInstanceOf(ResourceStockChange.Release.class, settled.session().orElseThrow().stock().orElseThrow().request());
        assertEquals(access, release.access()); stock = stock.apply(release);
        var clearing = review(settled, input(stock, afterDeath, Optional.empty(), Set.of(), 4));
        var finishing = review(clearing, input(stock, afterDeath, Optional.empty(), Set.of(), 5));
        assertEquals(Phase.RELEASING, finishing.session().orElseThrow().phase());
        var survivor = killed == Role.PATIENT ? CARER : PATIENT; var living = afterDeath.get(survivor);
        var relinquish = finishing.session().orElseThrow().participant(survivor).release().orElseThrow();
        var relinquishing = living.authority().opened(relinquish)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(relinquish, ResidentAuthorityChange.Party.ACTIVITY, CLINIC))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(relinquish, ResidentAuthorityChange.Party.PHYSICAL, living.body().body().owner())).completed();
        afterDeath.put(survivor, new ClinicalWorkReview.Person(relinquishing, living.body(), living.arrival(), living.vacancy()));
        var complete = review(finishing, input(stock, afterDeath, Optional.of(consume), Set.of(), 6));
        assertTrue(complete.session().isEmpty()); assertEquals(settled.dressings(), complete.dressings());
        assertSame(stock, stock.apply(consume)); assertEquals(1, stock.resources().totalQuantity(HOME, RULES.bandage()));
        assertFalse(dead.alive()); assertTrue(dead.authority().current().isEmpty());
        assertEquals(ActorLifeStatus.DEAD, dead.body().body().location().condition().status());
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
        var currentRules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var recipe = currentRules.production().require(new ProductionRecipe.Id("pale_mirror:bandages"));
        assertTrue(currentRules.initialSettlementStocks().stream().noneMatch(value -> value.itemKind().equals(currentRules.clinical().bandage())));
        assertEquals(4, recipe.product().quantity()); assertEquals(1, recipe.ingredients().getFirst().quantity()); assertFalse(recipe.requiresCombustion());
        var one = state.session().orElseThrow().participant(PATIENT);
        assertThrows(IllegalArgumentException.class, () -> new Session(JOB, Map.of(PATIENT, one), PATIENT, PATIENT,
                Phase.TREAT, Optional.empty(), ACCOUNT, Map.of(LOT, 1), Optional.empty(), state.session().orElseThrow().work(), 1, 0));
        var invalid = new Participant(Role.PATIENT, admission(CARER), CARER_AT, CARER_AT, Optional.empty());
        var valid = state.session().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> new Session(JOB, Map.of(PATIENT, valid.participant(PATIENT), CARER, invalid), PATIENT, CARER,
                Phase.TREAT, Optional.empty(), ACCOUNT, Map.of(LOT, 1), Optional.empty(), valid.work(), 1, 0));
    }
}
