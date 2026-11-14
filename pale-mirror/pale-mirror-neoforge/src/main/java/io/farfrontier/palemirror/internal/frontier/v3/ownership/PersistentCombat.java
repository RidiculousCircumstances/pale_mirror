package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.MeleeRules;
import io.farfrontier.palemirror.frontier.v3.model.combat.RangedRules;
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
    public sealed interface Command permits OwnerStop, Prepare, Read, EquipmentChanged, EquipmentReply, Unavailable, CoordinationReply, CoordinationUnavailable,
            PrepareRanged, RangedOutcome, RangedNativeClosed, RangedStockReply, RangedWeaponReply, RangedClosedReply, RangedUnavailable { }
    public record Prepare(MeleeEquipmentUse.Prepared request, long expectedRevision, OwnedCombatRules.Permission permission, ActorRef<Receipt> replyTo) implements Command {
        public Prepare { Objects.requireNonNull(request); Objects.requireNonNull(permission); Objects.requireNonNull(replyTo); }
    }
    public record PrepareRanged(RangedEquipmentUse.Prepared request, long expectedRevision, OwnedCombatRules.RangedPermission permission, ActorRef<Receipt> replyTo) implements Command {
        public PrepareRanged { Objects.requireNonNull(request); Objects.requireNonNull(permission); Objects.requireNonNull(replyTo); }
    }
    public record RangedOutcome(RangedEquipmentUse.Observed observed, ActorRef<Receipt> replyTo) implements Command {
        public RangedOutcome { Objects.requireNonNull(observed); Objects.requireNonNull(replyTo); }
    }
    public record RangedNativeClosed(RangedEquipmentUse.Observed observed, ActorRef<Receipt> replyTo) implements Command {
        public RangedNativeClosed { Objects.requireNonNull(observed); Objects.requireNonNull(replyTo); }
    }
    private record RangedStockReply(UUID lifetime, RangedEquipmentUse.Prepared expected, PersistentResourceStock.Receipt receipt) implements Command { }
    private record RangedWeaponReply(UUID lifetime, RangedEquipmentUse.Prepared expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record RangedClosedReply(UUID lifetime, RangedEquipmentUse.Observed expected, ResourceStockChange.Closed stock,
            Optional<RangedEquipmentUse.Closed> weapon) implements Command { }
    private record RangedUnavailable(UUID lifetime, RangedEquipmentUse.Prepared expected, OwnedRangedCombat.Phase phase,
            Optional<RangedEquipmentUse.Observed> observed, Throwable failure) implements Command { }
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
    private final RangedRules rangedMechanics;
    private final Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> stock;
    private final OwnedCombatRules rules;
    private final Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment;
    private final ActorRef<Projection> publications;
    private final ActorRef<PersistentEncounter.Command> encounter;
    private final UUID lifetime = UUID.randomUUID();
    public static Behavior<Command> create(UUID incarnation, CanonicalOwnerId owner, MeleeRules mechanics, RangedRules rangedMechanics, OwnedCombatRules rules,
            Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment, Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> stock,
            ActorRef<PersistentEncounter.Command> encounter, ActorRef<Projection> publications) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(owner); Objects.requireNonNull(mechanics); Objects.requireNonNull(rangedMechanics); Objects.requireNonNull(rules);
        equipment = Map.copyOf(equipment); Objects.requireNonNull(publications);
        if (equipment.keySet().stream().anyMatch(peer -> peer.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.world().equals(peer.world())))
            throw new IllegalArgumentException("combat requires its explicit local exact-item peer");
        var peers = equipment; var stocks = Map.copyOf(stock);
        if (stocks.keySet().stream().anyMatch(peer -> peer.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !peer.world().equals(owner.world())))
            throw new IllegalArgumentException("combat requires declared local stock peers");
        return Behaviors.supervise(Behaviors.<Command>setup(context -> new PersistentCombat(context, incarnation, owner, mechanics, rangedMechanics, rules, peers, stocks, encounter, publications)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
    }
    private PersistentCombat(ActorContext<Command> context, UUID incarnation, CanonicalOwnerId owner, MeleeRules mechanics, RangedRules rangedMechanics, OwnedCombatRules rules,
            Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment, Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> stock,
            ActorRef<PersistentEncounter.Command> encounter, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, owner, OwnerPersistenceIds.Record.COMBAT),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.initial = OwnedCombatState.fresh(owner); this.mechanics = mechanics; this.rules = rules;
        this.rangedMechanics = Objects.requireNonNull(rangedMechanics); this.stock = Map.copyOf(stock);
        this.equipment = Map.copyOf(equipment); this.encounter = Objects.requireNonNull(encounter); this.publications = publications;
    }
    @Override public OwnedCombatState emptyState() { return initial; }
    @Override public CommandHandler<Command, OwnedCombatEvent, OwnedCombatState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop()).onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state)))
                .onCommand(PrepareRanged.class, this::prepareRanged).onCommand(RangedOutcome.class, this::rangedOutcome)
                .onCommand(RangedNativeClosed.class, this::rangedNativeClosed)
                .onCommand(RangedStockReply.class, this::rangedStock).onCommand(RangedWeaponReply.class, this::rangedWeapon)
                .onCommand(RangedClosedReply.class, this::rangedClosed)
                .onCommand(RangedUnavailable.class, (state, command) -> {
                    if (rangedCurrent(state, command.lifetime(), command.expected(), command.phase(), command.observed()))
                        throw new IllegalStateException("ranged peer unavailable; recover the same preparation or outcome", command.failure());
                    return Effect().none();
                })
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
        try { event.apply(state, mechanics, rangedMechanics); }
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
    private Effect<OwnedCombatEvent, OwnedCombatState> prepareRanged(OwnedCombatState state, PrepareRanged command) {
        if (state.ranged().pending().filter(value -> value.request().equals(command.request())).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        if (!equipment.containsKey(command.request().target()) || !stock.containsKey(command.request().ammunition().target())
                || !rules.admits(state, command.request(), command.expectedRevision(), command.permission(), rangedMechanics))
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        var event = new OwnedCombatEvent.RangedPrepared(command.request(), command.expectedRevision(), command.permission().sight());
        try { event.apply(state, mechanics, rangedMechanics); }
        catch (IllegalArgumentException refused) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
        return Effect().persist(event).thenRun(next -> { publish(next); requestRanged(next); })
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> rangedOutcome(OwnedCombatState state, RangedOutcome command) {
        if (state.ranged().lastClosed().filter(value -> value.observed().equals(command.observed())).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state));
        if (state.ranged().pending().flatMap(OwnedRangedCombat.Pending::observed).equals(Optional.of(command.observed())))
            return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        var event = new OwnedCombatEvent.RangedObserved(command.observed());
        try { event.apply(state, mechanics, rangedMechanics); }
        catch (IllegalArgumentException refused) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
        return Effect().persist(event).thenRun(next -> { publish(next); requestRanged(next); })
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> rangedStock(OwnedCombatState state, RangedStockReply command) {
        if (!rangedCurrent(state, command.lifetime(), command.expected(), OwnedRangedCombat.Phase.AMMUNITION, Optional.empty())) return Effect().none();
        var receipt = command.receipt(); var request = command.expected().ammunition();
        if (!receipt.state().owner().equals(request.target())) throw new IllegalStateException("ranged stock replied for another owner");
        OwnedCombatEvent event;
        if (receipt.state().accepted(request)) event = new OwnedCombatEvent.RangedPhase(command.expected(), OwnedRangedCombat.Phase.WEAPON);
        else if (receipt.status() == PersistentResourceStock.Status.REFUSED) {
            var retained = receipt.state().pending().get(request.access().client());
            if (retained != null && retained.request().operation().equals(request.operation()))
                throw new IllegalStateException("ranged operation identity already belongs to a different stock intention");
            event = new OwnedCombatEvent.RangedRefused(command.expected());
        }
        else throw new IllegalStateException("ranged stock lost its acknowledged intention");
        return Effect().persist(event).thenRun(next -> { publish(next); next.ranged().pending().ifPresent(ignored -> requestRanged(next)); });
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> rangedNativeClosed(OwnedCombatState state, RangedNativeClosed command) {
        if (state.ranged().lastClosed().filter(value -> value.observed().equals(command.observed())).isPresent()
                || state.ranged().pending().filter(value -> value.nativeClosed() && value.observed().equals(Optional.of(command.observed()))).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state));
        var event = new OwnedCombatEvent.RangedNativeClosed(command.observed());
        try { event.apply(state, mechanics, rangedMechanics); }
        catch (IllegalArgumentException refused) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
        return Effect().persist(event).thenRun(next -> { publish(next); requestRanged(next); })
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> rangedWeapon(OwnedCombatState state, RangedWeaponReply command) {
        if (!rangedCurrent(state, command.lifetime(), command.expected(), OwnedRangedCombat.Phase.WEAPON, Optional.empty())) return Effect().none();
        var receipt = command.receipt(); var request = command.expected();
        if (!receipt.state().owner().equals(request.target())) throw new IllegalStateException("ranged weapon replied for another owner");
        OwnedRangedCombat.Phase phase;
        if (receipt.state().rangedUse().accepted(request)) phase = OwnedRangedCombat.Phase.READY;
        else if (receipt.status() == PersistentExactEquipment.Status.REJECTED) {
            if (receipt.state().rangedUse().pending().filter(value -> value.request().operation().equals(request.operation())).isPresent())
                throw new IllegalStateException("ranged operation identity already belongs to a different weapon intention");
            phase = OwnedRangedCombat.Phase.WEAPON_REFUSED;
        } else throw new IllegalStateException("ranged weapon lost its acknowledged intention");
        return Effect().persist(new OwnedCombatEvent.RangedPhase(request, phase)).thenRun(this::publish);
    }
    private Effect<OwnedCombatEvent, OwnedCombatState> rangedClosed(OwnedCombatState state, RangedClosedReply command) {
        var pending = state.ranged().pending().orElse(null);
        if (pending == null || !rangedCurrent(state, command.lifetime(), command.expected().request(), pending.phase(), Optional.of(command.expected()))) return Effect().none();
        var completion = new OwnedRangedCombat.Completion(command.expected(), command.stock(), command.weapon());
        return Effect().persist(new OwnedCombatEvent.RangedClosed(completion)).thenRun(this::publish);
    }
    private boolean rangedCurrent(OwnedCombatState state, UUID messageLifetime, RangedEquipmentUse.Prepared expected,
            OwnedRangedCombat.Phase phase, Optional<RangedEquipmentUse.Observed> observed) {
        return lifetime.equals(messageLifetime) && state.ranged().pending().filter(value -> value.request().equals(expected)
                && value.phase() == phase && value.observed().equals(observed)).isPresent();
    }
    private void requestRanged(OwnedCombatState state) {
        var pending = state.ranged().pending().orElseThrow(); var request = pending.request();
        if (pending.observed().isPresent()) {
            var observed = pending.observed().orElseThrow();
            if (!pending.nativeClosed() || observed.ammunition().outcome() == ResourceStockChange.Outcome.AMBIGUOUS) return;
            var stockClosed = new ResourceStockChange.Closed(observed.ammunition(),
                    new OwnerOperationId(observed.operation().producer(), OwnerOperationId.Kind.RESOURCE_CLOSED, observed.operation().sequence()));
            Optional<RangedEquipmentUse.Closed> weaponClosed = pending.phase() == OwnedRangedCombat.Phase.WEAPON_REFUSED ? Optional.empty()
                    : Optional.of(new RangedEquipmentUse.Closed(observed,
                        new OwnerOperationId(observed.operation().producer(), OwnerOperationId.Kind.RANGED_EQUIPMENT_CLOSED, observed.operation().sequence())));
            var stockFuture = stockChange(observed.ammunition()).thenCompose(ignored -> stockChange(stockClosed));
            var weaponFuture = weaponClosed.map(value -> weaponChange(observed).thenCompose(ignored -> weaponChange(value)))
                    .orElseGet(() -> java.util.concurrent.CompletableFuture.completedFuture(null));
            context.pipeToSelf(stockFuture.thenCombine(weaponFuture, (a, b) -> new RangedClosedReply(lifetime, observed, stockClosed, weaponClosed)),
                    (reply, failure) -> failure == null ? reply : new RangedUnavailable(lifetime, request, pending.phase(), pending.observed(), failure));
        } else if (pending.phase() == OwnedRangedCombat.Phase.AMMUNITION) {
            context.pipeToSelf(askStock(request.ammunition()), (receipt, failure) -> failure == null ? new RangedStockReply(lifetime, request, receipt)
                    : new RangedUnavailable(lifetime, request, pending.phase(), Optional.empty(), failure));
        } else if (pending.phase() == OwnedRangedCombat.Phase.WEAPON) {
            context.pipeToSelf(askWeapon(request), (receipt, failure) -> failure == null ? new RangedWeaponReply(lifetime, request, receipt)
                    : new RangedUnavailable(lifetime, request, pending.phase(), Optional.empty(), failure));
        }
    }
    private java.util.concurrent.CompletionStage<PersistentResourceStock.Receipt> askStock(ResourceStockChange request) {
        return Patterns.retry(() -> AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stock.get(request.target()),
                reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(2), context.getSystem().scheduler()),
                2, Duration.ofMillis(50), context.getSystem());
    }
    private java.util.concurrent.CompletionStage<PersistentExactEquipment.Receipt> askWeapon(ExactEquipmentChange request) {
        return Patterns.retry(() -> AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(equipment.get(request.target()),
                reply -> new PersistentExactEquipment.Change(request, reply), Duration.ofSeconds(2), context.getSystem().scheduler()),
                2, Duration.ofMillis(50), context.getSystem());
    }
    private java.util.concurrent.CompletionStage<PersistentResourceStock.Receipt> stockChange(ResourceStockChange request) {
        return askStock(request).thenApply(receipt -> {
            if (!receipt.state().owner().equals(request.target()) || !receipt.state().accepted(request))
                throw new IllegalStateException("ranged stock refused its retained shared outcome or closure");
            return receipt;
        });
    }
    private java.util.concurrent.CompletionStage<PersistentExactEquipment.Receipt> weaponChange(ExactEquipmentChange request) {
        return askWeapon(request).thenApply(receipt -> {
            if (!receipt.state().owner().equals(request.target()) || !receipt.state().rangedUse().accepted(request))
                throw new IllegalStateException("ranged weapon refused its retained shared outcome or closure");
            return receipt;
        });
    }
    private void publish(OwnedCombatState state) {
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("combat journal diverged from local revision");
        publications.tell(new Projection(state.revision(), state));
    }
    @Override public EventHandler<OwnedCombatState, OwnedCombatEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state, mechanics, rangedMechanics));
    }
    @Override public SignalHandler<OwnedCombatState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), state -> {
            publish(state); state.ranged().pending().ifPresent(ignored -> requestRanged(state));
            if (state.coordination().isPresent()) requestCoordination(state); else state.pending().ifPresent(this::requestItem);
        }).build();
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
