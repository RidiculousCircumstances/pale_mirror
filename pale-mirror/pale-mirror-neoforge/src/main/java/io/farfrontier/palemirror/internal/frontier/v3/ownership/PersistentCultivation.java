package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.CultivationActivityTrace;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** One independent home's field continuation. No mailbox waits for another owner. */
public final class PersistentCultivation extends EventSourcedBehavior<PersistentCultivation.Command, CultivationOwnerState.Change, CultivationOwnerState> {
    public sealed interface Command permits OwnerStop, Offer, Select, Read, Delivered, Retry, ReviewWork, ReviewWorks, ToolRegistered, AuthorityChanged, ToolChanged, AuthorityDelivered, ToolDelivered, CheckpointDelivered, WorkRetry, WorkCompleted,
            WorkCancelled, NativeAcknowledged, StockChanged, StockDelivered, ObserveCell, ObserveSurface, BeginSurfaceLoad, SurfacePresented, Grow, GrowthPresented, ProcessGrant { }
    public record ProcessGrant(SubjectId actor, CultivationProcessControl.Grant grant, ActorRef<Receipt> reply) implements Command { }
    public record Grow(long tick, ActorRef<Receipt> reply) implements Command { }
    public record GrowthPresented(CultivationGrowth.Presented observation, ActorRef<Receipt> reply) implements Command { }
    public record ObserveSurface(CultivationOwnerState.SurfaceCaptured observation, ActorRef<Receipt> reply) implements Command { }
    public record BeginSurfaceLoad(SubjectId site, ResourceFieldLayout.ChunkColumn column, ActorRef<Receipt> reply) implements Command { }
    public record SurfacePresented(CultivationOwnerState.SurfacePresented observation, ActorRef<Receipt> reply) implements Command { }
    private record SurfaceColumn(SubjectId site, ResourceFieldLayout.ChunkColumn column) { }
    private final Map<SurfaceColumn, Set<ActorRef<Receipt>>> surfaceLoads = new HashMap<>();
    public record ObserveCell(CultivationOwnerState.CellObserved observation, ActorRef<Receipt> reply) implements Command { }
    public record WorkCompleted(CultivationJob expected, CultivationJob.Completion completion, long tick, ActorRef<Receipt> reply) implements Command { }
    public record WorkCancelled(CultivationJob expected, long tick, ActorRef<Receipt> reply) implements Command { }
    public record NativeAcknowledged(CultivationJob expected, long tick, ActorRef<Receipt> reply) implements Command { }
    public record ReviewWork(CultivationWorkReview.Input input, ActorRef<Receipt> reply) implements Command { }
    public record ReviewWorks(List<CultivationWorkReview.Input> inputs, ActorRef<Receipt> reply) implements Command {
        public ReviewWorks { inputs = List.copyOf(inputs); if (inputs.isEmpty()) throw new IllegalArgumentException("empty field review cohort"); }
    }
    public record StockChanged(ResourceStockState publication) implements Command { }
    private record StockDelivered(UUID lifetime, ResourceStockChange request, PersistentResourceStock.Receipt receipt, Throwable failure) implements Command { }
    public record ToolRegistered(CanonicalOwnerId owner, ActorRef<PersistentExactEquipment.Command> actor) implements Command { }
    public record AuthorityChanged(PersistentResidentAuthority.Projection publication) implements Command { }
    public record ToolChanged(PersistentExactEquipment.Projection publication) implements Command { }
    private record AuthorityDelivered(UUID lifetime, ResidentAuthorityChange request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    private record ToolDelivered(UUID lifetime, ExactEquipmentChange request, PersistentExactEquipment.Receipt receipt, Throwable failure) implements Command { }
    private record CheckpointDelivered(UUID lifetime, ResidentAuthorityChange.Checkpoint request, PersistentResidentAuthority.Receipt receipt, Throwable failure) implements Command { }
    private enum WorkRetry implements Command { INSTANCE }
    public record ToolPeer(CanonicalOwnerId owner, ActorRef<PersistentExactEquipment.Command> actor) { }
    public record Peers(Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents, Map<SubjectId, ToolPeer> tools,
            List<PersistentResidentAuthority.Projection> authorityViews, List<PersistentExactEquipment.Projection> toolViews, ActorRef<PersistentResourceStock.Command> stock, Optional<ResourceStockState> stockView) {
        public Peers { residents = Map.copyOf(residents); tools = Map.copyOf(tools); authorityViews = List.copyOf(authorityViews); toolViews = List.copyOf(toolViews); }
    }
    public record Offer(long expectedLandRevision, ResourceSiteState base, ResourceSiteState proposed, LandUseOwnerState.Admit request, long nextReviewTick, ActorRef<Receipt> reply) implements Command { }
    public record Select(long expectedLandRevision, ResourceSiteState base, ResourceSiteState selected, long nextReviewTick, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    private record Delivered(UUID lifetime, CultivationOwnerState.PendingLand request, PersistentLandUse.Receipt receipt, Throwable failure) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, CultivationOwnerState state, Map<SubjectId, Boolean> reviews) {
        public Receipt(boolean accepted, CultivationOwnerState state) { this(accepted, state, Map.of()); }
        public Receipt { reviews = Map.copyOf(reviews); }
        public boolean accepted(SubjectId actor) { return reviews.getOrDefault(actor, accepted); }
    }
    public record Projection(long sequence, CultivationOwnerState state, UUID processEpoch) {
        public Projection(long sequence, CultivationOwnerState state) { this(sequence, state, null); }
    }
    private final ActorContext<Command> context;
    private final ActivityTrace.Scope traceScope;
    private long traceTick = -1;
    private boolean workRetryQueued;
    private final UUID lifetime = UUID.randomUUID();
    private final CultivationOwnerState initial;
    private final ActorRef<PersistentLandUse.Command> land;
    private final ActorRef<Projection> publications;
    private CultivationOwnerState.PendingLand delivering;
    private Delivered deferredLand;
    private final FrontierRuleset rules;
    private final FrontierBootstrap bootstrap;
    private final java.util.function.Supplier<Map<Region, SurveyedTerrain>> surveys;
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents;
    private final Map<SubjectId, ToolPeer> tools;
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Map<SubjectId, ExactEquipmentState> equipment = new HashMap<>();
    private final ActorRef<PersistentResourceStock.Command> stockPeer;
    private ResourceStockState stock;
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private final boolean processControlled;
    private final Map<SubjectId, CultivationProcessControl.Grant> processGrants = new HashMap<>();
    public static Behavior<Command> create(UUID incarnation, CultivationOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierBootstrap bootstrap, Peers peers, ActorRef<Projection> publications) {
        return create(incarnation, initial, land, bootstrap, peers, publications, false);
    }
    public static Behavior<Command> create(UUID incarnation, CultivationOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierBootstrap bootstrap, Peers peers, ActorRef<Projection> publications, boolean processControlled) {
        return create(incarnation, initial, land, bootstrap, peers, publications, processControlled, Map::of);
    }
    public static Behavior<Command> create(UUID incarnation, CultivationOwnerState initial, ActorRef<PersistentLandUse.Command> land,
            FrontierBootstrap bootstrap, Peers peers, ActorRef<Projection> publications, boolean processControlled,
            java.util.function.Supplier<Map<Region, SurveyedTerrain>> surveys) {
        return Behaviors.setup(context -> new PersistentCultivation(context, incarnation, initial, land, bootstrap, peers, publications, processControlled, surveys));
    }
    private PersistentCultivation(ActorContext<Command> context, UUID incarnation, CultivationOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierBootstrap bootstrap, Peers peers, ActorRef<Projection> publications, boolean processControlled,
            java.util.function.Supplier<Map<Region, SurveyedTerrain>> surveys) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.CULTIVATION), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.traceScope = new ActivityTrace.Scope(incarnation, initial.owner().world(), initial.owner().subject());
        this.context = context; this.initial = initial; this.land = land; this.publications = publications;
        this.bootstrap = bootstrap; this.rules = bootstrap.ruleset(); residents = peers.residents(); tools = new HashMap<>(peers.tools()); stockPeer = peers.stock(); stock = peers.stockView().orElse(null);
        this.processControlled = processControlled;
        this.surveys = surveys;
        peers.authorityViews().forEach(value -> authorities.put(value.state().owner().subject(), value));
        peers.toolViews().forEach(value -> equipment.put(value.state().owner().subject(), value.state()));
    }
    @Override public CultivationOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, CultivationOwnerState.Change, CultivationOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(Grow.class, (state, command) -> {
                    var growth = CultivationGrowth.advance(bootstrap, state, command.tick(), surveys.get());
                    if (growth.isEmpty()) return Effect().reply(command.reply(), new Receipt(false, state));
                    return Effect().persist(growth.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(GrowthPresented.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(ObserveSurface.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(SurfacePresented.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(BeginSurfaceLoad.class, (state, command) -> {
                    var surface = state.surfaces().get(command.site());
                    var key = new SurfaceColumn(command.site(), command.column()); surfaceLoads.computeIfAbsent(key, ignored -> new HashSet<>()).add(command.reply());
                    if (surface != null && surface.loading().contains(command.column())) { resumeSurfaceLoads(state); return Effect().none(); }
                    var change = new CultivationOwnerState.SurfaceLoading(command.site(), command.column()); change.apply(state);
                    return Effect().persist(change).thenRun(this::publishAndResume);
                })
                .onCommand(ObserveCell.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(WorkCompleted.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != CultivationJob.Phase.EFFECT || job.work().orElseThrow().completed().isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(job.phase(), job.toolRequest(), Optional.of(job.work().orElseThrow().finish(command.completion())), job.stock(), job.delivery(), job.release(), command.tick());
                    return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(WorkCancelled.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != CultivationJob.Phase.EFFECT || job.work().orElseThrow().completed().isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(CultivationJob.Phase.WORK, Optional.empty(), Optional.of(job.work().orElseThrow().retryUnused()), job.stock(), job.delivery(), Optional.empty(), command.tick());
                    return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(NativeAcknowledged.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != CultivationJob.Phase.ACKNOWLEDGE) return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), job.stock(), job.delivery(), Optional.empty(), command.tick());
                    return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(ProcessGrant.class, (state, command) -> {
                    var job = state.jobs().get(command.actor());
                    processGrants.entrySet().removeIf(entry -> !state.jobs().containsKey(entry.getKey())
                            || !state.jobs().get(entry.getKey()).id().equals(entry.getValue().visit()));
                    var prior = processGrants.get(command.actor());
                    if (!processControlled || job == null || !job.id().equals(command.grant().visit())
                            || prior != null && (command.grant().step() < prior.step()
                                || command.grant().step() == prior.step() && !command.grant().equals(prior)))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    processGrants.put(command.actor(), command.grant());
                    return Effect().reply(command.reply(), new Receipt(true, state));
                })
                .onCommand(ReviewWork.class, (state, command) -> reviewWorks(state, List.of(command.input()), command.reply()))
                .onCommand(ReviewWorks.class, (state, command) -> reviewWorks(state, command.inputs(), command.reply()))
                .onCommand(StockChanged.class, (state, command) -> {
                    var next = command.publication();
                    if (!next.owner().subject().equals(state.owner().subject()) || !next.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign farmer stock publication");
                    if (stock == null || stock.revision() < next.revision()) stock = next;
                    resume(state); return Effect().none();
                })
                .onCommand(StockDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE); return Effect().none(); }
                    if (command.receipt().status() != PersistentResourceStock.Status.REFUSED) sent.add(command.request());
                    else {
                        var job = state.jobs().values().stream().filter(value -> value.stock().filter(use -> use.request().equals(command.request())).isPresent()).findFirst().orElse(null);
                        if (job != null && command.request() instanceof ResourceStockChange.Borrow) {
                            var next = job.transition(job.phase(), job.toolRequest(), job.work(), Optional.empty(), job.delivery(), job.release(), job.changedAt());
                            return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                        if (job != null && (command.request() instanceof ResourceStockColdChange.Transfer || command.request() instanceof ResourceStockChange.Prepared)
                                && command.receipt().state().pending().values().stream().noneMatch(value -> value.request().equals(command.request()))) {
                            var access = job.stock().orElseThrow().access();
                            var released = new CultivationJob.Stock(new ResourceStockChange.Release(access.target(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
                            var next = job.transition(CultivationJob.Phase.SELECT_CELL, job.toolRequest(), Optional.empty(), Optional.of(released), Optional.empty(), job.release(), job.changedAt());
                            return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                        throw new IllegalStateException("retained farmer stock consequence was rejected: " + command.request().getClass().getSimpleName());
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(ToolRegistered.class, (state, command) -> {
                    if (command.owner().kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !command.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign field tool peer");
                    var peer = new ToolPeer(command.owner(), command.actor()); var old = tools.putIfAbsent(command.owner().subject(), peer);
                    if (old != null && !old.equals(peer)) throw new IllegalArgumentException("field tool peer changed its owner address");
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var next = command.publication(); var actor = next.state().owner().subject(); var old = authorities.get(actor);
                    if (!residents.containsKey(actor) || !next.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign farmer authority publication");
                    if (old == null || old.sequence() < next.sequence()) authorities.put(actor, next);
                    resume(state); return Effect().none();
                })
                .onCommand(ToolChanged.class, (state, command) -> {
                    var next = command.publication().state(); var old = equipment.get(next.owner().subject());
                    if (!tools.containsKey(next.owner().subject())) throw new IllegalArgumentException("undeclared farmer equipment publication");
                    if (old == null || old.revision() < next.revision()) equipment.put(next.owner().subject(), next);
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE); return Effect().none(); }
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED) {
                        var actor = command.request().target().subject(); var job = state.jobs().get(actor);
                        if (job != null && job.phase() == CultivationJob.Phase.ADMITTING && job.admission().equals(command.request()))
                            return Effect().persist(new CultivationOwnerState.JobChanged(actor, Optional.of(job), Optional.empty())).thenRun(this::publishAndResume);
                    } else sent.add(command.request());
                    resume(state); return Effect().none();
                })
                .onCommand(ToolDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE); return Effect().none(); }
                    if (command.receipt().status() != PersistentExactEquipment.Status.REJECTED) sent.add(command.request());
                    else {
                        var job = state.jobs().values().stream().filter(value -> value.toolRequest().equals(Optional.of(command.request()))).findFirst().orElse(null);
                        if (job != null) {
                            var phase = command.request() instanceof ExactEquipmentChange.Reserve ? CultivationJob.Phase.CLEARING
                                    : job.phase() == CultivationJob.Phase.RETURN_TOOL ? CultivationJob.Phase.TO_RETURN_TOOL : CultivationJob.Phase.TO_TOOL;
                            var next = job.transition(phase, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), job.changedAt());
                            return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(CheckpointDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE);
                    else sent.add(command.request());
                    resume(state); return Effect().none();
                })
                .onCommand(WorkRetry.class, (state, command) -> {
                    workRetryQueued = false;
                    for (var job : state.jobs().values()) if (readyToAdopt(job)) {
                        var growth = CultivationGrowth.advance(bootstrap, state, job.changedAt(), surveys.get());
                        if (growth.isPresent()) return Effect().persist(growth.orElseThrow()).thenRun(this::publishAndResume).thenRun(next -> queueWorkRetry());
                        return Effect().persist(new CultivationOwnerState.CellApplied(job, job.changedAt())).thenRun(next -> { CultivationActivityTrace.applied(traceScope,job,next.revision()); publishAndResume(next); });
                    }
                    for (var job : state.jobs().values()) if (job.phase() == CultivationJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().source().access()==CultivationJob.Source.Access.DETACHED) {
                        var stock = job.stock().map(use -> new CultivationJob.Stock(new ResourceStockChange.Release(use.access().target(),
                                new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, use.access().operation().sequence() + 1), use.access())));
                        var next = job.transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), stock, Optional.empty(), Optional.empty(), job.changedAt());
                        return Effect().persist(new CultivationOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                    }
                    var settlements = peerSettlements(state);
                    if (!settlements.isEmpty()) return Effect().persist(settlements).thenRun(next -> {
                        for (var change : settlements) {
                            var job = change.expected().orElseThrow();
                            ActivityTrace.record(traceScope, job.admission().successor(), "field-peer", ActivityTrace.Kind.EVENT,
                                    "SETTLED", job.phase().name(), job.id().value() + "/" + next.revision(), Math.max(traceTick, job.changedAt()), next.revision(), "",
                                    Map.of("nextPhase", change.next().map(value -> value.phase().name()).orElse("CLOSED")));
                        }
                        publishAndResume(next);
                    });
                    resume(state); return Effect().none();
                })
                .onCommand(Select.class, (state, command) -> {
                    if (state.landRevision() != command.expectedLandRevision() || state.pending().isPresent()) return Effect().reply(command.reply(), new Receipt(false, state));
                    CultivationOwnerState.Change change;
                    try { change = state.select(command.base(), command.selected(), command.nextReviewTick()); change.apply(state); }
                    catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(Offer.class, (state, command) -> {
                    if (state.landRevision() != command.expectedLandRevision() || state.pending().isPresent()) return Effect().reply(command.reply(), new Receipt(false, state));
                    CultivationOwnerState.Change change;
                    try { change = state.propose(command.base(), command.proposed(), command.request(), command.nextReviewTick()); change.apply(state); }
                    catch (IllegalArgumentException unavailable) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(Delivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.pending().equals(Optional.of(command.request()))) return Effect().none();
                    if (command.failure() == null && command.receipt().accepted() && landLoadPending(state, command.request())) { deferredLand = command; return Effect().none(); }
                    deferredLand = null; delivering = null;
                    if (command.failure() != null) {
                        context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), Retry.INSTANCE); return Effect().none();
                    }
                    var change = state.landAnswered(command.receipt().accepted(), command.receipt().state());
                    return Effect().persist(change).thenRun(this::publishAndResume);
                })
                .onCommand(Retry.class, (state, command) -> { resume(state); return Effect().none(); }).build();
    }
    private void publishAndResume(CultivationOwnerState state) { publications.tell(new Projection(state.revision(), state, lifetime)); CultivationActivityTrace.state(traceScope,state,traceTick); resume(state); }
    private void resumeSurfaceLoads(CultivationOwnerState state) {
        var ready = new ArrayList<SurfaceColumn>();
        surfaceLoads.forEach((key, replies) -> {
            boolean effect = state.jobs().values().stream().filter(job -> job.site().equals(key.site()) && job.phase() == CultivationJob.Phase.EFFECT)
                    .flatMap(job -> job.work().stream()).anyMatch(work -> (work.execution().flatMap(CultivationJob.Execution::cold).isPresent() || work.completed().isPresent())
                            && ResourceFieldPhysicalSurface.chunkOf(work.cell()).equals(key.column()));
            if (!effect) { replies.forEach(reply -> reply.tell(new Receipt(true, state))); ready.add(key); }
        });
        ready.forEach(surfaceLoads::remove);
    }
    private static boolean landLoadPending(CultivationOwnerState state, CultivationOwnerState.PendingLand proposal) {
        return state.surfaces().entrySet().stream().anyMatch(entry -> !entry.getValue().loading().isEmpty()
                && !state.fields().cycle(entry.getKey()).layout().equals(proposal.proposed().cycle(entry.getKey()).layout()));
    }
    private void resume(CultivationOwnerState state) {
        resumeSurfaceLoads(state);
        if (deferredLand != null && !landLoadPending(state, deferredLand.request())) { var ready = deferredLand; deferredLand = null; context.getSelf().tell(ready); }
        resumeWork(state);
        var pending = state.pending().orElse(null); if (pending == null || pending.equals(delivering)) return;
        delivering = pending;
        context.pipeToSelf(AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land,
                reply -> new PersistentLandUse.Admit(pending.request(), reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                (receipt, failure) -> new Delivered(lifetime, pending, receipt, failure));
    }
    private void queueWorkRetry() {
        if (!workRetryQueued) { workRetryQueued = true; context.getSelf().tell(WorkRetry.INSTANCE); }
    }
    private Optional<CultivationOwnerState.JobChanged> peerSettlement(CultivationOwnerState state, CultivationJob job) {
        var authority = authorities.get(job.actor()); var tool = equipment.get(job.toolClaim().target().subject());
        if (authority == null || tool == null || stock == null) return Optional.empty();
        return CultivationWorkReview.settlePeers(state, job, authority.state(), tool, stock, Math.max(traceTick, job.changedAt()));
    }
    private List<CultivationOwnerState.JobChanged> peerSettlements(CultivationOwnerState state) {
        var changes = new ArrayList<CultivationOwnerState.JobChanged>();
        for (var job : state.jobs().values().stream().sorted(Comparator.comparing(CultivationJob::actor)).toList()) {
            var changed = peerSettlement(state, job);
            if (changed.isPresent()) { state = changed.orElseThrow().apply(state); changes.add(changed.orElseThrow()); }
        }
        return List.copyOf(changes);
    }
    private void resumeWork(CultivationOwnerState state) {
        var retained = new HashSet<Object>();
        for (var job : state.jobs().values()) {
            if (job.phase() == CultivationJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().source().access()==CultivationJob.Source.Access.DETACHED) queueWorkRetry();
            var view = authorities.get(job.actor());
            ResidentAuthorityChange resuming = view == null || job.toolRequest().isPresent() || job.stock().isPresent()
                    || job.work().filter(value -> value.execution().isPresent() || value.progress().running()).isPresent() ? null
                    : view.state().resumption(state.owner(), job.admission().successor()).orElse(null);
            ResidentAuthorityChange authority = resuming != null ? resuming : job.phase() == CultivationJob.Phase.ADMITTING ? job.admission()
                    : job.phase() == CultivationJob.Phase.RELEASING ? job.release().orElseThrow() : null;
            if (authority != null) {
                var request = authority; retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    sending.add(request); var peer = residents.get(job.actor());
                    if (peer == null) throw new IllegalStateException("farmer lost its declared resident authority peer");
                    context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peer,
                            reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new AuthorityDelivered(lifetime, request, receipt, failure));
                }
            }
            var work = job.work().flatMap(CultivationJob.CellWork::completed).orElse(null);
            if (job.phase() == CultivationJob.Phase.EFFECT && work != null) {
                if (readyToAdopt(job)) queueWorkRetry();
            }
            var stockDelivery = job.phase() == CultivationJob.Phase.EFFECT && work != null && work.output().isPresent()
                    ? work.output().map(value -> (ResourceStockChange) value) : job.stock().map(CultivationJob.Stock::request);
            stockDelivery.ifPresent(request -> {
                retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    sending.add(request);
                    context.pipeToSelf(AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stockPeer,
                            reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new StockDelivered(lifetime, request, receipt, failure));
                }
            });
            var toolConsequence = work == null ? Optional.<ExactEquipmentChange>empty() : work.tool().map(value -> value);
            var toolDelivery = job.toolRequest().or(() -> job.phase() == CultivationJob.Phase.EFFECT ? toolConsequence : Optional.empty());
            toolDelivery.ifPresent(request -> {
                retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    var peer = tools.get(request.target().subject());
                    if (peer == null || !peer.owner().equals(request.target())) throw new IllegalStateException("farmer lost its declared exact tool peer");
                    sending.add(request);
                    context.pipeToSelf(AskPattern.<PersistentExactEquipment.Command, PersistentExactEquipment.Receipt>ask(peer.actor(),
                            reply -> new PersistentExactEquipment.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new ToolDelivered(lifetime, request, receipt, failure));
                }
            });
        }
        for (var publication : authorities.values()) {
            var current = publication.state(); var pending = current.pending().orElse(null); var job = state.jobs().get(current.owner().subject());
            if (pending == null || job == null || job.toolRequest().isPresent() || job.stock().isPresent()
                    || job.work().filter(work -> work.execution().isPresent() || work.progress().running()).isPresent()) continue;
            var tool = equipment.get(job.toolClaim().target().subject()); if (tool == null || tool.nativePending()) continue;
            var parties = new ArrayList<ResidentAuthorityChange.Party>();
            if (current.current().filter(value -> value.controller().equals(state.owner())).isPresent()) parties.add(ResidentAuthorityChange.Party.ACTIVITY);
            if (pending.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.RESUME && job.admission().equals(acquire)
                    && current.continuations().stream().anyMatch(value -> value.controller().equals(state.owner()) && acquire.continuation().equals(Optional.of(value.execution()))))
                parties.add(ResidentAuthorityChange.Party.RESUMING_ACTIVITY);
            for (var party : parties) {
                var checkpoint = new ResidentAuthorityChange.Checkpoint(pending.change(), party, state.owner()); retained.add(checkpoint);
                if (!sending.contains(checkpoint) && !sent.contains(checkpoint)) {
                    sending.add(checkpoint);
                    context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(residents.get(job.actor()),
                            reply -> new PersistentResidentAuthority.Checkpoint(checkpoint, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new CheckpointDelivered(lifetime, checkpoint, receipt, failure));
                }
            }
        }
        sent.retainAll(retained);
        if (state.jobs().values().stream().anyMatch(job -> peerSettlement(state, job).isPresent())) queueWorkRetry();
    }
    private boolean readyToAdopt(CultivationJob job) {
        if (job.phase() != CultivationJob.Phase.EFFECT) return false;
        var completed = job.work().flatMap(CultivationJob.CellWork::completed).orElse(null);
        if (completed == null || completed.output().filter(request -> stock == null || !stock.accepted(request)).isPresent()) return false;
        return completed.tool().map(request -> Optional.ofNullable(equipment.get(request.target().subject()))
                .flatMap(ExactEquipmentState::lastWork).equals(Optional.of(request))).orElse(true);
    }
    private Effect<CultivationOwnerState.Change, CultivationOwnerState> reviewWorks(CultivationOwnerState state,
            List<CultivationWorkReview.Input> inputs, ActorRef<Receipt> reply) {
        long tick = inputs.stream().mapToLong(CultivationWorkReview.Input::tick).max().orElseThrow(); traceTick = Math.max(traceTick, tick);
        var growth = CultivationGrowth.advance(bootstrap, state, tick, surveys.get());
        if (growth.isPresent()) return Effect().persist(growth.orElseThrow()).thenRun(this::publishAndResume)
                .thenRun(next -> context.getSelf().tell(new ReviewWorks(inputs, reply)));
        var decisions = CultivationWorkReview.batch(state, rules, inputs, input -> {
            var job = state.jobs().get(input.actor()); var grant = processGrants.get(input.actor());
            return !processControlled ? CultivationProcessControl.Operation.LOCAL
                    : job != null && grant != null && grant.visit().equals(job.id()) ? grant.operation() : CultivationProcessControl.Operation.WAIT;
        });
        var accepted = new HashMap<SubjectId, Boolean>();
        decisions.forEach(value -> accepted.put(value.input().actor(), value.disposition() == CultivationWorkReview.Disposition.ACCEPTED));
        var changes = decisions.stream().flatMap(value -> value.change().stream()).map(value -> (CultivationOwnerState.Change) value).toList();
        Runnable trace = () -> decisions.forEach(value -> CultivationActivityTrace.decision(traceScope, value.before(), value.input(), value.control(), value.disposition().name()));
        if (changes.isEmpty()) { trace.run(); resume(state); return Effect().reply(reply, new Receipt(false, state, accepted)); }
        return Effect().persist(changes).thenRun(next -> { trace.run(); publishAndResume(next); })
                .thenReply(reply, next -> new Receipt(true, next, accepted));
    }
    @Override public EventHandler<CultivationOwnerState, CultivationOwnerState.Change> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<CultivationOwnerState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return RetentionCriteria.snapshotEvery(32, 2); }
    @Override public EventAdapter<CultivationOwnerState.Change, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(CultivationOwnerState.Change value) { return CultivationOwnerCodec.event(value); }
            public String manifest(CultivationOwnerState.Change value) { return ""; }
            public EventSeq<CultivationOwnerState.Change> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(CultivationOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<CultivationOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(CultivationOwnerState state) { return CultivationOwnerCodec.snapshot(state); }
            public CultivationOwnerState fromJournal(Object bytes) { return CultivationOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
