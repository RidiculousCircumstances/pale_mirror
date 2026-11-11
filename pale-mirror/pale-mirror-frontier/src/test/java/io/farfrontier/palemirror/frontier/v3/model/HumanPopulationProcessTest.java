package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatSkillId;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.model.combat.CombatStyleId;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HumanPopulationProcessTest {
    @Test
    void bootstrapRegistersEveryExactResidentInBoundedHouseholdsAndRoundTripsIt() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:humans"), 91L));

        assertEquals(state.bootstrap().residentCount(), state.humanPopulation().residents().size());
        assertEquals(state.actorLocations().keySet().stream().filter(id -> id.value().startsWith("resident:")).count(), state.humanPopulation().residents().size());
        for (Settlement settlement : state.bootstrap().settlements()) {
            var authorized = SettlementWorkPolicy.permissions(state, settlement.id()).workers(ResidentWorkKind.PRODUCTION);
            assertEquals(2, authorized.size());
            assertTrue(state.humanPopulation().residents().values().stream()
                    .anyMatch(resident -> resident.settlementId().equals(settlement.id())
                            && authorized.contains(resident.id()) && resident.capability(HumanCapability.INDUSTRY) > 0));
        }
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    @Test
    void starvationIsAnIndividualNutritionOutcomeWithoutChangingActorIdentityOrDiseaseState() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:nutrition-work"), 91L));
        Settlement settlement = state.bootstrap().settlements().getFirst(); HumanPopulation population = state.humanPopulation();
        var workers = population.residents().values().stream().filter(resident -> resident.settlementId().equals(settlement.id()))
                .filter(resident -> resident.role() == ResidentRole.HAULER || resident.role() == ResidentRole.GUARD
                        || resident.role() == ResidentRole.FARMER || resident.role() == ResidentRole.CRAFTER).toList();
        for (int cycle = 1; cycle <= ResidentNutrition.STARVING_AFTER_MISSED_CYCLES; cycle++) {
            for (ResidentProfile worker : workers) population = population.resolveNutrition(worker.id(), cycle, false);
        }
        FrontierWorldState hungry = state.withHumanPopulation(population);

        assertTrue(workers.stream().allMatch(worker -> hungry.humanPopulation().nutrition(worker.id()).status() == ResidentNutritionStatus.STARVING));
        assertTrue(workers.stream().allMatch(worker -> hungry.actorLocations().get(worker.id()).condition().status() == ActorLifeStatus.ALIVE));
        assertTrue(workers.stream().allMatch(worker -> hungry.humanPopulation().health(worker.id()).status() == ResidentHealthStatus.HEALTHY));
        assertTrue(FrontierWorldStateSupport.availableRouteResident(hungry, settlement.id(), HumanCapability.LOGISTICS).isPresent());
        assertTrue(FrontierWorldStateSupport.availableRouteResident(hungry, settlement.id(), HumanCapability.SECURITY).isPresent());
        assertTrue(FrontierWorldStateSupport.availableFieldResident(hungry, settlement.id(), HumanCapability.AGRICULTURE).isPresent());
        assertTrue(FrontierWorldStateSupport.availableWorkResident(hungry, settlement.id(), HumanCapability.INDUSTRY).isPresent());
        FrontierWorldState afterRecovery = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(hungry));
        assertTrue(FrontierWorldStateSupport.availableRouteResident(afterRecovery, settlement.id(), HumanCapability.LOGISTICS).isPresent());
        assertTrue(FrontierWorldStateSupport.availableFieldResident(afterRecovery, settlement.id(), HumanCapability.AGRICULTURE).isPresent());

        for (ResidentProfile worker : workers) population = population.resolveNutrition(worker.id(), 4, true);
        FrontierWorldState recovered = state.withHumanPopulation(population);
        assertTrue(FrontierWorldStateSupport.availableRouteResident(recovered, settlement.id(), HumanCapability.LOGISTICS).isPresent());
        assertTrue(FrontierWorldStateSupport.availableRouteResident(recovered, settlement.id(), HumanCapability.SECURITY).isPresent());
        assertTrue(FrontierWorldStateSupport.availableFieldResident(recovered, settlement.id(), HumanCapability.AGRICULTURE).isPresent());
        assertTrue(FrontierWorldStateSupport.availableWorkResident(recovered, settlement.id(), HumanCapability.INDUSTRY).isPresent());
    }

    @Test
    void exactBirthCommitsCanonicalFoodBeforeItsScheduledResidentAdmission() {
        WorldId world = new WorldId("frontier:human-events");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(world, 91L));
        FrontierWorldState initial = state(engine);
        ResidentProfile existing = initial.humanPopulation().resident(new SubjectId("resident:1-1"));
        ResidentBorn forged = new ResidentBorn(new SubjectId("job:resident-birth-forged"),
                new ResidentProfile(new SubjectId("resident:forged"), existing.householdId(), existing.settlementId(), ResidentRole.FARMER,
                "Test Resident", 0L, existing.skills(),new CombatStyleId("frontier:pressing"),combatProfile()), initial.bootstrap().settlements().getFirst().anchor(),
                new io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity(new SubjectId("resident:forged"),
                        io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity.Kind.RESIDENT));
        assertInstanceOf(CommandResult.Rejected.class, engine.submit(command(world, engine, "command:forged-birth", forged)));

        FrontierWorldState active = stateWithBread(initial, initial.bootstrap().settlements().getFirst().id());
        ScheduledAction review = PopulationBirthProcess.review(active.bootstrap().settlements().getFirst().id(), 1, 100L);
        var proposed = PopulationBirthProcess.planReview(active, review);
        ResidentBirthStarted started = proposed.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        BlockPosition birthPosition = started.job().position();
        GrayboxCell birthFoot = FrontierGrayboxPlan.compile(active).cells().get(birthPosition);
        assertTrue(birthFoot == null || birthFoot.semanticPart() == GrayboxSemanticPart.ROUTE_SURFACE
                        || birthFoot.semanticPart() == GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE,
                "a new resident may use a public support surface but must not be born inside structure geometry");
        assertEquals(null, FrontierGrayboxPlan.compile(active).cells().get(birthPosition.offset(0, 1, 0)));
        assertEquals(null, FrontierGrayboxPlan.compile(active).cells().get(birthPosition.offset(0, 2, 0)));
        assertTrue(active.actorLocations().values().stream().noneMatch(actor -> FrontierTestPositions.supportOf(actor).equals(birthPosition)),
                "the next resident slot must not overlap an existing exact actor");
        assertEquals(started, FrontierWorldRuntimeDefinition.payloadCodecs().decode(started.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(started)));
        active = PopulationBirthProcess.reduceStarted(active, started.job().settlementId(), started, 100L);
        assertEquals(started.job(), active.humanPopulation().birthJobs().get(started.job().id()));
        assertEquals(63, active.inventory().items().get(started.job().foodItemId()).count());
        assertTrue(active.physicalIntents().isEmpty(), "birth food is a COLD semantic commitment, not an unfenced physical intent");
        assertEquals(active, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(active)));

        ScheduledAction completionAction = proposed.stream().map(event -> event.payload())
                .filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created::action)
                .filter(action -> action.kind().equals("frontier.population.birth.complete")).findFirst().orElseThrow();
        FrontierWorldState stillActive = active;
        assertThrows(IllegalArgumentException.class, () -> PopulationBirthProcess.planCompletion(stillActive,
                new ScheduledAction(new io.farfrontier.palemirror.frontier.v3.api.ScheduleId("schedule:resident-birth-complete-foreign"),
                        completionAction.dueAt(), 0, started.job().id(), completionAction.kind(), 1)));
        assertThrows(IllegalArgumentException.class, () -> PopulationBirthProcess.planCompletion(stillActive,
                new ScheduledAction(completionAction.id(), new SimInstant(completionAction.dueAt().ticks() + 1L),
                        0, started.job().id(), completionAction.kind(), 1)));
        var completion = PopulationBirthProcess.planCompletion(active, completionAction);
        ResidentBorn born = (ResidentBorn) completion.getFirst().payload();
        assertEquals(started.job().id(), born.jobId());
        ResidentBorn foreignJob = new ResidentBorn(new SubjectId("job:resident-birth-foreign"), born.resident(), born.position(), born.birth());
        ResidentBorn replayedForeignJob = (ResidentBorn) FrontierWorldRuntimeDefinition.payloadCodecs().decode(
                foreignJob.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(foreignJob));
        assertThrows(IllegalArgumentException.class, () -> PopulationBirthProcess.reduceBorn(stillActive,
                started.job().settlementId(), replayedForeignJob));
        FrontierWorldState completed = PopulationBirthProcess.reduceBorn(active, started.job().settlementId(), born);
        assertEquals(born.resident(), completed.humanPopulation().resident(born.resident().id()));
        assertEquals(ResidentNames.create(completed.bootstrap().seed(), born.resident().id()), born.resident().name());
        assertEquals(born.position(), FrontierTestPositions.supportOf(completed.actorLocations().get(born.resident().id())));
        assertEquals(63, completed.inventory().items().get(started.job().foodItemId()).count());
        assertTrue(completed.humanPopulation().birthJobs().isEmpty());
        assertEquals(born, FrontierWorldRuntimeDefinition.payloadCodecs().decode(born.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(born)));
    }

    @Test
    void birthReviewWaitsWithoutCreatingAHiddenPopulationWhenNoOwnedFoodExists() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-no-food"), 91L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        var proposed = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(settlement.id(), 1, 100L));
        assertEquals(1, proposed.size());
        assertTrue(proposed.getFirst().payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created);
        assertTrue(state.humanPopulation().birthJobs().isEmpty());
    }

    @Test
    void coldReferenceDepotStartsTheSameCanonicalBirthAsAnActiveReplicaAndKeepsTheRemainderProvisionable() {
        FrontierWorldState active = stateWithBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-reference"), 91L)),
                new SubjectId("settlement:1"));
        SubjectId depot = birthFoodStore(active, new SubjectId("settlement:1"));
        PhysicalReplicaRecord replica = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(active, depot), 7L,
                ReferenceContainerCustody.canonicalFingerprint(active, depot), ReferenceContainerCustody.provenance(depot));
        FrontierWorldState released = active.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(PhysicalReplicaCustodyState.empty().declare(replica)));

        ScheduledAction review = PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L);
        var proposed = PopulationBirthProcess.planReview(released, review);
        FrontierWorldState activeReplica = active.withInventory(active.inventory().withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE));
        var activeProposed = PopulationBirthProcess.planReview(activeReplica, review);
        ResidentBirthStarted coldStarted = proposed.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        ResidentBirthStarted activeStarted = activeProposed.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();

        assertEquals(3, proposed.size(), "COLD birth emits only its review, semantic commitment and delayed completion");
        assertEquals(activeStarted, coldStarted, "historical replica materialization cannot alter the canonical birth subject");
        FrontierWorldState committed = PopulationBirthProcess.reduceStarted(released, coldStarted.job().settlementId(), coldStarted, 100L);
        assertEquals(127, SettlementFoodPolicy.coldUsableBread(committed, new SubjectId("settlement:1")),
                "the semantic birth consumes one ration and leaves the remaining exact stack available to provisioning");
        assertTrue(committed.physicalIntents().isEmpty(), "COLD birth creates no physical consumption permit");

        PhysicalReplicaCustodyState heldCustody = PhysicalReplicaCustodyState.empty().declare(replica)
                .observe(depot, 7L, 1L, replica.fingerprint(), replica.provenance(), 7L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(depot), depot, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 7L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        FrontierWorldState held = released.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(heldCustody));

        assertEquals(1, PopulationBirthProcess.planReview(held, review).size(),
                "a live reference custodian excludes competing canonical spending until its current lease is released");
        assertThrows(IllegalArgumentException.class,
                () -> PopulationBirthProcess.reduceStarted(held, coldStarted.job().settlementId(), coldStarted, 100L),
                "the reducer also rejects a forged commitment while the current custodian holds the scope");
    }

    @Test
    void conflictedReferenceDepotRejectsOnlyItsBirthFoodWhileHiveScopeRemainsEligible() {
        FrontierWorldState stocked = stateWithBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-conflicted-reference"), 91L)),
                new SubjectId("settlement:1"));
        SubjectId depot = birthFoodStore(stocked, new SubjectId("settlement:1"));
        PhysicalReplicaRecord expected = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(stocked, depot), 0L,
                ReferenceContainerCustody.canonicalFingerprint(stocked, depot), ReferenceContainerCustody.provenance(depot));
        FrontierWorldState conflicted = stocked.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(PhysicalReplicaCustodyState.empty().declare(expected)
                .observe(depot, 0L, 1L, "sha256:player-changed", "foreign:player", 0L)));

        var proposed = PopulationBirthProcess.planReview(conflicted, PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L));
        assertEquals(1, proposed.size(), "a changed depot cannot mint a birth permit from retained canonical bread");
        assertTrue(!ReferenceContainerCustody.blocksCanonicalUse(conflicted, new SubjectId("container:hive-east-store")),
                "the depot fence is not a hive-wide admission stop");
        assertTrue(conflicted.inventory().items().containsKey(new SubjectId("item:birth-test-bread")),
                "conflict leaves the exact food claim intact for explicit reconciliation");
    }

    @Test
    void ownerBirthAdmissionSurvivesUnrelatedMotionButCannotSpendChangedStockOrBackdateItsPermit() {
        for (boolean fungible : new boolean[] { false, true }) {
            var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-owner-" + fungible), 91L));
            var home = initial.bootstrap().settlements().getFirst().id();
            var action = PopulationBirthProcess.review(home, 1, 100L);
            var planner = FrontierWorldRuntimeDefinition.configuration(initial.bootstrap()).scheduledPlanner();
            assertTrue(planner.admissionInPreparation(action));
            var negative = planner.advice(initial, action, new SimInstant(100)).orElseThrow().prepare();
            var state = fungible ? stateWithBreadLots(initial, home) : stateWithBread(initial, home);
            assertTrue(negative.revalidate(state, new SimInstant(140)).isEmpty(), "new local food invalidates the prepared no-food choice");
            var advice = planner.advice(state, action, new SimInstant(100)).orElseThrow();
            assertEquals(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                    io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, home), advice.executionOwner());
            var prepared = advice.prepare();
            var local = state.bootstrap().settlements().getFirst().residents().getFirst().id();
            var foreign = state.bootstrap().settlements().getLast().residents().getFirst().id();
            var moving = state.withActorBody(local, state.actorLocations().get(local).body().offset(1, 0, 0))
                    .withActorBody(foreign, state.actorLocations().get(foreign).body().offset(1, 0, 0));
            var events = prepared.revalidate(moving, new SimInstant(140)).orElseThrow().prepare().get();
            var start = events.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                    .filter(ResidentBirthStarted.class::isInstance).map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
            assertEquals(140L + state.bootstrap().ruleset().cadence().populationBirthCompletionDelay(), start.job().resident().birthTick());
            FrontierWorldState withdrawn;
            if (start.job().food() instanceof ColdResourceConsumption.Fungible held) {
                var account = held.lots().accountId();
                var claimed = state.inventory().fungibleResources().reserve(new ClaimAllocation(new SubjectId("claim:birth-owner-competing"),
                        new SubjectId("external:birth-owner"), home, PopulationBirthProcess.BREAD, 1, java.util.Map.of(), ClaimPurpose.EXTERNAL_RESERVATION), account);
                assertTrue(prepared.revalidate(state.withInventory(state.inventory().withFungibleResources(claimed)), new SimInstant(140)).isEmpty(),
                        "equal physical quantity cannot hide a competing resource claim");
                withdrawn = state.withInventory(state.inventory().withFungibleResources(state.inventory().fungibleResources().destroy(
                        account, held.lots().lotQuantities(), java.util.Map.of())));
            } else {
                var held = (ColdResourceConsumption.Exact) start.job().food();
                withdrawn = state.withInventory(state.inventory().consume(held.itemId(), 1));
            }
            assertTrue(prepared.revalidate(withdrawn, new SimInstant(140)).isEmpty(), "the old exact ration cannot survive an intervening withdrawal");
            var codec = new FrontierWorldStateCodec(); var restored = codec.decode(codec.encode(moving));
            var recovered = FrontierWorldRuntimeDefinition.configuration(restored.bootstrap()).scheduledPlanner()
                    .advice(restored, action, new SimInstant(140)).orElseThrow().prepare();
            var admitted = new ModelEventDriver().apply(restored, recovered.revalidate(restored, new SimInstant(140)).orElseThrow().prepare().get(), 140L);
            assertEquals(start.job(), admitted.humanPopulation().birthJobs().get(start.job().id()));
            assertEquals(127, SettlementFoodPolicy.breadStock(admitted, home));
            assertEquals(moving.actorLocations().get(local), admitted.actorLocations().get(local));
            assertEquals(moving.actorLocations().get(foreign), admitted.actorLocations().get(foreign));
            assertTrue(recovered.revalidate(admitted, new SimInstant(141)).isEmpty(), "the same prepared decision cannot consume a second ration");
            assertEquals(admitted, codec.decode(codec.encode(admitted)));
        }
    }

    private static FrontierWorldState stateWithBreadLots(FrontierWorldState state, SubjectId home) {
        var container = birthFoodStore(state, home);
        var account = FungibleResourceCustodySupport.accountAtContainer(state, container).orElse(null);
        var resources = state.inventory().fungibleResources();
        var bread = new ResourceLot(new SubjectId("lot:birth-owner-bread"), home, PopulationBirthProcess.BREAD, 128, "fixture:birth-food", java.util.List.of());
        if (account == null) return state.withInventory(state.inventory().withFungibleResources(resources.issue(bread,
                new CustodyAccount(new SubjectId("custody:birth-owner-bread"), new ResourceCustody.Container(container),
                        java.util.Map.of(bread.id(), bread.quantity()), java.util.Map.of()))));
        var lots = new java.util.HashMap<>(resources.lots()); lots.put(bread.id(), bread);
        var quantities = new java.util.HashMap<>(account.lotQuantities()); quantities.put(bread.id(), bread.quantity());
        var accounts = new java.util.HashMap<>(resources.accounts());
        accounts.put(account.id(), new CustodyAccount(account.id(), account.custody(), quantities, account.claimQuantities()));
        return state.withInventory(state.inventory().withFungibleResources(new FungibleResourceLedger(lots, resources.claims(), accounts, resources.bindings())));
    }

    @Test
    void schedulerAdmitsExactlyOneResidentAfterTheCanonicalBirthDelayWithoutPhysicalConsumption() {
        WorldId world = new WorldId("frontier:birth-scheduled");
        var base = FrontierWorldRuntimeDefinition.configuration(world, 91L);
        FrontierWorldState active = stateWithBread(base.initialState(), base.initialState().bootstrap().settlements().getFirst().id());
        SubjectId settlement = active.bootstrap().settlements().getFirst().id();
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = new FrontierEngineConfiguration<>(world, active, base.initialInstant(),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(),
                java.util.List.of(PopulationBirthProcess.review(settlement, 1, 100L)), base.transactionCommitter());
        var engine = FrontierEngines.create(configuration);
        engine.advanceTo(new SimInstant(100L), new WorkBudget(16, 64));
        FrontierWorldState permitted = state(engine);
        ResidentBirthJob job = permitted.humanPopulation().birthJobs().values().stream().findFirst().orElseThrow();
        assertTrue(permitted.humanPopulation().resident(job.resident().id()) == null);
        assertEquals(63, permitted.inventory().items().get(job.foodItemId()).count());
        assertTrue(permitted.physicalIntents().isEmpty());

        engine.advanceTo(new SimInstant(300L), new WorkBudget(16, 64));
        FrontierWorldState born = state(engine);
        assertEquals(job.resident(), born.humanPopulation().resident(job.resident().id()));
        assertEquals(63, born.inventory().items().get(job.foodItemId()).count());
    }

    @Test
    void semanticBirthCommitmentSurvivesRestartWithoutAPhysicalConsumptionRecoveryWindow() {
        FrontierWorldState state = stateWithBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-restart"), 91L)),
                new SubjectId("settlement:1"));
        ScheduledAction review = PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L);
        var planned = PopulationBirthProcess.planReview(state, review);
        ResidentBirthStarted started = planned.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        state = PopulationBirthProcess.reduceStarted(state, started.job().settlementId(), started, 100L);
        state = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        assertEquals(63, state.inventory().items().get(started.job().foodItemId()).count());
        assertTrue(state.physicalIntents().isEmpty());
        ScheduledAction completionAction = planned.stream().map(event -> event.payload())
                .filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created::action)
                .filter(action -> action.kind().equals("frontier.population.birth.complete")).findFirst().orElseThrow();
        ResidentBorn born = (ResidentBorn) PopulationBirthProcess.planCompletion(state, completionAction).getFirst().payload();
        state = PopulationBirthProcess.reduceBorn(state, started.job().settlementId(), born);
        assertEquals(born.resident(), state.humanPopulation().resident(born.resident().id()));
    }

    @Test
    void housingIsAPhysicalCapacityGateRatherThanASecondMutablePopulationCounter() {
        WorldId world = new WorldId("frontier:housing-capacity");
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        SettlementStructure housing = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HOUSING).findFirst().orElseThrow();

        assertEquals(SettlementBeds.declaredCapacity(settlement), SettlementFacilityCapability.housingCapacity(state, settlement.id()));
        assertEquals(settlement.residents().size(), SettlementFacilityCapability.livingResidents(state, settlement.id()));
        assertEquals(housing.definition().beds().size(),SettlementFacilityCapability.forStructure(state,housing).residentCapacity());

        var withoutHomes=state;
        for (var building : settlement.structures()) if (building.kind() == StructureKind.HOUSING)
            for (var bed : building.definition().beds().values()) {
                var position = building.placement().world(bed.head());
                withoutHomes = StructureIntegrity.observe(withoutHomes, StructureObservationFixtures.missingCell(
                        withoutHomes, building, position, "fixture:bed-head-removed"));
            }
        final FrontierWorldState destroyed=withoutHomes;
        assertEquals(0, SettlementFacilityCapability.housingCapacity(destroyed, settlement.id()));
        ResidentProfile parent = destroyed.humanPopulation().resident(settlement.residents().getFirst().id());
        ResidentProfile newborn = new ResidentProfile(new SubjectId("resident:1-housing-blocked"), parent.householdId(), settlement.id(),
                ResidentRole.FARMER, "Test Resident", 0L, parent.skills(),new CombatStyleId("frontier:pressing"),combatProfile());
        ResidentBirthJob permit = new ResidentBirthJob(new SubjectId("job:resident-birth-housing-blocked"), settlement.id(), parent.householdId(),
                new ColdResourceConsumption.Exact(settlement.id(), FrontierWorldState.depotId(settlement.id()), "minecraft:bread",
                        new SubjectId("item:housing-blocked-bread"), 1),
                new SubjectId("commitment:resident-birth-housing-blocked"), newborn, settlement.anchor());
        assertThrows(IllegalArgumentException.class, () -> destroyed.startResidentBirth(permit));

        FrontierObjectBoard board = FrontierReadabilityPlan.compile(state, 100L).boards().get(housing.id());
        assertTrue(board.text().contains("BEDS " + housing.definition().beds().size()));
    }

    private static FrontierWorldState state(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine) {
        return new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
    }

    private static FrontierWorldState stateWithActiveBread(FrontierWorldState state, SubjectId settlementId) {
        state = stateWithBread(state, settlementId);
        SubjectId depot = birthFoodStore(state, settlementId);
        return state.withInventory(state.inventory().withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED).withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE));
    }

    private static SubjectId birthFoodStore(FrontierWorldState state, SubjectId home) {
        return ResourceStorageSelection.declaredCandidates(state, home, PopulationBirthProcess.BREAD,
                new SurfaceAnchor(FrontierWorldStateSupport.settlement(state.bootstrap(), home).anchor()),
                java.util.Set.of(ResourceStorageRole.WAREHOUSE)).getFirst().containerId();
    }

    private static FrontierWorldState stateWithBread(FrontierWorldState state, SubjectId settlementId) {
        SubjectId depot = birthFoodStore(state, settlementId); SubjectId bread = new SubjectId("item:birth-test-bread");
        ExactInventory inventory = state.inventory().store(new ExactItemStack(bread, settlementId, PopulationBirthProcess.BREAD, 64,
                new InventoryCustody.ContainerSlot(depot, state.inventory().availableSlots(depot).getFirst())))
                .store(new ExactItemStack(new SubjectId("item:birth-zreserve-bread"), settlementId,
                        PopulationBirthProcess.BREAD, 64, new InventoryCustody.ContainerSlot(depot, state.inventory().availableSlots(depot).get(1))));
        return state.withInventory(inventory);
    }
    private static FrontierCommand command(WorldId world, io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine,
                                           String id, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        CommandId command = new CommandId(id); var checkpoint = engine.checkpoint();
        return new FrontierCommand(1, command, world, checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(command), payload);
    }
    private static CombatProfile combatProfile(){
        var attributes=new CombatAttributes(50,50,50,50,50);
        return new CombatProfile(attributes,java.util.Map.of(
            CombatSkillId.SWORD,100,
            CombatSkillId.EVASION,100,
            CombatSkillId.WEAPON_DEFENCE,100));
    }
}
