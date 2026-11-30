package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Exact volatile calculation address; geometry/version are knowledge, never execution authority. */
public record PedestrianRouteRequest(PedestrianRouteGeometry geometry, Object version,
                                     SurfaceAnchor start, List<SurfaceAnchor> targets, PedestrianRouteExtent extent) {
    public static final int MAX_TARGETS = 4_096;
    private static final Comparator<SurfaceAnchor> ORDER = Comparator.comparingInt(SurfaceAnchor::x)
            .thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);

    public PedestrianRouteRequest {
        Objects.requireNonNull(geometry); Objects.requireNonNull(version);
        Objects.requireNonNull(start);
        targets = targets.size() == 1 ? List.copyOf(targets) : targets.stream().distinct().sorted(ORDER).toList();
        if (targets.isEmpty() || targets.size() > MAX_TARGETS) throw new IllegalArgumentException("invalid pedestrian target count");
        Objects.requireNonNull(extent);
    }
    public PedestrianRouteRequest(PedestrianRouteGeometry geometry, Object version, SurfaceAnchor start, SurfaceAnchor target,
            PedestrianRouteExtent extent) {
        this(geometry, version, start, List.of(target), extent);
    }
    public PedestrianRouteRequest(PedestrianRouteGeometry geometry, Object version, SurfaceAnchor start, SurfaceAnchor target) {
        this(geometry, version, start, target, PedestrianRouteExtent.COMPLETE);
    }
    public static PedestrianRouteRequest of(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return new PedestrianRouteRequest(geometry, geometry.version(), start, target);
    }
    public static PedestrianRouteRequest of(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                            PedestrianRouteExtent extent) {
        return new PedestrianRouteRequest(geometry, geometry.version(), start, target, extent);
    }
    public static PedestrianRouteRequest toAny(PedestrianRouteGeometry geometry, SurfaceAnchor start, Collection<SurfaceAnchor> targets) {
        return toAny(geometry, start, targets, PedestrianRouteExtent.COMPLETE);
    }
    public static PedestrianRouteRequest toAny(PedestrianRouteGeometry geometry, SurfaceAnchor start, Collection<SurfaceAnchor> targets,
            PedestrianRouteExtent extent) {
        return new PedestrianRouteRequest(geometry, geometry.version(), start, List.copyOf(targets), extent);
    }
    public boolean multipleTargets() { return targets.size() > 1; }
    /** Call only for a request with one declared endpoint. */
    public SurfaceAnchor target() {
        if (multipleTargets()) throw new IllegalStateException("route has multiple interchangeable targets");
        return targets.getFirst();
    }
    public PedestrianRouteRequest readdress(PedestrianRouteGeometry refreshed) {
        return new PedestrianRouteRequest(refreshed, refreshed.version(), start, targets, extent);
    }
    /** This demand can attempt the bounded local search before acquiring a regional graph. */
    public boolean canProbeLocally() {
        return geometry.bounds().contains(start.support()) && targets.stream()
                .anyMatch(goal -> geometry.bounds().contains(goal.support()) && PedestrianLocalSearch.canAttempt(start, goal));
    }
    /** Only explicit immutable regional versions can share compact topology. */
    public boolean usesCompactTopology() { return extent.estimateOnly() && geometry.regionalRevision().isPresent(); }
    /** Same demand across immutable geometry refreshes, never across task/profile scopes. */
    public boolean sameDemand(PedestrianRouteRequest other) {
        if (!start.equals(other.start) || !targets.equals(other.targets) || !extent.equals(other.extent)) return false;
        if (geometry == other.geometry) return true;
        var left = geometry.regionalRevision(); var right = other.geometry.regionalRevision();
        return left.isPresent() && right.isPresent() && geometry.bounds().equals(other.geometry.bounds())
                && left.orElseThrow().scope().equals(right.orElseThrow().scope())
                && left.orElseThrow().geometryScope().equals(right.orElseThrow().geometryScope());
    }
}
