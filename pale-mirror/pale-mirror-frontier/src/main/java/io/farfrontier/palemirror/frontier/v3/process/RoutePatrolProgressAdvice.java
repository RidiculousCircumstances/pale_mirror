package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** The retained inspection and its declared crew own progress, including a
 * missing route or physical handoff. A foreign publication is no predecessor. */
final class RoutePatrolProgressAdvice {
    private RoutePatrolProgressAdvice() { }
    private record Member(SubjectId actor, ActorLocation location, ActorExecutionId execution) { }
    private record Inputs(FrontierBootstrap bootstrap, RoutePatrol patrol, StrategicTask task,
            boolean authority, List<Member> members, boolean cold, boolean scene,
            List<PedestrianGeometryRevision> geometry, List<Optional<BlockPosition>> obstructions) {
        static Inputs capture(FrontierWorldState state, SubjectId id) {
            var patrol = state.strategicPlans().routePatrols().get(id);
            if (patrol == null || !patrol.active()) return new Inputs(state.bootstrap(), patrol, null, false,
                    List.of(), false, false, List.of(), List.of());
            var task = state.strategicPlans().tasks().get(patrol.taskId());
            var members = patrol.memberIds().stream().sorted().map(actor -> new Member(actor,
                    state.actorLocations().get(actor), state.actorExecutions().current(ActorActivityKind.ROUTE_PATROL).get(actor))).toList();
            boolean cold = ActorExecutionCoordinator.coldAvailable(state, patrol.memberIds());
            boolean scene = state.sceneLeases().values().stream().anyMatch(lease -> lease.status() != SceneLeaseStatus.CLOSED
                    && FrontierSceneBehaviors.isRoutePatrol(lease) && FrontierSceneBehaviors.routePatrol(lease).taskId().equals(patrol.taskId()));
            var obstructions = new ArrayList<Optional<BlockPosition>>();
            // Each formation advance can cross at most one retained route
            // checkpoint. This turn cannot inspect beyond its fixed batch.
            if (cold && !scene) {
                var route = patrol.route();
                int limit = RoutePatrolInspection.endExclusive(route, patrol.routeIndex() + PatrolAssembly.MAX_COLD_ADVANCES - 1);
                for (int index = patrol.routeIndex(); index < limit; index++)
                    obstructions.add(FrontierRouteNetwork.firstObstructionOnCarriagewaySegment(route, index, state.physicalDeltas()));
            }
            return new Inputs(state.bootstrap(), patrol, task, patrol.tacticalPlan().currentFor(state.strategicPlans()), members, cold, scene,
                    cold && !scene ? PatrolSpatialContinuation.preparationGeometry(state, patrol) : List.of(), List.copyOf(obstructions));
        }
    }
    private static ScheduledAdvisory.Completion<FrontierWorldState> waiting(ScheduledAction action, Inputs input) {
        var keys = new HashSet<>(input.patrol().memberIds());
        keys.add(input.patrol().taskId()); keys.add(input.patrol().settlementId());
        return ScheduledAdvisory.Completion.waiting(ScheduledHold.untimed(action, keys,
                current -> input.equals(Inputs.capture(current, action.subject()))));
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return RoutePatrolProcess.planProgress(state, action);
            }
            @Override public Optional<ScheduledPreparation> preparation(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var patrol = state.strategicPlans().routePatrols().get(action.subject());
                if (patrol != null && patrol.active()) return Optional.empty();
                return Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Cancelled(action.id())))));
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var patrol = state.strategicPlans().routePatrols().get(action.subject());
                if (patrol == null || !patrol.active()) return Optional.empty();
                if (!RoutePatrolProcess.progress(patrol, action.dueAt().ticks()).equals(action) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future patrol continuation");
                FrontierWorldStateSupport.settlement(state.bootstrap(), patrol.settlementId());
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, patrol.settlementId());
                return Optional.of(ScheduledAdvisory.owned(owner, ScheduledAdviceService.RESPONSIVE, () -> {
                    var input = Inputs.capture(state, action.subject());
                    if (!input.authority()) throw new IllegalStateException("patrol preparation has stale tactical authority");
                    RoutePatrolExecutionAuthority.current(state, patrol);
                    if (!input.cold() || input.scene()) return waiting(action, input);
                    var selected = RoutePatrolProcess.prepareProgress(state, action);
                    if (selected.waitingForRoute()) return waiting(action, input);
                    return DeadlineScheduledAdvice.capture(owner, state, action, at,
                            current -> Inputs.capture(current, action.subject()), selected::events).prepare();
                }));
            }
        };
    }
}
