package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Exact volatile calculation address; geometry/version are knowledge, never execution authority. */
public final class PedestrianRouteRequest {
    private final PedestrianRouteGeometry geometry;
    private final Object version;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private final PedestrianRouteExtent extent;
    private final int hash;
    private final PedestrianDemandKey demandKey;
    public static final int MAX_TARGETS = 4_096;
    private static final Comparator<SurfaceAnchor> ORDER = Comparator.comparingInt(SurfaceAnchor::x)
            .thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y);

    public PedestrianRouteRequest(PedestrianRouteGeometry geometry, Object version,
            SurfaceAnchor start, List<SurfaceAnchor> targets, PedestrianRouteExtent extent) {
        this.geometry = Objects.requireNonNull(geometry); this.version = Objects.requireNonNull(version);
        this.start = Objects.requireNonNull(start);
        this.targets = targets.size() == 1 ? List.copyOf(targets) : targets.stream().distinct().sorted(ORDER).toList();
        if (this.targets.isEmpty() || this.targets.size() > MAX_TARGETS) throw new IllegalArgumentException("invalid pedestrian target count");
        this.extent = Objects.requireNonNull(extent);
        // The admission queues revisit this immutable address many times per
        // slice. Compute its complete value hash once, including every target;
        // hash equality never replaces the full equality check below.
        int value = geometry.hashCode(); value = 31 * value + version.hashCode();
        value = 31 * value + start.hashCode(); value = 31 * value + this.targets.hashCode();
        hash = 31 * value + extent.hashCode();
        demandKey = new PedestrianDemandKey(this);
    }
    public PedestrianRouteGeometry geometry() { return geometry; }
    public Object version() { return version; }
    public SurfaceAnchor start() { return start; }
    public List<SurfaceAnchor> targets() { return targets; }
    public PedestrianRouteExtent extent() { return extent; }
    PedestrianDemandKey demandKey() { return demandKey; }
    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof PedestrianRouteRequest value && hash == value.hash
                && geometry.equals(value.geometry) && version.equals(value.version) && start.equals(value.start)
                && targets.equals(value.targets) && extent.equals(value.extent);
    }
    @Override public String toString() {
        return "PedestrianRouteRequest[geometry=" + geometry + ", version=" + version + ", start=" + start
                + ", targets=" + targets + ", extent=" + extent + "]";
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
    boolean includesTarget(SurfaceAnchor candidate) {
        return multipleTargets() ? java.util.Collections.binarySearch(targets, candidate, ORDER) >= 0 : target().equals(candidate);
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
    public boolean usesCompactTopology() { return geometry.regionalRevision().isPresent(); }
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
