package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import io.farfrontier.palemirror.frontier.v3.model.Settlement;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.persistence.LandUseOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Only short land admissions serialize here. Surveying, growth and workers belong to homes. */
public final class PersistentLandUse extends EventSourcedBehavior<PersistentLandUse.Command, LandUseOwnerState.Change, LandUseOwnerState> {
    public sealed interface Command permits OwnerStop, Admit, Discover, Read { }
    public record Admit(LandUseOwnerState.Admit request, ActorRef<Receipt> reply) implements Command { }
    public record Discover(LandUseOwnerState.Discover request, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Receipt(boolean accepted, LandUseOwnerState state) { }
    public record Projection(long sequence, LandUseOwnerState state) { }
    private final LandUseOwnerState initial;
    private final FrontierBootstrap bootstrap;
    private final Set<SubjectId> settlements;
    private final ActorRef<Projection> publications;
    public static Behavior<Command> create(UUID incarnation, LandUseOwnerState initial, FrontierBootstrap bootstrap, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentLandUse(incarnation, initial, bootstrap, publications));
    }
    private PersistentLandUse(UUID incarnation, LandUseOwnerState initial, FrontierBootstrap bootstrap, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.LAND), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.initial = initial; this.publications = publications;
        this.bootstrap = bootstrap;
        settlements = bootstrap.settlements().stream().map(Settlement::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    @Override public LandUseOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, LandUseOwnerState.Change, LandUseOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Admit.class, (state, command) -> change(state, command.request(), command.reply()))
                .onCommand(Discover.class, (state, command) -> {
                    var request = command.request();
                    var extent = request.area().extent();
                    if (!settlements.contains(request.home()) || !bootstrap.bounds().contains(extent.min()) || !bootstrap.bounds().contains(extent.max())
                            || !LandUseOwnerCodec.fitsTerrainBudget(request))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    return change(state, request, command.reply());
                })
                .build();
    }
    private Effect<LandUseOwnerState.Change, LandUseOwnerState> change(LandUseOwnerState state, LandUseOwnerState.Change request, ActorRef<Receipt> reply) {
        LandUseOwnerState next;
        try { next = request.apply(state); }
        catch (IllegalArgumentException unavailable) { return Effect().reply(reply, new Receipt(false, state)); }
        if (next == state) return Effect().reply(reply, new Receipt(true, state));
        return Effect().persist(request).thenRun(this::publish).thenReply(reply, value -> new Receipt(true, value));
    }
    private void publish(LandUseOwnerState state) { publications.tell(new Projection(state.rights().revision(), state)); }
    @Override public EventHandler<LandUseOwnerState, LandUseOwnerState.Change> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<LandUseOwnerState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publish).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<LandUseOwnerState.Change, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(LandUseOwnerState.Change value) {
                return switch (value) {
                    case LandUseOwnerState.Admit admit -> LandUseOwnerCodec.event(admit);
                    case LandUseOwnerState.Discover discover -> LandUseOwnerCodec.discovery(discover);
                };
            }
            public String manifest(LandUseOwnerState.Change value) { return value instanceof LandUseOwnerState.Discover ? "discovery" : ""; }
            public EventSeq<LandUseOwnerState.Change> fromJournal(byte[] bytes, String manifest) {
                return EventSeq.single(switch (manifest) {
                    case "" -> LandUseOwnerCodec.event(bytes);
                    case "discovery" -> LandUseOwnerCodec.discovery(bytes);
                    default -> throw new IllegalArgumentException("unknown land event");
                });
            }
        };
    }
    @Override public SnapshotAdapter<LandUseOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(LandUseOwnerState state) { return LandUseOwnerCodec.snapshot(state); }
            public LandUseOwnerState fromJournal(Object bytes) { return LandUseOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
