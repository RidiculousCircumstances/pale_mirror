package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.*;
import net.minecraft.world.phys.*;
import java.lang.ref.WeakReference;
import java.util.*;

/** Main-thread-only native graph work. Fair short slices share one soft budget per level turn.
 * No evaluator, collision cache, live level or entity reference survives a slice. */
final class FrontierV3NativePathPreparations {
    private static final int MAX_QUERIES = 256, MAX_PER_BODY = 8, EXPANSIONS_PER_SLICE = 8, SLICES_PER_REGION = 16;
    private static final Map<Mob, Map<Key, Task>> TASKS = new WeakHashMap<>();
    private static final Map<ServerLevel, Turn> TURNS = new WeakHashMap<>();
    private static final boolean TRACE_RETIREMENT = Boolean.getBoolean("pale_mirror.debug.native_path_continuations");
    private static final Map<Mob, String> LAST_RETIREMENT = new WeakHashMap<>();
    enum Purpose { MOVEMENT, SERVICE_PARKING_PROBE, COURTESY_PROBE }
    record Key(Purpose purpose, BlockPos target, FrontierV3NavigationScope scope, Optional<UnitNavigationProfile> profile,
               PedestrianTraversalPolicy traversal, List<AABB> obstacles) {
        Key { target = target.immutable(); obstacles = List.copyOf(obstacles); }
    }
    private static final class Task {
        final WeakReference<Mob> actor;
        final Key key;
        final Vec3 origin;
        final float width, height;
        final FrontierV3NativePathSearch search;
        final long createdAt;
        long lastStepAt = Long.MIN_VALUE;
        int slices;
        boolean queued;
        String failure = "NONE";
        boolean retired;
        Runnable ready;
        Task(Mob body, Key key) {
            actor = new WeakReference<>(body); this.key = key; origin = body.position(); width=body.getBbWidth();height=body.getBbHeight();
            createdAt = body.level().getGameTime();
            search = new FrontierV3NativePathSearch(key.target(), 4096, FrontierV3PhysicalPathPolicy.MAX_PATH_NODES);
        }
        boolean current(Mob body, ServerLevel level) {
            return !retired && body != null && body.isAlive() && !body.isRemoved() && body.level() == level
                    && BlockPos.containing(origin).equals(body.blockPosition())
                    && width==body.getBbWidth() && height==body.getBbHeight();
        }
        void notifyReady() {var callback=ready;ready=null;if(callback!=null)callback.run();}
        void retire() {
            if (TRACE_RETIREMENT && !retired && !search.finished()) {
                var body = actor.get();
                if (body != null) LAST_RETIREMENT.put(body, "at=" + body.level().getGameTime() + ";created=" + createdAt
                        + ";slices=" + slices + ";caller=" + StackWalker.getInstance().walk(stream -> stream.skip(1).limit(7)
                            .map(frame -> frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber()).toList()));
            }
            retired=true;notifyReady();
        }
    }
    private static final class Turn {
        // Movement receives more turns, with a guaranteed opportunity for the
        // parking and courtesy work needed to clear its next passage.
        private static final List<Purpose> ROTATION =
                List.of(Purpose.MOVEMENT, Purpose.COURTESY_PROBE, Purpose.MOVEMENT, Purpose.SERVICE_PARKING_PROBE);
        long at = Long.MIN_VALUE;
        private int next;
        private final EnumMap<Purpose, ArrayDeque<Task>> queues = new EnumMap<>(Purpose.class);
        Turn() { for (var purpose : Purpose.values()) queues.put(purpose, new ArrayDeque<>()); }
        void add(Task task) { queues.get(task.key.purpose()).addLast(task); }
        int size() { return queues.values().stream().mapToInt(ArrayDeque::size).sum(); }
        void purge() { queues.values().forEach(queue -> queue.removeIf(task -> task.retired || task.actor.get() == null)); }
        Task poll() {
            for (int attempts = 0; attempts < ROTATION.size(); attempts++) {
                var task = queues.get(ROTATION.get(next)).pollFirst();
                next = (next + 1) % ROTATION.size();
                if (task != null) return task;
            }
            return null;
        }
        boolean canAdmit(Purpose purpose) {
            long reserved = queues.entrySet().stream().filter(entry -> entry.getKey() != purpose && entry.getValue().isEmpty()).count();
            return size() < MAX_QUERIES - reserved;
        }
    }

    static Path search(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            List<AABB> obstacles, Optional<UnitNavigationProfile> profile, PedestrianTraversalPolicy traversal, Purpose purpose) {
        int radius = FrontierV3PhysicalPathPolicy.MAX_PATH_NODES;
        var origin = actor.blockPosition();
        if (Math.abs((long) target.getX() - origin.getX()) > radius
                || Math.abs((long) target.getY() - origin.getY()) > radius
                || Math.abs((long) target.getZ() - origin.getZ()) > radius) return null;
        var key = new Key(Objects.requireNonNull(purpose), target, scope, profile, traversal, obstacles);
        var tasks = TASKS.computeIfAbsent(actor, ignored -> new LinkedHashMap<>());
        tasks.values().removeIf(task -> { if (!task.current(actor, level)) task.retire(); return task.retired; });
        var task = tasks.get(key);
        // Moving pedestrians do not restart an unfinished graph every frame. Its
        // obstacle sample is advice; the caller checks current occupants before use.
        if (task == null && !obstacles.isEmpty()) task = tasks.values().stream().filter(prior ->
                prior.key.purpose()==purpose && !prior.key.obstacles().isEmpty() && prior.key.target().equals(key.target())
                    && prior.key.scope().equals(key.scope()) && prior.key.profile().equals(key.profile())
                    && prior.key.traversal().equals(key.traversal())).findFirst().orElse(null);
        if (task == null) {
            var turn = TURNS.computeIfAbsent(level, ignored -> new Turn());
            turn.purge();
            if (tasks.size() >= MAX_PER_BODY || !turn.canAdmit(purpose))
                throw new FrontierV3ClearanceProbe.Pending("native-path-capacity:" + purpose);
            task = new Task(actor, key); tasks.put(key, task); turn.add(task); task.queued = true;
        }
        advance(level);
        if (!task.current(actor, level) || !task.search.finished())
            throw new FrontierV3ClearanceProbe.Pending("native-path-planning;visited=" + task.search.visited());
        return task.search.result();
    }
    /** Existing owned entity boundary supplies the clock, including while its roster is not scanned. */
    static void advance(ServerLevel level) {
        var turn = TURNS.get(level);
        if (turn == null || turn.at == level.getGameTime()) return;
        turn.at = level.getGameTime();
        var budget = new FrontierV3PhysicalTransitionBudget((long)
                (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D), System::nanoTime);
        while (budget.tryStart()) {
            var task = turn.poll();
            if (task == null) break;
            task.queued = false; var body = task.actor.get();
            if (!task.current(body, level)) { task.retire(); continue; }
            task.lastStepAt = level.getGameTime(); task.slices++;
            try { step(level, body, task, budget); }
            catch (RuntimeException failed) { task.failure = failed.getClass().getName(); throw failed; }
            if (!task.search.finished()) { turn.add(task); task.queued = true; }
            else task.notifyReady();
        }
    }
    /** Collecting the surroundings costs far more than one slice, so a query keeps them for a few slices while the turn has time. */
    private static void step(ServerLevel level, Mob body, Task task, FrontierV3PhysicalTransitionBudget budget) {
        var key = task.key;
        var clearance = new FrontierV3PathClearance.Query(level, body, key.profile().map(UnitNavigationProfile::operatesPassages).orElse(false));
        var evaluator = FrontierV3PedestrianTraffic.evaluator(level, body, key.scope(), key.obstacles(), key.profile(), key.traversal(), clearance);
        var origin = BlockPos.containing(task.origin); int radius = FrontierV3PhysicalPathPolicy.MAX_PATH_NODES;
        evaluator.prepare(new PathNavigationRegion(level, origin.offset(-radius,-radius,-radius), origin.offset(radius,radius,radius)), body);
        try {
            var graph = new FrontierV3NativePathSearch.Graph() {
                public Node start() { return evaluator.getStart(); }
                public List<Node> neighbours(Node from) {
                    var values = new Node[32]; int count = evaluator.getNeighbors(values, from);
                    return Arrays.asList(Arrays.copyOf(values, count));
                }
            };
            int slice = 0;
            do task.search.advance(graph, EXPANSIONS_PER_SLICE);
            while (!task.search.finished() && ++slice < SLICES_PER_REGION && budget.tryStart());
        } finally { evaluator.done(); }
    }
    static void completed(Mob actor, BlockPos target, Purpose purpose) {
        var tasks = TASKS.get(actor); if (tasks == null) return;
        tasks.values().removeIf(task -> { if (task.key.target().equals(target) && task.key.purpose()==purpose) task.retire(); return task.retired; });
        if (tasks.isEmpty()) TASKS.remove(actor);
    }
    static void forget(Mob actor) {
        var tasks = TASKS.remove(actor); if (tasks != null) tasks.values().forEach(Task::retire);
    }
    static void forget(Mob actor, Purpose purpose) {
        var tasks=TASKS.get(actor);if(tasks==null)return;
        tasks.values().removeIf(task->{if(task.key.purpose()==purpose)task.retire();return task.retired;});
        if(tasks.isEmpty())TASKS.remove(actor);
    }
    static void whenReady(Mob actor,Purpose purpose,Runnable callback) {
        var tasks=TASKS.get(actor);if(tasks==null){callback.run();return;}
        boolean pending=false;
        for(var task:tasks.values())if(task.key.purpose()==purpose && !task.retired && !task.search.finished()){
            task.ready=Objects.requireNonNull(callback);pending=true;
        }
        if(!pending)callback.run();
    }
    static String describe(Mob actor) {
        var tasks=TASKS.get(actor);if(tasks==null)return "queries=0";
        var turn = actor.level() instanceof ServerLevel level ? TURNS.get(level) : null;
        return tasks.values().stream().map(task->task.key.purpose()+":target="+task.key.target()+",visited="+task.search.visited()
                +",finished="+task.search.finished()+",retired="+task.retired+",origin="+task.origin
                +",request="+System.identityHashCode(task)+",created="+task.createdAt+",lastStep="+task.lastStepAt+",slices="+task.slices+",queued="+task.queued
                +",body="+actor.getId()+",failure="+task.failure).toList()
                + ";levelTurn=" + (turn == null ? "NONE" : turn.at + ";queue=" + turn.size())
                + (TRACE_RETIREMENT ? ";lastRetirement=" + LAST_RETIREMENT.getOrDefault(actor, "NONE") : "");
    }
    private FrontierV3NativePathPreparations() { }
}
