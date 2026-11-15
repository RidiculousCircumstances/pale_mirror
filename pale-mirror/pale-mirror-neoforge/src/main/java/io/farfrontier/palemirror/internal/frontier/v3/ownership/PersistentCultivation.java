package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** One independent home's field continuation. No mailbox waits for another owner. */
public final class PersistentCultivation extends EventSourcedBehavior<PersistentCultivation.Command, CultivationOwnerState.Changed, CultivationOwnerState> {
    public sealed interface Command permits OwnerStop, Offer, Select, Read, Delivered, Retry { }
    public record Offer(long expectedLandRevision, ResourceSiteState base, ResourceSiteState proposed, LandUseOwnerState.Admit request, long nextReviewTick, ActorRef<Receipt> reply) implements Command { }
    public record Select(long expectedLandRevision, ResourceSiteState base, ResourceSiteState selected, long nextReviewTick, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    private record Delivered(UUID lifetime, CultivationOwnerState.PendingLand request, PersistentLandUse.Receipt receipt, Throwable failure) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, CultivationOwnerState state) { }
    public record Projection(long sequence, CultivationOwnerState state) { }
    private final ActorContext<Command> context;
    private final UUID lifetime = UUID.randomUUID();
    private final CultivationOwnerState initial;
    private final ActorRef<PersistentLandUse.Command> land;
    private final ActorRef<Projection> publications;
    private CultivationOwnerState.PendingLand delivering;
    public static Behavior<Command> create(UUID incarnation, CultivationOwnerState initial, ActorRef<PersistentLandUse.Command> land, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentCultivation(context, incarnation, initial, land, publications));
    }
    private PersistentCultivation(ActorContext<Command> context, UUID incarnation, CultivationOwnerState initial, ActorRef<PersistentLandUse.Command> land, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.CULTIVATION), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.land = land; this.publications = publications;
    }
    @Override public CultivationOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, CultivationOwnerState.Changed, CultivationOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Select.class, (state, command) -> {
                    if (state.landRevision() != command.expectedLandRevision() || state.pending().isPresent()) return Effect().reply(command.reply(), new Receipt(false, state));
                    CultivationOwnerState.Changed change;
                    try { change = state.select(command.base(), command.selected(), command.nextReviewTick()); change.apply(state); }
                    catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(Offer.class, (state, command) -> {
                    if (state.landRevision() != command.expectedLandRevision() || state.pending().isPresent()) return Effect().reply(command.reply(), new Receipt(false, state));
                    CultivationOwnerState.Changed change;
                    try { change = state.propose(command.base(), command.proposed(), command.request(), command.nextReviewTick()); change.apply(state); }
                    catch (IllegalArgumentException unavailable) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(Delivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.pending().equals(Optional.of(command.request()))) return Effect().none();
                    delivering = null;
                    if (command.failure() != null) {
                        context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); return Effect().none();
                    }
                    var change = state.landAnswered(command.receipt().accepted(), command.receipt().state());
                    return Effect().persist(change).thenRun(this::publishAndResume);
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void publishAndResume(CultivationOwnerState state) { publications.tell(new Projection(state.revision(), state)); resume(state); }
    private void resume(CultivationOwnerState state) {
        var pending = state.pending().orElse(null); if (pending == null || pending.equals(delivering)) return;
        delivering = pending;
        context.pipeToSelf(AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land,
                reply -> new PersistentLandUse.Admit(pending.request(), reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                (receipt, failure) -> new Delivered(lifetime, pending, receipt, failure));
    }
    @Override public EventHandler<CultivationOwnerState, CultivationOwnerState.Changed> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<CultivationOwnerState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(32, 2); }
    @Override public EventAdapter<CultivationOwnerState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(CultivationOwnerState.Changed value) { return CultivationOwnerCodec.event(value); }
            public String manifest(CultivationOwnerState.Changed value) { return ""; }
            public EventSeq<CultivationOwnerState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(CultivationOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<CultivationOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(CultivationOwnerState state) { return CultivationOwnerCodec.snapshot(state); }
            public CultivationOwnerState fromJournal(Object bytes) { return CultivationOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
