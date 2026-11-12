package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.SupervisorStrategy;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.persistence.typed.EventAdapter;
import org.apache.pekko.persistence.typed.EventSeq;
import org.apache.pekko.persistence.typed.PersistenceId;
import org.apache.pekko.persistence.typed.RecoveryCompleted;
import org.apache.pekko.persistence.typed.SnapshotAdapter;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Independent durable resident activity authority. The old world engine is not a persistence participant. */
public final class PersistentResidentAuthority extends EventSourcedBehavior<PersistentResidentAuthority.Command,
        ResidentAuthorityEvent, ResidentAuthorityState> {
    public sealed interface Command permits Change, Checkpoint, Death, Read, ContinueHandoff { }
    private record ContinueHandoff(ResidentAuthorityChange expected) implements Command { }
    public record Change(ResidentAuthorityChange request, ActorRef<Receipt> replyTo) implements Command {
        public Change { Objects.requireNonNull(request); Objects.requireNonNull(replyTo); }
    }
    public record Checkpoint(ResidentAuthorityChange.Checkpoint acknowledgement, ActorRef<Receipt> replyTo) implements Command {
        public Checkpoint { Objects.requireNonNull(acknowledgement); Objects.requireNonNull(replyTo); }
    }
    /** Admitted only by the common body's verified fatality path; absence is never a death notice. */
    public record Death(ResidentDeathNotice notice, ActorRef<Receipt> replyTo) implements Command {
        public Death { Objects.requireNonNull(notice); Objects.requireNonNull(replyTo); }
    }
    public record Read(ActorRef<Receipt> replyTo) implements Command {
        public Read { Objects.requireNonNull(replyTo); }
    }
    public enum Status { CURRENT, PENDING, COMPLETED, REJECTED, DEAD }
    public record Receipt(Status status, Optional<ResidentAuthorityChange> request, ResidentAuthorityState state) { }
    /** Read-only publication. Consumers retain the sequence and reject older publications. */
    public record Projection(long sequence, ResidentAuthorityState state) { }

    private final ActorContext<Command> context;
    private final ResidentAuthorityState initial;
    private final ResidentAuthorityRules rules;
    private final ActorRef<Projection> publications;

    public static Behavior<Command> create(UUID worldIncarnation, ResidentAuthorityState initial,
            ResidentAuthorityRules rules, ActorRef<Projection> publications) {
        Objects.requireNonNull(worldIncarnation); Objects.requireNonNull(initial); Objects.requireNonNull(rules); Objects.requireNonNull(publications);
        if (initial.generation() != 0 || initial.pending().isPresent() || !initial.alive())
            throw new IllegalArgumentException("persistent authority bootstrap requires a fresh resident, never adoption of a legacy execution");
        return Behaviors.setup(context -> new PersistentResidentAuthority(context, worldIncarnation, initial, rules, publications));
    }
    private PersistentResidentAuthority(ActorContext<Command> context, UUID worldIncarnation,
            ResidentAuthorityState initial, ResidentAuthorityRules rules, ActorRef<Projection> publications) {
        super(persistenceId(worldIncarnation, initial.owner()),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.initial = initial; this.rules = rules; this.publications = publications;
    }
    private static PersistenceId persistenceId(UUID incarnation, CanonicalOwnerId owner) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(owner.world().value().getBytes(StandardCharsets.UTF_8)); digest.update((byte) 0);
            digest.update(owner.subject().value().getBytes(StandardCharsets.UTF_8));
            // Full typed identities can exceed the journal's 255-character key. The
            // storage key is bounded; snapshots still validate the complete owner.
            return PersistenceId.of("resident-authority-" + incarnation, java.util.HexFormat.of().formatHex(digest.digest()));
        } catch (NoSuchAlgorithmException failure) { throw new IllegalStateException("Java SHA-256 is unavailable", failure); }
    }
    @Override public ResidentAuthorityState emptyState() { return initial; }
    @Override public CommandHandler<Command, ResidentAuthorityEvent, ResidentAuthorityState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(Change.class, this::change)
                .onCommand(Checkpoint.class, this::checkpoint)
                .onCommand(Death.class, this::death)
                .onCommand(ContinueHandoff.class, (state, command) -> {
                    if (state.pending().filter(pending -> pending.change().equals(command.expected())).isEmpty() || !rules.completes(state))
                        return Effect().none();
                    return Effect().persist(new ResidentAuthorityEvent.Completed(command.expected())).thenRun(this::publish);
                })
                .onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), receipt(Status.CURRENT, null, state)))
                .build();
    }
    private Effect<ResidentAuthorityEvent, ResidentAuthorityState> change(ResidentAuthorityState state, Change command) {
        var request = command.request();
        if (!state.alive())
            return Effect().reply(command.replyTo(), receipt(Status.DEAD, request, state));
        if (state.pending().filter(pending -> pending.change().equals(request)).isPresent()) {
            if (rules.completes(state)) return Effect().persist(new ResidentAuthorityEvent.Completed(request)).thenRun(this::publish)
                    .thenReply(command.replyTo(), next -> receipt(Status.COMPLETED, request, next));
            return Effect().reply(command.replyTo(), receipt(Status.PENDING, request, state));
        }
        if (state.lastCompleted().equals(Optional.of(request)))
            return Effect().reply(command.replyTo(), receipt(Status.COMPLETED, request, state));
        if (state.pending().isEmpty() && state.current().filter(grant -> grant.request().equals(request)).isPresent())
            return Effect().reply(command.replyTo(), receipt(Status.COMPLETED, request, state));
        if (!rules.admits(state, request)) return Effect().reply(command.replyTo(), receipt(Status.REJECTED, request, state));
        if (request instanceof ResidentAuthorityChange.Retire retirement)
            return Effect().persist(new ResidentAuthorityEvent.Retired(retirement)).thenRun(this::publish)
                    .thenReply(command.replyTo(), next -> receipt(Status.COMPLETED, request, next));
        var events = new ArrayList<ResidentAuthorityEvent>(); events.add(new ResidentAuthorityEvent.Opened(request));
        var opened = state.opened(request);
        if (rules.completes(opened)) events.add(new ResidentAuthorityEvent.Completed(request));
        return Effect().persist(events).thenRun(this::publish)
                .thenReply(command.replyTo(), next -> receipt(next.pending().isPresent() ? Status.PENDING : Status.COMPLETED, request, next));
    }
    private Effect<ResidentAuthorityEvent, ResidentAuthorityState> checkpoint(ResidentAuthorityState state, Checkpoint command) {
        var acknowledgement = command.acknowledgement(); var request = acknowledgement.change();
        if (!state.alive())
            return Effect().reply(command.replyTo(), receipt(Status.DEAD, request, state));
        // Lost delivery acknowledgement: report the already durable outcome without
        // accepting another checkpoint or persisting the same completion again.
        if (!(request instanceof ResidentAuthorityChange.Retire) && state.lastCompleted().equals(Optional.of(request)))
            return Effect().reply(command.replyTo(), receipt(Status.COMPLETED, request, state));
        if (!rules.admits(state, acknowledgement))
            return Effect().reply(command.replyTo(), receipt(Status.REJECTED, request, state));
        var next = state.checkpointed(acknowledgement);
        var events = new ArrayList<ResidentAuthorityEvent>();
        if (!next.equals(state)) events.add(new ResidentAuthorityEvent.Checkpointed(acknowledgement));
        if (rules.completes(next)) events.add(new ResidentAuthorityEvent.Completed(request));
        if (events.isEmpty()) return Effect().reply(command.replyTo(), receipt(Status.PENDING, request, state));
        return Effect().persist(events).thenRun(this::publish)
                .thenReply(command.replyTo(), updated -> receipt(updated.pending().isPresent() ? Status.PENDING : Status.COMPLETED, request, updated));
    }
    private Effect<ResidentAuthorityEvent, ResidentAuthorityState> death(ResidentAuthorityState state, Death command) {
        if (!command.notice().target().equals(state.owner()))
            return Effect().reply(command.replyTo(), receipt(Status.REJECTED, null, state));
        if (!state.alive())
            return Effect().reply(command.replyTo(), receipt(Status.DEAD, null, state));
        return Effect().persist(new ResidentAuthorityEvent.Died(command.notice())).thenRun(this::publish)
                .thenReply(command.replyTo(), next -> receipt(Status.DEAD, null, next));
    }
    private static Receipt receipt(Status status, ResidentAuthorityChange request, ResidentAuthorityState state) {
        return new Receipt(status, Optional.ofNullable(request), state);
    }
    private void publish(ResidentAuthorityState state) {
        publications.tell(new Projection(lastSequenceNumber(context), state));
    }
    @Override public EventHandler<ResidentAuthorityState, ResidentAuthorityEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<ResidentAuthorityState> signalHandler() {
        // Re-publish an unfinished handoff after recovery; consumers resume its exact
        // retained obligations. Recovery never acknowledges or replays a native effect.
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), state -> {
            publish(state);
            state.pending().ifPresent(pending -> context.getSelf().tell(new ContinueHandoff(pending.change())));
        }).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<ResidentAuthorityEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(ResidentAuthorityEvent event) { return ResidentAuthorityCodec.event(event); }
            // R2DBC 2.0.0-M1 does not retain adapter manifests (R2dbcJournal FIXME #84).
            // The closed version and event tags live in the payload, checked by the
            // domain codec. There is no fallback accepting an older representation.
            @Override public String manifest(ResidentAuthorityEvent event) { return ""; }
            @Override public EventSeq<ResidentAuthorityEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported resident authority event manifest");
                return EventSeq.single(ResidentAuthorityCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<ResidentAuthorityState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(ResidentAuthorityState state) { return ResidentAuthorityCodec.snapshot(state); }
            @Override public ResidentAuthorityState fromJournal(Object bytes) {
                if (!(bytes instanceof byte[] data)) throw new IllegalArgumentException("unsupported resident authority snapshot representation");
                var restored = ResidentAuthorityCodec.snapshot(data);
                if (!restored.owner().equals(initial.owner()))
                    throw new IllegalArgumentException("resident authority snapshot belongs to another owner");
                return restored;
            }
        };
    }
}
