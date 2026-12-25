package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** Exact run-length geometry for a whole itinerary, not a movement clock or arrival receipt. */
public record PedestrianPathProof(SurfaceAnchor origin, List<Run> runs) {
    public static final int MAX_EDGES = 65_534;
    public record Run(int dx, int dy, int dz, int edges) {
        public Run {
            if (!PedestrianEdge.boundedDelta(dx, dy, dz)
                    || edges < 1 || edges > MAX_EDGES)
                throw new IllegalArgumentException("itinerary run needs bounded pedestrian edges");
        }
        boolean sameDirection(Run other) { return dx == other.dx && dy == other.dy && dz == other.dz; }
        SurfaceAnchor end(SurfaceAnchor from, int count) {
            return SurfaceAnchor.at(Math.addExact(from.x(), Math.multiplyExact(dx, count)),
                    Math.addExact(from.y(), Math.multiplyExact(dy, count)), Math.addExact(from.z(), Math.multiplyExact(dz, count)));
        }
    }
    public PedestrianPathProof {
        Objects.requireNonNull(origin); runs = List.copyOf(runs);
        int total = 0; Run previous = null; var position = origin;
        for (var run : runs) {
            total = Math.addExact(total, run.edges());
            if (total > MAX_EDGES || previous != null && previous.sameDirection(run))
                throw new IllegalArgumentException("itinerary exceeds its bound or has unmerged adjacent runs");
            position = run.end(position, run.edges()); previous = run;
        }
    }
    public static PedestrianPathProof from(List<SurfaceAnchor> route) {
        if (route instanceof Surfaces compact) return compact.proof;
        if (route.isEmpty() || route.size() > MAX_EDGES + 1)
            throw new IllegalArgumentException("itinerary needs bounded nonempty geometry");
        var runs = new ArrayList<Run>();
        int dx = 0, dy = 0, dz = 0, edges = 0;
        for (int i = 1; i < route.size(); i++) {
            var from = route.get(i - 1); var to = route.get(i);
            int x = Math.subtractExact(to.x(), from.x()), y = Math.subtractExact(to.y(), from.y()),
                    z = Math.subtractExact(to.z(), from.z());
            if (!PedestrianEdge.boundedDelta(x, y, z))
                throw new IllegalArgumentException("itinerary run needs bounded pedestrian edges");
            if (edges > 0 && (dx != x || dy != y || dz != z)) {
                runs.add(new Run(dx, dy, dz, edges)); edges = 0;
            }
            dx = x; dy = y; dz = z; edges++;
        }
        if (edges > 0) runs.add(new Run(dx, dy, dz, edges));
        return new PedestrianPathProof(route.getFirst(), runs);
    }
    public long edges() { return runs.stream().mapToLong(Run::edges).sum(); }
    public SurfaceAnchor destination() {
        var position = origin;
        for (var run : runs) position = run.end(position, run.edges());
        return position;
    }
    /** Immutable exact view; retaining it does not allocate every traversed cell. */
    public List<SurfaceAnchor> surfaces() { return new Surfaces(this); }

    /** Preserve our immutable compact view; never retain an arbitrary caller's mutable list. */
    public static List<SurfaceAnchor> immutableSurfaces(List<SurfaceAnchor> route) {
        return route instanceof Surfaces ? route : List.copyOf(route);
    }

    public static PedestrianPathProof joined(List<PedestrianPathProof> paths) {
        if (paths.isEmpty()) throw new IllegalArgumentException("joined itinerary needs an origin");
        var runs = new ArrayList<Run>(); var origin = paths.getFirst().origin(); var end = origin;
        for (var path : paths) {
            if (!end.equals(path.origin())) throw new IllegalArgumentException("itinerary connections do not meet");
            for (var run : path.runs()) {
                if (!runs.isEmpty() && runs.getLast().sameDirection(run)) {
                    var previous = runs.removeLast();
                    runs.add(new Run(run.dx(), run.dy(), run.dz(), Math.addExact(previous.edges(), run.edges())));
                } else runs.add(run);
            }
            end = path.destination();
        }
        return new PedestrianPathProof(origin, runs);
    }

    static List<SurfaceAnchor> compact(List<SurfaceAnchor> route) {
        return route instanceof Surfaces ? route : from(route).surfaces();
    }
    private static final class Surfaces extends AbstractList<SurfaceAnchor> implements RandomAccess {
        private final PedestrianPathProof proof;
        private final SurfaceAnchor[] starts;
        private final int[] offsets;
        private final SurfaceAnchor destination;
        Surfaces(PedestrianPathProof proof) {
            this.proof = proof; starts = new SurfaceAnchor[proof.runs.size()]; offsets = new int[proof.runs.size() + 1];
            var position = proof.origin;
            for (int i = 0; i < proof.runs.size(); i++) {
                starts[i] = position; var run = proof.runs.get(i);
                offsets[i + 1] = offsets[i] + run.edges(); position = run.end(position, run.edges());
            }
            destination = position;
        }
        @Override public int size() { return offsets[offsets.length - 1] + 1; }
        @Override public SurfaceAnchor get(int index) {
            Objects.checkIndex(index, size());
            if (index == size() - 1) return destination;
            int found = Arrays.binarySearch(offsets, index);
            int part = found >= 0 ? found : -found - 2;
            return proof.runs.get(part).end(starts[part], index - offsets[part]);
        }
    }
}
