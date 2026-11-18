package io.farfrontier.palemirror.frontier.v3.model.combat;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.function.Function;

/** Probe promising directions first, then complete the finite local search. Heights always come from knowledge. */
public final class EvasionCandidateCursor {
    private final List<TerrainColumn> columns;
    private int index;
    public EvasionCandidateCursor(SurfaceAnchor origin, Optional<SurfaceAnchor> threat, int radius) {
        if (radius < 1 || radius > 32) throw new IllegalArgumentException("invalid safety search radius");
        var selected = new LinkedHashSet<TerrainColumn>();
        for (int distance : List.of(Math.max(1, radius - 2), Math.max(1, radius / 2))) {
            int diagonal = Math.max(1, (int) Math.floor(distance / Math.sqrt(2)));
            var directions = new ArrayList<>(List.of(new TerrainColumn(distance, 0), new TerrainColumn(-distance, 0),
                    new TerrainColumn(0, distance), new TerrainColumn(0, -distance), new TerrainColumn(diagonal, diagonal),
                    new TerrainColumn(-diagonal, diagonal), new TerrainColumn(diagonal, -diagonal), new TerrainColumn(-diagonal, -diagonal)));
            directions.sort(Comparator.comparingDouble(point -> threat.map(value -> (point.x() * ((double) value.x() - origin.x())
                    + point.z() * ((double) value.z() - origin.z())) / Math.hypot(point.x(), point.z())).orElse(0.0)));
            for (var direction : directions) selected.add(new TerrainColumn(origin.x() + direction.x(), origin.z() + direction.z()));
        }
        for (int x = -radius; x <= radius; x += 2) for (int z = -radius; z <= radius; z += 2)
            if (x * x + z * z <= radius * radius && (x != 0 || z != 0)) selected.add(new TerrainColumn(origin.x() + x, origin.z() + z));
        columns = List.copyOf(selected);
    }
    public boolean exhausted() { return index >= columns.size(); }
    public int visited() { return index; }
    public int total() { return columns.size(); }
    /** A missing asynchronous observation leaves this exact column at the head. */
    public List<SurfaceAnchor> next(Function<TerrainColumn, List<SurfaceAnchor>> surfaces) {
        if (exhausted()) return List.of();
        var found = List.copyOf(surfaces.apply(columns.get(index))); index++; return found;
    }
}
