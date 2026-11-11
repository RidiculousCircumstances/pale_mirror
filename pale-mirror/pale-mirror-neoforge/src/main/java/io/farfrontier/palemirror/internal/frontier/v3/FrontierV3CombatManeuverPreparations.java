package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.process.CombatManeuverPreparation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One addressed unfinished intention per actuator. Workers see immutable facts only. */
final class FrontierV3CombatManeuverPreparations {
    private static final int MAX_PENDING = 32, CPU_SLICE = 64;
    private static final Map<FrontierV3ServerRuntime<?, ?>, Map<ActorActuationId, Task>> TASKS = new IdentityHashMap<>();
    private static long sequence;
    private static final class Task {
        final CombatEvent.ManeuverRequested request;
        final CombatOrder initial;
        final long targetIncarnation;
        final PedestrianPreparationWaitIndex.Key key;
        FrontierWorldState snapshot;
        long tick;
        final long createdAt;
        CombatManeuverPreparation.Search search;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<CombatManeuverPreparation.Result>>> future;
        CombatManeuverPreparation.Result result;
        boolean waiting, publishing;
        MeleeStrike evasion;
        String traced = "";
        Task(FrontierWorldState state, CombatOrder order, CombatEvent.ManeuverRequested request, long incarnation, long tick) {
            snapshot = state; initial = order; this.request = request; targetIncarnation = incarnation; this.tick = tick;createdAt=tick;
            key = new PedestrianPreparationWaitIndex.Key(
                    CombatComposition.CAPABILITIES.require(order.execution()).executionOwner(state, order.execution()),
                    new CommandId("executor:maneuver-preparation-" + (++sequence)));
        }
    }
    static boolean offer(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime,
            CombatOrder order, ActorActuationId actor, SurfaceAnchor origin, MeleeManeuvers.Facts facts, long incarnation) {
        if(!order.engagement().contains(origin) || !runtime.decodedState().orElseThrow().bootstrap().bounds().contains(origin.support()))return false;
        var tasks = TASKS.computeIfAbsent(runtime, ignored -> new LinkedHashMap<>());
        var prior = tasks.get(actor);
        if (prior != null) {
            if (prior.result == null || prior.result.command().isPresent()) return true;
            var state = runtime.decodedState().orElseThrow();
            if ((prior.result.disposition()==CombatManeuverPreparation.Disposition.CHECKPOINT_WAIT
                    ? prior.search.checkpointCurrent(state,runtime.executionView().orElseThrow().instant().ticks())
                    : prior.search.geometryCurrent(state))
                    && prior.initial.targetPosition().equals(order.targetPosition()) && prior.request.origin().equals(origin)
                    && prior.initial.weapon().equals(order.weapon()) && prior.request.facts().equals(facts)
                    && !checkpointChanged(prior,state,runtime.executionView().orElseThrow().instant().ticks())) return false;
            remove(runtime, prior);
        }
        if (tasks.size() >= MAX_PENDING) {
            var obsolete = tasks.values().stream().filter(value -> value.result != null && value.result.command().isEmpty()).findFirst();
            if (obsolete.isEmpty()) return false;
            remove(runtime, obsolete.orElseThrow());
        }
        var request = new CombatEvent.ManeuverRequested(actor, order.target(), origin, facts);
        var task = new Task(runtime.decodedState().orElseThrow(), order, request, incarnation,
                runtime.executionView().orElseThrow().instant().ticks());
        tasks.put(actor, task);
        wake(level, runtime, task);
        return true;
    }
    /** Advisory only: the unused strike must still be positively withdrawn by its journal owner. */
    static boolean evasionReady(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,
            CombatOrder order,MeleeStrike strike,SurfaceAnchor origin,MeleeManeuvers.Facts facts,long incarnation) {
        if(!order.engagement().contains(origin))return false;
        var tasks=TASKS.computeIfAbsent(runtime,ignored->new LinkedHashMap<>());
        var task=tasks.get(strike.attacker());
        if(task!=null && !strike.equals(task.evasion)) { remove(runtime,task);task=null; }
        if(task==null) {
            if(tasks.size()>=MAX_PENDING)return false;
            task=new Task(runtime.decodedState().orElseThrow(),order,new CombatEvent.ManeuverRequested(strike.attacker(),strike.target(),origin,facts),
                    incarnation,runtime.executionView().orElseThrow().instant().ticks());
            task.evasion=strike;tasks.put(strike.attacker(),task);wake(level,runtime,task);return false;
        }
        if(task.result==null || task.result.command().isEmpty())return false;
        var state=runtime.decodedState().orElseThrow();long tick=runtime.executionView().orElseThrow().instant().ticks();
        var command=task.result.command().orElseThrow();
        if(!origin.equals(task.request.origin()) || !task.search.geometryCurrent(state)) { remove(runtime,task);return false; }
        var cap=CombatComposition.CAPABILITIES.require(order.execution());var kind=MeleeDuelPolicy.lateral(state,order,facts,tick,cap);
        return kind.filter(value->value==command.kind() || value.opposite()==command.kind()).isPresent()
                && cap.maneuverKnowledge(state,order.execution()).supportsPath(PedestrianPathProof.from(command.route().orElseThrow().route()))
                && MeleeManeuvers.candidates(state,order.atActorObservation(origin),command.kind(),List.of(command.station()),
                    cap.maneuverKnowledge(state,order.execution()),tick,facts).stations().contains(command.station());
    }
    static void reconcile(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,FrontierWorldState state) {
        var tasks=TASKS.get(runtime);if(tasks==null)return;
        long tick=runtime.executionView().orElseThrow().instant().ticks();
        for(var task:List.copyOf(tasks.values())) {
            var actor=task.request.observer();
            if(!actor.execution().equals(state.actorExecutions().current(actor.execution().activityKind()).get(actor.execution().actorId()))) {
                remove(runtime,task);continue;
            }
            var order=CombatComposition.CAPABILITIES.current(state,actor.execution(),tick).orElse(null);
            var target=level.getEntity(task.request.target().entity());
            if(order==null || !order.target().equals(task.request.target()) || !order.weapon().equals(task.initial.weapon()) || !order.navigation().equals(task.initial.navigation())
                    || !ActorBodyAuthority.retainsPhysicalCustody(state,actor.execution().actorId())
                    || !ActorBodyAuthority.current(state,actor.execution().actorId()).equals(actor.body())
                    || !(target instanceof LivingEntity living) || !living.isAlive()
                    || FrontierV3CombatExecutor.targetPort(living).identity().incarnation()!=task.targetIncarnation)remove(runtime,task);
            else if(checkpointChanged(task,state,tick)) {
                task.result=null;task.search=null;task.snapshot=state;task.tick=tick;
                wake(level,runtime,task);
            } else if(!task.publishing && (task.future!=null && task.future.isDone()
                    || task.future==null && (task.waiting?FrontierV3PedestrianPlanning.nativeReady(task.key)
                        :task.result==null || task.result.command().isPresent() && task.evasion==null)))
                wake(level,runtime,task); // A saturated disposable hint queue cannot strand the owning intention.
        }
    }
    private static boolean checkpointChanged(Task task,FrontierWorldState state,long tick) {
        return task.result!=null && task.result.disposition()==CombatManeuverPreparation.Disposition.CHECKPOINT_WAIT
                && !task.search.checkpointCurrent(state,tick);
    }
    static List<Map<String,Object>> diagnostic(FrontierV3ServerRuntime<?,?> runtime) {
        var tasks=TASKS.get(runtime);if(tasks==null)return List.of();
        return tasks.values().stream().map(task->Map.<String,Object>of("actor",task.request.observer().execution().actorId().value(),
                "command",task.key.command().value(),"createdAt",task.createdAt,"preparedAt",task.tick,"phase",task.traced,
                "publishing",task.publishing,"waiting",task.waiting)).toList();
    }
    static void cancel(FrontierV3ServerRuntime<?, ?> runtime, ActorActuationId actor) {
        var tasks = TASKS.get(runtime);
        if (tasks != null) { var task = tasks.get(actor); if (task != null) remove(runtime, task); }
    }
    private static void remove(FrontierV3ServerRuntime<?, ?> runtime, Task task) {
        var tasks = TASKS.get(runtime);
        if (tasks != null && tasks.get(task.request.observer()) == task) tasks.remove(task.request.observer());
        if (task.future != null) task.future.cancel(false);
        FrontierV3PedestrianPlanning.releaseNative(task.key);
    }
    static void forget(FrontierV3ServerRuntime<?, ?> runtime) {
        var tasks = TASKS.remove(runtime);
        if (tasks != null) for (var task : tasks.values()) {
            if (task.future != null) task.future.cancel(false);
            FrontierV3PedestrianPlanning.releaseNative(task.key);
        }
    }
    private static void wake(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime, Task task) {
        runtime.enqueueResponsive(task, () -> advance(level, runtime, task));
    }
    private static boolean advance(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, FrontierWorldProjection> runtime, Task task) {
        var tasks = TASKS.get(runtime);
        if (tasks == null || tasks.get(task.request.observer()) != task) return true;
        var state = runtime.decodedState().orElseThrow();
        long tick = runtime.executionView().orElseThrow().instant().ticks();
        var execution = task.request.observer().execution();
        if (!execution.equals(state.actorExecutions().current(execution.activityKind()).get(execution.actorId()))
                || !ActorBodyAuthority.retainsPhysicalCustody(state, execution.actorId())
                || !ActorBodyAuthority.current(state, execution.actorId()).equals(task.request.observer().body())) {
            remove(runtime, task); return true;
        }
        var order = CombatComposition.CAPABILITIES.current(state, execution, tick).orElse(null);
        var entity = level.getEntity(ActorBodyId.entityId(state.bootstrap().worldId(), execution.actorId()));
        var opponent = level.getEntity(task.request.target().entity());
        if (order == null || !order.engagement().contains(task.request.origin()) || !order.target().equals(task.request.target()) || !order.weapon().equals(task.initial.weapon()) || !order.navigation().equals(task.initial.navigation())
                || !(entity instanceof Mob fighter) || !(opponent instanceof LivingEntity target) || !target.isAlive() || !fighter.isAlive()
                || FrontierV3CombatExecutor.targetPort(target).identity().incarnation() != task.targetIncarnation
                || state.combat().pending().containsKey(order.owner()) && !Objects.equals(state.combat().pending().get(order.owner()),task.evasion)
                || task.evasion!=null && !task.evasion.equals(state.combat().pending().get(order.owner()))) { remove(runtime, task); return true; }
        if (task.publishing) return true;
        var physicalOrigin = FrontierV3SupportedBodyCapture.observe(level, fighter);
        if (physicalOrigin.isEmpty() || !physicalOrigin.orElseThrow().supportingSurface().equals(task.request.origin())) {
            trace(level, task, fighter, target, order, "OBSOLETE_ORIGIN"); remove(runtime, task); return true;
        }
        if (task.waiting) {
            if (!FrontierV3PedestrianPlanning.nativeReady(task.key)) return true;
            task.waiting = false;
            if (!task.search.geometryCurrent(state)) {
                trace(level, task, fighter, target, order, "RESTART_LOCAL_GEOMETRY");
                task.snapshot = state; task.tick = tick; task.search = null;
            }
        }
        if (task.future != null) {
            if (!task.future.isDone()) return true;
            var step = task.future.join(); task.future = null;
            if (!task.search.geometryCurrent(state)) {
                trace(level, task, fighter, target, order, "RESTART_LOCAL_GEOMETRY");
                task.snapshot = state; task.tick = tick; task.search = null;
            } else if (step.observation().result().isEmpty()) {
                step = step.readdress(prior -> task.search.currentRequest(state, prior));
                task.waiting = true;
                FrontierV3PedestrianPlanning.awaitNative(task.key, step, () -> wake(level, runtime, task));
                trace(level, task, fighter, target, order, "ROUTE_WAIT:" + step.observation().requests().size());
                return true;
            } else task.result = step.observation().result().orElseThrow();
        }
        if (task.result != null) {
            if(checkpointChanged(task,state,tick)) {
                task.result=null;task.search=null;task.snapshot=state;task.tick=tick;
            }
        }
        if (task.result != null) {
            if (task.result.command().isEmpty()) {
                trace(level, task, fighter, target, order, "BLOCKED:" + task.result.reason());
                FrontierV3PedestrianPlanning.releaseNative(task.key); return true;
            }
            var origin = FrontierV3SupportedBodyCapture.observe(level, fighter);
            if (origin.isEmpty() || !origin.orElseThrow().supportingSurface().equals(task.request.origin())) {
                trace(level, task, fighter, target, order, "OBSOLETE_ORIGIN"); remove(runtime, task); return true;
            }
            if(task.evasion!=null)return true;
            trace(level, task, fighter, target, order, "ADMISSION");
            var result = FrontierV3CommandSubmission.propose(runtime, "combat-maneuver-prepared", order.owner().value(), task.result.command().orElseThrow());
            if (result instanceof CommandResult.Rejected rejected) {
                trace(level, task, fighter, target, order, "REJECTED:" + rejected.rejection().detail()); remove(runtime, task); return true;
            }
            if (result instanceof CommandResult.Pending pending && pending.reason() == CommandResult.Pending.Reason.PREDECESSOR) return false;
            task.publishing = true;
            runtime.afterCommand(result, () -> remove(runtime, task));
            return true;
        }
        var view = PedestrianRoutePlanning.readView();
        var reads = FrontierV3PedestrianPlanning.nativeReads(task.key);
        var snapshot = state;
        var submitted = runtime.prepareOwnerSlices(task.key.owner(),io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency.COMBAT, () -> {
            if (task.search == null) task.search = new CombatManeuverPreparation.Search(snapshot, task.request, tick,task.evasion!=null);
            else task.search.refresh(snapshot, tick);
            var step = PedestrianRoutePlanning.prepare(view, reads, () -> task.search.advance(CPU_SLICE));
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        });
        if (submitted.isEmpty()) { trace(level, task, fighter, target, order, "CAPACITY"); return false; }
        task.future = submitted.orElseThrow();
        task.future.whenComplete((result, failure) -> wake(level, runtime, task));
        trace(level, task, fighter, target, order, "CPU");
        return true;
    }
    private static void trace(ServerLevel level, Task task, Mob fighter, LivingEntity target, CombatOrder order, String phase) {
        if (phase.equals(task.traced)) return;
        task.traced = phase;
        FrontierV3CombatTrace.decision(level, fighter, target, order, order.fallback(), "MANEUVER_PREPARATION_" + phase,
                Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition())), 0, 0, 0, 0, true);
    }
    private FrontierV3CombatManeuverPreparations() { }
}
