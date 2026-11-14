package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.GuardDuty;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.OwnedEncounterCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Independent cooperative combat owner. Observations are volatile, roles/waves/commitments recover durably. */
public final class PersistentEncounter extends EventSourcedBehavior<PersistentEncounter.Command, OwnedEncounterEvent, OwnedEncounterState> {
    public sealed interface Command permits OwnerStop, Observe, HomeChanged, CombatChanged, Reserve, Read { }
    public record Observe(EncounterParticipant participant, GuardRecruitmentState home) implements Command { public Observe { Objects.requireNonNull(participant); Objects.requireNonNull(home); } }
    public record HomeChanged(GuardRecruitmentState state) implements Command { public HomeChanged { Objects.requireNonNull(state); } }
    public record CombatChanged(OwnedCombatState state) implements Command { public CombatChanged { Objects.requireNonNull(state); } }
    public record Reserve(MeleeEquipmentUse.Prepared request, CombatEngagement.Key key, OwnedCombatState current, ActorRef<Receipt> reply) implements Command {
        public Reserve { Objects.requireNonNull(request); Objects.requireNonNull(key); Objects.requireNonNull(current); Objects.requireNonNull(reply); }
    }
    public record Read(ActorRef<Projection> reply) implements Command { }
    public enum Status { GRANTED, REFUSED }
    public record Receipt(Status status, OwnerOperationId operation) { }
    public record Projection(long sequence, OwnedEncounterState state, Map<SubjectId, EncounterParticipant> observed, UUID lifetime) {
        public Projection { observed = Map.copyOf(observed); }
    }
    private final ActorContext<Command> context;
    private final OwnedEncounterState initial;
    private final MeleeRules mechanics;
    private final EncounterRules rules;
    private final ActorRef<Projection> publications;
    private final UUID lifetime = UUID.randomUUID();
    private GuardRecruitmentState home;
    private final Map<SubjectId, EncounterParticipant> observed = new LinkedHashMap<>();
    private final Map<SubjectId, OwnedCombatState> combat = new LinkedHashMap<>();
    public static Behavior<Command> create(UUID incarnation, CanonicalOwnerId owner, MeleeRules mechanics, EncounterRules rules, ActorRef<Projection> publications) {
        return Behaviors.supervise(Behaviors.<Command>setup(context -> new PersistentEncounter(context, incarnation, owner, mechanics, rules, publications)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
    }
    private PersistentEncounter(ActorContext<Command> context, UUID incarnation, CanonicalOwnerId owner, MeleeRules mechanics, EncounterRules rules,
            ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, owner, OwnerPersistenceIds.Record.ENCOUNTER),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; initial = OwnedEncounterState.fresh(owner); this.mechanics = mechanics; this.rules = rules; this.publications = publications;
    }
    @Override public OwnedEncounterState emptyState() { return initial; }
    @Override public CommandHandler<Command, OwnedEncounterEvent, OwnedEncounterState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), projection(state)))
                .onCommand(HomeChanged.class, (state, command) -> {
                    var next = command.state();
                    if (!next.owner().world().equals(state.owner().world()) || !next.owner().subject().equals(state.owner().subject()))
                        throw new IllegalArgumentException("foreign encounter home publication");
                    if (home != null && next.revision() < home.revision()) return Effect().none();
                    if (home != null && next.revision() == home.revision() && !next.equals(home)) throw new IllegalStateException("conflicting home publications");
                    home = next; return plan(state, state.atTick());
                }).onCommand(CombatChanged.class, (state, command) -> {
                    var next = command.state(); var id = next.owner().subject();
                    if (!next.owner().world().equals(state.owner().world()) || next.owner().kind() != CanonicalOwnerId.Kind.COMBAT)
                        throw new IllegalArgumentException("foreign encounter mechanical publication");
                    if (home == null || !home.appointments().containsKey(id) && !state.committed().containsKey(id)) return Effect().none();
                    var previous = combat.get(id); if (previous != null && previous.revision() > next.revision()) return Effect().none();
                    combat.put(id, next);
                    var committed = state.committed().get(id);
                    if (committed != null && next.lastAttempt() >= committed.strike().attemptOrdinal() && !next.pending().equals(Optional.of(committed)))
                        return Effect().persist(new OwnedEncounterEvent.Settled(committed.operation(), Math.max(state.atTick(), next.atTick()))).thenRun(this::publish);
                    return plan(state, state.atTick());
                }).onCommand(Observe.class, (state, command) -> {
                    var supplied = command.home();
                    if (!supplied.owner().world().equals(state.owner().world()) || !supplied.owner().subject().equals(state.owner().subject()))
                        throw new IllegalArgumentException("foreign observer home");
                    if (home == null || supplied.revision() > home.revision()) home = supplied;
                    else if (home.revision() == supplied.revision() && !home.equals(supplied)) throw new IllegalStateException("conflicting observer home state");
                    var participant = command.participant();
                    long tick = Math.max(state.atTick(), participant.stance().atTick());
                    if (!eligible(participant) || !participant.currentAfter(observed.get(participant.order().owner()), tick, mechanics)) return Effect().none();
                    observed.put(participant.order().owner(), participant); return plan(state, tick);
                }).onCommand(Reserve.class, this::reserve).build();
    }
    private boolean eligible(EncounterParticipant participant) {
        if (home == null || !participant.order().party().value().equals(initial.owner().subject())) return false;
        var appointment = home.appointments().get(participant.order().owner());
        if (appointment == null || appointment.retirement().isPresent() || appointment.storedRecall().isPresent() || appointment.storedDeath().isPresent()) return false;
        var duty = appointment.duty();
        return duty.phase() == GuardDuty.Phase.ON_DUTY && duty.execution().equals(participant.order().execution()) && duty.weapon().equals(participant.order().weapon())
                && duty.mission().flatMap(io.farfrontier.palemirror.frontier.v3.model.security.GuardMission::response).equals(Optional.of(participant.order().target()))
                && home.security().response(duty.id()).filter(response -> response.contact().target().equals(participant.order().target())).isPresent();
    }
    private Effect<OwnedEncounterEvent, OwnedEncounterState> plan(OwnedEncounterState state, long tick) {
        observed.entrySet().removeIf(entry -> !eligible(entry.getValue()) || !entry.getValue().stance().current(entry.getValue().order(), tick, mechanics));
        combat.keySet().removeIf(id -> home != null && !home.appointments().containsKey(id) && !state.committed().containsKey(id));
        var available = new LinkedHashMap<SubjectId, EncounterParticipant>();
        observed.forEach((id, participant) -> { if (combat.containsKey(id)) available.put(id, participant); });
        var plans = EncounterPlanning.plans(state, available, combat, tick, mechanics);
        if (plans.equals(state.plans())) { publish(state); return Effect().none(); }
        return Effect().persist(new OwnedEncounterEvent.Planned(plans, tick)).thenRun(this::publish);
    }
    private Effect<OwnedEncounterEvent, OwnedEncounterState> reserve(OwnedEncounterState state, Reserve command) {
        var request = command.request(); var existing = state.committed().get(request.strike().owner());
        if (request.equals(existing)) return Effect().reply(command.reply(), new Receipt(Status.GRANTED, request.operation()));
        var participant = observed.get(request.strike().owner()); var local = combat.get(request.strike().owner());
        var delivered = command.current();
        if (!delivered.owner().equals(request.operation().producer()) || !delivered.pending().equals(Optional.of(request)))
            return Effect().reply(command.reply(), new Receipt(Status.REFUSED, request.operation()));
        if (local == null || local.revision() < delivered.revision()) { local = delivered; combat.put(request.strike().owner(), delivered); }
        else if (local.revision() == delivered.revision() && !local.equals(delivered)) throw new IllegalStateException("conflicting mechanical publications");
        long tick = Math.max(state.atTick(), request.strike().preparedAt());
        var admission = new EncounterAdmission(state, request, command.key(), participant, local, home, tick, mechanics);
        if (existing != null || !rules.admits(admission)) return Effect().reply(command.reply(), new Receipt(Status.REFUSED, request.operation()));
        return Effect().persist(new OwnedEncounterEvent.Granted(request, command.key(), tick)).thenRun(this::publish)
                .thenReply(command.reply(), ignored -> new Receipt(Status.GRANTED, request.operation()));
    }
    private Projection projection(OwnedEncounterState state) { return new Projection(state.revision(), state, observed, lifetime); }
    private void publish(OwnedEncounterState state) {
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("encounter journal diverged from owner revision");
        publications.tell(projection(state));
    }
    @Override public EventHandler<OwnedEncounterState, OwnedEncounterEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state, mechanics));
    }
    @Override public SignalHandler<OwnedEncounterState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publish).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(64, 2); }
    @Override public EventAdapter<OwnedEncounterEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(OwnedEncounterEvent event) { return OwnedEncounterCodec.event(event); }
            public String manifest(OwnedEncounterEvent event) { return ""; }
            public EventSeq<OwnedEncounterEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported encounter manifest"); return EventSeq.single(OwnedEncounterCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<OwnedEncounterState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(OwnedEncounterState state) { return OwnedEncounterCodec.snapshot(state); }
            public OwnedEncounterState fromJournal(Object value) {
                if (!(value instanceof byte[] bytes)) throw new IllegalArgumentException("unsupported encounter snapshot");
                var state = OwnedEncounterCodec.snapshot(bytes); if (!state.owner().equals(initial.owner())) throw new IllegalArgumentException("foreign encounter snapshot"); return state;
            }
        };
    }
}
