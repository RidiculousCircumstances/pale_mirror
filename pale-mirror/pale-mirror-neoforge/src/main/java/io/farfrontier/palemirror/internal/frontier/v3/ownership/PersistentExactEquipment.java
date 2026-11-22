package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentOwnerCodec;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.SupervisorStrategy;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Resource-side canonical claim authority. An acknowledgement never means a sword was physically picked up. */
public final class PersistentExactEquipment extends EventSourcedBehavior<PersistentExactEquipment.Command, ExactEquipmentOwnerRecord, ExactEquipmentOwnerRecord.State> {
    public sealed interface Command permits OwnerStop, Change, Read,Initialize, BindColdSource, ColdReply, ColdRetry, ColdProjectionAdopted { }
    private record Initialize(ExactEquipmentOwnerRecord.Initialized declaration) implements Command { }
    public record Change(ExactEquipmentChange request, ActorRef<Receipt> replyTo) implements Command {
        public Change { Objects.requireNonNull(request); Objects.requireNonNull(replyTo); }
    }
    public record Read(ActorRef<Receipt> replyTo) implements Command { public Read { Objects.requireNonNull(replyTo); } }
    public enum Status { CURRENT, PENDING, COMPLETED, NO_CURRENT_CLAIM, REJECTED }
    public record Receipt(Status status, ExactEquipmentState state) { }
    public sealed interface Publication permits Projection,Recovered,ColdProjection { }
    public record Projection(long sequence, ExactEquipmentState state) implements Publication { }
    public record ColdProjection(Projection current, ColdEquipmentUse.Prepared request, ActorRef<Command> acknowledgement) implements Publication { }
    public record BindColdSource(CanonicalOwnerId owner, ActorRef<PersistentResourceStock.Command> actor) implements Command {
        public BindColdSource { Objects.requireNonNull(owner); Objects.requireNonNull(actor); }
    }
    public record ColdProjectionAdopted(ColdEquipmentUse.Prepared request, long revision) implements Command { }
    private record ColdReply(UUID lifetime, ColdEquipmentUse.Pending expected, PersistentResourceStock.Receipt receipt, Throwable failure) implements Command { }
    private enum ColdRetry implements Command { INSTANCE }
    /** A storage address is opaque. Decoded domain identity must validate against it before publication. */
    public record StorageAddress(WorldRegistration world,String persistenceId) {
        public StorageAddress {
            Objects.requireNonNull(world);Objects.requireNonNull(persistenceId);
            if(!org.apache.pekko.persistence.typed.PersistenceId.extractEntityType(persistenceId)
                    .equals(OwnerPersistenceIds.entityType(world.incarnation(),OwnerPersistenceIds.Record.EQUIPMENT)))
                throw new IllegalArgumentException("equipment storage address belongs to another declared record family or namespace");
        }
    }
    public record Recovered(StorageAddress address,ExactEquipmentOwnerRecord.Initialized declaration,Projection current) implements Publication {
        public Recovered {
            Objects.requireNonNull(address);Objects.requireNonNull(declaration);Objects.requireNonNull(current);
            if(!address.equals(PersistentExactEquipment.address(declaration.world(),declaration.initial().owner())) || !declaration.initial().owner().equals(current.state().owner())
                    || current.sequence()!=current.state().revision())throw new IllegalArgumentException("equipment recovery publication lost its declaration or current revision");
        }
    }
    private final ActorContext<Command> context;
    private final StorageAddress address;
    private final Optional<ExactEquipmentOwnerRecord.Initialized> initial;
    private final ExactEquipmentRules rules;
    private final ActorRef<Publication> publications;

    private final UUID lifetime = UUID.randomUUID();
    private BindColdSource coldSource;
    private ColdEquipmentUse.Pending coldDelivery;
    private long coldAdopted = -1, coldPublished = -1;

    public static StorageAddress address(WorldRegistration world,CanonicalOwnerId owner) {
        if(!world.owner().world().equals(owner.world()))throw new IllegalArgumentException("equipment storage address belongs to another world");
        return new StorageAddress(world,OwnerPersistenceIds.id(world.incarnation(),owner,OwnerPersistenceIds.Record.EQUIPMENT).id());
    }
    /** Paged library discovery yields only storage locators. Each child decodes and validates its own identity. */
    public static java.util.concurrent.CompletionStage<java.util.List<StorageAddress>> storedPage(
            org.apache.pekko.actor.typed.ActorSystem<?> system,WorldRegistration world,Optional<String> after,int limit) {
        if(limit<1 || limit>64)throw new IllegalArgumentException("equipment discovery page bound");
        var journal=org.apache.pekko.persistence.query.PersistenceQuery.get(system.classicSystem()).getReadJournalFor(
                org.apache.pekko.persistence.r2dbc.query.javadsl.R2dbcReadJournal.class,
                org.apache.pekko.persistence.r2dbc.query.javadsl.R2dbcReadJournal.Identifier());
        return journal.currentPersistenceIds(OwnerPersistenceIds.entityType(world.incarnation(),OwnerPersistenceIds.Record.EQUIPMENT),after,limit)
                .map(id->new StorageAddress(world,id)).runWith(org.apache.pekko.stream.javadsl.Sink.seq(),system);
    }
    public static Behavior<Command> create(ExactEquipmentOwnerRecord.Initialized initial,ExactEquipmentRules rules,ActorRef<Publication> publications) {
        Objects.requireNonNull(initial);Objects.requireNonNull(rules);Objects.requireNonNull(publications);
        return Behaviors.setup(context->new PersistentExactEquipment(context,address(initial.world(),initial.initial().owner()),Optional.of(initial),rules,publications));
    }
    public static Behavior<Command> recover(StorageAddress address,ExactEquipmentRules rules,ActorRef<Publication> publications) {
        Objects.requireNonNull(address);Objects.requireNonNull(rules);Objects.requireNonNull(publications);
        return Behaviors.setup(context->new PersistentExactEquipment(context,address,Optional.empty(),rules,publications));
    }
    private PersistentExactEquipment(ActorContext<Command> context,StorageAddress address,Optional<ExactEquipmentOwnerRecord.Initialized> initial,
            ExactEquipmentRules rules,ActorRef<Publication> publications) {
        super(org.apache.pekko.persistence.typed.PersistenceId.ofUniqueId(address.persistenceId()),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200),Duration.ofSeconds(5),0.2));
        this.context=context;this.address=address;this.initial=initial;this.rules=rules;this.publications=publications;
    }
    @Override public ExactEquipmentOwnerRecord.State emptyState(){return ExactEquipmentOwnerRecord.State.empty();}
    @Override public CommandHandler<Command,ExactEquipmentOwnerRecord,ExactEquipmentOwnerRecord.State> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Initialize.class,(state,command)-> {
                    if(!initial.equals(Optional.of(command.declaration())) || state.declaration().isPresent())
                        throw new IllegalStateException("equipment initialization is foreign or repeated");
                    verify(command.declaration());
                    return Effect().persist(command.declaration()).thenRun(this::recovered).thenUnstashAll();
                })
                .onCommand(BindColdSource.class, (state, command) -> {
                    if (state.equipment().isEmpty()) return Effect().stash();
                    var item = state.equipment().orElseThrow();
                    if (command.owner().kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !command.owner().world().equals(item.owner().world())
                            || !command.owner().subject().equals(item.item().economicOwnerId())) throw new IllegalArgumentException("foreign COLD source peer");
                    if (coldSource != null && !coldSource.equals(command)) throw new IllegalStateException("competing COLD source peers");
                    coldSource = command; resumeCold(state); return Effect().none();
                }).onCommand(ColdRetry.class, (state, command) -> { resumeCold(state); return Effect().none(); })
                .onCommand(ColdReply.class, this::coldReply)
                .onCommand(ColdProjectionAdopted.class, (state, command) -> {
                    var item = state.equipment().orElseThrow();
                    if (item.revision() == command.revision() && item.coldUse().pending().filter(value -> value.request().equals(command.request()) && value.lease().isPresent()).isPresent()) {
                        coldAdopted = command.revision(); resumeCold(state);
                    }
                    return Effect().none();
                }).onCommand(Change.class,this::change)
                .onCommand(Read.class,(state,command)->state.equipment().isEmpty()?Effect().stash():Effect().reply(command.replyTo(),new Receipt(Status.CURRENT,state.equipment().orElseThrow())))
                .build();
    }
    private Effect<ExactEquipmentOwnerRecord,ExactEquipmentOwnerRecord.State> change(ExactEquipmentOwnerRecord.State envelope,Change command) {
        if(envelope.equipment().isEmpty())return Effect().stash();
        var state=envelope.equipment().orElseThrow();
        var request = command.request();
        if (request instanceof ColdEquipmentUse.Applied || request instanceof ColdEquipmentUse.Closed)
            return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
        if (request instanceof ColdEquipmentUse.Prepared cold) {
            if (state.coldUse().pending().filter(value -> value.request().equals(cold)).isPresent()) {
                resumeCold(envelope); return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
            }
            var terminal = state.coldUse().last().filter(value -> value.request().equals(cold));
            if (terminal.isPresent()) return Effect().reply(command.replyTo(), new Receipt(terminal.orElseThrow().applied() ? Status.COMPLETED : Status.REJECTED, state));
            if (!rules.admits(state, cold)) return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
            return Effect().persist(new ExactEquipmentOwnerRecord.Changed(cold)).thenRun(this::publishCold)
                    .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next.equipment().orElseThrow()));
        }
        boolean physical = request instanceof ExactEquipmentChange.Unattempted || request instanceof ExactEquipmentChange.Observed || request instanceof ExactEquipmentChange.Closed
                || request instanceof MeleeEquipmentUse.Observed || request instanceof MeleeEquipmentUse.Closed
                || request instanceof RangedEquipmentUse.Observed || request instanceof RangedEquipmentUse.Closed
                || request instanceof EquipmentDeath.Prepared || request instanceof EquipmentDeath.Observed || request instanceof EquipmentDeath.Closed
                || request instanceof EquipmentGroundPickup.Prepared || request instanceof EquipmentGroundPickup.Observed || request instanceof EquipmentGroundPickup.Closed
                || request instanceof EquipmentPlayerToss.Prepared || request instanceof EquipmentPlayerToss.Observed || request instanceof EquipmentPlayerToss.Closed
                || request instanceof EquipmentGroundLoss.Prepared || request instanceof EquipmentGroundLoss.Observed || request instanceof EquipmentGroundLoss.Closed
                || request instanceof EquipmentActorDrop.Observed || request instanceof EquipmentActorDrop.Closed
                || request instanceof EquipmentContainerMove.Request || request instanceof EquipmentContainerMove.Observed || request instanceof EquipmentContainerMove.Closed;
        boolean delegated = request instanceof MeleeEquipmentUse.Prepared || request instanceof RangedEquipmentUse.Prepared;
        if (!request.target().equals(state.owner()) || !physical && !delegated && !state.acceptedSequences().containsKey(request.operation().producer()))
            return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
        if (state.lastWork().equals(Optional.of(request)) || state.actorDrop().accepted(request) || state.containerMove().accepted(request) || state.groundLoss().accepted(request) || state.playerToss().accepted(request)
                || state.groundPickup().accepted(request) || state.death().accepted(request) || state.meleeUse().accepted(request) || state.rangedUse().accepted(request)
                || state.lastAccepted().equals(Optional.of(request)) || request instanceof ExactEquipmentChange.Reserve reserve && state.reservation().equals(Optional.of(reserve))
                || request instanceof ExactEquipmentChange.TransferTerminal terminal && state.lastSettled().equals(Optional.of(terminal))
                || request instanceof ExactEquipmentChange.Observed observed && state.lastClosedTransfer().filter(done -> done.observed().equals(observed)).isPresent()
                || request instanceof ExactEquipmentChange.TransferRequest transfer && state.transferOutcome(transfer).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.COMPLETED, state));
        if (request instanceof ExactEquipmentChange.Release release
                && state.reservation().filter(claim -> claim.operation().equals(release.reservation())).isEmpty())
            // Only this historical claim is absent. Never free a successor's claim
            // or pretend a new canonical transition was persisted.
            return Effect().reply(command.replyTo(), new Receipt(Status.NO_CURRENT_CLAIM, state));
        if (!rules.admits(state, request)) return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
        return Effect().persist(new ExactEquipmentOwnerRecord.Changed(request)).thenRun(this::publish)
                .thenReply(command.replyTo(),next->new Receipt(Status.COMPLETED,next.equipment().orElseThrow()));
    }
    private Effect<ExactEquipmentOwnerRecord, ExactEquipmentOwnerRecord.State> coldReply(ExactEquipmentOwnerRecord.State envelope, ColdReply command) {
        var item = envelope.equipment().orElseThrow();
        if (!lifetime.equals(command.lifetime()) || !item.coldUse().pending().equals(Optional.of(command.expected()))) return Effect().none();
        coldDelivery = null;
        if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), ColdRetry.INSTANCE); return Effect().none(); }
        var pending = command.expected(); var request = pending.request(); var receipt = command.receipt();
        if (!receipt.state().owner().equals(request.source().source().owner())) throw new IllegalStateException("COLD source replied from another owner");
        var source = receipt.state().sources().containers().get(request.source().source().container());
        if (source == null) throw new IllegalStateException("COLD source reply lost its declared container");
        ExactEquipmentChange event;
        if (pending.lease().isEmpty()) {
            var lease = source.coldLease().filter(value -> value.claim().equals(request.source()));
            if (receipt.status() == PersistentResourceStock.Status.CURRENT && lease.isPresent()) event = new ColdEquipmentUse.Applied(request, lease.orElseThrow());
            else if (receipt.status() == PersistentResourceStock.Status.REFUSED) event = new ColdEquipmentUse.Closed(request, false);
            else throw new IllegalStateException("COLD source has neither its held lease nor refusal");
        } else {
            if (receipt.status() != PersistentResourceStock.Status.CURRENT || source.coldLease().equals(pending.lease())
                    || source.leaseSequence() < pending.lease().orElseThrow().sequence()) throw new IllegalStateException("COLD source release lacks positive retirement");
            event = new ColdEquipmentUse.Closed(request, true);
        }
        return Effect().persist(new ExactEquipmentOwnerRecord.Changed(event)).thenRun(this::publishCold);
    }
    private void publishCold(ExactEquipmentOwnerRecord.State state) { publish(state); resumeCold(state); }
    private void resumeCold(ExactEquipmentOwnerRecord.State state) {
        var item = state.equipment().orElse(null); if (item == null || coldSource == null) return;
        var pending = item.coldUse().pending().orElse(null); if (pending == null || pending.equals(coldDelivery)) return;
        if (!coldSource.owner().equals(pending.request().source().source().owner())) throw new IllegalStateException("COLD item peer does not own its retained source");
        if (pending.lease().isPresent() && coldAdopted != item.revision()) {
            if (coldPublished != item.revision()) {
                coldPublished = item.revision(); publications.tell(new ColdProjection(projection(state), pending.request(), context.getSelf()));
            }
            return;
        }
        coldDelivery = pending;
        var request = pending.request(); var responseLifetime = lifetime;
        context.pipeToSelf(org.apache.pekko.actor.typed.javadsl.AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(coldSource.actor(),
                reply -> pending.lease().isPresent() ? new PersistentResourceStock.ReleaseColdSource(pending.lease().orElseThrow(), reply)
                        : new PersistentResourceStock.Change(new ResourceStockSourceChange.ColdHeld(request.source().source(), request.source().operation(), request.source()), reply),
                Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, failure) -> new ColdReply(responseLifetime, pending, receipt, failure));
    }
    private void verify(ExactEquipmentOwnerRecord.Initialized declaration) {
        if(!declaration.world().equals(address.world()) || !address(declaration.world(),declaration.initial().owner()).equals(address)
                || initial.filter(expected->!expected.equals(declaration)).isPresent())
            throw new IllegalStateException("equipment identity/source contradicts its registered world or opaque storage address");
    }
    private Projection projection(ExactEquipmentOwnerRecord.State envelope) {
        verify(envelope.declaration().orElseThrow());
        if(lastSequenceNumber(context)!=envelope.journalSequence())throw new IllegalStateException("equipment journal diverged from initialization plus domain revision");
        var state=envelope.equipment().orElseThrow();return new Projection(state.revision(),state);
    }
    private void publish(ExactEquipmentOwnerRecord.State state){var current=projection(state);publications.tell(current);ActivityTraceOwners.equipment(address.world().incarnation(),current.state());}
    private void recovered(ExactEquipmentOwnerRecord.State state) {
        if(state.declaration().isEmpty()) {
            var declared=initial.orElseThrow(()->new IllegalStateException("discovered equipment journal has no definition or snapshot"));
            context.getSelf().tell(new Initialize(declared));return;
        }
        publications.tell(new Recovered(address,state.declaration().orElseThrow(),projection(state))); resumeCold(state);
    }
    @Override public EventHandler<ExactEquipmentOwnerRecord.State,ExactEquipmentOwnerRecord> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state,event)->{
            if(event instanceof ExactEquipmentOwnerRecord.Initialized initialized)verify(initialized);
            return state.apply(event);
        });
    }
    @Override public SignalHandler<ExactEquipmentOwnerRecord.State> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(),this::recovered).build();
    }
    @Override public Optional<Integer> stashCapacity(){return Optional.of(128);}
    @Override public RetentionCriteria retentionCriteria(){return RetentionCriteria.snapshotEvery(64,2);}
    @Override public EventAdapter<ExactEquipmentOwnerRecord,byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(ExactEquipmentOwnerRecord event){return ExactEquipmentOwnerCodec.event(event);}
            @Override public String manifest(ExactEquipmentOwnerRecord event){return "";}
            @Override public EventSeq<ExactEquipmentOwnerRecord> fromJournal(byte[] bytes,String manifest) {
                if(!manifest.isEmpty())throw new IllegalArgumentException("unsupported equipment owner manifest");
                return EventSeq.single(ExactEquipmentOwnerCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<ExactEquipmentOwnerRecord.State> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(ExactEquipmentOwnerRecord.State state){return ExactEquipmentOwnerCodec.snapshot(state);}
            @Override public ExactEquipmentOwnerRecord.State fromJournal(Object bytes) {
                if(!(bytes instanceof byte[] data))throw new IllegalArgumentException("unsupported equipment owner snapshot representation");
                var state=ExactEquipmentOwnerCodec.snapshot(data);state.declaration().ifPresent(PersistentExactEquipment.this::verify);return state;
            }
        };
    }
}
