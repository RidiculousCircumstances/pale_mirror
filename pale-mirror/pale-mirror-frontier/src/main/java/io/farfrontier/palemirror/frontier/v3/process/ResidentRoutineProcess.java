package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.*;
import java.util.*;

/** Only active purposes have a timer; closed per-person cooldowns have none. */
public final class ResidentRoutineProcess {
  public static final String PROGRESS = "frontier.resident.routine.progress";

  public static ScheduledAction progress(ResidentRoutine row, long tick) {
    return new ScheduledAction(
        new ScheduleId(
            "schedule:resident-routine-"
                + row.actor().value().replace(':', '-')
                + "-"
                + row.sequence()),
        new SimInstant(tick),
        14,
        row.actor(),
        PROGRESS,
        1);
  }

  public static ProposedEvent wake(ResidentRoutine row, long tick) {
    var due = progress(row, tick);
    return new ProposedEvent(row.actor(), new ScheduleEffect.Rescheduled(due.id(), due));
  }

  public static List<ProposedEvent> plan(FrontierWorldState s, ScheduledAction action, long tick) {
    long now = Math.max(tick, action.dueAt().ticks());
    var inputs = ResidentRoutineDecision.Inputs.capture(s, action, now);
    return ResidentRoutineDecision.select(inputs).publish(s, action, now, inputs);
  }

  static FrontierScheduledPlanner planner() {
    return new FrontierScheduledPlanner() {
      @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
      @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
        return ResidentRoutineProcess.plan(state, action, action.dueAt().ticks());
      }
      @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant at) {
        return ResidentRoutineProcess.plan(state, action, at.ticks());
      }
      @Override public Optional<ScheduledPreparation> preparation(FrontierWorldState state, ScheduledAction action, SimInstant at) {
        if (state.routines().rows().containsKey(action.subject())) return Optional.empty();
        return Optional.of(new ScheduledPreparation.Ready(() -> List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())))));
      }
      @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState snapshot, ScheduledAction action, SimInstant at) {
        if (!PROGRESS.equals(action.kind()) || at.compareTo(action.dueAt()) < 0)
          throw new IllegalArgumentException("foreign or future routine continuation");
        var row = snapshot.routines().rows().get(action.subject());
        if (row == null) return Optional.empty();
        FrontierWorldStateSupport.settlement(snapshot.bootstrap(), row.home());
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, row.home());
        return Optional.of(ScheduledAdvisory.owned(owner, () -> {
          var inputs = ResidentRoutineDecision.Inputs.capture(snapshot, action, at.ticks());
          var selected = ResidentRoutineDecision.select(inputs);
          if (inputs.inventoryPending() || inputs.seat() != null && inputs.seat().pendingBody().isPresent())
            return ScheduledAdvisory.Completion.waiting(ScheduledHold.untimed(action, Set.of(row.actor(), row.home()),
                current -> inputs.equals(ResidentRoutineDecision.Inputs.capture(current, action, at.ticks()))));
          return (current, now) -> {
            if (now.compareTo(at) < 0) return Optional.empty();
            var fresh = ResidentRoutineDecision.Inputs.capture(current, action, now.ticks());
            if (!inputs.equals(fresh)) return Optional.empty();
            return Optional.of(new ScheduledPreparation.Ready(() -> selected.publish(current, action, now.ticks(), fresh)));
          };
        }));
      }
    };
  }

  private ResidentRoutineProcess() {}
}
