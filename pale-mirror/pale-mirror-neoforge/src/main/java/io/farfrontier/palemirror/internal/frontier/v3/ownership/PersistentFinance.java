package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FinanceOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Short ledger mutations only. Quotation, source selection and journeys run
 * under their independent settlement owners and existing preparation workers. */
public final class PersistentFinance extends EventSourcedBehavior<PersistentFinance.Command, FinanceChange, FinanceOwnerState> {
    public sealed interface Command permits OwnerStop, Change, Read { }
    public record Change(FinanceChange request, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Receipt(boolean accepted, FinanceOwnerState state) { }
    public record Projection(long sequence, FinanceOwnerState state) { }
    private final UUID incarnation;
    private final FinanceOwnerState initial;
    private final ActorRef<Projection> publications;
    public static Behavior<Command> create(UUID incarnation, FinanceOwnerState initial, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentFinance(incarnation, initial, publications));
    }
    private PersistentFinance(UUID incarnation, FinanceOwnerState initial, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.FINANCE),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.incarnation = incarnation; this.initial = initial; this.publications = publications;
    }
    @Override public FinanceOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, FinanceChange, FinanceOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Change.class, (state, command) -> {
                    if (state.accepted(command.request())) return Effect().reply(command.reply(), new Receipt(true, state));
                    try { state.apply(command.request()); }
                    catch (IllegalArgumentException unavailable) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.request()).thenRun(next -> { io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners.finance(incarnation, command.request(), next.revision()); publish(next);
                            }).thenReply(command.reply(), next -> new Receipt(true, next));
                }).build();
    }
    private void publish(FinanceOwnerState state) { publications.tell(new Projection(state.revision(), state)); }
    @Override public EventHandler<FinanceOwnerState, FinanceChange> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent(FinanceOwnerState::apply); }
    @Override public SignalHandler<FinanceOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publish).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(32, 2); }
    @Override public EventAdapter<FinanceChange, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(FinanceChange value) { return FinanceOwnerCodec.event(value); }
            public String manifest(FinanceChange value) { return ""; }
            public EventSeq<FinanceChange> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(FinanceOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<FinanceOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(FinanceOwnerState state) { return FinanceOwnerCodec.snapshot(state); }
            public FinanceOwnerState fromJournal(Object bytes) { return FinanceOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
