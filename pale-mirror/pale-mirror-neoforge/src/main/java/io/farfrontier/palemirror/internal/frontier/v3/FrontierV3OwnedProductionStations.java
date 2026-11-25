package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Supplies bounded current physical attendance to installed owners. Machines
 * sleep between their own clock boundaries and changed peer publications. */
final class FrontierV3OwnedProductionStations {
    private final List<Entry> entries;
    private final Map<CanonicalOwnerId, Entry> byOwner;
    private final FrontierV3DueQueue<CanonicalOwnerId> currentReviews = new FrontierV3DueQueue<>(Comparator.comparing(CanonicalOwnerId::subject));
    private final java.util.function.BiConsumer<CanonicalOwnerId, Long> deadline;
    private final Map<SubjectId,FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierBootstrap bootstrap;
    private final FrontierV3TemporalBakery foodPilot;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final java.util.function.Function<ProducedEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> manufacture;
    FrontierV3OwnedProductionStations(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId,FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready,
            java.util.function.Function<ProducedEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> manufacture,
            java.util.function.BiConsumer<CanonicalOwnerId, Long> deadline, FrontierV3TemporalBakery foodPilot) {
        this.foodPilot = foodPilot;
        this.bootstrap = bootstrap; this.residents = residents; this.system = system; this.ready = ready; this.bindings = bindings; this.manufacture = manufacture; this.deadline = Objects.requireNonNull(deadline);
        entries = bindings.stations().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Entry::new).toList();
        byOwner = entries.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(entry -> entry.handle.owner, java.util.function.Function.identity()));
    }
    int size() { return entries.size(); }
    void adoptCompleted(ServerLevel level, int index) { entries.get(index).adoptCompleted(); }
    /** A clock/contact renewal never enters supply selection or manufacture. */
    void resumeCurrentReviews(ServerLevel level, FrontierV3PhysicalTransitionBudget budget) {
        // A local adoption can reschedule its own overdue key. Hold repeats
        // until the end, so each station is serviced once and unserved keys
        // retain their deadlines without an unbudgeted drain of the whole set.
        var visited = new HashSet<CanonicalOwnerId>();
        var deferred = new ArrayList<Entry>();
        while (visited.size() < entries.size() && currentReviews.ready(level.getGameTime()) && budget.tryStart()) {
            var owner = currentReviews.poll(level.getGameTime()).orElseThrow(); var entry = byOwner.get(owner);
            if (!visited.add(owner)) { deferred.add(entry); continue; }
            var state = entry.handle.state().orElse(null);
            if (state == null || state.machine().operation().isEmpty() || state.machine().operation().orElseThrow().transformed()) continue;
            if (state.nextReviewTick() > level.getGameTime()) { entry.scheduleCurrent(state); continue; }
            if (entry.reply != null && !entry.reply.isDone()) continue; // Its adoption owns the next deadline.
            entry.adoptCompleted();
            state = entry.handle.state().orElseThrow();
            var stock = entry.handle.stock.state().orElse(null);
            if (stock != null && state.machine().operation().isPresent() && !state.machine().operation().orElseThrow().transformed()) entry.reviewCurrent(level, state, stock);
        }
        deferred.forEach(entry -> entry.handle.state().ifPresent(entry::scheduleCurrent));
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var entry = entries.get(index); entry.advance(level, environment);
        entry.handle.state().filter(state -> state.machine().operation().isPresent()
                && state.nextReviewTick() > level.getGameTime() && state.nextReviewTick() < Long.MAX_VALUE)
                .ifPresent(state -> deadline.accept(entry.handle.owner, state.nextReviewTick()));
    }
    private final class Entry {
        final Runnable ready;
        final FrontierV3SecurityOwners.StationHandle handle;
        CompletableFuture<PersistentProductionStation.Receipt> reply;
        CompletableFuture<FrontierV3SecurityOwners.CreationReceipt> creation;
        CompletableFuture<Optional<StationSupplyOrder>> supply;
        ProductionStationOwnerState supplyBasis;
        long nextSupply;
        long stockRevision = -1, authorityRevision = -1, bodyRevision = -1, reviewed = -1, startRevision = -1;
        Entry(FrontierV3SecurityOwners.StationHandle handle) {
            this.handle = handle; ready = bindings.economicContinuation(handle.owner, FrontierV3OwnedProductionStations.this.ready);
        }
        void adoptCompleted() {
            if (reply != null) {
                if (!reply.isDone()) return;
                try {
                    var receipt = reply.join(); stockRevision = receipt.observedStockRevision(); if (!receipt.accepted()) reviewed = -1;
                    handle.published(new PersistentProductionStation.Projection(receipt.state().revision(), receipt.state()));
                    var current = handle.state().orElseThrow(); scheduleCurrent(current);
                    if (current.canPrepare() || current.machine().operation().isEmpty() || current.machine().outputAdmission().isPresent()) ready.run();
                }
                catch (CompletionException unavailable) { throw new IllegalStateException("station review unavailable", unavailable.getCause()); }
                finally { reply = null; }
            }
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            if (handle.failed() || handle.stock.failed()) throw new IllegalStateException("production station participant stopped");
            if (reply != null && !reply.isDone()) return;
            adoptCompleted();
            var state = handle.state().orElse(null); var stock = handle.stock.state().orElse(null);
            if (state == null || stock == null) return;
            if (state.supply().isPresent()) handle.preparingSuccessorOf = Optional.empty();
            var authorizedSupply = foodPilot.prepare(state);
            if (authorizedSupply.isPresent()) {
                reply = AskPattern.<PersistentProductionStation.Command, PersistentProductionStation.Receipt>ask(handle.actor,
                        answer -> new PersistentProductionStation.Prepare(authorizedSupply.orElseThrow(), foodPilot.preparationBasis(authorizedSupply.orElseThrow()), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                reply.whenComplete((ignored, failure) -> { bindings.economicCompletionReady(handle.owner); ready.run(); }); return;
            }
            // A pending material effect needs a stock publication, not repeated
            // unchanged review asks triggered by their own ready callbacks.
            if (reviewed >= 0 && state.pending().isPresent() && stockRevision == stock.revision()) return;
            if (state.canPrepare() || state.machine().operation().isEmpty()) {
                if (prepareSupply(level, environment, state, stock)) return;
                if (state.machine().operation().isEmpty()) { reviewCurrent(level, state, stock); return; }
            }
            var output = state.machine().outputAdmission().orElse(null);
            if (output != null && (!output.acknowledged() || state.pending().isEmpty())) {
                if (!output.acknowledged()) {
                    if (creation == null) {
                        creation = manufacture.apply(output.request()); creation.whenComplete((ignored, error) -> ready.run()); return;
                    }
                    if (!creation.isDone()) return;
                    FrontierV3SecurityOwners.CreationReceipt born;
                    try { born = creation.join(); }
                    catch (CompletionException unavailable) { throw new IllegalStateException("manufactured output unavailable", unavailable.getCause()); }
                    creation = null;
                    reply = AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(handle.actor,
                            answer -> new PersistentProductionStation.OutputCreated(born.declaration(), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                    reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); ready.run(); }); return;
                }
                var item = bindings.equipment().get(output.target().subject());
                var current = item == null ? null : item.state().orElse(null);
                if (current == null || current.revision() == 0 || current.transfer().isPresent() || current.containerMove().pending().isPresent()
                        || current.currentItem().filter(value -> value.custody().equals(output.request().item().custody())).isPresent()) return;
                reply = AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(handle.actor,
                        answer -> new PersistentProductionStation.OutputDeparted(output.request(), current, answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); ready.run(); }); return;
            }
            reviewCurrent(level, state, stock);
        }
        private void scheduleCurrent(ProductionStationOwnerState state) {
            if (state.machine().operation().filter(operation -> !operation.transformed()).isPresent() && state.nextReviewTick() < Long.MAX_VALUE)
                currentReviews.schedule(handle.owner, state.nextReviewTick());
        }
        private void reviewCurrent(ServerLevel level, ProductionStationOwnerState state, ResourceStockState stock) {
            if (handle.failed() || handle.stock.failed()) throw new IllegalStateException("production station participant stopped");
            var automaticSupply = state.supply().filter(order -> bootstrap.ruleset().production().require(order.recipe()).processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC);
            if (automaticSupply.isPresent() && (state.machine().operation().isEmpty() || state.machine().operation().orElseThrow().transformed()) && state.pending().isEmpty()) {
                if (startRevision == state.revision() && stockRevision == stock.revision()) return;
                startRevision = state.revision(); reviewed = level.getGameTime(); stockRevision = stock.revision();
                reply = AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(handle.actor,
                        answer -> new PersistentProductionStation.Review(level.getGameTime(), Optional.empty(), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); FrontierV3OwnedProductionStations.this.ready.run(); }); return;
            }
            if (state.machine().operation().isEmpty()) return;
            if (reviewed >= 0 && state.pending().isPresent() && stockRevision == stock.revision()) return;
            if (!foodPilot.allowsWork(state) && state.pending().isEmpty() && !state.machine().operation().orElseThrow().transformed()) return;
            var recipe = bootstrap.ruleset().production().require(state.machine().operation().orElseThrow().recipeId());
            if (recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC) {
                if (reviewed >= 0 && level.getGameTime() < state.nextReviewTick() && stockRevision == stock.revision()) return;
                reviewed = level.getGameTime(); stockRevision = stock.revision();
                reply = AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(handle.actor,
                        answer -> new PersistentProductionStation.Review(level.getGameTime(), Optional.empty(), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); FrontierV3OwnedProductionStations.this.ready.run(); }); return;
            }
            var worker = residents.get(state.worker().orElseThrow().execution().actorId());
            var authorityView = worker.authorityView().orElse(null);
            var authority = authorityView == null ? null : authorityView.state();
            var bodyView = worker.bodyView().orElse(null);
            if (authority == null || bodyView == null) return;
            if (reviewed >= 0 && level.getGameTime() < state.nextReviewTick() && stockRevision == stock.revision()
                    && authorityRevision == authorityView.sequence() && bodyRevision == bodyView.sequence()) return;
            var body = bodyView.state(); boolean arrived = false;
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), worker.declaration().id()));
            if (entity instanceof Villager resident) {
                var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(worker.declaration().id()));
                var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(), Optional.ofNullable(binding), authority);
                arrived = binding != null && facts.executionAdmitted() && FrontierV3ActorActuation.current(facts,
                        new ActorActuationId(new ActorBodyId(worker.declaration().id(), binding.authorityEpoch()), state.worker().orElseThrow().execution()), resident)
                        && FrontierV3SemanticMovement.arrived(level, resident, state.station().workerStation());
            }
            else arrived = FrontierV3BodyVacancy.read(level, body).isPresent() && body.travel().isEmpty() && body.body().location().supportingSurface().equals(state.station().workerStation());
            var definition = bootstrap.ruleset().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
            int speed = ResidentWorkStatistics.speedPermille(authority.profile().orElseThrow(), definition, bootstrap.ruleset().workCatalog());
            var attendance = new ProductionStationReview.Attendance(authority, body, arrived, speed);
            var scope = FrontierV3ActivityTrace.scope(level, state.home());
            if (ActivityTrace.enabled(scope)) {
                var operation = state.machine().operation().orElseThrow();
                ActivityTrace.record(scope, state.worker().orElseThrow().execution(), "station-attendance", ActivityTrace.Kind.STATE,
                        arrived ? "AT_STATION" : "AWAY", "", operation.id().value().value(), level.getGameTime(), state.revision(),
                        entity instanceof Villager ? "HOT" : "COLD", Map.of("arrived", arrived, "nextReviewTick", state.nextReviewTick(),
                                "completedMilliWork", operation.progress().map(WorkProgress::completedMilliWork).orElse(0L),
                                "activeUntilTick", operation.progress().map(WorkProgress::activeUntilTick).orElse(-1L),
                                "presenceUntilTick", operation.attendance().map(ProductionStationClock.Attendance::permittedUntilTick).orElse(-1L),
                                "burnRemaining", state.machine().burnRemaining(level.getGameTime())));
            }
            reviewed = level.getGameTime(); stockRevision = stock.revision(); authorityRevision = authorityView.sequence(); bodyRevision = bodyView.sequence();
            reply = AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(handle.actor,
                    answer -> new PersistentProductionStation.Review(level.getGameTime(), Optional.of(attendance),
                            Optional.ofNullable(bindings.equipment().get(state.machine().operation().orElseThrow().outputId()))
                                .flatMap(FrontierV3SecurityOwners.EquipmentHandle::state), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); FrontierV3OwnedProductionStations.this.ready.run(); });
        }
        private void preparationFinished() {
            handle.preparingSuccessorOf = Optional.empty();
            var home = bindings.activities().get(handle.state().orElseThrow().home());
            if (home != null) bindings.economicClientReady(home.owner);
        }
        private boolean prepareSupply(ServerLevel level, FrontierV3ResidentEnvironment environment, ProductionStationOwnerState state, ResourceStockState stock) {
            if (state.supply().isPresent()) return false;
            if (supply != null) {
                if (!supply.isDone()) return false; var selected = supply.join(); supply = null;
                var preparation = selected.map(supplyBasis::prepared); supplyBasis = null;
                if (selected.isEmpty()) preparationFinished();
                boolean current = false;
                if (selected.isPresent()) try { state.prepared(selected.orElseThrow(), preparation); current = true; }
                catch (IllegalArgumentException changed) { /* A different manufacture needs a new economic preparation. */ }
                if (current) {
                    if (foodPilot.submit(state, selected.orElseThrow(), preparation.orElseThrow())) return true;
                    reply = AskPattern.<PersistentProductionStation.Command, PersistentProductionStation.Receipt>ask(handle.actor,
                            answer -> new PersistentProductionStation.Prepare(selected.orElseThrow(), preparation, answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                    reply.whenComplete((ignored, failure) -> { bindings.economicCompletionReady(handle.owner); ready.run(); });
                } else { preparationFinished(); nextSupply = level.getGameTime() + Math.max(1, bootstrap.ruleset().cadence().resourceHarvestRetryInterval()); }
                return reply != null;
            }
            if (foodPilot.manages(state) || level.getGameTime() < nextSupply) return false;
            var household = bindings.activities().get(state.home()); if (household == null || household.state().isEmpty()) return false;
            var living = household.state().orElseThrow().people().keySet().stream().map(residents::get).flatMap(person -> person.authorityView().stream())
                    .map(PersistentResidentAuthority.Projection::state).filter(ResidentAuthorityState::alive).map(value -> value.profile().orElseThrow()).toList();
            var stations = bindings.homeStations(state.home()).stream().flatMap(value -> value.state().stream()).toList();
            var stores = handle.stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList();
            var input = FrontierV3OwnedManufacturing.capture(bootstrap, bindings, state.home(), stock, stores, household.state().orElseThrow(), stations, living, level.getGameTime());
            long tick = level.getGameTime(); var traceScope = FrontierV3ActivityTrace.scope(level, state.home());
            environment.<Optional<StationSupplyOrder>>prepareOwnerSlices(new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                    io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, state.home()), io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.ORDINARY,
                    () -> {
                        var demand = input.calculate();
                        var selected = StationSupplyPlanning.prepare(bootstrap.ruleset(), state, stock, stores, input.equipment(), input.living(), demand, tick);
                        if (ActivityTrace.enabled(traceScope)) {
                            var requests = demand.requests().stream().filter(value -> OwnedProductionDemand.supports(bootstrap.ruleset().production(), state.station(), value.recipe()))
                                    .map(value -> Map.<String, Object>of("recipe", value.recipe().id().value(), "batches", value.batches(), "inputsReady", value.inputsReady())).toList();
                            var facts = new TreeMap<String, Object>(); facts.put("requests", requests); facts.put("stockRevision", stock.revision());
                            var products = new TreeMap<String, Object>();
                            for (var recipe : bootstrap.ruleset().production().recipes()) if (OwnedProductionDemand.supports(bootstrap.ruleset().production(), state.station(), recipe)) {
                                var planned = demand.supply().demands().get(recipe.product().itemKind());
                                if (planned != null) products.put(recipe.product().itemKind(), Map.of("process", planned.process().orElse(""),
                                        "production", planned.production(), "recovery", planned.recoveryProduction(), "purchase", planned.purchase(), "deadline", planned.deadlineTicks()));
                            }
                            facts.put("products", products);
                            ActivityTrace.record(traceScope, null, "station-supply-selection", ActivityTrace.Kind.DECISION,
                                    selected.isPresent() ? "SELECTED" : "NO_ORDER", "ACTUAL_PREPARATION_RESULT", state.station().id().value(), tick, state.revision(), "", facts);
                        }
                        return Optional.of(selected);
                    })
                    .ifPresent(future -> {
                        supplyBasis = state; supply = future;
                        handle.preparingSuccessorOf = state.machine().operation().filter(ProductionOperation::transformed).map(ProductionOperation::id);
                        future.whenComplete((ignored, failure) -> ready.run());
                    });
            return false;
        }
    }
}
