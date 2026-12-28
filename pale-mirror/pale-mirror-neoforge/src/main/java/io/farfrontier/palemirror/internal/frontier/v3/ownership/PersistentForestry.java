package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Home-owned forest continuation. Shared land admission waits in messages;
 * source generations and native-load freezes remain this owner's state. */
public final class PersistentForestry extends EventSourcedBehavior<PersistentForestry.Command, ForestryOwnerState.Change, ForestryOwnerState> {
    public sealed interface Command permits OwnerStop, Read, Offer, Capture, Grow, Tend, BeginLoad, Presented, Delivered, Retry, ReviewWork, ToolRegistered, AuthorityChanged, ToolChanged, StockChanged,
            AuthorityDelivered, ToolDelivered, StockDelivered, CheckpointDelivered, WorkRetry, WorkCompleted, WorkCancelled, NativeAcknowledged, ObserveLog { }
    public record WorkCompleted(ForestryJob expected, ForestryJob.Completion completion, long tick, ActorRef<Receipt> reply) implements Command { }
    public record WorkCancelled(ForestryJob expected, long tick, ActorRef<Receipt> reply) implements Command { }
    public record NativeAcknowledged(ForestryJob expected, long tick, ActorRef<Receipt> reply) implements Command { }
    public record ReviewWork(ForestryWorkReview.Input input, ActorRef<Receipt> reply) implements Command { }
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
    public record ObserveLog(ForestryOwnerState.LogObserved observation, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record Offer(ForestryOwnerState.Pending proposal, long nextReviewTick, ActorRef<Receipt> reply) implements Command { }
    public record Capture(ForestryOwnerState.SourceCaptured observation, ActorRef<Receipt> reply) implements Command { }
    public record Grow(ForestryOwnerState.Regrown growth, ActorRef<Receipt> reply) implements Command { }
    /** What already stands or no longer stands at a replanted site in the loaded world. */
    public record Tend(ForestryOwnerState.Change change, ActorRef<Receipt> reply) implements Command {
        public Tend {
            if (!(change instanceof ForestryOwnerState.SaplingsShown || change instanceof ForestryOwnerState.SaplingLost || change instanceof ForestryOwnerState.Fertilized
                    || change instanceof ForestryOwnerState.Regrown)) throw new IllegalArgumentException("tree care cannot change other forestry state");
        }
    }
    public record BeginLoad(TreeReference tree, ForestRegion column, ActorRef<Receipt> reply) implements Command { }
    public record Presented(ForestryOwnerState.SourcePresented observation, ActorRef<Receipt> reply) implements Command { }
    private record Delivered(UUID lifetime, ForestryOwnerState.Pending expected, PersistentLandUse.Receipt receipt, Throwable error) implements Command { }
    private enum Retry implements Command { INSTANCE }
    public record Receipt(boolean accepted, ForestryOwnerState state) { }
    public record Projection(long sequence, ForestryOwnerState state) { }
    private final ActorContext<Command> context;
    private final ForestryOwnerState initial;
    private final ActivityTrace.Scope traceScope;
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
    private final HusbandryGround ground;
    private ForestryOwnerState.Pending delivering;
    private record SourceColumn(TreeReference tree, ForestRegion column) { }
    private final Map<SourceColumn, Set<ActorRef<Receipt>>> sourceLoads = new HashMap<>();
    public static Behavior<Command> create(UUID incarnation, ForestryOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierRuleset rules, HusbandryGround ground, Peers peers, ActorRef<Projection> publications) {
        return Behaviors.setup(context -> new PersistentForestry(context, incarnation, initial, land, rules, ground, peers, publications));
    }
    private PersistentForestry(ActorContext<Command> context, UUID incarnation, ForestryOwnerState initial, ActorRef<PersistentLandUse.Command> land, FrontierRuleset rules, HusbandryGround ground, Peers peers, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.FORESTRY), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.traceScope = new ActivityTrace.Scope(incarnation, initial.owner().world(), initial.owner().subject());
        this.context = context; this.initial = initial; this.land = Objects.requireNonNull(land); this.publications = publications; this.rules = rules; this.ground = Objects.requireNonNull(ground);
        this.residents = peers.residents(); this.tools = new HashMap<>(peers.tools()); stockPeer = peers.stock(); stock = peers.stockView().orElse(null);
        peers.authorityViews().forEach(value -> authorities.put(value.state().owner().subject(), value));
        peers.toolViews().forEach(value -> equipment.put(value.state().owner().subject(), value.state()));
    }
    @Override public ForestryOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, ForestryOwnerState.Change, ForestryOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), new Receipt(true, state)))
                .onCommand(WorkCompleted.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != ForestryJob.Phase.EFFECT || job.work().orElseThrow().completed().isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(job.phase(), job.toolRequest(), Optional.of(job.work().orElseThrow().finish(command.completion())), job.stock(), job.delivery(), job.release(), command.tick());
                    return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(WorkCancelled.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != ForestryJob.Phase.EFFECT || job.work().orElseThrow().completed().isPresent())
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = job.transition(ForestryJob.Phase.DRAIN, Optional.empty(), Optional.empty(), job.stock().flatMap(ForestryWorkReview::release), Optional.empty(), Optional.empty(), command.tick());
                    return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(NativeAcknowledged.class, (state, command) -> {
                    var job = state.jobs().get(command.expected().actor());
                    if (!command.expected().equals(job) || job.phase() != ForestryJob.Phase.ACKNOWLEDGE) return Effect().reply(command.reply(), new Receipt(false, state));
                    var next = acknowledged(job, command.tick());
                    return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next)))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), value -> new Receipt(true, value));
                })
                .onCommand(ReviewWork.class, (state, command) -> {
                    Optional<ForestryOwnerState.JobChanged> changed;
                    try { changed = ForestryWorkReview.review(state, rules, command.input()); if (changed.isPresent()) changed.orElseThrow().apply(state); }
                    catch (IllegalArgumentException overtaken) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    if (changed.isEmpty()) { resume(state); return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(changed.orElseThrow()).thenRun(next -> {
                        traceChanged(command.input(), changed.orElseThrow(), next.revision());
                        publishAndResume(next);
                    }).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(StockChanged.class, (state, command) -> {
                    var next = command.publication();
                    if (!next.owner().subject().equals(state.owner().subject()) || !next.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign forestry stock publication");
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
                            return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                        if (job != null && command.request() instanceof ResourceStockColdChange.Transfer) {
                            var access = ForestryJob.access(job.stock().orElseThrow());
                            var released = new ResourceStockChange.Release(access.target(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access);
                            var next = job.transition(ForestryJob.Phase.DRAIN, job.toolRequest(), job.work(), Optional.of(released), Optional.empty(), job.release(), job.changedAt());
                            return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                        }
                        throw new IllegalStateException("retained forestry stock consequence was rejected: " + command.request().getClass().getSimpleName());
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(ToolRegistered.class, (state, command) -> {
                    if (command.owner().kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !command.owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign forest tool peer");
                    var peer = new ToolPeer(command.owner(), command.actor()); var old = tools.putIfAbsent(command.owner().subject(), peer);
                    if (old != null && !old.equals(peer)) throw new IllegalArgumentException("forest tool peer changed its owner address");
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityChanged.class, (state, command) -> {
                    var next = command.publication(); var actor = next.state().owner().subject(); var old = authorities.get(actor);
                    if (!residents.containsKey(actor) || !next.state().owner().world().equals(state.owner().world())) throw new IllegalArgumentException("foreign forestry authority publication");
                    if (old == null || old.sequence() < next.sequence()) authorities.put(actor, next);
                    resume(state); return Effect().none();
                })
                .onCommand(ToolChanged.class, (state, command) -> {
                    var next = command.publication().state(); var old = equipment.get(next.owner().subject());
                    if (!tools.containsKey(next.owner().subject())) throw new IllegalArgumentException("undeclared forestry equipment publication");
                    if (old == null || old.revision() < next.revision()) equipment.put(next.owner().subject(), next);
                    resume(state); return Effect().none();
                })
                .onCommand(AuthorityDelivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none(); sending.remove(command.request());
                    if (command.failure() != null) { context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), WorkRetry.INSTANCE); return Effect().none(); }
                    if (command.receipt().status() == PersistentResidentAuthority.Status.REJECTED) {
                        var actor = command.request().target().subject(); var job = state.jobs().get(actor);
                        if (job != null && job.phase() == ForestryJob.Phase.ADMITTING && job.admission().equals(command.request()))
                            return Effect().persist(new ForestryOwnerState.JobChanged(actor, Optional.of(job), Optional.empty())).thenRun(this::publishAndResume);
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
                            var phase = command.request() instanceof ExactEquipmentChange.Reserve ? ForestryJob.Phase.CLEARING
                                    : job.phase() == ForestryJob.Phase.RETURN_TOOL ? ForestryJob.Phase.TO_RETURN_TOOL : ForestryJob.Phase.TO_TOOL;
                            var next = job.transition(phase, Optional.empty(), Optional.empty(), job.stock(), Optional.empty(), Optional.empty(), job.changedAt());
                            return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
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
                        return Effect().persist(ForestryOwnerState.ChildApplied.settle(rules.forestry(), ground, state, job, job.changedAt())).thenRun(next -> { traceApplied(job, next.revision()); publishAndResume(next); });
                    }
                    for (var job : state.jobs().values()) if (job.phase() == ForestryJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().cold().isPresent()) {
                        var next = acknowledged(job, job.changedAt());
                        return Effect().persist(new ForestryOwnerState.JobChanged(job.actor(), Optional.of(job), Optional.of(next))).thenRun(this::publishAndResume);
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(Offer.class, (state, command) -> {
                    var change = new ForestryOwnerState.Offered(state.revision(), command.proposal(), command.nextReviewTick());
                    try { change.apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(ObserveLog.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException changed) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Capture.class, (state, command) -> {
                    try { command.observation().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.observation()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Grow.class, (state, command) -> {
                    try { command.growth().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.growth()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(Tend.class, (state, command) -> {
                    try { command.change().apply(state); } catch (IllegalArgumentException stale) { return Effect().reply(command.reply(), new Receipt(false, state)); }
                    return Effect().persist(command.change()).thenRun(this::publishAndResume).thenReply(command.reply(), next -> new Receipt(true, next));
                })
                .onCommand(BeginLoad.class, (state, command) -> {
                    var source = state.sources().get(command.tree().id());
                    // The chunk index may still name the generation before the last growth; the site is the same.
                    if (source == null || source.tree().reference().generation() < command.tree().generation() || !source.tree().reference().region().equals(command.tree().region()))
                        return Effect().reply(command.reply(), new Receipt(false, state));
                    var key = new SourceColumn(source.tree().reference(), command.column()); sourceLoads.computeIfAbsent(key, ignored -> new HashSet<>()).add(command.reply());
                    if (source.surface().filter(value -> value.loading().contains(command.column())).isPresent()) { resumeSourceLoads(state); return Effect().none(); }
                    var change = new ForestryOwnerState.SourceLoading(source, command.column()); change.apply(state);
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
                    var expected = command.expected(); var rights = command.receipt().state().rights(); var grant = Optional.<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Grant>empty();
                    if (command.receipt().accepted()) {
                        var actual = rights.grants().get(expected.area().id());
                        var area = rights.areas().get(expected.area().id());
                        if (!command.receipt().state().owner().world().equals(state.owner().world()) || area == null
                                || area.kind() != expected.area().kind() || !area.extent().equals(expected.area().extent())
                                || !area.knownBy().contains(state.owner().subject()) || actual == null || !actual.holder().equals(state.owner().subject()) || !rights.operations().getOrDefault(expected.operation(), Set.of()).contains(actual))
                            throw new IllegalStateException("forestry land reply lost its exact shared grant or operation");
                        grant = Optional.of(actual);
                    }
                    return Effect().persist(new ForestryOwnerState.LandAnswered(expected, grant, state.nextReviewTick())).thenRun(this::publishAndResume);
                })
                .onCommand(Retry.class, (state, ignored) -> { resume(state); return Effect().none(); }).build();
    }
    private void traceChanged(ForestryWorkReview.Input input, ForestryOwnerState.JobChanged change, long revision) {
        if (!ActivityTrace.enabled(traceScope) || change.expected().isEmpty() || change.next().isEmpty()) return;
        var before = change.expected().orElseThrow(); var next = change.next().orElseThrow();
        if (before.phase() == next.phase()) return;
        var cargo = input.stock().resources().accounts().get(next.cargoAccount());
        long quantity = cargo == null ? 0 : cargo.lotQuantities().values().stream().mapToLong(Integer::longValue).sum();
        boolean delivered = before.phase() == ForestryJob.Phase.DEPOSIT && next.phase() == ForestryJob.Phase.DRAIN
                && before.stock().filter(value -> value instanceof ResourceStockChange.Transfer || value instanceof ResourceStockColdChange.Transfer).isPresent();
        long placed = delivered ? before.delivery().stream().map(ActorContainerItemOrder::portion)
                .filter(ActorContainerItemOrder.Portion.Fungible.class::isInstance).map(ActorContainerItemOrder.Portion.Fungible.class::cast)
                .flatMap(value -> value.lotQuantities().values().stream()).mapToLong(Integer::longValue).sum() : 0;
        ActivityTrace.record(traceScope, next.admission().successor(), "forestry-job", ActivityTrace.Kind.EVENT,
                next.phase().name(), before.phase().name(), next.id().value() + "/" + revision, input.tick(), revision, "OWNER",
                Map.of("sourceRequest", next.sourceUse().map(use -> use.id().value()).orElse(""),
                        "sourceProcess", next.sourceUse().map(SourceProductionRequest.Use::process).orElse(""),
                        "carriedQuantity", quantity, "deliveredQuantity", placed,
                        "previousPhaseTicks", Math.max(0, input.tick() - before.changedAt()),
                        "tree", next.work().map(value -> value.felling().tree().id().value().toString()).orElse("")));
    }

    private void traceApplied(ForestryJob job, long revision) {
        if (!ActivityTrace.enabled(traceScope)) return;
        var work = job.work().orElseThrow(); var completed = work.completed().orElseThrow(); var extraction = work.execution().orElseThrow().extraction();
        ActivityTrace.record(traceScope, job.admission().successor(), "forestry-effect", ActivityTrace.Kind.EVENT, "EXTRACTED", "OWNER_APPLIED",
                completed.effect().intent().toString(), job.changedAt(), revision, io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners.workMode(completed.effect()),
                Map.of("workResultKey", completed.result().resultKey(), "sourceRequest", job.sourceUse().map(use -> use.id().value()).orElse(""),
                        "sourceProcess", job.sourceUse().map(SourceProductionRequest.Use::process).orElse(""),
                        "resourceOperation", completed.output().map(value -> value.operation().toString()).orElse(""), "lot", completed.output().map(value -> value.part().id().value()).orElse(""),
                        "tree", work.felling().tree().id().toString(), "position", extraction.target().toString(),
                        "item", completed.output().map(value -> value.output().itemKind()).orElse(""), "quantity", completed.output().map(value -> value.output().quantity()).orElse(0)));
    }
    private void publishAndResume(ForestryOwnerState state) { publications.tell(new Projection(state.revision(), state)); resume(state); }
    private void resumeSourceLoads(ForestryOwnerState state) {
        var completed = new ArrayList<SourceColumn>();
        sourceLoads.forEach((key, replies) -> {
            boolean pending = state.jobs().values().stream().filter(job -> job.phase() == ForestryJob.Phase.EFFECT)
                    .flatMap(job -> job.work().stream()).anyMatch(work -> work.felling().tree().equals(key.tree())
                        && (work.execution().flatMap(ForestryJob.Execution::cold).isPresent() || work.completed().isPresent()));
            if (!pending) { replies.forEach(reply -> reply.tell(new Receipt(true, state))); completed.add(key); }
        });
        completed.forEach(sourceLoads::remove);
    }
    private static ForestryJob acknowledged(ForestryJob job, long tick) {
        var work = job.work().orElseThrow().advance();
        return job.transition(work.isPresent() ? ForestryJob.Phase.WORK : ForestryJob.Phase.DRAIN, Optional.empty(), work,
                job.stock().flatMap(ForestryWorkReview::release), Optional.empty(), Optional.empty(), tick);
    }
    private void resume(ForestryOwnerState state) {
        resumeSourceLoads(state); resumeWork(state);
        var pending = state.pending().orElse(null); if (pending == null || pending.equals(delivering)) return;
        delivering = pending;
        context.pipeToSelf(AskPattern.<PersistentLandUse.Command, PersistentLandUse.Receipt>ask(land, reply -> new PersistentLandUse.Admit(pending.request(state.owner().subject()), reply),
                Duration.ofSeconds(3), context.getSystem().scheduler()), (receipt, error) -> new Delivered(lifetime, pending, receipt, error));
    }
    private void resumeWork(ForestryOwnerState state) {
        var retained = new HashSet<Object>();
        for (var job : state.jobs().values()) {
            if (job.phase() == ForestryJob.Phase.ACKNOWLEDGE && job.work().orElseThrow().execution().orElseThrow().cold().isPresent()) context.getSelf().tell(WorkRetry.INSTANCE);
            var view = authorities.get(job.actor());
            ResidentAuthorityChange resuming = view == null || job.toolRequest().isPresent() || job.stock().isPresent()
                    || job.work().filter(value -> value.execution().isPresent() || value.progress().running()).isPresent() ? null
                    : view.state().resumption(state.owner(), job.admission().successor()).orElse(null);
            ResidentAuthorityChange authority = resuming != null ? resuming : job.phase() == ForestryJob.Phase.ADMITTING ? job.admission()
                    : job.phase() == ForestryJob.Phase.RELEASING ? job.release().orElseThrow() : null;
            if (authority != null) {
                var request = authority; retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    sending.add(request); var peer = residents.get(job.actor());
                    if (peer == null) throw new IllegalStateException("forestry lost its declared resident authority peer");
                    context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peer,
                            reply -> new PersistentResidentAuthority.Change(request, reply), Duration.ofSeconds(3), context.getSystem().scheduler()),
                            (receipt, failure) -> new AuthorityDelivered(lifetime, request, receipt, failure));
                }
            }
            var work = job.work().flatMap(ForestryJob.Work::completed).orElse(null);
            if (job.phase() == ForestryJob.Phase.EFFECT && work != null) {
                if (readyToAdopt(job)) context.getSelf().tell(WorkRetry.INSTANCE);
            }
            var stockDelivery = job.phase() == ForestryJob.Phase.EFFECT && work != null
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
            var toolDelivery = job.toolRequest().or(() -> job.phase() == ForestryJob.Phase.EFFECT ? toolConsequence : Optional.empty());
            toolDelivery.ifPresent(request -> {
                retained.add(request);
                if (!sending.contains(request) && !sent.contains(request)) {
                    var peer = tools.get(request.target().subject());
                    if (peer == null || !peer.owner().equals(request.target())) throw new IllegalStateException("forestry lost its declared exact tool peer");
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
    private boolean readyToAdopt(ForestryJob job) {
        if (job.phase() != ForestryJob.Phase.EFFECT) return false;
        var completed = job.work().flatMap(ForestryJob.Work::completed).orElse(null);
        if (completed == null) return false;
        var result = completed.result();
        return result.observe(Optional.ofNullable(stock), result.tool().flatMap(request -> Optional.ofNullable(equipment.get(request.target().subject())))).ready();
    }
    @Override public EventHandler<ForestryOwnerState, ForestryOwnerState.Change> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<ForestryOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(64); }
    @Override public EventAdapter<ForestryOwnerState.Change, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(ForestryOwnerState.Change value) { return ForestryOwnerCodec.event(value); }
            public String manifest(ForestryOwnerState.Change value) { return ""; }
            public EventSeq<ForestryOwnerState.Change> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(ForestryOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<ForestryOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(ForestryOwnerState state) { return ForestryOwnerCodec.snapshot(state); }
            public ForestryOwnerState fromJournal(Object bytes) { return ForestryOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
