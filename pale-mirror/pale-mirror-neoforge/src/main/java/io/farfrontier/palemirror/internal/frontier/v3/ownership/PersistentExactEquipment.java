package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentChange;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.MeleeEquipmentUse;
import io.farfrontier.palemirror.frontier.v3.model.ownership.RangedEquipmentUse;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentDeath;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentGroundPickup;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentPlayerToss;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentGroundLoss;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentActorDrop;
import io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentCodec;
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
public final class PersistentExactEquipment extends EventSourcedBehavior<PersistentExactEquipment.Command, ExactEquipmentChange, ExactEquipmentState> {
    public sealed interface Command permits Change, Read { }
    public record Change(ExactEquipmentChange request, ActorRef<Receipt> replyTo) implements Command {
        public Change { Objects.requireNonNull(request); Objects.requireNonNull(replyTo); }
    }
    public record Read(ActorRef<Receipt> replyTo) implements Command { public Read { Objects.requireNonNull(replyTo); } }
    public enum Status { CURRENT, COMPLETED, NO_CURRENT_CLAIM, REJECTED }
    public record Receipt(Status status, ExactEquipmentState state) { }
    public record Projection(long sequence, ExactEquipmentState state) { }
    private final ActorContext<Command> context;
    private final ExactEquipmentState initial;
    private final ExactEquipmentRules rules;
    private final ActorRef<Projection> publications;

    public static Behavior<Command> create(UUID incarnation, ExactEquipmentState initial, ExactEquipmentRules rules, ActorRef<Projection> publications) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(initial); Objects.requireNonNull(rules); Objects.requireNonNull(publications);
        if (initial.revision() != 0 || initial.reservation().isPresent() || initial.lastAccepted().isPresent() || initial.transfer().isPresent() || initial.lastSettled().isPresent()
                || !initial.actorDrop().equals(EquipmentActorDrop.State.empty()) || !initial.containerMove().equals(EquipmentContainerMove.State.empty()) || !initial.groundLoss().equals(EquipmentGroundLoss.State.empty())
                || !initial.playerToss().equals(EquipmentPlayerToss.State.empty()) || !initial.groundPickup().equals(EquipmentGroundPickup.State.empty())
                || !initial.death().equals(EquipmentDeath.State.empty()) || !initial.meleeUse().equals(MeleeEquipmentUse.State.empty())
                || !initial.rangedUse().equals(RangedEquipmentUse.State.empty()) || initial.acceptedSequences().values().stream().anyMatch(sequence -> sequence != 0))
            throw new IllegalArgumentException("equipment owner requires its exact fresh bootstrap");
        return Behaviors.setup(context -> new PersistentExactEquipment(context, incarnation, initial, rules, publications));
    }
    private PersistentExactEquipment(ActorContext<Command> context, UUID incarnation, ExactEquipmentState initial,
            ExactEquipmentRules rules, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.EQUIPMENT),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.initial = initial; this.rules = rules; this.publications = publications;
    }
    @Override public ExactEquipmentState emptyState() { return initial; }
    @Override public CommandHandler<Command, ExactEquipmentChange, ExactEquipmentState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState().onCommand(Change.class, this::change)
                .onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state))).build();
    }
    private Effect<ExactEquipmentChange, ExactEquipmentState> change(ExactEquipmentState state, Change command) {
        var request = command.request();
        boolean physical = request instanceof ExactEquipmentChange.Observed || request instanceof ExactEquipmentChange.Closed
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
        if (state.actorDrop().accepted(request) || state.containerMove().accepted(request) || state.groundLoss().accepted(request) || state.playerToss().accepted(request)
                || state.groundPickup().accepted(request) || state.death().accepted(request) || state.meleeUse().accepted(request) || state.rangedUse().accepted(request)
                || state.lastAccepted().equals(Optional.of(request)) || request instanceof ExactEquipmentChange.Reserve reserve && state.reservation().equals(Optional.of(reserve))
                || request instanceof ExactEquipmentChange.Closed closed && state.lastSettled().equals(Optional.of(closed))
                || request instanceof ExactEquipmentChange.Observed observed && state.lastSettled().filter(done -> done.observed().equals(observed)).isPresent()
                || request instanceof ExactEquipmentChange.Transfer transfer && state.lastSettled().filter(done -> done.observed().transfer().equals(transfer)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.COMPLETED, state));
        if (request instanceof ExactEquipmentChange.Release release
                && state.reservation().filter(claim -> claim.operation().equals(release.reservation())).isEmpty())
            // Only this historical claim is absent. Never free a successor's claim
            // or pretend a new canonical transition was persisted.
            return Effect().reply(command.replyTo(), new Receipt(Status.NO_CURRENT_CLAIM, state));
        if (!rules.admits(state, request)) return Effect().reply(command.replyTo(), new Receipt(Status.REJECTED, state));
        return Effect().persist(request).thenRun(this::publish).thenReply(command.replyTo(), next -> new Receipt(Status.COMPLETED, next));
    }
    private void publish(ExactEquipmentState state) {
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("equipment journal diverged from its canonical revision");
        publications.tell(new Projection(state.revision(), state));
    }
    @Override public EventHandler<ExactEquipmentState, ExactEquipmentChange> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent(ExactEquipmentState::apply);
    }
    @Override public SignalHandler<ExactEquipmentState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publish).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<ExactEquipmentChange, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(ExactEquipmentChange event) { return ExactEquipmentCodec.event(event); }
            @Override public String manifest(ExactEquipmentChange event) { return ""; }
            @Override public EventSeq<ExactEquipmentChange> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported equipment event manifest");
                return EventSeq.single(ExactEquipmentCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<ExactEquipmentState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(ExactEquipmentState state) { return ExactEquipmentCodec.snapshot(state); }
            @Override public ExactEquipmentState fromJournal(Object bytes) {
                if (!(bytes instanceof byte[] data)) throw new IllegalArgumentException("unsupported equipment snapshot representation");
                var state = ExactEquipmentCodec.snapshot(data);
                if (!state.owner().equals(initial.owner())) throw new IllegalArgumentException("equipment snapshot belongs to another owner");
                return state;
            }
        };
    }
}
