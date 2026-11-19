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
    record Approach(List<SurfaceAnchor> route, String disposition) { }
    private static Approach refused(String reason) { return new Approach(List.of(), reason); }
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
        int last = frontierEnd(candidate, body.blockPosition(), target);
        if (last < 0) return refused("NO_FORWARD_PREFIX;origin=" + body.blockPosition().toShortString()
                + ";candidateEnd=" + candidate.getEndNode().asBlockPos().toShortString());
        var nodes = new ArrayList<net.minecraft.world.level.pathfinder.Node>();
        for (int index = first; index <= last; index++) nodes.add(candidate.getNode(index));
        var end = nodes.getLast().asBlockPos();
        // Only the observed prefix gets a local endpoint. This cannot turn the
        // incomplete original candidate into a complete semantic route.
        var prefix = new Path(nodes, end, true);
        var rejection = FrontierV3PhysicalPathPolicy.reject(level, prefix, scope);
        if (rejection.isPresent()) return refused("PREFIX_POLICY:" + rejection.orElseThrow().detail());
        if (!FrontierV3PedestrianTraffic.permitsProfile(prefix, profile)) return refused("PREFIX_PROFILE");
        if (!FrontierV3PathClearance.path(level, body, prefix)) return refused("PREFIX_CLEARANCE");
        return new Approach(nodes.stream().map(node -> SurfaceAnchor.at(node.x, node.y - 1, node.z)).toList(),
                "VERIFIED;prefixEnd=" + end.toShortString());
    }
    static int frontierEnd(Path candidate, BlockPos origin, BlockPos target) {
        int first = candidate.getNextNodeIndex();
        int last = Math.min(candidate.getNodeCount() - 1, first + FrontierV3RouteNavigation.MAX_LEG_SUPPORTS);
        int bound = Math.min(candidate.getNodeCount() - 1, first + FrontierV3PhysicalPathPolicy.MAX_PATH_NODES - 1);
        // A hillside bypass can initially lead away. Retain it through a closer endpoint
        // rather than repeatedly discard its first twelve steps. The complete prefix
        // still fits the existing native bound and receives every ordinary proof below.
        for (int index = last; index > first && index <= bound; index++)
            if (advances(origin, candidate.getNode(index).asBlockPos(), target)) return index;
        return -1;
    }
    static boolean advances(BlockPos origin, BlockPos end, BlockPos target) {
        // Match the native search heuristic: a diagonal hillside detour can
        // reduce Euclidean distance while increasing the coordinate sum.
        return origin.distSqr(target) > end.distSqr(target) && !origin.equals(end);
    }
}
