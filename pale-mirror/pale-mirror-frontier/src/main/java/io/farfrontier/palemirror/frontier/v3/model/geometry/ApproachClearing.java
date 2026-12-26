package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import java.util.*;

/** The fewest natural blocks to remove so that a covered place next to open ground becomes a
 * footing within reach of a target. Does not decide who works, credit anything or plan a route. */
public record ApproachClearing(SurfaceAnchor station, SurfaceAnchor opened, List<BlockPosition> blocks) {
    public ApproachClearing {
        Objects.requireNonNull(station); Objects.requireNonNull(opened); blocks = List.copyOf(blocks);
        if (blocks.isEmpty() || blocks.size() != Set.copyOf(blocks).size()) throw new IllegalArgumentException("clearing without distinct obstacles");
    }

    /** What the caller may remove and stand on. Everything else, a building or a planted hedge, stays. */
    public interface Permission {
        boolean removable(BlockPosition position, NavigationBlockState state);
        boolean footing(SurfaceAnchor support);
    }

    /** Foliage that grew by itself; placed leaves are persistent. */
    public static boolean naturalLeaves(NavigationBlockState state) {
        return state.properties().containsKey("distance") && "false".equals(state.properties().get("persistent"));
    }

    public static Optional<ApproachClearing> find(PedestrianRouteGeometry geometry, BlockPosition target,
            BlockInteractionReach reach, int limit, Permission permission) {
        var view = geometry.collisions().orElse(null);
        if (view == null) return Optional.empty();
        var order = Comparator.<ApproachClearing>comparingInt(value -> value.blocks().size())
                .thenComparingLong(value -> value.opened().support().manhattanDistance(target))
                .thenComparing(ApproachClearing::opened, POSITION).thenComparing(ApproachClearing::station, POSITION);
        ApproachClearing best = null;
        int radius = Math.ceilDiv(reach.radiusMilli() + reach.eyeAboveSupportMilli(), 1000);
        for (int x = target.x() - radius; x <= target.x() + radius; x++)
            for (int z = target.z() - radius; z <= target.z() + radius; z++) for (int y = target.y() - radius; y <= target.y() + radius; y++) {
                var opened = SurfaceAnchor.at(x, y, z);
                if (!geometry.bounds().contains(opened.support()) || !reach.contains(opened, target) || !solid(view, opened)
                        || !permission.footing(opened)) continue;
                for (var side : List.of(opened.offset(1, 0, 0), opened.offset(-1, 0, 0), opened.offset(0, 0, 1), opened.offset(0, 0, -1)))
                    for (int step = -1; step <= 1; step++) {
                        var station = side.offset(0, step, 0);
                        if (!geometry.bounds().contains(station.support()) || !solid(view, station) || !permission.footing(station)
                                || !geometry.clearanceKnown(station) || !geometry.clearStation(station)) continue;
                        var found = between(view, station, opened, limit, permission).filter(blocks -> !blocks.isEmpty()
                                && blocks.stream().allMatch(block -> reach.contains(station, block)))
                                .map(blocks -> new ApproachClearing(station, opened, blocks)).orElse(null);
                        if (found != null && (best == null || order.compare(found, best) < 0)) best = found;
                    }
            }
        return Optional.ofNullable(best);
    }

    private static final Comparator<SurfaceAnchor> POSITION =
            Comparator.comparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);

    /** The space a body passes on one step, or empty when something in it is unknown or must stay. */
    private static Optional<List<BlockPosition>> between(NavigationCollisionView view, SurfaceAnchor station, SurfaceAnchor opened,
            int limit, Permission permission) {
        var blocks = new ArrayList<BlockPosition>();
        int head = Math.max(station.y(), opened.y()) + 2;
        for (var place : List.of(opened, station)) for (int y = head; y > place.y(); y--) {
            var position = new BlockPosition(place.x(), y, place.z());
            var cell = view.cell(position).orElse(null);
            if (cell == null) return Optional.empty();
            if (cell.shape().equals(NavigationShape.EMPTY) && cell.dry()) continue;
            if (cell.observedState().filter(state -> permission.removable(position, state)).isEmpty() || blocks.size() == limit) return Optional.empty();
            blocks.add(position);
        }
        return Optional.of(blocks);
    }

    private static boolean solid(NavigationCollisionView view, SurfaceAnchor support) {
        return view.cell(support.support()).filter(cell -> cell.shape().equals(NavigationShape.FULL) && cell.supportSafe()).isPresent();
    }
}
