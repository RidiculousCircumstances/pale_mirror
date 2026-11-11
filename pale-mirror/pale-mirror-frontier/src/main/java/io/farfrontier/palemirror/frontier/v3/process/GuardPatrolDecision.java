package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;

/** Disposable domain choices, not retained old events or an old successor world. */
sealed interface GuardPatrolDecision {
    List<ProposedEvent> events(FrontierWorldState state, ScheduledAction action, GuardDuty duty, long tick);
    default boolean validAt(long tick) { return true; }
    default boolean requiresSighting() { return false; }
    record Delay(long ticks) implements GuardPatrolDecision {
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            return List.of(scheduled(a, d, Math.addExact(t, ticks)));
        }
    }
    record Until(long deadline) implements GuardPatrolDecision {
        public boolean validAt(long tick) { return tick < deadline; }
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            if (!validAt(t)) throw new IllegalArgumentException("patrol wait crossed its retained deadline");
            return List.of(scheduled(a, d, deadline));
        }
    }
    record Select(GuardMission mission, boolean securityWake) implements GuardPatrolDecision {
        public boolean requiresSighting() { return mission.search().isPresent(); }
        public Select {
            if (mission.watchUntil() != 0 || mission.search().filter(search -> search.pauseUntil() != 0).isPresent())
                throw new IllegalArgumentException("selected mission carries an old derived clock");
        }
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            var events = new ArrayList<ProposedEvent>();
            events.add(new ProposedEvent(d.id(), new GuardMissionSelected(d.id(), d.revision(), mission)));
            if (securityWake) events.add(SecurityReview.wake(d.home(), t));
            events.add(GuardContinuation.wake(d.id(), t)); return List.copyOf(events);
        }
    }
    record Watch(GuardMission mission) implements GuardPatrolDecision {
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            var next = mission.watching(Math.addExact(t, s.bootstrap().ruleset().security().watchTicks()));
            return List.of(new ProposedEvent(d.id(), new GuardMissionSelected(d.id(), d.revision(), next)), scheduled(a, d, next.watchUntil()));
        }
    }
    record SearchPause(GuardMission mission) implements GuardPatrolDecision {
        public boolean requiresSighting() { return true; }
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            var search = mission.search().orElseThrow(); long until = Math.addExact(t, s.bootstrap().ruleset().security().searchPauseTicks());
            var next = mission.searching(mission.station(), search.probe(), until, search.sightingRevision());
            return List.of(new ProposedEvent(d.id(), new GuardMissionSelected(d.id(), d.revision(), next)), scheduled(a, d, until));
        }
    }
    record Admit() implements GuardPatrolDecision {
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            var move = new ActorMovement(d.missionOrder(), t, new ActorMovementContext.GuardMissionLeg(d.id(), d.revision()), d.execution());
            var events = new ArrayList<>(ActorMovementProcess.planStart(move)); events.add(scheduled(a, d, t + 20)); return List.copyOf(events);
        }
    }
    record RefreshPosition() implements GuardPatrolDecision {
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            return GuardPatrolProcess.retainPosition(s, a, d, CombatComposition.CAPABILITIES.current(s, d.execution(), t).orElseThrow(), t);
        }
    }
    record PositionFailure(CombatPositionChoice choice) implements GuardPatrolDecision {
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            return GuardPatrolProcess.selectedFailure(a, d, CombatComposition.CAPABILITIES.current(s, d.execution(), t).orElseThrow(), choice, t,
                    s.bootstrap().ruleset().melee().sensingInterval());
        }
    }
    record Redirect() implements GuardPatrolDecision {
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            return List.of(new ProposedEvent(d.id(), new ScheduleEffect.Cancelled(a.id())), GuardContinuation.wake(d.id(), t));
        }
    }
    record Interrupt(ActorMovement movement, BodyPosition checkpoint, GuardPatrolDecision next) implements GuardPatrolDecision {
        public boolean validAt(long tick) { return next.validAt(tick); }
        public boolean requiresSighting() { return next.requiresSighting(); }
        public List<ProposedEvent> events(FrontierWorldState s, ScheduledAction a, GuardDuty d, long t) {
            var events = new ArrayList<ProposedEvent>();
            events.add(new ProposedEvent(d.execution().actorId(), new ActorMovementInterrupted(d.execution().actorId(),
                    movement.order().goalRevision(), t, checkpoint, movement.executionId())));
            events.add(new ProposedEvent(d.execution().actorId(), new ScheduleEffect.Cancelled(
                    ActorMovementProcess.progress(movement, movement.issuedAtTick() + 1).id())));
            events.addAll(next.events(s, a, d, t)); return List.copyOf(events);
        }
    }
    private static ProposedEvent scheduled(ScheduledAction a, GuardDuty d, long tick) {
        return new ProposedEvent(d.id(), new ScheduleEffect.Rescheduled(a.id(), GuardContinuation.progress(d.id(), tick)));
    }
}
