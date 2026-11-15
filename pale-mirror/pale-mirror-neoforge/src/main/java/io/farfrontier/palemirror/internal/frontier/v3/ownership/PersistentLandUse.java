package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.LandUseOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Only short land admissions serialize here. Surveying, growth and workers belong to homes. */
public final class PersistentLandUse extends EventSourcedBehavior<PersistentLandUse.Command, LandUseOwnerState.Admit, LandUseOwnerState> {
    public sealed interface Command permits OwnerStop, Admit, Read { }
    public record Admit(LandUseOwnerState.Admit request, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Receipt(boolean accepted, LandUseOwnerState state) { }
    public record Projection(long sequence, LandUseOwnerState state) { }
    private final LandUseOwnerState initial;
    private final ActorRef<Projection> publications;
    public static Behavior<Command> create(UUID incarnation, LandUseOwnerState initial, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentLandUse(incarnation, initial, publications));
    }
    private PersistentLandUse(UUID incarnation, LandUseOwnerState initial, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.LAND), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.initial = initial; this.publications = publications;
    }
    @Override public LandUseOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, LandUseOwnerState.Admit, LandUseOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Admit.class, (state, command) -> {
                    LandUseOwnerState next;
                    try { next = command.request().apply(state); }
                    catch (IllegalArgumentException unavailable) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    if (next == state) return Effect().reply(command.reply(), new Receipt(true, state));
                    return Effect().persist(command.request()).thenRun(this::publish).thenReply(command.reply(), value -> new Receipt(true, value));
                }).build();
    }
    private void publish(LandUseOwnerState state) { publications.tell(new Projection(state.rights().revision(), state)); }
    @Override public EventHandler<LandUseOwnerState, LandUseOwnerState.Admit> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<LandUseOwnerState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publish).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<LandUseOwnerState.Admit, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(LandUseOwnerState.Admit value) { return LandUseOwnerCodec.event(value); }
            public String manifest(LandUseOwnerState.Admit value) { return ""; }
            public EventSeq<LandUseOwnerState.Admit> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(LandUseOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<LandUseOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(LandUseOwnerState state) { return LandUseOwnerCodec.snapshot(state); }
            public LandUseOwnerState fromJournal(Object bytes) { return LandUseOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
