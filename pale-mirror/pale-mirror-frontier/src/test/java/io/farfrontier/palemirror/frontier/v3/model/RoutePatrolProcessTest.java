package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.process.StrategicObjectiveProcess;
import io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoutePatrolProcessTest {
    @Test
    void ownerAdmissionKeepsItsSelectionAcrossForeignWorkButStartsItsClockAtPublication() {
        var basis = pendingPatrol("frontier:patrol-admission-owner", true);
        var state = basis.state(); var action = basis.action(); var task = basis.task();
        var planner = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        assertTrue(planner.admissionInPreparation(action));
        var advice = planner.advice(state, action, action.dueAt()).orElseThrow();
        assertEquals(task.ownerId(), advice.executionOwner().subject());
        var prepared = advice.prepare();
        var peer = state.bootstrap().settlements().stream().filter(home -> !home.id().equals(task.ownerId()))
                .findFirst().orElseThrow().residents().getFirst().id();
        var foreign = state.withActorBody(peer, state.actorLocations().get(peer).body().offset(1, 0, 0));
        var now = new SimInstant(action.dueAt().ticks() + 100);
        var events = prepared.revalidate(foreign, now).orElseThrow().prepare().get();
        var started = events.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(RoutePatrolStarted.class::isInstance).map(RoutePatrolStarted.class::cast).findFirst().orElseThrow();
        var first = events.stream().map(io.farfrontier.palemirror.frontier.v3.api.ProposedEvent::payload)
                .filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast).findFirst().orElseThrow();
        assertEquals(now.ticks() + state.bootstrap().ruleset().cadence().routePatrolStepInterval(), first.action().dueAt().ticks());
        var actor = started.patrol().guardId();
        var unused = FrontierWorldStateSupport.availableRouteResidents(state, task.ownerId(), HumanCapability.SECURITY).stream()
                .filter(resident -> !started.patrol().memberIds().contains(resident.id())).findFirst().orElseThrow().id();
        var sameTown = foreign.withActorBody(unused, foreign.actorLocations().get(unused).body().offset(1, 0, 0));
        assertTrue(prepared.revalidate(sameTown, now).isPresent(), "an untried local candidate's motion cannot starve a completed selection");
        var changed = foreign.withActorBody(actor, foreign.actorLocations().get(actor).body().offset(1, 0, 0));
        assertTrue(prepared.revalidate(changed, now).isEmpty(), "selected ingress cannot use a stale crew origin");
        var codec = new FrontierWorldStateCodec(); var restored = codec.decode(codec.encode(sameTown));
        var recovered = FrontierWorldRuntimeDefinition.configuration(restored.bootstrap()).scheduledPlanner()
                .advice(restored, action, now).orElseThrow().prepare();
        var accepted = recovered.revalidate(restored, now).orElseThrow().prepare().get();
        var admitted = new ModelEventDriver().apply(restored, accepted, now.ticks());
        assertEquals(StrategicTaskStatus.ACTIVE, admitted.strategicPlans().tasks().get(task.id()).status());
        assertEquals(started.patrol(), admitted.strategicPlans().routePatrols().get(task.id()));
        assertEquals(foreign.actorLocations().get(peer), admitted.actorLocations().get(peer));
        assertEquals(sameTown.actorLocations().get(unused), admitted.actorLocations().get(unused));
        assertTrue(recovered.revalidate(admitted, now).isEmpty(), "the same admission cannot acquire its crew twice");
    }

    @Test
    void passableRouteRefusalBecomesStaleWhenItsOwnRoadIsDamaged() {
        var basis = pendingPatrol("frontier:patrol-admission-negative", false);
        var state = basis.state(); var action = basis.action();
        var planner = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        var prepared = planner.advice(state, action, action.dueAt()).orElseThrow().prepare();
        var local = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var localMotion = state.withActorBody(local, state.actorLocations().get(local).body().offset(1, 0, 0));
        assertTrue(prepared.revalidate(localMotion, action.dueAt()).isPresent(), "a passable-road refusal reads no crew origins");
        var loss = DeclaredRouteFixtures.networkSurface(state.bootstrap(), state.routeTopology(), basis.task().ownerId());
        var changed = state.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)),
                Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "fixture:changed-admission-road"));
        assertTrue(prepared.revalidate(changed, action.dueAt()).isEmpty(), "a no-patrol result proves the absence of its own route loss");
        var events = prepared.revalidate(state, action.dueAt()).orElseThrow().prepare().get();
        var refused = new ModelEventDriver().apply(state, events, action.dueAt().ticks());
        assertEquals(StrategicTaskStatus.BLOCKED, refused.strategicPlans().tasks().get(basis.task().id()).status());
        assertFalse(refused.strategicPlans().routePatrols().containsKey(basis.task().id()));
        assertEquals(state.actorExecutions(), refused.actorExecutions(), "a refusal acquires no participant");
    }

    private record PendingPatrol(FrontierWorldState state, StrategicTask task,
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction action) { }
    private static PendingPatrol pendingPatrol(String world, boolean damage) {
        var state = FrontierWorldRuntimeDefinition.configuration(new WorldId(world), 712L).initialState();
        var home = state.bootstrap().settlements().getFirst();
        var objective = new StrategicObjective(new SubjectId("objective:owner-admission"), home.id(),
                StrategicObjectiveKind.SETTLEMENT_PATROL_OBSTRUCTED_ROUTE, Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        var task = new StrategicTask(new SubjectId("task:owner-admission"), objective.id(), home.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE,
                Optional.empty(), java.util.List.of(StrategicTaskRequirement.AVAILABLE_GUARD), java.util.List.of(), StrategicTaskStatus.PENDING);
        var guards = FrontierWorldStateSupport.availableRouteResidents(state, home.id(), HumanCapability.SECURITY);
        state = DeclaredRouteFixtures.stagedPatrol(state, home, task.id(), guards.getFirst().id(), guards.get(1).id()).state();
        state = state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
        if (damage) {
            var loss = DeclaredRouteFixtures.networkSurface(state.bootstrap(), state.routeTopology(), home.id());
            state = state.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                    Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)),
                    Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "fixture:admission-road-loss"));
        }
        var action = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction(new io.farfrontier.palemirror.frontier.v3.api.ScheduleId(
                "schedule:route-patrol-start-" + task.id().value().replace(':', '-')), new SimInstant(10), 100, task.id(), "frontier.route_patrol.start", 1);
        return new PendingPatrol(state, task, action);
    }

    @Test
    void reportedRoadLossRequiresTheExactCrewToApproachBeforeItCanBeConfirmed() {
        var fixture = FrontierDevelopmentScenarios.routePatrolFixture(new WorldId("frontier:patrol-inspection-range"), 713L);
        var state = fixture.state(); var patrol = state.strategicPlans().routePatrols().get(fixture.taskId());
        var far = patrol.route().get(Math.min(patrol.route().size() - 1, patrol.routeIndex() + 20));
        var distant = state.recordPhysicalDelta(new PhysicalDelta(far, PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "fixture:distant-reported-loss"));
        assertTrue(RoutePatrolInspection.observed(distant, patrol).isEmpty());
        var forged = new RoutePatrolObstructionConfirmed(patrol.taskId(), far, RoutePatrolExecutionAuthority.current(distant, patrol));
        var completed = new io.farfrontier.palemirror.frontier.v3.api.ProposedEvent(patrol.settlementId(),
                new StrategicTaskTransition(patrol.taskId(), StrategicTaskStatus.COMPLETED));
        assertThrows(IllegalArgumentException.class, () -> new ModelEventDriver().apply(distant,
                java.util.List.of(new io.farfrontier.palemirror.frontier.v3.api.ProposedEvent(patrol.settlementId(), forged), completed), 1_001L));
        var near = patrol.route().get(patrol.routeIndex() + 1);
        var approached = distant.recordPhysicalDelta(new PhysicalDelta(near, PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "fixture:approached-reported-loss"));
        assertEquals(Optional.of(near), RoutePatrolInspection.observed(approached, patrol));
        assertEquals(Optional.of(near), RoutePatrolInspection.retained(approached, patrol, patrol.route()));
        var accepted = new RoutePatrolObstructionConfirmed(patrol.taskId(), near, RoutePatrolExecutionAuthority.current(approached, patrol));
        var confirmed = new ModelEventDriver().apply(approached, java.util.List.of(
                new io.farfrontier.palemirror.frontier.v3.api.ProposedEvent(patrol.settlementId(), accepted), completed), 1_001L);
        assertEquals(RoutePatrolStatus.OBSTRUCTION_CONFIRMED, confirmed.strategicPlans().routePatrols().get(patrol.taskId()).status());
    }

    @Test
    void ownerPreparationSurvivesForeignMotionButFencesChangedGeometryAndPhysicalHandoff() {
        var fixture = FrontierDevelopmentScenarios.routePatrolFixture(new WorldId("frontier:patrol-owner-proof"), 713L);
        var state = fixture.state();
        var patrol = state.strategicPlans().routePatrols().get(fixture.taskId());
        var action = RoutePatrolProcess.progress(patrol, 1_001L);
        var planner = FrontierWorldRuntimeDefinition.configuration(state.bootstrap()).scheduledPlanner();
        assertTrue(planner.admissionInPreparation(action));
        var advice = planner.advice(state, action, new SimInstant(1_001L)).orElseThrow();
        assertEquals(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, patrol.settlementId()), advice.executionOwner());
        var prepared = advice.prepare();
        var foreignActor = state.bootstrap().settlements().stream().filter(home -> !home.id().equals(patrol.settlementId()))
                .findFirst().orElseThrow().residents().getFirst().id();
        var foreign = state.withActorBody(foreignActor, state.actorLocations().get(foreignActor).body().offset(1, 0, 0));
        foreign = foreign.recordPhysicalDelta(new PhysicalDelta(foreign.actorLocations().get(foreignActor).supportingSurface().support(),
                PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "fixture:foreign-terrain-loss"));
        var events = prepared.revalidate(foreign, new SimInstant(1_002L)).orElseThrow().prepare().get();
        assertTrue(events.stream().anyMatch(event -> event.payload() instanceof RoutePatrolFormationAdvanced));
        var edge = patrol.advanceFormation();
        var member = patrol.memberIds().getFirst();
        var changed = foreign.recordPhysicalDelta(new PhysicalDelta(FrontierRoutePatrolSceneSupport.bodies(edge).get(member)
                .supportingSurface().support(), PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "fixture:patrol-edge-lost"));
        assertTrue(prepared.revalidate(changed, new SimInstant(1_002L)).isEmpty());
        var held = ActorBodyAuthority.demand(foreign, member);
        assertTrue(prepared.revalidate(held, new SimInstant(1_002L)).isEmpty());
        var waiting = planner.advice(held, action, new SimInstant(1_002L)).orElseThrow().prepare();
        var hold = waiting.hold(held, new SimInstant(1_002L)).orElseThrow();
        assertEquals(action, hold.proof().action());
        assertTrue(hold.proof().stillHeld().test(held));
        assertFalse(hold.proof().stillHeld().test(foreign));
        var codec = new FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(foreign));
        // Recovered immutable geometry has a fresh identity. Rebuild preparation
        // through its registered owner rather than reusing an in-memory query.
        var recovered = FrontierWorldRuntimeDefinition.configuration(restored.bootstrap()).scheduledPlanner()
                .advice(restored, action, new SimInstant(1_003L)).orElseThrow().prepare();
        var selected = recovered.revalidate(restored, new SimInstant(1_004L)).orElseThrow().prepare().get();
        var progressed = new ModelEventDriver().apply(restored, selected, 1_004L);
        assertNotEquals(patrol, progressed.strategicPlans().routePatrols().get(patrol.taskId()));
        assertEquals(foreign.actorLocations().get(foreignActor), progressed.actorLocations().get(foreignActor));
        assertTrue(recovered.revalidate(progressed, new SimInstant(1_005L)).isEmpty());
        assertEquals(progressed, codec.decode(codec.encode(progressed)));
    }

    @Test
    void coldFormationAdvanceMovesEveryExactResidentOnItsNonFlatRetainedEdge() {
        var fixture = FrontierDevelopmentScenarios.routePatrolFixture(new WorldId("frontier:patrol-formation-cold"), 713L);
        FrontierWorldState state = fixture.state();
        RoutePatrol before = state.strategicPlans().routePatrols().get(fixture.taskId());
        RoutePatrol expected = before.advanceFormation();

        FrontierWorldState advanced = RoutePatrolProcess.reduceFormationAdvanced(state, before.settlementId(),
                new RoutePatrolFormationAdvanced(before.taskId(), PatrolFormationStep.capture(before), RoutePatrolExecutionAuthority.current(state, before)));

        assertEquals(expected, advanced.strategicPlans().routePatrols().get(before.taskId()));
        assertEquals(FrontierRoutePatrolSceneSupport.bodies(expected), before.memberIds().stream()
                .collect(java.util.stream.Collectors.toMap(member -> member, member -> advanced.actorLocations().get(member).body())));
        assertNotEquals(FrontierRoutePatrolSceneSupport.bodies(before), FrontierRoutePatrolSceneSupport.bodies(expected),
                "the retained formation must cross a real next edge rather than rewriting a single guard");
    }

    @Test
    void oneColdRosterLossFailsTheExactPatrolInsteadOfSelectingAReplacementGuard() {
        var fixture = FrontierDevelopmentScenarios.routePatrolFixture(new WorldId("frontier:patrol-cold-loss"), 713L);
        FrontierWorldState state = fixture.state();
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(fixture.taskId());
        SubjectId lost = patrol.memberIds().getFirst();
        java.util.Map<SubjectId, ActorLocation> locations = new java.util.LinkedHashMap<>(state.actorLocations());
        ActorLocation before = locations.get(lost);
        locations.put(lost, new ActorLocation(before.body(), ActorCondition.dead(), before.kind(), before.navigationProfile()));
        FrontierWorldState withLoss = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(locations));

        var failure = RoutePatrolFailureDiagnosticProducer.memberLost(patrol.taskId(), RoutePatrolExecutionAuthority.current(state, patrol));
        FrontierWorldState failed = RoutePatrolProcess.reduceFailed(withLoss, patrol.settlementId(), failure);

        assertEquals(RoutePatrolStatus.FAILED, failed.strategicPlans().routePatrols().get(patrol.taskId()).status());
        assertEquals(patrol.memberIds(), failed.strategicPlans().routePatrols().get(patrol.taskId()).memberIds());
        assertThrows(IllegalArgumentException.class,
                () -> RoutePatrolProcess.reduceFailed(state, patrol.settlementId(), failure));
        assertTrue(patrol.memberIds().stream().allMatch(actor -> failed.actorExecutions().actors().get(actor).current().isEmpty()));
    }

    @Test
    void typedBlockedPatrolRoundTripsWithoutConvertingItsReasonIntoRecoveryUnknown() {
        var fixture = FrontierDevelopmentScenarios.routePatrolFixture(new WorldId("frontier:patrol-block-reason"), 713L);
        FrontierWorldState state = fixture.state();
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(fixture.taskId());
        FrontierWorldState blocked = state.withChanges(FrontierWorldStateUpdate.begin().strategicPlans(state.strategicPlans()
                .blockPatrol(patrol.taskId(), RoutePatrolBlockReason.OCCUPIED_NEXT_BODY))
                .actorExecutions(RoutePatrolExecutionAuthority.retired(state, patrol)));

        FrontierWorldState recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(blocked));

        RoutePatrol restored = recovered.strategicPlans().routePatrols().get(patrol.taskId());
        assertEquals(RoutePatrolStatus.BLOCKED, restored.status());
        assertEquals(RoutePatrolBlockReason.OCCUPIED_NEXT_BODY, restored.blockReason().orElseThrow());
    }


    @Test
    void activePatrolGuardCannotBeSelectedForConcurrentRouteWork() {
        FrontierWorldState state = FrontierV3FixtureCatalog.steppedRouteConfiguration(new WorldId("frontier:patrol-claim"), 713L).initialState();
        Settlement settlement = state.bootstrap().settlements().getFirst();
        java.util.List<ResidentProfile> guards = FrontierWorldStateSupport.availableRouteResidents(state, settlement.id(), HumanCapability.SECURITY);
        SubjectId guard = guards.getFirst().id(), scout = guards.get(1).id();
        SubjectId objectiveId = new SubjectId("objective:patrol-claim"), taskId = new SubjectId("task:patrol-claim");
        StrategicObjective objective = new StrategicObjective(objectiveId, settlement.id(), StrategicObjectiveKind.SETTLEMENT_PATROL_OBSTRUCTED_ROUTE,
                Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(taskId, objectiveId, settlement.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE,
                Optional.empty(), java.util.List.of(StrategicTaskRequirement.AVAILABLE_GUARD), java.util.List.of(), StrategicTaskStatus.ACTIVE);
        var staging = DeclaredRouteFixtures.stagedPatrol(state, settlement, taskId, guard, scout);
        state = staging.state();
        RoutePatrol patrol = RoutePatrol.planned(state, taskId, settlement, staging.unit());
        state = state.withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task));
        state = RoutePatrolProcess.reduceStarted(state, settlement.id(),
                new RoutePatrolStarted(patrol, RoutePatrolExecutionAuthority.admission(state, patrol)));

        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)),
                "a patrol on a persisted surveyed grade must hydrate from the same exact topology");

        SubjectId selected = FrontierWorldStateSupport.availableRouteResident(state, settlement.id(), HumanCapability.SECURITY).orElseThrow().id();

        assertNotEquals(guard, selected, "a COLD patrol owns its exact guard until its terminal result");
    }

    @Test
    void exactGuardPatrolCreatesDurableEvidenceAndDefersBypassToSameCellMaintenance() {
        WorldId world = new WorldId("frontier:route-patrol");
        var engine = FrontierEngines.create(DeclaredRouteFixtures.hallStaged(FrontierWorldRuntimeDefinition.configuration(world, 712L)));
        FrontierWorldState initial = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        SubjectId settlement = initial.bootstrap().settlements().getFirst().id();
        BlockPosition obstruction = DeclaredRouteFixtures.networkSurface(initial.bootstrap(), initial.routeTopology(), settlement);
        PhysicalDelta delta = new PhysicalDelta(obstruction, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS, Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)),
                Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:blast");
        CommandId id = new CommandId("command:route-patrol-observation");
        CommandResult result = engine.submit(new FrontierCommand(1, id, world, engine.checkpoint().revision(), engine.checkpoint().instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(id), new PhysicalDeltaObserved(delta)));
        assertInstanceOf(CommandResult.Accepted.class, result, result::toString);
        // The physical observation wakes this affected settlement at the next tick.  Do not
        // accidentally regress this into waiting for the 2,000-tick background review.
        for (long tick = 1L; tick <= 4_000L; tick++) {
            engine.advanceTo(new SimInstant(tick), new WorkBudget(64, 512));
            if (tick % 16 != 0) continue;
            var observed = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
            if (observed.strategicPlans().routePatrols().values().stream()
                    .anyMatch(value -> value.settlementId().equals(settlement) && !value.active())) {
                // Confirmation requests the owning route reconsideration at
                // the next canonical tick. Include that successor, then stop;
                // unrelated later recruitment is not part of this inspection.
                engine.advanceTo(new SimInstant(tick + 1), new WorkBudget(64, 512));
                break;
            }
        }
        assertEquals(io.farfrontier.palemirror.frontier.v3.api.EngineStatus.Kind.ACTIVE,
                engine.status().kind(), engine.status()::toString);
        FrontierWorldState after = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        RoutePatrol patrol = after.strategicPlans().routePatrols().values().stream().filter(value -> value.settlementId().equals(settlement)).findFirst().orElseThrow();
        // The COLD batch intentionally reaches a terminal domain result inside this
        // long deterministic window.  Do not regress this into asserting a fleeting
        // ingress phase merely because the old one-edge cadence made it observable.
        assertEquals(RoutePatrolStatus.OBSTRUCTION_CONFIRMED, patrol.status(),
                () -> "inspection cursor=" + patrol.routeIndex() + ", reason=" + patrol.blockReason());
        assertEquals(Optional.of(obstruction), patrol.obstruction());
        assertEquals(StrategicTaskStatus.COMPLETED, after.strategicPlans().tasks().get(patrol.taskId()).status());
        assertTrue(after.routeConstructions().isEmpty(), "a PM baseline loss must not open a hidden bypass project");
        assertTrue(after.strategicPlans().tasks().values().stream().noneMatch(task -> task.ownerId().equals(settlement)
                && task.kind() == StrategicTaskKind.CONSTRUCT_ROUTE_BYPASS), "a distant hole is not confirmed before the actual patrol reaches it");
        assertEquals(2, patrol.memberIds().size());
        assertFalse(patrol.unit().legacyUnderstrength());
        assertTrue(patrol.memberIds().stream().allMatch(member -> after.actorLocations().containsKey(member)));
    }
}
