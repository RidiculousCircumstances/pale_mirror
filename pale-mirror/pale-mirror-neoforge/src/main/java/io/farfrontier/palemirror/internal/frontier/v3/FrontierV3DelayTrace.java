package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import jdk.jfr.*;
import java.util.concurrent.atomic.AtomicLong;

/** Optional bounded JFR evidence. No canonical state, retention store, scheduling or repair authority. */
final class FrontierV3DelayTrace {
    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory.getThreadMXBean();
    private static long cpu() {
        try { return CPU.isCurrentThreadCpuTimeSupported() && CPU.isThreadCpuTimeEnabled() ? CPU.getCurrentThreadCpuTime() : -1; }
        catch (RuntimeException unavailable) { return -1; }
    }
    private static final String PROCESS = FrontierV3ExecutionIds.PROCESS;
    private static final AtomicLong EVENTS = new AtomicLong();
    private static final class Local {
        Context action;
        long cause, turn, advance;
        Operation operation;
        String world = "unbound";
        boolean route;
    }
    private static final ThreadLocal<Local> CURRENT = ThreadLocal.withInitial(Local::new);
    private static final EventType POINTS = EventType.getEventType(Point.class);
    private static final EventType DELIVERY_POINTS = EventType.getEventType(DeliveryPoint.class);
    private static final EventType ECONOMIC_POINTS = EventType.getEventType(EconomicPoint.class);
    private static final EventType TURNS = EventType.getEventType(Turn.class);
    private static final EventType ATTEMPTS = EventType.getEventType(Attempt.class);
    private static final EventType STAGES = EventType.getEventType(Stage.class);
    private static final EventType MEALS = EventType.getEventType(MealProgress.class);
    private FrontierV3DelayTrace() { }

    @Name("pale_mirror.DelayPoint") @Label("Simulation dependency lifecycle") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static class Point extends Event {
        long sequence, monotonicNanos, cpuNanos, id, parent, observedBy, causedBy, turn, advance, observedTurn, observedAdvance, revision, tick, value;
        String world, action, kind, subject, type, phase, reference, detail, executionOwnerKind, executionOwnerSubject, operation, requester;
        long operationTick, operationRevision, dependency;
        String assignedActionKey, traceProcess;
    }
    @Name("pale_mirror.DeliveryDelayPoint") @Label("Delivery dependency lifecycle") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class DeliveryPoint extends Point { }
    @Name("pale_mirror.EconomicPreparationPoint") @Label("Economic preparation lifecycle") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class EconomicPoint extends Point { }
    @Name("pale_mirror.MealProgress") @Label("Resident meal progress") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class MealProgress extends Event {
        String settlement, resident, meal, stage, phase, stock;
        long tick, phaseSince, mealsConsumed;
    }
    static boolean mealsEnabled() { return MEALS.isEnabled(); }
    static void mealProgress(long tick, SubjectId resident, io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementActivityState.Meal meal,
            String stock, long mealsConsumed) {
        var event = new MealProgress();
        event.settlement = meal.activity().settlementId().value(); event.resident = resident.value();
        event.meal = meal.activity().claimId().value(); event.stage = meal.stage().name(); event.phase = meal.activity().phase().name();
        event.stock = stock; event.tick = tick; event.phaseSince = meal.phaseAt(); event.mealsConsumed = mealsConsumed;
        event.commit();
    }
    @Name("pale_mirror.ClockTurn") @Label("Simulation owner turn and following gate") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class Turn extends Event {
        long sequence, id, parent, previousTurn, previousAdvance, previousCause, startedNanos, endedNanos, startedCpuNanos, endedCpuNanos, beforeTick, afterTick, beforeDebt, debt, revision, dependency;
        int actionsLeft, weightLeft, classificationsLeft, executionsLeft;
        String world, gate, action, budgetCause;
    }
    @Name("pale_mirror.ClockAttempt") @Label("Requested and achieved simulation advance") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class Attempt extends Event {
        long sequence, id, parent, turn, previousAdvance, previousCause, startedNanos, endedNanos, startedCpuNanos, endedCpuNanos, beforeTick, afterTick, targetTick, debt;
        int actions, weight, classifications, executions, transactions;
        int actionsLimit, weightLimit, classificationsLimit, executionsLimit;
        String world, deferred;
    }
    @Name("pale_mirror.ExecutionStage") @Label("Correlated simulation execution stage") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class Stage extends Event {
        long sequence, startedNanos, endedNanos, startedCpuNanos, endedCpuNanos, attempt, turn, advance, revision, tick;
        String action, world, stage, kind, subject;
    }
    @Name("pale_mirror.SchedulePressure") @Label("Exact schedule pressure") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class Pressure extends Event {
        long monotonicNanos, tick, readyLag, deadlineLag;
        int total, ready, held, future, checking;
        String world;
    }
    private static final EventType PRESSURE = EventType.getEventType(Pressure.class);
    static void pressure(String world, FrontierExecutionMetrics.QueuePressure cut) {
        try {
            if (!PRESSURE.isEnabled()) return;
            var event = new Pressure(); event.monotonicNanos = System.nanoTime(); event.world = world;
            event.tick = cut.observedAtTicks(); event.total = cut.total(); event.ready = cut.ready();
            event.held = cut.held(); event.future = cut.future(); event.checking = cut.checking();
            event.readyLag = cut.oldestReadyLagTicks(); event.deadlineLag = cut.oldestDeadlineLagTicks(); event.commit();
        } catch (RuntimeException ignored) { }
    }
    static void appended(TransactionRecord record, long sequence) {
        try {
            if (!POINTS.isEnabled()) return;
            var event = new Point(); event.sequence = EVENTS.incrementAndGet(); event.monotonicNanos = System.nanoTime();
            event.type = "TRANSACTION"; event.phase = "APPENDED"; event.world = record.worldId().value();
            event.revision = record.revision().value(); event.tick = record.instant().ticks();
            var local = CURRENT.get(); event.parent = local.cause; event.causedBy = local.cause;
            event.turn = local.turn; event.advance = local.advance;
            event.reference = record.id().value(); event.value = sequence; event.commit();
        } catch (RuntimeException ignored) { }
    }
    record Operation(String request, String requester, long tick, long revision) { }
    interface Scope extends AutoCloseable { @Override void close(); }
    static boolean pointsEnabled() { return POINTS.isEnabled() || DELIVERY_POINTS.isEnabled() || ECONOMIC_POINTS.isEnabled(); }
    static Scope operation(CanonicalOwnerId requester, SubjectId request, long tick, long revision) {
        return operation(requester, request.value(), tick, revision);
    }
    static Scope operation(CanonicalOwnerId requester, String request, long tick, long revision) {
        return operation(new Operation(request, requester.kind().name() + "/" + requester.subject().value(), tick, revision));
    }
    /** Native acquisition can occur after the preparation trace scope ended.
     * Preserve its actual scheduling identity without inventing a domain revision. */
    static Scope waitingOperation(ScheduledExecutionOwner requester, String request, long tick) {
        return hasOperation() ? () -> { } : operation(new Operation(request,
                "SCHEDULED/" + requester.kind().name() + "/" + requester.subject().value(), tick, 0));
    }
    private static Scope operation(Operation operation) {
        var local = CURRENT.get(); var previous = local.operation;
        local.operation = operation;
        return () -> local.operation = previous;
    }
    static boolean hasOperation() { return CURRENT.get().operation != null; }
    static void dependency(long route, String phase, String detail) {
        if (!hasOperation()) return;
        var local = CURRENT.get();
        if (local.cause != 0) point(local.action, local.cause, 0, "ROUTE_WAIT", phase, detail, 0,
                local.world, local.turn, local.advance, null, local.operation, true, route);
    }
    static long route(String world, boolean requested, String description) {
        if (!pointsEnabled()) return 0;
        long id = FrontierV3ExecutionIds.next();
        routePhase(world, id, requested ? "REQUESTED" : "OBSERVED_PENDING", description, 0);
        return id;
    }
    static void routePhase(String world, long id, String phase, String detail, long value) {
        if (id != 0) point(null, id, 0, "ROUTE_CALCULATION", phase, detail, value, world, 0, 0, null, null, true, 0);
    }
    static void underRoute(long id, Runnable action) {
        if (id == 0 || !pointsEnabled()) { action.run(); return; }
        var local = CURRENT.get(); long previous = local.cause;
        boolean previousRoute = local.route;
        local.cause = id; local.route = true;
        try { action.run(); } finally { local.cause = previous; local.route = previousRoute; }
    }
    static java.util.Map<String, Object> preparationIdentity(java.util.concurrent.CompletableFuture<?> result) {
        return result instanceof TracedFuture<?> traced ? java.util.Map.of("traceTaskId", traced.trace.id, "traceProcess", PROCESS) : java.util.Map.of();
    }
    static void observed(java.util.concurrent.CompletableFuture<?> result) {
        if (result instanceof FrontierV3CalculationFuture<?> calculation) calculation.observed();
        if (result instanceof TracedFuture<?> traced) traced.trace.mark("OBSERVED");
    }
    static void prefixObserved(java.util.concurrent.CompletableFuture<?> result, String checkpoint) {
        if (result instanceof TracedFuture<?> traced) traced.trace.mark("PREFIX_OBSERVED", checkpoint, 0);
    }
    static final class TracedFuture<T> extends FrontierV3CalculationFuture<T> {
        final Task trace;
        TracedFuture(io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerCalculationDependency identity, Task trace) { super(identity); this.trace = trace; }
    }
    record Context(long attempt, String world, ScheduledAction action, long revision, long tick) { }

    static FrontierExecutionMetrics.Span action(WorldId world, ScheduledAction action, Revision revision, SimInstant at) {
        if (!POINTS.isEnabled() && !STAGES.isEnabled()) return () -> { };
        var local = CURRENT.get(); var previous = local.action; long previousCause = local.cause;
        var context = new Context(FrontierV3ExecutionIds.next(), world.value(), action, revision.value(), at.ticks());
        local.action = context; local.cause = context.attempt();
        point(context, context.attempt(), previousCause, "ACTION", "BEGIN", "", 0);
        return () -> {
            try { point(context, context.attempt(), previousCause, "ACTION", "END", "", 0); }
            finally { local.action = previous; local.cause = previousCause; }
        };
    }

    static boolean stagesEnabled() { return STAGES.isEnabled(); }
    /** Actual server-thread service, including calls outside a scheduled action.
     * Optional evidence only; neither attribution nor a recorder failure grants work. */
    static FrontierExecutionMetrics.Span ownerService(String phase, CanonicalOwnerId owner, long tick) {
        try {
            if (!stagesEnabled()) return () -> { };
            var event = stage(FrontierExecutionMetrics.Stage.PHYSICAL, "owner-service/" + phase,
                    owner.kind().name() + "/" + owner.subject().value());
            event.world = owner.world().value(); event.tick = tick;
            return () -> close(event);
        } catch (RuntimeException unavailable) { return () -> { }; }
    }
    static Stage stage(FrontierExecutionMetrics.Stage stage, String kind, String subject) {
        if (!STAGES.isEnabled()) return null;
        var event = new Stage(); var local = CURRENT.get(); var context = local.action;
        event.turn = local.turn; event.advance = local.advance;
        event.sequence = EVENTS.incrementAndGet(); event.startedNanos = System.nanoTime();
        event.stage = stage.name(); event.kind = kind; event.subject = subject; event.startedCpuNanos = cpu();
        if (context != null) {
            event.attempt = context.attempt(); event.action = context.action().id().value();
            event.revision = context.revision(); event.tick = context.tick(); event.world = context.world();
        }
        event.begin(); return event;
    }
    static void close(Stage event) {
        if (event == null) return;
        try { event.endedNanos = System.nanoTime(); event.endedCpuNanos = cpu(); event.end(); event.commit(); } catch (RuntimeException ignored) { }
    }
    /** Adapter-only worker envelope; no knowledge of navigation or scheduling policy. */
    static java.util.concurrent.Executor executor(java.util.concurrent.Executor delegate, String type, String world) {
        return work -> {
            var trace = task(type, world);
            if (trace.id == 0) { delegate.execute(work); return; }
            trace.mark("QUEUED");
            try {
                delegate.execute(() -> {
                    trace.run(() -> {
                        trace.mark("RUNNING");
                        try { work.run(); trace.mark("COMPUTED"); }
                        catch (RuntimeException | Error failure) { trace.mark("FAILED"); throw failure; }
                    });
                });
            } catch (RuntimeException failure) { trace.mark("QUEUE_BUSY"); throw failure; }
        };
    }
    static Task task(String type, String world) {
        return task(type, world, null);
    }
    static Task task(String type, String world, ScheduledExecutionOwner executionOwner) {
        try {
            if (!pointsEnabled()) return Task.OFF;
            var local = CURRENT.get();
            if (!POINTS.isEnabled() && local.operation == null && !local.route) return Task.OFF;
            return new Task(FrontierV3ExecutionIds.next(), type, local.action, world, local.cause, local.turn, local.advance, executionOwner); }
        catch (RuntimeException ignored) { return Task.OFF; }
    }
    /** Retained preparations may outlive the recording that observes them. Metadata belongs
     * to the existing future, with no registry and no event/CPU collection while disabled. */
    static Task retainedTask(String type, String world, ScheduledExecutionOwner executionOwner, CommandId assignedOperation, long identity) {
        var local = CURRENT.get();
        return new Task(identity, type, local.action, world, local.cause, local.turn, local.advance,
                executionOwner, true, assignedOperation == null ? "" : assignedOperation.value());
    }
    static final class Task {
        static final Task OFF = new Task(0, "", null, "", 0, 0, 0, null);
        final long id;
        final String type, world;
        final Context context;
        final long parent, turn, advance;
        final ScheduledExecutionOwner executionOwner;
        final Operation operation;
        final boolean route, retained;
        final String assignedActionKey;
        Task(long id, String type, Context context, String world, long parent, long turn, long advance,
                ScheduledExecutionOwner executionOwner) {
            this(id, type, context, world, parent, turn, advance, executionOwner, false, "");
        }
        Task(long id, String type, Context context, String world, long parent, long turn, long advance,
                ScheduledExecutionOwner executionOwner, boolean retained, String assignedActionKey) {
            this.id = id; this.type = type; this.context = context; this.world = world;
            this.retained = retained; this.assignedActionKey = assignedActionKey;
            this.parent = parent; this.turn = turn; this.advance = advance;
            this.executionOwner = executionOwner;
            this.operation = id == 0 ? null : CURRENT.get().operation;
            this.route = id != 0 && CURRENT.get().route;
        }
        void run(Runnable action) {
            call(() -> { action.run(); return null; });
        }
        <T> T call(java.util.function.Supplier<T> action) {
            if (id == 0) return action.get();
            var local = CURRENT.get(); var oldAction = local.action;
            long oldCause = local.cause, oldTurn = local.turn, oldAdvance = local.advance;
            var previousOperation = local.operation;
            var previousWorld = local.world; boolean previousRoute = local.route;
            local.action = context; local.cause = id; local.turn = turn; local.advance = advance;
            local.operation = operation; local.world = world; local.route = route;
            try { return action.get(); }
            finally {
                local.action = oldAction; local.cause = oldCause; local.turn = oldTurn; local.advance = oldAdvance; local.operation = previousOperation;
                local.world = previousWorld; local.route = previousRoute;
            }
        }
        void deliver(Runnable action) {
            if (id == 0) { action.run(); return; }
            var local = CURRENT.get(); var oldAction = local.action;
            long oldCause = local.cause, oldTurn = local.turn, oldAdvance = local.advance;
            local.action = null; local.cause = id; local.turn = 0; local.advance = 0;
            try { action.run(); }
            finally { local.action = oldAction; local.cause = oldCause; local.turn = oldTurn; local.advance = oldAdvance; }
        }
        void notifyReady(Runnable ready) { run(() -> { mark("NOTIFY_BEGIN"); ready.run(); }); }
        void mark(String phase) { mark(phase, "", 0); }
        void mark(String phase, String reference, long value) {
            if (id != 0) point(context, id, parent, type, phase, reference, value, world, turn, advance, executionOwner, operation, retained || operation != null || route, 0, assignedActionKey);
        }
        boolean matches(ScheduledAction action, long revision) {
            return context != null && context.action().equals(action) && context.revision() == revision;
        }
    }
    private static void point(Context context, long id, long parent, String type, String phase, String reference, long value) {
        point(context, id, parent, type, phase, reference, value, "unbound");
    }
    private static void point(Context context, long id, long parent, String type, String phase, String reference, long value, String world) {
        if (!POINTS.isEnabled()) return;
        var local = CURRENT.get();
        point(context, id, parent, type, phase, reference, value, world, local.turn, local.advance);
    }
    private static void point(Context context, long id, long parent, String type, String phase, String reference, long value, String world, long turn, long advance) {
        point(context, id, parent, type, phase, reference, value, world, turn, advance, null, CURRENT.get().operation, false, 0);
    }
    private static void point(Context context, long id, long parent, String type, String phase, String reference,
            long value, String world, long turn, long advance, ScheduledExecutionOwner executionOwner, Operation operation, boolean delivery, long dependency) {
        point(context, id, parent, type, phase, reference, value, world, turn, advance, executionOwner, operation, delivery, dependency, "");
    }
    private static void point(Context context, long id, long parent, String type, String phase, String reference,
            long value, String world, long turn, long advance, ScheduledExecutionOwner executionOwner, Operation operation,
            boolean delivery, long dependency, String assignedActionKey) {
        try {
            Point event;
            if (POINTS.isEnabled()) event = new Point();
            else if (delivery && DELIVERY_POINTS.isEnabled()) event = new DeliveryPoint();
            else if (type.equals("ECONOMIC_FORECAST") && ECONOMIC_POINTS.isEnabled()) event = new EconomicPoint();
            else return; event.sequence = EVENTS.incrementAndGet(); event.monotonicNanos = System.nanoTime();
            event.cpuNanos = phase.equals("RUNNING") || phase.equals("COMPUTED") || phase.equals("SLICE_END") || phase.equals("FAILED") || phase.equals("YIELDED")
                    || phase.equals("REVALIDATION_BEGIN") || phase.equals("ACCEPTED") || phase.equals("REJECTED")
                    || phase.startsWith("OWNER_COMPLETION_") ? cpu() : -1;
            event.world = world; event.id = id; event.parent = parent; event.type = type; event.phase = phase; event.reference = reference; event.value = value;
            event.dependency = dependency; event.assignedActionKey = assignedActionKey; event.traceProcess = PROCESS;
            if (operation != null) {
                event.operation = operation.request(); event.requester = operation.requester();
                event.operationTick = operation.tick(); event.operationRevision = operation.revision();
            }
            var local = CURRENT.get(); var observer = local.action;
            event.observedBy = observer == null ? ((phase.equals("OBSERVED") || phase.equals("PREFIX_OBSERVED")) && local.cause != id ? local.cause : 0) : observer.attempt(); event.causedBy = local.cause;
            event.turn = turn; event.advance = advance; event.observedTurn = local.turn; event.observedAdvance = local.advance;
            if (executionOwner != null) {
                event.executionOwnerKind = executionOwner.kind().name();
                event.executionOwnerSubject = executionOwner.subject().value();
            }
            if (context != null) {
                event.world = context.world(); event.action = context.action().id().value(); event.kind = context.action().kind();
                event.subject = context.action().subject().value(); event.revision = context.revision(); event.tick = context.tick();
            }
            event.commit();
        } catch (RuntimeException ignored) { }
    }
    static void transaction(TransactionRecord record, boolean published) {
        try {
            if (!POINTS.isEnabled()) return;
            var event = new Point(); var local = CURRENT.get(); var context = local.action;
            event.causedBy = local.cause; event.turn = local.turn; event.advance = local.advance;
            event.sequence = EVENTS.incrementAndGet(); event.monotonicNanos = System.nanoTime();
            event.type = "TRANSACTION"; event.phase = published ? "PUBLISHED" : "PREPARED";
            event.world = record.worldId().value(); event.revision = record.revision().value(); event.tick = record.instant().ticks();
            event.reference = record.id().value();
            event.detail = record.events().stream().anyMatch(e -> e.payload().requiresDurableBeforeEffect()) ? "DURABLE_BEFORE_EFFECT" : "BATCHABLE";
            if (context != null) {
                event.parent = context.attempt(); event.action = context.action().id().value();
                event.kind = context.action().kind(); event.subject = context.action().subject().value();
            }
            event.commit();
        } catch (RuntimeException ignored) { }
    }
    @Name("pale_mirror.ClockState") @Label("Observed clock gate change") @Category("Pale Mirror") @StackTrace(false) @Enabled(false)
    static final class State extends Event {
        long sequence, monotonicNanos, tick, debt, dependency, turn, advance;
        boolean allowance, conditionsKnown, exactPending, commitPending, walPending;
        String world, gate, budgetCause, reason;
    }
    private static final EventType STATES = EventType.getEventType(State.class);
    static boolean statesEnabled() { return STATES.isEnabled(); }
    static void state(String world, long tick, long debt, String gate, long dependency, String budgetCause, boolean allowance, String reason, boolean exact, boolean commit, boolean wal) {
        try {
            if (!STATES.isEnabled()) return;
            var e = new State(); var local = CURRENT.get();
            e.sequence = EVENTS.incrementAndGet(); e.monotonicNanos = System.nanoTime();
            e.world = world; e.tick = tick; e.debt = debt; e.gate = gate; e.dependency = dependency;
            e.turn = local.turn; e.advance = local.advance; e.budgetCause = budgetCause; e.allowance = allowance; e.reason = reason;
            e.conditionsKnown = !reason.equals("TURN_BEGIN"); e.exactPending = exact; e.commitPending = commit; e.walPending = wal; e.commit();
        } catch (RuntimeException ignored) { }
    }
    static void walObserved(long task, String world, long through) {
        point(null, task, 0, "WAL", "RECEIPT_OBSERVED", world, through, world);
    }
    static boolean turnsEnabled() { try { return TURNS.isEnabled(); } catch (RuntimeException ignored) { return false; } }
    static Turn turn(String world, long tick) { return turn(world, tick, -1); }
    static Turn turn(String world, long tick, long debt) {
        try {
            if (!TURNS.isEnabled()) return null;
            var event = new Turn(); var local = CURRENT.get();
            event.id = FrontierV3ExecutionIds.next(); event.parent = local.cause;
            event.previousTurn = local.turn; event.previousAdvance = local.advance; event.previousCause = local.cause;
            local.turn = event.id; local.advance = 0; local.cause = event.id;
            event.sequence = EVENTS.incrementAndGet(); event.startedNanos = System.nanoTime();
            event.world = world; event.beforeTick = tick; event.beforeDebt = debt; event.startedCpuNanos = cpu();
            state(world, tick, debt, "OWNER_RUNNING", 0, "", false, "TURN_BEGIN", false, false, false);
            event.begin(); return event;
        } catch (RuntimeException ignored) { return null; }
    }
    static void close(Turn event, long tick, long debt, long revision, String gate, long dependency,
                      ScheduledAction action, WorkBudget budget, String budgetCause) {
        if (event == null) return;
        try {
            event.endedNanos = System.nanoTime(); event.endedCpuNanos = cpu(); event.afterTick = tick; event.debt = debt; event.revision = revision;
            event.gate = gate; event.dependency = dependency; event.action = action == null ? "" : action.id().value();
            event.budgetCause = budgetCause;
            if (budget != null) {
                event.actionsLeft = budget.maxActions(); event.weightLeft = budget.maxWeight();
                event.classificationsLeft = budget.maxClassificationEvaluations(); event.executionsLeft = budget.maxExecutionEvaluations();
            }
            event.end(); event.commit();
        } catch (RuntimeException ignored) { }
        finally { var local = CURRENT.get(); local.turn = event.previousTurn; local.advance = event.previousAdvance; local.cause = event.previousCause; }
    }
    static Attempt attempt(String world, long tick, long target, WorkBudget budget) {
        try {
        if (!ATTEMPTS.isEnabled()) return null;
        var event = new Attempt(); var local = CURRENT.get();
        event.id = FrontierV3ExecutionIds.next(); event.parent = local.cause; event.turn = local.turn;
        event.previousAdvance = local.advance; event.previousCause = local.cause;
        local.advance = event.id; local.cause = event.id;
        event.sequence = EVENTS.incrementAndGet(); event.startedNanos = System.nanoTime();
        event.world = world; event.beforeTick = tick; event.targetTick = target; event.startedCpuNanos = cpu();
        event.actionsLimit = budget.maxActions(); event.weightLimit = budget.maxWeight();
        event.classificationsLimit = budget.maxClassificationEvaluations(); event.executionsLimit = budget.maxExecutionEvaluations();
        event.begin(); return event;
        } catch (RuntimeException ignored) { return null; }
    }
    static void close(Attempt event, long tick, long debt, AdvanceResult result) {
        if (event == null) return;
        try {
            event.endedNanos = System.nanoTime(); event.endedCpuNanos = cpu(); event.afterTick = tick; event.debt = debt;
            if (result != null) {
                event.transactions = result.transactions().size();
                var used = result.consumed(); event.actions = used.actions(); event.weight = used.weight();
                event.classifications = used.classifications(); event.executions = used.executions();
                event.deferred = result.deferredAction().map(action -> action.id().value()).orElse("");
            }
            event.end(); event.commit();
        } catch (RuntimeException ignored) { }
        finally { var local = CURRENT.get(); local.advance = event.previousAdvance; local.cause = event.previousCause; }
    }
}
