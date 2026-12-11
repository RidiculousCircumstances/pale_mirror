package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.Optional;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;

/** World-scoped, worker-safe generator advice for ordering preparation only.
 * Never publishes observed geometry or grants a physical transition. */
@FunctionalInterface
public interface PedestrianGeographicSurface {
    record Column(int firstAir, boolean wet) { }
    PedestrianGeographicSurface NONE = (x, z) -> Optional.empty();
    Optional<Column> sample(int x, int z);
    /** Optional regional producer, retained by one query while shared atlas work waits. */
    default Optional<CorridorCursor> corridor(SurfaceAnchor from, List<SurfaceAnchor> targets) { return Optional.empty(); }
    interface CorridorCursor { Hint advance(); }
    record Hint(Optional<TravelCorridor> corridor, Optional<CompletableFuture<?>> pending, String stage) {
        public Hint {
            if (corridor.isPresent() && pending.isPresent()) throw new IllegalArgumentException("hint cannot be ready and pending");
        }
        public static Hint ready(TravelCorridor route) { return new Hint(Optional.of(route),Optional.empty(),"READY"); }
        public static Hint none(String reason) { return new Hint(Optional.empty(),Optional.empty(),reason); }
        public static Hint waiting(CompletableFuture<?> future,String stage) { return new Hint(Optional.empty(),Optional.of(future),stage); }
    }
}
