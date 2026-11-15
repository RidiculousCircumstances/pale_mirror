package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Home-owned forest continuation. Shared land admission waits in messages;
 * source generations and native-load freezes remain this owner's state. */
public final class PersistentForestry extends EventSourcedBehavior<PersistentForestry.Command, ForestryOwnerState.Change, ForestryOwnerState> {
    public sealed interface Command permits OwnerStop, Read, Offer, Capture, BeginLoad, Presented, Delivered, Retry { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Offer(long expectedRevision, ForestryOwnerState.Pending proposal, long nextReviewTick, ActorRef<Receipt> reply) implements Command { }
    public record Capture(ForestryOwnerState.SourceCaptured observation, ActorRef<Receipt> reply) implements Command { }
    public record BeginLoad(TreeReference tree, ForestRegion column, ActorRef<Receipt> reply) implements Command { }
    public record Presented(ForestryOwnerState.SourcePresented observation, ActorRef<Receipt> reply) implements Command { }
    private record Delivered(UUID lifetime, ForestryOwnerState.Pending expected, PersistentLandUse.Receipt receipt, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, ForestryOwnerState state) { }
    public record Projection(long sequence, ForestryOwnerState state) { }
    private final ActorContext<Command> context;
    private final ForestryOwnerState initial;
    private final ActorRef<PersistentLandUse.Command> land;
    private final ActorRef<Projection> publications;
    private final UUID lifetime = UUID.randomUUID();
    private ForestryOwnerState.Pending delivering;
    public static Behavior<Command> create(UUID incarnation, ForestryOwnerState initial, ActorRef<PersistentLandUse.Command> land, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentForestry(context, incarnation, initial, land, publications));
    }
    private PersistentForestry(ActorContext<Command> context, UUID incarnation, ForestryOwnerState initial, ActorRef<PersistentLandUse.Command> land, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.FORESTRY), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.land = Objects.requireNonNull(land); this.publications = publications;
    }
    @Override public ForestryOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, ForestryOwnerState.Change, ForestryOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Offer.class, (state, command) -> {
                    var change = new ForestryOwnerState.Offered(command.expectedRevision(), command.proposal(), command.nextReviewTick());
                    try { change.apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Capture.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(BeginLoad.class, (state, command) -> {
                    var source = state.sources().get(command.tree().id());
                    if (source == null || !source.tree().reference().equals(command.tree())) return Effect().reply(command.reply(), new Receipt(false, state));
                    if (source.surface().filter(value -> value.loading().contains(command.column())).isPresent()) return Effect().reply(command.reply(), new Receipt(true, state));
                    var change = new ForestryOwnerState.SourceLoading(source, command.column()); change.apply(state);
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Presented.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Delivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.pending().equals(Optional.of(command.expected()))) return Effect().none();
                    delivering = null;
                    if (command.error() != null) { context.scheduleOnce(Duration.ofMillis(50), context.getSelf(), Retry.INSTANCE); return Effect().none(); }
                    var expected = command.expected(); var rights = command.receipt().state().rights(); var grant = Optional.<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Grant>empty();
                    if (command.receipt().accepted()) {
                        var actual = rights.grants().get(expected.area().id());
                        if (!command.receipt().state().owner().world().equals(state.owner().world()) || !expected.area().equals(rights.areas().get(expected.area().id()))
                                || actual == null || !actual.holder().equals(state.owner().subject()) || !rights.operations().getOrDefault(expected.operation(), Set.of()).contains(actual))
                            throw new IllegalStateException("forestry land reply lost its exact shared grant or operation");
                        grant = Optional.of(actual);
                    }
                    return Effect().persist(new ForestryOwnerState.LandAnswered(expected, grant, state.nextReviewTick())).thenRun(this::publishAndResume);
                })
                .onCommand(Retry.class, (state, ignored) -> { resume(state); return Effect().none(); }).build();
    }
    private void publishAndResume(ForestryOwnerState state) { publications.tell(new Projection(state.revision(), state)); resume(state); }
    private void resume(ForestryOwnerState state) {
        var pending = state.pending().orElse(null); if (pending == null || pending.equals(delivering)) return;
        delivering = pending;
        context.pipeToSelf(AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land, reply -> new PersistentLandUse.Admit(pending.request(state.owner().subject()), reply),
                Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new Delivered(lifetime, pending, receipt, error));
    }
    @Override public EventHandler<ForestryOwnerState, ForestryOwnerState.Change> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<ForestryOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<ForestryOwnerState.Change, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(ForestryOwnerState.Change value) { return ForestryOwnerCodec.event(value); }
            public String manifest(ForestryOwnerState.Change value) { return ""; }
            public EventSeq<ForestryOwnerState.Change> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(ForestryOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<ForestryOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(ForestryOwnerState state) { return ForestryOwnerCodec.snapshot(state); }
            public ForestryOwnerState fromJournal(Object bytes) { return ForestryOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
