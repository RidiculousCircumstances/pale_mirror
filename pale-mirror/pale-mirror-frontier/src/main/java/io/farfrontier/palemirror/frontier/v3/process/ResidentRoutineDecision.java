package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** Routine-owned conditional decision. Inputs are exact records or sufficient
 * current predicates, including negative seat/exit knowledge. There is no
 * route discovery, historical event batch or whole-world predecessor here. */
enum ResidentRoutineDecision {
    RETIRE, WAIT, SEATED, ENTER, EXIT, UNTIL_END, END;

    record Inputs(FrontierBootstrap bootstrap, ResidentRoutine row, boolean active,
            ActorLocation actor, ActorExecution execution, ActorMovement movement, AmbientActorLease ambient,
            boolean inventoryPending, SeatUse seat, boolean finishing, boolean cold,
            SeatContacts.FurnitureKnowledge furniture, boolean approachClear,
            Optional<SurfaceAnchor> exit, boolean checkpointReady) {
        static Inputs capture(FrontierWorldState state, ScheduledAction action, long now) {
            var row = state.routines().rows().get(action.subject());
            boolean active = row != null && row.phase() != ResidentRoutine.Phase.CLOSED
                    && action.id().equals(ResidentRoutineProcess.progress(row, action.dueAt().ticks()).id());
            if (!active) return new Inputs(state.bootstrap(), row, false, null, null, null, null,
                    false, null, false, false, null, false, Optional.empty(), false);
            var actor = row.actor();
            boolean pending = ActorInventoryInteractionFences.pending(state, actor);
            var use = row.kind() == ResidentRoutine.Kind.SIT ? ResidentRoutines.use(state, row) : null;
            // Preserve the original short circuit: an unresolved native effect
            // owns this actor, so no seat geometry or movement is selected yet.
            boolean unsettled = pending || use != null && use.pendingBody().isPresent();
            boolean done = !unsettled && ResidentRoutines.finishing(state, row, now);
            boolean cold = !unsettled && ActorExecutionCoordinator.coldAvailable(state, actor);
            var furniture = !unsettled && use != null ? SeatContacts.furnitureKnowledge(state, use.place()) : null;
            boolean approach = !unsettled && use != null && cold && !done
                    && row.phase() == ResidentRoutine.Phase.SEATING && use.phase() == SeatUse.Phase.RESERVED
                    && state.actorLocations().get(actor).supportingSurface().equals(use.place().approach())
                    && furniture == SeatContacts.FurnitureKnowledge.PRESENT && SeatContacts.approachClear(state, use);
            var exit = !unsettled && use != null && cold && done && use.phase() == SeatUse.Phase.SEATED
                    ? SeatContacts.coldExit(state, use) : Optional.<SurfaceAnchor>empty();
            boolean needsCheckpoint = !unsettled && done && (use == null || use.phase() != SeatUse.Phase.SEATED);
            boolean ready = needsCheckpoint && ActorMovementInterruptionPlanner.ownerTransitionReady(state, row.execution().orElseThrow(), now);
            return new Inputs(state.bootstrap(), row, true, state.actorLocations().get(actor),
                    state.actorExecutions().actors().get(actor), state.actorMovements().get(actor), state.ambientLeases().get(actor),
                    pending, use, done, cold, furniture, approach, exit, ready);
        }
    }

    static ResidentRoutineDecision select(Inputs input) {
        if (!input.active()) return RETIRE;
        if (input.inventoryPending() || input.seat() != null && input.seat().pendingBody().isPresent()) return WAIT;
        var row = input.row();
        if (row.kind() == ResidentRoutine.Kind.SIT) {
            var use = input.seat();
            if (row.phase() == ResidentRoutine.Phase.SEATING && use.phase() == SeatUse.Phase.SEATED
                    && input.actor().supportingSurface().equals(use.place().contact())) return SEATED;
            if (input.approachClear()) return ENTER;
            if (input.exit().isPresent()) return EXIT;
            if (!input.finishing() || use.phase() == SeatUse.Phase.SEATED) return WAIT;
        } else if (!input.finishing()) return UNTIL_END;
        return input.checkpointReady() ? END : WAIT;
    }

    List<ProposedEvent> publish(FrontierWorldState state, ScheduledAction action, long now, Inputs input) {
        if (this == RETIRE) return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
        var row = input.row();
        long cadence = state.bootstrap().ruleset().residentLife().routines().admissionInterval();
        var wake = ResidentRoutineProcess.wake(row, Math.addExact(now, cadence));
        return switch (this) {
            case RETIRE -> throw new IllegalStateException("retired routine reached active publication");
            case WAIT -> List.of(wake);
            case SEATED -> List.of(new ProposedEvent(row.actor(), new RoutineEvent.Seated(row.execution().orElseThrow(), row.sequence())), wake);
            case ENTER, EXIT -> {
                var use = input.seat();
                var position = this == ENTER ? use.place().contact() : input.exit().orElseThrow();
                yield List.of(new ProposedEvent(row.actor(), new SeatEvent.Changed(row.actor(), use.revision(), Optional.empty(),
                        this == ENTER ? SeatUse.Action.ENTER : SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL, true, position.standingBody())), wake);
            }
            case UNTIL_END -> List.of(ResidentRoutineProcess.wake(row, row.phase() == ResidentRoutine.Phase.PAUSING
                    ? Math.addExact(row.phaseAt(), row.pauseTicks())
                    : Math.addExact(row.startedAt(), state.bootstrap().ruleset().residentLife().routines().walkingBudgetTicks())));
            case END -> {
                // The owning movement provider supplies the current-time body
                // checkpoint. This constructs no alternative route or task.
                var checkpoint = ActorMovementProcess.ownerTransitionCheckpoint(state, row.execution().orElseThrow(), now);
                if (!(checkpoint instanceof ActivityInterruptionPlanner.Ready ready))
                    throw new IllegalStateException("validated routine checkpoint changed before publication");
                var events = new ArrayList<ProposedEvent>(ready.validate(state, row.actor()).events());
                events.add(new ProposedEvent(row.actor(), new RoutineEvent.Ended(row.execution().orElseThrow(), row.sequence())));
                events.add(new ProposedEvent(row.actor(), new ScheduleEffect.Consumed(action.id())));
                events.add(ResidentActivityProcess.wakeAfterActivity(row.actor(), now));
                yield List.copyOf(events);
            }
        };
    }
}
