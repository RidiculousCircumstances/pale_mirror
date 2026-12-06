package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;

/** Per planning world. These cells suggest a departure after an activity has selected its goal.
 * No request, geometry snapshot, reservation or resident is retained. */
public final class PedestrianDeparturePaths {
    private static final int HORIZON = PedestrianRouteExtent.ACTIVITY_SEGMENT.maximumSurfaces();
    private final Cache<PedestrianRouteLeg, List<SurfaceAnchor>> paths =
            CacheBuilder.newBuilder().maximumSize(2048).build();

    void remember(PedestrianRouteRequest request, PedestrianRouteResult result) {
        var cells = result.route();
        if (cells.size() < 2 || request.extent().estimateOnly() || !cells.getFirst().equals(request.start())) return;
        if (result.status() == PedestrianRouteResult.Status.SEGMENT_READY
                && !request.extent().acceptsSegmentSurfaces(cells.size())) return;
        var target = result.destination().orElseGet(() -> request.multipleTargets() ? null : request.target());
        if (target == null || !request.includesTarget(target) || target.equals(request.start())) return;
        var leg = new PedestrianRouteLeg(request.start(), target);
        // Copy a bounded prefix rather than retaining the backing array of a whole itinerary.
        var prefix = cells.size() <= HORIZON ? cells : cells.subList(0, HORIZON);
        var retained = paths.getIfPresent(leg);
        if (!prefix.equals(retained)) paths.put(leg, List.copyOf(prefix));
    }

    Optional<List<SurfaceAnchor>> find(SurfaceAnchor origin, MovementOrder order, BiPredicate<SurfaceAnchor, List<SurfaceAnchor>> usable) {
        if (order.capability() != TraversalCapability.PEDESTRIAN
                || order.arrivedAt(origin)) return Optional.empty();
        for (var destination : order.legalStations()) {
            var cells = paths.getIfPresent(new PedestrianRouteLeg(origin, destination));
            if (cells != null && usable.test(destination, cells)) return Optional.of(cells);
        }
        return Optional.empty();
    }
}
