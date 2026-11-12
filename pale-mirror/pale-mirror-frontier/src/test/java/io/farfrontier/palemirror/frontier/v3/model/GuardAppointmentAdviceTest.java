package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.clinical.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardAppointmentAdviceTest {
    private static final class Base { static final FrontierWorldState STATE = initial(); }
    private static FrontierWorldState initial() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:guard-appointment-proof"), 139,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35")));
        var home = state.bootstrap().settlements().getFirst().id();
        var selected = state.humanPopulation().residentsIn(home).stream().sorted(Comparator.comparing(ResidentProfile::id)).limit(2).toList();
        var guards = new LinkedHashMap<SubjectId, Integer>(); var medical = new LinkedHashMap<SubjectId, Integer>();
        var depot = FrontierWorldState.depotId(home); var station = ResourceStorageAccess.at(state, depot).endpoint().station();
        for (var resident : selected) {
            var capabilities = new EnumMap<>(resident.capabilities());
            capabilities.put(HumanCapability.SECURITY, 50); capabilities.put(HumanCapability.MEDICINE, 50);
            capabilities.put(HumanCapability.INDUSTRY, 50); capabilities.put(HumanCapability.AGRICULTURE, 50);
            state = state.withHumanPopulation(state.humanPopulation().withProfile(resident.withCapabilities(capabilities)));
            guards.put(resident.id(), 2); medical.put(resident.id(), 1);
            state = state.withActorBody(resident.id(), station.standingBody());
            var item = new ExactItemStack(new SubjectId("item:appointment/" + resident.id().value().replace(':', '-')), home,
                    "minecraft:iron_sword", 1, new InventoryCustody.ContainerSlot(depot, state.inventory().firstFreeSlot(depot).orElseThrow()), new ItemCondition(250, 0));
            state = state.withInventory(state.inventory().store(item));
        }
        return state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home,
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.GUARD, guards, ResidentWorkKind.MEDICAL, medical), Map.of())));
    }
    private static SubjectId home(FrontierWorldState state) { return state.bootstrap().settlements().getFirst().id(); }
    private static ScheduledAction action(FrontierWorldState state) { return GuardContinuation.review(home(state), 0); }
    private static ScheduledAdvisory.Completion<FrontierWorldState> prepare(FrontierWorldState state) {
        return prepare(state, 0);
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> prepare(FrontierWorldState state, long at) {
        return FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner().advice(state, action(state), new SimInstant(at)).orElseThrow().prepare();
    }
    private static FrontierWorldState patient(FrontierWorldState state, SubjectId actor) {
        var location = state.actorLocations().get(actor);
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(ImmutableLookupMap.withEntry(state.actorLocations(), actor,
                location.withObserved(location.body(), location.condition().withHealth(FixedScalar.whole(12))))));
        state = ClinicalTransitions.apply(state, actor, new ClinicalEvent.Vitality(actor, Optional.empty(), 1), 1);
        var id = new SubjectId("clinical:appointment/" + actor.value().replace(':', '-'));
        var execution = state.actorExecutions().next(actor, ActorActivityKind.CLINICAL_CARE, id);
        var task = new ClinicalTask(id, state.humanPopulation().resident(actor).settlementId(), actor, execution, ClinicalTask.Role.PATIENT,
                ClinicalTask.Phase.SELECT, 1, location.supportingSurface(), Optional.empty(), Optional.empty(), 1);
        return ClinicalTransitions.apply(state, id, new ClinicalEvent.Started(task), 1);
    }
    @Test void preparedGuardPriorityRejectsWithdrawnWeaponsAndIgnoresForeignStock() throws Exception {
        var state = Base.STATE;
        var actor = SettlementWorkPolicy.permissions(state, home(state)).workers(ResidentWorkKind.GUARD).stream().sorted().findFirst().orElseThrow();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home(state), new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(actor, 1), ResidentWorkKind.PRODUCTION, Map.of(actor, 2)), Map.of())));
        var resident = state.humanPopulation().resident(actor);
        var priority = ResidentWorkComposition.SELECTION.readPreference(state, resident, ResidentWorkKind.PRODUCTION, 0).orElseThrow();
        assertFalse(priority.preferred());
        var taken = state;
        for (var item : ExactItemReadIndex.stored(state.inventory(), home(state)))
            if (GuardEquipment.RECRUITMENT_REQUIREMENTS.serviceable(state.bootstrap().ruleset().tools(), item))
                taken = taken.withInventory(taken.inventory().moveObservedItem(item.id(), item.custody(), new InventoryCustody.Actor(actor)));
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("guard priority restarted navigation"); })) {
            assertFalse(priority.current(taken, 1));
            var absence = ResidentWorkComposition.SELECTION.readPreference(taken, resident, ResidentWorkKind.PRODUCTION, 1).orElseThrow();
            assertTrue(absence.preferred());
            assertFalse(absence.current(state, 1), "restored weapons reopen the negative opportunity");
            var foreign = state.bootstrap().settlements().getLast().id(); var depot = FrontierWorldState.depotId(foreign);
            var sword = new ExactItemStack(new SubjectId("item:foreign-guard-priority"), foreign, "minecraft:iron_sword", 1,
                    new InventoryCustody.ContainerSlot(depot, state.inventory().firstFreeSlot(depot).orElseThrow()), new ItemCondition(250, 0));
            assertTrue(priority.current(state.withInventory(state.inventory().store(sword)), 1));
        }
    }
    @Test void aNewLocalTaskInvalidatesTheGuardAppointmentButForeignTasksDoNot() throws Exception {
        var state = Base.STATE; var guards = SettlementWorkPolicy.permissions(state, home(state)).workers(ResidentWorkKind.GUARD);
        var priority = new LinkedHashMap<SubjectId, Integer>(); var agriculture = new LinkedHashMap<SubjectId, Integer>();
        var production = new LinkedHashMap<SubjectId, Integer>();
        for (var actor : guards) { priority.put(actor, 3); production.put(actor, 1); agriculture.put(actor, 2); }
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home(state), new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, priority, ResidentWorkKind.PRODUCTION, production, ResidentWorkKind.AGRICULTURE, agriculture), Map.of())));
        state = material(state, home(state), FrontierWorldState.depotId(home(state)), ContainerSectionId.STOCK, 3, "task-input");
        var completed = prepare(state); var foreign = state.bootstrap().settlements().getLast().id();
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("task absence was reranked on the writer"); })) {
            assertInstanceOf(ScheduledPreparation.Ready.class, completed.revalidate(addProductionTask(state, foreign), new SimInstant(1)).orElseThrow());
            assertTrue(completed.revalidate(addProductionTask(state, home(state)), new SimInstant(1)).isEmpty());
            var requestedHome = home(state);
            var site = state.resourceSiteDescriptors().values().stream().filter(value -> value.settlementId().equals(requestedHome)).findFirst().orElseThrow();
            var objective = new StrategicObjective(new SubjectId("objective:appointment-field"), home(state), StrategicObjectiveKind.SETTLEMENT_HARVEST_RESOURCE_SITE,
                    Optional.empty(), Optional.of(site.id()), 1, StrategicObjectiveStatus.ACTIVE);
            var task = new StrategicTask(new SubjectId("task:appointment-field"), objective.id(), home(state), StrategicTaskKind.HARVEST_RESOURCE_SITE,
                    Optional.empty(), Optional.of(site.id()), List.of(StrategicTaskRequirement.ACTIVE_FARM, StrategicTaskRequirement.AVAILABLE_FARMER,
                            StrategicTaskRequirement.FREE_DEPOT_SLOT), List.of(), StrategicTaskStatus.PENDING);
            var changed = state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
            assertTrue(completed.revalidate(changed, new SimInstant(1)).isEmpty());
        }
    }
    private static FrontierWorldState addProductionTask(FrontierWorldState state, SubjectId owner) {
        var objective = new StrategicObjective(new SubjectId("objective:appointment-production"), owner, StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD,
                Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        var task = new StrategicTask(new SubjectId("task:appointment-production"), objective.id(), owner, StrategicTaskKind.PRODUCE_AT_STATION,
                Optional.empty(), List.of(StrategicTaskRequirement.ACTIVE_PRODUCTION_FACILITY, StrategicTaskRequirement.AVAILABLE_PRODUCTION_INPUT), List.of(), StrategicTaskStatus.PENDING);
        return state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
    }
    @Test void productionWithoutMaterialsDoesNotRequireExactGuardPreparationAndNewInputReopensIt() throws Exception {
        var state = withoutInitialWheat(Base.STATE); var permission = SettlementWorkPolicy.permissions(state, home(state));
        var guards = new LinkedHashMap<SubjectId, Integer>(); var production = new LinkedHashMap<SubjectId, Integer>();
        for (var actor : permission.workers(ResidentWorkKind.GUARD)) { guards.put(actor, 2); production.put(actor, 1); }
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home(state), new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, guards, ResidentWorkKind.PRODUCTION, production), Map.of())));
        state = addProductionTask(state, home(state));
        var completed = prepare(state);
        var foreign = state.bootstrap().settlements().getLast().id();
        var foreignStock = material(state, foreign, FrontierWorldState.depotId(foreign), ContainerSectionId.STOCK, 3, "foreign-input");
        var ownStock = material(state, home(state), FrontierWorldState.depotId(home(state)), ContainerSectionId.STOCK, 3, "own-input");
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("material refusal reran production routes"); })) {
            var ready = assertInstanceOf(ScheduledPreparation.Ready.class, completed.revalidate(foreignStock, new SimInstant(1)).orElseThrow());
            assertEquals(1, ready.prepare().get().stream().filter(event -> event.payload() instanceof GuardDutyEvent.Appointed).count());
            assertTrue(completed.revalidate(ownStock, new SimInstant(1)).isEmpty(), "new raw material must revoke the sufficient refusal");
        }
    }
    @Test void taskBackedBakingKeepsItsSelectedInputsAndCapacityWithoutWriterDiscovery() throws Exception {
        var state = withoutInitialFood(Base.STATE); var owner = home(state);
        var guards = SettlementWorkPolicy.permissions(state, owner).workers(ResidentWorkKind.GUARD).stream().sorted().toList();
        var first = guards.getFirst(); var second = guards.getLast();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(owner, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(first, 2, second, 2), ResidentWorkKind.PRODUCTION, Map.of(first, 1)), Map.of())));
        state = addProductionTask(state, owner); state = AcceptedEconomyFixture.publish(state, owner, 0);
        assertTrue(state.bootstrap().ruleset().goodsTrade().supplyPlanning().economics().isPresent());
        assertTrue(ProductionStockDemand.read(state, owner, SettlementFoodPolicy.BREAD, 0).requested(), "the published economy really requests baking");
        var task = state.strategicPlans().tasks().get(new SubjectId("task:appointment-production"));
        var proposed = ProductionProcess.planStart(state, ProductionProcess.start(task, 0), 0).stream().map(ProposedEvent::payload)
                .filter(ProductionStarted.class::isInstance).map(ProductionStarted.class::cast).findFirst().orElseThrow().job();
        // Read-only priority inspection consumes completed geometry evidence;
        // the actual production planner above establishes that evidence first.
        var calculation = ResidentWorkComposition.SELECTION.preparePreference(state, state.humanPopulation().resident(first), ResidentWorkKind.GUARD, 0);
        boolean done = false;
        try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> false)) {
            for (int portion = 0; portion < 32 && !done; portion++) {
                done = calculation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1));
                if (!done) assertThrows(IllegalStateException.class, calculation::result);
            }
        }
        assertTrue(done, "the actual bakery family must finish without restarting its selected task after CPU yields");
        var preference = calculation.result().orElseThrow();
        assertFalse(preference.preferred());
        var completed = prepare(state);
        var receiver = StationWorkStorage.destination(proposed);
        assertNotEquals(StationWorkStorage.source(proposed), receiver, "this case tests output capacity without freeing its source");
        var full = state.inventory();
        while (full.firstFreeSlot(receiver).isPresent()) {
            int slot = full.firstFreeSlot(receiver).orElseThrow();
            full = full.store(new ExactItemStack(new SubjectId("item:appointment-full-" + slot), owner, "minecraft:stone", 64,
                    new InventoryCustody.ContainerSlot(receiver, slot)));
        }
        var filled = state.withInventory(full); var noWheat = withoutInitialWheat(state);
        var demand = ProductionStockDemand.read(state, owner, SettlementFoodPolicy.BREAD, 0);
        var stocked = stock(state, owner, receiver, ContainerSectionId.STOCK, FoodCatalog.BREAD,
                Math.toIntExact(Math.addExact(demand.target(), demand.outgoing())), "satisfied-bread-demand");
        var foreign = state.bootstrap().settlements().getLast().residents().getFirst().id();
        var unrelated = state.withActorBody(foreign, state.actorLocations().get(foreign).body().offset(1, 0, 0));
        var satisfied = ResidentWorkComposition.SELECTION.readPreference(stocked, stocked.humanPopulation().resident(first), ResidentWorkKind.GUARD, 1).orElseThrow();
        assertTrue(satisfied.preferred(), "a pending but satisfied bread task is a complete negative opportunity");
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("baking priority restarted route discovery on writer"); })) {
            assertTrue(preference.current(unrelated, 1));
            assertEquals(second, appointedActor(assertInstanceOf(ScheduledPreparation.Ready.class, completed.revalidate(unrelated, new SimInstant(1)).orElseThrow())));
            assertFalse(preference.current(noWheat, 1), "a selected ingredient disappearing revokes the witness");
            assertFalse(preference.current(filled, 1), "filled selected output cannot inherit old capacity");
            assertFalse(preference.current(stocked, 1), "satisfied economic demand cannot keep an old production preference");
            assertFalse(satisfied.current(state, 1), "new unmet demand reopens the task-backed negative answer");
            assertFalse(preference.current(state, state.companies().goodsTrade().participants().economicState(owner).accepted().orElseThrow().reviewAtTick()));
        }
    }
    @Test void productionRefusalIncludesStationInputAndCompanyOwnedMaterial() {
        var state = withoutInitialWheat(Base.STATE); var actor = SettlementWorkPolicy.permissions(state, home(state)).workers(ResidentWorkKind.GUARD).stream().sorted().findFirst().orElseThrow();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home(state), new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(actor, 2), ResidentWorkKind.PRODUCTION, Map.of(actor, 1)), Map.of())));
        state = addProductionTask(state, home(state));
        var resident = state.humanPopulation().resident(actor);
        var before = ResidentWorkComposition.SELECTION.readPreference(state, resident, ResidentWorkKind.GUARD, 0).orElseThrow();
        assertTrue(before.preferred());
        var owner = home(state);
        var baking = BakeryRecipes.bread(state).capability();
        var station = state.inventory().containers().values().stream().filter(record -> record.ownerId().equals(owner)
                && record.productionStation().filter(spec -> spec.capability() == baking).isPresent()).findFirst().orElseThrow();
        var atStation = material(state, owner, station.id(), ContainerSectionId.INPUT, 3, "station-input");
        assertFalse(before.current(atStation, 1), "an input port is productive stock even when the warehouse is empty");
        var company = new Company(CompanyFoundationProcess.companyId(owner), owner, actor, CompanyPurpose.WORKS, CompanyStatus.ACTIVE, 1);
        var participants = state.companies().goodsTrade().participants();
        assertTrue(participants.economicState(owner).inputRevision() > 0, "registration follows real stock changes");
        assertEquals(participants.planning(), GoodsParticipantDeclarations.registerCompany(state.bootstrap(), participants, company).planning(),
                "introducing a company must preserve every existing owner's economic preparation");
        var registered = CompanyFoundationProcess.reduce(state, owner, new CompanyRegistered(company));
        var companyStock = material(registered, company.id(), FrontierWorldState.depotId(owner), ContainerSectionId.STOCK, 3, "company-input");
        assertFalse(before.current(companyStock, 1), "company resources cannot be omitted from a settlement's production refusal");
    }
    private static FrontierWorldState material(FrontierWorldState state, SubjectId owner, SubjectId container,
            ContainerSectionId section, int count, String suffix) {
        return stock(state, owner, container, section, "minecraft:wheat", count, suffix);
    }
    private static FrontierWorldState stock(FrontierWorldState state, SubjectId owner, SubjectId container,
            ContainerSectionId section, String kind, int count, String suffix) {
        var lot = new SubjectId("lot:appointment-" + suffix); var staging = new SubjectId("custody:appointment-" + suffix);
        var account = FungibleResourceCustodySupport.accountAtContainer(state, container, section);
        var ledger = state.inventory().fungibleResources().issue(new ResourceLot(lot, owner, kind, count, "fixture:appointment-material", List.of()),
                new CustodyAccount(staging, new ResourceCustody.Container(container, section), Map.of(lot, count), Map.of()));
        if (account.isPresent()) ledger = ledger.transfer(staging, account.orElseThrow().id(), Map.of(lot, count), Map.of());
        return state.withInventory(state.inventory().withFungibleResources(ledger));
    }
    private static FrontierWorldState withoutInitialWheat(FrontierWorldState state) {
        var ledger = state.inventory().fungibleResources();
        for (var account : List.copyOf(ledger.accounts().values())) {
            var consumed = new LinkedHashMap<SubjectId, Integer>();
            for (var entry : account.lotQuantities().entrySet()) {
                var lot = ledger.lots().get(entry.getKey());
                if (lot.economicOwnerId().equals(home(state)) && lot.itemKind().equals("minecraft:wheat")) consumed.put(lot.id(), entry.getValue());
            }
            if (!consumed.isEmpty()) ledger = ledger.destroy(account.id(), consumed, Map.of());
        }
        return state.withInventory(state.inventory().withFungibleResources(ledger));
    }
    @Test void exhaustedWeaponRoutesContinueWithTheNextWorkerAndNeverRerunDiscoveryOnTheWriter() throws Exception {
        var state = Base.STATE; var owner = home(state);
        var guards = SettlementWorkPolicy.permissions(state, owner).workers(ResidentWorkKind.GUARD).stream().sorted().toList();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(owner, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(guards.getFirst(), 1, guards.getLast(), 1)), Map.of())));
        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), owner);
        var ground = DeclaredRouteFixtures.openStreet(state, home);
        var depot = ResourceStorageAccess.at(state, FrontierWorldState.depotId(owner)).endpoint();
        var knowledge = ResourceStorageNavigation.forDeparture(state, ground, depot).forProfile(UnitNavigationProfile.VILLAGER);
        var snapshot = state;
        var origin = java.util.stream.IntStream.range(24, 64).mapToObj(dx -> KnownPedestrianGround.forFrontier(snapshot).at(ground.x() + dx, ground.z()))
                .filter(knowledge::clearStation).findFirst().orElseThrow();
        var oneBlocked = state.withActorBody(guards.getFirst(), origin.standingBody());
        var allBlocked = oneBlocked.withActorBody(guards.getLast(), origin.standingBody());
        ScheduledAdvisory.Completion<FrontierWorldState> later, exhausted;
        try (var noPath = PedestrianRoutePlanning.bind((geometry, from, to) -> {
                if (from.equals(origin)) return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 0, 0, "test:guard-equipment-exhausted");
                var search = new HierarchicalPedestrianSearch(geometry, from, to);
                PedestrianRouteResult route;
                do { route = search.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2); }
                while (route.status() == PedestrianRouteResult.Status.PLANNING);
                return route;
            });
                var grant = PreparationSliceBudget.bind(() -> false)) {
            later = prepare(oneBlocked); exhausted = prepare(allBlocked);
        }
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("equipment exhaustion reran route selection on the writer"); })) {
            var ready = assertInstanceOf(ScheduledPreparation.Ready.class, later.revalidate(oneBlocked, new SimInstant(1)).orElseThrow());
            var duty = ready.prepare().get().stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Appointed.class::isInstance)
                    .map(GuardDutyEvent.Appointed.class::cast).findFirst().orElseThrow().duty();
            assertEquals(guards.getLast(), duty.execution().actorId());
            var absent = assertInstanceOf(ScheduledPreparation.Ready.class, exhausted.revalidate(allBlocked, new SimInstant(1)).orElseThrow());
            assertTrue(absent.prepare().get().stream().noneMatch(event -> event.payload() instanceof GuardDutyEvent.Appointed));
            assertTrue(later.revalidate(state, new SimInstant(1)).isEmpty(), "the earlier worker can now reach the weapon");
            assertTrue(exhausted.revalidate(oneBlocked, new SimInstant(1)).isEmpty(), "complete refusal must retain every worker's route dependency");
        }
    }
    @Test void appointmentRouteWaitExpiresAtTheFoodOrScheduleBoundaryWithoutConsumingTheAction() throws Exception {
        var state = Base.STATE; var home = FrontierWorldStateSupport.settlement(state.bootstrap(), home(state));
        var ground = DeclaredRouteFixtures.openStreet(state, home);
        var depot = ResourceStorageAccess.at(state, FrontierWorldState.depotId(home.id())).endpoint();
        var knowledge = ResourceStorageNavigation.forDeparture(state, ground, depot).forProfile(UnitNavigationProfile.VILLAGER);
        var snapshot = state;
        var origin = java.util.stream.IntStream.range(24, 64).mapToObj(dx -> KnownPedestrianGround.forFrontier(snapshot).at(ground.x() + dx, ground.z()))
                .filter(knowledge::clearStation).findFirst().orElseThrow();
        for (var actor : SettlementWorkPolicy.permissions(state, home.id()).workers(ResidentWorkKind.GUARD))
            state = state.withActorBody(actor, origin.standingBody());
        ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try (var pending = PedestrianRoutePlanning.bind((geometry, from, to) -> new PedestrianRouteResult(
                PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "test:guard-appointment-route-pending"))) {
            completed = prepare(state);
        }
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("waiting appointment restarted route search"); })) {
            var held = completed.hold(state, new SimInstant(1)).orElseThrow().proof();
            assertEquals(action(state), held.action()); assertTrue(held.current(state, new SimInstant(1)));
            var end = held.recheckAt().orElseThrow();
            assertTrue(end.ticks() > 1); assertFalse(held.current(state, end), "unchanged world bytes do not stop the food clock");
            assertTrue(completed.revalidate(state, new SimInstant(1)).isEmpty());
            assertEquals("GUARD_APPOINTMENT_ROUTE_WAIT", completed.rejectionReason());
        }
    }
    @Test void aNewLocalPatientInvalidatesPreparedRecruitmentButForeignCareDoesNot() throws Exception {
        var state = Base.STATE; var completed = prepare(state);
        var local = state.humanPopulation().residentsIn(home(state)).stream()
                .filter(r -> !SettlementWorkPolicy.permissions(state, home(state)).permits(ResidentWorkKind.GUARD, r.id())).findFirst().orElseThrow().id();
        assertTrue(completed.revalidate(patient(state, local), new SimInstant(1)).isEmpty());
        var other = state.bootstrap().settlements().getLast().id();
        var foreign = state.humanPopulation().residentsIn(other).getFirst().id();
        var current = patient(state, foreign);
        var independent = prepare(state);
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("appointment searched again on the writer"); })) {
            var ready = assertInstanceOf(ScheduledPreparation.Ready.class, independent.revalidate(current, new SimInstant(1)).orElseThrow());
            var events = ready.prepare().get();
            assertEquals(1, events.stream().filter(event -> event.payload() instanceof GuardDutyEvent.Appointed).count());
            var next = new ModelEventDriver().apply(current, events, 1);
            assertEquals(current.inventory(), next.inventory(), "appointment promises no weapon transfer");
        }
    }
    @Test void anEarlierCandidateWithMedicalWorkIsSkippedAndItsRefusalRemainsLive() throws Exception {
        var state = Base.STATE; var owner = home(state);
        var guards = SettlementWorkPolicy.permissions(state, owner).workers(ResidentWorkKind.GUARD).stream().sorted().toList();
        var first = guards.getFirst(); var second = guards.getLast();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(owner, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(first, 2, second, 2), ResidentWorkKind.MEDICAL, Map.of(first, 1)), Map.of())));
        var patientId = state.humanPopulation().residentsIn(owner).stream().filter(profile -> !guards.contains(profile.id())).findFirst().orElseThrow().id();
        var withPatient = patient(state, patientId);
        assertFalse(ResidentWorkComposition.SELECTION.readPreference(withPatient, withPatient.humanPopulation().resident(first),
                ResidentWorkKind.GUARD, 1).orElseThrow().preferred(), "the first candidate really has executable medical work");
        ScheduledAdvisory.Completion<FrontierWorldState> completed;
        try (var grant = PreparationSliceBudget.bind(() -> false)) { completed = prepare(withPatient, 1); }
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("candidate selection restarted on the writer"); })) {
            var ready = assertInstanceOf(ScheduledPreparation.Ready.class, completed.revalidate(withPatient, new SimInstant(2)).orElseThrow());
            var appointed = ready.prepare().get().stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Appointed.class::isInstance)
                    .map(GuardDutyEvent.Appointed.class::cast).findFirst().orElseThrow();
            assertEquals(second, appointed.duty().execution().actorId());
            assertTrue(completed.revalidate(state, new SimInstant(2)).isEmpty(), "the earlier candidate can now take guard duty");
        }
        var task = withPatient.humanPopulation().clinical().tasks().values().stream().filter(value -> value.patient().equals(patientId)).findFirst().orElseThrow();
        var started = new FrontierEvent(1, new EventId("event:appointment-patient"), new TransactionId("transaction:appointment-patient"),
                state.bootstrap().worldId(), new Revision(1), new SimInstant(1), task.id(),
                CauseChain.root(new CommandId("command:appointment-patient")), new ClinicalEvent.Started(task));
        var wakes = FrontierWorldRuntimeDefinition.wakeKeys(state, withPatient, started);
        assertTrue(wakes.contains(owner), "a clinical task ID must wake the settlement's retained work preference");
        assertFalse(wakes.contains(state.bootstrap().settlements().getLast().id()), "foreign settlements remain independent");
    }
    @Test void releasingAnEarlierAssignedCandidateInvalidatesTheLaterAppointment() throws Exception {
        var state = Base.STATE; var owner = home(state);
        var guards = SettlementWorkPolicy.permissions(state, owner).workers(ResidentWorkKind.GUARD).stream().sorted().toList();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(owner, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(guards.getFirst(), 1, guards.getLast(), 1)), Map.of())));
        var busy = patient(state, guards.getFirst()); var completed = prepare(busy, 1);
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("assignment refusal restarted navigation"); })) {
            var ready = assertInstanceOf(ScheduledPreparation.Ready.class, completed.revalidate(busy, new SimInstant(2)).orElseThrow());
            var duty = ready.prepare().get().stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Appointed.class::isInstance)
                    .map(GuardDutyEvent.Appointed.class::cast).findFirst().orElseThrow().duty();
            assertEquals(guards.getLast(), duty.execution().actorId());
            assertTrue(completed.revalidate(state, new SimInstant(2)).isEmpty(), "an unavailable predecessor is part of the selection proof");
        }
    }
    @Test void hungryRecruitmentUsesCurrentFoodAvailabilityAndPreservesEarlierSelfCareRefusals() throws Exception {
        var state = withoutInitialFood(Base.STATE); var owner = home(state);
        var guards = SettlementWorkPolicy.permissions(state, owner).workers(ResidentWorkKind.GUARD).stream().sorted().toList();
        var first = guards.getFirst(); var second = guards.getLast();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(owner, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(first, 1, second, 1)), Map.of())));
        state = starving(state, first);
        assertTrue(ResidentMealOpportunity.foodStockAbsent(state, first));
        assertTrue(ResidentActivityCoordinator.readOrdinaryWork(state, state.humanPopulation().resident(first), 0).allowed());
        var before = prepare(state);
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), owner);
        var withFood = stock(state, owner, pantry, ContainerSectionId.STOCK, FoodCatalog.BREAD, 2, "hungry-own-food");
        assertTrue(ResidentMealOpportunity.mayPlan(withFood, first, 0), "real declared pantry and dining places make lunch possible");
        assertFalse(ResidentActivityCoordinator.readOrdinaryWork(withFood, withFood.humanPopulation().resident(first), 0).allowed());
        var after = prepare(withFood);
        var allHungry = starving(withFood, second); var noWorker = prepare(allHungry);
        var foreign = state.bootstrap().settlements().getLast().id();
        var foreignFood = stock(state, foreign, CommunalDiningPlan.initialFoodStorage(state.bootstrap(), foreign),
                ContainerSectionId.STOCK, FoodCatalog.BREAD, 2, "hungry-foreign-food");
        try (var forbidden = PedestrianRoutePlanning.bind((geometry, from, to) -> { throw new AssertionError("food priority started a route on the writer"); })) {
            var firstReady = assertInstanceOf(ScheduledPreparation.Ready.class, before.revalidate(foreignFood, new SimInstant(1)).orElseThrow());
            assertEquals(first, appointedActor(firstReady));
            assertTrue(before.revalidate(withFood, new SimInstant(1)).isEmpty(), "a local delivery revokes work admission");
            var secondReady = assertInstanceOf(ScheduledPreparation.Ready.class, after.revalidate(withFood, new SimInstant(1)).orElseThrow());
            assertEquals(second, appointedActor(secondReady));
            assertTrue(after.revalidate(state, new SimInstant(1)).isEmpty(), "loss of lunch reopens the earlier worker");
            var refused = assertInstanceOf(ScheduledPreparation.Ready.class, noWorker.revalidate(allHungry, new SimInstant(1)).orElseThrow(),
                    "complete refusal also publishes without exact preparation");
            assertEquals(0, refused.prepare().get().stream().filter(event -> event.payload() instanceof GuardDutyEvent.Appointed).count());
            assertTrue(noWorker.revalidate(withoutInitialFood(allHungry), new SimInstant(1)).isEmpty(), "absence cannot hide reopened candidates");
        }
    }
    private static SubjectId appointedActor(ScheduledPreparation.Ready ready) {
        return ready.prepare().get().stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Appointed.class::isInstance)
                .map(GuardDutyEvent.Appointed.class::cast).findFirst().orElseThrow().duty().execution().actorId();
    }
    private static FrontierWorldState starving(FrontierWorldState state, SubjectId actor) {
        var population = state.humanPopulation();
        var nutrition = ImmutableLookupMap.withEntry(population.nutrition(), actor, new ResidentNutrition(ResidentNutritionStatus.STARVING, 0, 0, 0));
        return state.withHumanPopulation(new HumanPopulation(population.households(), population.residents(), population.birthJobs(), population.health(),
                population.quarantines(), population.migrations(), population.provisions(), nutrition, population.medicalOperations(), population.schedules(),
                population.meals(), population.mealResourceObligations(), population.clinical(), population.restPlaces(), population.seats()));
    }
    private static FrontierWorldState withoutInitialFood(FrontierWorldState state) {
        var ledger = state.inventory().fungibleResources();
        for (var account : List.copyOf(ledger.accounts().values())) {
            var consumed = new LinkedHashMap<SubjectId, Integer>();
            for (var entry : account.lotQuantities().entrySet()) {
                var lot = ledger.lots().get(entry.getKey());
                if (lot.economicOwnerId().equals(home(state)) && state.bootstrap().ruleset().residentLife().foods().foods().containsKey(lot.itemKind()))
                    consumed.put(lot.id(), entry.getValue());
            }
            if (!consumed.isEmpty()) ledger = ledger.destroy(account.id(), consumed, Map.of());
        }
        return state.withInventory(state.inventory().withFungibleResources(ledger));
    }
    @Test void preparedRecruitmentRejectsHungerClaimedStockAndWorkerDeparture() {
        var state = Base.STATE; var completed = prepare(state);
        var ready = assertInstanceOf(ScheduledPreparation.Ready.class, completed.revalidate(state, new SimInstant(1)).orElseThrow());
        var duty = ready.prepare().get().stream().map(ProposedEvent::payload).filter(GuardDutyEvent.Appointed.class::isInstance)
                .map(GuardDutyEvent.Appointed.class::cast).findFirst().orElseThrow().duty();
        assertTrue(prepare(state).revalidate(state, new SimInstant(100_000)).isEmpty(), "the current food priority must be rechecked");
        var moved = state.withActorBody(duty.execution().actorId(), state.actorLocations().get(duty.execution().actorId()).body().offset(1, 0, 0));
        assertTrue(prepare(state).revalidate(moved, new SimInstant(1)).isEmpty());
        var item = state.inventory().items().get(duty.weapon());
        var taken = state.withInventory(state.inventory().moveObservedItem(item.id(), item.custody(), new InventoryCustody.Actor(duty.execution().actorId())));
        assertTrue(prepare(state).revalidate(taken, new SimInstant(1)).isEmpty());
    }
    @Test void theKernelFinishesApprovedAppointmentsWithoutExactPreparationOrDuplicateWeaponClaims() {
        var state = Base.STATE; var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()); var actual = base.scheduledPlanner();
        var checked = new ScheduledActionPlanner<FrontierWorldState>() {
            public List<ProposedEvent> plan(FrontierWorldState s, ScheduledAction a) { return actual.plan(s, a); }
            public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s, ScheduledAction a, SimInstant at) { return actual.advice(s, a, at); }
            public ScheduledCalculation begin(FrontierWorldState s, ScheduledAction a, SimInstant at) { throw new AssertionError("appointment entered exact preparation"); }
            public ScheduledCalculation beginPreparation(ScheduledPreparation value) { assertInstanceOf(ScheduledPreparation.Ready.class, value); return ScheduledActionPlanner.super.beginPreparation(value); }
        };
        var engine = FrontierEngines.createCanonicalStateAccess(new FrontierEngineConfiguration<>(base.worldId(), state, new SimInstant(0), base.commandPlanner(), checked,
                base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(), List.of(action(state)), base.transactionCommitter(), base.stateValidator(), base.executionMetrics(), base.kernelQuarantineReporter()));
        for (int turn = 0; turn < 8 && engine.retainsScheduledAction(action(state)); turn++) {
            var result = engine.advanceTo(new SimInstant(0), new WorkBudget(1, 1000));
            assertEquals(EngineStatus.Kind.ACTIVE, result.status().kind(), result.status().toString());
        }
        var current = engine.canonicalState().state();
        assertFalse(engine.retainsScheduledAction(action(state)), "a complete roster keeps its ordinary future review");
        assertEquals(2, GuardEquipment.in(current, home(state)).size());
        assertEquals(2, GuardEquipment.in(current, home(state)).stream().map(GuardDuty::weapon).distinct().count());
        assertEquals(state.inventory(), current.inventory()); assertFalse(engine.hasPendingCalculation());
    }
}
