package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.Objects;

/** Length of a connected graph itinerary, never a movement or provisioning
 * permission. The selected itinerary need not be the globally shortest one. */
public record PedestrianRouteEstimate(SurfaceAnchor origin, SurfaceAnchor destination, long estimatedEdges) {
    public PedestrianRouteEstimate {
        Objects.requireNonNull(origin); Objects.requireNonNull(destination);
        if (estimatedEdges < 0 || !origin.equals(destination) && estimatedEdges == 0)
            throw new IllegalArgumentException("invalid regional distance estimate");
    }
}
