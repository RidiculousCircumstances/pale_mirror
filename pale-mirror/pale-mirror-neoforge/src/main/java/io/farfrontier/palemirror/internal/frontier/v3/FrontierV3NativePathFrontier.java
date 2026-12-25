package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** A bounded proven physical approach is advice, never arrival at the original goal. */
final class FrontierV3NativePathFrontier {
    private FrontierV3NativePathFrontier() { }
    record Approach(List<SurfaceAnchor> route, Optional<Path> path, String disposition) {
        Approach { route = List.copyOf(route); }
    }
    private static Approach refused(String reason) { return new Approach(List.of(), Optional.empty(), reason); }
    static Approach hint(ServerLevel level, Mob body, Path candidate, BlockPos target,
            FrontierV3NavigationScope scope, Optional<UnitNavigationProfile> profile) {
        if (candidate == null || candidate.getNodeCount() < 2) return refused("NO_PREFIX");
        // Only an exhausted local graph proves a short station blocked. Radius/visit
        // limits can cut a legitimate detour even when its target is nearby.
        if (body.blockPosition().distManhattan(target) <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES
                && candidate.getNodeCount() <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES
                && !FrontierV3NativePathSearch.boundedPartial(candidate)) return refused("SHORT_CLOSED");
        int first = candidate.getNextNodeIndex();
        if (candidate.getNodeCount() - 1 <= first) return refused("EXHAUSTED_PREFIX");
        var prefix = boundedPrefix(candidate);
        var end = prefix.getEndNode().asBlockPos();
        if (!advances(body.blockPosition(), end, target)) return refused("NO_FORWARD_PREFIX;origin=" + body.blockPosition().toShortString()
                + ";candidateEnd=" + candidate.getEndNode().asBlockPos().toShortString());
        // Only the observed prefix gets a local endpoint. This cannot turn the
        // incomplete original candidate into a complete semantic route.
        var route = new ArrayList<SurfaceAnchor>();
        for (int index = 0; index < prefix.getNodeCount(); index++) {
            var node = prefix.getNode(index); route.add(SurfaceAnchor.at(node.x, node.y - 1, node.z));
        }
        var rejection = FrontierV3PhysicalPathPolicy.reject(level, prefix, scope);
        if (rejection.isPresent()) return refused("PREFIX_POLICY:" + rejection.orElseThrow().detail());
        if (!FrontierV3PedestrianTraffic.permitsProfile(prefix, profile)) return refused("PREFIX_PROFILE");
        if (!FrontierV3PathClearance.path(level, body, prefix)) return refused("PREFIX_CLEARANCE");
        return new Approach(route, Optional.of(prefix),
                "VERIFIED;prefixEnd=" + end.toShortString());
    }
    static Path boundedPrefix(Path candidate) {
        int first = candidate.getNextNodeIndex();
        int last = Math.min(candidate.getNodeCount() - 1, first + FrontierV3PhysicalPathPolicy.MAX_PATH_NODES - 1);
        var nodes = new ArrayList<net.minecraft.world.level.pathfinder.Node>();
        for (int index = first; index <= last; index++) nodes.add(candidate.getNode(index));
        // Keep the actual computed bypass and its node order. Its last node is only
        // a local reachable endpoint; the route owner retains the semantic goal.
        return new Path(nodes, nodes.getLast().asBlockPos(), true);
    }
    static boolean advances(BlockPos origin, BlockPos end, BlockPos target) {
        // Match the native search heuristic: a diagonal hillside detour can
        // reduce Euclidean distance while increasing the coordinate sum.
        return origin.distSqr(target) > end.distSqr(target) && !origin.equals(end);
    }
}
