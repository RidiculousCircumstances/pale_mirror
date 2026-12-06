package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.Consumer;

/** One raw support per step; buried supports do not consume the walkable-level bound. */
final class PedestrianColumnScan {
    private final int x, z;
    private final List<SurfaceAnchor> raw;
    private int next, admitted;
    private boolean limited;

    PedestrianColumnScan(PedestrianRouteGeometry geometry, int x, int z) {
        this.x = x; this.z = z;
        var supplied = geometry.surfacesAt(x, z);
        limited = supplied.size() > PedestrianRegionBuild.MAX_SURFACES;
        raw = limited || supplied.size() <= 1 ? supplied : supplied.stream().sorted(Comparator.comparingInt(SurfaceAnchor::y)).toList();
        if (!limited && raw.size() > 1 && raw.stream().distinct().count() != raw.size())
            throw new IllegalArgumentException("navigation column contains duplicate levels");
    }

    boolean empty() { return raw.isEmpty(); }
    boolean finished() { return limited || next == raw.size(); }
    boolean limited() { return limited; }

    SurfaceAnchor take() {
        var surface = raw.get(next++);
        if (surface.x() != x || surface.z() != z)
            throw new IllegalArgumentException("navigation survey returned a foreign column");
        return surface;
    }
    boolean admit() {
        if (admitted == PedestrianRegionBuild.MAX_LEVELS) { limited = true; return false; }
        admitted++; return true;
    }

    /** The caller accounts one work unit and records missing clearance before filtering. */
    SurfaceAnchor step(PedestrianRouteGeometry geometry, Consumer<SurfaceAnchor> observed) {
        return step(geometry, observed, ignored -> true);
    }
    SurfaceAnchor step(PedestrianRouteGeometry geometry, Consumer<SurfaceAnchor> observed, java.util.function.Predicate<SurfaceAnchor> relevant) {
        if (finished()) return null;
        var surface = take();
        if (!relevant.test(surface)) return null;
        observed.accept(surface);
        if (!geometry.bounds().contains(surface.support()) || !geometry.clearanceKnown(surface) || geometry.blocked(surface)) return null;
        return admit() ? surface : null;
    }
}
