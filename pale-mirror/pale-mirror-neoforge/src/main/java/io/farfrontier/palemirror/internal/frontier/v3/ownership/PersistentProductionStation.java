package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceOwners;
import java.time.Duration;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** One installed machine. Its retained stock request sleeps in Pekko while
 * native work or persistence completes; no worker thread waits for a peer. */
public final class PersistentProductionStation extends EventSourcedBehavior<PersistentProductionStation.Command, ProductionStationOwnerState.Changed, ProductionStationOwnerState> {
    public sealed interface Command permits OwnerStop, Prepare, Start, Park, Review, Read, StockChanged, Delivered, RetryDelivery, OutputCreated, OutputDeparted { }
    public record Prepare(StationSupplyOrder order, Optional<ProductionStationOwnerState.Changed> basis, ActorRef<Receipt> reply) implements Command {
        public Prepare(StationSupplyOrder order, ActorRef<Receipt> reply) { this(order, Optional.empty(), reply); }
    }
    public record Start(ProductionOperation operation, ResidentAuthorityState.Grant worker, long tick, OptionalLong expectedStationRevision,
            ActorRef<Receipt> reply) implements Command {
        public Start(ProductionOperation operation, ResidentAuthorityState.Grant worker, long tick, ActorRef<Receipt> reply) {
            this(operation, worker, tick, OptionalLong.empty(), reply);
        }
    }
    public record Park(ProductionOperation operation, ResidentAuthorityState.Grant worker, long tick, ActorRef<Receipt> reply) implements Command { }
    public record Review(long tick, Optional<ProductionStationReview.Attendance> attendance, Optional<ExactEquipmentState> target, ActorRef<Receipt> reply) implements Command {
        public Review(long tick, Optional<ProductionStationReview.Attendance> attendance, ActorRef<Receipt> reply) { this(tick, attendance, Optional.empty(), reply); }
    }
    public record OutputCreated(ExactEquipmentOwnerRecord.Initialized declaration, ActorRef<Receipt> reply) implements Command { }
    public record OutputDeparted(ProducedEquipmentOrigin request, ExactEquipmentState item, ActorRef<Receipt> reply) implements Command { }
    public record Read(ActorRef<Receipt> reply) implements Command { }
    public record StockChanged(ResourceStockState state) implements Command { }
    private record Delivered(UUID lifetime, ProductionStationOwnerState.Effect effect, PersistentResourceStock.Receipt receipt, Throwable failure) implements Command { }
    private record RetryDelivery(UUID lifetime, ProductionStationOwnerState.Effect effect) implements Command { }
    public record Reviewed(long tick, ProductionStationReview.Gate gate) {
        public Reviewed { if (tick < 0) throw new IllegalArgumentException("negative station review clock"); Objects.requireNonNull(gate); }
    }
    public record Receipt(boolean accepted, ProductionStationOwnerState state, long observedStockRevision, Optional<Reviewed> review) {
        public Receipt(boolean accepted, ProductionStationOwnerState state, long observedStockRevision) {
            this(accepted, state, observedStockRevision, Optional.empty());
        }
    }
    public record Projection(long sequence, ProductionStationOwnerState state) { }
    private final UUID lifetime = UUID.randomUUID();
    private final ActivityTrace.Scope traceScope;
    private final ActorContext<Command> context;
    private final ProductionStationOwnerState initial;
    private final ResourceStockGenesis.Source installed;
    private final ProductionCatalog recipes;
    private final WorkCatalog work;
    private final io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools;
    private final ActorRef<PersistentResourceStock.Command> stock;
    private final ActorRef<Projection> publications;
    private ResourceStockState resources;
    private ProductionStationOwnerState.Effect delivering, delivered;
    public static Behavior<Command> create(UUID incarnation, ProductionStationOwnerState initial, ResourceStockGenesis.Source installed,
            ProductionCatalog recipes, WorkCatalog work, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        if (initial.revision() != 0 || !installed.container().productionStation().equals(Optional.of(initial.station()))) throw new IllegalArgumentException("station genesis differs from registered installation");
        return Behaviors.setup(context -> new PersistentProductionStation(context, incarnation, initial, installed, recipes, work, tools, stock, publications));
    }
    private PersistentProductionStation(ActorContext<Command> context, UUID incarnation, ProductionStationOwnerState initial, ResourceStockGenesis.Source installed,
            ProductionCatalog recipes, WorkCatalog work, io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog tools, ActorRef<PersistentResourceStock.Command> stock, ActorRef<Projection> publications) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.STATION), SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), .2));
        this.traceScope = new ActivityTrace.Scope(incarnation, initial.owner().world(), initial.home());
        this.context = context; this.initial = initial; this.installed = installed; this.recipes = recipes; this.work = work; this.tools = tools; this.stock = stock; this.publications = publications;
    }
    @Override public ProductionStationOwnerState emptyState() { return initial; }
    @Override public CommandHandler<Command, ProductionStationOwnerState.Changed, ProductionStationOwnerState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.reply(), receipt(true, state)))
                .onCommand(Prepare.class, (state, command) -> {
                    if (resources != null && !resources.allocations().acceptsPreparation(command.order()))
                        return Effect().reply(command.reply(), receipt(false, state));
                    if (state.supply().equals(Optional.of(command.order()))) return Effect().reply(command.reply(), receipt(true, state));
                    ProductionStationOwnerState.Changed change;
                    try { command.order().require(recipes, state.station()); change = state.prepared(command.order(), command.basis()); change.apply(state); }
                    catch (IllegalArgumentException invalid) { return Effect().reply(command.reply(), receipt(false, state)); }
                    var observedStock = resources;
                    return Effect().persist(change).thenRun(next -> publishTransition(state, next, observedStock, -1))
                            .thenReply(command.reply(), next -> receipt(true, next));
                })
                .onCommand(Start.class, (state, command) -> {
                    if (recipes.require(command.operation().recipeId()).processingMode() != ProductionRecipe.ProcessingMode.ATTENDED)
                        return Effect().reply(command.reply(), receipt(false, state));
                    var prior = state.machine().operation().orElse(null);
                    if (prior != null && prior.samePlan(command.operation())) {
                        if (state.worker().equals(Optional.of(command.worker()))) return Effect().reply(command.reply(), receipt(true, state));
                        ProductionStationOwnerState.Changed change;
                        try { change = state.resumed(recipes, command.operation(), command.worker(), command.expectedStationRevision(), command.tick()); change.apply(state); }
                        catch (IllegalArgumentException invalid) { return Effect().reply(command.reply(), receipt(false, state)); }
                        return Effect().persist(change).thenRun(this::publishAndResume).thenReply(command.reply(), value -> receipt(true, value));
                    }
                    if (resources == null || resources.allocations().plan().isPresent()
                            && resources.allocations().plan().flatMap(plan -> plan.step(state.owner()))
                                .filter(step -> step.id().equals(command.operation().outputId()) && step.recipe().equals(command.operation().recipeId())).isEmpty())
                        return Effect().reply(command.reply(), receipt(false, state));
                    ProductionStationOwnerState.Changed change;
                    try {
                        var operation = command.operation(); var recipe = recipes.require(operation.recipeId()); recipes.requireEquipment(state.station().equipmentType()).require(recipe);
                        if (resources.allocations().plan().isPresent() && state.supply().filter(order -> order.output().equals(operation.outputId())).isEmpty())
                            throw new IllegalArgumentException("station start has no current supply order");
                        if (operation.inputCustody().materials().isEmpty() || !operation.inputCustody().materials().orElseThrow().claims().isEmpty() || operation.progress().isPresent() || operation.transformed()
                                || !(operation.initiator() instanceof ProductionOperation.SettlementInitiator home) || !home.settlementId().equals(state.home()))
                            throw new IllegalArgumentException("station start lacks its declared attended material operation");
                        if (operation.inputCustody() instanceof ProductionOperation.RepairInput
                                && !ProductionMaintenanceReview.prepared(state, resources, operation))
                            return Effect().reply(command.reply(), receipt(false, state));
                        if ((recipe.outcome() instanceof ProductionRecipeOutcome.Repair) != (operation.inputCustody() instanceof ProductionOperation.RepairInput)
                                || operation.inputCustody().maintenanceTarget().filter(target -> !target.custody().equals(new InventoryCustody.ContainerSlot(
                                    state.station().containerId(), state.station().maintenanceSlot().orElseThrow()))).isPresent())
                            throw new IllegalArgumentException("repair target lacks its declared maintenance port");
                        var quantities = ProductionStationReview.boundInputs(state, resources, operation)
                                .orElseThrow(() -> new IllegalArgumentException("station start lost its finite input"));
                        if (state.supply().isPresent()) {
                            var order = state.supply().orElseThrow(); order.require(recipes, state.station());
                            if (!order.permits(recipe, operation, quantities))
                                throw new IllegalArgumentException("station start differs from its retained supplied order");
                        }
                        recipe.requireTransformation(state.station().capability(), quantities, recipe.product().itemKind(), operation.outputQuantity());
                        boolean outputReady = recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                                ? StationOutputCapacity.remaining(resources.resources(), state.station(), state.home(), recipe.product().itemKind()) >= operation.outputQuantity()
                                : !resources.resources().accounts().containsKey(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
                        if (!outputReady) throw new IllegalArgumentException("station output has no compatible capacity");
                        change = state.started(operation, command.worker(), command.tick()); change.apply(state);
                    } catch (IllegalArgumentException invalid) { return Effect().reply(command.reply(), receipt(false, state)); }
                    var observedStock = resources;
                    return Effect().persist(change).thenRun(next -> publishTransition(state, next, observedStock, command.tick()))
                            .thenReply(command.reply(), next -> receipt(true, next));
                })
                .onCommand(Park.class, (state, command) -> {
                    if (state.worker().isEmpty() && state.machine().operation().filter(command.operation()::samePlan).isPresent())
                        return Effect().reply(command.reply(), receipt(true, state));
                    if (!state.canPark(command.worker(), command.operation())) return Effect().reply(command.reply(), receipt(false, state));
                    var change = state.parked(command.worker(), command.operation(), command.tick());
                    var observedStock = resources;
                    return Effect().persist(change).thenRun(next -> publishTransition(state, next, observedStock, command.tick()))
                            .thenReply(command.reply(), next -> receipt(true, next));
                })
                .onCommand(OutputCreated.class, (state, command) -> {
                    var retained = state.machine().outputAdmission().orElse(null);
                    if (retained == null || !retained.request().equals(command.declaration().source())) return Effect().reply(command.reply(), receipt(false, state));
                    var machine = state.machine().acknowledgeOutput(command.declaration());
                    if (machine.equals(state.machine())) return Effect().reply(command.reply(), receipt(true, state));
                    return Effect().persist(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), state.pending(), state.nextReviewTick()))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), next -> receipt(true, next));
                })
                .onCommand(OutputDeparted.class, (state, command) -> {
                    var retained = state.machine().outputAdmission().orElse(null); var item = command.item();
                    if (state.pending().isPresent() || retained == null || !retained.acknowledged() || !retained.request().equals(command.request()) || !retained.target().equals(item.owner())
                            || item.revision() == 0 || item.transfer().isPresent() || item.containerMove().pending().isPresent()
                            || item.currentItem().filter(value -> value.custody().equals(retained.request().item().custody())).isPresent())
                        return Effect().reply(command.reply(), receipt(false, state));
                    var machine = state.machine().outputDeparted(retained.request());
                    if (state.pending().isEmpty()) machine = machine.release(machine.operation().orElseThrow().id());
                    var worker = machine.operation().isPresent() ? state.worker() : Optional.<ResidentAuthorityState.Grant>empty();
                    return Effect().persist(new ProductionStationOwnerState.Changed(state.revision(), machine, worker, state.pending(), state.nextReviewTick()))
                            .thenRun(this::publishAndResume).thenReply(command.reply(), next -> receipt(true, next));
                })
                .onCommand(Review.class, (state, command) -> {
                    if (resources == null) return Effect().reply(command.reply(), receipt(false, state));
                    var observedStock = resources;
                    var decision = ProductionStationReview.decide(state, observedStock, command.attendance(), installed, recipes, work, tools, command.tick(), command.target());
                    var reviewed = Optional.of(new Reviewed(command.tick(), decision.gate()));
                    if (decision.change().isEmpty()) return Effect().reply(command.reply(), new Receipt(true, state, observedStock.revision(), reviewed));
                    return Effect().persist(decision.change().orElseThrow()).thenRun(next -> publishTransition(state, next, observedStock, command.tick()))
                            .thenReply(command.reply(), next -> new Receipt(true, next, observedStock.revision(), reviewed));
                })
                .onCommand(StockChanged.class, (state, command) -> {
                    if (!command.state().owner().world().equals(state.owner().world()) || !command.state().owner().subject().equals(state.home())) throw new IllegalArgumentException("foreign station stock publication");
                    if (resources == null || resources.revision() <= command.state().revision()) resources = command.state();
                    var withdrawn = state.withdrawUnbacked(resources.allocations());
                    if (withdrawn.isPresent()) {
                        var observedStock = resources;
                        var order = state.supply().orElseThrow();
                        return Effect().persist(withdrawn.orElseThrow()).thenRun(next -> {
                            try { ActivityTraceOwners.stationOrderWithdrawn(traceScope, order, state.owner(), next.revision(), observedStock); }
                            catch (RuntimeException diagnosticFailure) { context.getLog().warn("Station withdrawal observation failed; execution continues", diagnosticFailure); }
                            publishAndResume(next);
                        });
                    }
                    resume(state); return Effect().none();
                })
                .onCommand(RetryDelivery.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.pending().equals(Optional.of(command.effect()))
                            || !command.effect().equals(delivering)) return Effect().none();
                    delivering = null; resume(state); return Effect().none();
                })
                .onCommand(Delivered.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !state.pending().equals(Optional.of(command.effect()))) return Effect().none();
                    if (command.failure() != null) {
                        // Timeout is an unknown reply, not proof that the stock
                        // command failed. Keep the canonical intent and its send
                        // fence until a bounded retry; duplicate IDs are read back
                        // by the stock owner before any resource is spent again.
                        context.getLog().warn("Station stock reply unavailable; retrying retained intent {}", command.effect().intent(), command.failure());
                        context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), new RetryDelivery(lifetime, command.effect()));
                        return Effect().none();
                    }
                    delivering = null;
                    if (resources == null || resources.revision() <= command.receipt().state().revision()) resources = command.receipt().state();
                    if (command.receipt().status() == PersistentResourceStock.Status.REFUSED) {
                        // A changed source/admission basis has no accepted consequence.
                        // Drop only the preparation; already spent fuel or output cannot enter this branch.
                        var effect = command.effect();
                        if (effect.hot().isPresent() && resources.nativeEffects().intention(effect.intent()).isPresent()
                                || effect.cold().filter(resources::accepted).isPresent()) throw new IllegalStateException("station refusal contradicts its accepted resource result");
                        var machine = state.machine();
                        if (effect.use() instanceof StationStockUse.Fuel) machine = new ProductionStations.Machine(machine.stationId(), machine.combustion(), machine.operation(),
                                Math.incrementExact(machine.revision()), Optional.empty(), Optional.empty(), machine.outputAuthority(), machine.outputAdmission());
                        return Effect().persist(new ProductionStationOwnerState.Changed(state.revision(), machine, state.worker(), Optional.empty(), state.nextReviewTick())).thenRun(next -> {
                            ActivityTraceOwners.stationRefused(traceScope, effect, command.receipt().state().owner(), command.receipt().state().revision(), command.receipt().reason());
                            publishAndResume(next);
                        });
                    }
                    delivered = command.effect(); return Effect().none();
                }).build();
    }
    private Receipt receipt(boolean accepted, ProductionStationOwnerState state) {
        return new Receipt(accepted, state, resources == null ? -1 : resources.revision());
    }
    private void publishTransition(ProductionStationOwnerState before, ProductionStationOwnerState after, ResourceStockState observedStock, long tick) {
        try { ActivityTraceOwners.stationTransition(traceScope, before, after, observedStock, tick); }
        catch (RuntimeException diagnosticFailure) { context.getLog().warn("Station transition observation failed; execution continues", diagnosticFailure); }
        publishAndResume(after);
    }
    private void publishAndResume(ProductionStationOwnerState state) { publications.tell(new Projection(state.revision(), state)); resume(state); }
    private void resume(ProductionStationOwnerState state) {
        var effect = state.pending().orElse(null);
        if (effect == null || effect.adopted()) { delivering = null; delivered = null; return; }
        if (effect.equals(delivering) || effect.equals(delivered) || resources == null) return;
        if (effect.cold().filter(resources::accepted).isPresent() || effect.hot().isPresent() && resources.nativeEffects().intention(effect.intent()).isPresent()) return;
        delivering = effect;
        var future = AskPattern.<PersistentResourceStock.Command,PersistentResourceStock.Receipt>ask(stock,
                reply -> effect.cold().isPresent() ? new PersistentResourceStock.Change(effect.cold().orElseThrow(), reply)
                    : new PersistentResourceStock.AdmitNative(effect.intent(), effect.hot().orElseThrow(), resources.nativeEffects().admitted(), reply), Duration.ofSeconds(3), context.getSystem().scheduler());
        context.pipeToSelf(future, (receipt, error) -> new Delivered(lifetime, effect, receipt, error));
    }
    @Override public EventHandler<ProductionStationOwnerState,ProductionStationOwnerState.Changed> eventHandler() { return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state)); }
    @Override public SignalHandler<ProductionStationOwnerState> signalHandler() { return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::publishAndResume).build(); }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(64); }
    @Override public EventAdapter<ProductionStationOwnerState.Changed,byte[]> eventAdapter() {
        return new EventAdapter<>() {
            public byte[] toJournal(ProductionStationOwnerState.Changed value) { return ProductionStationOwnerCodec.event(value); }
            public String manifest(ProductionStationOwnerState.Changed value) { return ""; }
            public EventSeq<ProductionStationOwnerState.Changed> fromJournal(byte[] bytes, String manifest) { return EventSeq.single(ProductionStationOwnerCodec.event(bytes)); }
        };
    }
    @Override public SnapshotAdapter<ProductionStationOwnerState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            public Object toJournal(ProductionStationOwnerState state) { return ProductionStationOwnerCodec.snapshot(state); }
            public ProductionStationOwnerState fromJournal(Object bytes) { return ProductionStationOwnerCodec.snapshot((byte[]) bytes); }
        };
    }
}
