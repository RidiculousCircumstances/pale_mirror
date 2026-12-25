package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** The retained homeward edge owns its durable deadline. Other settlements'
 * publications are not predecessors of this exact returning hive group. */
final class HiveReturnProgressAdvice {
    private HiveReturnProgressAdvice() { }
    private record Member(SubjectId actor, ActorLocation location, ActorExecutionId execution,
            BioformLifecycle lifecycle, AmbientActorLease ambient, boolean clear) { }
    private record Inputs(FrontierBootstrap bootstrap, HiveMobilization parent, List<Member> members, boolean cold) {
        static Inputs capture(FrontierWorldState state, SubjectId id) {
            var parent = state.hiveColony().mobilizations().get(id);
            if (parent == null || parent.status() != HiveMobilizationStatus.RETURNING
                    || parent.returnAssembly().orElseThrow().complete()) return new Inputs(state.bootstrap(), parent, List.of(), false);
            if (!parent.hiveId().equals(state.bootstrap().hive().id()))
                throw new IllegalArgumentException("return continuation has a foreign hive declaration");
            var returning = parent.returnAssembly().orElseThrow();
            var members = returning.members().keySet().stream().sorted().map(actor -> new Member(actor,
                    state.actorLocations().get(actor), state.actorExecutions().current(ActorActivityKind.HIVE_TASK_RETURN).get(actor),
                    state.hiveColony().bioformLifecycles().get(actor), state.ambientLeases().get(actor),
                    HiveAssemblyCorridor.stepClear(state, actor, returning.members().get(actor)))).toList();
            return new Inputs(state.bootstrap(), parent, members, ActorExecutionCoordinator.coldAvailable(state, returning.members().keySet()));
        }
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return HiveMobilizationProcess.planReturnProgress(state, action);
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                if (!HiveMobilizationProcess.returnProgress(action.subject(), action.dueAt().ticks()).equals(action))
                    throw new IllegalArgumentException("foreign hive return continuation");
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.HIVE, state.bootstrap().hive().id());
                return Optional.of(DeadlineScheduledAdvice.capture(owner, state, action, at,
                        current -> Inputs.capture(current, action.subject()), () -> HiveMobilizationProcess.planReturnProgress(state, action)));
            }
        };
    }
}
