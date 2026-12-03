package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;

/** Calculation port. Its readiness/result does not transfer execution or award arrival. */
@FunctionalInterface
public interface PedestrianRoutePlanner {
    /** Geometry hints share the lifetime of the world planner, including its detached views. */
    default java.util.Optional<PedestrianDeparturePaths> departurePaths() { return java.util.Optional.empty(); }
    /** Detached read capability. Live queues override this with an immutable retained-result view. */
    default PedestrianRoutePlanner readView() { return this; }
    /** Opaque mutually traversable component from completed exact regional facts.
     * An absent cache entry is unknown; this call never starts calculation. */
    default java.util.Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) { return java.util.Optional.empty(); }
    /** Detached completed evidence for an unfinished caller, never a route acquisition. */
    default java.util.Optional<PedestrianCalculationMemory.Read> readFact(PedestrianRouteRequest request) {
        return peek(request)
                .filter(PedestrianCalculationMemory::capturable)
                .map(result -> PedestrianCalculationMemory.Read.conservative(request, result));
    }
    /** Retire only a calculation acquired and abandoned by its current selection scope. */
    default void discardUnobserved(PedestrianRouteRequest request) { }
    /** Conservative ownership inquiry, independent of whether a worker result is currently reusable. */
    default boolean hasCalculation(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                   PedestrianRouteExtent extent) { return true; }
    default boolean hasCalculation(PedestrianRouteRequest request) {
        return request.multipleTargets() || hasCalculation(request.geometry(), request.start(), request.target(), request.extent());
    }
    default PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
        if (request.multipleTargets()) throw new UnsupportedOperationException("planner requires target-set support");
        return query(request.geometry(), request.start(), request.target(), request.extent(), service);
    }
    default java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteRequest request) {
        return request.multipleTargets() ? java.util.Optional.empty()
                : peek(request.geometry(), request.start(), request.target(), request.extent());
    }
    PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target);
    default PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                        PedestrianRouteExtent extent, PedestrianPlanningService service) {
        java.util.Objects.requireNonNull(service);
        return query(geometry, start, target, extent);
    }
    default PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                        PedestrianRouteExtent extent) {
        return extent.limit(query(geometry, start, target));
    }
    /** Read-only retained evidence; diagnostics must never enqueue calculation. */
    default java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return java.util.Optional.empty();
    }
    default java.util.Optional<PedestrianRouteResult> peek(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                                          PedestrianRouteExtent extent) {
        return peek(geometry, start, target).map(extent::limit);
    }
}
