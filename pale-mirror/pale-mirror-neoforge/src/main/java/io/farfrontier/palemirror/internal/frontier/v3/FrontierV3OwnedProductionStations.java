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
    static List<LogisticsJob> arrivedSupplies(ServerLevel level, FrontierV3SecurityOwners.LogisticsHandle logistics,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents) {
        if (logistics == null) return List.of();
        return logistics.state().stream().flatMap(state -> state.jobs().values().stream())
                .filter(job -> job.assignedStationDelivery().filter(port -> port.port() == ActorContainerItemOrder.StationPort.FUEL).isPresent())
                .filter(job -> courierAtPort(level, residents.get(job.actor()), job)).toList();
    }
    static List<StationSupplyPlanning.Delivery> approachingSupplies(ServerLevel level, FrontierRuleset rules, FrontierV3SecurityOwners.LogisticsHandle logistics,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents) {
        if (logistics == null) return List.of();
        var result = new ArrayList<StationSupplyPlanning.Delivery>();
        for (var job : logistics.state().stream().flatMap(value -> value.jobs().values().stream()).toList()) {
            if (job.pendingPickup() || job.assignedStationDelivery().isEmpty()
                    || job.phase() != LogisticsJob.Phase.TO_DESTINATION && job.phase() != LogisticsJob.Phase.PLACE) continue;
            var courier = residents.get(job.actor());
            if (courier == null || courier.authorityView().filter(value -> value.state().permitsActuation(job.admission().successor())).isEmpty()) continue;
            var body = courier.bodyView().map(value -> value.state()).orElse(null);
            if (body == null) continue;
            long arrival = -1;
            if (courierAtPort(level, courier, job)) arrival = level.getGameTime();
            else if (body.travel().filter(travel -> travel.grant().execution().equals(job.admission().successor())
                    && travel.journey().order().arrivedAt(job.target())).isPresent()) arrival = body.travel().orElseThrow().journey().arrivalTick();
            else if (level.getEntity(ActorBodyId.entityId(body.body().owner().world(), job.actor())) instanceof Villager nativeBody) {
                var path = nativeBody.getNavigation().getPath();
                if (path != null && !path.isDone() && path.canReach() && path.getEndNode() != null
                        && path.getEndNode().x == job.target().x() && path.getEndNode().y == job.target().y() + 1
                        && path.getEndNode().z == job.target().z()) {
                    var profile = courier.authorityView().orElseThrow().state().profile().orElseThrow();
                    double pace = ResidentWalkingPace.read(rules, profile,
                            io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode.WALK).blocksPerTick();
                    arrival = level.getGameTime() + (long) Math.ceil((path.getNodeCount() - path.getNextNodeIndex()) / pace);
                }
            }
            if (arrival >= 0) result.add(new StationSupplyPlanning.Delivery(job, arrival));
        }
        return List.copyOf(result);
    }
    private static boolean courierAtPort(ServerLevel level, FrontierV3ResidentOwners.ResidentHandle courier, LogisticsJob job) {
        if (courier == null || courier.authorityView().filter(value -> value.state().permitsActuation(job.admission().successor())).isEmpty())
            return false;
        var body = courier.bodyView().map(value -> value.state()).orElse(null);
        if (body == null || body.travel().isPresent() || !body.body().location().supportingSurface().equals(job.target())) return false;
        var entity = level.getEntity(ActorBodyId.entityId(body.body().owner().world(), job.actor()));
        return entity instanceof Villager resident ? FrontierV3SemanticMovement.arrived(level, resident, job.target())
                : FrontierV3BodyVacancy.read(level, body).isPresent();
    }
    private final List<Entry> entries;
    private final Map<CanonicalOwnerId, Entry> byOwner;
    private final FrontierV3DueQueue<CanonicalOwnerId> currentReviews = new FrontierV3DueQueue<>(Comparator.comparing(CanonicalOwnerId::subject));
    private final FrontierV3DueQueue<CanonicalOwnerId> ownerDeadlines;
    private final FrontierV3PerformanceMetrics metrics;
    private final Map<SubjectId,FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierBootstrap bootstrap;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final java.util.function.Function<ProducedEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> manufacture;
    FrontierV3OwnedProductionStations(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId,FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready,
            java.util.function.Function<ProducedEquipmentOrigin, CompletableFuture<FrontierV3SecurityOwners.CreationReceipt>> manufacture,
            FrontierV3DueQueue<CanonicalOwnerId> ownerDeadlines, FrontierV3PerformanceMetrics metrics) {

        this.bootstrap = bootstrap; this.residents = residents; this.system = system; this.ready = ready; this.bindings = bindings; this.manufacture = manufacture; this.ownerDeadlines = Objects.requireNonNull(ownerDeadlines); this.metrics = Objects.requireNonNull(metrics);
        entries = bindings.stations().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Entry::new).toList();
        byOwner = entries.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(entry -> entry.handle.owner, java.util.function.Function.identity()));
        entries.forEach(entry -> entry.handle.state().ifPresent(entry::scheduleCurrent));
    }
    int size() { return entries.size(); }
    void publicationChanged(CanonicalOwnerId producer) {
        entries.forEach(entry -> entry.publicationChanged(producer));
    }
    void adoptCompleted(ServerLevel level, int index) {
        var entry = entries.get(index);
        if (entry.reply == null) entry.handle.state().ifPresent(entry::scheduleCurrent);
        else entry.adoptCompleted(level);
    }
    static boolean hasCurrentDeadline(ProductionStationOwnerState state) {
        return state.nextReviewTick() < Long.MAX_VALUE
                && state.machine().operation().filter(operation -> !operation.transformed()).isPresent();
    }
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
            try (var ignored = FrontierV3DelayTrace.ownerService("due-review", owner, level.getGameTime());
                    var measured = metrics.economicStep(FrontierV3PerformanceMetrics.EconomicStep.CURRENT, entry.handle.stock.owner.subject())) {
                var state = entry.handle.state().orElse(null);
                if (state == null || state.machine().operation().isEmpty() || state.machine().operation().orElseThrow().transformed()) continue;
                if (!entry.continuation.ready(level.getGameTime(), entry::publicationSequence)) { entry.scheduleCurrent(state); continue; }
                if (entry.reply != null && !entry.reply.isDone()) continue; // Its adoption owns the next deadline.
                entry.adoptCompleted(level);
                if (entry.reply != null) continue; // Reconciliation must be adopted before another mutation.
                state = entry.handle.state().orElseThrow();
                var stock = entry.handle.stock.state().orElse(null);
                if (stock == null) entry.waitForCurrentInput(level, state);
                else if (state.machine().operation().filter(operation -> !operation.transformed()).isPresent())
                    entry.reviewCurrent(level, state, stock);
            }
        }
        deferred.forEach(entry -> entry.handle.state().ifPresent(entry::scheduleCurrent));
    }
    /** Addressed continuation of already admitted machine work only. Supply
     * selection, staffing and output-owner creation stay outside this lane. */
    void resumeCurrent(ServerLevel level, int index) {
        var entry = entries.get(index);
        if (entry.reply != null && !entry.reply.isDone()) return;
        entry.adoptCompleted(level);
        if (entry.reply != null) return;
        var state = entry.handle.state().orElse(null); var stock = entry.handle.stock.state().orElse(null);
        if (state == null) return;
        if (stock == null) { entry.waitForCurrentInput(level, state); return; }
        var operation = state.machine().operation().orElse(null);
        if (operation == null && state.supply().filter(order -> bootstrap.ruleset().production().require(order.recipe()).processingMode()
                == ProductionRecipe.ProcessingMode.AUTOMATIC).isEmpty()) return;
        if (operation != null && operation.transformed() && (state.pending().isEmpty() || ProductionStationReview.awaitsOutput(state.machine()))
                && bootstrap.ruleset().production().require(operation.recipeId()).outcome() instanceof ProductionRecipeOutcome.Individual) return;
        entry.reviewCurrent(level, state, stock);
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var entry = entries.get(index); entry.advance(level, environment);
        entry.handle.state().ifPresent(entry::scheduleCurrent);
    }
    private final class Entry {
        final Runnable ready;
        final FrontierV3SecurityOwners.StationHandle handle;
        CompletableFuture<PersistentProductionStation.Receipt> reply;
        CompletableFuture<FrontierV3SecurityOwners.CreationReceipt> creation;
        final FrontierV3ReviewContinuation<CanonicalOwnerId> continuation;
        OwnerVersionDependency replyFacts;
        FrontierV3SecurityOwners.EquipmentHandle repairTarget;
        Runnable repairTargetChanged;
        volatile ActivityTrace.Scope traceScope;
        Entry(FrontierV3SecurityOwners.StationHandle handle) {
            this.handle = handle; ready = bindings.economicContinuation(handle.owner, FrontierV3OwnedProductionStations.this.ready);
            continuation = new FrontierV3ReviewContinuation<>(handle.owner, List.of(currentReviews, ownerDeadlines), this::traceWait);
            handle.reviewWait = continuation::observation;
            handle.stock.onPublication(handle.owner, () -> publicationChanged(handle.stock.owner));
            handle.onPublication(handle.owner, () -> publicationChanged(handle.owner));
        }
        private void traceWait(OwnerWait condition, String phase) {
            var scope = traceScope;
            if (scope == null || !ActivityTrace.enabled(scope)) return;
            var facts = new TreeMap<String, Object>();
            facts.put("expectedResult", condition.expectedResult().name()); facts.put("sinceTick", condition.sinceTick());
            facts.put("consumer", handle.owner.toString()); facts.put("wakeMeaning", "BOUNDED_REVALIDATION_NOT_RESULT_AUTHORITY");
            String key = "station:" + handle.owner.subject().value();
            if (condition.dependency() instanceof OwnerResultDependency awaited) {
                key = awaited.result() instanceof OwnerOperationDependency result ? result.resultKey()
                        : ((OwnerNativeEffectDependency) awaited.result()).resultKey();
                facts.put("resultKey", key);
            } else if (condition.dependency() instanceof OwnerReviewDependency review)
                review.deadline().ifPresent(at -> facts.put("deadlineTick", at));
            ActivityTrace.record(scope, null, "owner-continuation", ActivityTrace.Kind.STATE, phase, condition.reason(), key,
                    phase.equals("ARMED") ? condition.sinceTick() : -1, -1, "REVIEW", facts);
        }
        private long publicationSequence(CanonicalOwnerId owner) {
            if (owner.equals(handle.owner)) return handle.state().map(ProductionStationOwnerState::revision).orElse(-1L);
            if (owner.equals(handle.stock.owner)) return handle.stock.state().map(ResourceStockState::revision).orElse(-1L);
            if (owner.kind() == CanonicalOwnerId.Kind.EXACT_CUSTODY) {
                var item = bindings.equipment().get(owner.subject());
                return item == null ? -1L : item.state().map(ExactEquipmentState::revision).orElse(-1L);
            }
            var person = residents.get(owner.subject());
            if (person == null) return -1;
            if (owner.equals(person.authorityId())) return person.authorityView().map(value -> value.sequence()).orElse(-1L);
            if (owner.equals(person.bodyId())) return person.bodyView().map(value -> value.sequence()).orElse(-1L);
            return -1;
        }
        private void publicationChanged(CanonicalOwnerId producer) {
            if (continuation.publicationChanged(producer, this::publicationSequence)) {
                bindings.economicCompletionReady(handle.owner); ready.run();
            }
        }
        private Optional<CanonicalOwnerId> repairOwner(ProductionStationOwnerState state) {
            return state.machine().operation().filter(operation -> operation.inputCustody() instanceof ProductionOperation.RepairInput)
                    .map(operation -> new CanonicalOwnerId(handle.owner.world(), CanonicalOwnerId.Kind.EXACT_CUSTODY, operation.outputId()));
        }
        private void subscribeRepairTarget(ProductionStationOwnerState state) {
            var next = repairOwner(state).map(owner -> bindings.equipment().get(owner.subject())).orElse(null);
            if (next == repairTarget) return;
            if (repairTarget != null) repairTarget.removeChangeListener(handle.owner, repairTargetChanged);
            repairTarget = next; repairTargetChanged = null;
            if (next != null) {
                var producer = next.owner;
                repairTargetChanged = () -> publicationChanged(producer);
                next.onChange(handle.owner, repairTargetChanged);
            }
        }
        private OwnerVersionDependency capture(ProductionStationOwnerState state, ResourceStockState stock) {
            // Subscribe before reading. A publication racing registration remains
            // newer than this captured version and is checked again when armed.
            subscribeRepairTarget(state);
            var versions = new HashMap<CanonicalOwnerId, Long>();
            versions.put(handle.owner, state.revision()); versions.put(handle.stock.owner, stock == null ? -1L : stock.revision());
            state.worker().ifPresent(grant -> {
                var person = residents.get(grant.execution().actorId());
                versions.put(person.authorityId(), person.authorityView().map(value -> value.sequence()).orElse(-1L));
                versions.put(person.bodyId(), person.bodyView().map(value -> value.sequence()).orElse(-1L));
            });
            repairOwner(state).ifPresent(owner -> versions.put(owner, publicationSequence(owner)));
            return new OwnerVersionDependency(versions);
        }
        private void arm(ServerLevel level, OwnerVersionDependency facts, OptionalLong at, String reason) {
            traceScope = FrontierV3ActivityTrace.scope(level, handle.stock.owner.subject());
            continuation.arm(new OwnerWait(new OwnerReviewDependency(facts, at), at.isPresent()
                    ? OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE : OwnerWait.ExpectedResult.PUBLICATION_CHANGE, reason, level.getGameTime()));
            if (continuation.ready(level.getGameTime(), this::publicationSequence)) {
                bindings.economicCompletionReady(handle.owner); ready.run();
            }
        }
        private boolean armEffect(ServerLevel level, ProductionStationOwnerState state, long reviewedRevision) {
            var effect = state.pending().orElse(null);
            if (effect == null) return false;
            // Native repair release also needs the exact owner's maintenance
            // publication. Its reducer gate retains both producers.
            if (effect.adopted() && effect.use() instanceof StationStockUse.Repair) return false;
            OwnerDependency result = effect.cold().<OwnerDependency>map(request -> new OwnerOperationDependency(handle.stock.owner, request.operation()))
                    .orElseGet(() -> new OwnerNativeEffectDependency(handle.stock.owner, effect.intent(), effect.hot().orElseThrow(),
                            effect.adopted() ? OwnerNativeEffectDependency.Phase.RELEASED : OwnerNativeEffectDependency.Phase.TERMINAL));
            var dependency = new OwnerResultDependency(result, new OwnerVersionDependency(Map.of(handle.owner, reviewedRevision)));
            traceScope = FrontierV3ActivityTrace.scope(level, handle.stock.owner.subject());
            var condition = new OwnerWait(dependency, effect.adopted() ? OwnerWait.ExpectedResult.EFFECT_RELEASED : OwnerWait.ExpectedResult.EFFECT_TERMINAL,
                    effect.adopted() ? "STATION_EFFECT_RELEASE" : "STATION_EFFECT_RESULT", level.getGameTime());
            continuation.arm(condition, () -> handle.stock.state().filter(stock -> result instanceof OwnerNativeEffectDependency nativeEffect
                    ? ResourceStockNativeResponses.ready(nativeEffect, stock) : stock.accepted(effect.cold().orElseThrow())).isPresent());
            if (continuation.ready(level.getGameTime(), this::publicationSequence)) {
                bindings.economicCompletionReady(handle.owner); ready.run();
            }
            return true;
        }
        void adoptCompleted(ServerLevel level) {
            if (reply != null) {
                if (!reply.isDone()) return;
                var completed = reply; reply = null;
                try {
                    var receipt = completed.join();
                    var observed = replyFacts; replyFacts = null;
                    handle.published(new PersistentProductionStation.Projection(receipt.state().revision(), receipt.state()));
                    var current = handle.state().orElseThrow();
                    continuation.consume();
                    subscribeRepairTarget(current);
                    if (receipt.accepted() && observed != null && receipt.review().isPresent()
                            && current.revision() == receipt.state().revision()) {
                        var gate = receipt.review().orElseThrow().gate();
                        var versions = new HashMap<>(observed.observed());
                        versions.put(handle.owner, receipt.state().revision());
                        versions.put(handle.stock.owner, receipt.observedStockRevision());
                        // OUTPUT_CREATION is an adapter-owned command, not a
                        // stock publication wait. Its actual creation future and
                        // OutputCreated reply retain the existing runnable path.
                        if (!gate.reasons().contains(ProductionStationReview.Reason.IDLE)
                                && !gate.reasons().contains(ProductionStationReview.Reason.OUTPUT_CREATION)
                                && !armEffect(level, current, receipt.state().revision())) {
                            var at = gate.reasons().contains(ProductionStationReview.Reason.REVIEW_NOW)
                                    ? OptionalLong.of(level.getGameTime()) : gate.deadline();
                            String reason = gate.reason();
                            // No registry publication exists for a missing exact
                            // owner. Keep this explicit recovery recheck until it
                            // can be subscribed; never claim a publication wake.
                            if (repairOwner(current).isPresent() && (repairTarget == null || repairTarget.state().isEmpty())) {
                                at = OptionalLong.of(level.getGameTime() + 20);
                                reason += "+OWNER_RECOVERY_RECHECK";
                            }
                            arm(level, new OwnerVersionDependency(versions), at, reason);
                        }
                    } else if (current.machine().operation().isPresent() || current.supply().isPresent()) {
                        // A Read/non-review reply did not evaluate readiness. An
                        // overtaken review must not label the newer operation.
                        arm(level, capture(current, handle.stock.state().orElse(null)), OptionalLong.of(level.getGameTime()),
                                "STATION_REVIEW_REQUIRED");
                    }
                    scheduleCurrent(current);
                    if (!receipt.accepted()) bindings.economicCompletionReady(handle.owner);
                    if (!receipt.accepted() || current.canPrepareNext() || current.machine().operation().isEmpty() || current.machine().outputAdmission().isPresent()) ready.run();
                }
                catch (CompletionException unavailable) {
                    if (!(unavailable.getCause() instanceof TimeoutException))
                        throw new IllegalStateException("station review unavailable", unavailable.getCause());
                    // The original command may already have committed. Read its
                    // authoritative successor; never replay an old attendance tick
                    // against a possibly newer operation or fabricate acceptance.
                    replyFacts = null; continuation.consume();
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_STATION_REPLY_WAIT owner={} result=UNKNOWN reconciling=true", handle.owner);
                    reply = FrontierV3RetainedOwnerAsk.<PersistentProductionStation.Command, PersistentProductionStation.Receipt>ask(handle.actor,
                            PersistentProductionStation.Read::new, system,
                            () -> handle.failed() || handle.stock.failed(), ignored -> {}, Duration.ofSeconds(3));
                    reply.whenComplete((ignored, failure) -> { bindings.economicCompletionReady(handle.owner); ready.run(); });
                }
            }
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            if (handle.failed() || handle.stock.failed()) throw new IllegalStateException("production station participant stopped");
            if (reply != null && !reply.isDone()) return;
            adoptCompleted(level);
            if (reply != null) return; // Includes a completed Read not yet adopted.
            var state = handle.state().orElse(null); var stock = handle.stock.state().orElse(null);
            if (state == null || stock == null) return;
            subscribeRepairTarget(state);
            if (!continuation.ready(level.getGameTime(), this::publicationSequence)) { scheduleCurrent(state); return; }
            continuation.consume("REVIEWING");
            if (state.canPrepareNext() || state.machine().operation().isEmpty()) {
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
            if (reply != null) return; // Reply adoption owns its successor.
            if (continuation.observation().isPresent()) { continuation.schedule(); return; }
            if (hasCurrentDeadline(state)) {
                currentReviews.schedule(handle.owner, state.nextReviewTick()); ownerDeadlines.schedule(handle.owner, state.nextReviewTick());
            }
        }
        private void waitForCurrentInput(ServerLevel level, ProductionStationOwnerState state) {
            // Caller observed absent stock. Do not recapture a publication
            // which could have arrived between the absence check and this arm.
            arm(level, capture(state, null), OptionalLong.empty(), "STATION_STOCK_PUBLICATION");
        }
        private void reviewCurrent(ServerLevel level, ProductionStationOwnerState state, ResourceStockState stock) {
            if (reply != null) return;
            if (handle.failed() || handle.stock.failed()) throw new IllegalStateException("production station participant stopped");
            if (!continuation.ready(level.getGameTime(), this::publicationSequence)) { scheduleCurrent(state); return; }
            continuation.consume("REVIEWING");
            // Capture before any absence/contact check; a racing publication
            // must remain newer when the resulting condition is armed.
            var observed = capture(state, stock);
            var automaticSupply = state.supply().filter(order -> bootstrap.ruleset().production().require(order.recipe()).processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC);
            if (automaticSupply.isPresent() && (state.machine().operation().isEmpty() || state.machine().operation().orElseThrow().transformed()) && state.pending().isEmpty()) {
                reviewWithoutAttendance(level, state, observed); return;
            }
            if (state.machine().operation().isEmpty()) return;
            var recipe = bootstrap.ruleset().production().require(state.machine().operation().orElseThrow().recipeId());
            if (recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC || state.worker().isEmpty() || state.machine().operation().orElseThrow().transformed()) {
                reviewWithoutAttendance(level, state, observed); return;
            }
            var worker = residents.get(state.worker().orElseThrow().execution().actorId());
            var authorityView = worker.authorityView().orElse(null);
            var authority = authorityView == null ? null : authorityView.state();
            var bodyView = worker.bodyView().orElse(null);
            if (authority == null || bodyView == null) {
                // Consuming a known material result need not wait for another
                // body publication. No attendance means no earned worker time.
                if (state.pending().isPresent()) { reviewWithoutAttendance(level, state, observed); return; }
                arm(level, observed, OptionalLong.empty(), "STATION_WORKER_PUBLICATION");
                return;
            }
            var body = bodyView.state(); boolean arrived = false;
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), worker.declaration().id()));
            var execution = state.worker().orElseThrow().execution();
            boolean needsAttendance = state.pending().isEmpty() && !state.machine().operation().orElseThrow().transformed();
            if (authority.permitsActuation(execution) && body.travel().isEmpty()
                    && body.body().location().supportingSurface().equals(state.station().workerStation())) {
                if (entity instanceof Villager resident) {
                    var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(worker.declaration().id()));
                    var facts = ActorActuationFacts.owned(body.body().owner(), body.body().location(), Optional.ofNullable(binding), authority);
                    if (binding != null && facts.executionAdmitted() && FrontierV3ActorActuation.current(facts,
                            new ActorActuationId(new ActorBodyId(worker.declaration().id(), binding.authorityEpoch()), execution), resident))
                        arrived = FrontierV3SemanticMovement.arrived(level, resident, state.station().workerStation());
                    if (!arrived && needsAttendance) {
                        arm(level, observed, hasCurrentDeadline(state) ? OptionalLong.of(Math.max(state.nextReviewTick(), level.getGameTime() + 1))
                                : OptionalLong.of(level.getGameTime() + 1), "STATION_NATIVE_CONTACT_RECHECK");
                        return;
                    }
                } else {
                    arrived = FrontierV3BodyVacancy.read(level, body).isPresent();
                    if (!arrived && needsAttendance) {
                        arm(level, observed, hasCurrentDeadline(state) ? OptionalLong.of(Math.max(state.nextReviewTick(), level.getGameTime() + 1))
                                : OptionalLong.of(level.getGameTime() + 1), "STATION_NATIVE_CONTACT_RECHECK");
                        return;
                    }
                }
            }
            var definition = bootstrap.ruleset().workCatalog().require(recipe.product().itemKind(), WorkOperation.PRODUCE);
            var household = bindings.activities().get(state.home());
            int speed = ResidentWorkStatistics.slowed(ResidentWorkStatistics.speedPermille(authority.profile().orElseThrow(), definition, bootstrap.ruleset().workCatalog()),
                    OrdinaryWorkReadiness.fitnessPermille(bootstrap.ruleset(), household == null ? null : household.state().orElse(null), authority.owner().subject(), level.getGameTime()));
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
                                "burnRemaining", state.machine().burnRemaining(level.getGameTime()),
                                "requiredMilliWork", operation.progress().map(WorkProgress::requiredMilliWork).orElse(-1L),
                                "speedPermille", speed,
                                "recipeWorkUnits", definition.workUnits(), "ruleset", bootstrap.ruleset().id()));
            }
            var versions = new HashMap<>(observed.observed());
            versions.put(worker.authorityId(), authorityView.sequence()); versions.put(worker.bodyId(), bodyView.sequence());
            replyFacts = new OwnerVersionDependency(versions);
            reply = AskPattern.<PersistentProductionStation.Command,PersistentProductionStation.Receipt>ask(handle.actor,
                    answer -> new PersistentProductionStation.Review(level.getGameTime(), Optional.of(attendance),
                            Optional.ofNullable(bindings.equipment().get(state.machine().operation().orElseThrow().outputId()))
                                .flatMap(FrontierV3SecurityOwners.EquipmentHandle::state), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); FrontierV3OwnedProductionStations.this.ready.run(); });
        }
        private void reviewWithoutAttendance(ServerLevel level, ProductionStationOwnerState state, OwnerVersionDependency observed) {
            replyFacts = observed;
            reply = AskPattern.<PersistentProductionStation.Command, PersistentProductionStation.Receipt>ask(handle.actor,
                    answer -> new PersistentProductionStation.Review(level.getGameTime(), Optional.empty(),
                            state.machine().operation().flatMap(operation -> Optional.ofNullable(bindings.equipment().get(operation.outputId())))
                                    .flatMap(FrontierV3SecurityOwners.EquipmentHandle::state), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            reply.whenComplete((ignored, error) -> { bindings.economicCompletionReady(handle.owner); FrontierV3OwnedProductionStations.this.ready.run(); });
        }
        private void preparationFinished() {
            var home = bindings.activities().get(handle.state().orElseThrow().home());
            if (home != null) bindings.economicClientReady(home.owner);
        }
        private boolean prepareSupply(ServerLevel level, FrontierV3ResidentEnvironment environment, ProductionStationOwnerState state, ResourceStockState stock) {
            if (state.supply().isPresent() || !state.canPrepareNext()) return false;
            var economy = bindings.economies().get(state.home());
            if (economy == null || economy.state().isEmpty()) return false;
            var decision = economy.state().orElseThrow();
            var plan = decision.production().filter(value -> value.sequence() == decision.productionAdmitted()
                    && stock.allocations().plan().equals(Optional.of(value))).orElse(null);
            if (plan == null) return false;
            var order = plan.step(state.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElse(null);
            if (order == null || !stock.allocations().acceptsPreparation(order)) { preparationFinished(); return false; }
            ProductionStationOwnerState.Changed preparation;
            try { preparation = state.prepared(order); }
            catch (IllegalArgumentException changed) {
                bindings.economicClientReady(economy.owner); preparationFinished(); return false;
            }
            reply = AskPattern.<PersistentProductionStation.Command, PersistentProductionStation.Receipt>ask(handle.actor,
                    answer -> new PersistentProductionStation.Prepare(order, Optional.of(preparation), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            reply.whenComplete((ignored, failure) -> { bindings.economicCompletionReady(handle.owner); ready.run(); });
            return true;
        }
    }
}
