package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;

/** A hard horizontal search scope over an existing immutable geometry; no copied world or new planner. */
public record BoundedPedestrianGeometry(PedestrianRouteGeometry source, WorldBounds bounds) implements PedestrianRouteGeometry {
    public BoundedPedestrianGeometry { Objects.requireNonNull(source); Objects.requireNonNull(bounds); }
    @Override public Object version() { return List.of(source.version(), bounds); }
    @Override public SurfaceAnchor supportAt(int x, int z) { return bounds.contains(new BlockPosition(x, 0, z)) ? source.supportAt(x, z) : null; }
    @Override public List<SurfaceAnchor> surfacesAt(int x, int z) { return bounds.contains(new BlockPosition(x, 0, z)) ? source.surfacesAt(x, z) : List.of(); }
    @Override public boolean supportColumnKnown(int x, int z) { return source.supportColumnKnown(x, z); }
    @Override public boolean knowsSupport(SurfaceAnchor at) { return bounds.contains(at.support()) && source.knowsSupport(at); }
    @Override public boolean blocked(SurfaceAnchor at) { return !bounds.contains(at.support()) || source.blocked(at); }
    @Override public boolean supportExcluded(SurfaceAnchor at) { return !bounds.contains(at.support()) || source.supportExcluded(at); }
    @Override public boolean supportAvailable(SurfaceAnchor at) { return bounds.contains(at.support()) && source.supportAvailable(at); }
    @Override public boolean clearBody(SurfaceAnchor at) { return bounds.contains(at.support()) && source.clearBody(at); }
    @Override public boolean clearStation(SurfaceAnchor at) { return bounds.contains(at.support()) && source.clearStation(at); }
    @Override public boolean clearanceKnown(SurfaceAnchor at) { return source.clearanceKnown(at); }
    @Override public Set<BlockPosition> missingGeometry(SurfaceAnchor at) { return source.missingGeometry(at); }
    @Override public boolean blockKnown(BlockPosition position) { return source.blockKnown(position); }
    @Override public Optional<NavigationCollisionView> collisions() { return source.collisions(); }
    @Override public int traversalPenalty(SurfaceAnchor at) { return source.traversalPenalty(at); }
    @Override public int traversalCost(SurfaceAnchor from, SurfaceAnchor to) { return source.traversalCost(from, to); }
    @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
        return bounds.contains(from.support()) && bounds.contains(to.support()) && source.canTraverse(from, to);
    }
}
