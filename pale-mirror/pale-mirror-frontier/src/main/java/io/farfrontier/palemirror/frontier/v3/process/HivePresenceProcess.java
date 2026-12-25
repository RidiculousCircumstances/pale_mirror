package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Hive policy issues purpose-free execution; it neither creates nor moves a physical body. */
public final class HivePresenceProcess {
    public static final String INITIALIZE = "frontier.hive.presence.initialize";
    private HivePresenceProcess() { }

    private record Candidate(Bioform profile, ActorLifeStatus life,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution execution, boolean permitted) { }
    private record Inputs(FrontierBootstrap bootstrap, List<Candidate> candidates) {
        static Inputs capture(FrontierWorldState state) {
            var candidates = Stream.concat(state.bootstrap().hive().bioforms().stream(), state.hiveColony().spawnedBioforms().values().stream())
                    .sorted(Comparator.comparing(Bioform::id)).map(profile -> {
                        var actor = state.actorLocations().get(profile.id());
                        return new Candidate(profile, actor == null ? null : actor.condition().status(),
                                state.actorExecutions().actors().get(profile.id()), HivePresencePolicy.permits(state, profile.id()));
                    }).toList();
            return new Inputs(state.bootstrap(), candidates);
        }
    }

    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return planInitialization(state, action);
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                return planInitialization(state, action, at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                if (!action.equals(initialize(state.bootstrap().hive().id())) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future hive presence calculation");
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.HIVE, state.bootstrap().hive().id());
                return Optional.of(ScheduledAdvisory.owned(owner, () -> {
                    var input = Inputs.capture(state);
                    var selected = planFree(state, action.subject(), at.ticks()).stream()
                            .map(event -> ((ActorPresenceStarted)event.payload()).execution()).toList();
                    return (current, now) -> {
                        if (now.compareTo(at) < 0 || !input.equals(Inputs.capture(current))) return Optional.empty();
                        // The owner constructs new presence events at publication;
                        // no historical event or whole-world predecessor is replayed.
                        return Optional.of(new ScheduledPreparation.Ready(() -> {
                            var events = new ArrayList<ProposedEvent>();
                            for (var execution : selected) events.add(new ProposedEvent(execution.actorId(), new ActorPresenceStarted(execution, now.ticks())));
                            events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
                            return List.copyOf(events);
                        }));
                    };
                }));
            }
        };
    }

    /** One finite bootstrap turn, not another periodic/per-actor retry stream. */
    public static ScheduledAction initialize(SubjectId hiveId) {
        return new ScheduledAction(new ScheduleId("schedule:hive-presence-"
                + hiveId.value().replace(':', '-') + "-1"), new SimInstant(1L), 0, hiveId, INITIALIZE, 1);
    }
    public static List<ProposedEvent> planInitialization(FrontierWorldState state, ScheduledAction action) {
        return planInitialization(state, action, action.dueAt().ticks());
    }
    public static List<ProposedEvent> planInitialization(FrontierWorldState state, ScheduledAction action, long currentTick) {
        var expected = initialize(state.bootstrap().hive().id());
        if (!action.equals(expected) || currentTick < action.dueAt().ticks())
            throw new IllegalArgumentException("foreign or premature hive presence initialization");
        var events = new ArrayList<>(planFree(state, action.subject(), currentTick));
        events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
        return List.copyOf(events);
    }

    /** Existing hive review also reconsiders released/new actors, without stealing retained purposes. */
    public static List<ProposedEvent> planFree(FrontierWorldState state, SubjectId hiveId, long atTick) {
        if (!state.bootstrap().hive().id().equals(hiveId) || atTick < 1L)
            throw new IllegalArgumentException("passive selection requires its exact hive and instant");
        return Stream.concat(state.bootstrap().hive().bioforms().stream(), state.hiveColony().spawnedBioforms().values().stream())
                .sorted(Comparator.comparing(Bioform::id)).filter(profile -> {
                    if (!profile.hiveId().equals(hiveId)) throw new IllegalArgumentException("foreign bioform profile in hive policy");
                    var retained = state.actorExecutions().actors().get(profile.id());
                    return (retained == null || retained.current().isEmpty() && retained.suspended().isEmpty())
                            && HivePresencePolicy.permits(state, profile.id());
                }).map(profile -> new ProposedEvent(profile.id(), new ActorPresenceStarted(
                        state.actorExecutions().next(profile.id(), ActorActivityKind.PRESENCE, profile.id()), atTick)))
                .toList();
    }
}
