package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.Set;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianTraversalPolicy;

/** Query-local living-body obstacles for native HOT pathfinding; never durable terrain. */
final class FrontierV3PedestrianTraffic {
    private static final int MAX_QUERY_RADIUS = FrontierV3PhysicalPathPolicy.MAX_PATH_NODES;
    private static final int MAX_VISITED_NODES = 4_096;
    private static final int MAX_BODIES = 256;
    private static final java.util.Map<Mob, NearObservation> NEAR = new java.util.WeakHashMap<>();
    record NearObservation(java.lang.ref.WeakReference<ServerLevel> level, long tick, Path path, int node, net.minecraft.world.phys.Vec3 position,
                           boolean blocked, boolean crossing, double pace, double followingSpacing) { }
    private FrontierV3PedestrianTraffic() { }

    record Body(java.util.UUID id, AABB bounds) { }
    /** A clear native route rejected only by live occupants, not a guessed terrain failure. */
    record Query(Path path, List<Body> blockers, List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage,
                 boolean budgetExhausted, Path advisoryPath, boolean clearanceVerified) {
        Query { blockers = List.copyOf(blockers); passage = List.copyOf(passage); }
        Query(Path path, List<Body> blockers, List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage) {
            this(path, blockers, passage, false, null, false);
        }
        Query(Path path, List<Body> blockers, List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage, boolean budgetExhausted) {
            this(path, blockers, passage, budgetExhausted, null, false);
        }
        boolean trafficBlocked(ServerLevel level, FrontierV3NavigationScope scope) {
            return !blockers.isEmpty() && !budgetExhausted && FrontierV3PhysicalPathPolicy.reject(level, path, scope)
                    .filter(refused -> refused.reason() == FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE).isPresent();
        }
    }

    /** Proven current obstruction while the retained alternative search is unfinished. */
    static final class DetourPending extends FrontierV3ClearanceProbe.Pending {
        private final Query obstruction;
        DetourPending(FrontierV3ClearanceProbe.Pending pending, Query obstruction) {
            super(pending.getMessage()); this.obstruction = obstruction;
            if (obstruction.blockers().isEmpty() || obstruction.passage().isEmpty()) throw new IllegalArgumentException("detour wait lacks actual obstruction");
        }
        Query obstruction() { return obstruction; }
    }

    static List<Body> goalOccupants(ServerLevel level, Mob actor,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> stations) {
        return stations.stream().flatMap(station -> level.getEntitiesOfClass(LivingEntity.class,
                stationBodyAt(actor, new BlockPos(station.x(), station.y() + 1, station.z())),
                other -> other != actor && other.isAlive() && !other.isSpectator()).stream())
                .map(other -> new Body(other.getUUID(), other.getBoundingBox())).distinct()
                .sorted(java.util.Comparator.comparing(Body::id)).toList();
    }

    static boolean blockedAhead(ServerLevel level, Mob actor, Path path) {
        return nearby(level, actor, path).blocked();
    }

    /** One bounded native spatial query per current body/path/node/physical turn.
     * Shared by blockage, courtesy waiting and pace; actual collision stays Minecraft-owned. */
    static NearObservation nearby(ServerLevel level, Mob actor, Path path) {
        return nearby(level, actor, path, 0);
    }
    static NearObservation nearby(ServerLevel level, Mob actor, Path path, double followingSpacing) {
        if (path == null || path.isDone()) return new NearObservation(new java.lang.ref.WeakReference<>(level), level.getGameTime(), path, -1, actor.position(), false, false, 1, followingSpacing);
        var prior = NEAR.get(actor);
        if (prior != null && prior.level().get() == level && prior.tick() == level.getGameTime() && prior.path() == path
                && prior.node() == path.getNextNodeIndex() && prior.position().equals(actor.position()) && prior.followingSpacing() == followingSpacing) return prior;
        int nearEnd = Math.min(path.getNodeCount(), path.getNextNodeIndex() + 2);
        int end = Math.min(path.getNodeCount(), path.getNextNodeIndex()
                + Math.max(2, (int) Math.ceil(followingSpacing + actor.getBbWidth())));
        AABB area = actor.getBoundingBox();
        for (int index = path.getNextNodeIndex(); index < end; index++) area = area.minmax(nativeNodeBodyAt(actor, path.getNode(index).asBlockPos()));
        var peers = level.getEntitiesOfClass(LivingEntity.class, area,
                other -> other != actor && other.isAlive() && !other.isSpectator());
        boolean blocked = false, crossing = false; double pace = 1;
        for (var peer : peers) {
            boolean intersects = false, near = false;
            for (int index = path.getNextNodeIndex(); index < end; index++) {
                if (nativeNodeBodyAt(actor, path.getNode(index).asBlockPos()).intersects(peer.getBoundingBox())) {
                    intersects = true; near |= index < nearEnd;
                }
            }
            if (!intersects) continue;
            if (following(actor, peer, path)) pace = Math.min(pace, io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianHeadway.paceFraction(
                    actor.position().distanceTo(peer.position()), actor.getBbWidth(), peer.getBbWidth(), followingSpacing));
            else if (near) {
                // Only co-flow headway looks farther; distant crossing bodies
                // must not trigger premature obstruction/courtesy handling.
                blocked = true;
                var direction = heading(actor, path);
                crossing |= FrontierV3PedestrianFollowing.crossing(direction, peer.getDeltaMovement());
            }
        }
        var result = new NearObservation(new java.lang.ref.WeakReference<>(level), level.getGameTime(), path, path.getNextNodeIndex(), actor.position(), blocked, crossing, pace, followingSpacing);
        NEAR.put(actor, result); return result;
    }

    static void forget(Mob actor) { NEAR.remove(actor); FrontierV3NativePathPreparations.forget(actor, FrontierV3NativePathPreparations.Purpose.MOVEMENT); }

    /** No new path search: only the requester's actual body and remaining accepted native path. */
    static java.util.Optional<Boolean> needsPassage(Mob requester, Path acceptedPath, AABB formerObstruction) {
        return needsPassage(requester.getBoundingBox(), requester.position(), requester.getBbWidth(),
                acceptedPath, formerObstruction);
    }

    /** A current traffic refusal still carries its validated native terrain path; no search or arrival here. */
    static boolean needsCapturedPassage(Mob requester,
            List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage, AABB formerObstruction) {
        return passageFootprint(requester, passage).intersects(formerObstruction);
    }

    /** Detached native node volumes, shared by traffic and both courtesy-selection boundaries. */
    record PassageFootprint(AABB departure, List<AABB> nodes) {
        PassageFootprint { nodes = List.copyOf(nodes); }
        boolean intersects(AABB other) { return departure.intersects(other) || nodes.stream().anyMatch(node -> node.intersects(other)); }
    }
    static PassageFootprint passageFootprint(Mob requester, List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage) {
        return passageFootprint(requester.getBoundingBox(), requester.position(), requester.getBbWidth(), passage);
    }
    static PassageFootprint passageFootprint(AABB bounds, Vec3 position, float width,
            List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage) {
        if (passage.size() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) throw new IllegalArgumentException("oversized courtesy passage");
        return new PassageFootprint(bounds, passage.stream().map(support ->
                nativeNodeBodyAt(bounds, position, width, new BlockPos(support.x(), support.y() + 1, support.z()))).toList());
    }

    static java.util.Optional<Boolean> needsPassage(AABB body, net.minecraft.world.phys.Vec3 position, float width,
                                                   Path path, AABB formerObstruction) {
        if (body.intersects(formerObstruction)) return java.util.Optional.of(true);
        if (path == null) return java.util.Optional.empty();
        if (path.getNodeCount() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) return java.util.Optional.empty();
        // The last node remains a centring destination until the exact demand is finished.
        for (int index = Math.min(path.getNextNodeIndex(), Math.max(0, path.getNodeCount() - 1)); index < path.getNodeCount(); index++)
            if (nativeNodeBodyAt(body, position, width, path.getNode(index).asBlockPos()).intersects(formerObstruction))
                return java.util.Optional.of(true);
        return java.util.Optional.of(false);
    }

    static Path createPath(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope) {
        return query(level, actor, target, scope).path();
    }

    /** Validate the owner's bounded route against current native edges, without searching.
     * Only an unpublished prototype is moved by placement. Living occupants at the
     * retained origin are not terrain, but every edge, passage and scope stays exact. */
    static Path placementPath(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> originToCandidate) {
        if (originToCandidate.isEmpty() || originToCandidate.size() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) return null;
        var route = new java.util.ArrayList<net.minecraft.world.level.pathfinder.Node>();
        for (int i = originToCandidate.size() - 1; i >= 0; i--) {
            var support = originToCandidate.get(i);
            var feet = new BlockPos(support.x(), support.y() + 1, support.z());
            if (!scope.permits(support.support()) || !FrontierV3LoadedWorld.ready(level, feet)) return null;
            route.add(new net.minecraft.world.level.pathfinder.Node(feet.getX(), feet.getY(), feet.getZ()));
        }
        if (!route.getLast().asBlockPos().equals(target)) return null;
        var clearance = new FrontierV3PathClearance.Query(level, actor, actor.getNavigation().getNodeEvaluator().canOpenDoors());
        var evaluator = evaluator(level, actor, scope, List.of(), java.util.Optional.empty(), PedestrianTraversalPolicy.ORDINARY, clearance);
        var origin = actor.blockPosition();
        evaluator.prepare(new PathNavigationRegion(level, origin.offset(-MAX_QUERY_RADIUS, -MAX_QUERY_RADIUS, -MAX_QUERY_RADIUS),
                origin.offset(MAX_QUERY_RADIUS, MAX_QUERY_RADIUS, MAX_QUERY_RADIUS)), actor);
        try {
            var from = evaluator.getStart();
            if (from == null || !from.asBlockPos().equals(route.getFirst().asBlockPos())) return null;
            var neighbours = new net.minecraft.world.level.pathfinder.Node[32];
            for (int i = 1; i < route.size(); i++) {
                var next = route.get(i).asBlockPos();
                int count = evaluator.getNeighbors(neighbours, from);
                net.minecraft.world.level.pathfinder.Node accepted = null;
                for (int n = 0; n < count; n++) if (neighbours[n].asBlockPos().equals(next)) { accepted = neighbours[n]; break; }
                if (accepted == null) return null;
                from = accepted;
            }
            var path = new Path(route, target, true);
            return FrontierV3PhysicalPathPolicy.reject(level, path, scope).isEmpty() && clearance.path(path) ? path : null;
        } finally { evaluator.done(); }
    }

    /** Terrain proof for a bounded courtesy dependency; ancestor bodies remain hard obstacles.
     * Other pedestrians are still checked by ordinary traffic before any actual movement. */
    static Path clearancePath(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile, List<AABB> ancestors) {
        actor.getNavigation().getNodeEvaluator().setCanOpenDoors(profile.operatesPassages());
        actor.getNavigation().getNodeEvaluator().setCanPassDoors(true);
        var path = FrontierV3NativePathPreparations.search(level, actor, target, scope, ancestors,
                java.util.Optional.of(profile), PedestrianTraversalPolicy.ORDINARY, FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
        FrontierV3NativePathPreparations.completed(actor, target, FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
        return occupied(actor, path, ancestors) ? null : path;
    }

    static Query query(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope) {
        return query(level, actor, target, scope, java.util.Optional.empty());
    }
    static Query query(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile) {
        return query(level, actor, target, scope, profile, PedestrianTraversalPolicy.ORDINARY);
    }
    static Query query(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal) {
        return query(level, actor, target, scope, profile, traversal, false, FrontierV3NativePathPreparations.Purpose.MOVEMENT);
    }
    /** An unfinished native graph query is retained work, never a terrain refusal. */
    static Query progressQuery(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal) {
        var result = query(level, actor, target, scope, profile, traversal, true, FrontierV3NativePathPreparations.Purpose.MOVEMENT);
        FrontierV3NativePathPreparations.completed(actor, target, FrontierV3NativePathPreparations.Purpose.MOVEMENT);
        return result;
    }
    static Query progressProbe(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal, FrontierV3NativePathPreparations.Purpose purpose) {
        if(purpose==FrontierV3NativePathPreparations.Purpose.MOVEMENT)throw new IllegalArgumentException("a feasibility probe cannot acquire movement preparation");
        var result = query(level, actor, target, scope, profile, traversal, true, purpose);
        FrontierV3NativePathPreparations.completed(actor, target, purpose);
        return result;
    }
    /** Revalidate a computed terrain trajectory, searching only if current people require a detour. */
    static Query progressPreparedQuery(ServerLevel level, Mob actor, Path prepared, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal) {
        var target = prepared.getEndNode().asBlockPos();
        boolean passages = profile.map(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile::operatesPassages).orElse(false);
        actor.getNavigation().getNodeEvaluator().setCanOpenDoors(passages);
        actor.getNavigation().getNodeEvaluator().setCanPassDoors(true);
        var clearance = new FrontierV3PathClearance.Query(level, actor, passages);
        var hardBodies = FrontierV3PedestrianCourtesy.ancestorBounds(level, actor);
        if (!hardBodies.isEmpty() && occupied(actor, prepared, hardBodies)) {
            FrontierV3NativePathPreparations.forget(actor, FrontierV3NativePathPreparations.Purpose.MOVEMENT);
            return query(level, actor, target, scope, profile, traversal, true, FrontierV3NativePathPreparations.Purpose.MOVEMENT, hardBodies);
        }
        var result = resolveTraffic(level, actor, target, scope, profile, traversal, true,
                FrontierV3NativePathPreparations.Purpose.MOVEMENT, prepared, clearance, hardBodies);
        FrontierV3NativePathPreparations.completed(actor, target, FrontierV3NativePathPreparations.Purpose.MOVEMENT);
        return result;
    }
    private static Query query(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal, boolean cooperative, FrontierV3NativePathPreparations.Purpose purpose) {
        return query(level, actor, target, scope, profile, traversal, cooperative, purpose,
                FrontierV3PedestrianCourtesy.ancestorBounds(level, actor));
    }
    /** Ancestors are hard route constraints; all other live pedestrians remain negotiable traffic. */
    static Query query(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal, boolean cooperative, FrontierV3NativePathPreparations.Purpose purpose,
            List<AABB> hardBodies) {
        boolean manualPassages = profile.map(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile::operatesPassages).orElse(false);
        actor.getNavigation().getNodeEvaluator().setCanOpenDoors(manualPassages);
        actor.getNavigation().getNodeEvaluator().setCanPassDoors(true);
        var clearance = new FrontierV3PathClearance.Query(level, actor, manualPassages);
        Path unconstrained = cooperative ? null : actor.getNavigation().createPath(target, 0);
        // A rejected unconstrained shortest path does not prove no legal scoped detour.
        // Failed terrain evidence cannot, however, be attributed to other bodies.
        Path ordinary = cooperative ? FrontierV3NativePathPreparations.search(level, actor, target, scope, hardBodies, profile, traversal, purpose)
                : FrontierV3PhysicalPathPolicy.reject(level, unconstrained, scope).isPresent() || occupied(actor, unconstrained, hardBodies) || !permitsProfile(unconstrained, profile)
                || !clearance.path(unconstrained) || penalized(unconstrained, traversal)
                ? search(level, actor, target, scope, hardBodies, profile, traversal, clearance) : unconstrained;
        if (ordinary != null && !hardBodies.isEmpty() && occupied(actor, ordinary, hardBodies)) {
            // An old unfinished obstacle sample is advice, never permission to
            // cross a newly declined child or waiting ancestor.
            FrontierV3NativePathPreparations.forget(actor, purpose);
            throw new FrontierV3ClearanceProbe.Pending("native-hard-obstacles-changed");
        }
        if (ordinary == null) return new Query(null, List.of(), List.of(), false, unconstrained, false);
        return resolveTraffic(level, actor, target, scope, profile, traversal, cooperative, purpose, ordinary, clearance, hardBodies);
    }
    private static Query resolveTraffic(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal, boolean cooperative, FrontierV3NativePathPreparations.Purpose purpose,
            Path ordinary, FrontierV3PathClearance.Query clearance, List<AABB> hardBodies) {
        if (FrontierV3PhysicalPathPolicy.reject(level, ordinary, scope).isPresent()
                || !clearance.path(ordinary))
            return new Query(ordinary, List.of(), List.of(), false,
                    ordinary, false);
        java.util.Map<java.util.UUID, Body> blockers = new java.util.LinkedHashMap<>();
        java.util.List<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> passage = new java.util.ArrayList<>();
        AABB routeArea = actor.getBoundingBox();
        for (int index = ordinary.getNextNodeIndex(); index < ordinary.getNodeCount(); index++)
            routeArea = routeArea.minmax(nativeNodeBodyAt(actor, ordinary.getNode(index).asBlockPos()));
        var routePeers = level.getEntitiesOfClass(LivingEntity.class, routeArea,
                entity -> entity != actor && entity.isAlive() && !entity.isSpectator() && !following(actor, entity, ordinary));
        for (int index = ordinary.getNextNodeIndex(); index < ordinary.getNodeCount(); index++) {
            var feet = ordinary.getNode(index).asBlockPos();
            passage.add(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(feet.getX(), feet.getY() - 1, feet.getZ()));
            for (var other : routePeers) {
                if (!nativeNodeBodyAt(actor, feet).intersects(other.getBoundingBox())) continue;
                if (blockers.size() >= MAX_BODIES && !blockers.containsKey(other.getUUID()))
                    return new Query(null, List.of(), List.of(), true);
                blockers.putIfAbsent(other.getUUID(), new Body(other.getUUID(), other.getBoundingBox()));
            }
        }
        if (blockers.isEmpty()) return new Query(ordinary, List.of(), passage, false, null, true);
        // Use the same native graph and block/step semantics, adding only ephemeral body
        // clearance. The native region uses getChunkNow: no tickets or unloaded reads.
        int radius = MAX_QUERY_RADIUS;
        BlockPos origin = actor.blockPosition();
        AABB query = new AABB(origin.getX() - radius, origin.getY() - radius, origin.getZ() - radius,
                origin.getX() + radius + 1, origin.getY() + radius + 1, origin.getZ() + radius + 1);
        List<AABB> bodies = level.getEntitiesOfClass(LivingEntity.class, query,
                other -> other != actor && other.isAlive() && !other.isSpectator() && !following(actor, other, ordinary))
                .stream().limit(MAX_BODIES + 1L).map(LivingEntity::getBoundingBox).toList();
        bodies = java.util.stream.Stream.concat(bodies.stream(), hardBodies.stream()).distinct().toList();
        if (bodies.size() > MAX_BODIES) return new Query(null, List.of(), List.of(), true);
        // The native graph excludes occupied nodes. No detour can reach an
        // occupied endpoint; report the current traffic refusal immediately so
        // the goal owner can consider its next declared station. The start node
        // retains the evaluator's explicit exception for an already present body.
        if (!target.equals(origin) && bodies.stream().anyMatch(nativeNodeBodyAt(actor, target)::intersects))
            return new Query(null, List.copyOf(blockers.values()), passage);
        Path detour;
        try { detour = cooperative ? FrontierV3NativePathPreparations.search(level, actor, target, scope, bodies, profile, traversal, purpose)
                : search(level, actor, target, scope, bodies, profile, traversal, clearance); }
        catch (FrontierV3ClearanceProbe.Pending pending) {
            throw new DetourPending(pending, new Query(null, List.copyOf(blockers.values()), passage));
        }
        if (cooperative && occupied(actor, detour, bodies)) detour = null;
        return new Query(detour, List.copyOf(blockers.values()), passage, false, null, clearance.path(detour));
    }

    private static boolean occupied(Mob actor, Path path, List<AABB> bodies) {
        if (path == null || path.getNodeCount() > FrontierV3PhysicalPathPolicy.MAX_PATH_NODES) return true;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            var feet = path.getNode(i).asBlockPos();
            if (feet.equals(actor.blockPosition())) continue;
            var body = nativeNodeBodyAt(actor, feet);
            if (bodies.stream().anyMatch(body::intersects)) return true;
        }
        return false;
    }

    private static boolean penalized(Path path, PedestrianTraversalPolicy traversal) {
        if (path == null) return false;
        for (int index = 1; index < path.getNodeCount(); index++) {
            var node = path.getNode(index);
            if (traversal.penalty(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(node.x, node.y - 1, node.z)) > 0) return true;
        }
        return false;
    }

    /** The same native step/door semantics, with hard scope applied during expansion. */
    private static Path search(ServerLevel level, Mob actor, BlockPos target, FrontierV3NavigationScope scope, List<AABB> bodies,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile, PedestrianTraversalPolicy traversal,
            FrontierV3PathClearance.Query clearance) {
        int radius = MAX_QUERY_RADIUS;
        BlockPos origin = actor.blockPosition();
        if (Math.abs((long) target.getX() - origin.getX()) > radius
                || Math.abs((long) target.getY() - origin.getY()) > radius
                || Math.abs((long) target.getZ() - origin.getZ()) > radius) return null;
        WalkNodeEvaluator evaluator = evaluator(level, actor, scope, bodies, profile, traversal, clearance);
        return new PathFinder(evaluator, MAX_VISITED_NODES).findPath(
                new PathNavigationRegion(level, origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius)),
                actor, Set.of(target), radius, 0, 1.0F);
    }
    static WalkNodeEvaluator evaluator(ServerLevel level, Mob actor, FrontierV3NavigationScope scope, List<AABB> bodies,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile,
            PedestrianTraversalPolicy traversal, FrontierV3PathClearance.Query clearance) {
        BlockPos origin = actor.blockPosition();
        WalkNodeEvaluator evaluator = new WalkNodeEvaluator() {
            private BlockPos departure;
            @Override public net.minecraft.world.level.pathfinder.Node getStart() {
                var start = super.getStart(); departure = start == null ? null : start.asBlockPos(); return start;
            }
            @Override protected boolean isDiagonalValid(net.minecraft.world.level.pathfinder.Node from,
                    net.minecraft.world.level.pathfinder.Node first, net.minecraft.world.level.pathfinder.Node second) {
                return super.isDiagonalValid(from, first, second)
                        && scope.permits(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(first.x,first.y-1,first.z))
                        && scope.permits(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(second.x,second.y-1,second.z));
            }
            @Override public int getNeighbors(net.minecraft.world.level.pathfinder.Node[] neighbours, net.minecraft.world.level.pathfinder.Node from) {
                int count = super.getNeighbors(neighbours, from), retained = 0;
                for (int index = 0; index < count; index++) {
                    var next = neighbours[index];
                    if (scope.permits(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(next.x,next.y-1,next.z))
                            && (profile.isEmpty() || profile.orElseThrow().permitsGrade(from.y, next.y))
                            && clearance.edge(from.asBlockPos(), next.asBlockPos(), from.asBlockPos().equals(departure)))
                    {
                        next.costMalus = Math.max(next.costMalus, traversal.penalty(
                                new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(next.x, next.y - 1, next.z)));
                        neighbours[retained++] = next;
                    }
                }
                return retained;
            }
            /** Minecraft reads headroom in whole blocks and refuses the place beside a bed under a sloping roof.
             * When only the cell at the head is taken, the actual body decides whether it fits there. */
            @Override public java.util.Set<PathType> getPathTypeWithinMobBB(PathfindingContext context, int x, int y, int z) {
                var types = super.getPathTypeWithinMobBB(context, x, y, z);
                if (entityWidth == 1 && entityHeight == 2 && entityDepth == 1 && types.contains(PathType.BLOCKED)
                        && getPathType(context, x, y, z) != PathType.BLOCKED && getPathType(context, x, y + 1, z) == PathType.BLOCKED
                        && clearance.stands(new BlockPos(x, y, z))) types.remove(PathType.BLOCKED);
                return types;
            }
            @Override public PathType getPathTypeOfMob(PathfindingContext context, int x, int y, int z, Mob mob) {
                BlockPos feet = new BlockPos(x, y, z);
                // Vanilla also asks this for headroom, not only standing nodes. Task
                // permission fences expanded supports above, never hypothetical heads.
                if (!FrontierV3LoadedWorld.ready(level, feet))
                    return PathType.BLOCKED;
                if (!feet.equals(origin) && bodies.stream().anyMatch(body -> body.intersects(nativeNodeBodyAt(mob, feet))))
                    return PathType.BLOCKED;
                if (profile.map(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile::operatesPassages).orElse(false)
                        && FrontierV3PassageBlocks.opened(level.getBlockState(feet)).isPresent())
                    return PathType.WALKABLE_DOOR;
                return super.getPathTypeOfMob(context, x, y, z, mob);
            }
        };
        evaluator.setCanPassDoors(actor.getNavigation().getNodeEvaluator().canPassDoors());
        evaluator.setCanOpenDoors(actor.getNavigation().getNodeEvaluator().canOpenDoors());
        evaluator.setCanFloat(actor.getNavigation().getNodeEvaluator().canFloat());
        return evaluator;
    }

    static boolean permitsProfile(Path path, java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile> profile) {
        if (path == null) return false;
        if (profile.isEmpty()) return true; // Explicit unmodeled physical query, not a resident-profile fallback.
        for (int index = 1; index < path.getNodeCount(); index++)
            if (!profile.orElseThrow().permitsGrade(path.getNode(index - 1).y, path.getNode(index).y)) return false;
        return true;
    }

    private static boolean following(Mob actor, LivingEntity other, Path path) {
        if (path == null || path.isDone()) return false;
        // Collision can give a parked pedestrian a small forward velocity. That
        // is still an obstacle, not a travelling peer whose headway we must keep.
        if (other instanceof Mob mob && !FrontierV3MinecraftGoalNavigation.travelling(mob)
                && mob.getNavigation().isDone()) return false;
        // Retained native intent survives a headway pause. Velocity alone would
        // reclassify a paused fellow traveller as a parked obstacle and discard
        // the following path. Parked bodies still have no admitted moving intent.
        var motion = other.getDeltaMovement();
        if (other instanceof Mob mob && FrontierV3MinecraftGoalNavigation.travelling(mob)) {
            var peerPath = mob.getNavigation().getPath();
            if (peerPath != null && !peerPath.isDone()) motion = heading(mob, peerPath);
        }
        return FrontierV3PedestrianFollowing.coFlow(actor.position(), heading(actor, path), other.position(), motion);
    }

    private static net.minecraft.world.phys.Vec3 heading(Mob actor, Path path) {
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            var direction = path.getEntityPosAtNode(actor, index).subtract(actor.position());
            // A newly created native path can begin exactly under this body.
            // Its zero-length first node is not a heading or a stationary intent.
            if (direction.horizontalDistanceSqr() <= actor.getBbWidth() * actor.getBbWidth() / 4) continue;
            return direction;
        }
        return net.minecraft.world.phys.Vec3.ZERO;
    }

    /** Local following preserves the native path; only a real stationary/crossing blocker replans it. */
    static double followingPace(ServerLevel level, Mob actor, Path path, double followingSpacing) {
        return nearby(level, actor, path, followingSpacing).pace();
    }

    private static AABB stationBodyAt(Mob actor, BlockPos feet) {
        return actor.getBoundingBox().move(feet.getX() + 0.5D - actor.getX(),
                feet.getY() - actor.getY(), feet.getZ() + 0.5D - actor.getZ());
    }

    /** Matches Path#getEntityPosAtNode; station centring is a separate final operation. */
    private static AABB nativeNodeBodyAt(Mob actor, BlockPos feet) {
        return nativeNodeBodyAt(actor.getBoundingBox(), actor.position(), actor.getBbWidth(), feet);
    }

    private static AABB nativeNodeBodyAt(AABB bounds, net.minecraft.world.phys.Vec3 position, float width, BlockPos feet) {
        double offset = (int) (width + 1.0F) * 0.5D;
        return bounds.move(feet.getX() + offset - position.x(), feet.getY() - position.y(), feet.getZ() + offset - position.z());
    }
}
