package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** Admission belongs to the task's declared home, including negative choices.
 * Current acceptance checks local facts, never resident-pair or ingress search. */
final class RoutePatrolStartAdvice {
    private static final ImmutableGroupView<SubjectId, ResidentProfile, SubjectId> RESIDENTS = new ImmutableGroupView<>();
    private RoutePatrolStartAdvice() { }
    private record Worker(int capability, boolean eligible) { }
    private record Inputs(StrategicTask task, StrategicObjective objective, RoutePatrol output, boolean authority,
            List<BlockPosition> route, Map<TraversalEdgeId, TraversalAvailability> availability, Map<SubjectId, Worker> workers) {
        static Inputs capture(FrontierWorldState state, SubjectId id, SubjectId home) {
            var task = state.strategicPlans().tasks().get(id);
            var workers = new HashMap<SubjectId, Worker>();
            if (!state.routeTopology().routePassable(state.bootstrap(), home)) {
                var assignments = HumanAssignmentProjection.compile(state);
                for (var resident : RESIDENTS.unorderedRows(state.bootstrap(), state.humanPopulation().residents(),
                        value -> Set.of(value.settlementId()), home)) {
                    int capability = resident.capability(HumanCapability.SECURITY);
                    if (capability == 0) continue;
                    boolean eligible = SettlementWorkforce.availableForNewAssignment(state, resident) && assignments.idle(resident.id())
                            && ActorExecutionComposition.LIFECYCLE.mayAdmitVacant(state, resident.id());
                    workers.put(resident.id(), new Worker(capability, eligible));
                }
            }
            return new Inputs(task, task == null ? null : state.strategicPlans().objectives().get(task.objectiveId()),
                    state.strategicPlans().routePatrols().get(id), task != null && state.strategicPlans().currentDecisionAuthority(task.authorityId(), task.authorityEpoch()),
                    state.routeTopology().settlementWaypoints(state.bootstrap(), home),
                    state.routeTopology().routeAvailability().getOrDefault(home, Map.of()), Map.copyOf(workers));
        }
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) { return RoutePatrolProcess.planStart(state, action); }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                return RoutePatrolProcess.planStart(state, action, at.ticks());
            }
            @Override public Optional<ScheduledPreparation> preparation(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var task = state.strategicPlans().tasks().get(action.subject());
                if (task != null && task.status() == StrategicTaskStatus.PENDING) return Optional.empty();
                return Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())))));
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var task = state.strategicPlans().tasks().get(action.subject());
                if (task == null || task.status() != StrategicTaskStatus.PENDING) return Optional.empty();
                if (!RoutePatrolProcess.start(task, action.dueAt().ticks()).equals(action) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future patrol admission");
                FrontierWorldStateSupport.settlement(state.bootstrap(), task.ownerId());
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, task.ownerId());
                return Optional.of(ScheduledAdvisory.sliced(owner, ScheduledAdviceService.RESPONSIVE, new java.util.function.Supplier<>() {
                    private Inputs input;
                    private RoutePatrolProcess.StartPreparation selection;
                    @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> get() {
                        if (selection == null) {
                            input = Inputs.capture(state, task.id(), task.ownerId());
                            selection = new RoutePatrolProcess.StartPreparation(state, action);
                        }
                        return selection.advance().map(selected -> {
                            var origins = selection.origins();
                            var executions = new HashMap<SubjectId, Optional<ActorExecution>>();
                            selected.executions().ifPresent(group -> group.members().forEach(execution -> executions.put(execution.actorId(),
                                    Optional.ofNullable(state.actorExecutions().actors().get(execution.actorId())))));
                            return (current, now) -> {
                                if (current.bootstrap() != state.bootstrap() || now.compareTo(at) < 0
                                        || !task.equals(current.strategicPlans().tasks().get(task.id()))
                                        || !input.equals(Inputs.capture(current, task.id(), task.ownerId()))) return Optional.empty();
                                for (var origin : origins.entrySet()) {
                                    var body = current.actorLocations().get(origin.getKey());
                                    if (body == null || !body.body().equals(origin.getValue())) return Optional.empty();
                                }
                                for (var execution : executions.entrySet()) if (!execution.getValue().equals(Optional.ofNullable(
                                        current.actorExecutions().actors().get(execution.getKey())))) return Optional.empty();
                                return Optional.of(new ScheduledPreparation.Ready(() -> RoutePatrolProcess.startEvents(selected, now.ticks(),
                                        current.bootstrap().ruleset().cadence().routePatrolStepInterval())));
                            };
                        });
                    }
                }));
            }
        };
    }
}
