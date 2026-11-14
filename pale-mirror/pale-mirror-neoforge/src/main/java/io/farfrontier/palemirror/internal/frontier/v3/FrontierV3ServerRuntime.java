package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.AdvanceResult;
import io.farfrontier.palemirror.frontier.v3.api.CheckpointImage;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalState;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalStateAccess;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.FrontierProjection;
import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionCommitter;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierStore;
import io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotReceipt;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord;
import io.farfrontier.palemirror.frontier.v3.model.DiagnosticCaptureScope;
import io.farfrontier.palemirror.frontier.v3.model.DiagnosticRuntimeIdentity;

import java.util.Objects;
import java.util.Optional;

/**
 * Server-thread lifecycle owner for one v3 world.
 *
 * <p>It is intentionally independent from the frozen V2 runtime. A real NeoForge event bridge
 * will call {@link #tick(WorkBudget)} once per running server tick; this host owns fresh creation,
 * verified recovery, bounded checkpointing and orderly shutdown.</p>
 */
final class FrontierV3ServerRuntime<S, P extends FrontierProjection> {
    private final FrontierEngineConfiguration<S, P> configuration;
    private final FrontierStore store;
    private final FrontierV3ScheduledPreparation<S> preparations;
    private boolean ownsPreparations = true;
    private final int checkpointIntervalTicks;
    /** Explicit host-owned identity, deliberately carried across every reducer entry. */
    private final DiagnosticRuntimeIdentity diagnosticRuntimeIdentity;
    private FrontierCanonicalStateAccess<S, P> engine;
    private FrontierV3RuntimeStatus status;
    private SimInstant instant;
    private int ticksSinceCheckpoint;
    private long pendingOrdinaryTicks;
    private CommandId pendingCommand;
    private long commandPreparationInvalidations;
    private long environmentalSamples;
    private long yieldedEnvironmentalSamples;
    private String lastPreparationInvalidator = "none";
    enum CommandCompletion { PROTOCOL, OWNER }
    private final java.util.EnumMap<CommandCompletion, Runnable> commandContinuations =
            new java.util.EnumMap<>(CommandCompletion.class);
    /**
     * One immutable defensive image for the current canonical tick/revision.  Physical adapters
     * routinely inspect it several times in one server tick; rebuilding it would clone the full
     * canonical byte snapshot for every read without creating any new canonical evidence.
     */
    private CheckpointImage cachedCheckpoint;
    private java.util.concurrent.Future<CheckpointImage> checkpointEncoding;
    private FrontierFileStore.SnapshotSubmission checkpointPublication;
    private long checkpointSequence;
    private int capturedCheckpointTicks;

    private FrontierV3ServerRuntime(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, TransactionCommitter committer, int checkpointIntervalTicks, RecoveryImage recovered,
            RuntimeException startupFailure, DiagnosticRuntimeIdentity diagnosticRuntimeIdentity
    ) {
        this.preparations = new FrontierV3ScheduledPreparation<>(Objects.requireNonNull(configuration, "configuration").scheduledPlanner(), configuration.worldId().value(),
                io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.SPEC.isLoaded()
                        ? io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.ADVICE_WORKERS.get()
                        : io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.ADVICE_WORKERS.getDefault());
        this.configuration = configuration.withScheduledPlanner(preparations)
                .withTransactionCommitter(Objects.requireNonNull(committer, "transaction committer"));
        this.store = Objects.requireNonNull(store, "store");
        this.diagnosticRuntimeIdentity = Objects.requireNonNull(diagnosticRuntimeIdentity, "diagnostic runtime identity");
        if (checkpointIntervalTicks < 1) throw new IllegalArgumentException("checkpoint interval must be positive");
        this.checkpointIntervalTicks = checkpointIntervalTicks;
        if (startupFailure != null) {
            status = FrontierV3RuntimeStatus.quarantined(startupFailure);
            return;
        }
        try {
            RecoveryImage image = recovered == null ? store.recover(configuration.worldId()) : recovered;
            if (!configuration.worldId().equals(image.worldId())) throw new IllegalArgumentException("recovery image belongs to a different Frontier world");
            try (DiagnosticCaptureScope ignored = DiagnosticCaptureScope.open(diagnosticRuntimeIdentity)) {
                engine = image.checkpoint().isEmpty() && image.walTail().isEmpty()
                        ? FrontierEngines.createCanonicalStateAccess(this.configuration)
                        : FrontierEngines.recoverCanonicalStateAccess(this.configuration, image);
            }
            cachedCheckpoint = engine.checkpoint();
            instant = cachedCheckpoint.instant();
            status = FrontierV3RuntimeStatus.active();
        } catch (RuntimeException error) {
            status = FrontierV3RuntimeStatus.quarantined(error);
        }
    }

    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> start(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, int checkpointIntervalTicks
    ) {
        return start(configuration, store, checkpointIntervalTicks, DiagnosticRuntimeIdentity.unavailable());
    }

    /** Host composition must pass a factual identity; unscoped fixture callers remain visibly degraded. */
    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> start(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, int checkpointIntervalTicks, DiagnosticRuntimeIdentity identity
    ) {
        return new FrontierV3ServerRuntime<>(configuration, store, new FrontierStoreTransactionCommitter(store), checkpointIntervalTicks, null, null, identity);
    }

    /** Starts from one already-verified recovery image, avoiding a second store read after profile selection. */
    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> startRecovered(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, RecoveryImage recovered, int checkpointIntervalTicks
    ) {
        return startRecovered(configuration, store, recovered, checkpointIntervalTicks, DiagnosticRuntimeIdentity.unavailable());
    }

    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> startRecovered(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, RecoveryImage recovered, int checkpointIntervalTicks, DiagnosticRuntimeIdentity identity
    ) {
        return new FrontierV3ServerRuntime<>(configuration, store, new FrontierStoreTransactionCommitter(store), checkpointIntervalTicks,
                Objects.requireNonNull(recovered, "recovered image"), null, identity);
    }

    /** Host composition supplies its physical-admission write-ahead participant explicitly. */
    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> startRecovered(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, RecoveryImage recovered,
            int checkpointIntervalTicks, DiagnosticRuntimeIdentity identity, TransactionCommitter committer
    ) {
        return new FrontierV3ServerRuntime<>(configuration, store, committer, checkpointIntervalTicks,
                Objects.requireNonNull(recovered, "recovered image"), null, identity);
    }

    /** Preserves visible fail-closed lifecycle state when recovery selection itself is invalid. */
    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> failedStart(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, int checkpointIntervalTicks, RuntimeException failure
    ) {
        return failedStart(configuration, store, checkpointIntervalTicks, failure, DiagnosticRuntimeIdentity.unavailable());
    }

    static <S, P extends FrontierProjection> FrontierV3ServerRuntime<S, P> failedStart(
            FrontierEngineConfiguration<S, P> configuration, FrontierStore store, int checkpointIntervalTicks, RuntimeException failure, DiagnosticRuntimeIdentity identity
    ) {
        return new FrontierV3ServerRuntime<>(configuration, store, new FrontierStoreTransactionCommitter(store), checkpointIntervalTicks, null,
                Objects.requireNonNull(failure, "startup failure"), identity);
    }

    void observePublications(io.farfrontier.palemirror.frontier.v3.api.CanonicalPublicationObserver<S> observer) {
        if (engine != null) engine.observePublications(observer);
    }

    FrontierV3RuntimeStatus status() { return status; }

    FrontierExecutionMetrics executionMetrics() { return configuration.executionMetrics(); }
    String traceWorld() { return configuration.worldId().value(); }

    /** Last authoritative instant remains readable when execution is stopped or quarantined; no snapshot encoding. */
    java.util.OptionalLong calendarInstant() {
        return engine == null ? java.util.OptionalLong.empty()
                : java.util.OptionalLong.of(engine.canonicalState().instant().ticks());
    }

    /**
     * Returns an encoded image for persistence or explicit diagnostic/export boundaries.
     *
     * <p>Ordinary server-thread adapters use {@link #canonicalState()} or {@link #executionView()}
     * without encoding. All mutations still enter {@link #submit(FrontierCommand)}.</p>
     */
    Optional<CheckpointImage> checkpointImage() {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        if (cachedCheckpoint == null) cachedCheckpoint = engine.checkpoint();
        return Optional.of(cachedCheckpoint);
    }

    /** Read-only continuation metadata without snapshot encoding or resource-image copying. */
    Optional<io.farfrontier.palemirror.frontier.v3.api.FrontierExecutionView> executionView() {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        return Optional.of(engine.executionView());
    }

    boolean retainsScheduledAction(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction action) {
        return status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE && engine.retainsScheduledAction(action);
    }

    boolean signalScheduledReadiness(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction expected) {
        return status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE && engine.signalScheduledReadiness(expected);
    }

    /** Host-owned bounded executor; callers capture immutable inputs before submission. */
    <T> Optional<java.util.concurrent.Future<T>> prepareReadOnly(java.util.function.Supplier<T> calculation) {
        return preparations.prepareValue(calculation);
    }
    /** Composition transfers lifecycle ownership, retaining one shared computation service.
     * Its readiness wakes both independent native owners and the world/Hive borrower. */
    FrontierV3ScheduledPreparation<S> transferPreparations(Runnable residentReady) {
        if (!ownsPreparations) throw new IllegalStateException("world computations already transferred");
        Objects.requireNonNull(residentReady); ownsPreparations = false;
        preparations.onReady(() -> { residentReady.run(); readiness.run(); });
        return preparations;
    }
    /** Immutable recommendations only. The owning adapter revalidates before submitting effects. */
    <T> Optional<java.util.concurrent.CompletableFuture<java.util.List<T>>> prepareRealtimeBatch(
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner owner,
            java.util.List<? extends java.util.function.Supplier<T>> calculations) {
        if(status.kind()!=FrontierV3RuntimeStatus.Kind.ACTIVE)return Optional.empty();
        return preparations.prepareRealtimeBatch(owner,calculations);
    }

    <T> Optional<java.util.concurrent.CompletableFuture<T>> prepareOwnerSlices(
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner owner,
            io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency urgency,
            java.util.function.Supplier<Optional<T>> slice) {
        if(status.kind()!=FrontierV3RuntimeStatus.Kind.ACTIVE)return Optional.empty();
        return preparations.prepareOwnerSlices(owner,urgency,slice);
    }

    Optional<io.farfrontier.palemirror.frontier.v3.api.CommandAdmissionCapacity> commandAdmissionCapacity() {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        return Optional.of(engine.commandAdmissionCapacity());
    }
    boolean pendingCalculation() { return engine.hasPendingCalculation(); }
    boolean awaitingCanonicalPredecessor() {
        return engine.hasPendingCommit() || engine.hasPendingCalculation() && inOrdinaryPersistenceTurn();
    }
    boolean inOrdinaryPersistenceTurn() {
        return store instanceof FrontierFileStore files && files.inTurn();
    }

    /** Returns the exact immutable state/revision/instant for an owning server-thread adapter. */
    Optional<FrontierCanonicalState<S>> canonicalState() {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        return Optional.of(engine.canonicalState());
    }

    /**
     * Compatibility name for physical executors that need only the immutable current state.
     * It is intentionally not decoded from a checkpoint: snapshots are persistence boundaries,
     * not the ordinary materialization read path.
     */
    Optional<S> decodedState() {
        return canonicalState().map(FrontierCanonicalState::state);
    }

    void pinCommandReceipt(io.farfrontier.palemirror.frontier.v3.api.CommandId id) {
        if (engine == null) throw new IllegalStateException("no canonical receipt owner");
        engine.pinCommandReceipt(id);
    }
    void releaseCommandReceipt(io.farfrontier.palemirror.frontier.v3.api.CommandId id) {
        if (engine == null) throw new IllegalStateException("no canonical receipt owner");
        engine.releaseCommandReceipt(id);
    }
    Optional<io.farfrontier.palemirror.frontier.v3.api.CommandReceipt> commandReceipt(io.farfrontier.palemirror.frontier.v3.api.CommandId id) {
        return engine == null ? Optional.empty() : engine.commandReceipt(id);
    }

    /**
     * Read-only retained ownership for native lifetime/field fences, including quarantine.
     * Quarantine suspends execution; it does not surrender already-owned physical cells
     * to a second simulation. Passive body admission preserves native storage, not execution;
     * never use this view to resume commands or advance canonical projection writes.
     * Failed startup without a recovered engine supplies no invented ownership.
     */
    Optional<S> passiveOwnershipState() {
        return engine == null ? Optional.empty() : Optional.of(engine.canonicalState().state());
    }

    Optional<CommandResult> submit(FrontierCommand command) {
        Objects.requireNonNull(command, "command");
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        // Native callbacks run outside the ordinary persistence turn. A real command
        // invalidates unpublished preparation in the kernel; mere native reads do not.
        if (awaitingCanonicalPredecessor()) return Optional.of(new CommandResult.Pending(command.id(),
                engine.canonicalState().revision(), CommandResult.Pending.Reason.PREDECESSOR));
        if (!ensureTransactionHeadroom(1)) {
            // A snapshot may still be encoding/publishing in this ordinary
            // persistence turn. Capacity waiting has not admitted the command;
            // it is not an inactive runtime or permission for its native effect.
            return status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE
                    ? Optional.of(new CommandResult.Pending(command.id(), engine.canonicalState().revision(),
                            CommandResult.Pending.Reason.PREDECESSOR)) : Optional.empty();
        }
        boolean prepared = engine.hasPendingCalculation();
        CommandResult result;
        try (DiagnosticCaptureScope ignored = DiagnosticCaptureScope.open(diagnosticRuntimeIdentity)) {
            result = engine.submit(command);
        }
        if (prepared && !engine.hasPendingCalculation()) {
            commandPreparationInvalidations++;
            lastPreparationInvalidator = command.payload().type();
            if (commandPreparationInvalidations <= 8 || commandPreparationInvalidations % 128 == 0)
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                        "PMV3_PREPARATION_INVALIDATED count={} command={} payload={} revision={} result={}",
                        commandPreparationInvalidations, command.id().value(), command.payload().type(),
                        engine.canonicalState().revision().value(), result.getClass().getSimpleName());
        }
        if (result instanceof CommandResult.Pending pending && pending.reason() == CommandResult.Pending.Reason.DURABILITY)
            pendingCommand = command.id();
        cachedCheckpoint = null;
        if (engine.status().kind() == io.farfrontier.palemirror.frontier.v3.api.EngineStatus.Kind.QUARANTINED) {
            status = new FrontierV3RuntimeStatus(FrontierV3RuntimeStatus.Kind.QUARANTINED, engine.status().failureDetail());
            engine.failureCause().ifPresent(error -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error(
                    "PMV3_QUARANTINE primary command={} detail={}", command.id().value(), status.detail().orElse(""), error));
        }
        return Optional.of(result);
    }

    /** Non-replayable native callbacks establish their predecessor BEFORE reading
     * state/building a command. Never rebase a payload built against an old revision.
     * Ordinary PM turns retain cooperative semantics, including nested block hooks. */
    void settleNativeBoundary() {
        if (status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE && engine.hasPendingCommit()
                && store instanceof FrontierFileStore files && !files.inTurn()) {
            // A native/player callback cannot acknowledge an unpublished predecessor.
            // This explicit external boundary drains; ordinary executor turns never do.
            while (!publishDurability()) {
                if (engine.failureCause().isPresent()) { quarantine(engine.failureCause().orElseThrow()); return; }
                files.finishRequiredWrites();
            }
            cachedCheckpoint = null;
        }
    }

    /** Ephemeral continuation of an already-retained command, never a second mutation owner.
     * Durable recovery remains with the producer's operation/intent journal. */
    void afterCommand(CommandResult result, Runnable continuation) {
        afterCommand(result, CommandCompletion.OWNER, continuation);
    }
    void afterCommand(CommandResult result, CommandCompletion completion, Runnable continuation) {
        if (result instanceof CommandResult.Accepted) continuation.run();
        else if (result instanceof CommandResult.Pending pending && pending.reason() == CommandResult.Pending.Reason.DURABILITY) {
            if (!pending.commandId().equals(pendingCommand)) throw new IllegalStateException("foreign pending command continuation");
            commandContinuations.put(completion, Objects.requireNonNull(continuation));
        }
    }
    void afterCommandReceipt(CommandId id, Runnable continuation) {
        if (commandReceipt(id).isPresent()) continuation.run();
        else if (id.equals(pendingCommand)) commandContinuations.put(CommandCompletion.OWNER, Objects.requireNonNull(continuation));
    }
    private boolean publishDurability() {
        if (!engine.advanceDurability()) return false;
        cachedCheckpoint = null;
        if (pendingCommand != null) {
            if (commandReceipt(pendingCommand).isEmpty()) throw new IllegalStateException("durable command lost its exact receipt");
            var continuations = java.util.List.copyOf(commandContinuations.values());
            pendingCommand = null;
            commandContinuations.clear();
            for (var continuation : continuations) continuation.run();
        }
        return !engine.hasPendingCommit();
    }

    Optional<P> projection(io.farfrontier.palemirror.frontier.v3.api.ProjectionQuery query) {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        return Optional.of(engine.projection(query));
    }

    Optional<AdvanceResult> tick(WorkBudget budget) {
        return advanceOne(budget, true);
    }

    /** Host time is observed before the disk gate, but consumed only inside an
     * admitted persistence turn. Pauses/operator advances do not accrue it. */
    void observeOrdinaryHostTick() {
        if (status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) {
            pendingOrdinaryTicks = Math.addExact(pendingOrdinaryTicks, 1L);
            traceClockState("HOST_TICK");
        }
    }
    long pendingOrdinaryTicks() { return pendingOrdinaryTicks; }
    Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction> pendingScheduledCalculation() {
        return engine == null ? Optional.empty() : engine.pendingScheduledCalculation();
    }
    String preparationDiagnostic() {
        String base = preparations.diagnostic(engine != null && engine.hasPendingCalculation());
        return base.substring(0, base.length() - 1) + ",\"commandInvalidations\":" + commandPreparationInvalidations
                + ",\"advisoryQueue\":" + (engine == null ? "null" : FrontierV3AdvisoryDiagnosticJson.render(engine.advisoryStatus()))
                + ",\"lastInvalidatingPayload\":" + new com.google.gson.Gson().toJson(lastPreparationInvalidator)
                + ",\"readyDelivery\":" + readyDeliveryDiagnostic.get()
                + ",\"ordinaryBudgetExhaustions\":" + new com.google.gson.Gson().toJson(ordinaryBudgetExhaustions)
                + ",\"ordinaryYields\":" + new com.google.gson.Gson().toJson(ordinaryYields)
                + ",\"environmentalSamples\":" + environmentalSamples + ",\"yieldedEnvironmentalSamples\":" + yieldedEnvironmentalSamples + "}";
    }

    void onReady(Runnable listener) { onReady(listener, () -> "null"); }
    void onReady(Runnable listener, java.util.function.Supplier<String> deliveryDiagnostic) {
        readyDeliveryDiagnostic = Objects.requireNonNull(deliveryDiagnostic);
        readiness = Objects.requireNonNull(listener);
        preparations.onReady(listener);
        if (store instanceof FrontierFileStore files) files.onReady(listener);
    }
    /** Worker notification only; the listener queues and rechecks the owner. */
    void signalCalculationReady() { readiness.run(); }
    private final FrontierV3ResponsiveWork responsiveWork = new FrontierV3ResponsiveWork();
    /** Derived opaque keys deduplicate notifications only, never select domain behavior. */
    void enqueueResponsive(Object key, java.util.function.BooleanSupplier work) {
        if (responsiveWork.offer(key, work)) readiness.run();
    }
    void runResponsiveWork(long nativeTick) {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE || !publishDurability()) return;
        responsiveWork.drain(nativeTick, (long)
                (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D),
                System::nanoTime, () -> status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE
                    && !awaitingCanonicalPredecessor()
                    && commandAdmissionCapacity().map(value -> value.hasCausalHeadroom()).orElse(false));
    }
    private volatile Runnable readiness = () -> { };
    private java.util.function.Supplier<String> readyDeliveryDiagnostic = () -> "null";
    private Optional<WorkBudget> ordinaryTurnBudget = Optional.empty();
    private final java.util.Map<String, Long> ordinaryBudgetExhaustions = new java.util.TreeMap<>();
    private Long ordinaryBoundary;
    private String lastBudgetCause = "";
    private final java.util.Map<String, Long> ordinaryYields = new java.util.TreeMap<>();
    private boolean physicalFirst;
    private static final long MAX_READY_PREFIX_NANOS = 2_000_000L;
    /** One allowance per observed host tick, shared by all ready continuations. */
    void beginOrdinaryTurn(WorkBudget budget) { ordinaryTurnBudget = Optional.of(Objects.requireNonNull(budget)); lastBudgetCause = ""; traceClockState("BUDGET_GRANTED"); }
    void resumeOrdinaryTurn() { resumeOrdinaryTurn(System::nanoTime); }
    /** Fair admission between the observed-time owner and physical producers.
     * Starting another durable physical write before every clock attempt can
     * indefinitely pin time even while individual WAL writes finish normally.
     * Both producers retain their existing budgets, predecessors and receipts. */
    void resumeOrdinaryAndPhysical(Runnable physical) {
        Objects.requireNonNull(physical);
        if (ordinaryTurnBudget.isEmpty() || (pendingOrdinaryTicks == 0 && ordinaryBoundary == null)) {
            if (status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) physical.run();
            return;
        }
        boolean nativeFirst = physicalFirst;
        physicalFirst = !physicalFirst;
        if (nativeFirst && status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) physical.run();
        if (status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) resumeOrdinaryTurn();
        if (!nativeFirst && status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) physical.run();
    }
    /** Host clock bounds only the disposable slice; canonical time still comes from observed ticks. */
    void resumeOrdinaryTurn(java.util.function.LongSupplier hostClock) {
        boolean progressed = false;
        if (ordinaryTurnBudget.isEmpty()) ordinaryYields.merge("NO_ALLOWANCE", 1L, Long::sum);
        // Keep cheap already-ready transitions in the same persistence turn.
        // A costly action or an asynchronous boundary yields immediately; every
        // prefix still spends the one original observed-tick allowance.
        long prefixStarted = hostClock.getAsLong();
        while (ordinaryTurnBudget.isPresent()) {
            var budget = ordinaryTurnBudget.orElseThrow();
            var quantum = new WorkBudget(1, budget.maxWeight(), Math.min(8, budget.maxClassificationEvaluations()),
                    Math.min(1, budget.maxExecutionEvaluations()), budget.maxActionWeight());
            long before = instant.ticks();
            var result = advanceOrdinaryTime(quantum);
            if (result.isEmpty()) { ordinaryYields.merge("NO_RESULT", 1L, Long::sum); break; }
            var used = result.orElseThrow().consumed();
            ordinaryTurnBudget = used.remaining(budget);
            // A retained exact calculation may finish under its original
            // admission even after the last execution check was spent. Once
            // it finishes, do not spin through classifications without a slot
            // for another action; only an observed host tick renews admission.
            if (!engine.hasPendingCalculation() && ordinaryTurnBudget
                    .filter(left -> left.maxExecutionEvaluations() == 0).isPresent())
                ordinaryTurnBudget = Optional.empty();
            if (ordinaryTurnBudget.isEmpty()) {
                lastBudgetCause = used.actions() == budget.maxActions() ? "ACTIONS"
                        : used.weight() == budget.maxWeight() ? "WEIGHT"
                        : used.classifications() == budget.maxClassificationEvaluations() ? "CLASSIFICATIONS"
                        : used.executions() == budget.maxExecutionEvaluations() ? "EXECUTIONS" : "UNKNOWN";
                if (used.actions() == budget.maxActions()) ordinaryBudgetExhaustions.merge("ACTIONS", 1L, Long::sum);
                if (used.weight() == budget.maxWeight()) ordinaryBudgetExhaustions.merge("WEIGHT", 1L, Long::sum);
                if (used.classifications() == budget.maxClassificationEvaluations()) ordinaryBudgetExhaustions.merge("CLASSIFICATIONS", 1L, Long::sum);
                if (used.executions() == budget.maxExecutionEvaluations()) ordinaryBudgetExhaustions.merge("EXECUTIONS", 1L, Long::sum);
            }
            boolean advanced = instant.ticks() > before || used.actions() > 0 || used.classifications() > 0 || used.executions() > 0;
            progressed |= advanced;
            String yield = !advanced ? "NO_PROGRESS" : used.weight() > 1 ? "WEIGHTED_ACTION"
                    : engine.hasPendingCalculation() ? "CALCULATION" : engine.hasPendingCommit() ? "DURABILITY"
                    : pendingOrdinaryTicks == 0 && ordinaryBoundary == null ? "CAUGHT_UP"
                    : hostClock.getAsLong() - prefixStarted >= MAX_READY_PREFIX_NANOS ? "HOST_SLICE" : null;
            if (yield != null) { ordinaryYields.merge(yield, 1L, Long::sum); break; }
        }
        if (ordinaryTurnBudget.isPresent() && (pendingOrdinaryTicks > 0 || ordinaryBoundary != null)
                && !engine.hasPendingCalculation() && !engine.hasPendingCommit()
                && progressed)
            readiness.run();
    }

    Optional<AdvanceResult> advanceOrdinaryTime(WorkBudget budget) {
        if (pendingOrdinaryTicks == 0 && ordinaryBoundary == null) return Optional.empty();
        // Preserve each causal readiness/audit boundary, but permit several in
        // one durability turn. All share the original execution AND assessment
        // allowance; physical executors are not replayed and checkpoint debt is
        // never acknowledged merely because a WAL prefix was queued.
        long target = Math.addExact(instant.ticks(), Math.min(pendingOrdinaryTicks,
                Math.max(1, checkpointIntervalTicks - ticksSinceCheckpoint)));
        var trace = FrontierV3DelayTrace.attempt(configuration.worldId().value(), instant.ticks(), target, budget);
        AdvanceResult combined = null;
        try {
        AdvanceResult latest = null;
        var remaining = Optional.of(budget);
        var transactions = new java.util.ArrayList<io.farfrontier.palemirror.frontier.v3.api.TransactionId>();
        int actions = 0, weight = 0, classifications = 0, executions = 0;
        while ((instant.ticks() < target || ordinaryBoundary != null) && remaining.isPresent()) {
            long before = instant.ticks();
            if (ordinaryBoundary == null) {
                long boundary = engine.nextExecutionBoundary().map(value -> Math.max(1L, value.ticks() - before))
                        .orElse(target - before);
                ordinaryBoundary = before + Math.min(target - before, boundary);
            }
            // A yield is not a new simulation interval. In particular, draining
            // several actions due together must not add a tick to each successor.
            var result = advanceInterval(Math.toIntExact(Math.max(0, ordinaryBoundary - before)), remaining.orElseThrow(), true);
            pendingOrdinaryTicks = Math.subtractExact(pendingOrdinaryTicks, instant.ticks() - before);
            if (result.isEmpty()) break; // Preserve consumption from any completed prefix.
            latest = result.orElseThrow(); transactions.addAll(latest.transactions());
            if (latest.deferredAction().isEmpty() && !engine.hasPendingCommit()) ordinaryBoundary = null;
            var used = latest.consumed();
            actions += used.actions(); weight += used.weight(); classifications += used.classifications(); executions += used.executions();
            remaining = used.remaining(remaining.orElseThrow());
            if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE || latest.deferredAction().isPresent()
                    || engine.hasPendingCommit()) break;
        }
        if (latest == null) {
            return Optional.empty();
        }
        combined = new AdvanceResult(latest.revision(), latest.instant(), transactions, latest.deferredAction(),
                latest.simulationLagTicks(), latest.status(), new io.farfrontier.palemirror.frontier.v3.kernel.WorkConsumption(
                        actions, weight, classifications, executions));
        return Optional.of(combined);
        } finally { FrontierV3DelayTrace.close(trace, instant.ticks(), pendingOrdinaryTicks, combined); }
    }

    /** Random environmental samples have no retained player intent. Yield them before
     * any effect while an exact calculation owns publication; Minecraft samples again.
     * Explicit player/entity interactions keep their ordinary native boundary. */
    private final FrontierV3EnvironmentalAdmission environmentalAdmission = new FrontierV3EnvironmentalAdmission(System::nanoTime);
    void beginEnvironmentalTurn(long allowanceNanos) { environmentalAdmission.begin(allowanceNanos); }
    boolean runEnvironmentalMutation(java.util.function.BooleanSupplier mutation) {
        return environmentalAdmission.mutate(mutation);
    }
    boolean scheduledNativeTickAvailable() {
        return status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE && !engine.hasPendingCalculation()
                && !engine.hasPendingCommit() && environmentalAdmission.scheduledAvailable();
    }
    void runScheduledNativeTick(Runnable action) { environmentalAdmission.scheduled(action); }
    void runEnvironmentalSample(Runnable sample) {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE || engine.hasPendingCalculation()
                || !environmentalAdmission.sampleAvailable()) {
            yieldedEnvironmentalSamples++; return;
        }
        // Durability publication resumes already-owned native effects. It must
        // precede optional random admission: otherwise an exhausted sample budget
        // can refuse a begun projection write and strand its consumed attempt.
        runPersistenceTurn(() -> {
            if (!environmentalAdmission.run(() -> { environmentalSamples++; sample.run(); })) yieldedEnvironmentalSamples++;
        });
    }

    /** The runtime owns pairing and gating; host callers cannot acknowledge a queued prefix. */
    void runPersistenceTurn(Runnable turn) {
        var trace = FrontierV3DelayTrace.turnsEnabled() ? FrontierV3DelayTrace.turn(configuration.worldId().value(),
                engine == null ? -1 : engine.canonicalState().instant().ticks(), pendingOrdinaryTicks) : null;
        try { runPersistenceTurnOwned(turn); }
        finally { if (trace != null) closeDelayTurn(trace); }
    }
    private String clockTraceGate() {
        // Mirror the actual owner guards: persistence precedes the callback,
        // commit publication precedes clock work, and allowance precedes polling.
        return status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE ? "INACTIVE"
                : pendingOrdinaryTicks == 0 && ordinaryBoundary == null ? "NO_DEBT"
                : store instanceof FrontierFileStore files && files.diagnosticTurnPending() ? "WAL_TURN"
                : engine.hasPendingCommit() ? "COMMIT_CONFIRMATION"
                : ordinaryTurnBudget.isEmpty() ? "BUDGET"
                : engine.hasPendingCalculation() ? "EXACT_CALCULATION" : "READY_DISPATCH";
    }
    private long clockTraceDependency(String gate) {
        if (gate.equals("EXACT_CALCULATION")) {
            var action = pendingScheduledCalculation().orElse(null);
            return action == null ? 0 : preparations.pendingTraceId(action, engine.canonicalState().revision().value());
        }
        return (gate.equals("WAL_TURN") || gate.equals("COMMIT_CONFIRMATION")) && store instanceof FrontierFileStore files
                ? files.diagnosticFlushId() : 0;
    }
    private void traceClockState(String reason) {
        try {
            if (!FrontierV3DelayTrace.statesEnabled() || engine == null) return;
            String gate = clockTraceGate();
            FrontierV3DelayTrace.state(configuration.worldId().value(), engine.canonicalState().instant().ticks(),
                    pendingOrdinaryTicks, gate, clockTraceDependency(gate), lastBudgetCause, ordinaryTurnBudget.isPresent(), reason,
                    engine.hasPendingCalculation(), engine.hasPendingCommit(),
                    store instanceof FrontierFileStore files && files.diagnosticTurnPending());
        } catch (RuntimeException ignored) { }
    }
    private void closeDelayTurn(FrontierV3DelayTrace.Turn trace) {
        String gate = "UNRESOLVED_OBSERVER"; long dependency = 0;
        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction action = null;
        try {
            gate = clockTraceGate(); dependency = clockTraceDependency(gate);
            action = pendingScheduledCalculation().orElse(null); traceClockState("TURN_END");
        } catch (RuntimeException ignored) { /* Unknown remains visible in the trace. */ }
        finally {
            FrontierV3DelayTrace.close(trace, engine == null ? -1 : engine.canonicalState().instant().ticks(), pendingOrdinaryTicks,
                    engine == null ? -1 : engine.canonicalState().revision().value(), gate, dependency,
                    action, ordinaryTurnBudget.orElse(null), lastBudgetCause);
        }
    }
    private void runPersistenceTurnOwned(Runnable turn) {
        Objects.requireNonNull(turn, "persistence turn");
        if (store instanceof FrontierFileStore fileStore) {
            if (!fileStore.tryContinueTurn()) { ordinaryYields.merge("PERSISTENCE_WAIT", 1L, Long::sum); return; }
            try {
                if (!publishDurability()) {
                    engine.failureCause().ifPresent(this::quarantine); return;
                }
                pollCheckpoint();
                cachedCheckpoint = null;
                turn.run();
            }
            finally { fileStore.yieldTurnAsync(); }
        } else turn.run();
    }
    Optional<FrontierFileStore.Pressure> persistencePressure() {
        return store instanceof FrontierFileStore files ? Optional.of(files.pressure()) : Optional.empty();
    }

    /**
     * Advances the ordinary ordered due-action engine by a bounded operator-requested interval.
     * Every unit retains its normal WAL-backed transition. Checkpoints remain periodic within
     * a long request so bounded retained history cannot turn an operator fast-forward into a
     * different, self-quarantining execution path.
     */
    Optional<AdvanceResult> advance(int ticks, WorkBudget budget) {
        if (ticks < 1) throw new IllegalArgumentException("advance ticks must be positive");
        Objects.requireNonNull(budget, "budget");
        AdvanceResult latest = null;
        for (int index = 0; index < ticks; index++) {
            Optional<AdvanceResult> result = advanceOne(budget, true);
            if (result.isEmpty()) return Optional.empty();
            latest = result.orElseThrow();
            if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.of(latest);
        }
        return Optional.of(Objects.requireNonNull(latest, "advanced result"));
    }

    private Optional<AdvanceResult> advanceOne(WorkBudget budget, boolean checkpointWhenDue) {
        return advanceInterval(1, budget, checkpointWhenDue);
    }

    /** Caller has excluded executable physical work on the owning thread. Never crosses due/audit/save boundaries. */
    Optional<AdvanceResult> advanceColdInterval(int maxTicks, WorkBudget budget) {
        if (maxTicks < 1) throw new IllegalArgumentException("cold interval must be positive");
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        long boundary = engine.nextExecutionBoundary().map(value -> Math.max(1L, value.ticks() - instant.ticks()))
                .orElse((long) maxTicks);
        int interval = Math.toIntExact(Math.min(Math.min(maxTicks, boundary),
                Math.max(1, checkpointIntervalTicks - ticksSinceCheckpoint)));
        return advanceInterval(interval, budget, true);
    }

    private Optional<AdvanceResult> advanceInterval(int intervalTicks, WorkBudget budget, boolean checkpointWhenDue) {
        Objects.requireNonNull(budget, "budget");
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        try {
            // A ready backlog can fill retention well before the tick-based save deadline.
            // Reserve the entire bounded turn, or narrow an oversized budget to the actual
            // retention ceiling. Only a confirmed snapshot/WAL compaction releases history.
            int actions = Math.min(budget.maxActions(), configuration.limits().maxTransactions());
            // A previously admitted calculation already owns a place in this
            // retained prefix. It must finish before checkpoint capture; asking
            // for a fresh whole-turn reservation here deadlocks both owners.
            if (engine.hasPendingCalculation()) {
                actions = Math.min(actions, engine.commandAdmissionCapacity().availableTransactions());
                if (actions == 0) throw new IllegalStateException("admitted calculation lost its retained transaction slot");
            }
            if (!ensureTransactionHeadroom(actions)) return Optional.empty();
            WorkBudget retainedBudget = actions == budget.maxActions() ? budget : new WorkBudget(actions, budget.maxWeight(),
                    budget.maxClassificationEvaluations(), Math.min(actions, budget.maxExecutionEvaluations()), budget.maxActionWeight());
            AdvanceResult result;
            long before = instant.ticks();
            try (DiagnosticCaptureScope ignored = DiagnosticCaptureScope.open(diagnosticRuntimeIdentity)) {
                var target = instant.plus(intervalTicks);
                var published = engine.canonicalState().instant();
                result = engine.advanceTo(target.compareTo(published) < 0 ? published : target, retainedBudget);
            }
            // SimInstant advances even when no due action mutates the aggregate, so each server
            // tick has a distinct immutable checkpoint image for adapter observation.
            cachedCheckpoint = null;
            instant = result.instant();
            ticksSinceCheckpoint = Math.addExact(ticksSinceCheckpoint, Math.toIntExact(instant.ticks() - before));
            if (result.status().kind() == io.farfrontier.palemirror.frontier.v3.api.EngineStatus.Kind.QUARANTINED) {
                status = new FrontierV3RuntimeStatus(FrontierV3RuntimeStatus.Kind.QUARANTINED, result.status().failureDetail());
                engine.failureCause().ifPresent(error -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error(
                        "PMV3_QUARANTINE primary instant={} detail={}", instant.ticks(), status.detail().orElse(""), error));
                return Optional.of(result);
            }
            if (checkpointWhenDue && ticksSinceCheckpoint >= checkpointIntervalTicks) {
                try (FrontierExecutionMetrics.Span ignored = FrontierExecutionMetrics.safelyBegin(configuration.executionMetrics(),
                        FrontierExecutionMetrics.Stage.TRANSACTION, "runtime.checkpoint", configuration.worldId().value())) {
                    checkpoint();
                }
            }
            return Optional.of(result);
        } catch (RuntimeException error) {
            quarantine(error);
            return Optional.empty();
        }
    }

    private boolean ensureTransactionHeadroom(int required) {
        if (engine.commandAdmissionCapacity().availableTransactions() >= required) return true;
        if (checkpoint().isEmpty()) return false;
        if (engine.commandAdmissionCapacity().availableTransactions() < required)
            throw new IllegalStateException("confirmed checkpoint did not release required transaction headroom");
        return true;
    }

    Optional<SnapshotReceipt> checkpoint() {
        if (status.kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return Optional.empty();
        if (engine.hasPendingCommit()) return Optional.empty();
        if (store instanceof FrontierFileStore files && files.inTurn()) {
            if (checkpointEncoding == null) {
                if (engine.hasPendingCalculation()) return Optional.empty();
                var encoding = preparations.prepareValue(engine.prepareCheckpoint());
                if (encoding.isEmpty()) return Optional.empty();
                checkpointEncoding = encoding.orElseThrow();
                checkpointSequence = files.checkpointSequence(engine.canonicalState().revision(), configuration.worldId());
                capturedCheckpointTicks = ticksSinceCheckpoint;
            }
            return pollCheckpoint();
        }
        try {
            finishCheckpoint();
            CheckpointImage checkpoint = checkpointImage().orElseThrow();
            RecoveryImage durable = store instanceof FrontierFileStore fileStore
                    ? fileStore.recoverOwned(configuration.worldId()) : store.recover(configuration.worldId());
            Revision persistedRevision = durable.walTail().isEmpty()
                    ? durable.checkpoint().map(value -> value.checkpoint().revision()).orElse(Revision.ZERO)
                    : durable.walTail().getLast().revision();
            if (!checkpoint.revision().equals(persistedRevision)) {
                throw new IllegalStateException("v3 checkpoint revision is not fully represented in WAL");
            }
            long coveredSequence = durable.checkpoint().map(SnapshotRecord::coveredWalSequence).orElse(0L)
                    + durable.walTail().size();
            SnapshotReceipt receipt = store.installSnapshot(new SnapshotRecord(checkpoint, coveredSequence));
            if (!checkpoint.revision().equals(receipt.revision()) || coveredSequence != receipt.snapshotSequence()) {
                throw new IllegalStateException("v3 store returned a mismatched snapshot receipt");
            }
            store.compact(configuration.worldId(), checkpoint.revision());
            // The checksum-bound snapshot and its WAL compaction have succeeded. Only now may
            // the running engine release the same retained transaction history.
            engine.compact(checkpoint.revision());
            ticksSinceCheckpoint = 0;
            return Optional.of(receipt);
        } catch (RuntimeException error) {
            quarantine(error);
            return Optional.empty();
        }
    }

    private Optional<SnapshotReceipt> pollCheckpoint() {
        if (checkpointEncoding == null || !checkpointEncoding.isDone()) return Optional.empty();
        try {
            var files = (FrontierFileStore) store;
            if (checkpointPublication == null)
                checkpointPublication = files.prepareSnapshot(new SnapshotRecord(checkpointEncoding.get(), checkpointSequence));
            var receipt = checkpointPublication.poll();
            if (receipt.isEmpty()) return Optional.empty();
            if (receipt.orElseThrow().snapshotSequence() != checkpointSequence
                    || !receipt.orElseThrow().revision().equals(checkpointEncoding.get().revision()))
                throw new IllegalStateException("async checkpoint returned a foreign prefix receipt");
            engine.compact(receipt.orElseThrow().revision());
            ticksSinceCheckpoint = Math.max(0, ticksSinceCheckpoint - capturedCheckpointTicks);
            checkpointEncoding = null; checkpointPublication = null;
            return receipt;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("checkpoint encoding interrupted", error);
        } catch (java.util.concurrent.ExecutionException error) {
            throw new IllegalStateException("checkpoint encoding failed", error.getCause());
        }
    }
    /** Explicit shutdown/save boundary only; ordinary turns never wait for snapshot work. */
    private void finishCheckpoint() {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        while (checkpointEncoding != null) {
            ((FrontierFileStore) store).finishRequiredWrites();
            pollCheckpoint();
            if (checkpointEncoding == null) break;
            if (System.nanoTime() >= deadline) throw new IllegalStateException("checkpoint shutdown durability bound exceeded");
            java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
        }
    }

    void shutdown() {
        if (engine != null) engine.cancelPendingCalculation();
        try {
            if (status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) {
                if (store instanceof FrontierFileStore files) {
                    while (!publishDurability()) {
                        if (engine.failureCause().isPresent()) { quarantine(engine.failureCause().orElseThrow()); break; }
                        files.finishRequiredWrites();
                    }
                }
                checkpoint();
                if (status.kind() == FrontierV3RuntimeStatus.Kind.ACTIVE) status = FrontierV3RuntimeStatus.stopped();
            }
        } finally {
            responsiveWork.close();
            if (ownsPreparations) preparations.close();
            if (store instanceof FrontierFileStore files) files.close();
        }
    }

    void quarantine(RuntimeException error) {
        if (status.kind() == FrontierV3RuntimeStatus.Kind.QUARANTINED) return;
        if (engine != null) engine.cancelPendingCalculation();
        responsiveWork.close();
        if (ownsPreparations) preparations.close();
        status = FrontierV3RuntimeStatus.quarantined(error);
    }
}
