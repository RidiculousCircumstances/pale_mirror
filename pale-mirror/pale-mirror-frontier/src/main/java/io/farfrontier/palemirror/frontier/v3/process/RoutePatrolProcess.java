package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Objects;

/** COLD guard movement which turns existing physical deltas into bounded route evidence. */
public final class RoutePatrolProcess {
    /** Bounded reactive inspection must not sit behind unrelated recurring world work. */
    static final int REACTIVE_INSPECTION_PRIORITY = 100;
    private RoutePatrolProcess() { }

    static ScheduledAction start(StrategicTask task, long due) {
        if (task.kind() != StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE) throw new IllegalArgumentException("invalid patrol task schedule");
        return new ScheduledAction(new ScheduleId("schedule:route-patrol-start-" + task.id().value().replace(':', '-')), new SimInstant(due), REACTIVE_INSPECTION_PRIORITY,
                task.id(), "frontier.route_patrol.start", 1);
    }

    static List<ProposedEvent> planStart(FrontierWorldState state, ScheduledAction action) {
        return planStart(state, action, action.dueAt().ticks());
    }
    static List<ProposedEvent> planStart(FrontierWorldState state, ScheduledAction action, long now) {
        if (now < action.dueAt().ticks()) throw new IllegalArgumentException("patrol admission precedes its due instant");
        var preparation = new StartPreparation(state, action);
        java.util.Optional<StartDecision> selected;
        do { selected = preparation.advance(); } while (selected.isEmpty());
        return startEvents(selected.orElseThrow(), now, state.bootstrap().ruleset().cadence().routePatrolStepInterval());
    }
    record StartDecision(StrategicTask task, Optional<RoutePatrol> patrol,
            Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionGroup> executions) {
        StartDecision {
            Objects.requireNonNull(task); Objects.requireNonNull(patrol); Objects.requireNonNull(executions);
            if (task.kind() != StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE || task.status() != StrategicTaskStatus.PENDING)
                throw new IllegalArgumentException("patrol admission requires its pending exact task");
            if (patrol.isPresent() != executions.isPresent()) throw new IllegalArgumentException("incomplete patrol admission decision");
            if (patrol.isPresent()) {
                var selected = patrol.orElseThrow();
                if (!selected.taskId().equals(task.id()) || !selected.settlementId().equals(task.ownerId()))
                    throw new IllegalArgumentException("patrol selection has a foreign task or home");
                executions.orElseThrow().requireDeclaration(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.ROUTE_PATROL,
                        task.id(), selected.memberIds());
            }
        }
    }
    static List<ProposedEvent> startEvents(StartDecision selected, long now, long interval) {
        var task = selected.task();
        if (selected.patrol().isEmpty()) return List.of(transition(task, StrategicTaskStatus.BLOCKED));
        var patrol = selected.patrol().orElseThrow();
        return List.of(transition(task, StrategicTaskStatus.ACTIVE), new ProposedEvent(patrol.settlementId(),
                new RoutePatrolStarted(patrol, selected.executions().orElseThrow())),
                schedule(progress(patrol, Math.addExact(now, interval))));
    }
    /** Graph discovery, each ingress search and formation simulation retain
     * their own bounded CPU cursor. Publication does none of those searches. */
    static final class StartPreparation {
        private final FrontierWorldState state;
        private final StrategicTask task;
        private final Settlement settlement;
        private final List<ResidentProfile> candidates;
        private final TraversalTopology inspection;
        private final PatrolAssemblyPreparation assemblySearch;
        private PatrolAssemblyPreparation.Pair pair;
        private final java.util.Map<SubjectId, BodyPosition> readOrigins = new java.util.HashMap<>();
        private int leaderIndex, scoutIndex;
        private Optional<StartDecision> completed = Optional.empty();
        StartPreparation(FrontierWorldState state, ScheduledAction action) {
            this.state = state; task = task(state, action.subject(), StrategicTaskStatus.PENDING);
            settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), task.ownerId());
            if (state.routeTopology().routePassable(state.bootstrap(), settlement.id())) {
                candidates = List.of(); inspection = null; assemblySearch = null;
            } else {
                candidates = FrontierWorldStateSupport.availableRouteResidents(state, settlement.id(), HumanCapability.SECURITY).stream()
                        .filter(resident -> ActorExecutionComposition.LIFECYCLE
                                .mayAdmitVacant(state, resident.id())).toList();
                inspection = candidates.size() < 2 ? null : RoutePatrol.inspectionTopology(state, task, settlement);
                assemblySearch = inspection == null ? null : new PatrolAssemblyPreparation(state, task.id(), settlement, inspection);
            }
        }
        Optional<StartDecision> advance() {
            if (completed.isPresent()) return completed;
            if (pair == null) {
                if (candidates.size() < 2 || leaderIndex >= candidates.size()) return finish(Optional.empty());
                var leader = candidates.get(leaderIndex); var scout = candidates.get(scoutIndex);
                if (++scoutIndex == candidates.size()) { scoutIndex = 0; leaderIndex++; }
                if (leader.id().equals(scout.id())) return Optional.empty();
                readOrigins.put(leader.id(), state.actorLocations().get(leader.id()).body());
                readOrigins.put(scout.id(), state.actorLocations().get(scout.id()).body());
                pair = assemblySearch.pair(RouteUnitManifest.patrol(task.id(), leader.id(), List.of(scout.id())));
            }
            var result = pair.advance(512);
            if (result.isEmpty()) return Optional.empty();
            pair = null;
            var selected = result.orElseThrow().selected();
            if (selected.isEmpty() || !inspection.edgeAfterCursor(0).traversableBy(TraversalCapability.PEDESTRIAN)) return Optional.empty();
            // Capacity already proved every ingress edge with an open first
            // inspection edge. That one retained availability is the only
            // difference in the selected assembly; never simulate it again.
            return finish(Optional.of(RoutePatrol.selected(state, task, settlement, selected.orElseThrow())));
        }
        private Optional<StartDecision> finish(Optional<RoutePatrol> patrol) {
            completed = Optional.of(new StartDecision(task, patrol, patrol.map(value -> RoutePatrolExecutionAuthority.admission(state, value))));
            return completed;
        }
        java.util.Map<SubjectId, BodyPosition> origins() { return java.util.Map.copyOf(readOrigins); }
    }

    record ProgressPlan(List<ProposedEvent> events, boolean waitingForRoute) {
        ProgressPlan { events = List.copyOf(events); }
    }
    static List<ProposedEvent> planProgress(FrontierWorldState state, ScheduledAction action) {
        return prepareProgress(state, action).events();
    }
    static ProgressPlan prepareProgress(FrontierWorldState state, ScheduledAction action) {
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(action.subject());
        if (patrol == null || !patrol.active()) return new ProgressPlan(List.of(), false);
        requireCurrentPlan(state, patrol);
        RoutePatrolExecutionAuthority.current(state, patrol);
        if (state.sceneLeases().values().stream().anyMatch(lease -> lease.status() != SceneLeaseStatus.CLOSED
                && FrontierSceneBehaviors.isRoutePatrol(lease)
                && FrontierSceneBehaviors.routePatrol(lease).taskId().equals(patrol.taskId()))) return new ProgressPlan(List.of(), false);
        if (!ActorExecutionCoordinator.coldAvailable(state, patrol.memberIds()))
            return new ProgressPlan(List.of(schedule(progress(patrol, Math.addExact(action.dueAt().ticks(),
                    state.bootstrap().ruleset().cadence().routePatrolStepInterval())))), false);
        StrategicTask task = task(state, patrol.taskId(), StrategicTaskStatus.ACTIVE);
        RoutePatrol current = patrol;
        List<ProposedEvent> events = new ArrayList<>();
        if (PatrolSpatialContinuation.planningRequired(patrol)) {
            try {
                var selected = PatrolSpatialContinuation.plan(state, patrol);
                current = PatrolSpatialContinuation.adopt(state, patrol, selected);
                events.add(new ProposedEvent(patrol.settlementId(), selected));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() != PedestrianRouteResult.Status.NO_PATH)
                    return new ProgressPlan(List.of(schedule(progress(patrol, Math.addExact(action.dueAt().ticks(),
                            state.bootstrap().ruleset().cadence().routePatrolStepInterval())))), true);
                events.add(new ProposedEvent(patrol.settlementId(), RoutePatrolDiagnosticProducer.NO_OPEN_RETAINED_EDGE.create(
                        patrol.taskId(), RoutePatrolExecutionAuthority.current(state, patrol))));
                events.add(transition(task, StrategicTaskStatus.BLOCKED));
                return new ProgressPlan(events, false);
            }
        }
        // A COLD turn records a bounded sequence of the same one-cell formation receipts that
        // HOT supplies through observed arrivals.  This is not a formation teleport: every
        // reducer validates and persists its predecessor body before moving one named resident.
        // Batching only prevents a distributed, already-canonical home layout from turning an
        // ordinary route inspection into hours of scheduler latency before it can inspect a
        // known loss.
        var inspectionRoute = patrol.route();
        for (int advance = 0; advance < PatrolAssembly.MAX_COLD_ADVANCES; advance++) {
            if (current.memberIds().stream().anyMatch(member -> state.actorLocations().get(member).condition().status() != ActorLifeStatus.ALIVE)) {
                events.add(new ProposedEvent(current.settlementId(), RoutePatrolFailureDiagnosticProducer.memberLost(current.taskId(),
                        RoutePatrolExecutionAuthority.current(state, patrol))));
                events.add(transition(task, StrategicTaskStatus.BLOCKED));
                return new ProgressPlan(events, false);
            }
            java.util.Optional<BlockPosition> obstruction = RoutePatrolInspection.retained(state, current, inspectionRoute);
            if (obstruction.isPresent()) {
                BlockPosition confirmed = obstruction.orElseThrow();
                ScheduledAction reconsideration = StrategicObjectiveProcess.routeReconsideration(current.settlementId(), confirmed, "confirmed",
                        Math.addExact(action.dueAt().ticks(), 1L));
                events.add(new ProposedEvent(current.settlementId(), new RoutePatrolObstructionConfirmed(current.taskId(), confirmed,
                        RoutePatrolExecutionAuthority.current(state, patrol))));
                events.add(transition(task, StrategicTaskStatus.COMPLETED));
                events.add(new ProposedEvent(current.settlementId(), new ScheduleEffect.Created(reconsideration)));
                return new ProgressPlan(events, false);
            }
            if (current.active()) {
                RoutePatrol next;
                try {
                    next = current.advanceFormation();
                } catch (IllegalArgumentException unavailable) {
                    events.add(new ProposedEvent(current.settlementId(), RoutePatrolDiagnosticProducer.NO_OPEN_RETAINED_EDGE.create(current.taskId(),
                            RoutePatrolExecutionAuthority.current(state, patrol))));
                    events.add(transition(task, StrategicTaskStatus.BLOCKED));
                    return new ProgressPlan(events, false);
                }
                // COLD owns the same retained formation edge; no actor/body coordinate is selected here.
                if (!PatrolSpatialContinuation.openFormation(state, current, next)) {
                    events.add(new ProposedEvent(current.settlementId(), RoutePatrolDiagnosticProducer.NO_OPEN_RETAINED_EDGE.create(current.taskId(),
                            RoutePatrolExecutionAuthority.current(state, patrol))));
                    events.add(transition(task, StrategicTaskStatus.BLOCKED));
                    return new ProgressPlan(events, false);
                }
                events.add(new ProposedEvent(current.settlementId(), new RoutePatrolFormationAdvanced(current.taskId(), PatrolFormationStep.capture(current),
                        RoutePatrolExecutionAuthority.current(state, patrol))));
                current = next;
                if (current.status() == RoutePatrolStatus.ROUTE_CLEAR) { events.add(transition(task, StrategicTaskStatus.COMPLETED)); return new ProgressPlan(events, false); }
            }
        }
        events.add(schedule(progress(current, Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().routePatrolStepInterval()))));
        return new ProgressPlan(events, false);
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject, RoutePatrolStarted started) {
        RoutePatrol patrol = started.patrol(); StrategicTask task = task(state, patrol.taskId(), StrategicTaskStatus.ACTIVE);
        if (!subject.equals(patrol.settlementId()) || !task.ownerId().equals(subject) || state.strategicPlans().routePatrols().containsKey(patrol.taskId())) {
            throw new IllegalArgumentException("route patrol start has a foreign owner or duplicate task");
        }
        if (patrol.status() != RoutePatrolStatus.ASSEMBLING
                || !patrol.inspectionRoute().equals(RoutePatrol.inspectionTopology(state, task, FrontierWorldStateSupport.settlement(state.bootstrap(), patrol.settlementId())))) {
            throw new IllegalArgumentException("route patrol start must retain the current canonical route");
        }
        if (!patrol.tacticalPlan().equals(TacticalPlan.routePatrol(task, patrol.unit(), patrol.route()))) {
            throw new IllegalArgumentException("route patrol start has a substituted tactical plan");
        }
        for (var entry : patrol.assembly().bodies().entrySet()) if (!state.actorLocations().get(entry.getKey()).body().equals(entry.getValue())) {
            throw new IllegalArgumentException("route patrol ingress must begin at each exact current resident body");
        }
        started.executions().requireDeclaration(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.ROUTE_PATROL,
                patrol.taskId(), patrol.memberIds());
        return ActorExecutionComposition.LIFECYCLE.prepareVacantGroup(state, started.executions()).commit(state,
                FrontierWorldStateUpdate.begin().strategicPlans(state.strategicPlans().startPatrol(patrol)));
    }

    public static FrontierWorldState reduceSpatialPlanned(FrontierWorldState state, SubjectId subject, RoutePatrolSpatialPlanned planned) {
        var patrol = state.strategicPlans().routePatrols().get(planned.taskId());
        if (patrol == null || !patrol.active() || !patrol.settlementId().equals(subject))
            throw new IllegalArgumentException("patrol approach selection has a foreign or retired owner");
        requireCurrentPlan(state, patrol);
        var next = PatrolSpatialContinuation.adopt(state, patrol, planned);
        return state.withChanges(FrontierWorldStateUpdate.begin().strategicPlans(state.strategicPlans().replacePatrol(next)));
    }

    /** COLD counterpart of one observed HOT formation edge: update every named body atomically. */
    public static FrontierWorldState reduceFormationAdvanced(FrontierWorldState state, SubjectId subject, RoutePatrolFormationAdvanced advanced) {
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(advanced.taskId());
        if (patrol == null || !subject.equals(patrol.settlementId()) || !patrol.active()) {
            throw new IllegalArgumentException("route-patrol formation advance has foreign owner");
        }
        RoutePatrol next = patrol.advanceFormation();
        advanced.predecessor().requireCurrent(patrol);
        RoutePatrolExecutionAuthority.requireCurrent(state, patrol, advanced.executions());
        if (!ActorExecutionCoordinator.coldAvailable(state, patrol.memberIds()))
            throw new IllegalArgumentException("COLD patrol cannot advance physically held participants");
        if (!PatrolSpatialContinuation.openFormation(state, patrol, next))
            throw new IllegalArgumentException("COLD patrol lacks known open geometry for its formation edge");
        java.util.Map<SubjectId, ActorLocation> locations = state.actorLocations();
        for (var entry : FrontierRoutePatrolSceneSupport.bodies(patrol).entrySet()) {
            ActorLocation current = locations.get(entry.getKey());
            if (current == null || !current.body().equals(entry.getValue())) {
                throw new IllegalArgumentException("route-patrol formation advance has a stale resident body");
            }
            locations = ImmutableLookupMap.withEntry(locations, entry.getKey(),
                    current.withBody(FrontierRoutePatrolSceneSupport.bodies(next).get(entry.getKey())));
        }
        var update = FrontierWorldStateUpdate.begin().actorLocations(locations)
                .strategicPlans(state.strategicPlans().advancePatrolFormation(advanced.taskId()));
        if (!next.active()) update.actorExecutions(RoutePatrolExecutionAuthority.retired(state, patrol));
        return state.withChanges(update);
    }

    static FrontierWorldState reduceObstruction(FrontierWorldState state, SubjectId subject, RoutePatrolObstructionConfirmed confirmed) {
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(confirmed.taskId());
        if (patrol == null || !patrol.active() || !subject.equals(patrol.settlementId()) || !state.physicalDeltas().containsKey(confirmed.position())) {
            throw new IllegalArgumentException("route patrol obstruction lacks physical evidence");
        }
        requireCurrentPlan(state, patrol);
        RoutePatrolExecutionAuthority.requireCurrent(state, patrol, confirmed.executions());
        if (!RoutePatrolInspection.observed(state, patrol).equals(Optional.of(confirmed.position())))
            throw new IllegalArgumentException("route patrol observation is outside its current crew inspection reach");
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .strategicPlans(state.strategicPlans().confirmPatrolObstruction(confirmed.taskId(), confirmed.position()))
                .actorExecutions(RoutePatrolExecutionAuthority.retired(state, patrol)));
    }

    /** One named patrol member loss is terminal evidence for this exact roster; no substitute may continue it. */
    public static FrontierWorldState reduceFailed(FrontierWorldState state, SubjectId subject, RoutePatrolFailed failed) {
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(failed.taskId());
        if (patrol == null || !patrol.active() || !subject.equals(patrol.settlementId()) || patrol.memberIds().stream()
                .allMatch(member -> state.actorLocations().get(member).condition().status() == ActorLifeStatus.ALIVE)) {
            throw new IllegalArgumentException("route patrol failure lacks a dead guard");
        }
        requireCurrentPlan(state, patrol);
        RoutePatrolExecutionAuthority.requireCurrent(state, patrol, failed.executions());
        return state.withChanges(FrontierWorldStateUpdate.begin().strategicPlans(state.strategicPlans().failPatrol(failed.taskId()))
                .actorExecutions(RoutePatrolExecutionAuthority.retired(state, patrol)));
    }

    static FrontierWorldState reduceBlocked(FrontierWorldState state, SubjectId subject, RoutePatrolBlocked blocked) {
        RoutePatrol patrol = state.strategicPlans().routePatrols().get(blocked.taskId());
        if (patrol == null || !subject.equals(patrol.settlementId()) || !patrol.active()) throw new IllegalArgumentException("route patrol block has a foreign owner");
        requireCurrentPlan(state, patrol);
        RoutePatrolExecutionAuthority.requireCurrent(state, patrol, blocked.executions());
        return state.withChanges(FrontierWorldStateUpdate.begin().strategicPlans(state.strategicPlans().blockPatrol(blocked.taskId(), blocked.reason()))
                .actorExecutions(RoutePatrolExecutionAuthority.retired(state, patrol)));
    }

    public static ScheduledAction progress(RoutePatrol patrol, long due) { return new ScheduledAction(new ScheduleId("schedule:route-patrol-progress-" + patrol.taskId().value().replace(':', '-')),
            new SimInstant(due), REACTIVE_INSPECTION_PRIORITY, patrol.taskId(), "frontier.route_patrol.progress", 1); }
    private static ProposedEvent transition(StrategicTask task, StrategicTaskStatus status) { return new ProposedEvent(task.ownerId(), new StrategicTaskTransition(task.id(), status)); }
    private static ProposedEvent schedule(ScheduledAction action) { return new ProposedEvent(action.subject(), new ScheduleEffect.Created(action)); }
    private static StrategicTask task(FrontierWorldState state, SubjectId id, StrategicTaskStatus status) {
        StrategicTask task = state.strategicPlans().tasks().get(id);
        if (task == null || task.kind() != StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE || task.status() != status
                || !state.strategicPlans().currentDecisionAuthority(task.authorityId(), task.authorityEpoch())) {
            throw new IllegalStateException("route patrol has no current matching strategic task");
        }
        return task;
    }
    private static void requireCurrentPlan(FrontierWorldState state, RoutePatrol patrol) {
        if (!patrol.tacticalPlan().currentFor(state.strategicPlans())) {
            throw new IllegalStateException("route patrol has stale tactical authority");
        }
    }
}
