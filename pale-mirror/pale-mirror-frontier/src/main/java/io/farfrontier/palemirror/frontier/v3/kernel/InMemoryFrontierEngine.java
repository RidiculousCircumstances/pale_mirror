package io.farfrontier.palemirror.frontier.v3.kernel;

import io.farfrontier.palemirror.frontier.v3.api.FrontierAdvisoryStatus;
import io.farfrontier.palemirror.frontier.v3.api.AdvanceResult;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CheckpointImage;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandRejection;
import io.farfrontier.palemirror.frontier.v3.api.CommandReceipt;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.EngineStatus;
import io.farfrontier.palemirror.frontier.v3.api.EventId;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalState;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCanonicalStateAccess;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEngine;
import io.farfrontier.palemirror.frontier.v3.api.FrontierEvent;
import io.farfrontier.palemirror.frontier.v3.api.FrontierProjection;
import io.farfrontier.palemirror.frontier.v3.api.ProjectionQuery;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.RejectionCode;
import io.farfrontier.palemirror.frontier.v3.api.Revision;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.TransactionId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.persistence.Durability;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.function.Consumer;

/**
 * Single-threaded bounded kernel implementation for deterministic tests. It intentionally has
 * no filesystem behaviour; Wave 2 supplies the durable store behind the same transaction facts.
 */
final class InMemoryFrontierEngine<S, P extends FrontierProjection> implements FrontierCanonicalStateAccess<S, P> {
    private io.farfrontier.palemirror.frontier.v3.api.CanonicalPublicationObserver<S> publicationObserver;
    @Override public void observePublications(io.farfrontier.palemirror.frontier.v3.api.CanonicalPublicationObserver<S> observer) {
        if (Thread.currentThread() != ownerThread) throw new IllegalStateException("observer registration off owner thread");
        publicationObserver = observer;
    }
    private final Thread ownerThread = Thread.currentThread();
    private final WorldId worldId;
    private final CommandPlanner<S> commandPlanner;
    private final ScheduledActionPlanner<S> scheduledPlanner;
    private PendingCalculation<S> pendingCalculation;
    // Volatile, bounded advice only. Membership/deadline remain in the canonical queue.
    private static final int MAX_PENDING_ADVICE = 8;
    private record PendingAdvice<S>(ScheduledAction action, ScheduledAdviceCalculation<S> calculation,
            java.util.function.BooleanSupplier capacity, ScheduledAdviceService service, Optional<ScheduledExecutionOwner> owner, ScheduledExecutionUrgency urgency) { }
    private final java.util.Map<io.farfrontier.palemirror.frontier.v3.api.ScheduleId, PendingAdvice<S>> pendingAdvice = new java.util.LinkedHashMap<>();
    // One ticket per admission service prevents a herd for the same host slot.
    private final java.util.EnumMap<ScheduledAdviceService, ScheduledAction> adviceReservations =
            new java.util.EnumMap<>(ScheduledAdviceService.class);
    private ScheduledAction firstAdviceReservation() {
        var urgent = adviceReservations.get(ScheduledAdviceService.RESPONSIVE);
        return urgent!=null?urgent:adviceReservations.get(ScheduledAdviceService.ORDINARY);
    }
    private boolean adviceSpace(ScheduledAdviceService service) {
        // Keep one responsive slot inside the unchanged eight-calculation bound.
        return pendingAdvice.size() < (service == ScheduledAdviceService.RESPONSIVE ? MAX_PENDING_ADVICE : MAX_PENDING_ADVICE - 1);
    }
    private List<ScheduledApplicationTurn.Candidate> applicationCandidates(ScheduledAction first,SimInstant target) {
        if(!scheduledPlanner.arbitratesApplications())return List.of(new ScheduledApplicationTurn.Admission(first));
        var result=new ArrayList<ScheduledApplicationTurn.Candidate>();
        var retained=pendingAdvice.get(first.id());
        if(retained!=null && retained.calculation().ready())
            result.add(new ScheduledApplicationTurn.Prepared(first,retained.owner().orElseThrow(),retained.service(),retained.urgency()));
        else result.add(new ScheduledApplicationTurn.Admission(first));
        for(var candidate:readyApplicationCandidates(target))if(!candidate.action().equals(first))result.add(candidate);
        return List.copyOf(result);
    }
    /** Only the bounded, already-admitted owner set may displace unpublished
     * exact work. No new preparation is admitted through this capability. */
    private List<ScheduledApplicationTurn.Candidate> readyApplicationCandidates(SimInstant target) {
        var result=new ArrayList<ScheduledApplicationTurn.Candidate>();
        for(var value:pendingAdvice.values())if(value.calculation().ready()
                && value.action().dueAt().compareTo(target)<=0
                && schedules.readiness(value.action())==FrontierAdvisoryStatus.Readiness.READY)
            result.add(new ScheduledApplicationTurn.Prepared(value.action(),value.owner().orElseThrow(),value.service(),value.urgency()));
        return List.copyOf(result);
    }
    private record PendingCalculation<S>(S state, Revision revision, ScheduledAction action,
            SimInstant instant, ScheduledCalculation calculation) { }
    @Override public boolean hasPendingCalculation() { requireOwnerThread(); return pendingCalculation != null; }
    @Override public Optional<ScheduledAction> pendingScheduledCalculation() {
        requireOwnerThread(); return pendingCalculation == null ? Optional.empty() : Optional.of(pendingCalculation.action());
    }
    @Override public FrontierAdvisoryStatus advisoryStatus() {
        requireOwnerThread();
        return new FrontierAdvisoryStatus(pendingAdvice.size(), (int) pendingAdvice.values().stream()
                .filter(value -> value.calculation().ready()).count(), schedules.adviceCapacityWaitCount(), scheduledPlanner.adviceAvailable(),
                Optional.ofNullable(firstAdviceReservation()), firstAdviceReservation() == null ? FrontierAdvisoryStatus.Readiness.NONE
                    : schedules.readiness(firstAdviceReservation()), Optional.ofNullable(schedules.firstAdviceCapacityWait()), schedules.adviceCapacityHeadSince());
    }
    @Override public void cancelPendingCalculation() {
        requireOwnerThread();
        cancelExactCalculation();
        pendingAdvice.values().forEach(value -> { value.calculation().cancel(); schedules.releaseCalculation(value.action(), instant); });
        pendingAdvice.clear();
        ScheduledAction waiting;
        while ((waiting = schedules.firstAdviceCapacityWait()) != null) schedules.releaseCalculation(waiting, instant);
        adviceReservations.clear();
    }
    private void discardAdvice(ScheduledAction action) {
        adviceReservations.values().removeIf(action::equals);
        var pending = pendingAdvice.remove(action.id());
        if (pending != null) pending.calculation().cancel();
    }
    private void cancelExactCalculation() {
        if (pendingCalculation != null) { pendingCalculation.calculation().cancel(); pendingCalculation = null; }
    }
    private void refreshAdviceWaits(SimInstant target, int maximumCapacityChecks) {
        for (var iterator = pendingAdvice.values().iterator(); iterator.hasNext();) {
            var value = iterator.next();
            if (!schedules.containsExact(value.action())) { value.calculation().cancel(); iterator.remove(); }
        }
        // Only the bounded in-flight set is inspected. No world/input change may turn
        // a still-running computation or a full host lane into business-ready work.
        for (var value : pendingAdvice.values())
            if (value.calculation().ready()) schedules.signalReadiness(value.action(), target);
        adviceReservations.values().removeIf(value -> !schedules.containsExact(value) || value.dueAt().compareTo(target) > 0);
        // Separate technical services reserve at most one readiness ticket each.
        // An ordinary ticket cannot fence responsive admission or fill its reserve.
        if (pendingAdvice.size() < MAX_PENDING_ADVICE && scheduledPlanner.adviceAvailable()) {
            var waiting = schedules.firstAvailableAdviceCapacityWait(target, maximumCapacityChecks,
                    service -> !adviceReservations.containsKey(service) && adviceSpace(service));
            if (waiting != null) {
                adviceReservations.put(schedules.calculationService(waiting), waiting);
                schedules.signalReadiness(waiting, target);
            }
        }
    }
    private final EventReducer<S> reducer;
    private final StateCodec<S> stateCodec;
    private final ProjectionMapper<S, P> projectionMapper;
    private final EngineLimits limits;
    private final TransactionCommitter transactionCommitter;
    private final StateValidator<S> stateValidator;
    private final FrontierExecutionMetrics executionMetrics;
    private final KernelQuarantineReporter<S> kernelQuarantineReporter;
    private ScheduledActionQueue schedules = new ScheduledActionQueue();
    private final ScheduleAdmissionIndex<S> admissionIndex;
    private final CommandReceiptRetention receipts = new CommandReceiptRetention();
    private final List<TransactionRecord> transactions = new ArrayList<>();
    private S state;
    /** Immutable codec output for the current state revision; null means a newer WAL-backed state awaits its next snapshot. */
    private byte[] encodedState;
    private Revision revision = Revision.ZERO;
    private SimInstant instant;
    private EngineStatus status = EngineStatus.active();
    private record PreparedCommit(TransactionRecord transaction, TransactionCommitter.Confirmation confirmation,
                                  Runnable publish) { }
    private PreparedCommit pendingCommit;

    @Override public boolean hasPendingCommit() { requireOwnerThread(); return pendingCommit != null; }
    @Override public boolean advanceDurability() {
        requireOwnerThread();
        if (pendingCommit == null) return true;
        if (status.kind() == EngineStatus.Kind.QUARANTINED) return false;
        var pending = pendingCommit;
        try {
            if (!pending.confirmation().ready()) return false;
            pending.publish().run(); pendingCommit = null; return true;
        } catch (RuntimeException failure) {
            // The prepared WAL prefix may already exist; never append a competing
            // diagnostic revision behind an unpublished or failed transaction.
            failureCause = failure;
            status = new EngineStatus(EngineStatus.Kind.QUARANTINED, boundedFailure(failure));
            return false;
        }
    }

    public InMemoryFrontierEngine(
            WorldId worldId,
            S initialState,
            SimInstant initialInstant,
            CommandPlanner<S> commandPlanner,
            ScheduledActionPlanner<S> scheduledPlanner,
            EventReducer<S> reducer,
            StateCodec<S> stateCodec,
            ProjectionMapper<S, P> projectionMapper,
            EngineLimits limits,
            List<ScheduledAction> initialSchedules
    ) {
        this(worldId, initialState, initialInstant, commandPlanner, scheduledPlanner, reducer, stateCodec,
                projectionMapper, limits, initialSchedules, TransactionCommitter.noOp(), StateValidator.none(), FrontierExecutionMetrics.noOp(), KernelQuarantineReporter.disabled());
    }

    InMemoryFrontierEngine(
            WorldId worldId,
            S initialState,
            SimInstant initialInstant,
            CommandPlanner<S> commandPlanner,
            ScheduledActionPlanner<S> scheduledPlanner,
            EventReducer<S> reducer,
            StateCodec<S> stateCodec,
            ProjectionMapper<S, P> projectionMapper,
            EngineLimits limits,
            List<ScheduledAction> initialSchedules,
            TransactionCommitter transactionCommitter
    ) {
        this(worldId, initialState, initialInstant, commandPlanner, scheduledPlanner, reducer, stateCodec,
                projectionMapper, limits, initialSchedules, transactionCommitter, StateValidator.none(), FrontierExecutionMetrics.noOp(), KernelQuarantineReporter.disabled());
    }

    InMemoryFrontierEngine(
            WorldId worldId,
            S initialState,
            SimInstant initialInstant,
            CommandPlanner<S> commandPlanner,
            ScheduledActionPlanner<S> scheduledPlanner,
            EventReducer<S> reducer,
            StateCodec<S> stateCodec,
            ProjectionMapper<S, P> projectionMapper,
            EngineLimits limits,
            List<ScheduledAction> initialSchedules,
            TransactionCommitter transactionCommitter,
            StateValidator<S> stateValidator,
            FrontierExecutionMetrics executionMetrics, KernelQuarantineReporter<S> kernelQuarantineReporter
    ) {
        this.worldId = Objects.requireNonNull(worldId, "world id");
        this.state = Objects.requireNonNull(initialState, "initial state");
        this.instant = Objects.requireNonNull(initialInstant, "initial instant");
        this.commandPlanner = Objects.requireNonNull(commandPlanner, "command planner");
        this.scheduledPlanner = Objects.requireNonNull(scheduledPlanner, "scheduled planner");
        this.admissionIndex = new ScheduleAdmissionIndex<>(this.scheduledPlanner, limits.maxPendingSchedules(), executionMetrics);
        this.reducer = Objects.requireNonNull(reducer, "reducer");
        this.stateCodec = Objects.requireNonNull(stateCodec, "state codec");
        this.projectionMapper = Objects.requireNonNull(projectionMapper, "projection mapper");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.transactionCommitter = Objects.requireNonNull(transactionCommitter, "transaction committer");
        this.stateValidator = Objects.requireNonNull(stateValidator, "state validator");
        this.executionMetrics = Objects.requireNonNull(executionMetrics, "execution metrics");
        this.kernelQuarantineReporter = Objects.requireNonNull(kernelQuarantineReporter, "kernel quarantine reporter");
        this.stateValidator.validateInitial(initialState);
        List<ScheduledAction> initial = List.copyOf(initialSchedules);
        if (initial.size() > limits.maxPendingSchedules()) {
            throw new IllegalArgumentException("initial scheduled-action capacity exceeded: " + initial.size() + ">" + limits.maxPendingSchedules());
        }
        initial.forEach(schedules::schedule);
        this.stateValidator.validateScheduleChanges(initialState, initial);
        encodedState = stateCodec.encode(initialState);
        if (encodedState == null) throw new IllegalStateException("state codec returned null");
    }

    /** Compatibility constructor for existing kernel fixtures with a complete-state consumer. */
    InMemoryFrontierEngine(
            WorldId worldId, S initialState, SimInstant initialInstant,
            CommandPlanner<S> commandPlanner, ScheduledActionPlanner<S> scheduledPlanner,
            EventReducer<S> reducer, StateCodec<S> stateCodec, ProjectionMapper<S, P> projectionMapper,
            EngineLimits limits, List<ScheduledAction> initialSchedules, TransactionCommitter transactionCommitter,
            Consumer<S> stateValidator
    ) {
        this(worldId, initialState, initialInstant, commandPlanner, scheduledPlanner, reducer, stateCodec,
                projectionMapper, limits, initialSchedules, transactionCommitter, StateValidator.complete(stateValidator), FrontierExecutionMetrics.noOp(), KernelQuarantineReporter.disabled());
    }

    static <S, P extends FrontierProjection> InMemoryFrontierEngine<S, P> recovered(
            FrontierEngineConfiguration<S, P> configuration, TransactionReplayer.ReplayResult<S> replay,
            List<CommandReceipt> receipts, List<TransactionRecord> retainedTransactions
    ) {
        InMemoryFrontierEngine<S, P> engine = new InMemoryFrontierEngine<>(configuration.worldId(), replay.state(), replay.instant(),
                configuration.commandPlanner(), configuration.scheduledPlanner(), configuration.reducer(), configuration.stateCodec(),
                configuration.projectionMapper(), configuration.limits(), replay.schedules(), configuration.transactionCommitter(),
                configuration.stateValidator(), configuration.executionMetrics(), configuration.kernelQuarantineReporter());
        engine.revision = replay.revision();
        for (CommandReceipt receipt : receipts) {
            engine.receipts.add(receipt);
        }
        engine.transactions.addAll(List.copyOf(retainedTransactions));
        return engine;
    }

    @Override
    public CommandResult submit(FrontierCommand command) {
        Objects.requireNonNull(command, "command");
        if (!onOwnerThread()) {
            return rejected(command, RejectionCode.WRONG_THREAD, "FrontierEngine may run only on its owning server thread");
        }
        if (!worldId.equals(command.worldId())) {
            return rejected(command, RejectionCode.WRONG_WORLD, "command world does not match this engine");
        }
        if (status.kind() == EngineStatus.Kind.QUARANTINED) {
            return rejected(command, RejectionCode.QUARANTINED, status.failureDetail().orElse("engine quarantined"));
        }
        if (pendingCommit != null)
            return new CommandResult.Pending(command.id(), revision, CommandResult.Pending.Reason.PREDECESSOR);
        pruneReceipts();
        if (!command.submittedAt().equals(instant)) {
            return rejected(command, RejectionCode.COMMAND_EXPIRED, "command must enter at the current simulation instant");
        }
        if (receipts.contains(command.id())) {
            return rejected(command, RejectionCode.DUPLICATE_COMMAND, "command id is already retained");
        }
        if (!revision.equals(command.expectedRevision())) {
            return rejected(command, RejectionCode.STALE_REVISION, "command expected revision does not match canonical revision");
        }
        if (command.scheduleBinding().isPresent() && (!revision.equals(command.scheduleBinding().orElseThrow().checkpointRevision())
                || !schedules.containsExact(command.scheduleBinding().orElseThrow().action()))) {
            return rejected(command, RejectionCode.STALE_SCHEDULE_BINDING,
                    "command schedule binding no longer matches the engine-owned action");
        }
        if (receipts.size() == limits.maxReceipts()) {
            return rejected(command, RejectionCode.RECEIPT_CAPACITY_EXHAUSTED, "receipt retention capacity is full");
        }
        if (transactions.size() == limits.maxTransactions()) {
            return rejected(command, RejectionCode.TRANSACTION_CAPACITY_EXHAUSTED, "transaction retention capacity is full");
        }
        try {
            CommandPlan plan;
            try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.COMMAND_PLAN, command.payload().type(), command.actor().value())) {
                plan = Objects.requireNonNull(commandPlanner.plan(state, command), "command plan");
            }
            if (plan instanceof CommandPlan.Rejected rejected) {
                return new CommandResult.Rejected(command.id(), revision, rejected.rejection());
            }
            // A rejected command changes no input of the retained calculation.
            cancelExactCalculation();
            CommandPlan.Accepted accepted = (CommandPlan.Accepted) plan;
            TransactionId transactionId = new TransactionId("transaction:revision-" + revision.next().value());
            CommandReceipt receipt = new CommandReceipt(command.id(), command.submittedAt(), transactionId, revision.next());
            commit(command.causes(), command.submittedAt(), accepted.events(), Optional.of(receipt));
            if (pendingCommit != null)
                return new CommandResult.Pending(command.id(), revision, CommandResult.Pending.Reason.DURABILITY);
            return new CommandResult.Accepted(command.id(), transactionId, revision);
        } catch (RuntimeException error) {
            cancelPendingCalculation();
            return quarantine(command, error);
        }
    }

    @Override
    public AdvanceResult advanceTo(SimInstant target, WorkBudget budget) {
        requireOwnerThread();
        try (var dispatch = scheduledPlanner.openDispatchTurn()) {
            return advancePrepared(target, budget);
        }
    }

    private AdvanceResult advancePrepared(SimInstant target, WorkBudget budget) {
        requireOwnerThread();
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(budget, "budget");
        if (target.compareTo(instant) < 0) {
            throw new IllegalArgumentException("simulation time cannot move backwards");
        }
        if (status.kind() == EngineStatus.Kind.QUARANTINED) {
            return advanceResult(List.of(), Optional.empty(), WorkConsumption.NONE);
        }
        if (pendingCommit != null) return advanceResult(List.of(), Optional.empty(), WorkConsumption.NONE);
        try { refreshAdviceWaits(target, budget.maxClassificationEvaluations()); }
        catch (RuntimeException failure) {
            cancelPendingCalculation();
            quarantine(CauseChain.root(new CommandId("scheduler:advice-readiness")),
                    KernelQuarantineReporter.Boundary.DUE_TRANSACTION, failure);
            return advanceResult(List.of(), Optional.empty(), WorkConsumption.NONE);
        }
        // Preparation is read-only and owns no effect. A smaller subsequent horizon
        // cannot execute its previously admitted future action or execution instant.
        if (pendingCalculation != null && pendingCalculation.instant().compareTo(target) > 0) cancelExactCalculation();
        admissionIndex.begin(budget);
        schedules.beginExecutionPass(target, budget.maxClassificationEvaluations(), state);
        List<TransactionId> completed = new ArrayList<>();
        int weight = 0, preparationAttempts = 0;
        ScheduledAction blocked = null;
        while (completed.size() + preparationAttempts < budget.maxActions()) {
            ScheduledAction action;
            ScheduledApplicationTurn application=null;
            try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.SCHEDULE_ALLOCATION, "due-actions", worldId.value())) {
                if (pendingCalculation == null || scheduledPlanner.arbitratesApplications()
                        && admissionIndex.remainingExecutionChecks()>0 && pendingAdvice.values().stream().anyMatch(value -> value.calculation().ready())) {
                    schedules.refreshReadiness(target, admissionIndex.remainingChecks(),
                            candidate -> {
                                var decision = admissionIndex.assess(state, candidate, scheduledExecutionAt(candidate));
                                if (decision == ScheduleAdmissionIndex.Decision.HELD) discardAdvice(candidate);
                                return decision;
                            }, candidate -> admissionIndex.wakeKeys(state, candidate, scheduledExecutionAt(candidate)), admissionIndex::recheckAt);
                    var first=schedules.firstReady();
                    int availableWeight=budget.maxWeight()-weight;
                    List<ScheduledApplicationTurn.Candidate> candidates;
                    if(pendingCalculation==null)candidates=first==null?List.of():applicationCandidates(first,target);
                    else candidates=readyApplicationCandidates(target).stream()
                            .filter(value->scheduledPlanner.admissionWeight(state,value.action())<=availableWeight).toList();
                    if(candidates.isEmpty())action=pendingCalculation==null?null:pendingCalculation.action();
                    else {
                        application=scheduledPlanner.applicationTurn(candidates);
                        if(!candidates.contains(application.selected())) {
                            application.close();throw new IllegalStateException("application arbitration selected a foreign action");
                        }
                        action=application.selected().action();
                    }
                } else action = pendingCalculation.action();
            } catch (RuntimeException error) {
                quarantine(CauseChain.root(new CommandId("scheduler:allocation")),
                        KernelQuarantineReporter.Boundary.DUE_TRANSACTION, error);
                return advanceResult(completed, Optional.empty(), consumption(budget, completed.size() + preparationAttempts, weight));
            }
            if (action == null) break;
            boolean exactSelected=pendingCalculation!=null && pendingCalculation.action().equals(action);
            try (var applying=application) {
                if (!schedules.containsExact(action) || action.dueAt().compareTo(target) > 0)
                    throw new IllegalStateException("ready index returned an obsolete or future action: id=" + action.id().value()
                            + " due=" + action.dueAt().ticks() + " target=" + target.ticks()
                            + " exact=" + schedules.containsExact(action));
                int cost = scheduledPlanner.admissionWeight(state, action);
                if (cost < 1 || cost > budget.maxActionWeight())
                    throw new IllegalStateException("declared action cost cannot fit its execution budget: " + cost);
                if (cost > budget.maxWeight() - weight) { blocked = action; break; }
                // A retained calculation already passed admission and owns this
                // exact immutable predecessor. Polling readiness is not another
                // execution admission. Accepted commands and checked Ready
                // publications cancel it before mutation.
                if (exactSelected && (pendingCalculation.state() != state
                        || !pendingCalculation.revision().equals(revision) || !pendingCalculation.action().equals(action)))
                    throw new IllegalStateException("scheduled preparation lost its exact canonical predecessor");
                var decision = !exactSelected ? admissionIndex.recheckSelected(state, action, scheduledExecutionAt(action))
                        : ScheduleAdmissionIndex.Decision.READY;
                if (decision == ScheduleAdmissionIndex.Decision.DEFERRED) { blocked = action; break; }
                if (decision == ScheduleAdmissionIndex.Decision.HELD) {
                    if(exactSelected)cancelExactCalculation();
                    discardAdvice(action);
                    schedules.holdSelected(action, admissionIndex.wakeKeys(state, action, scheduledExecutionAt(action)), admissionIndex.recheckAt(action), scheduledExecutionAt(action));
                    continue;
                }
                if (transactions.size() == limits.maxTransactions()) {
                    quarantine(CauseChain.root(ScheduledCauseIdentity.of(action.id())),
                            KernelQuarantineReporter.Boundary.DUE_CAPACITY, new IllegalStateException("transaction retention capacity exhausted during due work"));
                    return advanceResult(completed, Optional.of(action), consumption(budget, completed.size() + preparationAttempts, weight));
                }
                List<ProposedEvent> planned;
                SimInstant executionAt = !exactSelected
                        ? scheduledExecutionAt(action) : pendingCalculation.instant();
                if (executionAt.compareTo(target) > 0) throw new IllegalStateException("ready admission lies after execution target");
                try (var actionTrace = FrontierExecutionMetrics.safelyAction(executionMetrics, worldId, action, revision, executionAt)) {
                try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.SCHEDULE_PLAN, action.kind(), action.subject().value())) {
                    ScheduledPreparation acceptedAdvice = null;
                    ScheduledAdviceService acceptedService=ScheduledAdviceService.ORDINARY;
                    if (!exactSelected) {
                        // A readiness ticket is consumed when its owner gets a
                        // planning turn, even if shared host capacity has since
                        // disappeared. A parked action cannot keep that ticket
                        // and prevent every later capacity wake, including its own.
                        adviceReservations.values().removeIf(action::equals);
                        var retainedAdvice = pendingAdvice.get(action.id());
                        if (retainedAdvice != null && !retainedAdvice.action().equals(action)) {
                            retainedAdvice.calculation().cancel(); pendingAdvice.remove(action.id()); retainedAdvice = null;
                        }
                        var declared = retainedAdvice == null ? scheduledPlanner.advice(state, action, executionAt)
                                : Optional.<ScheduledAdvisory<S>>empty();
                        if (retainedAdvice != null || declared.isPresent()) {
                            var capacity = retainedAdvice == null ? scheduledPlanner.adviceCapacity(declared.orElseThrow())
                                    : retainedAdvice.capacity();
                            var service = java.util.Objects.requireNonNull(retainedAdvice == null
                                    ? declared.orElseThrow().executionService() : retainedAdvice.service());
                            acceptedService=service;
                            boolean admittedAdvice = false;
                            if (retainedAdvice == null && adviceSpace(service)
                                    && capacity.getAsBoolean() && !adviceReservations.containsKey(service)) {
                                var started = scheduledPlanner.beginAdvice(declared.orElseThrow());
                                if (started.isPresent()) {
                                    retainedAdvice = new PendingAdvice<>(action, started.orElseThrow(), capacity, service,
                                            scheduledPlanner.arbitratesApplications()?Optional.of(declared.orElseThrow().executionOwner()):Optional.empty(),
                                            declared.orElseThrow().executionUrgency());
                                    pendingAdvice.put(action.id(), retainedAdvice); admittedAdvice = true;
                                }
                            }
                            var calculated = retainedAdvice == null ? Optional.<ScheduledAdvisory.Completion<S>>empty()
                                    : retainedAdvice.calculation().poll();
                            if (calculated.isPresent()) {
                                pendingAdvice.remove(action.id());
                                var completion = calculated.orElseThrow();
                                var waiting = completion.hold(state, executionAt);
                                if (waiting.isPresent()) {
                                    var wait = waiting.orElseThrow();
                                    if (admissionIndex.acceptPreparedHold(state, action, wait.proof(), executionAt)) {
                                        wait.activate().run();
                                        schedules.holdSelected(action, wait.proof().wakeKeys(), wait.proof().recheckAt(), executionAt);
                                        preparationAttempts++; weight = Math.addExact(weight, cost); continue;
                                    }
                                } else acceptedAdvice = completion.revalidate(state, executionAt).orElse(null);
                            }
                            if (acceptedAdvice == null) {
                                // One initial attempt is charged. Subsequent host-capacity/result
                                // waits leave runnable admission until that exact technical condition changes.
                                schedules.holdForCalculation(action, pendingAdvice.containsKey(action.id())
                                        ? Optional.empty() : Optional.of(capacity), service, instant);
                                preparationAttempts++; weight = Math.addExact(weight, admittedAdvice ? cost : 1); continue;
                            }
                        }
                    }
                    if (!exactSelected) {
                        if(pendingCalculation!=null) {
                            if(!(acceptedAdvice instanceof ScheduledPreparation.Ready)) {
                                // More exact work is not ready publication. Keep
                                // its canonical action, but do not replace or
                                // queue behind the ongoing exact calculation.
                                schedules.holdForCalculation(action,Optional.of(()->pendingCalculation==null),acceptedService,executionAt);
                                preparationAttempts++;weight=Math.addExact(weight,cost);continue;
                            }
                            // Pure, unpublished work owns no effect. The original
                            // action remains due and will prepare again against
                            // the resulting current state, just as after a command.
                            try(var displaced=FrontierExecutionMetrics.safelyDetail(executionMetrics,FrontierExecutionMetrics.Stage.SCHEDULE_PLAN,
                                    "publication.displaced-exact/"+pendingCalculation.action().kind(),action.subject().value())) {
                                cancelExactCalculation();
                            }
                        }
                        ScheduledCalculation calculation;
                        if (acceptedAdvice != null) calculation = scheduledPlanner.beginPreparation(acceptedAdvice);
                        else if (scheduledPlanner.admissionInPreparation(action)) {
                            var retirement = scheduledPlanner.preparation(state, action, executionAt);
                            if (!(retirement.orElse(null) instanceof ScheduledPreparation.Ready ready))
                                throw new IllegalStateException("owner-prepared admission has no owned work or checked retirement: " + action.kind());
                            calculation = scheduledPlanner.beginPreparation(ready);
                        } else calculation = scheduledPlanner.begin(state, action, executionAt);
                        pendingCalculation = new PendingCalculation<>(state, revision, action, executionAt, calculation);
                    }
                    if (pendingCalculation.state() != state || !pendingCalculation.revision().equals(revision)
                            || !pendingCalculation.action().equals(action))
                        throw new IllegalStateException("scheduled preparation lost its exact canonical predecessor");
                    var result = pendingCalculation.calculation().poll();
                    if (result.isEmpty()) {
                        observeQueue(target, schedules.size(), schedules.parkedCount(), Optional.of(action));
                        return advanceResult(completed, Optional.of(action), consumption(budget, completed.size() + preparationAttempts, weight));
                    }
                    planned = List.copyOf(result.orElseThrow());
                    pendingCalculation = null;
                    // Releasing this exact slot is an actual technical wake,
                    // including advice which discovered it still needed exact
                    // work. No extra observed host tick is required for admission.
                    if(schedules.adviceCapacityWaitCount()>0)refreshAdviceWaits(target,admissionIndex.remainingChecks());
                }
                if (planned.isEmpty()) {
                    throw new IllegalStateException("due action emitted no completion event: " + action.id().value());
                }
                // An exact self replacement has no canonical mutation to record.
                // Retain it as a bounded owner wait, not a transaction which would
                // re-run world validation, downstream reconsiderations and fsync.
                // A changed deadline/generation or any business event still commits.
                if (planned.size() == 1 && planned.getFirst().subject().equals(action.subject())
                        && planned.getFirst().payload() instanceof ScheduleEffect.Rescheduled unchanged
                        && unchanged.scheduleId().equals(action.id()) && unchanged.replacement().equals(action)) {
                    preparationAttempts++; weight = Math.addExact(weight, cost);
                    admissionIndex.reconsider(action);
                    var refusal = admissionIndex.assess(state, action, scheduledExecutionAt(action));
                    if (refusal == ScheduleAdmissionIndex.Decision.DEFERRED) { blocked = action; break; }
                    var keys = refusal == ScheduleAdmissionIndex.Decision.HELD
                            ? admissionIndex.wakeKeys(state, action, scheduledExecutionAt(action)) : Set.<SubjectId>of();
                    schedules.holdSelected(action, keys, admissionIndex.recheckAt(action), executionAt);
                    continue;
                }
                List<ProposedEvent> events = new ArrayList<>(planned.size() + 1);
                if (!plannerCompletes(action, planned)) {
                    events.add(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
                }
                events.addAll(planned);
                CommandId cause = ScheduledCauseIdentity.of(action.id());
                // A held physical continuation can deliberately retain an already-due action
                // until its owner observes or releases the physical work.  Its dueAt remains
                // the sole deadline/ordering fact, but an eventual durable disposition occurs
                // at the current canonical instant; writing the historical dueAt here would
                // make the WAL move backwards after an intervening physical command.
                var committed = commit(CauseChain.root(cause), executionAt, events, Optional.empty());
                if (pendingCommit != null)
                    return advanceResult(completed, Optional.of(action), consumption(budget, completed.size() + preparationAttempts, weight));
                completed.add(committed);
                weight = Math.addExact(weight, cost);
                }
            } catch (RuntimeException error) {
                cancelPendingCalculation();
                quarantine(CauseChain.root(ScheduledCauseIdentity.of(action.id())),
                        KernelQuarantineReporter.Boundary.DUE_TRANSACTION,
                        new IllegalStateException("scheduled action " + action.kind() + "/" + action.id().value() + " failed", error));
                return advanceResult(completed, Optional.of(action), consumption(budget, completed.size() + preparationAttempts, weight));
            }
        }
        if (pendingCalculation != null) {
            observeQueue(target, schedules.size(), schedules.parkedCount(), Optional.of(pendingCalculation.action()));
            return advanceResult(completed, Optional.of(pendingCalculation.action()), consumption(budget, completed.size() + preparationAttempts, weight));
        }
        instant = target;
        pruneReceipts();
        if (blocked == null && completed.size() + preparationAttempts == budget.maxActions()) blocked = schedules.firstReady();
        if (blocked == null && admissionIndex.remainingChecks() == 0) blocked = schedules.firstChecking(target);
        var deferred = Optional.ofNullable(blocked).or(admissionIndex::deferredAction);
        observeQueue(target, schedules.size(), schedules.parkedCount(), deferred);
        return advanceResult(completed, deferred, consumption(budget, completed.size() + preparationAttempts, weight));
    }

    @Override
    public P projection(ProjectionQuery query) {
        requireOwnerThread();
        return projectionMapper.project(state, worldId, revision, instant, Objects.requireNonNull(query, "query"));
    }

    @Override
    public FrontierCanonicalState<S> canonicalState() {
        requireOwnerThread();
        return new FrontierCanonicalState<>(worldId, revision, instant, state);
    }

    @Override
    public CheckpointImage checkpoint() {
        requireOwnerThread();
        return new CheckpointImage(worldId, revision, instant, currentEncodedState(), schedules.snapshot(), receipts.snapshot());
    }

    @Override public java.util.function.Supplier<CheckpointImage> prepareCheckpoint() {
        requireOwnerThread();
        var capturedState = state; var capturedRevision = revision; var capturedInstant = instant;
        var capturedSchedules = schedules.snapshot(); var capturedReceipts = receipts.snapshot();
        var bytes = encodedState;
        return () -> new CheckpointImage(worldId, capturedRevision, capturedInstant,
                bytes == null ? stateCodec.encode(capturedState) : bytes, capturedSchedules, capturedReceipts);
    }

    @Override
    public io.farfrontier.palemirror.frontier.v3.api.FrontierExecutionView executionView() {
        requireOwnerThread();
        return new io.farfrontier.palemirror.frontier.v3.api.FrontierExecutionView(
                worldId, revision, instant, schedules.snapshot());
    }

    @Override public boolean retainsScheduledAction(ScheduledAction action) {
        requireOwnerThread();
        return schedules.containsExact(action);
    }

    @Override public boolean signalScheduledReadiness(ScheduledAction expected) {
        requireOwnerThread();
        if (status.kind() != EngineStatus.Kind.ACTIVE || !schedules.signalReadiness(expected, instant)) return false;
        admissionIndex.reconsider(expected);
        return true;
    }

    @Override public void pinCommandReceipt(CommandId id) {
        requireOwnerThread(); receipts.pin(id, limits.maxReceipts());
    }
    @Override public void releaseCommandReceipt(CommandId id) {
        requireOwnerThread(); receipts.release(id);
    }
    @Override public Optional<CommandReceipt> commandReceipt(CommandId id) {
        requireOwnerThread(); return receipts.get(id);
    }

    @Override
    public Optional<SimInstant> nextScheduledInstantAfter(SimInstant after) {
        requireOwnerThread();
        return schedules.nextDueAfter(after);
    }

    @Override
    public io.farfrontier.palemirror.frontier.v3.api.CommandAdmissionCapacity commandAdmissionCapacity() {
        requireOwnerThread();
        long oldest = safeOldestReceiptInstant();
        int retained = receipts.retainedAt(oldest);
        return new io.farfrontier.palemirror.frontier.v3.api.CommandAdmissionCapacity(
                limits.maxReceipts() - retained, limits.maxReceipts(),
                limits.maxTransactions() - transactions.size(), limits.maxTransactions());
    }

    @Override public Optional<SimInstant> nextExecutionBoundary() {
        requireOwnerThread();
        return schedules.nextExecutionBoundary();
    }

    @Override
    public void compact(Revision coveredRevision) {
        requireOwnerThread(); Objects.requireNonNull(coveredRevision, "covered revision");
        if (coveredRevision.compareTo(revision) > 0) throw new IllegalArgumentException("cannot compact beyond the current canonical revision");
        transactions.removeIf(record -> record.revision().compareTo(coveredRevision) <= 0);
    }

    @Override
    public EngineStatus status() {
        return status;
    }

    public List<TransactionRecord> transactions() {
        requireOwnerThread();
        return List.copyOf(transactions);
    }

    List<ScheduledAction> scheduledActions() {
        requireOwnerThread();
        return schedules.snapshot();
    }

    /**
     * Normal due work is acknowledged by the kernel. A planner may instead durably cancel,
     * consume, or reschedule its own due action when a prior physical observation has made its
     * original domain transition obsolete. This is deliberately narrow: a planner cannot
     * silently discard work, and a completion for any other action does not suppress the normal
     * head acknowledgement.
     */
    private static boolean plannerCompletes(ScheduledAction action, List<ProposedEvent> planned) {
        long completions = planned.stream().filter(event -> switch (event.payload()) {
            case ScheduleEffect.Cancelled cancelled -> cancelled.scheduleId().equals(action.id());
            case ScheduleEffect.Consumed consumed -> consumed.scheduleId().equals(action.id());
            case ScheduleEffect.Rescheduled rescheduled -> rescheduled.scheduleId().equals(action.id());
            default -> false;
        }).count();
        if (completions > 1L) {
            throw new IllegalStateException("due action emits multiple completion effects: " + action.id().value());
        }
        return completions == 1L;
    }

    private TransactionId commit(CauseChain causes, SimInstant eventInstant, List<ProposedEvent> proposed,
                                 Optional<CommandReceipt> acceptedCommandReceipt) {
        ProposedEvent attribution = proposed.isEmpty() ? null : proposed.getFirst();
        String kind = attribution == null ? "empty" : attribution.payload().type();
        String owner = attribution == null ? worldId.value() : attribution.subject().value();
        try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.TRANSACTION, kind, owner)) {
            return commitMeasured(causes, eventInstant, proposed, acceptedCommandReceipt);
        }
    }

    private SimInstant scheduledExecutionAt(ScheduledAction action) {
        return laterOf(laterOf(instant, action.dueAt()), schedules.admissionNotBefore(action));
    }
    private static SimInstant laterOf(SimInstant first, SimInstant second) {
        return first.compareTo(second) >= 0 ? first : second;
    }

    private TransactionId commitMeasured(CauseChain causes, SimInstant eventInstant, List<ProposedEvent> proposed,
                                         Optional<CommandReceipt> acceptedCommandReceipt) {
        // All producers, including the quarantine reporter, share the same bounded WAL tail.
        // A diagnostic must not make the next recovery exceed the configured retention cap.
        if (transactions.size() >= limits.maxTransactions())
            throw new IllegalStateException("transaction retention capacity exhausted before commit");
        if (eventInstant.compareTo(instant) < 0) throw new IllegalArgumentException("transaction time precedes published canonical time");
        Revision nextRevision = revision.next();
        TransactionId transactionId = new TransactionId("transaction:revision-" + nextRevision.value());
        List<FrontierEvent> events = new ArrayList<>(proposed.size());
        Set<SubjectId> wakeKeys = new HashSet<>();
        boolean wakeAll = false;
        S nextState = state;
        ScheduledActionQueue.Mutation nextSchedules = schedules.beginMutation();
        for (int index = 0; index < proposed.size(); index++) {
            S beforeEvent = nextState;
            ProposedEvent next = proposed.get(index);
            FrontierEvent event = new FrontierEvent(
                    FrontierEvent.SCHEMA_VERSION,
                    new EventId("event:revision-" + nextRevision.value() + "-" + events.size()),
                    transactionId, worldId, nextRevision, eventInstant, next.subject(), causes, next.payload());
            if (event.payload() instanceof ScheduleEffect effect) {
                stateValidator.validateScheduleEffect(nextState, event.subject(), effect);
                ScheduleEffectApplier.apply(nextSchedules, effect, eventInstant, event.subject());
            } else {
                try {
                    try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.REDUCTION, event.payload().type(), event.subject().value())) {
                        nextState = Objects.requireNonNull(reducer.apply(nextState, event), "reducer state");
                    }
                } catch (RuntimeException error) {
                    throw new IllegalStateException("reducer failed for " + event.payload().type() + " at " + event.id().value(), error);
                }
            }
            events.add(event);
            if (nextState != beforeEvent && !wakeAll) {
                try (var ignored = FrontierExecutionMetrics.safelyDetail(executionMetrics, FrontierExecutionMetrics.Stage.TRANSACTION, "transaction.wake-keys", worldId.value())) {
                    wakeKeys.addAll(Set.copyOf(scheduledPlanner.wakeKeys(beforeEvent, nextState, event)));
                }
                catch (RuntimeException invalidDerivedIndex) { wakeAll = true; }
            }
            if (nextState != beforeEvent) {
                List<ScheduledAction> retirements;
                try (var ignored = FrontierExecutionMetrics.safelyDetail(executionMetrics, FrontierExecutionMetrics.Stage.TRANSACTION, "transaction.retirements", worldId.value())) {
                    retirements = scheduledPlanner.retiredBy(beforeEvent, nextState, event, nextSchedules::snapshot);
                }
                List<ScheduledAction> pending = retirements.isEmpty() ? List.of() : nextSchedules.snapshot();
                for (ScheduledAction retired : retirements) {
                    if (!pending.contains(retired)) throw new IllegalArgumentException("retirement requires an exact pending action");
                    var cancellation = new ScheduleEffect.Cancelled(retired.id());
                    ScheduleEffectApplier.apply(nextSchedules, cancellation);
                    events.add(new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                            new EventId("event:revision-" + nextRevision.value() + "-" + events.size()),
                            transactionId, worldId, nextRevision, eventInstant, retired.subject(), causes, cancellation));
                }
            }
        }
        List<ScheduledAction> reconsidered;
        try (var ignored = FrontierExecutionMetrics.safelyDetail(executionMetrics, FrontierExecutionMetrics.Stage.TRANSACTION, "transaction.reconsider", worldId.value())) {
            reconsidered = scheduledPlanner.reconsideredBy(state, nextState, eventInstant);
        }
        for (var action : reconsidered) {
            var effect = new ScheduleEffect.ReconsiderationRequested(action);
            stateValidator.validateScheduleEffect(nextState, action.subject(), effect);
            ScheduleEffectApplier.apply(nextSchedules, effect, eventInstant, action.subject());
            events.add(new FrontierEvent(FrontierEvent.SCHEMA_VERSION,
                    new EventId("event:revision-" + nextRevision.value() + "-" + events.size()),
                    transactionId, worldId, nextRevision, eventInstant, action.subject(), causes, effect));
        }
        nextSchedules.requireCapacity(limits.maxPendingSchedules());
        // Reducers may construct several transient immutable aggregate snapshots for one
        // transaction. Validate their final state exactly once, before WAL durability and
        // before it becomes canonical; this keeps the failure boundary strict without making
        // every one-field state transition scan the entire 12-settlement world.
        if (nextState != state) {
            try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.VALIDATION, "canonical-state", worldId.value())) {
                stateValidator.validateTransaction(state, nextState, List.copyOf(events), schedules, nextSchedules, nextSchedules.retainedChanges(), executionMetrics);
            }
        } else {
            List<ScheduledAction> retainedChanges = nextSchedules.retainedChanges();
            if (!retainedChanges.isEmpty()) {
                try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.VALIDATION, "schedule-references", worldId.value())) {
                    stateValidator.validateScheduleChanges(state, retainedChanges);
                }
            }
        }
        // WAL records precede publication. Critical effects force the complete prefix;
        // BATCHABLE progression may share the host's bounded turn-exit force. A complete
        // snapshot is needed only at the explicit checkpoint boundary; eagerly encoding every
        // immutable state transition turns ordinary COLD background work into repeated full
        // serialization. Schedule-only transactions retain the existing bytes, while a changed
        // world state marks the snapshot cache dirty until checkpoint() requests it.
        byte[] encoded = nextState == state ? encodedState : null;
        TransactionRecord transaction = new TransactionRecord(transactionId, worldId, nextRevision, eventInstant, events,
                acceptedCommandReceipt);
        Durability durability = events.stream().anyMatch(event -> event.payload().requiresDurableBeforeEffect())
                ? Durability.DURABLE_BEFORE_EFFECT : Durability.BATCHABLE;
        // The write-ahead adapter is deliberately outside the reducer and validation spans:
        // it can perform durable host I/O, and its tail must remain distinguishable from
        // canonical planning when bounded COLD advancement shares the server thread.
        TransactionCommitter.Confirmation confirmation;
        try (FrontierExecutionMetrics.Span ignored = measure(FrontierExecutionMetrics.Stage.PERSISTENCE,
                "write-ahead", worldId.value())) {
            if (failureCause != null) {
                // Fatal diagnostics have no following active turn to poll them.
                // This exceptional boundary remains synchronous, never an ordinary action.
                transactionCommitter.commit(transaction, durability);
                confirmation = () -> true;
            } else confirmation = Objects.requireNonNull(transactionCommitter.prepare(transaction, durability));
        }
        FrontierExecutionMetrics.safelyTransaction(executionMetrics, transaction, false);
        var previousState = state;
        var publishedState = nextState;
        boolean publishedWakeAll = wakeAll;
        Runnable publish = () -> {
            try (var publicationSpan = FrontierExecutionMetrics.safelyDetail(executionMetrics, FrontierExecutionMetrics.Stage.TRANSACTION, "transaction.publish", worldId.value())) {
                state = publishedState;
                encodedState = encoded;
                revision = nextRevision;
                instant = eventInstant;
                nextSchedules.commit();
                events.stream().map(FrontierEvent::payload).filter(ScheduleEffect.class::isInstance)
                        .map(ScheduleEffect.class::cast).forEach(admissionIndex::forget);
                if (publishedWakeAll) schedules.wakeAll(eventInstant.ticks());
                else schedules.wake(wakeKeys, eventInstant.ticks());
                transactions.add(transaction);
                FrontierExecutionMetrics.safelyTransaction(executionMetrics, transaction, true);
                acceptedCommandReceipt.ifPresent(receipts::add);
                if (publicationObserver != null) {
                    try { publicationObserver.published(transaction, previousState, publishedState); }
                    catch (RuntimeException ignored) { /* Non-authoritative observer cannot quarantine published work. */ }
                }
            }
        };
        // Retain identity before the first poll too: it may have admitted bytes and
        // then failed to force them. That revision must never get a second writer.
        pendingCommit = new PreparedCommit(transaction, confirmation, publish);
        if (confirmation.ready()) { publish.run(); pendingCommit = null; }
        return transactionId;
    }

    private FrontierExecutionMetrics.Span measure(FrontierExecutionMetrics.Stage stage, String kind, String owner) {
        return FrontierExecutionMetrics.safelyBegin(executionMetrics, stage, kind, owner);
    }

    private void observeQueue(SimInstant observedAt, int queueDepth, int parkedDepth,
                              Optional<ScheduledAction> deferred) {
        // A refused predecessor can consume admission-calculation capacity even
        // when execution itself is held. Do not relabel that budget fence idle.
        deferred = deferred.filter(schedules::containsExact);
        FrontierExecutionMetrics.safelyObserveQueue(executionMetrics, observedAt, queueDepth, parkedDepth, deferred);
        FrontierExecutionMetrics.safelyObserveWakeAudit(executionMetrics, schedules.auditReadyWithoutWake());
        try { executionMetrics.observePressure(worldId, schedules.pressure(observedAt)); }
        catch (RuntimeException ignored) { /* Observations never determine a canonical transition. */ }
    }

    private byte[] currentEncodedState() {
        if (encodedState == null) {
            encodedState = stateCodec.encode(state);
            if (encodedState == null) throw new IllegalStateException("state codec returned null");
        }
        return encodedState;
    }

    private CommandResult.Rejected rejected(FrontierCommand command, RejectionCode code, String detail) {
        return new CommandResult.Rejected(command.id(), revision, new CommandRejection(code, detail));
    }

    private CommandResult.Rejected quarantine(FrontierCommand command, RuntimeException error) {
        quarantine(command.causes(), KernelQuarantineReporter.Boundary.COMMAND_TRANSACTION, error);
        return rejected(command, RejectionCode.INVARIANT_FAILURE, status.failureDetail().orElseThrow());
    }

    private RuntimeException failureCause;

    @Override public Optional<RuntimeException> failureCause() { return Optional.ofNullable(failureCause); }

    private void quarantine(CauseChain causes, KernelQuarantineReporter.Boundary boundary, RuntimeException error) {
        if (failureCause != null) return;
        failureCause = error;
        // Earlier actions in this advance may already be durable while the turn's
        // public instant is still unchanged. Diagnostics must not append behind them.
        SimInstant failureInstant = transactions.isEmpty() ? instant
                : laterOf(instant, transactions.getLast().instant());
        try {
            if (pendingCommit == null) kernelQuarantineReporter.report(state, worldId, causes, failureInstant, boundary, error)
                    .ifPresent(event -> commit(causes, failureInstant, List.of(event), Optional.empty()));
        } catch (RuntimeException diagnosticFailure) {
            error.addSuppressed(diagnosticFailure);
        }
        instant = failureInstant;
        status = new EngineStatus(EngineStatus.Kind.QUARANTINED, boundedFailure(error));
    }

    private WorkConsumption consumption(WorkBudget budget, int actions, int weight) {
        return new WorkConsumption(actions, weight, budget.maxClassificationEvaluations() - admissionIndex.remainingChecks(),
                budget.maxExecutionEvaluations() - admissionIndex.remainingExecutionChecks());
    }

    private AdvanceResult advanceResult(List<TransactionId> completed, Optional<ScheduledAction> deferred, WorkConsumption consumed) {
        long lag = deferred.map(action -> Math.max(0L, instant.ticks() - action.dueAt().ticks())).orElse(0L);
        return new AdvanceResult(revision, instant, completed, deferred, lag, status, consumed);
    }

    private void pruneReceipts() {
        long oldest = safeOldestReceiptInstant();
        receipts.pruneBefore(oldest);
    }

    private long safeOldestReceiptInstant() {
        return oldestReceiptInstant(instant, limits.receiptWindowTicks());
    }

    static long oldestReceiptInstant(SimInstant instant, long window) {
        return instant.ticks() < window ? 0L : instant.ticks() - window;
    }

    private boolean onOwnerThread() {
        return Thread.currentThread() == ownerThread;
    }

    private void requireOwnerThread() {
        if (!onOwnerThread()) {
            throw new IllegalStateException("FrontierEngine may run only on its owning server thread");
        }
    }

    private static String boundedFailure(RuntimeException error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String detail = root.getClass().getSimpleName() + ": " + Objects.toString(root.getMessage(), "no detail");
        if (root != error) detail += " <- " + error.getClass().getSimpleName() + ": " + Objects.toString(error.getMessage(), "no detail");
        return detail.length() <= 240 ? detail : detail.substring(0, 240);
    }
}
