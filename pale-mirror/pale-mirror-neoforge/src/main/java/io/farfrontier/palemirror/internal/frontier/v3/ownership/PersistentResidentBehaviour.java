package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.combat.EvasionRules;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.routine.ResidentRoutineRules;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;
import io.farfrontier.palemirror.frontier.v3.persistence.ResidentBehaviourCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Addressed personal-purpose decisions; waiting for a grant never retains a worker thread. */
public final class PersistentResidentBehaviour extends EventSourcedBehavior<PersistentResidentBehaviour.Command, ResidentBehaviourState.Changed, ResidentBehaviourState> {
    public sealed interface Command permits OwnerStop, Review, Read, Threatened, AuthorityChanged, Delivered, CheckpointDelivered, Retry { }
    public record Review(ResidentBehaviourState basis, ResidentBehaviourReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Threatened(ResidentBehaviourState.Threat threat) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection publication) implements Command { }
    private record Delivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable error) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint checkpoint, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, ResidentBehaviourState state) { }
    public record Projection(long sequence, ResidentBehaviourState state, Set<SubjectId> changedActors) {
        public Projection { changedActors = Set.copyOf(changedActors); }
    }
    private final ActorContext<Command> context;
    private final UUID lifetime = UUID.randomUUID();
    private final ResidentBehaviourState initial;
    private final ResidentRoutineRules routines;
    private final Set<SeatPlace> authoredRest;
    private final EvasionRules safety;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private final Set<ResidentAuthorityChange> rejected = new HashSet<>();
    private final Set<SubjectId> dirty = new HashSet<>();
    public static Behavior<Command> create(UUID incarnation, ResidentBehaviourState initial, Set<SeatPlace> authoredRest, ResidentRoutineRules routines, EvasionRules safety,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentResidentBehaviour(context, incarnation, initial, authoredRest, routines, safety, peers, publications));
    }
    private PersistentResidentBehaviour(ActorContext<Command> context, UUID incarnation, ResidentBehaviourState initial, Set<SeatPlace> authoredRest, ResidentRoutineRules routines, EvasionRules safety,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> peers, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.BEHAVIOUR), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.authoredRest = Set.copyOf(authoredRest); this.initial = initial.requireSeats(this.authoredRest); this.routines = routines; this.safety = safety; this.peers = Map.copyOf(peers); this.publications = publications;
        if (!peers.keySet().equals(initial.residents())) throw new IllegalArgumentException("personal peers differ from declared residents");
    }
    @Override public ResidentBehaviourState emptyState() { return initial; }
    @Override public CommandHandler<Command, ResidentBehaviourState.Changed, ResidentBehaviourState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Threatened.class, (state, command) -> {
                    var event = ResidentBehaviourReview.threat(state, command.threat());
                    if (event.isEmpty()) return Effect().none(); dirty.add(command.threat().victim().actorId());
                    return Effect().persist(event.orElseThrow()).thenRun(this::publishAndResume);
                })
                .onCommand(Review.class, (state, command) -> {
                    var source = command.input(); var actor = source.person().authority().owner().subject();
                    if (!state.reviewBasisMatches(command.basis(), actor)
                            || source.offer().flatMap(ResidentBehaviourState.Job::seat).filter(use -> !authoredRest.contains(use.place())).isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var input = new ResidentBehaviourReview.Input(source.person(), source.offer(), source.saferTarget(), source.ordinaryNeed(),
                            source.settledSeat(), source.sight(), rejected, source.tick(), source.saferRouteHint(), source.escapeStep());
                    var event = ResidentBehaviourReview.review(state, routines, safety, input);
                    if (event.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    event.orElseThrow().apply(state); dirty.add(input.person().authority().owner().subject());
                    return Effect().persist(event.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var publication = command.publication(); var actor = publication.state().owner().subject();
                    if (!peers.containsKey(actor) || !publication.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign personal authority");
                    var old = authorities.get(actor); if (old == null || old.sequence() < publication.sequence()) {
                        authorities.put(actor, publication); publications.tell(new Projection(state.revision(), state, Set.of(actor)));
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(Delivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.error() != null) retry();
                    else if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED) rejected.add(command.request());
                    else sent.add(command.request());
                    publications.tell(new Projection(state.revision(), state, Set.of(command.request().target().subject()))); resume(state); return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.checkpoint());
                    if (command.error() != null) retry(); else sent.add(command.checkpoint()); resume(state); return Effect().none();
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void retry() { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); }
    private void publishAndResume(ResidentBehaviourState state) {
        publications.tell(new Projection(state.revision(), state, dirty.isEmpty() ? state.residents() : Set.copyOf(dirty))); dirty.clear(); resume(state);
    }
    private void resume(ResidentBehaviourState state) {
        var retained = new HashSet<Object>();
        for (var job : state.jobs().values()) {
            ResidentAuthorityChange request = job.phase() == ResidentBehaviourState.Phase.ADMITTING ? job.admission() : job.release().orElse(null);
            if (request != null) {
                retained.add(request);
                if (!sending.contains(request) && !sent.contains(request) && !rejected.contains(request)) {
                    sending.add(request);
                    context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.get(job.actor()),
                            reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, error) -> new Delivered(lifetime, request, receipt, error));
                }
            }
            var authority = authorities.get(job.actor()); var pending = authority == null ? null : authority.state().pending().orElse(null);
            // The family owns this checkpoint: a seated/unfinished exit never acknowledges release.
            if (pending != null && (job.phase() == ResidentBehaviourState.Phase.CLEARING || job.phase() == ResidentBehaviourState.Phase.RELEASING) && job.seat().filter(value -> value.phase() ==
                io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Phase.SEATED || value.pendingBody().isPresent()).isEmpty()
                    && authority.state().current().filter(value -> value.equals(job.grant())).isPresent()) {
                var checkpoint = new ResidentAuthorityChange.Checkpoint(pending.change(), ResidentAuthorityChange.Party.ACTIVITY, state.owner()); retained.add(checkpoint);
                if (!sent.contains(checkpoint) && !sending.contains(checkpoint)) {
                    sending.add(checkpoint);
                    context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.get(job.actor()),
                            reply -> new PersistentResidentAuthority.Checkpoint(checkpoint, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, error) -> new CheckpointDelivered(lifetime, checkpoint, error));
                }
            }
        }
        sent.retainAll(retained); rejected.retainAll(retained);
    }
    @Override public EventHandler<ResidentBehaviourState, ResidentBehaviourState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state).requireSeats(authoredRest)); }
    @Override public SignalHandler<ResidentBehaviourState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(32); }
    @Override public EventAdapter<ResidentBehaviourState.Changed, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(ResidentBehaviourState.Changed value) { return ResidentBehaviourCodec.event(value); }
            public String manifest(ResidentBehaviourState.Changed value) { return ""; }
            public EventSeq<ResidentBehaviourState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(ResidentBehaviourCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<ResidentBehaviourState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(ResidentBehaviourState state) { return ResidentBehaviourCodec.snapshot(state); }
            public ResidentBehaviourState fromJournal(Object bytes) { return ResidentBehaviourCodec.snapshot((byte[]) bytes).requireSeats(authoredRest); }
        };
    }
}
