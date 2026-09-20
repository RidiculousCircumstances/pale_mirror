package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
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
        assertTrue(FrontierWorldStateSupport.availableRouteResident(hungry, settlement.id(), ResidentRole.HAULER).isEmpty());
        assertTrue(FrontierWorldStateSupport.availableRouteResident(hungry, settlement.id(), ResidentRole.GUARD).isEmpty());
        assertTrue(FrontierWorldStateSupport.availableFieldResident(hungry, settlement.id(), ResidentRole.FARMER).isEmpty());
        assertTrue(FrontierWorldStateSupport.availableWorkResident(hungry, settlement.id(), ResidentRole.CRAFTER).isEmpty());
        FrontierWorldState afterRecovery = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(hungry));
        assertTrue(FrontierWorldStateSupport.availableRouteResident(afterRecovery, settlement.id(), ResidentRole.HAULER).isEmpty());
        assertTrue(FrontierWorldStateSupport.availableFieldResident(afterRecovery, settlement.id(), ResidentRole.FARMER).isEmpty());

        for (ResidentProfile worker : workers) population = population.resolveNutrition(worker.id(), 4, true);
        FrontierWorldState recovered = state.withHumanPopulation(population);
        assertTrue(FrontierWorldStateSupport.availableRouteResident(recovered, settlement.id(), ResidentRole.HAULER).isPresent());
        assertTrue(FrontierWorldStateSupport.availableRouteResident(recovered, settlement.id(), ResidentRole.GUARD).isPresent());
        assertTrue(FrontierWorldStateSupport.availableFieldResident(recovered, settlement.id(), ResidentRole.FARMER).isPresent());
        assertTrue(FrontierWorldStateSupport.availableWorkResident(recovered, settlement.id(), ResidentRole.CRAFTER).isPresent());
    }

    @Test
    void exactBirthNeedsAConfirmedOwnedFoodReceiptAndCannotBeSubmittedDirectly() {
        WorldId world = new WorldId("frontier:human-events");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(world, 91L));
        FrontierWorldState initial = state(engine);
        ResidentProfile existing = initial.humanPopulation().resident(new SubjectId("resident:1-1"));
        ResidentBorn forged = new ResidentBorn(new ResidentProfile(new SubjectId("resident:forged"), existing.householdId(), existing.settlementId(), ResidentRole.FARMER,
                0L, existing.skills()), initial.bootstrap().settlements().getFirst().anchor());
        assertInstanceOf(CommandResult.Rejected.class, engine.submit(command(world, engine, "command:forged-birth", forged)));

        FrontierWorldState active = stateWithActiveBread(initial, initial.bootstrap().settlements().getFirst().id());
        ScheduledAction review = PopulationBirthProcess.review(active.bootstrap().settlements().getFirst().id(), 1, 100L);
        var proposed = PopulationBirthProcess.planReview(active, review);
        ResidentBirthStarted started = proposed.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared prepared = proposed.stream().map(event -> event.payload()).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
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
        active = PopulationBirthProcess.reduceStarted(active, started.job().settlementId(), started);
        active = PopulationBirthProcess.reducePrepared(active, started.job().settlementId(), prepared.intent());
        assertEquals(HouseholdBirthStage.CARE, active.humanPopulation().birthJobs().get(started.job().id()).stage());
        assertEquals(active, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(active)));

        ResidentBirthJob care = active.humanPopulation().birthJobs().get(started.job().id());
        java.util.Map<SubjectId, BlockPosition> supports = new java.util.LinkedHashMap<>();
        for (SubjectId participant : care.participantIds()) supports.put(participant, active.actorLocations().get(participant).supportingSurface().support());
        SceneLease lease = SceneLease.forCause(new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId("lease:household-birth-observed"), world,
                new HouseholdBirthSceneCause(care.id()), care.position(), new io.farfrontier.palemirror.frontier.v3.api.SimInstant(100L), 1L,
                SceneLeaseStatus.PREPARED, care.participantIds().stream().map(participant -> new SceneMember(participant,
                SceneLease.deterministicEntityId(world, participant))).toList(), SceneLease.bodiesAboveSupportCells(supports), java.util.Set.of(), java.util.Optional.empty());
        active = active.prepareSceneLease(lease).transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
        ExactItemConsumedObservation receipt = new ExactItemConsumedObservation(new PhysicalObservationId("observation:birth-food"), prepared.intent().id(),
                started.job().foodItemId(), 64, 63);
        active = active.transitionPhysicalIntent(prepared.intent().id(), PhysicalIntentStatus.RUNNING, java.util.Optional.empty());
        active = active.transitionPhysicalIntent(prepared.intent().id(), PhysicalIntentStatus.CONFIRMED, java.util.Optional.of(receipt));
        active = PopulationBirthProcess.reduceConfirmedFoodReceipt(active, started.job().settlementId(), prepared.intent().id());
        assertEquals(HouseholdBirthStage.DUE, active.humanPopulation().birthJobs().get(started.job().id()).stage());
        var completion = PopulationBirthProcess.planCompletion(active, new ScheduledAction(new io.farfrontier.palemirror.frontier.v3.api.ScheduleId("schedule:resident-birth-complete-test"),
                new io.farfrontier.palemirror.frontier.v3.api.SimInstant(300L), 0, started.job().id(), "frontier.population.birth.complete", 1));
        assertTrue(completion.isEmpty(), "a HOT permit may not become a resident merely because its old completion schedule elapsed");
        ResidentBirthJob due = active.humanPopulation().birthJobs().get(started.job().id());
        HouseholdBirthObserved observed = new HouseholdBirthObserved(due.id(), lease.id(), SceneLease.deterministicEntityId(world, due.resident().id()));
        FrontierWorldState completed = PopulationBirthProcess.reduceObservedBirth(active, due.settlementId(), observed);
        assertEquals(due.resident(), completed.humanPopulation().resident(due.resident().id()));
        assertEquals(due.position(), FrontierTestPositions.supportOf(completed.actorLocations().get(due.resident().id())));
        assertEquals(63, completed.inventory().items().get(started.job().foodItemId()).count());
        assertEquals(HouseholdBirthStage.COMPLETED, completed.humanPopulation().birthJobs().get(started.job().id()).stage());
        assertThrows(IllegalArgumentException.class, () -> PopulationBirthProcess.reduceObservedBirth(completed, due.settlementId(), observed));
        assertEquals(completed, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(completed)));
        assertEquals(observed, FrontierWorldRuntimeDefinition.payloadCodecs().decode(observed.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(observed)));
    }

    @Test
    void householdBirthSceneRetainsTheExactCareParticipantsAndFencesItsPhysicalFoodReceipt() {
        WorldId world = new WorldId("frontier:birth-scene");
        FrontierWorldState state = stateWithActiveBread(FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L)), new SubjectId("settlement:1"));
        var planned = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L));
        ResidentBirthStarted started = planned.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared prepared = planned.stream().map(event -> event.payload()).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
        state = PopulationBirthProcess.reduceStarted(state, started.job().settlementId(), started);
        state = PopulationBirthProcess.reducePrepared(state, started.job().settlementId(), prepared.intent());
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(started.job().id());
        java.util.Map<SubjectId, BlockPosition> supports = new java.util.LinkedHashMap<>();
        for (SubjectId participant : job.participantIds()) supports.put(participant, state.actorLocations().get(participant).supportingSurface().support());
        SceneLease lease = SceneLease.forCause(new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId("lease:household-birth-test"), world,
                new HouseholdBirthSceneCause(job.id()), job.position(), new SimInstant(100L), 1L, SceneLeaseStatus.PREPARED,
                job.participantIds().stream().map(participant -> new SceneMember(participant, SceneLease.deterministicEntityId(world, participant))).toList(),
                SceneLease.bodiesAboveSupportCells(supports), java.util.Set.of(), java.util.Optional.empty());
        HouseholdBirthSceneLeasePrepared admission = new HouseholdBirthSceneLeasePrepared(lease);
        assertEquals(admission, FrontierWorldRuntimeDefinition.payloadCodecs().decode(admission.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(admission)));
        assertTrue(!FrontierHouseholdBirthSceneSupport.permitsCurrentConsumptionIntent(state, prepared.intent()));

        FrontierWorldState preparedScene = state.prepareSceneLease(lease);
        FrontierWorldState hot = preparedScene.transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
        assertTrue(FrontierHouseholdBirthSceneSupport.permitsCurrentConsumptionIntent(hot, prepared.intent()));
        assertEquals(job.participantIds().size(), hot.sceneLeases().get(lease.id()).members().size());
        assertEquals(hot, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(hot)));

        SubjectId deceased = job.participantIds().getFirst();
        FrontierWorldState interrupted = hot.recordActorDeath(new ActorDied(lease.id(), deceased, hot.actorLocations().get(deceased).body(), "test:birth-participant-death"), 101L);
        assertEquals(HouseholdBirthStage.INTERRUPTED, interrupted.humanPopulation().birthJobs().get(job.id()).stage());
        assertEquals(ActorLifeStatus.DEAD, interrupted.actorLocations().get(deceased).condition().status());
        assertTrue(!FrontierHouseholdBirthSceneSupport.permitsCurrentConsumptionIntent(interrupted, prepared.intent()));
    }

    @Test
    void householdBirthRestartPermitsOnlyInspectionOfTheSameUnknownPhysicalReceipt() {
        WorldId world = new WorldId("frontier:birth-scene-restart");
        FrontierWorldState state = stateWithActiveBread(FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L)), new SubjectId("settlement:1"));
        var planned = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L));
        ResidentBirthStarted started = planned.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared prepared = planned.stream().map(event -> event.payload()).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
        state = PopulationBirthProcess.reduceStarted(state, started.job().settlementId(), started);
        state = PopulationBirthProcess.reducePrepared(state, started.job().settlementId(), prepared.intent());
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(started.job().id());
        java.util.Map<SubjectId, BlockPosition> supports = new java.util.LinkedHashMap<>();
        for (SubjectId participant : job.participantIds()) supports.put(participant, state.actorLocations().get(participant).supportingSurface().support());
        SceneLease lease = SceneLease.forCause(new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId("lease:household-birth-restart"), world,
                new HouseholdBirthSceneCause(job.id()), job.position(), new SimInstant(100L), 1L, SceneLeaseStatus.PREPARED,
                job.participantIds().stream().map(participant -> new SceneMember(participant, SceneLease.deterministicEntityId(world, participant))).toList(),
                SceneLease.bodiesAboveSupportCells(supports), java.util.Set.of(), java.util.Optional.empty());
        state = state.prepareSceneLease(lease).transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
        assertTrue(FrontierHouseholdBirthSceneSupport.permitsCurrentConsumptionIntent(state, prepared.intent()));
        state = state.transitionPhysicalIntent(prepared.intent().id(), PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, java.util.Optional.empty(),
                        java.util.Optional.of(PhysicalIntentRecoveryDiagnosticProducer.POPULATION_BIRTH.stamp(prepared.intent())))
                .transitionSceneLease(lease.id(), SceneLeaseStatus.UNKNOWN_AFTER_RESTART);
        state = PopulationBirthProcess.reduceRecoveryUnknown(state, job.settlementId(), prepared.intent().id());
        assertEquals(HouseholdBirthStage.UNKNOWN_AFTER_RESTART, state.humanPopulation().birthJobs().get(job.id()).stage());
        assertTrue(FrontierHouseholdBirthSceneSupport.permitsCurrentConsumptionIntent(state, prepared.intent()));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    @Test
    void coldBirthConsumesOnlyTheExactUnmaterializedDepotStackAndRetainsTheSameDuePermit() {
        FrontierWorldState state = stateWithBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-cold"), 91L)),
                new SubjectId("settlement:1"));
        var planned = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L));
        ResidentBirthStarted started = planned.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        ResidentBirthFoodConsumed consumed = planned.stream().map(event -> event.payload()).filter(ResidentBirthFoodConsumed.class::isInstance)
                .map(ResidentBirthFoodConsumed.class::cast).findFirst().orElseThrow();
        assertEquals(consumed, FrontierWorldRuntimeDefinition.payloadCodecs().decode(consumed.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(consumed)));
        state = PopulationBirthProcess.reduceStarted(state, started.job().settlementId(), started);
        state = PopulationBirthProcess.reduceColdFoodConsumed(state, started.job().settlementId(), consumed);
        assertEquals(HouseholdBirthStage.DUE, state.humanPopulation().birthJobs().get(started.job().id()).stage());
        assertEquals(63, state.inventory().items().get(started.job().foodItemId()).count());
        assertTrue(state.physicalIntents().isEmpty(), "COLD retained custody does not manufacture a Minecraft observation boundary");
        var completion = PopulationBirthProcess.planCompletion(state, new ScheduledAction(new io.farfrontier.palemirror.frontier.v3.api.ScheduleId("schedule:resident-birth-complete-cold"),
                new SimInstant(300L), 0, started.job().id(), "frontier.population.birth.complete", 1));
        FrontierWorldState completed = PopulationBirthProcess.reduceBorn(state, started.job().settlementId(), (ResidentBorn) completion.getFirst().payload());
        assertEquals(HouseholdBirthStage.COMPLETED, completed.humanPopulation().birthJobs().get(started.job().id()).stage());
        assertEquals(completed, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(completed)));
    }

    @Test
    void birthReviewWaitsWithoutCreatingAHiddenPopulationWhenNoOwnedActiveFoodExists() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-no-food"), 91L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        var proposed = PopulationBirthProcess.planReview(state, PopulationBirthProcess.review(settlement.id(), 1, 100L));
        assertEquals(1, proposed.size());
        assertTrue(proposed.getFirst().payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created);
        assertTrue(state.humanPopulation().birthJobs().isEmpty());
    }

    @Test
    void releasedReferenceReplicaRemainsColdEligibleButLiveCustodyExcludesACompetingBirthPermit() {
        FrontierWorldState active = stateWithBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-reference"), 91L)),
                new SubjectId("settlement:1"));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
        PhysicalReplicaRecord replica = PhysicalReplicaRecord.expected(depot, ReferenceContainerCustody.semanticKind(active, depot), 7L,
                ReferenceContainerCustody.canonicalFingerprint(active, depot), ReferenceContainerCustody.provenance(depot));
        FrontierWorldState released = active.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(PhysicalReplicaCustodyState.empty().declare(replica)));

        var proposed = PopulationBirthProcess.planReview(released, PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L));

        assertEquals(4, proposed.size(), "a safely released unmaterialized reference depot remains COLD eligible despite retained replica history");
        assertTrue(proposed.getFirst().payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created);
        assertTrue(proposed.get(1).payload() instanceof ResidentBirthStarted);
        assertTrue(proposed.get(2).payload() instanceof ResidentBirthFoodConsumed);
        assertTrue(proposed.get(3).payload() instanceof io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created);

        PhysicalReplicaCustodyState heldCustody = PhysicalReplicaCustodyState.empty().declare(replica)
                .observe(depot, 7L, 1L, replica.fingerprint(), replica.provenance(), 7L)
                .acquire(new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(depot), depot, ReferenceContainerCustody.PROVIDER_ID,
                        1L, 7L, 2L, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        FrontierWorldState held = released.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(heldCustody));

        assertEquals(1, PopulationBirthProcess.planReview(held, PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L)).size(),
                "a live reference custodian excludes a competing birth-consumption permit");
    }

    @Test
    void conflictedReferenceDepotRejectsOnlyItsBirthFoodWhileHiveScopeRemainsEligible() {
        FrontierWorldState stocked = stateWithBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-conflicted-reference"), 91L)),
                new SubjectId("settlement:1"));
        SubjectId depot = FrontierWorldState.depotId(new SubjectId("settlement:1"));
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
    void schedulerAndPhysicalTransitionAdmitExactlyOneResidentOnlyAfterTheConfirmedStackReceipt() {
        WorldId world = new WorldId("frontier:birth-scheduled");
        var base = FrontierWorldRuntimeDefinition.configuration(world, 91L);
        FrontierWorldState active = stateWithActiveBread(base.initialState(), base.initialState().bootstrap().settlements().getFirst().id());
        SubjectId settlement = active.bootstrap().settlements().getFirst().id();
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> configuration = new FrontierEngineConfiguration<>(world, active, base.initialInstant(),
                base.commandPlanner(), base.scheduledPlanner(), base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(),
                java.util.List.of(PopulationBirthProcess.review(settlement, 1, 100L)), base.transactionCommitter());
        var engine = FrontierEngines.create(configuration);
        engine.advanceTo(new SimInstant(100L), new WorkBudget(16, 64));
        FrontierWorldState permitted = state(engine);
        ResidentBirthJob job = permitted.humanPopulation().birthJobs().values().stream().findFirst().orElseThrow();
        assertTrue(permitted.humanPopulation().resident(job.resident().id()) == null);

        PhysicalIntentTransition running = new PhysicalIntentTransition(job.consumptionIntentId(), PhysicalIntentStatus.RUNNING, java.util.Optional.empty());
        assertInstanceOf(CommandResult.Accepted.class, engine.submit(command(world, engine, "command:birth-running", running)));
        ExactItemConsumedObservation receipt = new ExactItemConsumedObservation(new PhysicalObservationId("observation:birth-scheduled"), job.consumptionIntentId(), job.foodItemId(), 64, 63);
        PhysicalIntentTransition confirmed = new PhysicalIntentTransition(job.consumptionIntentId(), PhysicalIntentStatus.CONFIRMED, java.util.Optional.of(receipt));
        assertInstanceOf(CommandResult.Accepted.class, engine.submit(command(world, engine, "command:birth-confirmed", confirmed)));
        assertTrue(state(engine).humanPopulation().resident(job.resident().id()) == null);

        engine.advanceTo(new SimInstant(300L), new WorkBudget(16, 64));
        FrontierWorldState due = state(engine);
        assertEquals(null, due.humanPopulation().resident(job.resident().id()), "HOT birth waits for its native household observation");
        assertEquals(63, due.inventory().items().get(job.foodItemId()).count());
    }

    @Test
    void unknownFoodEffectRetainsTheExactPermitForPostRestartInspectionWithoutInventingAResidentOrDiscardingFood() {
        FrontierWorldState state = stateWithActiveBread(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:birth-unknown"), 91L)),
                new SubjectId("settlement:1"));
        ScheduledAction review = PopulationBirthProcess.review(new SubjectId("settlement:1"), 1, 100L);
        var planned = PopulationBirthProcess.planReview(state, review);
        ResidentBirthStarted started = planned.stream().map(event -> event.payload()).filter(ResidentBirthStarted.class::isInstance)
                .map(ResidentBirthStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared prepared = planned.stream().map(event -> event.payload()).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
        state = PopulationBirthProcess.reduceStarted(state, started.job().settlementId(), started);
        state = PopulationBirthProcess.reducePrepared(state, started.job().settlementId(), prepared.intent());
        state = state.transitionPhysicalIntent(prepared.intent().id(), PhysicalIntentStatus.RUNNING, java.util.Optional.empty());
        PhysicalIntentTransition unknown = new PhysicalIntentTransition(prepared.intent().id(), PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, java.util.Optional.empty());
        var outcome = PopulationBirthProcess.planTransition(state, prepared.intent(), unknown, 110L);
        state = state.transitionPhysicalIntent(prepared.intent().id(), PhysicalIntentStatus.UNKNOWN_AFTER_RESTART, java.util.Optional.empty(),
                java.util.Optional.of(PhysicalIntentRecoveryDiagnosticProducer.POPULATION_BIRTH.stamp(prepared.intent())));
        state = PopulationBirthProcess.reduceRecoveryUnknown(state, started.job().settlementId(), prepared.intent().id());
        assertEquals(1, outcome.size(), "unknown observation retains the permit rather than manufacturing an immediate cancellation");
        assertEquals(HouseholdBirthStage.UNKNOWN_AFTER_RESTART, state.humanPopulation().birthJobs().get(started.job().id()).stage());
        state = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state));
        assertTrue(state.humanPopulation().resident(started.job().resident().id()) == null);
        assertTrue(state.inventory().items().containsKey(started.job().foodItemId()));

        ExactItemConsumedObservation receipt = new ExactItemConsumedObservation(new PhysicalObservationId("observation:birth-unknown-confirmed"), prepared.intent().id(),
                started.job().foodItemId(), 64, 63);
        state = state.transitionPhysicalIntent(prepared.intent().id(), PhysicalIntentStatus.CONFIRMED, java.util.Optional.of(receipt));
        state = PopulationBirthProcess.reduceConfirmedFoodReceipt(state, started.job().settlementId(), prepared.intent().id());
        assertEquals(HouseholdBirthStage.DUE, state.humanPopulation().birthJobs().get(started.job().id()).stage());
    }

    @Test
    void housingIsAPhysicalCapacityGateRatherThanASecondMutablePopulationCounter() {
        WorldId world = new WorldId("frontier:housing-capacity");
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(world, 91L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        SettlementStructure housing = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HOUSING).findFirst().orElseThrow();

        assertEquals(state.bootstrap().ruleset().facilityCapacity().intactHousingBeds(), SettlementFacilityCapability.housingCapacity(state, settlement.id()));
        assertEquals(settlement.residents().size(), SettlementFacilityCapability.livingResidents(state, settlement.id()));
        assertEquals(state.bootstrap().ruleset().facilityCapacity().damagedHousingBeds(),
                SettlementFacilityCapability.forCondition(state.bootstrap().ruleset(), StructureKind.HOUSING, StructureCondition.DAMAGED).residentCapacity());

        FrontierWorldState destroyed = state.withStructureCondition(housing.id(), StructureCondition.DESTROYED);
        assertEquals(0, SettlementFacilityCapability.housingCapacity(destroyed, settlement.id()));
        ResidentProfile parent = destroyed.humanPopulation().resident(settlement.residents().getFirst().id());
        ResidentProfile newborn = new ResidentProfile(new SubjectId("resident:1-housing-blocked"), parent.householdId(), settlement.id(),
                ResidentRole.FARMER, 0L, parent.skills());
        ResidentBirthJob permit = new ResidentBirthJob(new SubjectId("job:resident-birth-housing-blocked"), settlement.id(), parent.householdId(),
                new SubjectId("item:bootstrap-1-wheat"), new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId("intent:resident-birth-housing-blocked"), newborn, settlement.anchor());
        assertThrows(IllegalArgumentException.class, () -> destroyed.startResidentBirth(permit));

        FrontierObjectBoard board = FrontierReadabilityPlan.compile(state).boards().get(housing.id());
        assertTrue(board.text().contains(settlement.residents().size() + " / " + state.bootstrap().ruleset().facilityCapacity().intactHousingBeds() + " RESIDENTS"));
    }

    private static FrontierWorldState state(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine) {
        return new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
    }

    private static FrontierWorldState stateWithActiveBread(FrontierWorldState state, SubjectId settlementId) {
        state = stateWithBread(state, settlementId);
        SubjectId depot = FrontierWorldState.depotId(settlementId);
        return state.withInventory(state.inventory().withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED).withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE));
    }

    private static FrontierWorldState stateWithBread(FrontierWorldState state, SubjectId settlementId) {
        SubjectId depot = FrontierWorldState.depotId(settlementId); SubjectId bread = new SubjectId("item:birth-test-bread");
        ExactInventory inventory = state.inventory().store(new ExactItemStack(bread, settlementId, PopulationBirthProcess.BREAD, 64,
                new InventoryCustody.ContainerSlot(depot, 1)));
        return state.withInventory(inventory);
    }
    private static FrontierCommand command(WorldId world, io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine,
                                           String id, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        CommandId command = new CommandId(id); var checkpoint = engine.checkpoint();
        return new FrontierCommand(1, command, world, checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(command), payload);
    }
}
