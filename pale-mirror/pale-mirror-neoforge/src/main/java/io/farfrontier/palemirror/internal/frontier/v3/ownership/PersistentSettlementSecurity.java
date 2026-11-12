package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.SupervisorStrategy;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.pattern.Patterns;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Security's durable recruitment chain; item and resident owners advance independently of an economic round. */
public final class PersistentSettlementSecurity extends EventSourcedBehavior<PersistentSettlementSecurity.Command, GuardRecruitmentEvent, GuardRecruitmentState> {
    public sealed interface Command permits Consider, Read, EquipmentReply, ResidentReply, PeerUnavailable { }
    public record Consider(GuardRecruitmentOffer offer, ActorRef<Receipt> replyTo) implements Command {
        public Consider { Objects.requireNonNull(offer); Objects.requireNonNull(replyTo); }
    }
    public record Read(ActorRef<Receipt> replyTo) implements Command { public Read { Objects.requireNonNull(replyTo); } }
    private record EquipmentReply(UUID lifetime, GuardRecruitmentState.Pending expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record ResidentReply(UUID lifetime, GuardRecruitmentState.Pending expected, PersistentResidentAuthority.Receipt receipt) implements Command { }
    private record PeerUnavailable(UUID lifetime, GuardRecruitmentState.Pending expected, Throwable cause) implements Command { }
    public enum Status { CURRENT, PENDING, APPOINTED, REFUSED }
    public record Receipt(Status status, GuardRecruitmentState state) { }
    public record Projection(long sequence, GuardRecruitmentState state) { }
    /** Deployment supplies peers under their explicit canonical identity; no ID prefixes or global state lookup. */
    public record Peers(Map<CanonicalOwnerId, ActorRef<PersistentResidentAuthority.Command>> residents,
            Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment) {
        public Peers {
            residents = Map.copyOf(residents); equipment = Map.copyOf(equipment);
            if (residents.keySet().stream().anyMatch(id -> id.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION)
                    || equipment.keySet().stream().anyMatch(id -> id.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY))
                throw new IllegalArgumentException("guard peer registry has a foreign canonical role");
        }
    }
    /** Transport settings change availability, never turn a timeout into a domain refusal. */
    public record PeerSettings(Duration requestTimeout, int retries, Duration retryDelay) {
        public PeerSettings {
            Objects.requireNonNull(requestTimeout); Objects.requireNonNull(retryDelay);
            if (requestTimeout.isNegative() || requestTimeout.isZero() || requestTimeout.compareTo(Duration.ofSeconds(60)) > 0
                    || retries < 0 || retries > 8 || retryDelay.isNegative() || retryDelay.compareTo(Duration.ofSeconds(5)) > 0)
                throw new IllegalArgumentException("guard peer transport bound");
        }
    }
    private final ActorContext<Command> context;
    private final GuardRecruitmentState initial;
    private final ToolCatalog tools;
    private final GuardRecruitmentRules rules;
    private final Peers peers;
    private final PeerSettings settings;
    private final ActorRef<Projection> publications;
    private final UUID lifetime = UUID.randomUUID();

    public static Behavior<Command> create(UUID incarnation, GuardRecruitmentState initial, ToolCatalog tools, GuardRecruitmentRules rules,
            Peers peers, PeerSettings settings, ActorRef<Projection> publications) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(initial); Objects.requireNonNull(tools); Objects.requireNonNull(rules);
        Objects.requireNonNull(peers); Objects.requireNonNull(settings); Objects.requireNonNull(publications);
        if (initial.revision() != 0 || initial.pending().isPresent() || !initial.appointments().isEmpty() || initial.lastSettled().isPresent()
                || initial.lastOperationSequence() != 0 || initial.acceptedOfferSequence() != 0
                || peers.residents().keySet().stream().anyMatch(id -> !id.world().equals(initial.owner().world()))
                || peers.equipment().keySet().stream().anyMatch(id -> !id.world().equals(initial.owner().world())))
            throw new IllegalArgumentException("security owner requires its exact fresh bootstrap and local peers");
        return Behaviors.supervise(Behaviors.<Command>setup(context ->
                new PersistentSettlementSecurity(context, incarnation, initial, tools, rules, peers, settings, publications)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
    }
    private PersistentSettlementSecurity(ActorContext<Command> context, UUID incarnation, GuardRecruitmentState initial, ToolCatalog tools,
            GuardRecruitmentRules rules, Peers peers, PeerSettings settings, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.SECURITY),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.initial = initial; this.tools = tools; this.rules = rules; this.peers = peers; this.settings = settings; this.publications = publications;
    }
    @Override public GuardRecruitmentState emptyState() { return initial; }
    @Override public CommandHandler<Command, GuardRecruitmentEvent, GuardRecruitmentState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState().onCommand(Consider.class, this::consider)
                .onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state)))
                .onCommand(EquipmentReply.class, this::equipment)
                .onCommand(ResidentReply.class, this::resident)
                .onCommand(PeerUnavailable.class, (state, failure) -> {
                    if (!current(state, failure.lifetime(), failure.expected())) return Effect().none();
                    // The durable business intention remains pending. Pekko supervises
                    // recovery/backoff and retries the same operation, not a new offer.
                    throw new IllegalStateException("guard peer unavailable; retained intent will resume", failure.cause());
                }).build();
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> consider(GuardRecruitmentState state, Consider command) {
        var offer = command.offer();
        if (state.pending().filter(pending -> pending.offer().equals(offer)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        if (state.lastSettled().filter(settled -> settled.offer().equals(offer)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(state.lastSettled().orElseThrow().appointed() ? Status.APPOINTED : Status.REFUSED, state));
        if (!peers.residents().containsKey(offer.residentAuthority()) || !peers.equipment().containsKey(offer.equipmentOwner()) || !rules.admits(state, tools, offer))
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        return Effect().persist(new GuardRecruitmentEvent.Opened(offer)).thenRun(this::publishAndResume)
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private boolean current(GuardRecruitmentState state, UUID responseLifetime, GuardRecruitmentState.Pending expected) {
        return lifetime.equals(responseLifetime) && state.pending().equals(Optional.of(expected));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> equipment(GuardRecruitmentState state, EquipmentReply command) {
        if (!current(state, command.lifetime(), command.expected())) return Effect().none();
        var attempt = command.expected(); var result = command.receipt();
        if (!result.state().owner().equals(attempt.offer().equipmentOwner())) throw new IllegalStateException("equipment peer replied for another canonical owner");
        GuardRecruitmentEvent event;
        if (attempt.phase() == GuardRecruitmentState.Phase.RESERVING) {
            if (result.status() == PersistentExactEquipment.Status.COMPLETED && result.state().reservation().equals(Optional.of(attempt.reserve())))
                event = new GuardRecruitmentEvent.Reserved(attempt.offer().operation());
            else if (result.status() == PersistentExactEquipment.Status.REJECTED) event = new GuardRecruitmentEvent.Rejected(attempt.offer().operation());
            else throw new IllegalStateException("equipment reply does not establish the exact reservation outcome");
        } else if (attempt.phase() == GuardRecruitmentState.Phase.RELEASING) {
            if ((result.status() != PersistentExactEquipment.Status.COMPLETED && result.status() != PersistentExactEquipment.Status.NO_CURRENT_CLAIM)
                    || result.state().reservation().filter(claim -> claim.operation().equals(attempt.reserve().operation())).isPresent())
                throw new IllegalStateException("equipment release lacks its exact absent claim");
            event = new GuardRecruitmentEvent.Released(attempt.offer().operation());
        } else throw new IllegalStateException("equipment result reached a resident acquisition step");
        return Effect().persist(event).thenRun(this::publishAndResume);
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> resident(GuardRecruitmentState state, ResidentReply command) {
        if (!current(state, command.lifetime(), command.expected())) return Effect().none();
        var attempt = command.expected(); var result = command.receipt();
        if (attempt.phase() != GuardRecruitmentState.Phase.ACQUIRING || !result.state().owner().equals(attempt.acquire().target()))
            throw new IllegalStateException("resident result lost its exact target and acquisition step");
        if (result.status() == PersistentResidentAuthority.Status.PENDING) throw new IllegalStateException("vacant guard acquisition unexpectedly remains pending");
        var retained = java.util.stream.Stream.concat(result.state().current().stream(), result.state().continuations().stream())
                .filter(grant -> grant.request().equals(attempt.acquire())).findFirst();
        GuardRecruitmentEvent event;
        if (retained.isPresent()) event = new GuardRecruitmentEvent.Appointed(attempt.offer().operation(), retained.orElseThrow().execution());
        else if (result.status() == PersistentResidentAuthority.Status.REJECTED || result.status() == PersistentResidentAuthority.Status.DEAD
                || result.state().acceptedSequences().getOrDefault(state.owner(), 0L) >= attempt.acquire().operation().sequence())
            event = new GuardRecruitmentEvent.Compensating(attempt.offer().operation());
        else throw new IllegalStateException("resident reply does not establish acquisition or refusal");
        return Effect().persist(event).thenRun(this::publishAndResume);
    }
    private void publishAndResume(GuardRecruitmentState state) {
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("security journal diverged from its canonical revision");
        publications.tell(new Projection(state.revision(), state)); state.pending().ifPresent(this::request);
    }
    private void request(GuardRecruitmentState.Pending attempt) {
        var operationLifetime = lifetime;
        if (attempt.phase() == GuardRecruitmentState.Phase.ACQUIRING) {
            Callable<CompletionStage<PersistentResidentAuthority.Receipt>> send = () -> AskPattern.ask(peers.residents().get(attempt.acquire().target()),
                    reply -> new PersistentResidentAuthority.Change(attempt.acquire(), reply), settings.requestTimeout(), context.getSystem().scheduler());
            context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) ->
                    failure == null ? new ResidentReply(operationLifetime, attempt, receipt) : new PeerUnavailable(operationLifetime, attempt, failure));
        } else {
            ExactEquipmentChange change = attempt.phase() == GuardRecruitmentState.Phase.RESERVING ? attempt.reserve() : attempt.release();
            Callable<CompletionStage<PersistentExactEquipment.Receipt>> send = () -> AskPattern.ask(peers.equipment().get(change.target()),
                    reply -> new PersistentExactEquipment.Change(change, reply), settings.requestTimeout(), context.getSystem().scheduler());
            context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) ->
                    failure == null ? new EquipmentReply(operationLifetime, attempt, receipt) : new PeerUnavailable(operationLifetime, attempt, failure));
        }
    }
    @Override public EventHandler<GuardRecruitmentState, GuardRecruitmentEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<GuardRecruitmentState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<GuardRecruitmentEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(GuardRecruitmentEvent event) { return GuardRecruitmentCodec.event(event); }
            @Override public String manifest(GuardRecruitmentEvent event) { return ""; }
            @Override public EventSeq<GuardRecruitmentEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported security event manifest");
                return EventSeq.single(GuardRecruitmentCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<GuardRecruitmentState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(GuardRecruitmentState state) { return GuardRecruitmentCodec.snapshot(state); }
            @Override public GuardRecruitmentState fromJournal(Object bytes) {
                if (!(bytes instanceof byte[] data)) throw new IllegalArgumentException("unsupported security snapshot representation");
                var state = GuardRecruitmentCodec.snapshot(data);
                if (!state.owner().equals(initial.owner()) || !state.policy().equals(initial.policy())) throw new IllegalArgumentException("security snapshot has a foreign owner/policy");
                return state;
            }
        };
    }
}
