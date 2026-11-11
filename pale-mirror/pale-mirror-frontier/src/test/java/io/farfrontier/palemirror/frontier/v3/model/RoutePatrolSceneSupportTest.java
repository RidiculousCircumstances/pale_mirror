package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;

import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEngine;
import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure patrol boundary: semantic arrival acknowledges independently inspected common body poses. */
class RoutePatrolSceneSupportTest {
    private static RoutePatrolFormationObserved observation(FrontierWorldState state, RoutePatrol patrol, SceneLeaseId lease,
            java.util.Map<SubjectId, BodyPosition> bodies,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup executions) {
        return new RoutePatrolFormationObserved(patrol.taskId(), lease, state.sceneLeases().get(lease).revision(), bodies,
                PatrolFormationStep.capture(patrol), new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationGroup(
                        executions.members().stream().map(id -> new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                                ActorBodyAuthority.current(state, id.actorId()), id)).toList()));
    }

    @Test
    void savedMidEdgeDepartureRetainsTheOriginalAssemblyAndColumnThroughRecovery() throws Exception {
        for (boolean marching : List.of(false, true)) {
            var state = patrolState(new WorldId("frontier:patrol-rejoin-" + marching));
            var patrol = state.strategicPlans().routePatrols().values().iterator().next();
            while (marching && patrol.status() == RoutePatrolStatus.ASSEMBLING) {
                state = io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess.reduceFormationAdvanced(state, patrol.settlementId(),
                        new RoutePatrolFormationAdvanced(patrol.taskId(), PatrolFormationStep.capture(patrol), RoutePatrolExecutionAuthority.current(state, patrol)));
                patrol = state.strategicPlans().routePatrols().get(patrol.taskId());
            }
            var original = patrol;
            var candidate = FrontierRoutePatrolSceneSupport.candidates(state).getFirst();
            var lease = patrolLease(state, new SceneLeaseId("lease:patrol-rejoin-" + marching), candidate, 1L);
            state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
            var originalBodies = FrontierRoutePatrolSceneSupport.bodies(patrol);
            var nextBodies = FrontierRoutePatrolSceneSupport.bodies(patrol.advanceFormation());
            var displaced = marching ? patrol.guardId() : patrol.memberIds().stream()
                    .filter(actor -> !originalBodies.get(actor).equals(nextBodies.get(actor))).findFirst().orElseThrow();
            state = ModeledActorBodyFacts.inspected(state, displaced, nextBodies.get(displaced));
            var beforeDeparture = state;
            var stale = new RoutePatrolFormationAdvanced(patrol.taskId(), PatrolFormationStep.capture(patrol), RoutePatrolExecutionAuthority.current(state, patrol));
            try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, start, goal) -> {
                throw new AssertionError("patrol departure must record observed facts without any route query");
            })) {
                state = ModeledActorBodyFacts.unloaded(state, displaced);
            }
            var retained = state.strategicPlans().routePatrols().get(patrol.taskId());
            assertEquals(original.inspectionRoute(), retained.inspectionRoute());
            assertEquals(original.unit(), retained.unit());
            assertEquals(original.tacticalPlan(), retained.tacticalPlan());
            assertEquals(original.routeIndex(), retained.routeIndex(), "body departure does not award an inspection edge");
            assertEquals(beforeDeparture.actorExecutions(), state.actorExecutions());
            assertEquals(beforeDeparture.inventory(), state.inventory());
            assertEquals(nextBodies.get(displaced), state.actorLocations().get(displaced).body());
            assertEquals(state.actorLocations().get(displaced).body(), FrontierRoutePatrolSceneSupport.bodies(retained).get(displaced));
            if (marching) assertTrue(retained.travel().members().values().stream().allMatch(member -> member.spatial().pending()));
            else assertTrue(retained.assembly().members().get(displaced).spatial().waitingOrigin().isPresent());
            var held = state;
            var currentReceipt = new RoutePatrolFormationAdvanced(retained.taskId(), PatrolFormationStep.capture(retained),
                    RoutePatrolExecutionAuthority.current(held, retained));
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess
                    .reduceFormationAdvanced(held, retained.settlementId(), currentReceipt), "another physically held member excludes COLD");
            for (var actor : patrol.memberIds()) if (!actor.equals(displaced)) state = ModeledActorBodyFacts.unloaded(state, actor);
            state = state.transitionSceneLease(lease.id(), SceneLeaseStatus.DRAINING);
            var observedState = state;
            state = state.releaseSceneLease(lease.id(), patrol.memberIds().stream().map(actor -> new SceneMemberPosition(actor,
                    observedState.actorLocations().get(actor).body(), observedState.actorLocations().get(actor).condition().health())).toList());
            var codec = new FrontierWorldStateCodec(state.bootstrap());
            state = codec.decode(codec.encode(state));
            var recovered = state;
            assertEquals(retained, state.strategicPlans().routePatrols().get(patrol.taskId()));
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess
                    .reduceFormationAdvanced(recovered, retained.settlementId(), stale), "same execution cannot bless a stale spatial predecessor");
            if (marching) {
                var progress = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction(
                        new io.farfrontier.palemirror.frontier.v3.api.ScheduleId("schedule:route-patrol-progress-" + retained.taskId().value().replace(':', '-')),
                        new SimInstant(1), 100, retained.taskId(), "frontier.route_patrol.progress", 1);
                var unknownOrigin = recovered.recordPhysicalDelta(new PhysicalDelta(
                        recovered.actorLocations().get(displaced).supportingSurface().support(), PhysicalDeltaKind.UNKNOWN_SCAR,
                        java.util.Optional.empty(), java.util.Optional.empty(), "fixture:unknown-patrol-departure"));
                var owner = FrontierWorldRuntimeDefinition.configuration(unknownOrigin.bootstrap()).scheduledPlanner();
                var missingFacts = owner.advice(unknownOrigin, progress, progress.dueAt()).orElseThrow().prepare()
                        .hold(unknownOrigin, progress.dueAt()).orElseThrow();
                assertEquals(progress, missingFacts.proof().action(), "missing departure geometry retains its original deadline");
                assertFalse(missingFacts.proof().stillHeld().test(recovered), "known departure facts reopen the same operation");
                for (var status : List.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.SAFETY_LIMIT)) {
                    var queries = new java.util.concurrent.atomic.AtomicInteger();
                    var waits = new io.farfrontier.palemirror.frontier.v3.process.PedestrianPlanningWakeIndex();
                    try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, start, goal) -> {
                        queries.incrementAndGet();
                        return new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult(status, List.of(), 0, 0, "test:patrol-pending");
                    }); var continuation = io.farfrontier.palemirror.frontier.v3.process.PedestrianPlanningContinuations.bind(waits)) {
                        var pending = FrontierWorldRuntimeDefinition.planScheduled(recovered, progress);
                        assertEquals(1, pending.size());
                        var retry = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class,
                                pending.getFirst().payload());
                        assertEquals(retained.taskId(), retry.action().subject());
                        assertEquals("frontier.route_patrol.progress", retry.action().kind());
                        assertEquals(1, queries.get(), "pending selection cannot fall back to a synchronous search");
                        if (status == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING) {
                            assertEquals(1, waits.waitingCount());
                            waits.remove(progress.id());
                            io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog.restorePlanningWaits(
                                    FrontierWorldRuntimeDefinition.processRegistry(), recovered,
                                    new io.farfrontier.palemirror.frontier.v3.api.FrontierExecutionView(recovered.bootstrap().worldId(),
                                            new io.farfrontier.palemirror.frontier.v3.api.Revision(0), progress.dueAt(), List.of(retry.action())));
                            assertEquals(0, waits.waitingCount(), "a future patrol is not previewed during recovery");
                            io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog.restorePlanningWaits(
                                    FrontierWorldRuntimeDefinition.processRegistry(), recovered,
                                    new io.farfrontier.palemirror.frontier.v3.api.FrontierExecutionView(recovered.bootstrap().worldId(),
                                            new io.farfrontier.palemirror.frontier.v3.api.Revision(0), retry.action().dueAt(), List.of(retry.action())));
                            assertEquals(0, waits.waitingCount(), "owner preparation replaces synchronous recovery preview");
                            var planner = FrontierWorldRuntimeDefinition.configuration(recovered.bootstrap()).scheduledPlanner();
                            var prepared = planner.advice(recovered, progress, progress.dueAt()).orElseThrow().prepare();
                            var waiting = prepared.hold(recovered, progress.dueAt()).orElseThrow();
                            assertEquals(progress, waiting.proof().action(), "the original due action owns the unresolved approach");
                            waiting.activate().run();
                            assertEquals(1, waits.waitingCount(), "the owner reacquires its exact calculation dependency on activation");
                        }
                    }
                }
            }
            var planned = PatrolSpatialContinuation.plan(state, retained);
            var beforeSelection = state;
            var payloads = FrontierWorldRuntimeDefinition.payloadCodecs();
            assertEquals(planned, payloads.decode(planned.type(), payloads.encode(planned)));
            var reversed = new java.util.LinkedHashMap<>(planned.approaches());
            var selectedActor = reversed.keySet().stream().filter(actor -> reversed.get(actor).path().size() > 1).findFirst();
            if (selectedActor.isPresent()) {
                var actor = selectedActor.orElseThrow();
                var route = reversed.get(actor);
                reversed.put(actor, new io.farfrontier.palemirror.frontier.v3.model.navigation.TraversalRejoin(route.path().reversed(), 0));
                var forged = new RoutePatrolSpatialPlanned(planned.taskId(), planned.predecessor(), reversed, planned.executions());
                assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess
                        .reduceSpatialPlanned(beforeSelection, retained.settlementId(), forged));
            }
            try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, start, goal) -> {
                throw new AssertionError("patrol selection replay may not calculate paths");
            })) {
                var commandId = new CommandId("command:patrol-selected-approach");
                var command = new FrontierCommand(FrontierCommand.LEGACY_SCHEMA_VERSION, commandId, state.bootstrap().worldId(),
                        new io.farfrontier.palemirror.frontier.v3.api.Revision(0), new SimInstant(1),
                        FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(commandId), planned);
                var accepted = assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan.Accepted.class,
                        FrontierWorldRuntimeDefinition.planCommand(state, command));
                assertEquals(planned, accepted.events().getFirst().payload(), "the registered HOT command retains exactly the producer proof");
                state = io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess.reduceSpatialPlanned(state, retained.settlementId(),
                        (RoutePatrolSpatialPlanned) payloads.decode(planned.type(), payloads.encode(planned)));
            }
            assertEquals(beforeSelection.actorLocations(), state.actorLocations(), "adoption cannot move any member");
            assertEquals(beforeSelection.actorExecutions(), state.actorExecutions());
            assertEquals(beforeSelection.inventory(), state.inventory());
            var selectedPatrol = state.strategicPlans().routePatrols().get(retained.taskId());
            var selectedState = state;
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess
                    .reduceSpatialPlanned(selectedState, retained.settlementId(), planned), "duplicate selection must fail before progress");
            var selectedReceipt = new RoutePatrolFormationAdvanced(retained.taskId(), PatrolFormationStep.capture(selectedPatrol),
                    RoutePatrolExecutionAuthority.current(state, selectedPatrol));
            var expected = selectedPatrol.advanceFormation();
            assertEquals(selectedReceipt, payloads.decode(selectedReceipt.type(), payloads.encode(selectedReceipt)));
            var target = FrontierRoutePatrolSceneSupport.bodies(expected).get(displaced).supportingSurface().support().offset(0, 1, 0);
            var blocked = state.recordPhysicalDelta(new PhysicalDelta(target, PhysicalDeltaKind.UNKNOWN_SCAR,
                    Optional.empty(), Optional.empty(), "player:patrol-approach-block"));
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess
                    .reduceFormationAdvanced(blocked, retained.settlementId(), selectedReceipt), "known physical closure cannot be crossed in COLD");
            state = io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess.reduceFormationAdvanced(state, retained.settlementId(), selectedReceipt);
            assertEquals(expected, state.strategicPlans().routePatrols().get(retained.taskId()));
            var afterAdvance = state;
            expected.memberIds().forEach(actor -> assertEquals(FrontierRoutePatrolSceneSupport.bodies(expected).get(actor),
                    afterAdvance.actorLocations().get(actor).body()));
            var advanced = state;
            assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess
                    .reduceFormationAdvanced(advanced, retained.settlementId(), selectedReceipt), "duplicate approach receipt cannot advance a second edge");
        }
    }

    @Test
    void capturedHotFormationRejectsObsoleteBodyAndScopeWithoutWritingPositions() {
        var state = patrolState(new WorldId("frontier:patrol-receipt-fencing"));
        var candidate = FrontierRoutePatrolSceneSupport.candidates(state).getFirst();
        var lease = patrolLease(state, new SceneLeaseId("lease:patrol-receipt-fencing"), candidate, 1L);
        state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
        var patrol = state.strategicPlans().routePatrols().get(candidate.taskId());
        var targets = FrontierRoutePatrolSceneSupport.bodies(patrol.advanceFormation());
        var receipt = observation(state, patrol, lease.id(), targets, RoutePatrolExecutionAuthority.current(state, patrol));
        for (var entry : targets.entrySet()) state = ModeledActorBodyFacts.inspected(state, entry.getKey(), entry.getValue());
        var inspected = state;
        var staleBodies = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationGroup(receipt.actuations().members().stream()
                .map(id -> new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                        new ActorBodyId(id.body().actorId(), id.body().physicalEpoch() + 1), id.execution())).toList());
        assertThrows(IllegalArgumentException.class, () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(inspected, patrol,
                new RoutePatrolFormationObserved(receipt.taskId(), receipt.leaseId(), receipt.leaseRevision(), targets, receipt.predecessor(), staleBodies)));
        assertThrows(IllegalArgumentException.class, () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(inspected, patrol,
                new RoutePatrolFormationObserved(receipt.taskId(), receipt.leaseId(), receipt.leaseRevision() + 1, targets,
                        receipt.predecessor(), receipt.actuations())));
        var advanced = FrontierRoutePatrolSceneSupport.advanceFormationObserved(inspected, patrol, receipt);
        assertEquals(inspected.actorLocations(), advanced.actorLocations());
        assertThrows(IllegalArgumentException.class, () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(advanced,
                advanced.strategicPlans().routePatrols().get(patrol.taskId()), receipt));
    }
    @Test
    void observedFormationArrivalAdvancesTheWholeRetainedRosterAndLeaseFormation() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-scene"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:route-patrol-test");
        var world = state.bootstrap().worldId();
        SceneLease lease = SceneLease.forCause(leaseId, world, new RoutePatrolSceneCause(candidate.taskId()),
                candidate.handoffPosition(), new SimInstant(10), 1L, SceneLeaseStatus.PREPARED,
                candidate.memberBodies().keySet().stream().sorted().map(id -> new SceneMember(id,
                        SceneLease.deterministicEntityId(world, leaseId, id))).toList(), Set.of(), Optional.empty());
        state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        RoutePatrol before = state.strategicPlans().routePatrols().get(candidate.taskId());
        RoutePatrol expected = before.advanceFormation();
        var targets = FrontierRoutePatrolSceneSupport.bodies(expected);

        var observed = observation(state, before, leaseId, targets, RoutePatrolExecutionAuthority.current(state, before));
        for (var entry : targets.entrySet()) state = ModeledActorBodyFacts.inspected(state, entry.getKey(), entry.getValue());
        var inspected = state;
        FrontierWorldState advanced = FrontierRoutePatrolSceneSupport.advanceFormationObserved(state, before, observed);

        assertEquals(expected, advanced.strategicPlans().routePatrols().get(candidate.taskId()));
        assertEquals(FrontierRoutePatrolSceneSupport.bodies(expected), advanced.sceneLeases().get(leaseId).memberBodies(advanced.actorLocations()));
        targets.forEach((actor, body) -> assertEquals(body, advanced.actorLocations().get(actor).body(),
                "semantic arrival acknowledges, but never writes, the common inspected position"));
        assertEquals(inspected.actorLocations(), advanced.actorLocations());
        assertNotEquals(before, expected);
    }

    @Test
    void forgedOrSkippedArrivalDoesNotAdvancePatrolOrLease() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-scene-negative"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:route-patrol-test-negative");
        var world = state.bootstrap().worldId();
        SceneLease lease = SceneLease.forCause(leaseId, world, new RoutePatrolSceneCause(candidate.taskId()),
                candidate.handoffPosition(), new SimInstant(10), 1L, SceneLeaseStatus.PREPARED,
                candidate.memberBodies().keySet().stream().sorted().map(id -> new SceneMember(id,
                        SceneLease.deterministicEntityId(world, leaseId, id))).toList(), Set.of(), Optional.empty());
        state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(candidate.taskId());

        FrontierWorldState hot = state;
        assertThrows(IllegalArgumentException.class, () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(hot, patrol,
                observation(hot, patrol, leaseId, FrontierRoutePatrolSceneSupport.bodies(patrol), RoutePatrolExecutionAuthority.current(hot, patrol))));
        assertEquals(patrol, state.strategicPlans().routePatrols().get(candidate.taskId()));
        assertEquals(candidate.memberBodies(), state.sceneLeases().get(leaseId).memberBodies(state.actorLocations()));
        var current = RoutePatrolExecutionAuthority.current(hot, patrol);
        var stale = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup(current.members().stream()
                .map(id -> new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(
                        id.actorId(), id.activityKind(), id.activityOwnerId(), id.generation() + 1)).toList());
        var next = FrontierRoutePatrolSceneSupport.bodies(patrol.advanceFormation());
        var codec = new FrontierWorldStateCodec();
        byte[] before = codec.encode(hot);
        assertThrows(IllegalArgumentException.class, () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(
                hot, patrol, observation(hot, patrol, leaseId, next, stale)));
        assertThrows(IllegalArgumentException.class, () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(hot, patrol,
                observation(hot, patrol, leaseId, next, current)), "targets alone are not common physical inspection");
        assertThrows(IllegalArgumentException.class, () -> hot.withChanges(FrontierWorldStateUpdate.begin()
                .actorExecutions(hot.actorExecutions().finish(current.members().getFirst()))));
        assertThrows(IllegalArgumentException.class, () -> observation(hot, patrol, leaseId, next,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup(java.util.List.of(current.members().getFirst()))));
        assertArrayEquals(before, codec.encode(hot));
    }

    @Test
    void reconsideredAuthorityCannotAdmitAdvanceOrReleaseTheRetainedHotPatrol() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-stale-plan"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:route-patrol-stale-plan");
        var world = state.bootstrap().worldId();
        SceneLease lease = SceneLease.forCause(leaseId, world, new RoutePatrolSceneCause(candidate.taskId()),
                candidate.handoffPosition(), new SimInstant(10), 1L, SceneLeaseStatus.PREPARED,
                candidate.memberBodies().keySet().stream().sorted().map(id -> new SceneMember(id,
                        SceneLease.deterministicEntityId(world, leaseId, id))).toList(), Set.of(), Optional.empty());
        state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(candidate.taskId());
        var next = FrontierRoutePatrolSceneSupport.bodies(patrol.advanceFormation());
        SubjectId owner = patrol.settlementId();
        FrontierWorldState reconsidered = state.withStrategicPlans(state.strategicPlans().reconsider(owner,
                state.strategicPlans().requireDecisionAuthority(owner).commitmentIds(), List.of()));

        assertTrue(FrontierRoutePatrolSceneSupport.candidates(reconsidered).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> FrontierRoutePatrolSceneSupport.advanceFormationObserved(reconsidered, patrol,
                        observation(reconsidered, patrol, leaseId, next, RoutePatrolExecutionAuthority.current(reconsidered, patrol))));
        assertThrows(IllegalArgumentException.class,
                () -> FrontierRoutePatrolSceneSupport.validateRelease(reconsidered, reconsidered.sceneLeases().get(leaseId), patrol.memberIds().getFirst(),
                        candidate.memberBodies().get(patrol.memberIds().getFirst())));
    }

    @Test
    void activePatrolFreezesGenericAmbientGoalsWithoutDrainingAnExistingExactBody() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-reservation"));
        RoutePatrol patrol = state.strategicPlans().routePatrols().values().iterator().next();
        assertTrue(patrol.memberIds().stream().allMatch(member -> FrontierSceneAdmission.reservedFromGenericAmbient(state, member)),
                "a retained patrol cursor must freeze generic GUARD motion until the typed scene adopts the same body");
        assertTrue(patrol.memberIds().stream().noneMatch(member -> FrontierSceneAdmission.reserved(state, member)),
                "a pre-scene patrol must not drain a visible resident and recreate it after admission");
    }

    @Test
    void ownedPatrolMemberDeathAtomicallyBlocksTheSameTask() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-death"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:route-patrol-death");
        var world = state.bootstrap().worldId();
        SceneLease lease = SceneLease.forCause(leaseId, world, new RoutePatrolSceneCause(candidate.taskId()),
                candidate.handoffPosition(), new SimInstant(10), 1L, SceneLeaseStatus.PREPARED,
                candidate.memberBodies().keySet().stream().sorted().map(id -> new SceneMember(id,
                        SceneLease.deterministicEntityId(world, leaseId, id))).toList(), Set.of(), Optional.empty());
        state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        SubjectId dead = state.strategicPlans().routePatrols().get(candidate.taskId()).memberIds().getFirst();

        var blockedAlive = state.withChanges(FrontierWorldStateUpdate.begin().strategicPlans(state.strategicPlans()
                .blockPatrol(candidate.taskId(), RoutePatrolBlockReason.MISSING_OWNED_BODY)
                .transitionTask(candidate.taskId(), StrategicTaskStatus.BLOCKED))
                .actorExecutions(RoutePatrolExecutionAuthority.retired(state, state.strategicPlans().routePatrols().get(candidate.taskId()))));
        var unknown = blockedAlive.transitionSceneLease(leaseId, SceneLeaseStatus.UNKNOWN_AFTER_RESTART);
        unknown = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(unknown));
        assertEquals(SceneLeaseStatus.DRAINING, FrontierSceneBehaviors.recoveredStatus(unknown, unknown.sceneLeases().get(leaseId)));
        var draining = unknown.transitionSceneLease(leaseId, SceneLeaseStatus.DRAINING);
        var captured = lease.members().stream().map(member -> new SceneMemberPosition(member.actorId(),
                draining.actorLocations().get(member.actorId()).body(), draining.actorLocations().get(member.actorId()).condition().health())).toList();
        var closed = draining.releaseSceneLease(leaseId, captured);
        assertEquals(SceneLeaseStatus.CLOSED, closed.sceneLeases().get(leaseId).status());
        assertEquals(blockedAlive.strategicPlans(), closed.strategicPlans());

        FrontierWorldState result = ModeledActorBodyFacts.died(state, dead,
                state.sceneLeases().get(leaseId).memberBody(state.actorLocations(), dead), "test-owned-body-loss", 11L);

        assertEquals(RoutePatrolStatus.BLOCKED, result.strategicPlans().routePatrols().get(candidate.taskId()).status());
        assertEquals(RoutePatrolBlockReason.MISSING_OWNED_BODY,
                result.strategicPlans().routePatrols().get(candidate.taskId()).blockReason().orElseThrow());
        assertEquals(StrategicTaskStatus.BLOCKED, result.strategicPlans().tasks().get(candidate.taskId()).status());
        assertFalse(result.actorLocations().get(dead).condition().status() == ActorLifeStatus.ALIVE);
        assertTrue(candidate.memberBodies().keySet().stream().allMatch(actor -> result.actorExecutions().actors().get(actor).current().isEmpty()));
    }

    @Test
    void exactHotPatrolBodiesReceiveOneDurableFenceAndARecordedDeathRetiresOnlyThatBody() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-recovery-fence"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:route-patrol-recovery-fence");
        var world = state.bootstrap().worldId();
        SceneLease lease = SceneLease.forCause(leaseId, world, new RoutePatrolSceneCause(candidate.taskId()),
                candidate.handoffPosition(), new SimInstant(10), 1L, SceneLeaseStatus.PREPARED,
                candidate.memberBodies().keySet().stream().sorted().map(id -> new SceneMember(id,
                        SceneLease.deterministicEntityId(world, leaseId, id))).toList(), Set.of(), Optional.empty());

        FrontierWorldState prepared = state.prepareSceneLease(lease);
        assertTrue(lease.members().stream().allMatch(member -> prepared.fencedRecovery().current()
                .get(ActorBodyId.recoveryBindingId(member.actorId())).phase() == FencedRecoveryPhase.PREPARED));
        FrontierWorldState hot = FrontierTestActorBodies.present(prepared, lease).transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        assertTrue(lease.members().stream().allMatch(member -> hot.fencedRecovery().current()
                .get(ActorBodyId.recoveryBindingId(member.actorId())).phase() == FencedRecoveryPhase.RUNNING));

        SubjectId dead = lease.members().getFirst().actorId();
        FrontierWorldState afterDeath = ModeledActorBodyFacts.died(hot, dead,
                hot.sceneLeases().get(leaseId).memberBody(hot.actorLocations(), dead), "recovery-fence-death", 11L);
        SubjectId bindingId = ActorBodyId.recoveryBindingId(dead);
        assertFalse(afterDeath.fencedRecovery().current().containsKey(bindingId));
        assertEquals(FencedRecoveryDisposition.REJECT_STALE, afterDeath.fencedRecovery().lateLoad(bindingId,
                FencedRecoveryAsset.BODY, FrontierSceneLeaseStateSupport.recoveryOwner(lease), 1L));
    }

    @Test
    void physicalSceneConflictRetainsTheSameCanonicalBodyAuthorityAndUnrelatedPositions() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-conflict-recovery"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:route-patrol-conflict-recovery");
        SceneLease lease = patrolLease(state, leaseId, candidate, 1L);
        FrontierWorldState conflicted = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(leaseId, SceneLeaseStatus.HOT)
                .transitionSceneLease(leaseId, SceneLeaseStatus.CONFLICT);
        assertEquals(SceneLeaseStatus.CONFLICT, conflicted.sceneLeases().get(leaseId).status());
        assertTrue(lease.members().stream().allMatch(member -> {
            FencedRecoveryBinding binding = conflicted.fencedRecovery().current()
                    .get(ActorBodyId.recoveryBindingId(member.actorId()));
            return binding.phase() == FencedRecoveryPhase.RUNNING && binding.authorityEpoch() == 1L
                    && binding.ownerId().equals(member.actorId());
        }));
        assertEquals(state.actorLocations(), conflicted.actorLocations(), "one local physical ambiguity cannot rewrite unrelated canonical positions");
    }

    @Test
    void suspendedOrUnstartedSceneStillRecordsDeathAndRetiresExactRecoveryAuthority() {
        for (SceneLeaseStatus status : List.of(SceneLeaseStatus.PREPARED, SceneLeaseStatus.HOT,
                SceneLeaseStatus.DRAINING, SceneLeaseStatus.CONFLICT, SceneLeaseStatus.UNKNOWN_AFTER_RESTART, SceneLeaseStatus.CLOSED)) {
            WorldId world = new WorldId("frontier:patrol-death-" + status.name().toLowerCase(java.util.Locale.ROOT));
            FrontierWorldState initial = patrolState(world);
            var candidate = FrontierRoutePatrolSceneSupport.candidates(initial).stream().findFirst().orElseThrow();
            SceneLease lease = patrolLease(initial, new SceneLeaseId("lease:patrol-retained-death"), candidate, 1L);
            var base = FrontierWorldRuntimeDefinition.configuration(world, 41L);
            FrontierEngine<FrontierWorldProjection> engine = FrontierEngines.create(new FrontierEngineConfiguration<>(world, initial,
                    base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(), new FrontierWorldStateCodec(),
                    base.projectionMapper(), base.limits(), base.initialSchedules(), base.transactionCommitter()));
            submit(engine, world, "prepare", new RoutePatrolSceneLeasePrepared(lease));
            FrontierTestActorBodies.present(engine, world, lease);
            if (status != SceneLeaseStatus.PREPARED) submit(engine, world, "hot", new SceneLeaseTransition(lease.id(), SceneLeaseStatus.HOT));
            if (status == SceneLeaseStatus.CLOSED) {
                submit(engine, world, "drain", new SceneLeaseTransition(lease.id(), SceneLeaseStatus.DRAINING));
                var beforeRelease = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
                submit(engine, world, "release", new SceneLeaseReleased(lease.id(), lease.members().stream().map(member ->
                        new SceneMemberPosition(member.actorId(), beforeRelease.actorLocations().get(member.actorId()).body(),
                                beforeRelease.actorLocations().get(member.actorId()).condition().health())).toList()));
            } else if (status != SceneLeaseStatus.PREPARED && status != SceneLeaseStatus.HOT)
                submit(engine, world, "suspend", new SceneLeaseTransition(lease.id(), status));
            var member = lease.members().getFirst();
            var death = ModeledActorBodyFacts.death(new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState()),
                    member.actorId(), lease.memberBody(new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState()).actorLocations(), member.actorId()), "test:retained-body-death");
            submit(engine, world, "death", death);
            var after = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
            assertEquals(ActorLifeStatus.DEAD, after.actorLocations().get(member.actorId()).condition().status(), status.name());
            assertEquals(RoutePatrolStatus.BLOCKED, after.strategicPlans().routePatrols().get(candidate.taskId()).status(), status.name());
            assertEquals(StrategicTaskStatus.BLOCKED, after.strategicPlans().tasks().get(candidate.taskId()).status(), status.name());
            assertTrue(lease.members().stream().noneMatch(participant -> after.actorExecutions()
                    .current(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.ROUTE_PATROL)
                    .containsKey(participant.actorId())), "death retires the exact entire patrol, not its bodies");
            assertEquals(after, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(after)));
            var binding = ActorBodyId.recoveryBindingId(member.actorId());
            assertFalse(after.fencedRecovery().current().containsKey(binding), status.name());
            assertEquals(FencedRecoveryDisposition.REJECT_STALE, after.fencedRecovery().tombstones().get(binding).disposition());
            assertEquals(status == SceneLeaseStatus.HOT ? SceneLeaseStatus.DRAINING
                    : status == SceneLeaseStatus.PREPARED ? SceneLeaseStatus.CONFLICT : status, after.sceneLeases().get(lease.id()).status());
            assertFalse(lease.withStatus(SceneLeaseStatus.CLOSED).retainsMemberCustody(member.actorId()));
            assertThrows(IllegalArgumentException.class, () -> ActorBodyAuthority.died(after, death, FrontierActorDeathConsequences.INSTANCE, 20L));
            var checkpoint = engine.checkpoint();
            var duplicateId = new CommandId("command:duplicate-retained-death");
            assertInstanceOf(CommandResult.Rejected.class, engine.submit(new FrontierCommand(1, duplicateId, world,
                    checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                    CauseChain.root(duplicateId), death)));
            assertEquals(checkpoint.revision(), engine.checkpoint().revision(), "duplicate death must reject before reduction");
        }
    }

    @Test
    void noVisitRestartCannotDiscardAnUninspectedPatrolBodyAndItsPossibleInjury() {
        WorldId world = new WorldId("frontier:route-patrol-no-visit-recovery");
        FrontierWorldState state = patrolState(world);
        FrontierEngineConfiguration<FrontierWorldState, FrontierWorldProjection> base = FrontierWorldRuntimeDefinition.configuration(world, 41L);
        FrontierEngine<FrontierWorldProjection> engine = FrontierEngines.create(new FrontierEngineConfiguration<>(world, state,
                base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(), new FrontierWorldStateCodec(),
                base.projectionMapper(), base.limits(), base.initialSchedules(), base.transactionCommitter()));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLease first = patrolLease(state, new SceneLeaseId("lease:route-patrol-no-visit-first"), candidate, 1L);

        submit(engine, world, "prepare", new RoutePatrolSceneLeasePrepared(first));
        FrontierTestActorBodies.present(engine, world, first);
        submit(engine, world, "hot", new SceneLeaseTransition(first.id(), SceneLeaseStatus.HOT));
        submit(engine, world, "unknown", new SceneLeaseTransition(first.id(), SceneLeaseStatus.UNKNOWN_AFTER_RESTART));
        var before = engine.checkpoint();
        CommandId id = new CommandId("command:route-patrol-no-visit-revoke");
        assertInstanceOf(CommandResult.Rejected.class, engine.submit(new FrontierCommand(
                FrontierCommand.SCHEMA_VERSION, id, world, before.revision(), before.instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(id),
                new SceneLeaseRecoveryRevoked(first.id()))));
        assertEquals(before.revision(), engine.checkpoint().revision());
        FrontierWorldState retained = new FrontierWorldStateCodec().decode(engine.checkpoint().canonicalState());
        assertEquals(SceneLeaseStatus.UNKNOWN_AFTER_RESTART, retained.sceneLeases().get(first.id()).status());
        assertArrayEquals(before.canonicalState(), engine.checkpoint().canonicalState());
    }

    @Test
    void savedPatrolInjuryNeedsCommonObservationBeforeScopeRelease() {
        FrontierWorldState state = patrolState(new WorldId("frontier:route-patrol-stored-injury"));
        FrontierRoutePatrolSceneSupport.Candidate candidate = FrontierRoutePatrolSceneSupport.candidates(state).stream().findFirst().orElseThrow();
        SceneLease lease = patrolLease(state, new SceneLeaseId("lease:route-patrol-stored-injury"), candidate, 1L);
        state = FrontierTestActorBodies.present(state.prepareSceneLease(lease), lease).transitionSceneLease(lease.id(), SceneLeaseStatus.HOT)
                .transitionSceneLease(lease.id(), SceneLeaseStatus.UNKNOWN_AFTER_RESTART)
                .transitionSceneLease(lease.id(), SceneLeaseStatus.DRAINING);
        FrontierWorldState draining = state;
        SubjectId injured = lease.members().getFirst().actorId();
        var captured = lease.members().stream().map(member -> new SceneMemberPosition(member.actorId(),
                lease.memberBody(draining.actorLocations(), member.actorId()), member.actorId().equals(injured)
                        ? io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(18)
                        : draining.actorLocations().get(member.actorId()).condition().health())).toList();
        assertThrows(IllegalArgumentException.class, () -> draining.releaseSceneLease(lease.id(), captured));
        var location = draining.actorLocations().get(injured);
        var checkpointed = ActorBodyAuthority.inspected(draining,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(
                        ActorBodyAuthority.current(draining, injured),
                        io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.SAVED_DEPARTURE,
                        location.body(), location.condition().health(), location.body(),
                        io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(18),
                        draining.actorExecutions().actors().get(injured).current(), java.util.Optional.empty(), java.util.Optional.empty()));
        FrontierWorldState released = checkpointed.releaseSceneLease(lease.id(), captured);
        assertEquals(checkpointed.actorLocations(), released.actorLocations());
        assertEquals(SceneLeaseStatus.CLOSED, released.sceneLeases().get(lease.id()).status());
        assertEquals(io.farfrontier.palemirror.frontier.v3.api.FixedScalar.whole(18),
                released.actorLocations().get(injured).condition().health());
    }

    private static SceneLease patrolLease(FrontierWorldState state, SceneLeaseId leaseId,
                                          FrontierRoutePatrolSceneSupport.Candidate candidate, long revision) {
        var world = state.bootstrap().worldId();
        return SceneLease.forCause(leaseId, world, new RoutePatrolSceneCause(candidate.taskId()), candidate.handoffPosition(),
                SimInstant.ZERO, revision, SceneLeaseStatus.PREPARED, candidate.memberBodies().keySet().stream().sorted()
                        .map(id -> new SceneMember(id, SceneLease.deterministicEntityId(world, leaseId, id))).toList(), Set.of(), Optional.empty());
    }

    private static void submit(FrontierEngine<FrontierWorldProjection> engine, WorldId world, String suffix, FrontierPayload payload) {
        var checkpoint = engine.checkpoint();
        CommandId id = new CommandId("command:route-patrol-no-visit-" + suffix);
        CommandResult result = engine.submit(new FrontierCommand(FrontierCommand.SCHEMA_VERSION, id, world,
                checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(id), payload));
        assertInstanceOf(CommandResult.Accepted.class, result, result.toString());
    }

    private static FrontierWorldState patrolState(WorldId world) {
        FrontierWorldState state = FrontierV3FixtureCatalog.steppedRouteConfiguration(world, 41L).initialState();
        Settlement settlement = state.bootstrap().settlements().getFirst();
        List<ResidentProfile> guards = FrontierWorldStateSupport.availableRouteResidents(state, settlement.id(), HumanCapability.SECURITY);
        SubjectId taskId = new SubjectId("task:route-patrol-scene");
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:route-patrol-scene"), settlement.id(),
                StrategicObjectiveKind.SETTLEMENT_PATROL_OBSTRUCTED_ROUTE, Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(taskId, objective.id(), settlement.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE,
                Optional.empty(), List.of(StrategicTaskRequirement.AVAILABLE_GUARD), List.of(), StrategicTaskStatus.ACTIVE);
        var staged = DeclaredRouteFixtures.stagedPatrol(state, settlement, taskId, guards.getFirst().id(), guards.get(1).id());
        state = staged.state();
        RoutePatrol patrol = RoutePatrol.planned(state, task, settlement, staged.unit());
        state = state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
        return io.farfrontier.palemirror.frontier.v3.process.RoutePatrolProcess.reduceStarted(state, settlement.id(),
                new RoutePatrolStarted(patrol, RoutePatrolExecutionAuthority.admission(state, patrol)));
    }
}
