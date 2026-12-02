package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.pattern.Patterns;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** One durable economic sponsor. Delivery waits occupy no worker; retries retain the same offer. */
public final class PersistentSettlementEconomy extends EventSourcedBehavior<PersistentSettlementEconomy.Command, SettlementEconomyEvent, SettlementEconomyState> {
    public sealed interface Command permits OwnerStop, Staff, Review, Plan, Allocated, AllocationUnavailable, SecurityChanged, Read, Delivered, Unavailable { }
    public record Plan(SettlementEconomyEvent.ProductionPlanned decision, ActorRef<Receipt> reply) implements Command {
        public Plan { Objects.requireNonNull(decision); Objects.requireNonNull(reply); }
    }
    private record Allocated(UUID lifetime, SettlementProductionPlan plan, PersistentResourceStock.Receipt receipt) implements Command { }
    private record AllocationUnavailable(UUID lifetime, SettlementProductionPlan plan, Throwable failure) implements Command { }
    public record Staff(SettlementEconomyEvent.Staffed decision, ActorRef<Receipt> reply) implements Command {
        public Staff { Objects.requireNonNull(decision); Objects.requireNonNull(reply); }
    }
    public record Review(SettlementEconomyEvent.Reviewed decision, ActorRef<Receipt> reply) implements Command {
        public Review { Objects.requireNonNull(decision); Objects.requireNonNull(reply); }
    }
    public record SecurityChanged(GuardRecruitmentState state) implements Command { public SecurityChanged { Objects.requireNonNull(state); } }
    public record Read(ActorRef<Receipt> reply) implements Command { public Read { Objects.requireNonNull(reply); } }
    private record Delivered(UUID lifetime, GuardRecruitmentOffer expected, PersistentSettlementSecurity.Receipt receipt) implements Command { }
    private record Unavailable(UUID lifetime, GuardRecruitmentOffer expected, Throwable failure) implements Command { }
    public record Receipt(boolean accepted, SettlementEconomyState state) { }
    public record Projection(long sequence, SettlementEconomyState state) { }
    private final ActorContext<Command> context;
    private final SettlementEconomyState initial;
    private final Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> residents;
    private final ActorRef<PersistentSettlementSecurity.Command> security;
    private final ActorRef<PersistentResourceStock.Command> stock;
    private final ActorRef<Projection> publications;
    private final UUID lifetime = UUID.randomUUID();
    private long allocating;
    public static Behavior<Command> create(UUID incarnation, SettlementEconomyState initial, Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> residents,
            ActorRef<PersistentSettlementSecurity.Command> security, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        if (initial.revision() != 0 || initial.offerSequence() != 0 || initial.pending().isPresent() || initial.lastSettled().isPresent())
            throw new IllegalArgumentException("economic owner requires unused genesis");
        return Behaviors.supervise(Behaviors.<Command>setup(context -> new PersistentSettlementEconomy(context, incarnation, initial, residents, security, stock, publications)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
    }
    private PersistentSettlementEconomy(ActorContext<Command> context, UUID incarnation, SettlementEconomyState initial,
            Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> residents, ActorRef<PersistentSettlementSecurity.Command> security, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.ECONOMY),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.residents = Set.copyOf(residents); this.security = Objects.requireNonNull(security); this.stock = Objects.requireNonNull(stock); this.publications = Objects.requireNonNull(publications);
    }
    @Override public SettlementEconomyState emptyState() { return initial; }
    @Override public CommandHandler<Command, SettlementEconomyEvent, SettlementEconomyState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop()).onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Plan.class, (state, command) -> {
                    // The original reply can expire after persistence. Acknowledge only
                    // the identical current plan, without another allocation or event.
                    if (state.production().filter(command.decision().plan()::equals).isPresent())
                        return Effect().reply(command.reply(), new Receipt(true, state));
                    try { command.decision().apply(state); }
                    catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.decision()).thenRun(updated -> { publish(updated); resumeAllocation(updated); })
                            .thenReply(command.reply(), updated -> new Receipt(true, updated));
                }).onCommand(Allocated.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.production().equals(Optional.of(command.plan())) || state.productionAdmitted() >= command.plan().sequence()) return Effect().none();
                    allocating = 0;
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED || !command.receipt().state().allocations().plan().equals(state.production()))
                        throw new IllegalStateException("stock refused the retained economic production decision");
                    return Effect().persist(new SettlementEconomyEvent.ProductionAdmitted(command.plan().sequence())).thenRun(this::publish);
                }).onCommand(AllocationUnavailable.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.production().equals(Optional.of(command.plan()))) return Effect().none();
                    throw new IllegalStateException("stock allocation unavailable; retained decision will resume", command.failure());
                })
                .onCommand(Staff.class, (state, command) -> {
                    SettlementEconomyState next;
                    try { next = command.decision().apply(state); }
                    catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    if (next.permissions().workers().values().stream().anyMatch(workers -> !residents.containsAll(workers)))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    if (next.permissions().equals(state.permissions()) && next.guardTarget() == state.guardTarget())
                        return Effect().reply(command.reply(), new Receipt(true, state));
                    // Publishing new permissions must neither resend nor discard
                    // an in-flight guard offer. Its original continuation owns delivery.
                    return Effect().persist(command.decision()).thenRun(this::publish)
                            .thenReply(command.reply(), updated -> new Receipt(true, updated));
                }).onCommand(Review.class, (state, command) -> {
                    SettlementEconomyState next;
                    try {
                        next = command.decision().apply(state);
                        if (next.permissions().workers().values().stream().anyMatch(workers -> !residents.containsAll(workers)))
                            return Effect().reply(command.reply(), new Receipt(false, state));
                    }
                    catch (IllegalArgumentException refused) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    if (next.permissions().equals(state.permissions()) && next.guardTarget() == state.guardTarget() && next.pending().isEmpty())
                        return Effect().reply(command.reply(), new Receipt(true, state));
                    return Effect().persist(command.decision()).thenRun(updated -> {
                        command.decision().offer().ifPresent(offer -> context.getLog().info("PMV3_ECONOMIC_GUARD_OFFER home={} actor={} operation={} item={} staffing={}",
                                updated.owner().subject(), offer.residentAuthority().subject(), offer.operation().sequence(), offer.item().id(), offer.desiredStaffing()));
                        publishAndResume(updated);
                    }).thenReply(command.reply(), updated -> new Receipt(true, updated));
                }).onCommand(SecurityChanged.class, (state, command) -> settle(state, command.state()))
                .onCommand(Delivered.class, (state, command) -> {
                    if (!current(state, command.lifetime(), command.expected())) return Effect().none();
                    var receipt = command.receipt(); var settled = terminal(state, receipt.state());
                    if (settled.isPresent()) return Effect().persist(settled.orElseThrow()).thenRun(this::publish);
                    if (receipt.status() == PersistentSettlementSecurity.Status.REFUSED)
                        return Effect().persist(new SettlementEconomyEvent.Completed(command.expected(), false)).thenRun(this::publish);
                    if (receipt.state().pending().filter(value -> value.offer().equals(command.expected())).isEmpty())
                        throw new IllegalStateException("employment delivery has neither its exact retained offer nor terminal outcome");
                    return Effect().none(); // The child's publication wakes completion; no polling or new operation.
                }).onCommand(Unavailable.class, (state, command) -> {
                    if (!current(state, command.lifetime(), command.expected())) return Effect().none();
                    throw new IllegalStateException("economic offer delivery unavailable; exact persisted offer will resume", command.failure());
                }).build();
    }
    private boolean current(SettlementEconomyState state, UUID responseLifetime, GuardRecruitmentOffer offer) {
        return lifetime.equals(responseLifetime) && state.pending().equals(Optional.of(offer));
    }
    private Optional<SettlementEconomyEvent.Completed> terminal(SettlementEconomyState state, GuardRecruitmentState home) {
        var expected = new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, state.owner().subject());
        if (!home.owner().equals(expected)) throw new IllegalArgumentException("economic delivery received a foreign security owner");
        return state.pending().flatMap(offer -> home.lastSettled().filter(done -> done.offer().equals(offer))
                .map(done -> new SettlementEconomyEvent.Completed(offer, done.appointed())));
    }
    private Effect<SettlementEconomyEvent, SettlementEconomyState> settle(SettlementEconomyState state, GuardRecruitmentState home) {
        return terminal(state, home).map(event -> Effect().persist(event).thenRun(this::publish)).orElseGet(() -> Effect().none());
    }
    private void publish(SettlementEconomyState state) {
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("economic journal revision diverged");
        publications.tell(new Projection(state.revision(), state));
    }
    private void publishAndResume(SettlementEconomyState state) {
        resumeAllocation(state);
        publish(state); state.pending().ifPresent(offer -> {
            var responseLifetime = lifetime;
            context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.Receipt>ask(security,
                    reply -> new PersistentSettlementSecurity.Consider(offer, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                    2, Duration.ofMillis(50), context.getSystem()), (receipt, failure) -> failure == null
                    ? new Delivered(responseLifetime, offer, receipt) : new Unavailable(responseLifetime, offer, failure));
        });
    }
    private void resumeAllocation(SettlementEconomyState state) {
        state.production().filter(plan -> plan.sequence() > state.productionAdmitted() && allocating != plan.sequence()).ifPresent(plan -> {
            allocating = plan.sequence();
            var target = new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, state.owner().subject());
            var change = new ResourceAllocationChanged(target, new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan);
            context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stock,
                    reply -> new PersistentResourceStock.Change(change, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                    2, Duration.ofMillis(50), context.getSystem()), (receipt, failure) -> failure == null
                    ? new Allocated(lifetime, plan, receipt) : new AllocationUnavailable(lifetime, plan, failure));
        });
    }
    @Override public EventHandler<SettlementEconomyState, SettlementEconomyEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<SettlementEconomyState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2).withDeleteEventsOnSnapshot(); }
    @Override public EventAdapter<SettlementEconomyEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(SettlementEconomyEvent event) { return SettlementEconomyCodec.event(event); }
            public String manifest(SettlementEconomyEvent event) { return ""; }
            public EventSeq<SettlementEconomyEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unknown economy event manifest");
                return EventSeq.single(SettlementEconomyCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<SettlementEconomyState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(SettlementEconomyState state) { return SettlementEconomyCodec.snapshot(state); }
            public SettlementEconomyState fromJournal(Object bytes) {
                if (!(bytes instanceof byte[] data)) throw new IllegalArgumentException("invalid economic snapshot representation");
                var state = SettlementEconomyCodec.snapshot(data);
                if (!state.owner().equals(initial.owner())
                        || state.permissions().workers().values().stream().anyMatch(workers -> !residents.containsAll(workers))) throw new IllegalArgumentException("foreign economic snapshot"); return state;
            }
        };
    }
}
