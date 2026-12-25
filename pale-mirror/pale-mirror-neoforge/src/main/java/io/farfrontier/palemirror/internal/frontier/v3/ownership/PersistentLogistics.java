package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.LogisticsOwnerCodec;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Independent courier owner. Peer requests sleep as retained continuations;
 * shared stock/exact owners remain the sole inventory authorities. */
public final class PersistentLogistics extends EventSourcedBehavior<PersistentLogistics.Command, LogisticsOwnerState.Changed, LogisticsOwnerState> {
    public sealed interface Command permits OwnerStop, Review, Read, AuthorityChanged, StockChanged, AuthorityDelivered, StockDelivered, CheckpointDelivered, Retry { }
    public record Review(long revision, LogisticsReview.Input input, ActorRef<ReviewReceipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection publication) implements Command { }
    public record StockChanged(ResourceStockState publication) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable error) implements Command { }
    private record StockDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable error) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, LogisticsOwnerState state) { }
    public record ReviewReceipt(OwnerReviewOutcome<LogisticsOwnerState.Changed, LogisticsReview.Dependency> outcome, LogisticsOwnerState state) {
        public boolean accepted() { return outcome.change().isPresent(); }
    }
    public record Projection(long sequence, LogisticsOwnerState state, Optional<ResourceStockChange> refusedStock, Set<ExactEquipmentChange> refusedEquipment) {
        public Projection { refusedEquipment = Set.copyOf(refusedEquipment); }
    }
    private final ActorContext<Command> context;
    private final UUID lifetime = UUID.randomUUID();
    private final LogisticsOwnerState initial;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers;
    private final ActorRef<PersistentResourceStock.Command> stockPeer;
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private final Set<ExactEquipmentChange> refusedEquipment = new HashSet<>();
    private Optional<ResourceStockChange> refusedStock = Optional.empty();
    private final ActivityTrace.Scope traceScope;
    public static Behavior<Command> create(UUID incarnation, LogisticsOwnerState initial,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers, ActorRef<PersistentResourceStock.Command> stock,
            ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentLogistics(context, incarnation, initial, peers, stock, publications));
    }
    private PersistentLogistics(ActorContext<Command> context, UUID incarnation, LogisticsOwnerState initial,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers, ActorRef<PersistentResourceStock.Command> stock,
            ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.LOGISTICS), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        traceScope = new ActivityTrace.Scope(incarnation, initial.owner().world(), initial.owner().subject());
        this.context = context; this.initial = initial; this.peers = Map.copyOf(peers); stockPeer = stock; this.publications = publications;
        if (!peers.keySet().equals(initial.residents())) throw new IllegalArgumentException("logistics peers differ from declared roster");
    }
    @Override public LogisticsOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, LogisticsOwnerState.Changed, LogisticsOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Review.class, (state, command) -> {
                    if (command.revision() != state.revision()) return Effect().reply(command.reply(), new ReviewReceipt(OwnerReviewOutcome.superseded("OWNER_REVISION_CHANGED"), state));
                    var decision = LogisticsReview.review(state, command.input());
                    if (decision.change().isEmpty()) { resume(state); return Effect().reply(command.reply(), new ReviewReceipt(decision, state)); }
                    decision.change().orElseThrow().apply(state);
                    return Effect().persist(decision.change().orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new ReviewReceipt(decision, next));
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var value = command.publication(); var actor = value.state().owner().subject(); var old = authorities.get(actor);
                    if (!peers.containsKey(actor) || !value.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign courier authority");
                    if (old == null || old.sequence() < value.sequence()) authorities.put(actor, value);
                    var adoption = LogisticsReview.adoptResumption(state, authorities.get(actor).state());
                    if (adoption.isPresent()) return Effect().persist(adoption.orElseThrow()).thenRun(this::publishAndResume);
                    resume(state); return Effect().none();
                })
                .onCommand(StockChanged.class, (state, command) -> { resume(state); return Effect().none(); })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); }
                    sent.add(command.request());
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED && command.request() instanceof ResidentAuthorityChange.Acquire admission) {
                        var job = state.jobs().get(admission.target().subject());
                        if (job != null && job.phase() == LogisticsJob.Phase.ADMITTING && job.admission().equals(admission)
                                && command.receipt().state().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(job.id())).isEmpty()
                                && command.receipt().state().continuations().stream().noneMatch(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(job.id())))
                            return Effect().persist(new LogisticsOwnerState.Changed(state.revision(), state.removed(job.actor()))).thenRun(this::publishAndResume);
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) retry(); else sent.add(command.request()); resume(state); return Effect().none();
                })
                .onCommand(StockDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); }
                    sent.add(command.request());
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED) {
                        if (command.request() instanceof ResourceStockChange.Release) throw new IllegalStateException("retained courier access release refused");
                        if (!refusedStock.equals(Optional.of(command.request())))
                            ActivityTraceOwners.stockRefused(traceScope, command.request(), command.receipt().state().revision(), command.receipt().reason());
                        refusedStock = Optional.of(command.request()); publishAndResume(state);
                    } else resume(state);
                    return Effect().none();
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void retry() { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); }
    private void publishAndResume(LogisticsOwnerState state) { publications.tell(new Projection(state.revision(), state, refusedStock, refusedEquipment)); resume(state); }
    private void resume(LogisticsOwnerState state) {
        var retained = new HashSet<Object>();
        for (var job : state.jobs().values()) {
            var authority = authorities.get(job.actor());
            boolean stockIdle = state.stock().filter(use -> LogisticsOwnerState.access(use).activity().execution().actorId().equals(job.actor())).isEmpty();
            boolean exactIdle = !(job.cargo() instanceof LogisticsJob.Equipment item) || item.pending().isEmpty();
            ResidentAuthorityChange resuming = authority == null || !stockIdle || !exactIdle ? null : authority.state().resumption(state.owner(), job.admission().successor()).orElse(null);
            ResidentAuthorityChange request = resuming != null ? resuming : job.phase() == LogisticsJob.Phase.ADMITTING ? job.admission() : job.release().orElse(null);
            if (request != null) {
                retained.add(request);
                if (start(request)) context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.get(job.actor()),
                        reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                        (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error));
            }
            var pending = authority == null ? null : authority.state().pending().orElse(null);
            if (pending != null && stockIdle && exactIdle) {
                var current = authority.state(); var parties = new ArrayList<ResidentAuthorityChange.Party>();
                if (current.current().filter(value -> value.controller().equals(state.owner())).isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
                if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME && job.admission().equals(acquire)
                        && current.continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && acquire.continuation().equals(Optional.of(value.execution()))))
                    parties.add(ResidentAuthorityChange.Party.RESUMING_ACTIVITY);
                for (var party : parties) {
                    var checkpoint = new ResidentAuthorityChange.Checkpoint(pending.change(), party, state.owner()); retained.add(checkpoint);
                    if (start(checkpoint)) context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.get(job.actor()),
                            reply -> new PersistentResidentAuthority.Checkpoint(checkpoint, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, error) -> new CheckpointDelivered(lifetime, checkpoint, error));
                }
            }
        }
        state.stock().ifPresent(request -> {
            retained.add(request);
            if (start(request)) context.pipeToSelf(AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stockPeer,
                    reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                    (receipt, error) -> new StockDelivered(lifetime, request, receipt, error));
        });
        sent.retainAll(retained); refusedEquipment.retainAll(retained); if (refusedStock.filter(retained::contains).isEmpty()) refusedStock = Optional.empty();
    }
    private boolean start(Object request) { if (sent.contains(request) || !sending.add(request)) return false; return true; }
    @Override public EventHandler<LogisticsOwnerState, LogisticsOwnerState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<LogisticsOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(32); }
    @Override public EventAdapter<LogisticsOwnerState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(LogisticsOwnerState.Changed value) { return LogisticsOwnerCodec.event(value); }
            public String manifest(LogisticsOwnerState.Changed value) { return ""; }
            public EventSeq<LogisticsOwnerState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(LogisticsOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<LogisticsOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(LogisticsOwnerState state) { return LogisticsOwnerCodec.snapshot(state); }
            public LogisticsOwnerState fromJournal(Object bytes) { return LogisticsOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
