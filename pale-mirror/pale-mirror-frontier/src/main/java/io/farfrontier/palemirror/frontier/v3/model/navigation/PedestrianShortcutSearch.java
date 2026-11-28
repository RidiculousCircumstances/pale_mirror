package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** A bounded attempt to improve a known walking segment. Each survey must be
 * approached on a positively known route before another column is requested. */
public final class PedestrianShortcutSearch {
    public static final int MAX_SURVEYS = 2;
    private static final int MIN_SAVING = 8, SURVEY_COST = 8, MAX_WORK = 12_288;

    public sealed interface Outcome permits Survey, Route, Unavailable { }
    public record Survey(BlockPosition column) implements Outcome { }
    public record Route(List<SurfaceAnchor> path, Map<SurfaceAnchor, Long> savings, WorldBounds bounds, PedestrianGeometryRevision revision,
                        Set<PedestrianGeometryRevision.Region> regions) implements Outcome {
        public Route { path = List.copyOf(path); savings = Map.copyOf(savings); regions = Set.copyOf(regions); }
        public boolean current(PedestrianRouteGeometry geometry) {
            return bounds.equals(geometry.bounds()) && geometry.regionalRevision()
                    .filter(value -> value.matches(revision, regions)).isPresent();
        }
        public List<SurfaceAnchor> improvement(SurfaceAnchor actual) {
            if (savings.getOrDefault(actual, 0L) < MIN_SAVING) return List.of();
            return path.subList(path.indexOf(actual), path.size());
        }
    }
    public enum Unavailable implements Outcome { INSTANCE }

    private final PedestrianRouteGeometry geometry;
    private final List<SurfaceAnchor> retained;
    private final int surveyed;
    private PedestrianKnownRegionCoverage.ShortGap gap;
    private PedestrianLocalSearch search;
    private final List<SurfaceAnchor> approaches = new ArrayList<>();
    private int seamOffset;
    private boolean initialized;
    private Outcome finished;

    public PedestrianShortcutSearch(PedestrianRouteGeometry geometry, List<SurfaceAnchor> retained, int surveyed) {
        this.geometry = geometry;
        this.retained = List.copyOf(retained);
        this.surveyed = surveyed;
    }

    public static boolean worthChecking(SurfaceAnchor from, SurfaceAnchor to, int knownSteps, int surveysNeeded) {
        return knownSteps - lowerBound(from, to) >= MIN_SAVING + (long) surveysNeeded * SURVEY_COST;
    }
    private static long lowerBound(SurfaceAnchor from, SurfaceAnchor to) {
        return Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z());
    }

    public Optional<Outcome> advance() {
        if (finished != null) return Optional.of(finished);
        var from = retained.getFirst(); var to = retained.getLast();
        var budget = PreparationSliceBudget.bounded(512);
        if (!initialized) {
            initialized = true;
            if (geometry.regionalRevision().isEmpty() || !PedestrianPathValidation.supportsRoute(geometry, retained))
                return finish(Unavailable.INSTANCE);
            var coverage = geometry.knownRegionCoverage();
            if (coverage.isEmpty()) return finish(Unavailable.INSTANCE);
            var planned = coverage.orElseThrow().shortGap(from, to, MAX_SURVEYS - surveyed);
            if (planned.isEmpty()) return finish(Unavailable.INSTANCE);
            var spaces = planned.orElseThrow();
            if (!worthChecking(from, to, retained.size() - 1, spaces.count())) return finish(Unavailable.INSTANCE);
            gap = spaces;
            if (gap.count() == 0 && surveyed == 0) return finish(Unavailable.INSTANCE);
        }
        if (search == null) {
            if (gap.count() != 0) {
                while (seamOffset < PedestrianRegion.SIDE && budget.tryAcquire()) collectApproach(seamOffset++);
                if (seamOffset < PedestrianRegion.SIDE) return Optional.empty();
                if (approaches.isEmpty()) return finish(Unavailable.INSTANCE);
            }
            search = new PedestrianLocalSearch(geometry, from, gap.count() == 0 ? List.of(to) : approaches,
                    ignored -> { }, false, MAX_WORK);
        }
        search.advance(512, budget::tryAcquire);
        if (!search.finished()) return Optional.empty();
        var path = search.result();
        if (path == null) return finish(Unavailable.INSTANCE);
        if (gap.count() != 0) {
            if (path.size() - 1L + lowerBound(path.getLast(), to) + MIN_SAVING
                            + gap.count() * SURVEY_COST > retained.size() - 1L)
                return finish(Unavailable.INSTANCE);
            return finish(new Survey(gap.column()));
        }
        if (retained.size() - path.size() < MIN_SAVING) return finish(Unavailable.INSTANCE);
        var oldCost = suffixCosts(retained);
        var savings = new LinkedHashMap<SurfaceAnchor, Long>();
        suffixCosts(path).forEach((point, cost) -> {
            if (oldCost.containsKey(point)) savings.put(point, oldCost.get(point) - cost);
        });
        if (savings.values().stream().noneMatch(value -> value >= MIN_SAVING)) return finish(Unavailable.INSTANCE);
        var regions = java.util.stream.Stream.concat(path.stream(), retained.stream())
                .map(point -> new PedestrianGeometryRevision.Region(point.x() >> 4, point.z() >> 4))
                .collect(Collectors.toUnmodifiableSet());
        return finish(new Route(path, savings, geometry.bounds(),
                geometry.regionalRevision().orElseThrow().restrictedTo(regions), regions));
    }

    private Map<SurfaceAnchor, Long> suffixCosts(List<SurfaceAnchor> route) {
        var result = new LinkedHashMap<SurfaceAnchor, Long>();
        long cost = 0;
        result.put(route.getLast(), cost);
        for (int i = route.size() - 2; i >= 0; i--) {
            cost += geometry.traversalCost(route.get(i), route.get(i + 1));
            result.put(route.get(i), cost);
        }
        return result;
    }

    private void collectApproach(int offset) {
        var known = gap.approach();
        var column = gap.column();
        int dx = Integer.compare(column.x() >> 4, known.x()), dz = Integer.compare(column.z() >> 4, known.z());
        int x = known.x() * PedestrianRegion.SIDE + (dx > 0 ? PedestrianRegion.SIDE - 1 : dx < 0 ? 0 : offset);
        int z = known.z() * PedestrianRegion.SIDE + (dz > 0 ? PedestrianRegion.SIDE - 1 : dz < 0 ? 0 : offset);
        for (var point : geometry.surfacesAt(x, z))
            if (geometry.bounds().contains(point.support()) && geometry.clearanceKnown(point)
                    && !geometry.supportExcluded(point) && !geometry.blocked(point)) approaches.add(point);
    }

    private Optional<Outcome> finish(Outcome outcome) {
        finished = outcome;
        return Optional.of(outcome);
    }
}
