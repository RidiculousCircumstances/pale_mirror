package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.SettlementActivityCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;
import org.apache.pekko.pattern.Patterns;

/** Household owner. Peer continuations retain exact requests; waiting never occupies a worker. */
public final class PersistentSettlementActivity extends EventSourcedBehavior<PersistentSettlementActivity.Command, SettlementActivityState.Changed, SettlementActivityState> {
    public sealed interface Command permits OwnerStop, Review, Read, AuthorityChanged, StockChanged, AuthorityDelivered, StockDelivered, CheckpointDelivered { }
    public record Review(SettlementMealReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection projection) implements Command { }
    public record StockChanged(ResourceStockState state) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    private record StockDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable failure) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    public record Receipt(boolean accepted, SettlementActivityState state) { }
    public record Projection(long sequence, SettlementActivityState state) { }
    private final UUID lifetime = UUID.randomUUID();
    private final ActorContext<Command> context;
    private final SettlementActivityState initial;
    private final FrontierRuleset.ResidentLife life;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents;
    private final ActorRef<PersistentResourceStock.Command> stock;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, ResidentAuthorityState> authority = new HashMap<>();
    private ResourceStockState resources;
    private final Set<Object> delivering = new HashSet<>(), delivered = new HashSet<>();
    public static Behavior<Command> create(UUID incarnation, SettlementActivityState initial, FrontierRuleset.ResidentLife life,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        if (!initial.people().keySet().equals(residents.keySet()) || initial.revision() != 0) throw new IllegalArgumentException("household genesis differs from resident directory");
        return Behaviors.setup(context -> new PersistentSettlementActivity(context, incarnation, initial, life, residents, stock, publications));
    }
    private PersistentSettlementActivity(ActorContext<Command> context, UUID incarnation, SettlementActivityState initial, FrontierRuleset.ResidentLife life,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.HOUSEHOLD), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.life = life; this.residents = Map.copyOf(residents); this.stock = stock; this.publications = publications;
    }
    @Override public SettlementActivityState emptyState() { return initial; }
    @Override public CommandHandler<Command, SettlementActivityState.Changed, SettlementActivityState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Review.class, (state, command) -> {
                    var input = command.input();
                    var current = authority.get(input.authority().owner().subject());
                    var person = state.people().get(input.authority().owner().subject());
                    boolean interacting = state.stock().filter(value -> value.resident().equals(input.authority().owner().subject())).isPresent()
                            || person != null && person.meal().filter(value -> value.stage() == SettlementActivityState.Stage.ACTIVE
                                && (value.activity().phase() == ResidentMeal.Phase.TAKE || value.activity().phase() == ResidentMeal.Phase.CONSUME)).isPresent();
                    if (current != null && !current.equals(input.authority()) || interacting && resources != null && !sameClient(state.owner(), resources, input.resources()))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var changed = SettlementMealReview.review(state, input, life);
                    if (changed.isEmpty()) return Effect().reply(command.reply(), new Receipt(true, state));
                    return Effect().persist(changed.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var next = command.projection().state(); var actor = next.owner().subject();
                    if (!residents.containsKey(actor) || !next.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign household authority publication");
                    authority.put(actor, next); resume(state); return Effect().none();
                })
                .onCommand(StockChanged.class, (state, command) -> {
                    if (!command.state().owner().world().equals(state.owner().world()) || !command.state().owner().subject().equals(state.owner().subject()))
                        throw new IllegalArgumentException("foreign household stock publication");
                    if (resources == null || command.state().revision() >= resources.revision()) resources = command.state();
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    finish(command.request(), command.failure());
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED) {
                        var actor = command.request().target().subject(); var person = state.people().get(actor);
                        if (person != null && person.meal().filter(value -> value.stage() == SettlementActivityState.Stage.ADMITTING && value.admission().equals(command.request())).isPresent())
                            return Effect().persist(new SettlementActivityState.Changed(state.revision(), actor, person.withMeal(Optional.empty()), state.stock())).thenRun(this::publishAndResume);
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(StockDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    finish(command.request(), command.failure());
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED) {
                        var use = state.stock().filter(value -> value.request().equals(command.request())).orElse(null);
                        if (use == null) return Effect().none();
                        var current = command.receipt().state();
                        if ((command.request() instanceof ResourceStockChange.Prepared || command.request() instanceof ResourceStockColdChange) && current.access().get(state.owner()) != null
                                && current.access().get(state.owner()).equals(use.access()) && !current.pending().containsKey(state.owner())) {
                            var release = new ResourceStockChange.Release(current.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                                    use.access().operation().sequence() + 1), use.access());
                            var person = state.people().get(use.resident());
                            var resident = authority.get(use.resident());
                            if ((command.request() instanceof ResourceStockChange.Transfer || command.request() instanceof ResourceStockColdChange.Transfer) && person.meal().isPresent() && resident != null) {
                                var meal = person.meal().orElseThrow();
                                if (resident.permitsActuation(meal.activity().executionId())) person = person.withMeal(Optional.of(meal.releasing(
                                        new ResidentAuthorityChange.Release(resident.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE,
                                                resident.acceptedSequences().getOrDefault(state.owner(), 0L) + 1), meal.activity().executionId().generation(), meal.activity().executionId()), meal.phaseAt())));
                            }
                            return Effect().persist(new SettlementActivityState.Changed(state.revision(), use.resident(), person,
                                    Optional.of(new SettlementActivityState.StockUse(use.resident(), release)))).thenRun(this::publishAndResume);
                        }
                        throw new IllegalStateException("household stock continuation refused outside a reconsiderable preimage: " + command.request().operation());
                    }
                    return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); finish(command.request(), command.failure()); return Effect().none(); })
                .build();
    }
    private static boolean sameClient(CanonicalOwnerId client, ResourceStockState left, ResourceStockState right) {
        return Objects.equals(left.access().get(client), right.access().get(client))
                && Objects.equals(left.accessSequences().get(client), right.accessSequences().get(client))
                && Objects.equals(left.pending().get(client), right.pending().get(client))
                && Objects.equals(left.closed().get(client), right.closed().get(client))
                && Objects.equals(left.unattempted().get(client), right.unattempted().get(client))
                && Objects.equals(left.cold().get(client), right.cold().get(client))
                && java.util.stream.Stream.of(OwnerOperationId.Kind.RESOURCE_TRANSFER, OwnerOperationId.Kind.RESOURCE_CONSUME)
                    .allMatch(kind -> Objects.equals(left.operationSequences().get(new ResourceStockState.Requester(client, kind)), right.operationSequences().get(new ResourceStockState.Requester(client, kind))));
    }
    private void finish(Object request, Throwable failure) {
        delivering.remove(request);
        if (failure != null) throw new IllegalStateException("household peer unavailable; retained continuation will resume", failure);
        delivered.add(request);
    }
    private void publishAndResume(SettlementActivityState state) {
        publications.tell(new Projection(state.revision(), state)); resume(state);
    }
    private void resume(SettlementActivityState state) {
        var retained = new HashSet<Object>();
        state.stock().ifPresent(value -> {
            var request = value.request(); retained.add(request);
            if (!delivering.contains(request) && !delivered.contains(request)) {
                delivering.add(request);
                context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stock,
                        reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), 2, Duration.ofMillis(50), context.getSystem()),
                        (receipt, error) -> new StockDelivered(lifetime, request, receipt, error));
            }
        });
        state.people().forEach((actor, person) -> {
            person.meal().ifPresent(meal -> {
                ResidentAuthorityChange request = meal.stage() == SettlementActivityState.Stage.ADMITTING ? meal.admission()
                        : meal.stage() == SettlementActivityState.Stage.RELEASING && state.stock().filter(value -> value.resident().equals(actor)).isEmpty() ? meal.release().orElseThrow() : null;
                if (request != null) {
                    retained.add(request);
                    if (!delivering.contains(request) && !delivered.contains(request)) {
                        delivering.add(request);
                        context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(actor),
                                reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), 2, Duration.ofMillis(50), context.getSystem()),
                                (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error));
                    }
                }
            });
            var current = authority.get(actor);
            if (current == null || current.pending().isEmpty() || state.stock().filter(value -> value.resident().equals(actor)).isPresent()) return;
            var pending = current.pending().orElseThrow();
            var predecessor = current.current().filter(value -> value.controller().equals(state.owner()));
            var parties = new ArrayList<ResidentAuthorityChange.Party>();
            if (predecessor.isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
            if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME
                    && current.continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && acquire.continuation().equals(Optional.of(value.execution()))))
                parties.add(ResidentAuthorityChange.Party.RESUMING_ACTIVITY);
            for (var party : parties) {
                var acknowledgement = new ResidentAuthorityChange.Checkpoint(pending.change(), party, state.owner()); retained.add(acknowledgement);
                if (!delivering.contains(acknowledgement) && !delivered.contains(acknowledgement)) {
                    delivering.add(acknowledgement);
                    context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(actor),
                            reply -> new PersistentResidentAuthority.Checkpoint(acknowledgement, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), 2, Duration.ofMillis(50), context.getSystem()),
                            (receipt, error) -> new CheckpointDelivered(lifetime, acknowledgement, receipt, error));
                }
            }
        });
        delivered.retainAll(retained);
    }
    @Override public EventHandler<SettlementActivityState, SettlementActivityState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<SettlementActivityState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<SettlementActivityState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(SettlementActivityState.Changed event) { return SettlementActivityCodec.event(event); }
            public String manifest(SettlementActivityState.Changed event) { return ""; }
            public EventSeq<SettlementActivityState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(SettlementActivityCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<SettlementActivityState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(SettlementActivityState state) { return SettlementActivityCodec.snapshot(state); }
            public SettlementActivityState fromJournal(Object bytes) { return SettlementActivityCodec.snapshot((byte[]) bytes); }
        };
    }
}
