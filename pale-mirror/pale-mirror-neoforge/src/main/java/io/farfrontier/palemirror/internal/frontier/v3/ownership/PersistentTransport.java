package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.TransportOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Independent transport mission. All waiting is addressed continuation; native
 * bodies, inventory and settlement commerce keep their existing sole owners. */
public final class PersistentTransport extends EventSourcedBehavior<PersistentTransport.Command, TransportOwnerState.Changed, TransportOwnerState> {
    public sealed interface Command permits OwnerStop, Reserve, Admit, Cancel, Review, Acknowledge, AuthorityChanged, Read, AuthorityDelivered, ResourceDelivered, CheckpointDelivered, Retry { }
    public record Reserve(long revision, TransportJob mission, long requestSequence, ActorRef<Receipt> reply) implements Command { }
    public record Cancel(CanonicalOwnerId requester, SubjectId request, ActorRef<Receipt> reply) implements Command { }
    public record Admit(long revision, TransportAdmission request, ActorRef<Receipt> reply) implements Command { }
    public record Review(long revision, TransportReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record Acknowledge(CanonicalOwnerId requester, SubjectId request, ActorRef<Receipt> reply) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection publication) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable error) implements Command { }
    private record ResourceDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable error) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, TransportOwnerState state) { }
    public record Projection(long sequence, TransportOwnerState state, Optional<ResourceStockChange> refused) { }
    private final ActorContext<Command> context;
    private final TransportOwnerState initial;
    private final UUID lifetime = UUID.randomUUID();
    private final UUID incarnation;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> members;
    private final Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> resources;
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private Optional<ResourceStockChange> refused = Optional.empty();
    public static Behavior<Command> create(UUID incarnation, TransportOwnerState initial, Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> members,
            Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> resources, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentTransport(context, incarnation, initial, members, resources, publications));
    }
    private PersistentTransport(ActorContext<Command> context, UUID incarnation, TransportOwnerState initial, Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> members,
            Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> resources, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.TRANSPORT), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.initial = initial; this.members = Map.copyOf(members); this.resources = Map.copyOf(resources); this.publications = publications;
        this.incarnation = incarnation;
        var expected = new HashSet<>(initial.residents()); expected.addAll(initial.assets().keySet());
        if (!members.keySet().equals(expected)) throw new IllegalArgumentException("transport authority peers differ from declared human/asset roster");
    }
    @Override public TransportOwnerState emptyState() { return initial; }
    private Effect<TransportOwnerState.Changed, TransportOwnerState> persist(TransportOwnerState before, TransportOwnerState next, ActorRef<Receipt> reply) {
        var change = new TransportOwnerState.Changed(before.revision(), next); change.apply(before);
        return Effect().persist(change).thenRun(value -> {
            publishAndResume(value);
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3Observatory.transport(incarnation, before, value);
        }).thenReply(reply, value -> new Receipt(true, value));
    }
    @Override public CommandHandler<Command, TransportOwnerState.Changed, TransportOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Reserve.class, (state, command) -> {
                    if (state.requests().getOrDefault(command.mission().requester(), 0L) == command.requestSequence()
                            && state.job().filter(value -> value.matchesRequest(command.mission())).isPresent()) return Effect().reply(command.reply(), new Receipt(true, state));
                    if (state.revision() != command.revision()) return Effect().reply(command.reply(), new Receipt(false, state));
                    TransportOwnerState next; try { next = state.admit(command.mission(), command.requestSequence()); }
                    catch (IllegalArgumentException declined) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return persist(state, next, command.reply());
                })
                .onCommand(Admit.class, (state, command) -> {
                    var job = state.job().filter(value -> value.matchesRequest(command.request().mission())).orElse(null);
                    if (job == null) return Effect().reply(command.reply(), new Receipt(false, state));
                    if (job.phase() != TransportJob.Phase.WAITING_FUNDING) return Effect().reply(command.reply(), new Receipt(job.phase() != TransportJob.Phase.ADMITTING, state));
                    return persist(state, state.approve(command.request()), command.reply());
                })
                .onCommand(Cancel.class, (state, command) -> {
                    var job = state.job().filter(value -> value.requester().equals(command.requester()) && value.requestId().equals(command.request())).orElse(null);
                    if (job == null || job.phase() != TransportJob.Phase.ADMITTING && job.phase() != TransportJob.Phase.WAITING_FUNDING)
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    return persist(state, state.working(job.phase(TransportJob.Phase.CANCELLING), Optional.empty()), command.reply());
                })
                .onCommand(Acknowledge.class, (state, command) -> {
                    if (state.job().filter(value -> value.requester().equals(command.requester()) && value.requestId().equals(command.request())).isEmpty()) return Effect().reply(command.reply(), new Receipt(false, state));
                    return persist(state, state.acknowledged(command.request()), command.reply());
                })
                .onCommand(Review.class, (state, command) -> {
                    if (state.revision() != command.revision() || sending.stream().anyMatch(ResidentAuthorityChange.Acquire.class::isInstance)) return Effect().reply(command.reply(), new Receipt(false, state));
                    var decision = TransportReview.review(state, command.input());
                    if (decision.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return persist(state, decision.orElseThrow().next(), command.reply());
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var value = command.publication(); var actor = value.state().owner().subject(); var old = authorities.get(actor);
                    if (!members.containsKey(actor) || !value.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign transport participant publication");
                    if (old == null || old.sequence() < value.sequence()) authorities.put(actor, value); resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); } sent.add(command.request());
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED && command.request() instanceof ResidentAuthorityChange.Acquire admission
                            && state.job().filter(job -> job.phase() == TransportJob.Phase.ADMITTING && job.admissions().get(admission.target().subject()).equals(admission)).isPresent()
                            && command.receipt().state().current().filter(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(admission.activity().owner())).isEmpty()
                            && command.receipt().state().continuations().stream().noneMatch(value -> value.controller().equals(state.owner()) && value.execution().activityOwnerId().equals(admission.activity().owner()))) {
                        var next = state.working(state.job().orElseThrow().phase(TransportJob.Phase.CANCELLING), Optional.empty());
                        return Effect().persist(new TransportOwnerState.Changed(state.revision(), next)).thenRun(this::publishAndResume);
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(ResourceDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) { retry(); return Effect().none(); } sent.add(command.request());
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED) {
                        context.getLog().warn("PMV3_TRANSPORT_RESOURCE_REFUSED owner={} mission={} request={} target={} reason={}", state.owner().subject().value(),
                                state.job().map(job -> job.id().value()).orElse(""), command.request().operation(), command.request().target().subject().value(), command.receipt().reason());
                        refused = Optional.of(command.request()); publishAndResume(state);
                    } else resume(state);
                    return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) retry(); else sent.add(command.request()); resume(state); return Effect().none();
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void retry() { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); }
    private void publishAndResume(TransportOwnerState state) { publications.tell(new Projection(state.revision(), state, refused)); resume(state); }
    private boolean start(Object request) { return !sent.contains(request) && sending.add(request); }
    private void resume(TransportOwnerState state) {
        var retained = new HashSet<Object>(); var job = state.job().orElse(null);
        if (job != null) for (var actor : job.admissions().keySet()) {
            var view = authorities.get(actor);
            ResidentAuthorityChange resuming = view == null || job.handingOff() || state.resource().isPresent() ? null
                    : view.state().resumption(state.owner(), job.grant(actor).execution()).orElse(null);
            ResidentAuthorityChange request = resuming != null ? resuming : job.phase() == TransportJob.Phase.ADMITTING ? job.admissions().get(actor) : job.releases().get(actor);
            if (request != null) { retained.add(request); if (start(request)) context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(members.get(actor),
                    reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error)); }
            var pending = view == null ? null : view.state().pending().orElse(null);
            if (pending != null && state.resource().isEmpty() && !job.handingOff()) {
                var authority = view.state(); var parties = new ArrayList<ResidentAuthorityChange.Party>();
                if (authority.current().filter(value -> value.controller().equals(state.owner())).isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
                if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME
                    && job.admissions().get(actor).equals(acquire)
                        && authority.continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && acquire.continuation().equals(Optional.of(value.execution()))))
                    parties.add(ResidentAuthorityChange.Party.RESUMING_ACTIVITY);
                for (var party : parties) {
                    var checkpoint = new ResidentAuthorityChange.Checkpoint(pending.change(), party, state.owner()); retained.add(checkpoint);
                    if (start(checkpoint)) context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(members.get(actor),
                            reply -> new PersistentResidentAuthority.Checkpoint(checkpoint, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new CheckpointDelivered(lifetime, checkpoint, error));
                }
            }
        }
        state.resource().ifPresent(request -> { retained.add(request); var peer = resources.get(request.target()); if (peer == null) throw new IllegalArgumentException("undeclared transport stock target");
            if (start(request)) context.pipeToSelf(AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(peer,
                    reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new ResourceDelivered(lifetime, request, receipt, error)); });
        sent.retainAll(retained); if (refused.filter(retained::contains).isEmpty()) refused = Optional.empty();
    }
    @Override public EventHandler<TransportOwnerState, TransportOwnerState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<TransportOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(32, 2); }
    @Override public EventAdapter<TransportOwnerState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(TransportOwnerState.Changed value) { return TransportOwnerCodec.event(value); }
            public String manifest(TransportOwnerState.Changed value) { return ""; }
            public EventSeq<TransportOwnerState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(TransportOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<TransportOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(TransportOwnerState value) { return TransportOwnerCodec.snapshot(value); }
            public TransportOwnerState fromJournal(Object bytes) { return TransportOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
