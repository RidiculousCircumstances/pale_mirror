package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class AmbientActorProcessTest {
    @Test
    void hungryBodyPresentationNeverPlansAnUnassignedMealRoute() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:ambient-hungry-intent"), 20260918065L));
        var resident = new SubjectId("resident:7-11");
        state = state.withHumanPopulation(state.humanPopulation().accrueHunger(resident, 27_000L));
        try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, from, to) -> {
            throw new AssertionError("physical presentation cannot enqueue an unassigned meal route");
        })) {
            var lease = AmbientActorProcess.nextLease(state, resident,
                    new io.farfrontier.palemirror.frontier.v3.api.SimInstant(27_000L));
            assertEquals(AmbientGoalKind.PATROL, lease.goal());
            assertEquals(state.actorLocations().get(resident).body(), lease.handoffBody());
        }
    }
    @Test
    void retainedFieldJobDoesNotBecomeAnAmbientWorkGoalWhenActivityYields() {
        var fixture = FrontierV3FixtureCatalog.configuration("resident-worker-meal",
                new WorldId("frontier:ambient-worker-activity"), 125L);
        FrontierWorldState state = fixture.initialState();
        var job = (ResourceSiteHarvestJob) state.resourceSites().site(new SubjectId("site:1-wheat-field"))
                .harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        // This is a pure goal-selection check at a yield checkpoint, not a service-exit
        // journey. The post-delivery fixture still occupies the depot's work turn; declare
        // a cleared field position so absence of meal access cannot masquerade as yielding.
        state = state.withActorBody(job.workerId(), state.resourceSites().descriptor(state.bootstrap(), job.siteId())
                .layout().cells().getFirst().workstation().standingBody());
        long workTick = fixture.initialInstant().ticks();

        assertEquals(ResidentActivityChoice.Kind.WORK,
                ResidentActivityCoordinator.assess(state, job.workerId(), workTick).kind());
        assertEquals(AmbientGoalKind.WORK, AmbientActorProcess.goalFor(state, job.workerId(), workTick).kind());

        // The fixture declares this worker's food threshold relative to its actual ingress,
        // not the travel duration of a previously preferred single farmer.
        long freeTick = Math.addExact(workTick, 150L);
        assertEquals(ResidentActivityChoice.Kind.EAT,
                ResidentActivityCoordinator.assess(state, job.workerId(), freeTick).kind());
        assertEquals(AmbientGoalKind.PATROL,
                AmbientActorProcess.goalFor(state, job.workerId(), freeTick).kind());
        assertEquals(state.actorLocations().get(job.workerId()).supportingSurface().support(),
                AmbientActorProcess.goalFor(state, job.workerId(), freeTick).position());
    }

    @Test
    void commonBodyInspectionCapturesExactPositionAndHealth() {
        var worldId = new WorldId("frontier:ambient-observation");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(worldId, 91L));
        SubjectId resident = new SubjectId("resident:1-1");
        ModeledActorBodyFacts.present(engine, resident);
        var before = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        var observation = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(
                ActorBodyAuthority.current(before, resident),
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.INDEXED_LIVING,
                before.actorLocations().get(resident).body(), before.actorLocations().get(resident).condition().health(),
                new BodyPosition(64, 65, 64), FixedScalar.whole(7),
                java.util.Optional.ofNullable(before.actorExecutions().actors().get(resident))
                        .flatMap(io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution::current), java.util.Optional.empty(), java.util.Optional.empty());
        var checkpoint = engine.checkpoint();
        var commandId = new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-observation");
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class, engine.submit(command(worldId, checkpoint, commandId, observation)));
        FrontierWorldState state = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        assertEquals(observation.observedBody(), state.actorLocations().get(resident).body());
        assertEquals(observation.observedHealth(), state.actorLocations().get(resident).condition().health());
        assertEquals(observation, FrontierWorldRuntimeDefinition.payloadCodecs().decode(observation.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(observation)));
    }

    @Test
    void idleNonFarmResidentKeepsALocalPresentationGoalRatherThanClaimingTheSharedWorkshop() {
        var worldId = new WorldId("frontier:ambient-idle-local-goal");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(worldId, 91L));
        FrontierWorldState state = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        SubjectId resident = state.humanPopulation().residents().values().stream()
                .filter(profile -> profile.capability(HumanCapability.AGRICULTURE) < 50
                        && profile.capability(HumanCapability.SECURITY) < 50)
                .map(ResidentProfile::id).findFirst().orElseThrow();

        AmbientActorProcess.AmbientGoal goal = AmbientActorProcess.goalFor(state, resident, 1L);

        assertEquals(HumanAssignmentKind.IDLE, HumanAssignmentProjection.compile(state).assignment(resident).kind());
        assertEquals(AmbientGoalKind.PATROL, goal.kind());
        assertEquals(state.actorLocations().get(resident).body().supportingSurface().support(), goal.position());
    }

    @Test
    void deathIsExactOwnedEvidenceAndRejectsDuplicate() {
        var worldId = new WorldId("frontier:ambient-death");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(worldId, 91L));
        SubjectId resident = new SubjectId("resident:1-1");
        ModeledActorBodyFacts.present(engine, resident);
        FrontierWorldState before = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        var death = ModeledActorBodyFacts.death(before, resident, before.actorLocations().get(resident).body(), "entity:test-player");
        var checkpoint = engine.checkpoint();
        var commandId = new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-death");
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class, engine.submit(command(worldId, checkpoint, commandId, death)));
        FrontierWorldState after = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        assertEquals(ActorLifeStatus.DEAD, after.actorLocations().get(resident).condition().status());
        assertEquals(death, FrontierWorldRuntimeDefinition.payloadCodecs().decode(death.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(death)));
        var duplicate = engine.checkpoint();
        var duplicateId = new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-death-duplicate");
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Rejected.class, engine.submit(command(worldId, duplicate, duplicateId, death)));
    }

    @Test
    void persistedLeaseOwnsHotExecutionAndClosesOnExactCapture() {
        var worldId = new WorldId("frontier:ambient-lease");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(worldId, 91L));
        SubjectId resident = new SubjectId("resident:1-1");
        FrontierWorldState initial = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        AmbientActorLease lease = AmbientActorProcess.nextLease(initial, resident, engine.checkpoint().instant());
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class,
                engine.submit(command(worldId, engine.checkpoint(), new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-prepare"), new AmbientLeasePrepared(lease))));
        ModeledActorBodyFacts.present(engine, resident);
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class,
                engine.submit(command(worldId, engine.checkpoint(), new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-hot"),
                        new AmbientBodyConfirmed(resident, lease.revision(), AmbientBodyConfirmed.Boundary.ADMISSION,
                                lease.handoffBody(), lease.handoffBody(), ActorBodyAuthority.current(new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState()), resident), java.util.Optional.empty()))));
        ModeledActorBodyFacts.inspected(engine, resident, new BodyPosition(65, 64, 64));
        var inspected = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        AmbientLeaseReleased release = new AmbientLeaseReleased(resident, new BodyPosition(65, 64, 64),
                inspected.actorLocations().get(resident).condition().health());
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class,
                engine.submit(command(worldId, engine.checkpoint(), new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-draining"), new AmbientLeaseTransition(resident, AmbientLeaseStatus.DRAINING))));
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class,
                engine.submit(command(worldId, engine.checkpoint(), new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-release"), release)));
        FrontierWorldState closed = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        assertEquals(AmbientLeaseStatus.CLOSED, closed.ambientLeases().get(resident).status());
        assertEquals(release.body(), closed.actorLocations().get(resident).body());
        assertEquals(closed, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(closed)));
    }

    @Test
    void loadedRestartAbsenceClosesOnlyTheUnknownLeaseAndRetainsTheExactActor() {
        var worldId = new WorldId("frontier:ambient-restart-absence");
        var engine = FrontierEngines.create(FrontierWorldRuntimeDefinition.configuration(worldId, 91L));
        SubjectId resident = new SubjectId("resident:1-1");
        FrontierWorldState initial = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        AmbientActorLease lease = AmbientActorProcess.nextLease(initial, resident, engine.checkpoint().instant());
        submitAccepted(engine, worldId, "prepare", new AmbientLeasePrepared(lease));
        ModeledActorBodyFacts.present(engine, resident);
        submitAccepted(engine, worldId, "hot", new AmbientBodyConfirmed(resident, lease.revision(),
                AmbientBodyConfirmed.Boundary.ADMISSION, lease.handoffBody(), lease.handoffBody(), ActorBodyAuthority.current(new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState()), resident), java.util.Optional.empty()));
        submitAccepted(engine, worldId, "unknown", new AmbientLeaseTransition(resident, AmbientLeaseStatus.UNKNOWN_AFTER_RESTART));
        AmbientLeaseRestartAbsenceObserved absence = new AmbientLeaseRestartAbsenceObserved(resident, lease.handoffBody());
        submitAccepted(engine, worldId, "absence", absence);

        FrontierWorldState closed = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        assertEquals(AmbientLeaseStatus.CLOSED, closed.ambientLeases().get(resident).status());
        assertEquals(initial.actorLocations().get(resident), closed.actorLocations().get(resident));
        assertEquals(absence, FrontierWorldRuntimeDefinition.payloadCodecs().decode(absence.type(), FrontierWorldRuntimeDefinition.payloadCodecs().encode(absence)));
        DiagnosticIncident incident = closed.diagnosticIncidents().why(new DiagnosticSubject(DiagnosticSubjectKind.AMBIENT_ACTOR, resident)).orElseThrow();
        assertEquals(DiagnosticReason.AMBIENT_LEASE_RESTART_ABSENCE, incident.diagnostic().reason());
        assertEquals(new DiagnosticOwner(DiagnosticOwnerKind.AMBIENT_LEASE, resident), incident.diagnostic().owner());
        assertEquals("expected=ambient_lease:UNKNOWN_AFTER_RESTART;handoff=" + lease.handoffBody()
                + ";observed=loaded_handoff_anchor_without_exact_body", incident.context().physical());
        assertEquals("INSPECT", incident.diagnostic().disposition().name());

        AmbientLeaseRestartAbsenceObserved forged = new AmbientLeaseRestartAbsenceObserved(resident, lease.handoffBody().offset(1, 0, 0));
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Rejected.class,
                engine.submit(command(worldId, engine.checkpoint(), new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:absence-forged"), forged)));
    }

    private static void submitAccepted(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<?> engine, WorldId worldId,
                                       String suffix, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted.class,
                engine.submit(command(worldId, engine.checkpoint(), new io.farfrontier.palemirror.frontier.v3.api.CommandId("command:ambient-" + suffix), payload)));
    }

    private static io.farfrontier.palemirror.frontier.v3.api.FrontierCommand command(WorldId worldId,
                                                                                       io.farfrontier.palemirror.frontier.v3.api.CheckpointImage checkpoint,
                                                                                       io.farfrontier.palemirror.frontier.v3.api.CommandId commandId,
                                                                                       io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        return new io.farfrontier.palemirror.frontier.v3.api.FrontierCommand(1, commandId, worldId, checkpoint.revision(), checkpoint.instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, io.farfrontier.palemirror.frontier.v3.api.CauseChain.root(commandId), payload);
    }
}
