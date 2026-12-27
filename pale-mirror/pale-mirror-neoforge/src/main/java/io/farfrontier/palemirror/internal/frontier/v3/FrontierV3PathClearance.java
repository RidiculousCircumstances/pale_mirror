package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

/** Shared block-only body clearance for native edges and the actuator's actual next target.
 * Living pedestrians remain the traffic owner's concern, never solid terrain. */
final class FrontierV3PathClearance {
    private static final double SAMPLE_DISTANCE = 0.25;
    /** Anything thicker is a block to climb, which the search gives a node of its own. */
    private static final double THICKEST_COVER = 0.25;
    private FrontierV3PathClearance() { }

    static Vec3 point(ServerLevel level, Mob actor, BlockPos node) {
        double offset = (int) (actor.getBbWidth() + 1.0F) * 0.5;
        return new Vec3(node.getX() + offset, FrontierV3LoadedWorld.ready(level, node) ? floor(level, node) : node.getY(), node.getZ() + offset);
    }
    /** Minecraft counts the block below as the floor and forgets a carpet lying on it, inside the node's own cell. */
    private static double floor(ServerLevel level, BlockPos node) {
        var cover = level.getBlockState(node).getCollisionShape(level, node);
        double top = cover.isEmpty() ? 0 : cover.max(net.minecraft.core.Direction.Axis.Y), floor = WalkNodeEvaluator.getFloorLevel(level, node);
        return top > 0 && top <= THICKEST_COVER ? Math.max(floor, node.getY() + top) : floor;
    }
    static boolean path(ServerLevel level, Mob actor, Path path) {
        if (path == null || path.getNodeCount() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) return false;
        var query = new Query(level, actor, actor.getNavigation().getNodeEvaluator().canOpenDoors());
        return query.path(path);
    }
    private static boolean path(Query query, Path path, Vec3 origin) {
        if (path == null || path.getNodeCount() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) return false;
        int first = path.getNextNodeIndex();
        // Vanilla rounds a grounded half-height contact up to its start node.
        // That cell's centre need not be occupiable. The actual already-present
        // body departs directly to the first neighbour, still sweeping every box.
        // Beside an open door leaf only the start cell's centre faces the opening:
        // then the start node stays the first step and the body aligns before leaving.
        if (first == 0 && path.getNodeCount() > 1 && query.observedStart(path.getNode(0).asBlockPos())
                && (query.move(origin, query.point(path.getNode(1).asBlockPos())) || !query.alignsAt(path.getNode(0).asBlockPos()))) first = 1;
        for (int i = first; i < path.getNodeCount(); i++) {
            var next = query.point(path.getNode(i).asBlockPos());
            var from = i == first ? origin : query.point(path.getNode(i - 1).asBlockPos());
            if (!query.move(from, next)) return false;
        }
        if (first > path.getNextNodeIndex()) path.setNextNodeIndex(first);
        return true;
    }
    static boolean edge(ServerLevel level, Mob actor, BlockPos from, BlockPos to) {
        return new Query(level, actor, actor.getNavigation().getNodeEvaluator().canOpenDoors()).edge(from, to);
    }
    /** The remaining first segment. A door shut in front of its operator is still a passage:
     * the passage owner opens it, or holds the body, before any movement is actuated. */
    static boolean approach(ServerLevel level, Mob actor, BlockPos next) {
        var query = new Query(level, actor, actor.getNavigation().getNodeEvaluator().canOpenDoors());
        return query.move(actor.position(), query.point(next));
    }
    static boolean move(ServerLevel level, Mob actor, Vec3 from, Vec3 to) {
        return new Query(level, actor).move(from, to);
    }

    /** One synchronous path query, never a cross-tick collision cache. Neighbour
     * expansion revisits the same nodes and edge samples; world/body facts cannot
     * change within the query. A later search observes player edits afresh. */
    static final class Query {
        private static final int MAX_POINTS = 32_768;
        private final ServerLevel level;
        private final Mob actor;
        private final boolean passages;
        private final Vec3 origin;
        private final net.minecraft.world.phys.AABB body;
        private final java.util.Map<BlockPos, Vec3> floors = new java.util.HashMap<>();
        private final java.util.Map<Vec3, Boolean> clearance = new java.util.HashMap<>();
        private final java.util.Map<BlockPos, java.util.List<net.minecraft.world.phys.AABB>> obstacles = new java.util.HashMap<>();
        Query(ServerLevel level, Mob actor) { this(level, actor, false); }
        Query(ServerLevel level, Mob actor, boolean passages) {
            this.level = level; this.actor = actor; this.passages = passages;
            origin = actor.position(); body = actor.getBoundingBox();
        }
        Vec3 point(BlockPos node) {
            var cached = floors.get(node);
            if (cached != null) return cached;
            var value = FrontierV3PathClearance.point(level, actor, node);
            if (floors.size() < MAX_POINTS) floors.put(node.immutable(), value);
            return value;
        }
        /** Whether the body fits upright on this node's own floor. */
        boolean stands(BlockPos node) { var at = point(node); return sweep(at, at); }
        boolean edge(BlockPos from, BlockPos to) { return edge(from, to, false); }
        boolean edge(BlockPos from, BlockPos to, boolean departing) {
            if (!departing) return move(point(from), point(to));
            return move(origin, point(to)) || observedStart(from) && alignsAt(from) && move(point(from), point(to));
        }
        /** A level step onto the start cell's own centre; never a climb onto its furniture. */
        private boolean alignsAt(BlockPos start) {
            var centre = point(start);
            return Math.abs(centre.y - origin.y) < 1.0e-3 && move(origin, centre);
        }
        private boolean observedStart(BlockPos node) {
            return actor.onGround() && node.getX() == net.minecraft.util.Mth.floor(origin.x) && node.getZ() == net.minecraft.util.Mth.floor(origin.z)
                    && node.getY() == net.minecraft.util.Mth.floor(origin.y + .5D);
        }
        boolean path(Path path) { return FrontierV3PathClearance.path(this, path, origin); }
        boolean move(Vec3 from, Vec3 to) {
            // Stepping up needs headroom above the lower body before crossing the riser.
            // Stepping down crosses at the higher height before landing below it.
            var corner = to.y > from.y ? new Vec3(from.x, to.y, from.z) : new Vec3(to.x, from.y, to.z);
            return sweep(from, corner) && sweep(corner, to);
        }
        private boolean sweep(Vec3 from, Vec3 to) {
            int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) / SAMPLE_DISTANCE));
            if (steps > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES * 8) return false;
            for (int i = 0; i <= steps; i++) {
                var p = from.lerp(to, (double) i / steps);
                var cached = clearance.get(p);
                if (cached != null) { if (!cached) return false; continue; }
                boolean clear = clear(p);
                if (clearance.size() < MAX_POINTS) clearance.put(p, clear);
                if (!clear) return false;
            }
            return true;
        }
        private boolean clear(Vec3 p) {
            var box = body.move(p.subtract(origin)).deflate(1.0e-6);
            for (int x = net.minecraft.util.Mth.floor(box.minX); x <= net.minecraft.util.Mth.floor(box.maxX); x++)
                for (int z = net.minecraft.util.Mth.floor(box.minZ); z <= net.minecraft.util.Mth.floor(box.maxZ); z++)
                    if (!FrontierV3LoadedWorld.ready(level, new BlockPos(x, net.minecraft.util.Mth.floor(box.minY), z))) return false;
            if (!level.getBlockCollisions(actor, box).iterator().hasNext()) return true;
            if (!passages) return false;
            for (int x = net.minecraft.util.Mth.floor(box.minX) - 1; x <= net.minecraft.util.Mth.floor(box.maxX) + 1; x++)
                for (int z = net.minecraft.util.Mth.floor(box.minZ) - 1; z <= net.minecraft.util.Mth.floor(box.maxZ) + 1; z++)
                    for (int y = net.minecraft.util.Mth.floor(box.minY) - 1; y <= net.minecraft.util.Mth.floor(box.maxY) + 1; y++) {
                        var pos = new BlockPos(x, y, z);
                        if (!FrontierV3LoadedWorld.ready(level, pos)) return false;
                        var shapes = obstacles.get(pos);
                        if (shapes == null) {
                            var actual = level.getBlockState(pos);
                            var traversed = FrontierV3PassageBlocks.traversalState(actual, pos, level).orElse(actual);
                            shapes = traversed.getCollisionShape(level, pos, net.minecraft.world.phys.shapes.CollisionContext.of(actor))
                                    .toAabbs().stream().map(shape -> shape.move(pos)).toList();
                            if (obstacles.size() < MAX_POINTS) obstacles.put(pos, shapes);
                        }
                        for (var obstacle : shapes) if (obstacle.intersects(box)) return false;
                    }
            return true;
        }
    }
}
