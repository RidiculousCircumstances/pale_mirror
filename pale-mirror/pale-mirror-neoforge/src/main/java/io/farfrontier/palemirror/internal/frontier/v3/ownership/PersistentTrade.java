package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.TradeOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Settlement-owned commercial decisions and one pedestrian collection. Peer
 * obligations retain their exact identity while no worker thread is occupied. */
public final class PersistentTrade extends EventSourcedBehavior<PersistentTrade.Command, TradeOwnerState.Changed, TradeOwnerState> {
    public sealed interface Command permits OwnerStop, Review, ReviewGroup, Quote, Sale, Read, Peers, AuthorityChanged, AuthorityDelivered, ResourceDelivered, MoneyDelivered, SaleDelivered, CheckpointDelivered, Retry { }
    public record Review(long revision, TradeReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record ReviewGroup(long revision, GroupTradeReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record Quote(long revision, GoodsParticipant participant, List<GoodsParticipantPolicy.Intent> intents, long expires, Optional<TradeExchangeIntent> exchange, ActorRef<Receipt> reply) implements Command {
        public Quote(long revision, GoodsParticipant participant, List<GoodsParticipantPolicy.Intent> intents, long expires, ActorRef<Receipt> reply) {
            this(revision, participant, intents, expires, Optional.empty(), reply);
        }
        public Quote { intents = List.copyOf(intents); Objects.requireNonNull(exchange); }
    }
    public record Sale(TradeSaleChange request, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Peers(Map<CanonicalOwnerId, ActorRef<Command>> sellers) implements Command { public Peers { sellers = Map.copyOf(sellers); } }
    public record AuthorityChanged(PersistentResidentAuthority.Projection publication) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable error) implements Command { }
    private record ResourceDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable error) implements Command { }
    private record MoneyDelivered(UUID lifetime, FinanceChange request, PersistentFinance.Receipt receipt, Throwable error) implements Command { }
    private record SaleDelivered(UUID lifetime, TradeSaleChange request, Receipt receipt, Throwable error) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, TradeOwnerState state) { }
    public record Projection(long sequence, TradeOwnerState state, Optional<ResourceStockChange> refusedResource, Optional<FinanceChange> refusedMoney, Optional<TradeSaleChange> refusedSale) { }
    private final ActorContext<Command> context;
    private final UUID lifetime = UUID.randomUUID();
    private final UUID incarnation;
    private final TradeOwnerState initial;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents;
    private final Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> resources;
    private final ActorRef<PersistentFinance.Command> finance;
    private Map<CanonicalOwnerId, ActorRef<Command>> peers = Map.of();
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private Optional<ResourceStockChange> refusedResource = Optional.empty();
    private Optional<FinanceChange> refusedMoney = Optional.empty();
    private Optional<TradeSaleChange> refusedSale = Optional.empty();
    public static Behavior<Command> create(UUID incarnation, TradeOwnerState initial,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> resources,
            ActorRef<PersistentFinance.Command> finance, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentTrade(context, incarnation, initial, residents, resources, finance, publications));
    }
    private PersistentTrade(ActorContext<Command> context, UUID incarnation, TradeOwnerState initial,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> resources,
            ActorRef<PersistentFinance.Command> finance, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.TRADE), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.residents = Map.copyOf(residents); this.resources = Map.copyOf(resources); this.finance = finance; this.publications = publications;
        this.incarnation = incarnation;
        if (!residents.keySet().equals(initial.residents())) throw new IllegalArgumentException("trade peers differ from declared roster");
    }
    @Override public TradeOwnerState emptyState() { return initial; }
    private Effect<TradeOwnerState.Changed, TradeOwnerState> persist(TradeOwnerState before, TradeOwnerState next, ActorRef<Receipt> reply) {
        var change = new TradeOwnerState.Changed(before.revision(), next); change.apply(before);
        return Effect().persist(change).thenRun(value -> {
            publishAndResume(value);
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3Observatory.trade(incarnation, before, value);
        }).thenReply(reply, value -> new Receipt(true, value));
    }
    @Override public CommandHandler<Command, TradeOwnerState.Changed, TradeOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Peers.class, (state, command) -> {
                    var expected = state.participant().known().stream().map(value -> new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.TRADE, value.settlementId())).collect(java.util.stream.Collectors.toSet());
                    if (!command.sellers().keySet().equals(expected) || !peers.isEmpty() && !peers.equals(command.sellers())) throw new IllegalArgumentException("trade peers changed their declared knowledge");
                    peers = command.sellers(); resume(state); return Effect().none();
                })
                .onCommand(Quote.class, (state, command) -> command.revision() != state.revision() ? Effect().reply(command.reply(), new Receipt(false, state))
                        : persist(state, state.quoted(command.participant(), command.intents(), command.expires(), command.exchange()), command.reply()))
                .onCommand(Sale.class, (state, command) -> {
                    if (state.accepted(command.request())) return Effect().reply(command.reply(), new Receipt(true, state));
                    TradeOwnerState next; try { next = state.sale(command.request()); } catch (IllegalArgumentException declined) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return persist(state, next, command.reply());
                })
                .onCommand(Review.class, (state, command) -> {
                    if (command.revision() != state.revision()) return Effect().reply(command.reply(), new Receipt(false, state));
                    var decision = TradeReview.review(state, command.input());
                    if (decision.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return persist(state, decision.orElseThrow().next(), command.reply());
                })
                .onCommand(ReviewGroup.class, (state, command) -> {
                    if (command.revision() != state.revision()) return Effect().reply(command.reply(), new Receipt(false, state));
                    var decision = GroupTradeReview.review(state, command.input());
                    if (decision.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return persist(state, decision.orElseThrow().next(), command.reply());
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var value = command.publication(); var actor = value.state().owner().subject(); var old = authorities.get(actor);
                    if (!residents.containsKey(actor) || !value.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign trade authority");
                    if (old == null || old.sequence() < value.sequence()) authorities.put(actor, value);
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); } sent.add(command.request());
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED && command.request() instanceof ResidentAuthorityChange.Acquire admission
                            && state.job().filter(job -> job.phase() == TradeJob.Phase.ADMITTING && job.admission().equals(admission)).isPresent()
                            && command.receipt().state().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(admission.activity().owner())).isEmpty()
                            && command.receipt().state().continuations().stream().noneMatch(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(admission.activity().owner())))
                        return Effect().persist(new TradeOwnerState.Changed(state.revision(), state.working(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()))).thenRun(this::publishAndResume);
                    resume(state); return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) retry(); else sent.add(command.request()); resume(state); return Effect().none();
                })
                .onCommand(ResourceDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); } sent.add(command.request());
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED) { refusedResource = Optional.of(command.request()); publishAndResume(state); } else resume(state);
                    return Effect().none();
                })
                .onCommand(MoneyDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); } sent.add(command.request());
                    if (!command.receipt().accepted()) { refusedMoney = Optional.of(command.request()); publishAndResume(state); } else resume(state); return Effect().none();
                })
                .onCommand(SaleDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); } sent.add(command.request());
                    if (!command.receipt().accepted()) { refusedSale = Optional.of(command.request()); publishAndResume(state); } else resume(state); return Effect().none();
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void retry() { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); }
    private void publishAndResume(TradeOwnerState state) { publications.tell(new Projection(state.revision(), state, refusedResource, refusedMoney, refusedSale)); resume(state); }
    private void resume(TradeOwnerState state) {
        var retained = new HashSet<Object>(); var job = state.job().orElse(null);
        if (job != null) {
            var authority = authorities.get(job.actor());
            boolean handoff = job.phase() == TradeJob.Phase.EXPORTING || job.phase() == TradeJob.Phase.IMPORTING || job.phase() == TradeJob.Phase.ACKNOWLEDGING;
            ResidentAuthorityChange resuming = authority == null || handoff || state.resource().isPresent() || job.cancelled() || job.release().isPresent() ? null
                    : authority.state().resumption(state.owner(), job.admission().successor()).orElse(null);
            ResidentAuthorityChange request = resuming != null ? resuming : job.phase() == TradeJob.Phase.ADMITTING ? job.admission() : job.release().orElse(null);
            if (request != null) { retained.add(request); if (start(request)) context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(job.actor()),
                    reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error)); }
            var pending = authority == null ? null : authority.state().pending().orElse(null);
            if (pending != null && state.resource().isEmpty() && !handoff) {
                var current = authority.state(); var parties = new ArrayList<ResidentAuthorityChange.Party>();
                if (current.current().filter(value -> value.controller().equals(state.owner())).isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
                if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME && job.admission().equals(acquire)
                        && current.continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && acquire.continuation().equals(Optional.of(value.execution())))) parties.add(ResidentAuthorityChange.Party.RESUMING_ACTIVITY);
                for (var party : parties) {
                    var checkpoint = new ResidentAuthorityChange.Checkpoint(pending.change(), party, state.owner()); retained.add(checkpoint);
                    if (start(checkpoint)) context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(job.actor()),
                            reply -> new PersistentResidentAuthority.Checkpoint(checkpoint, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new CheckpointDelivered(lifetime, checkpoint, error));
                }
            }
        }
        state.resource().ifPresent(request -> { retained.add(request); var peer = resources.get(request.target()); if (peer == null) throw new IllegalArgumentException("undeclared trade stock target");
            if (start(request)) context.pipeToSelf(AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(peer, reply -> new PersistentResourceStock.Change(request, reply),
                    Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new ResourceDelivered(lifetime, request, receipt, error)); });
        state.money().ifPresent(request -> { retained.add(request); if (start(request)) context.pipeToSelf(AskPattern.<PersistentFinance.Command, PersistentFinance.Receipt>ask(finance,
                reply -> new PersistentFinance.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new MoneyDelivered(lifetime, request, receipt, error)); });
        state.counterparty().ifPresent(request -> { retained.add(request); var peer = peers.get(request.agreement().seller());
            if (peer != null && start(request)) context.pipeToSelf(AskPattern.<Command, Receipt>ask(peer, reply -> new Sale(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                    (receipt, error) -> new SaleDelivered(lifetime, request, receipt, error)); });
        sent.retainAll(retained);
        if (refusedResource.filter(retained::contains).isEmpty()) refusedResource = Optional.empty();
        if (refusedMoney.filter(retained::contains).isEmpty()) refusedMoney = Optional.empty(); if (refusedSale.filter(retained::contains).isEmpty()) refusedSale = Optional.empty();
    }
    private boolean start(Object request) { return !sent.contains(request) && sending.add(request); }
    @Override public EventHandler<TradeOwnerState, TradeOwnerState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<TradeOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(32); }
    @Override public EventAdapter<TradeOwnerState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(TradeOwnerState.Changed value) { return TradeOwnerCodec.event(value); }
            public String manifest(TradeOwnerState.Changed value) { return ""; }
            public EventSeq<TradeOwnerState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(TradeOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<TradeOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(TradeOwnerState state) { return TradeOwnerCodec.snapshot(state); }
            public TradeOwnerState fromJournal(Object bytes) { return TradeOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
