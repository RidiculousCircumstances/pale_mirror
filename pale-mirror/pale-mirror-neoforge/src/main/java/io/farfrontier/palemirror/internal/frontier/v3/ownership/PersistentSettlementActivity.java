package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.SettlementActivityCodec;
import java.time.Duration;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;
import org.apache.pekko.pattern.Patterns;

/** Household owner. Peer continuations retain exact requests; waiting never occupies a worker. */
public final class PersistentSettlementActivity extends EventSourcedBehavior<PersistentSettlementActivity.Command, SettlementActivityState.Changed, SettlementActivityState> {
    public sealed interface Command permits PresenceDemand, PresenceDelivered, OwnerStop, Review, RestReview, ProductionReview, Read, AuthorityChanged,
            StockChanged, EconomyChanged, StationChanged, AuthorityDelivered, StockDelivered, StationDelivered, StationParked, CheckpointDelivered { }
    public record PresenceDemand(CanonicalOwnerId controller, SubjectId actor, boolean needed) implements Command { }
    private record PresenceDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    public record Review(SettlementMealReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record RestReview(SettlementRestReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record ProductionReview(SettlementProductionReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record StationChanged(ProductionStationOwnerState state) implements Command { }
    public record EconomyChanged(SettlementEconomyState state) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection projection) implements Command { }
    public record StockChanged(ResourceStockState state) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    private record StockDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable failure) implements Command { }
    private record Starting(ProductionOperation operation, ResidentAuthorityState.Grant worker) { }
    private record Parking(ProductionOperation operation, ResidentAuthorityState.Grant worker, long stationRevision) { }
    private record StationParked(UUID lifetime, Parking request, PersistentProductionStation.Receipt receipt, Throwable failure) implements Command { }
    private record StationDelivered(UUID lifetime, Starting request, PersistentProductionStation.Receipt receipt, Throwable failure) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    public record Receipt(boolean accepted, SettlementActivityState state) { }
    public record Projection(long sequence, SettlementActivityState state) { }
    private final UUID lifetime = UUID.randomUUID();
    private final ActorContext<Command> context;
    private final SettlementActivityState initial;
    private final Set<SeatPlace> authoredDining, restingPlaces;
    private final io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope traceScope;
    private final FrontierRuleset.ResidentLife life;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents;
    private final ActorRef<PersistentResourceStock.Command> stock;
    private final ActorRef<Projection> publications;
    private final Map<SubjectId, ResidentAuthorityState> authority = new HashMap<>();
    // Physical demand is ephemeral: after recovery absence of a native request releases a retained presence grant.
    private final Set<SubjectId> presenceNeeded = new HashSet<>();
    private final Map<SubjectId, ResidentAuthorityChange> presenceDelivering = new HashMap<>();
    private final Map<SubjectId, ResidentAuthorityState> presenceAttempted = new HashMap<>();
    private ResourceStockState resources;
    private SettlementEconomyState economy;
    private final Map<SubjectId,ActorRef<PersistentProductionStation.Command>> stations;
    private final Map<SubjectId,ProductionStationOwnerState> machines = new HashMap<>();
    private final Set<Object> delivering = new HashSet<>(), delivered = new HashSet<>();
    public static Behavior<Command> create(UUID incarnation, SettlementActivityState initial, Set<SeatPlace> authoredDining, FrontierRuleset.ResidentLife life,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, ActorRef<PersistentResourceStock.Command> stock,
            Map<SubjectId,ActorRef<PersistentProductionStation.Command>> stations, ActorRef<Projection> publications) {
        return create(incarnation, initial, authoredDining, Set.of(), life, residents, stock, stations, publications);
    }
    public static Behavior<Command> create(UUID incarnation, SettlementActivityState initial, Set<SeatPlace> authoredDining, Set<SeatPlace> restingPlaces, FrontierRuleset.ResidentLife life,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, ActorRef<PersistentResourceStock.Command> stock,
            Map<SubjectId,ActorRef<PersistentProductionStation.Command>> stations, ActorRef<Projection> publications) {
        if (!initial.people().keySet().equals(residents.keySet()) || initial.revision() != 0) throw new IllegalArgumentException("household genesis differs from resident directory");
        return Behaviors.setup(context -> new PersistentSettlementActivity(context, incarnation, initial, authoredDining, restingPlaces, life, residents, stock, stations, publications));
    }
    private PersistentSettlementActivity(ActorContext<Command> context, UUID incarnation, SettlementActivityState initial, Set<SeatPlace> authoredDining, Set<SeatPlace> restingPlaces, FrontierRuleset.ResidentLife life,
            Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, ActorRef<PersistentResourceStock.Command> stock,
            Map<SubjectId,ActorRef<PersistentProductionStation.Command>> stations, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.HOUSEHOLD), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.context = context; this.authoredDining = Set.copyOf(authoredDining); this.restingPlaces = Set.copyOf(restingPlaces); this.initial = initial.requireDiningSeats(this.authoredDining); this.life = life; this.residents = Map.copyOf(residents);
                this.stock = stock; this.stations = Map.copyOf(stations); this.publications = publications;
        traceScope = new io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope(incarnation, initial.owner().world(), initial.owner().subject());
    }
    @Override public SettlementActivityState emptyState() { return initial; }
    @Override public CommandHandler<Command, SettlementActivityState.Changed, SettlementActivityState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(PresenceDemand.class, (state, command) -> {
                    if (!command.controller().equals(state.owner()) || !state.people().containsKey(command.actor()))
                        throw new IllegalArgumentException("foreign household presence demand");
                    boolean changed = command.needed() ? presenceNeeded.add(command.actor()) : presenceNeeded.remove(command.actor());
                    if (changed) presenceAttempted.remove(command.actor());
                    resume(state); return Effect().none();
                })
                .onCommand(PresenceDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    presenceDelivering.remove(command.request().target().subject(), command.request());
                    if (command.failure() != null) throw new IllegalStateException("presence peer unavailable; current grant is recovered by its owner", command.failure());
                    if (!command.receipt().state().owner().equals(command.request().target())) throw new IllegalStateException("foreign presence acknowledgement");
                    resume(state); return Effect().none();
                })
                .onCommand(Review.class, (state, command) -> {
                    var input = command.input();
                    var current = authority.get(input.authority().owner().subject());
                    var person = state.people().get(input.authority().owner().subject());
                    boolean interacting = state.stock().filter(value -> value.resident().equals(input.authority().owner().subject())).isPresent()
                            || person != null && person.meal().filter(value -> value.stage() == SettlementActivityState.Stage.ACTIVE
                                && (value.activity().phase() == ResidentMeal.Phase.TAKE || value.activity().phase() == ResidentMeal.Phase.CONSUME)).isPresent();
                    if (current != null && !current.equals(input.authority()) || interacting && resources != null && !sameClient(state.owner(), resources, input.resources()))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var changed = SettlementMealReview.review(state, input, life, authoredDining);
                    if (changed.isEmpty()) return Effect().reply(command.reply(), new Receipt(true, state));
                    return Effect().persist(changed.orElseThrow()).thenRun(next -> {
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceConsumption.meal(traceScope, state, next, input.tick());
                        publishAndResume(next);
                    }).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(RestReview.class, (state, command) -> {
                    var input = command.input(); var current = authority.get(input.person().authority().owner().subject());
                    if (current != null && !current.equals(input.person().authority())) return Effect().reply(command.reply(), new Receipt(false, state));
                    var changed = SettlementRestReview.review(state, input, life, restingPlaces);
                    if (changed.isEmpty()) return Effect().reply(command.reply(), new Receipt(true, state));
                    return Effect().persist(changed.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(ProductionReview.class, (state, command) -> {
                    var input = command.input(); var actor = input.authority().owner().subject(); var current = authority.get(actor);
                    if (current != null && !current.equals(input.authority()) || economy == null
                            || !economy.owner().equals(input.economy().owner())
                            || economy.permissions().permits(ResidentWorkKind.PRODUCTION, actor) != input.economy().permissions().permits(ResidentWorkKind.PRODUCTION, actor)
                            || state.stock().filter(value -> value.resident().equals(actor)).isPresent() && resources != null && !sameClient(state.owner(), resources, input.resources()))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    // An admitted Start may already be executing. Let its reply
                    // settle before withdrawing the exact loan on older facts.
                    var retainedJob = input.expected().production().orElse(null);
                    if (retainedJob != null && retainedJob.processing().isPresent()
                            && (retainedJob.phase() == HouseholdProductionJob.Phase.PARKING || input.approachRecovery().isPresent())) {
                        var currentStation = machines.get(retainedJob.station().id());
                        if (delivering.stream().anyMatch(request -> request instanceof Starting start
                                && start.operation().samePlan(retainedJob.operation()) && start.worker().execution().equals(retainedJob.admission().successor())))
                            return Effect().reply(command.reply(), new Receipt(true, state));
                        if (currentStation != null && input.station().filter(value -> value.revision() >= currentStation.revision()).isEmpty())
                            return Effect().reply(command.reply(), new Receipt(false, state));
                    }
                    var repair = input.expected().production().filter(job -> job.maintenance().isPresent()
                            && job.stage() == SettlementActivityState.Stage.ACTIVE && job.phase() == HouseholdProductionJob.Phase.WORK);
                    if (repair.isPresent()) {
                        var job = repair.orElseThrow();
                        if (delivering.stream().anyMatch(request -> request instanceof Starting start
                                && start.operation().equals(job.operation()) && start.worker().execution().equals(job.admission().successor())))
                            return Effect().reply(command.reply(), new Receipt(true, state));
                        var machine = machines.get(job.station().id());
                        if (machine != null && input.station().filter(value -> value.revision() >= machine.revision()).isEmpty()
                                && machine.machine().operation().filter(job.operation()::samePlan).isPresent()
                                && input.station().flatMap(value -> value.machine().operation()).filter(job.operation()::samePlan).isEmpty())
                            return Effect().reply(command.reply(), new Receipt(false, state));
                    }
                    var changed = SettlementProductionReview.review(state, input);
                    if (changed.isEmpty()) return Effect().reply(command.reply(), new Receipt(true, state));
                    return Effect().persist(changed.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(StationChanged.class, (state, command) -> {
                    var machine = command.state(); var id = machine.owner().subject();
                    if (!stations.containsKey(id) || !machine.owner().world().equals(state.owner().world()) || !machine.home().equals(state.owner().subject())) throw new IllegalArgumentException("foreign household machine");
                    var prior = machines.get(id); if (prior == null || prior.revision() <= machine.revision()) machines.put(id, machine);
                    resume(state); return Effect().none();
                })
                .onCommand(EconomyChanged.class, (state, command) -> {
                    if (!command.state().owner().world().equals(state.owner().world()) || !command.state().owner().subject().equals(state.owner().subject())) throw new IllegalArgumentException("foreign household economy");
                    if (economy == null || command.state().revision() >= economy.revision()) {
                        boolean changed = economy == null || !economy.permissions().equals(command.state().permissions());
                        economy = command.state();
                        if (changed) resume(state);
                    }
                    return Effect().none();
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
                        if (person != null && person.production().filter(value -> value.stage() == SettlementActivityState.Stage.ADMITTING && value.admission().equals(command.request())).isPresent())
                            return Effect().persist(new SettlementActivityState.Changed(state.revision(), actor, person.withProduction(Optional.empty()), state.stock())).thenRun(this::publishAndResume);
                        if (person != null && person.meal().filter(value -> value.stage() == SettlementActivityState.Stage.ADMITTING && value.admission().equals(command.request())).isPresent())
                            return Effect().persist(new SettlementActivityState.Changed(state.revision(), actor, person.withMeal(Optional.empty()), state.stock())).thenRun(this::publishAndResume);
                        if (person != null && person.rest().filter(value -> value.stage() == SettlementActivityState.Stage.ADMITTING && value.admission().equals(command.request())).isPresent())
                            return Effect().persist(new SettlementActivityState.Changed(state.revision(), actor, person.withRest(Optional.empty(),
                                    person.fatigue().orElseThrow().evaluatedTick(), life.rest().orElseThrow()), state.stock())).thenRun(this::publishAndResume);
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(StockDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    finish(command.request(), command.failure());
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED) {
                        var use = state.stock().filter(value -> value.request().equals(command.request())).orElse(null);
                        if (use == null) return Effect().none();
                        var changed = HouseholdStockRefusal.reconsider(state, command.request(), command.receipt().state(), authority.get(use.resident()));
                        if (changed.isPresent()) return Effect().persist(changed.orElseThrow()).thenRun(this::publishAndResume);
                        throw new IllegalStateException("household stock continuation refused outside a reconsiderable preimage: " + command.request().operation());
                    }
                    return Effect().none();
                })
                .onCommand(StationDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    delivering.remove(command.request());
                    if (command.failure() != null) throw new IllegalStateException("station delivery unavailable; retained household job resumes", command.failure());
                    var receipt = command.receipt(); var request = command.request(); var actor = request.worker().execution().actorId(); var person = state.people().get(actor);
                    if (!receipt.state().station().id().equals(request.operation().stationId())) throw new IllegalStateException("station reply changed its explicit destination");
                    if (!receipt.accepted()) {
                        if (person != null && person.production().filter(job -> job.stage() == SettlementActivityState.Stage.ACTIVE && job.phase() == HouseholdProductionJob.Phase.WORK
                                && job.processing().isPresent() && job.operation().id().equals(request.operation().id()) && job.admission().successor().equals(request.worker().execution())).isPresent()) {
                            var job = person.production().orElseThrow();
                            var published = machines.get(request.operation().stationId());
                            if (published != null && published.machine().operation().filter(request.operation()::samePlan).isPresent()
                                    && published.worker().filter(request.worker()::equals).isPresent()) return Effect().none();
                            return Effect().persist(new SettlementActivityState.Changed(state.revision(), actor, person.withProduction(Optional.of(job.clearing(job.changedAt()))), state.stock()))
                                    .thenRun(this::publishAndResume);
                        }
                        return Effect().none();
                    }
                    if (receipt.state().machine().operation().filter(value -> value.id().equals(request.operation().id())).isEmpty()
                            || receipt.state().worker().filter(value -> value.execution().equals(request.worker().execution())).isEmpty())
                        throw new IllegalStateException("accepted station delivery lost its actual operation or worker");
                    machines.compute(receipt.state().owner().subject(), (id, prior) -> prior == null || prior.revision() <= receipt.state().revision() ? receipt.state() : prior);
                    delivered.add(request); return Effect().none();
                })
                .onCommand(StationParked.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    delivering.remove(command.request());
                    if (command.failure() != null) throw new IllegalStateException("station parking reply unavailable", command.failure());
                    var machine = command.receipt().state();
                    if (!machine.station().id().equals(command.request().operation().stationId()))
                        throw new IllegalStateException("parking reply belongs to another station");
                    machines.compute(machine.owner().subject(), (id, prior) -> prior == null || prior.revision() <= machine.revision() ? machine : prior);
                    delivered.add(command.request());
                    resume(state); return Effect().none();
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
            resumePresence(state, actor);
            person.meal().ifPresent(meal -> {
                var currentMeal = authority.get(actor);
                ResidentAuthorityChange resuming = currentMeal == null || state.stock().filter(value -> value.resident().equals(actor)).isPresent() ? null
                        : currentMeal.resumption(state.owner(), meal.admission().successor()).orElse(null);
                ResidentAuthorityChange request = resuming != null ? resuming : meal.stage() == SettlementActivityState.Stage.ADMITTING ? meal.admission()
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
            person.rest().ifPresent(sleep -> {
                var request = sleep.stage() == SettlementActivityState.Stage.ADMITTING ? sleep.admission() : sleep.release().orElse(null);
                if (request == null) return;
                retained.add(request);
                if (!delivering.contains(request) && !delivered.contains(request)) {
                    delivering.add(request);
                    context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(actor),
                            reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), 2, Duration.ofMillis(50), context.getSystem()),
                            (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error));
                }
            });
            person.production().ifPresent(job -> {
                var currentJob = authority.get(actor);
                ResidentAuthorityChange resuming = currentJob == null || state.stock().filter(value -> value.resident().equals(actor)).isPresent() ? null
                        : currentJob.resumption(state.owner(), job.admission().successor()).orElse(null);
                ResidentAuthorityChange request = resuming != null ? resuming : job.stage() == SettlementActivityState.Stage.ADMITTING ? job.admission()
                        : job.stage() == SettlementActivityState.Stage.RELEASING && state.stock().filter(value -> value.resident().equals(actor)).isEmpty() ? job.release().orElseThrow() : null;
                if (request != null) {
                    retained.add(request);
                    if (!delivering.contains(request) && !delivered.contains(request)) {
                        delivering.add(request);
                        context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command,PersistentResidentAuthority.Receipt>ask(residents.get(actor),
                                reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                                (receipt, error) -> new AuthorityDelivered(lifetime, request, receipt, error));
                    }
                }
                var currentWorker = authority.get(actor);
                if (job.stage() == SettlementActivityState.Stage.ACTIVE && job.phase() == HouseholdProductionJob.Phase.PARKING
                        && currentWorker != null && currentWorker.permitsActuation(job.admission().successor())) {
                    var worker = currentWorker.current().orElseThrow(); var machine = machines.get(job.station().id());
                    if (machine != null && machine.canPark(worker, job.operation())) {
                        var parking = new Parking(job.operation(), worker, machine.revision());
                        retained.add(parking);
                        if (!delivering.contains(parking) && !delivered.contains(parking)) {
                            delivering.add(parking);
                            context.pipeToSelf(AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(stations.get(job.station().id()),
                                    reply -> new PersistentProductionStation.Park(parking.operation(), worker, job.changedAt(), reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                                    (receipt, error) -> new StationParked(lifetime, parking, receipt, error));
                        }
                    }
                }
                if (job.stage() == SettlementActivityState.Stage.ACTIVE && job.phase() == HouseholdProductionJob.Phase.WORK && job.processing().isPresent() && !job.operation().transformed()
                        && resources != null && currentWorker != null
                        && currentWorker.permitsActuation(job.admission().successor()) && state.stock().filter(value -> value.resident().equals(actor)).isEmpty()) {
                    var worker = currentWorker.current().orElseThrow(); var machine = machines.get(job.station().id());
                    if (machine != null && machine.machine().operation().filter(value -> value.id().equals(job.operation().id())).isPresent()
                            && machine.worker().filter(value -> value.execution().equals(worker.execution())).isPresent()) return;
                    if (machine == null || job.maintenance().isPresent()
                            && (economy == null || !ProductionMaintenanceReview.canStart(job, machine, resources, economy.permissions()))) return;
                    var start = new Starting(job.operation(), worker); retained.add(start);
                    if (!delivering.contains(start) && !delivered.contains(start)) {
                        var station = stations.get(job.station().id()); if (station == null) throw new IllegalStateException("production job lost its registered station peer");
                        delivering.add(start);
                        context.pipeToSelf(AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(station,
                                reply -> new PersistentProductionStation.Start(start.operation(), start.worker(), job.changedAt(), OptionalLong.of(machine.revision()), reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                                (receipt, error) -> new StationDelivered(lifetime, start, receipt, error));
                    }
                }
            });
            var current = authority.get(actor);
            if (current == null || current.pending().isEmpty() || state.stock().filter(value -> value.resident().equals(actor)).isPresent()) return;
            if (person.meal().filter(meal -> !meal.seatSettled()).isPresent() || person.rest().filter(sleep -> !sleep.seatSettled()).isPresent()) return;
            var pending = current.pending().orElseThrow();
            var predecessor = current.current().filter(value -> value.controller().equals(state.owner()));
            var parties = new ArrayList<ResidentAuthorityChange.Party>();
            if (predecessor.isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
            if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME
                    && (person.meal().filter(value -> value.admission().equals(acquire)).isPresent()
                        || person.production().filter(value -> value.admission().equals(acquire)).isPresent())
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
    private void resumePresence(SettlementActivityState state, SubjectId actor) {
        var current = authority.get(actor);
        if (current == null || presenceDelivering.containsKey(actor) || current.equals(presenceAttempted.get(actor))) return;
        HouseholdPresence.request(state, current, presenceNeeded.contains(actor)).ifPresent(request -> {
            presenceAttempted.put(actor, current); presenceDelivering.put(actor, request);
            context.pipeToSelf(Patterns.retry(() -> AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(actor),
                    reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()), 2, Duration.ofMillis(50), context.getSystem()),
                    (receipt, error) -> new PresenceDelivered(lifetime, request, receipt, error));
        });
    }
    @Override public EventHandler<SettlementActivityState, SettlementActivityState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state).requireDiningSeats(authoredDining)); }
    @Override public SignalHandler<SettlementActivityState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(64); }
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
            public SettlementActivityState fromJournal(Object bytes) { return SettlementActivityCodec.snapshot((byte[]) bytes).requireDiningSeats(authoredDining); }
        };
    }
}
