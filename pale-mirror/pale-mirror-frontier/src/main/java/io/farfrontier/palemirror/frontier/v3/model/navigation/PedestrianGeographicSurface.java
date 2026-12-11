package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.Optional;

/** World-scoped, worker-safe generator advice for ordering preparation only.
 * Never publishes observed geometry or grants a physical transition. */
@FunctionalInterface
public interface PedestrianGeographicSurface {
    record Column(int firstAir, boolean wet) { }
    PedestrianGeographicSurface NONE = (x, z) -> Optional.empty();
    Optional<Column> sample(int x, int z);
}
