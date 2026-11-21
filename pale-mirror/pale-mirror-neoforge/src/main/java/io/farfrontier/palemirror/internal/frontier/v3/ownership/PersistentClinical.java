package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalRules;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ClinicalOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Independent clinical continuation. The checkpoint backend, body and stock owners remain shared. */
public final class PersistentClinical extends EventSourcedBehavior<PersistentClinical.Command, ClinicalOwnerState.Changed, ClinicalOwnerState> {
    public sealed interface Command permits OwnerStop, Review, Read, AuthorityChanged, StockChanged, AuthorityDelivered, StockDelivered, CheckpointDelivered, Retry { }
    public record Review(long revision, ClinicalWorkReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection publication) implements Command { }
    public record StockChanged(ResourceStockState publication) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable error) implements Command { }
    private record StockDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable error) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, PersistentResidentAuthority.Receipt receipt, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, ClinicalOwnerState state) { }
    public record Projection(long sequence, ClinicalOwnerState state, Optional<ResourceStockChange> refusedStock) {
        public Projection(long sequence, ClinicalOwnerState state) { this(sequence, state, Optional.empty()); }
    }
    private final ActorContext<Command> context;
    private final UUID lifetime = UUID.randomUUID();
    private final ClinicalOwnerState initial;
    private final ClinicalRules rules;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers;
    private final ActorRef<PersistentResourceStock.Command> stockPeer;
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private final Set<ResidentAuthorityChange> rejected = new HashSet<>();
    private ResourceStockState stock;
    private Optional<ResourceStockChange> refusedStock = Optional.empty();
    public static Behavior<Command> create(UUID incarnation, ClinicalOwnerState initial, ClinicalRules rules,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers, ActorRef<PersistentResourceStock.Command> stock,
            ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentClinical(context, incarnation, initial, rules, peers, stock, publications));
    }
    private PersistentClinical(ActorContext<Command> context, UUID incarnation, ClinicalOwnerState initial, ClinicalRules rules,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.CLINICAL), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.rules = rules; this.peers = Map.copyOf(peers); this.stockPeer = stock; this.publications = publications;
        if (!peers.keySet().equals(initial.residents())) throw new IllegalArgumentException("clinical peers differ from declared roster");
    }
    @Override public ClinicalOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, ClinicalOwnerState.Changed, ClinicalOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Review.class, (state, command) -> {
                    if (command.revision() != state.revision()) return Effect().reply(command.reply(), new Receipt(false, state));
                    var source = command.input();
                    var input = new ClinicalWorkReview.Input(source.people(), source.stock(), source.economy(), source.offer(), source.stockAction(), source.stockUnavailable(), rejected, source.tick());
                    var decision = ClinicalWorkReview.review(state, rules, input);
                    if (decision.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    decision.orElseThrow().apply(state);
                    return Effect().persist(decision.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var value = command.publication(); var actor = value.state().owner().subject(); var old = authorities.get(actor);
                    if (!peers.containsKey(actor) || !value.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign clinical authority publication");
                    if (old == null || old.sequence() < value.sequence()) authorities.put(actor, value);
                    resume(state); return Effect().none();
                })
                .onCommand(StockChanged.class, (state, command) -> {
                    var value = command.publication();
                    if (!value.owner().subject().equals(state.owner().subject()) || !value.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign medical stock publication");
                    if (stock == null || stock.revision() < value.revision()) stock = value;
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) retry();
                    else if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED) { rejected.add(command.request()); publications.tell(new Projection(state.revision(), state)); }
                    else sent.add(command.request());
                    resume(state); return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) retry(); else sent.add(command.request());
                    resume(state); return Effect().none();
                })
                .onCommand(StockDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); }
                    if (command.receipt().status() != PersistentResourceStock.Status.REFUSED) sent.add(command.request());
                    else {
                        var session = state.session().orElse(null);
                        if (session != null && session.stock().filter(value -> value.request().equals(command.request())).isPresent()) {
                            var access = session.stock().orElseThrow().access();
                            var use = command.receipt().state().accepted(access) ? Optional.of(new ClinicalOwnerState.Stock(new ResourceStockChange.Release(access.target(),
                                    new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access))) : Optional.<ClinicalOwnerState.Stock>empty();
                            if (command.request() instanceof ResourceStockChange.Release) throw new IllegalStateException("retained medical stock release was refused");
                            var next = session.advance(ClinicalOwnerState.Phase.CLEARING, use, session.work().pause(session.changedAt()), session.harmRevision(), session.changedAt());
                            refusedStock = Optional.of(command.request());
                            var changed = state.changed(state.wounds(), state.recovery(), Optional.of(next), state.sequence(), state.nextReview(), state.dressings());
                            return Effect().persist(new ClinicalOwnerState.Changed(state.revision(), changed)).thenRun(this::publishAndResume);
                        }
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void retry() { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); }
    private void publishAndResume(ClinicalOwnerState state) { publications.tell(new Projection(state.revision(), state, refusedStock)); resume(state); }
    private void resume(ClinicalOwnerState state) {
        var retained = new HashSet<Object>(); var session = state.session().orElse(null);
        if (session != null) {
            for (var participant : session.participants().values()) {
                var authority = authorities.get(participant.actor());
                ResidentAuthorityChange resuming = authority == null || session.stock().isPresent() || session.work().running() ? null
                        : authority.state().resumption(state.owner(), participant.admission().successor()).orElse(null);
                ResidentAuthorityChange request = resuming != null ? resuming : session.phase() == ClinicalOwnerState.Phase.ADMITTING ? participant.admission() : participant.release().orElse(null);
                if (request != null) {
                    retained.add(request);
                    if (!sent.contains(request) && !sending.contains(request) && !rejected.contains(request)) {
                        sending.add(request);
                        context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.get(participant.actor()),
                                reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                                (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error));
                    }
                }
                var pending = authority == null ? null : authority.state().pending().orElse(null);
                if (pending != null && session.stock().isEmpty() && !session.work().running()) {
                    var current = authority.state(); var parties = new ArrayList<ResidentAuthorityChange.Party>();
                    if (current.current().filter(value -> value.controller().equals(state.owner())).isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
                    if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME
                    && participant.admission().equals(acquire)
                            && current.continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && acquire.continuation().equals(Optional.of(value.execution()))))
                        parties.add(ResidentAuthorityChange.Party.RESUMING_ACTIVITY);
                    for (var party : parties) {
                        var checkpoint = new ResidentAuthorityChange.Checkpoint(pending.change(), party, state.owner()); retained.add(checkpoint);
                        if (!sent.contains(checkpoint) && !sending.contains(checkpoint)) {
                            sending.add(checkpoint);
                            context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.get(participant.actor()),
                                    reply -> new PersistentResidentAuthority.Checkpoint(checkpoint, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                                    (receipt, error) -> new CheckpointDelivered(lifetime, checkpoint, receipt, error));
                        }
                    }
                }
            }
            session.stock().ifPresent(use -> {
                var request = use.request(); retained.add(request);
                if (!sent.contains(request) && !sending.contains(request)) {
                    sending.add(request);
                    context.pipeToSelf(AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stockPeer,
                            reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, error) -> new StockDelivered(lifetime, request, receipt, error));
                }
            });
        }
        sent.retainAll(retained); rejected.retainAll(retained);
    }
    @Override public EventHandler<ClinicalOwnerState, ClinicalOwnerState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<ClinicalOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(32, 2); }
    @Override public EventAdapter<ClinicalOwnerState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(ClinicalOwnerState.Changed value) { return ClinicalOwnerCodec.event(value); }
            public String manifest(ClinicalOwnerState.Changed value) { return ""; }
            public EventSeq<ClinicalOwnerState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(ClinicalOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<ClinicalOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(ClinicalOwnerState state) { return ClinicalOwnerCodec.snapshot(state); }
            public ClinicalOwnerState fromJournal(Object bytes) { return ClinicalOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
