package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ExtractionOwnerCodec;
import java.time.Duration;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.MiningActivityTrace;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Home-owned mine continuation. Shared land admission waits in messages;
 * source generations and native-load freezes remain this owner's state. */
public final class PersistentExtraction extends EventSourcedBehavior<PersistentExtraction.Command, ExtractionOwnerState.Change, ExtractionOwnerState> {
    public sealed interface Command permits OwnerStop, Read, Offer, Capture, BeginLoad, Presented, Delivered, Retry, ReviewWork, ToolRegistered, AuthorityChanged, ToolChanged, StockChanged,
            AuthorityDelivered, ToolDelivered, StockDelivered, CheckpointDelivered, WorkRetry, WorkCompleted, WorkCancelled, NativeAcknowledged, ObserveBlock, ReclassifySoil { }
    public record WorkCompleted(MiningJob expected, MiningJob.Completion completion, long tick, ActorRef<Receipt> reply) implements Command { }
    public record WorkCancelled(MiningJob expected, long tick, ActorRef<Receipt> reply) implements Command { }
    public record NativeAcknowledged(MiningJob expected, long tick, ActorRef<Receipt> reply) implements Command { }
    public record ReviewWork(MiningWorkReview.Input input, ActorRef<Receipt> reply) implements Command { }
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
    public record ObserveBlock(ExtractionOwnerState.BlockObserved observation, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Offer(Map<SubjectId, ExtractionSite> expectedDeclarations, ExtractionOwnerState.Pending proposal, long nextReviewTick, ActorRef<Receipt> reply) implements Command {
        public Offer { expectedDeclarations = Map.copyOf(expectedDeclarations); }
    }
    public record ReclassifySoil(ExtractionOwnerState.Source expected, ActorRef<Receipt> reply) implements Command { }
    public record Capture(ExtractionOwnerState.SourceCaptured observation, ActorRef<Receipt> reply) implements Command { }
    public record BeginLoad(SubjectId site, ExtractionRegion column, ActorRef<Receipt> reply) implements Command { }
    public record Presented(ExtractionOwnerState.SourcePresented observation, ActorRef<Receipt> reply) implements Command { }
    private record Delivered(UUID lifetime, ExtractionOwnerState.Pending expected, PersistentLandUse.Receipt receipt, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, ExtractionOwnerState state) { }
    public record Projection(long sequence, ExtractionOwnerState state) { }
    private final ActorContext<Command> context;
    private final ExtractionOwnerState initial;
    private final ActorRef<PersistentLandUse.Command> land;
    private final ActorRef<Projection> publications;
    private final UUID lifetime = UUID.randomUUID();
    private final Map<SubjectId, ActorRef<PersistentResidentAuthority.Command>> residents;
    private final Map<SubjectId, ToolPeer> tools;
    private final Map<SubjectId, PersistentResidentAuthority.Projection> authorities = new HashMap<>();
    private final Map<SubjectId, ExactEquipmentState> equipment = new HashMap<>();
    private final ActorRef<PersistentResourceStock.Command> stockPeer;
    private ResourceStockState stock;
    private final Set<Object> sending = new HashSet<>(), sent = new HashSet<>();
    private final FrontierRuleset rules;
    private final ActivityTrace.Scope traceScope;
    private long traceTick = -1;
    private ExtractionOwnerState.Pending delivering;
    private record SourceColumn(SubjectId site, ExtractionRegion column) { }
    private final Map<SourceColumn, Set<ActorRef<Receipt>>> sourceLoads = new HashMap<>();
    public static Behavior<Command> create(UUID incarnation, ExtractionOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierRuleset rules, Peers peers, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentExtraction(context, incarnation, initial, land, rules, peers, publications));
    }
    private PersistentExtraction(ActorContext<Command> context, UUID incarnation, ExtractionOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierRuleset rules, Peers peers, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.EXTRACTION), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        traceScope = new ActivityTrace.Scope(incarnation, initial.owner().world(), initial.owner().subject());
        this.context = context; this.initial = initial; this.land = Objects.requireNonNull(land); this.publications = publications; this.rules = rules;
        this.residents = peers.residents(); this.tools = new HashMap<>(peers.tools()); stockPeer = peers.stock(); stock = peers.stockView().orElse(null);
        peers.authorityViews().forEach(value -> authorities.put(value.state().owner().subject(), value));
        peers.toolViews().forEach(value -> equipment.put(value.state().owner().subject(), value.state()));
    }
    @Override public ExtractionOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, ExtractionOwnerState.Change, ExtractionOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(WorkCompleted.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != MiningJob.Phase.EFFECT || job.work().orElseThrow().completed().isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(job.phase(), job.toolRequest(), Optional.of(job.work().orElseThrow().finish(command.completion())), job.stock(), job.delivery(), job.release(), command.tick());
                    return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(WorkCancelled.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != MiningJob.Phase.EFFECT || job.work().orElseThrow().completed().isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.empty(), job.stock().flatMap(MiningWorkReview::release), Optional.empty(), Optional.empty(), command.tick());
                    return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(NativeAcknowledged.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != MiningJob.Phase.ACKNOWLEDGE) return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = acknowledged(state, job, command.tick());
                    return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(ReviewWork.class, (state, command) -> {
                    traceTick = Math.max(traceTick, command.input().tick());
                    Optional<ExtractionOwnerState.JobChanged> changed;
                    try { changed = MiningWorkReview.review(state, rules, command.input()); if (changed.isPresent()) changed.orElseThrow().apply(state); }
                    catch (IllegalArgumentException overtaken) {
                        MiningActivityTrace.decision(traceScope, state, command.input(), "OVERTAKEN");
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    }
                    MiningActivityTrace.decision(traceScope, state, command.input(), changed.isPresent() ? "PROPOSED" : "UNCHANGED");
                    if (changed.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(changed.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(StockChanged.class, (state, command) -> {
                    var next = command.publication();
                    if (!next.owner().subject().equals(state.owner().subject()) || !next.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign mining stock publication");
                    if (stock == null || stock.revision() < next.revision()) stock = next;
                    resume(state); return Effect().none();
                })
                .onCommand(StockDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE); return Effect().none(); }
                    if (command.receipt().status() != PersistentResourceStock.Status.REFUSED) sent.add(command.request());
                    else {
                        var job = state.jobs().values().stream().filter(value -> value.stock().filter(use -> use.equals(command.request())).isPresent()).findFirst().orElse(null);
                        if (job != null && command.request() instanceof ResourceStockChange.Borrow) {
                            var next = job.transition(job.phase(), job.toolRequest(), job.work(), Optional.empty(), job.delivery(), job.release(), job.changedAt());
                            return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                        if (job != null && command.request() instanceof ResourceStockColdChange.Transfer) {
                            var access = MiningJob.access(job.stock().orElseThrow());
                            var released = new ResourceStockChange.Release(access.target(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access);
                            var next = job.transition(MiningJob.Phase.DRAIN, job.toolRequest(), Optional.empty(), Optional.of(released), Optional.empty(), job.release(), job.changedAt());
                            return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                        throw new IllegalStateException("retained mining stock consequence was rejected: " + command.request().getClass().getSimpleName());
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(ToolRegistered.class, (state, command) -> {
                    if (command.owner().kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !command.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign mine tool peer");
                    var peer = new ToolPeer(command.owner(), command.actor()); var old = tools.putIfAbsent(command.owner().subject(), peer);
                    if (old != null && !old.equals(peer)) throw new IllegalArgumentException("mine tool peer changed its owner address");
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var next = command.publication(); var actor = next.state().owner().subject(); var old = authorities.get(actor);
                    if (!residents.containsKey(actor) || !next.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign mining authority publication");
                    if (old == null || old.sequence() < next.sequence()) authorities.put(actor, next);
                    resume(state); return Effect().none();
                })
                .onCommand(ToolChanged.class, (state, command) -> {
                    var next = command.publication().state(); var old = equipment.get(next.owner().subject());
                    if (!tools.containsKey(next.owner().subject())) throw new IllegalArgumentException("undeclared mining equipment publication");
                    if (old == null || old.revision() < next.revision()) equipment.put(next.owner().subject(), next);
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE); return Effect().none(); }
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED) {
                        var actor = command.request().target().subject(); var job = state.jobs().get(actor);
                        if (job != null && job.phase() == MiningJob.Phase.ADMITTING && job.admission().equals(command.request()))
                            return Effect().persist(new ExtractionOwnerState.JobChanged(actor, Optional.of(job), Optional.empty())).thenRun(this::publishAndResume);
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
                            var phase = command.request() instanceof ExactEquipmentChange.Reserve ? MiningJob.Phase.CLEARING
                                    : job.phase() == MiningJob.Phase.RETURN_TOOL ? MiningJob.Phase.TO_RETURN_TOOL : MiningJob.Phase.TO_TOOL;
                            var next = job.transition(phase, Optional.empty(), phase == MiningJob.Phase.CLEARING ? Optional.empty() : job.work(), job.stock(), Optional.empty(), Optional.empty(), job.changedAt());
                            return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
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
                    for (var job : state.jobs().values()) if (readyToAdopt(job)) {
                        return Effect().persist(new ExtractionOwnerState.ChildApplied(job, job.changedAt())).thenRun(next -> { MiningActivityTrace.applied(traceScope, job, next.revision()); publishAndResume(next); });
                    }
                    for (var job : state.jobs().values()) if (job.phase() == MiningJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().cold().isPresent()) {
                        var next = acknowledged(state, job, job.changedAt());
                        return Effect().persist(new ExtractionOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(Offer.class, (state, command) -> {
                    var policy = rules.extraction().nativeSources().orElseThrow();
                    if (command.proposal().predecessor().isEmpty() && state.sources().size() >= policy.maximumSitesPerSettlement()
                            || command.proposal().site().layout().cells().size() > policy.maximumCellsPerSite()) return Effect().reply(command.reply(), new Receipt(false, state));
                    ExtractionOwnerState.Offered change;
                    try { change = state.offer(command.expectedDeclarations(), command.proposal(), command.nextReviewTick()); }
                    catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(ObserveBlock.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(ReclassifySoil.class, (state, command) -> {
                    if (!command.expected().equals(state.sources().get(command.expected().deposit().site().id())))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var change = ExtractionOwnerState.reclassifySoil(command.expected(), rules.extraction());
                    if (change.isEmpty()) return Effect().reply(command.reply(), new Receipt(true, state));
                    try { change.orElseThrow().apply(state); } catch (IllegalArgumentException busy) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change.orElseThrow()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Capture.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(BeginLoad.class, (state, command) -> {
                    var source = state.sources().get(command.site());
                    if (source == null) return Effect().reply(command.reply(), new Receipt(false, state));
                    var key = new SourceColumn(command.site(), command.column()); sourceLoads.computeIfAbsent(key, ignored -> new HashSet<>()).add(command.reply());
                    if (source.surface().filter(value -> value.loading().contains(command.column())).isPresent()) { resumeSourceLoads(state); return Effect().none(); }
                    var change = new ExtractionOwnerState.SourceLoading(source, command.column()); change.apply(state);
                    return Effect().persist(change).thenRun(this::publishAndResume);
                })
                .onCommand(Presented.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Delivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.pending().equals(Optional.of(command.expected()))) return Effect().none();
                    delivering = null;
                    if (command.error() != null) { context.scheduleOnce(Duration.ofMillis(50), context.getSelf(), Retry.INSTANCE); return Effect().none(); }
                    var expected = command.expected(); var rights = command.receipt().state().rights(); var grants = Set.<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Grant>of();
                    if (command.receipt().accepted()) {
                        grants = rights.operations().getOrDefault(expected.operation(), Set.of());
                        if (!command.receipt().state().owner().world().equals(state.owner().world())
                                || !surveyEvidence(expected, command.receipt().state())
                                || !grants.stream().map(io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Grant::area).collect(java.util.stream.Collectors.toSet()).equals(expected.areas().keySet())
                                || expected.areas().entrySet().stream().anyMatch(entry -> !entry.getValue().equals(rights.areas().get(entry.getKey())))
                                || grants.stream().anyMatch(value -> !value.holder().equals(state.owner().subject()) || !value.equals(rights.grants().get(value.area()))))
                            throw new IllegalStateException("mining land reply lost its exact shared grants or operation");
                    }
                    return Effect().persist(new ExtractionOwnerState.LandAnswered(expected, grants, state.nextReviewTick())).thenRun(this::publishAndResume);
                })
                .onCommand(Retry.class, (state, ignored) -> { resume(state); return Effect().none(); }).build();
    }
    private static boolean surveyEvidence(ExtractionOwnerState.Pending pending, LandUseOwnerState land) {
        var origin = (io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionOrigin.Surveyed) pending.site().origin();
        if (origin.sampledBlock().isEmpty()) return true;
        var source = origin.target().source();
        var region = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(source.x() >> 4, source.z() >> 4);
        var terrain = land.surveys().get(region);
        return terrain != null && terrain.sha256().equals(origin.terrainSha256())
                && terrain.cellAt(source).flatMap(value -> value.observedState())
                    .map(block -> new io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block(block.kind(), block.properties()))
                    .equals(origin.sampledBlock());
    }
    private void publishAndResume(ExtractionOwnerState state) { publications.tell(new Projection(state.revision(), state)); MiningActivityTrace.state(traceScope, state, traceTick); resume(state); }
    private void resumeSourceLoads(ExtractionOwnerState state) {
        var completed = new ArrayList<SourceColumn>();
        sourceLoads.forEach((key, replies) -> {
            boolean pending = state.jobs().values().stream().filter(job -> job.phase() == MiningJob.Phase.EFFECT)
                    .flatMap(job -> job.work().stream()).anyMatch(work -> work.site().equals(key.site())
                        && (work.execution().flatMap(MiningJob.Execution::cold).isPresent() || work.completed().isPresent()));
            if (!pending) { replies.forEach(reply -> reply.tell(new Receipt(true, state))); completed.add(key); }
        });
        completed.forEach(sourceLoads::remove);
    }
    private MiningJob acknowledged(ExtractionOwnerState state, MiningJob job, long tick) {
        var prior = job.work().orElseThrow(); var source = state.sources().get(prior.site()); var tool = equipment.get(job.toolClaim().target().subject());
        if (source != null && tool != null && !tool.retired() && !tool.nativePending() && tool.reservation().equals(Optional.of(job.toolClaim()))) {
            boolean freePocket = prior.execution().orElseThrow().cargo().isEmpty() && stock != null
                    && ActorConsumables.freePocket(stock.resources(), job.actor()).isPresent();
            var cell = OwnedMiningWork.followingCut(rules, prior, source, tool.item(), freePocket);
            if (cell.isPresent()) {
                var work = MiningJob.prepare(source, cell.orElseThrow(), job.admission().successor(), job.id(), rules, tick);
                // Finish output already workable at this contact, then make
                // it available before travelling to another face. Retain only
                // the next unpaid cut while the existing cargo is deposited.
                boolean sameVisit = prior.execution().orElseThrow().cargo().isEmpty() || prior.station().equals(work.station());
                return job.transition(sameVisit ? MiningJob.Phase.TO_FACE : MiningJob.Phase.DRAIN,
                        Optional.empty(), Optional.of(work), job.stock().flatMap(MiningWorkReview::release), Optional.empty(), Optional.empty(), tick);
            }
        }
        return job.transition(MiningJob.Phase.DRAIN, Optional.empty(), Optional.empty(),
                job.stock().flatMap(MiningWorkReview::release), Optional.empty(), Optional.empty(), tick);
    }
    private void resume(ExtractionOwnerState state) {
        resumeSourceLoads(state); resumeWork(state);
        var pending = state.pending().orElse(null); if (pending == null || pending.equals(delivering)) return;
        delivering = pending;
        context.pipeToSelf(AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land, reply -> new PersistentLandUse.Admit(pending.request(), reply),
                Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new Delivered(lifetime, pending, receipt, error));
    }
    private void resumeWork(ExtractionOwnerState state) {
        var retained = new HashSet<Object>();
        for (var job : state.jobs().values()) {
            if (job.phase() == MiningJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().cold().isPresent()) context.getSelf().tell(WorkRetry.INSTANCE);
            var view = authorities.get(job.actor());
            ResidentAuthorityChange resuming = view == null || job.toolRequest().isPresent() || job.stock().isPresent()
                    || job.work().filter(value -> value.execution().isPresent() || value.progress().running()).isPresent() ? null
                    : view.state().resumption(state.owner(), job.admission().successor()).orElse(null);
            ResidentAuthorityChange authority = resuming != null ? resuming : job.phase() == MiningJob.Phase.ADMITTING ? job.admission()
                    : job.phase() == MiningJob.Phase.RELEASING ? job.release().orElseThrow() : null;
            if (authority != null) {
                var request = authority; retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    sending.add(request); var peer = residents.get(job.actor());
                    if (peer == null) throw new IllegalStateException("mining lost its declared resident authority peer");
                    context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peer,
                            reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new AuthorityDelivered(lifetime, request, receipt, failure));
                }
            }
            var work = job.work().flatMap(MiningJob.Work::completed).orElse(null);
            if (job.phase() == MiningJob.Phase.EFFECT && work != null) {
                if (readyToAdopt(job)) context.getSelf().tell(WorkRetry.INSTANCE);
            }
            var stockDelivery = job.phase() == MiningJob.Phase.EFFECT && work != null
                    ? work.output().map(value -> (ResourceStockChange) value) : job.stock();
            stockDelivery.ifPresent(request -> {
                retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    sending.add(request);
                    context.pipeToSelf(AskPattern.<PersistentResourceStock.Command, PersistentResourceStock.Receipt>ask(stockPeer,
                            reply -> new PersistentResourceStock.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new StockDelivered(lifetime, request, receipt, failure));
                }
            });
            var toolConsequence = work == null ? Optional.<ExactEquipmentChange>empty() : Optional.<ExactEquipmentChange>of(work.tool());
            var toolDelivery = job.toolRequest().or(() -> job.phase() == MiningJob.Phase.EFFECT ? toolConsequence : Optional.empty());
            toolDelivery.ifPresent(request -> {
                retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    var peer = tools.get(request.target().subject());
                    if (peer == null || !peer.owner().equals(request.target())) throw new IllegalStateException("mining lost its declared exact tool peer");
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
    }
    private boolean readyToAdopt(MiningJob job) {
        if (job.phase() != MiningJob.Phase.EFFECT) return false;
        var completed = job.work().flatMap(MiningJob.Work::completed).orElse(null);
        if (completed == null || completed.output().filter(value -> stock == null || !stock.accepted(value)).isPresent()) return false;
        return Optional.ofNullable(equipment.get(completed.tool().target().subject())).flatMap(ExactEquipmentState::lastWork).equals(Optional.of(completed.tool()));
    }
    @Override public EventHandler<ExtractionOwnerState, ExtractionOwnerState.Change> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<ExtractionOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(64); }
    @Override public EventAdapter<ExtractionOwnerState.Change, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(ExtractionOwnerState.Change value) { return ExtractionOwnerCodec.event(value); }
            public String manifest(ExtractionOwnerState.Change value) { return ""; }
            public EventSeq<ExtractionOwnerState.Change> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(ExtractionOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<ExtractionOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(ExtractionOwnerState state) { return ExtractionOwnerCodec.snapshot(state); }
            public ExtractionOwnerState fromJournal(Object bytes) { return ExtractionOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
