package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentAuthorityCodec;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.SupervisorStrategy;
import org.apache.pekko.actor.typed.delivery.ProducerController;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.delivery.EventSourcedProducerQueue;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Owns physical facts, not family progress. Its ingress must follow the native executor's verified observation/witness boundary. */
public final class PersistentBodyOwner extends EventSourcedBehavior<PersistentBodyOwner.Command, ActorBodyOwnerEvent, ActorBodyOwnerState> {
    public sealed interface Command permits OwnerStop, Change, Read, ReadyToDeliver, DeathInput, DeathInputStopped, DeliveryStopped { }
    public record Change(ActorBodyOwnerEvent request, ActorRef<Receipt> replyTo) implements Command {
        public Change { Objects.requireNonNull(request); Objects.requireNonNull(replyTo); }
    }
    public record Read(ActorRef<Receipt> replyTo) implements Command {
        public Read { Objects.requireNonNull(replyTo); }
    }
    private record ReadyToDeliver(ProducerController.RequestNext<byte[]> next) implements Command { }
    private record DeathInput(PersistentResidentAuthority.DeathInput input) implements Command { }
    private record DeathInputStopped() implements Command { }
    private record DeliveryStopped() implements Command { }
    public enum Status { CURRENT, COMPLETED, STALE, REJECTED }
    public record Receipt(Status status, ActorBodyOwnerState state) { }
    public record Projection(long sequence, ActorBodyOwnerState state) { }

    private final ActorContext<Command> context;
    private final UUID incarnation;
    private final ActorBodyOwnerState initial;
    private final WorldBounds bounds;
    private final ActorRef<Projection> publications;
    private final ActorRef<PersistentResidentAuthority.Command> authority;
    private final CanonicalOwnerId authorityId;
    // Transport state only. Durable work is reconstructed from the terminal fact;
    // Pekko's queue owns unconfirmed delivery, not another domain outbox.
    private ActorRef<ProducerController.Command<byte[]>> producer;
    private ResidentDeathNotice deathNotice;
    private byte[] deathPayload;
    private boolean submitted;

    public static Behavior<Command> create(UUID incarnation, ActorBodyOwnerState initial, WorldBounds bounds,
            ActorRef<PersistentResidentAuthority.Command> authority, ActorRef<Projection> publications) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(initial); Objects.requireNonNull(bounds);
        Objects.requireNonNull(authority); Objects.requireNonNull(publications);
        if (initial.sequence() != 0 || initial.body().location().condition().status() != ActorLifeStatus.ALIVE
                || !initial.body().recovery().current().isEmpty() || !initial.body().recovery().tombstones().isEmpty())
            throw new IllegalArgumentException("body owner requires a fresh unmaterialized bootstrap");
        return Behaviors.supervise(Behaviors.<Command>setup(context ->
                new PersistentBodyOwner(context, incarnation, initial, bounds, authority, publications)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
    }
    private PersistentBodyOwner(ActorContext<Command> context, UUID incarnation, ActorBodyOwnerState initial,
            WorldBounds bounds, ActorRef<PersistentResidentAuthority.Command> authority, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.body().owner(), OwnerPersistenceIds.Record.BODY),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.incarnation = incarnation; this.initial = initial; this.bounds = bounds;
        this.authority = authority; this.publications = publications;
        authorityId = new CanonicalOwnerId(initial.body().owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, initial.body().owner().subject());
    }
    static PersistenceId deathDeliveryId(UUID incarnation, CanonicalOwnerId physicalOwner) {
        if (physicalOwner.kind() != CanonicalOwnerId.Kind.PHYSICAL_EXECUTION) throw new IllegalArgumentException("death producer lacks its physical owner");
        return OwnerPersistenceIds.id(incarnation, physicalOwner, OwnerPersistenceIds.Record.BODY_DEATH_DELIVERY);
    }
    @Override public ActorBodyOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, ActorBodyOwnerEvent, ActorBodyOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Change.class, this::change)
                .onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state)))
                .onCommand(ReadyToDeliver.class, (state, command) -> Effect().none().thenRun(ignored -> {
                    if (deathPayload != null && !submitted) {
                        submitted = true;
                        command.next().sendNextTo().tell(deathPayload);
                    }
                }))
                .onCommand(DeathInput.class, (state, command) -> Effect().none().thenRun(ignored -> {
                    if (!command.input().owner().equals(authorityId)) throw new IllegalArgumentException("body death delivery names another activity owner");
                    if (command.input().retainedDeath().isPresent()) {
                        if (!command.input().retainedDeath().equals(Optional.of(deathNotice)))
                            throw new IllegalStateException("activity owner retains a conflicting terminal body fact");
                        // Recovery may find the receiver already durably closed. Its
                        // exact fact discharges this obligation; absence never does.
                        // Do not recover another transport queue for an already
                        // completed terminal resident merely because the JVM restarted.
                        if (producer != null) { context.unwatch(producer); context.stop(producer); }
                        return;
                    }
                    ensureProducer();
                    context.watchWith(command.input().controller(), new DeathInputStopped());
                    producer.tell(new ProducerController.RegisterConsumer<>(command.input().controller()));
                }))
                .onCommand(DeathInputStopped.class, (state, command) -> Effect().none().thenRun(ignored -> requestDeathInput()))
                .onCommand(DeliveryStopped.class, (state, command) -> { throw new IllegalStateException("body death producer stopped"); })
                .build();
    }
    private Effect<ActorBodyOwnerEvent, ActorBodyOwnerState> change(ActorBodyOwnerState state, Change command) {
        var request = command.request();
        if (!request.owner().equals(state.body().owner()))
            return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
        if (state.lastAccepted().equals(Optional.of(request)))
            return Effect().reply(command.replyTo(), new Receipt(Status.COMPLETED, state));
        if (request.predecessorSequence() != state.sequence())
            return Effect().reply(command.replyTo(), new Receipt(Status.STALE, state));
        try { state.apply(request, bounds); }
        catch (IllegalArgumentException invalid) {
            context.getLog().warn("PMV3_BODY_CHANGE_REJECTED owner={} sequence={} change={} reason={}",
                    request.owner(), state.sequence(), request.change().getClass().getSimpleName(), invalid.getMessage());
            return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
        }
        return Effect().persist(request).thenRun(this::publish)
                .thenReply(command.replyTo(), next -> new Receipt(Status.COMPLETED, next));
    }
    private void publish(ActorBodyOwnerState state) {
        if (lastSequenceNumber(context) != state.sequence()) throw new IllegalStateException("body journal sequence diverged from its domain receipt");
        publications.tell(new Projection(state.sequence(), state));
        if (Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace")) state.travel().ifPresent(travel ->
                context.getLog().info("PMV3_OWNED_BODY_COLD actor={} sourceSequence={} departed={} arrival={} surfaces={} execution={}", state.body().owner().subject(),
                        state.sequence(), travel.journey().departedAtTick(), travel.journey().arrivalTick(), travel.journey().waypointCount(), travel.grant().execution()));
        if (state.body().location().condition().status() == ActorLifeStatus.DEAD) startDeathDelivery(state);
    }
    private void startDeathDelivery(ActorBodyOwnerState state) {
        if (deathNotice != null) return;
        var terminal = state.lastAccepted().orElseThrow();
        if (!(terminal.change() instanceof ActorBodyOwnerEvent.Observed observed) || !(observed.observation() instanceof ActorBodyDied died))
            throw new IllegalStateException("dead body lost its exact durable fatality fact");
        deathNotice = new ResidentDeathNotice(authorityId, state.body().owner(), state.sequence(), died.body());
        deathPayload = ResidentAuthorityCodec.event(new ResidentAuthorityEvent.Died(deathNotice));
        requestDeathInput();
    }
    private void ensureProducer() {
        if (producer != null) return;
        var queueId = deathDeliveryId(incarnation, initial.body().owner());
        producer = context.spawn(ProducerController.create(byte[].class, queueId.id(),
                Optional.of(EventSourcedProducerQueue.<byte[]>create(queueId))), "death-producer");
        context.watchWith(producer, new DeliveryStopped());
        producer.tell(new ProducerController.Start<>(context.messageAdapter(ProducerController.requestNextClass(), ReadyToDeliver::new)));
    }
    private void requestDeathInput() {
        authority.tell(new PersistentResidentAuthority.GetDeathInput(context.messageAdapter(PersistentResidentAuthority.DeathInput.class, DeathInput::new)));
    }
    @Override public EventHandler<ActorBodyOwnerState, ActorBodyOwnerEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> state.apply(event, bounds));
    }
    @Override public SignalHandler<ActorBodyOwnerState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publish).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<ActorBodyOwnerEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(ActorBodyOwnerEvent event) { return ActorBodyOwnerCodec.event(event); }
            @Override public String manifest(ActorBodyOwnerEvent event) { return ""; }
            @Override public EventSeq<ActorBodyOwnerEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported body event manifest");
                return EventSeq.single(ActorBodyOwnerCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<ActorBodyOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(ActorBodyOwnerState state) { return ActorBodyOwnerCodec.snapshot(state); }
            @Override public ActorBodyOwnerState fromJournal(Object bytes) {
                if (!(bytes instanceof byte[] data)) throw new IllegalArgumentException("unsupported body snapshot representation");
                var restored = ActorBodyOwnerCodec.snapshot(data);
                if (!restored.body().owner().equals(initial.body().owner())) throw new IllegalArgumentException("foreign body snapshot");
                return restored;
            }
        };
    }
}
