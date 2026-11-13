package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.OwnedCombatCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.pattern.Patterns;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Mechanical intent -> exact item preparation -> native closure. Waits retain the same request and occupy no worker. */
public final class PersistentCombat extends EventSourcedBehavior<PersistentCombat.Command, OwnedCombatEvent, OwnedCombatState> {
    public sealed interface Command permits Prepare, Read, EquipmentChanged, EquipmentReply, Unavailable, CoordinationReply, CoordinationUnavailable { }
    public record Prepare(MeleeEquipmentUse.Prepared request, long expectedRevision, OwnedCombatRules.Permission permission, ActorRef<Receipt> replyTo) implements Command {
        public Prepare { Objects.requireNonNull(request); Objects.requireNonNull(permission); Objects.requireNonNull(replyTo); }
    }
    public record Read(ActorRef<Receipt> replyTo) implements Command { public Read { Objects.requireNonNull(replyTo); } }
    public record EquipmentChanged(PersistentExactEquipment.Projection projection, long tick) implements Command {
        public EquipmentChanged { Objects.requireNonNull(projection); if (tick < 0) throw new IllegalArgumentException("negative combat time"); }
    }
    private record EquipmentReply(UUID lifetime, MeleeEquipmentUse.Prepared expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record Unavailable(UUID lifetime, MeleeEquipmentUse.Prepared expected, Throwable failure) implements Command { }
    private record CoordinationReply(UUID lifetime, MeleeEquipmentUse.Prepared expected, PersistentEncounter.Receipt receipt) implements Command { }
    private record CoordinationUnavailable(UUID lifetime, MeleeEquipmentUse.Prepared expected, Throwable failure) implements Command { }
    public enum Status { CURRENT, PENDING, REFUSED }
    public record Receipt(Status status, OwnedCombatState state) { }
    public record Projection(long sequence, OwnedCombatState state) { }
    private final ActorContext<Command> context;
    private final OwnedCombatState initial;
    private final MeleeRules mechanics;
    private final OwnedCombatRules rules;
    private final Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment;
    private final ActorRef<Projection> publications;
    private final ActorRef<PersistentEncounter.Command> encounter;
    private final UUID lifetime = UUID.randomUUID();
    public static Behavior<Command> create(UUID incarnation, CanonicalOwnerId owner, MeleeRules mechanics, OwnedCombatRules rules,
            Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment, ActorRef<PersistentEncounter.Command> encounter, ActorRef<Projection> publications) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(owner); Objects.requireNonNull(mechanics); Objects.requireNonNull(rules);
        equipment = Map.copyOf(equipment); Objects.requireNonNull(publications);
        if (equipment.keySet().stream().anyMatch(peer -> peer.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.world().equals(peer.world())))
            throw new IllegalArgumentException("combat requires its explicit local exact-item peer");
        var peers = equipment;
        return Behaviors.supervise(Behaviors.<Command>setup(context -> new PersistentCombat(context, incarnation, owner, mechanics, rules, peers, encounter, publications)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
    }
    private PersistentCombat(ActorContext<Command> context, UUID incarnation, CanonicalOwnerId owner, MeleeRules mechanics, OwnedCombatRules rules,
            Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment, ActorRef<PersistentEncounter.Command> encounter, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, owner, OwnerPersistenceIds.Record.COMBAT),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.initial = OwnedCombatState.fresh(owner); this.mechanics = mechanics; this.rules = rules;
        this.equipment = Map.copyOf(equipment); this.encounter = Objects.requireNonNull(encounter); this.publications = publications;
    }
    @Override public OwnedCombatState emptyState() { return initial; }
    @Override public CommandHandler<Command, OwnedCombatEvent, OwnedCombatState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState().onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state)))
                .onCommand(Prepare.class, this::prepare).onCommand(EquipmentChanged.class, (state, command) -> equipment(state, command.projection().state(), command.tick()))
                .onCommand(EquipmentReply.class, (state, command) -> {
                    if (!current(state, command.lifetime(), command.expected())) return Effect().none();
                    var receipt = command.receipt();
                    if (!receipt.state().owner().equals(command.expected().target())) throw new IllegalStateException("combat peer replied for another item");
                    if (receipt.status() == PersistentExactEquipment.Status.REJECTED && !receipt.state().meleeUse().accepted(command.expected())) {
                        if (receipt.state().meleeUse().pending().filter(value -> value.request().operation().equals(command.expected().operation())).isPresent())
                            throw new IllegalStateException("resource refused an operation identity already used by another melee intention");
                        return Effect().persist(new OwnedCombatEvent.Refused(command.expected(), state.atTick())).thenRun(this::publish);
                    }
                    if (!receipt.state().meleeUse().accepted(command.expected())) throw new IllegalStateException("combat item reply lost its retained use");
                    return equipment(state, receipt.state(), state.atTick());
                }).onCommand(CoordinationReply.class, (state, command) -> {
                    if (!current(state, command.lifetime(), command.expected()) || state.coordination().isEmpty()) return Effect().none();
                    if (!command.receipt().operation().equals(command.expected().operation())) throw new IllegalStateException("foreign cooperative attack reply");
                    if (command.receipt().status() == PersistentEncounter.Status.REFUSED)
                        return Effect().persist(new OwnedCombatEvent.Refused(command.expected(), state.atTick())).thenRun(this::publish);
                    return Effect().persist(new OwnedCombatEvent.Coordinated(command.expected())).thenRun(next -> { publish(next); requestItem(command.expected()); });
                }).onCommand(CoordinationUnavailable.class, (state, command) -> {
                    if (!current(state, command.lifetime(), command.expected()) || state.coordination().isEmpty()) return Effect().none();
                    throw new IllegalStateException("encounter owner unavailable; retain the exact intention", command.failure());
                }).onCommand(Unavailable.class, (state, command) -> {
                    if (!current(state, command.lifetime(), command.expected())) return Effect().none();
                    throw new IllegalStateException("combat item owner unavailable; recover the same intention", command.failure());
                }).build();
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> prepare(OwnedCombatState state, Prepare command) {
        if (state.pending().equals(Optional.of(command.request()))) return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        if (!equipment.containsKey(command.request().target()) || !rules.admits(state, command.request(), command.expectedRevision(), command.permission()))
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        var event = new OwnedCombatEvent.CoordinationRequested(command.request(), command.expectedRevision(),
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatEngagement.Key.of(command.permission().order()));
        try { event.apply(state, mechanics); }
        catch (IllegalArgumentException refused) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
        return Effect().persist(event).thenRun(next -> { publish(next); requestCoordination(next); })
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> equipment(OwnedCombatState state, ExactEquipmentState equipment, long tick) {
        if (state.pending().filter(request -> request.target().equals(equipment.owner())).isEmpty()) return Effect().none();
        var closed = equipment.meleeUse().lastClosed().filter(value -> state.pending().equals(Optional.of(value.observed().request())));
        if (closed.isEmpty()) return Effect().none();
        return Effect().persist(new OwnedCombatEvent.Closed(closed.orElseThrow(), Math.max(Math.max(state.atTick(), tick), closed.orElseThrow().observed().atTick()))).thenRun(this::publish);
    }
    private boolean current(OwnedCombatState state, UUID messageLifetime, MeleeEquipmentUse.Prepared expected) {
        return lifetime.equals(messageLifetime) && state.pending().equals(Optional.of(expected));
    }
    private void requestCoordination(OwnedCombatState state) {
        var request = state.pending().orElseThrow(); var key = state.coordination().orElseThrow();
        var future = Patterns.retry(() -> AskPattern.<PersistentEncounter.Command, PersistentEncounter.Receipt>ask(encounter,
                reply -> new PersistentEncounter.Reserve(request, key, state, reply), Duration.ofSeconds(2), context.getSystem().scheduler()),
                2, Duration.ofMillis(50), context.getSystem());
        context.pipeToSelf(future, (receipt, failure) -> failure == null ? new CoordinationReply(lifetime, request, receipt) : new CoordinationUnavailable(lifetime, request, failure));
    }
    private void requestItem(MeleeEquipmentUse.Prepared request) {
        var future = Patterns.retry(() -> AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(equipment.get(request.target()),
                reply -> new PersistentExactEquipment.Change(request, reply), Duration.ofSeconds(2), context.getSystem().scheduler()),
                2, Duration.ofMillis(50), context.getSystem());
        context.pipeToSelf(future, (receipt, failure) -> failure == null ? new EquipmentReply(lifetime, request, receipt) : new Unavailable(lifetime, request, failure));
    }
    private void publish(OwnedCombatState state) {
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("combat journal diverged from local revision");
        publications.tell(new Projection(state.revision(), state));
    }
    @Override public EventHandler<OwnedCombatState, OwnedCombatEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state, mechanics));
    }
    @Override public SignalHandler<OwnedCombatState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), state -> { publish(state); if (state.coordination().isPresent()) requestCoordination(state); else state.pending().ifPresent(this::requestItem); }).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<OwnedCombatEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(OwnedCombatEvent event) { return OwnedCombatCodec.event(event); }
            @Override public String manifest(OwnedCombatEvent event) { return ""; }
            @Override public EventSeq<OwnedCombatEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported combat event manifest");
                return EventSeq.single(OwnedCombatCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<OwnedCombatState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(OwnedCombatState state) { return OwnedCombatCodec.snapshot(state); }
            @Override public OwnedCombatState fromJournal(Object value) {
                if (!(value instanceof byte[] bytes)) throw new IllegalArgumentException("unsupported combat snapshot representation");
                var state = OwnedCombatCodec.snapshot(bytes);
                if (!state.owner().equals(initial.owner())) throw new IllegalArgumentException("foreign combat snapshot"); return state;
            }
        };
    }
}
