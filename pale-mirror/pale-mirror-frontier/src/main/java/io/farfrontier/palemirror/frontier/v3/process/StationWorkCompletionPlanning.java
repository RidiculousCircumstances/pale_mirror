package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import java.util.List;
import static io.farfrontier.palemirror.frontier.v3.process.ProductionProcess.*;

/** Bakery owns its completion and station-availability boundary; policy owns later assignment. */
final class StationWorkCompletionPlanning {
    private StationWorkCompletionPlanning() { }
    static List<ProposedEvent> plan(FrontierWorldState state, ProductionJob job,
                                                             ScheduledAction action, long currentTick) {
        long now = Math.max(currentTick, action.dueAt().ticks());
        StrategicTask retainedTask = state.strategicPlans().tasks().get(job.taskId());
        if (retainedTask != null && retainedTask.status() == StrategicTaskStatus.BLOCKED) return List.of();
        if (state.actorMovements().containsKey(job.workerId())) {
            if (!StationWorkMovementPlanning.needsReview(state, job)) return List.of();
            if (!(StationWorkMovementPlanning.handoff(state, job, now) instanceof ActivityInterruptionPlanner.Ready ready))
                return List.of();
            var events = new java.util.ArrayList<ProposedEvent>(ready.events());
            events.add(ProductionContinuation.wake(job, now));
            return List.copyOf(events);
        }
        var step = StationWorkProcess.planColdStep(state, job, now);
        if (step.isPresent() && step.orElseThrow().action() == BakeryColdStep.Action.FINALIZE)
            return List.of(new ProposedEvent(job.settlementId(), step.orElseThrow()));
        if (!ProductionFacilityAvailability.mayUseJob(state, job))
            return failActiveJob(state, activeTask(state, job), settlement(state, job.settlementId()),
                    settlement(state, job.settlementId()).structures().stream().filter(value -> value.id().equals(job.facilityId())).findFirst().orElseThrow(), job, ProductionDiagnosticProducer.FACILITY_UNAVAILABLE);
        var actor = state.actorLocations().get(job.workerId());
        if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE)
            return failActiveJob(state, activeTask(state, job), settlement(state, job.settlementId()),
                    settlement(state, job.settlementId()).structures().stream().filter(value -> value.id().equals(job.facilityId())).findFirst().orElseThrow(), job, ProductionDiagnosticProducer.WORKER_UNAVAILABLE);
        var replacement = StationWorkProcess.planInputReallocation(state, job);
        if (replacement.isPresent()) return List.of(new ProposedEvent(job.settlementId(), replacement.orElseThrow()),
                reschedule(action, complete(job, Math.addExact(now, 20L))));
        var storageReplacement = StationWorkStorageReplacement.select(state, job);
        if (storageReplacement.isPresent()) return List.of(new ProposedEvent(job.settlementId(), storageReplacement.orElseThrow()),
                reschedule(action, complete(job, Math.addExact(now, 1L))));
        if (step.isEmpty()) {
            try {
                var movement = StationWorkMovementPlanning.start(state, job, now);
                if (!movement.isEmpty()) return movement;
            } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) {
                // Retain a genuine clearance wait; no physical mutation has been authorized.
            }
            long interval = job.stationWork().orElseThrow().phase() != StationWorkState.Phase.DELIVERED
                    && ProductionOutputCapacity.depotDeliveryUnavailable(state, job)
                    ? state.bootstrap().ruleset().cadence().strategicReviewInterval() : 20L;
            return List.of(reschedule(action, complete(job, StationWorkLabour.progress(state, job)
                    .filter(work -> work.running() && work.activeUntilTick() > now)
                    .map(WorkProgress::activeUntilTick).orElseGet(() -> Math.addExact(now, interval)))));
        }
        long due = step.orElseThrow().labourChange().map(change -> change.next().running()
                ? change.next().activeUntilTick() : Math.addExact(now, 1L))
                .orElseGet(() -> workDue(job, now));
        if (step.orElseThrow().action() == BakeryColdStep.Action.FINALIZE)
            return List.of(new ProposedEvent(job.settlementId(), step.orElseThrow()));
        var events = new java.util.ArrayList<ProposedEvent>();
        events.add(new ProposedEvent(job.settlementId(), step.orElseThrow()));
        if (step.orElseThrow().action() == BakeryColdStep.Action.DELIVER)
            events.addAll(GoodsParticipantWakeup.container(state, job.rights().destinationContainerId(), "bakery-delivery|" + job.id().value(), now));
        events.add(reschedule(action, complete(job, due)));
        return List.copyOf(events);
    }

    private static long workDue(ProductionJob job, long now) {
        return Math.addExact(now, ProductionWorkProgress.SIMULATION_TICKS_PER_WORK_UNIT);
    }

    /** Reconsider only an actual accepted station release, for HOT and COLD alike.
     * A stable job-scoped wake coalesces equivalent notifications, never work. */
    static List<ScheduledAction> stationReconsiderations(FrontierWorldState before, FrontierWorldState after, long atTick) {
        if (before.productionJobs() == after.productionJobs()) return List.of();
        var actions = new java.util.ArrayList<ScheduledAction>();
        ImmutableMapChanges.forEach(before.productionJobs(), after.productionJobs(), change -> {
            var prior = change.before(); var current = change.after();
            if (prior == null || prior.stationWork().isEmpty() || !prior.reservesFacility()
                    || current != null && current.reservesFacility()) return;
            actions.add(StrategicObjectiveProcess.stationReconsideration(after, prior, "station-release", Math.addExact(atTick, 1L)));
        });
        actions.sort(java.util.Comparator.comparing(ScheduledAction::id));
        return List.copyOf(actions);
    }
}
