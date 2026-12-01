package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;

/** One world-scoped forecast producer. Shared futures own preparation, never actors, cargo or native chunks. */
final class FrontierV3GeographicTravel implements AutoCloseable {
    private static final int MAX_IMAGE_CELLS = 16_384, MAX_FIELDS = 32;
    private final FrontierV3ResidentEnvironment environment;
    private final Build build;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ScheduledExecutionOwner owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.TERRAIN, new SubjectId("terrain:geographic-travel"));
    private CompletableFuture<Image> image;
    private record FieldKey(List<Integer> goals, Set<WorldBounds> avoided, Set<Long> excluded) {
        Map<String, Object> diagnostic() {
            return Map.of("goals", goals, "avoided", avoided.stream()
                    .sorted(Comparator.comparingInt(WorldBounds::minX).thenComparingInt(WorldBounds::minZ)
                            .thenComparingInt(WorldBounds::width).thenComparingInt(WorldBounds::depth)).limit(32).toList(),
                    "avoidedCount", avoided.size(), "excluded", excluded.stream().sorted().limit(128).toList(),
                    "excludedCount", excluded.size(), "complete", avoided.size() <= 32 && excluded.size() <= 128);
        }
    }
    /** Ownership defines access, not distance. A local estimate must not
     * investigate distant terrain just because both contacts share a home. */
    static boolean localContacts(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor from,
            Collection<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets) {
        return targets.stream().allMatch(target -> Math.hypot((double) from.x() - target.x(), (double) from.z() - target.z()) <= 96);
    }
    /** One caller-owned read phase. Retains the actual producer through field and
     * passage waits; shared discovery-cache eviction cannot restart that work.
     * Two entries cover the advisory mask and its unmasked fallback. */
    static final class Read {
        private final ScheduledExecutionOwner schedulingOwner;
        Read(ScheduledExecutionOwner schedulingOwner) { this.schedulingOwner = Objects.requireNonNull(schedulingOwner); }
        private final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<FieldKey, CompletableFuture<GeographicTravelGraph.GoalField>> fields =
                new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(2);
        private FieldKey selectedField;
        private Map<String, Object> selection = Map.of();
        Map<String, Object> selection() { return selection; }
    }
    private long fieldBuilds, fieldEvictions, retainedFieldReads, retainedAfterEviction;

    private volatile long sampledPassageColumns;
    private final Set<Long> excludedArcs = new HashSet<>();
    private final ArrayDeque<Map<String, Object>> rejectedTransitions = new ArrayDeque<>();
    private final LinkedHashMap<GeographicSurfacePassage.Footprint, CompletableFuture<Boolean>> passages = new LinkedHashMap<>(16, .75f, true);
    private final LinkedHashMap<GeographicSurfacePassage.Column, Boolean> dryColumns = new LinkedHashMap<>(256, .75f, true);
    private final LinkedHashMap<FieldKey, Field> fields = new LinkedHashMap<>(16, .75f, true);
    private static final class Field {
        final GeographicTravelGraph.GoalPreparation cursor;
        final ScheduledExecutionOwner schedulingOwner;
        CompletableFuture<GeographicTravelGraph.GoalField> future;
        Field(GeographicTravelGraph.GoalPreparation cursor, ScheduledExecutionOwner schedulingOwner) {
            this.cursor = cursor; this.schedulingOwner = schedulingOwner;
        }
    }
    record Image(String identity, WorldBounds bounds, int cellSize, int minCellX, int minCellZ, int width, int depth,
                 GeographicTravelGraph graph) {
        /** A coarse endpoint neighbourhood, not a promise that a particular physical contact is reachable. */
        List<Integer> candidates(TravelCorridor.Point point) {
            int cellX = (int) Math.floor(point.x() / cellSize) - minCellX;
            int cellZ = (int) Math.floor(point.z() / cellSize) - minCellZ;
            var found = new ArrayList<Integer>();
            for (int z = Math.max(0, cellZ - 1); z <= Math.min(depth - 1, cellZ + 1); z++)
                for (int x = Math.max(0, cellX - 1); x <= Math.min(width - 1, cellX + 1); x++)
                    if (graph.point(z * width + x).isPresent()) found.add(z * width + x);
            found.sort(Comparator.comparingDouble((Integer id) -> graph.point(id).orElseThrow().distance(point)).thenComparingInt(Integer::intValue));
            return List.copyOf(found);
        }
    }
    private final class Build {
        final WorldBounds bounds;
        final String identity;
        final FrontierV3GeneratorForecast.Definition definition;
        final int cellSize, minX, minZ, width, depth, size;
        final TravelCorridor.Point[] points;
        final double[] multiplier;
        final ArrayList<GeographicTravelGraph.Vertex> vertices = new ArrayList<>();
        final ArrayList<GeographicTravelGraph.Arc> arcs = new ArrayList<>();
        FrontierV3GeneratorForecast sampler;
        GeographicTravelGraph.Builder graph;
        int sample, source, direction;
        Build(ServerLevel level, WorldBounds bounds, String world) {
            this.bounds = bounds; definition = FrontierV3GeneratorForecast.capture(level);
            int cell = 64;
            while (cellCount(bounds, cell) > MAX_IMAGE_CELLS) cell = Math.multiplyExact(cell, 2);
            cellSize = cell; minX = Math.floorDiv(bounds.minX(), cell); minZ = Math.floorDiv(bounds.minZ(), cell);
            width = Math.floorDiv(bounds.maxXExclusive() - 1, cell) - minX + 1;
            depth = Math.floorDiv(bounds.maxZExclusive() - 1, cell) - minZ + 1; size = Math.multiplyExact(width, depth);
            identity = world + "/geographic-v2/" + cellSize;
            points = new TravelCorridor.Point[size]; multiplier = new double[size];
        }
        Optional<Image> advance() {
            if (closed.get()) throw new CancellationException("geographic world closed");
            var allowance = PreparationSliceBudget.bounded(256);
            if (sampler == null) {
                sampler = definition.open(closed::get);
                return Optional.empty();
            }
            while (sample < size && allowance.tryAcquire()) {
                int id = sample++, x = centre(id % width, minX, bounds.minX(), bounds.maxXExclusive()),
                        z = centre(id / width, minZ, bounds.minZ(), bounds.maxZExclusive());
                var forecast = sampler.surface(x, z, true);
                boolean water = forecast.wet();
                if (water) continue;
                var point = new TravelCorridor.Point(x + .5, forecast.firstAir(), z + .5);
                points[id] = point; vertices.add(new GeographicTravelGraph.Vertex(id, point));
                multiplier[id] = forecast.biome().is(BiomeTags.IS_FOREST) || forecast.biome().is(BiomeTags.IS_JUNGLE) ? 1.3 : 1;
            }
            while (sample == size && source < size && allowance.tryAcquire()) {
                int from = source, offset = direction++;
                if (direction == 8) { direction = 0; source++; }
                if (points[from] == null) continue;
                int dx = switch (offset) { case 0, 1, 7 -> 1; case 3, 4, 5 -> -1; default -> 0; };
                int dz = switch (offset) { case 1, 2, 3 -> 1; case 5, 6, 7 -> -1; default -> 0; };
                int x = from % width + dx, z = from / width + dz;
                if (x < 0 || z < 0 || x >= width || z >= depth) continue;
                int to = z * width + x;
                if (points[to] == null || dx != 0 && dz != 0
                        && (points[(from / width) * width + x] == null || points[z * width + from % width] == null)) continue;
                double rise = points[to].y() - points[from].y();
                double cost = points[from].distance(points[to]) * ((multiplier[from] + multiplier[to]) / 2)
                        + Math.max(0, rise) * 2 + Math.max(0, -rise) * .5;
                arcs.add(new GeographicTravelGraph.Arc(from, to, cost));
            }
            if (source < size) return Optional.empty();
            if (graph == null) graph = new GeographicTravelGraph.Builder(identity, vertices, arcs, true);
            graph.advance(256, allowance::tryAcquire);
            return graph.finished() ? Optional.of(new Image(identity, bounds, cellSize, minX, minZ, width, depth, graph.result())) : Optional.empty();
        }
        int centre(int index, int origin, int min, int max) {
            return (int) Math.max(min, Math.min(max - 1L, ((long) origin + index) * cellSize + cellSize / 2));
        }
    }
    FrontierV3GeographicTravel(ServerLevel level, FrontierV3ResidentEnvironment environment, WorldBounds bounds, String world) {
        this.environment = environment; build = new Build(level, bounds, world);
    }
    /** Thread-safe admission only; all generator/graph work remains on the common bounded preparation lane. */
    synchronized Optional<CompletableFuture<Image>> image() {
        requireOpen();
        if (image == null) environment.prepareOwnerSlices(owner, ScheduledExecutionUrgency.BACKGROUND, build::advance).ifPresent(value -> image = value);
        return Optional.ofNullable(image);
    }
    synchronized Optional<CompletableFuture<GeographicTravelGraph.GoalField>> goals(Image expected, Collection<Integer> goals, Set<WorldBounds> avoided, Read read) {
        requireOpen();
        if (image == null || !image.isDone() || image.join() != expected) throw new IllegalArgumentException("foreign geographic image");
        var key = new FieldKey(goals.stream().distinct().sorted().toList(), avoided, Set.copyOf(excludedArcs));
        read.selectedField = key;
        if (key.goals().isEmpty()) throw new IllegalArgumentException("geographic endpoint has no candidate cells");
        var retained = read.fields.find(key);
        if (retained.isPresent()) {
            retainedFieldReads++;
            if (fields.get(key) == null) retainedAfterEviction++;
            return retained;
        }
        var field = fields.get(key);
        if (field == null) {
            if (fields.size() == MAX_FIELDS) {
                var retired = fields.entrySet().stream().filter(entry -> entry.getValue().future == null || entry.getValue().future.isDone()).findFirst();
                if (retired.isEmpty()) return Optional.empty();
                fields.remove(retired.orElseThrow().getKey()); fieldEvictions++;
            }
            field = new Field(expected.graph().prepareGoals(key.goals(), key.avoided(), key.excluded()), read.schedulingOwner); fields.put(key, field); fieldBuilds++;
        }
        if (field.future == null) {
            var selected = field;
            environment.prepareOwnerSlices(selected.schedulingOwner, ScheduledExecutionUrgency.BACKGROUND, () -> {
                if (closed.get()) throw new CancellationException("geographic world closed");
                var allowance = PreparationSliceBudget.bounded(256);
                selected.cursor.advance(256, allowance::tryAcquire);
                return selected.cursor.finished() ? Optional.of(selected.cursor.result()) : Optional.empty();
            }).ifPresent(value -> selected.future = value);
        }
        var future = field.future;
        return future == null ? Optional.empty() : Optional.of(read.fields.get(key, () -> future));
    }
    /** Shared generator evaluation, sliced on the existing preparation lane. */
    private synchronized boolean passage(TravelCorridor.Point a, TravelCorridor.Point b, Read read) {
        if (a.equals(b)) return true;
        var key = passageKey(a,b); var pending = passages.get(key);
        if (pending == null) {
            if (passages.size() >= 1024) {
                var retired=passages.entrySet().stream().filter(e -> e.getValue().isDone()).findFirst();
                if (retired.isEmpty()) throw new Waiting(Optional.empty());
                passages.remove(retired.orElseThrow().getKey());
            }
            // The largest present ground transport footprint is below 1.5 blocks.
            // This conservative envelope is shared across current resident/pack queries.
            var cursor = new GeographicSurfacePassage(a,b,1.5);
            var accepted = environment.<Boolean>prepareOwnerSlices(read.schedulingOwner, ScheduledExecutionUrgency.ORDINARY,
                    () -> { var allowance=PreparationSliceBudget.bounded(4); return cursor.advance(this::dry, allowance::tryAcquire); });
            if (accepted.isEmpty()) throw new Waiting(Optional.empty());
            pending=accepted.orElseThrow(); passages.put(key,pending);
        }
        if (!pending.isDone()) throw new Waiting(Optional.of(pending));
        return pending.join();
    }
    private static GeographicSurfacePassage.Footprint passageKey(TravelCorridor.Point a, TravelCorridor.Point b) {
        return GeographicSurfacePassage.footprint(a,b,1.5);
    }
    private synchronized Optional<Boolean> knownPassage(TravelCorridor.Point a, TravelCorridor.Point b) {
        var value=passages.get(passageKey(a,b));
        return value!=null && value.isDone() ? Optional.of(value.join()) : Optional.empty();
    }
    private boolean dry(GeographicSurfacePassage.Column column) {
        // A generator clone has mutable noise internals. Only one bounded column
        // evaluation uses it at a time; no thread waits for a whole route/field.
        synchronized (build.sampler) {
            var known=dryColumns.get(column); if (known != null) return known;
            sampledPassageColumns++;
            boolean value=!build.sampler.surface(column.x(),column.z(),true).wet();
            if (dryColumns.size() >= 8192) dryColumns.remove(dryColumns.keySet().iterator().next());
            dryColumns.put(column,value); return value;
        }
    }
    private synchronized void excludeArc(Image atlas, TravelCorridor.Point a, TravelCorridor.Point b) {
        int ax=(int)Math.floor(a.x()/atlas.cellSize())-atlas.minCellX(), az=(int)Math.floor(a.z()/atlas.cellSize())-atlas.minCellZ();
        int bx=(int)Math.floor(b.x()/atlas.cellSize())-atlas.minCellX(), bz=(int)Math.floor(b.z()/atlas.cellSize())-atlas.minCellZ();
        long arc = GeographicTravelGraph.arcKey(az*atlas.width()+ax,bz*atlas.width()+bx);
        if (excludedArcs.add(arc)) {
            if (rejectedTransitions.size() == 16) rejectedTransitions.removeFirst();
            rejectedTransitions.addLast(Map.of("arc", arc, "from", a, "to", b, "exclusions", excludedArcs.size()));
        }
    }
    /** A caller suspends its operation on the named future; no leased thread waits for another worker. */
    static final class Waiting extends RuntimeException {
        final Optional<CompletableFuture<?>> dependency;
        Waiting(Optional<? extends CompletableFuture<?>> dependency) {
            super("geographic forecast preparation pending", null, false, false);
            this.dependency = dependency.map(value -> value);
        }
    }
    static final class Unavailable extends RuntimeException {
        final GeographicTravelGraph.Status status;
        Unavailable(GeographicTravelGraph.Status status, String reason) { super(reason, null, false, false); this.status = status; }
    }
    record Estimate(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor destination, TravelCorridor corridor) {
        long equivalentEdges() { return Math.max(0, (long) Math.ceil(corridor.totalCost())); }
    }
    String policyIdentity() { return build.identity; }
    /** Called from an existing preparation worker. Only coarse forecast work is shared here. */
    Estimate estimate(TravelCorridor.Point from, List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, Read read) {
        return estimate(from,targets,false,read);
    }
    record NextLeg(TravelCorridor corridor) { }
    NextLeg nextLeg(TravelCorridor.Point from, List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, Read read) {
        return new NextLeg(estimate(from,targets,true,read).corridor());
    }
    private Estimate estimate(TravelCorridor.Point from, List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, boolean movement, Read read) {
        var avoided = environment.geometry().navigationGeometry().passages().stream().map(PassageRefinementArea::area).collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!avoided.isEmpty()) {
            try { return estimate(from, targets, avoided, movement, read); }
            catch (Unavailable unavailable) { if (unavailable.status != GeographicTravelGraph.Status.NO_FORECAST_ROUTE) throw unavailable; }
        }
        // A coarse mask is advisory. Its exhaustion leaves the original corridor for bounded local refinement.
        return estimate(from, targets, Set.of(), movement, read);
    }
    private Estimate estimate(TravelCorridor.Point from, List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, Set<WorldBounds> avoided, boolean movement, Read read) {
        var imageFuture = image();
        if (imageFuture.isEmpty() || !imageFuture.orElseThrow().isDone()) throw new Waiting(imageFuture);
        var atlas = imageFuture.orElseThrow().join();
        var targetByCell = endpointConnectors(atlas, targets, movement);
        var targetCells = List.copyOf(targetByCell.keySet());
        var fieldFuture = goals(atlas, targetCells, avoided, read);
        if (fieldFuture.isEmpty() || !fieldFuture.orElseThrow().isDone()) throw new Waiting(fieldFuture);
        var field = fieldFuture.orElseThrow().join();
        Estimate best = null; double bestCost=Double.POSITIVE_INFINITY;
        for (int start : atlas.candidates(from)) {
            var centre = atlas.graph().point(start).orElseThrow();
            if (avoided.stream().anyMatch(area -> !area.contains(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition((int)Math.floor(from.x()), 0, (int)Math.floor(from.z())))
                    && PassageRefinementArea.intersects(area, from, centre))) continue;
            var found = field.from(start);
            if (found.status() != GeographicTravelGraph.Status.READY) continue;
            var route = found.corridor().orElseThrow(); var last = route.points().getLast();
            if (movement && !passage(from, centre, read)) continue;
            int goalX=(int)Math.floor(last.x()/atlas.cellSize())-atlas.minCellX(), goalZ=(int)Math.floor(last.z()/atlas.cellSize())-atlas.minCellZ();
            var target = targetByCell.get(goalZ*atlas.width()+goalX);
            if (target == null) throw new IllegalStateException("prepared geographic goal lost its validated endpoint connector");
            var points = new ArrayList<TravelCorridor.Point>(); var costs = new ArrayList<Double>(); points.add(from);
            for (int index = 0; index < route.points().size(); index++) {
                var next = route.points().get(index);
                if (points.getLast().equals(next) || index==0
                        && Math.hypot(from.x()-next.x(),from.z()-next.z())<1e-7) continue;
                costs.add(index == 0 ? points.getLast().distance(next) : route.costs().get(index - 1)); points.add(next);
            }
            var end = point(target);
            if (!points.getLast().equals(end)) { costs.add(points.getLast().distance(end)); points.add(end); }
            var full = new TravelCorridor(atlas.identity(), points, costs);
            var accepted = full;
            if (movement && points.size()>1) {
                if (!passage(points.get(0),points.get(1),read)) {
                    if (Math.hypot(from.x()-centre.x(),from.z()-centre.z())<1e-7) {
                        if (route.points().size()>1) excludeArc(atlas,route.points().get(0),route.points().get(1));
                        // Do not retry against a field that still contains the
                        // rejected arc (or a goal whose connector just failed).
                        throw reconsider(atlas, targets, avoided, read);
                    }
                    continue;
                }
                accepted=full.prefix(costs.getFirst());
                // Only one lookahead transition. It shares the same producer
                // and memo, but cannot block the current validated departure.
                int lookahead = Math.hypot(from.x()-centre.x(),from.z()-centre.z())<1e-7 ? 1 : 0;
                boolean rejected = false;
                if (lookahead+1<route.points().size()) try {
                    var a=route.points().get(lookahead); var b=route.points().get(lookahead+1);
                    if (!passage(a,b,read)) { excludeArc(atlas,a,b); rejected = true; }
                } catch (Waiting pending) { /* addressed producer continues */ }
                else if (route.points().size()==1 && Math.hypot(from.x()-centre.x(),from.z()-centre.z())>=1e-7)
                    try { rejected = !passage(centre,point(target),read); }
                    catch (Waiting pending) { /* final connector is only lookahead */ }
                // Pending lookahead must not gate a valid departure. A known
                // refusal is different: this field no longer describes a route.
                if (rejected) throw reconsider(atlas, targets, avoided, read);
            }
            var estimate = new Estimate(target, accepted);
            if (movement) {
                read.selection = Map.of("origin", from, "startCell", start, "start", centre,
                        "next", accepted.points().getLast(), "destination", target,
                        "field", read.selectedField.diagnostic(), "requestedBy", read.schedulingOwner);
                return estimate;
            }
            if (best == null || full.totalCost() < bestCost) { best = estimate; bestCost=full.totalCost(); }
        }
        if (best == null) throw new Unavailable(GeographicTravelGraph.Status.NO_FORECAST_ROUTE, "geographic endpoint components are disconnected");
        return best;
    }
    private Map<Integer, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> endpointConnectors(Image atlas,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, boolean movement) {
        var targetByCell = new LinkedHashMap<Integer, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor>();
        for (var target : targets) for (int cell : atlas.candidates(point(target))) {
            var centre = atlas.graph().point(cell).orElseThrow();
            // A far endpoint remains advisory. Only an already completed
            // refusal removes this connector; preparing the tail cannot gate departure.
            if (movement && knownPassage(centre,point(target)).filter(value -> !value).isPresent()) continue;
            var previous = targetByCell.get(cell);
            if (previous == null || centre.distance(point(target)) < centre.distance(point(previous))) targetByCell.put(cell,target);
        }
        if (targetByCell.isEmpty()) throw new Unavailable(movement ? GeographicTravelGraph.Status.NO_FORECAST_ROUTE : GeographicTravelGraph.Status.MISSING_GEOGRAPHY,
                "forecast has no usable endpoint connector");
        return targetByCell;
    }
    private Waiting reconsider(Image atlas,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets,
            Set<WorldBounds> avoided, Read read) {
        // Rebuild from all alternatives: the failed nearest connector must not
        // hide another legal contact that shares its coarse goal cell.
        return new Waiting(goals(atlas, endpointConnectors(atlas, targets, true).keySet(), avoided, read));
    }
    static TravelCorridor.Point point(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor surface) {
        return new TravelCorridor.Point(surface.x() + .5, surface.y() + 1, surface.z() + .5);
    }
    synchronized Map<String, Object> diagnostic() {
        var facts = new LinkedHashMap<String, Object>(Map.of("status", image == null ? "NOT_REQUESTED" : !image.isDone() ? "PREPARING" : image.isCompletedExceptionally() ? "FAILED" : "READY",
                "cells", build.size, "cellSize", build.cellSize, "sampled", build.sample, "fields", fields.size(), "fieldReads", Map.of("builds", fieldBuilds, "evictions", fieldEvictions, "retained", retainedFieldReads, "retainedAfterEviction", retainedAfterEviction), "passages", passages.size(), "excludedWetArcs", excludedArcs.size(), "sampledPassageColumns", sampledPassageColumns));
        facts.put("recentRejectedTransitions", List.copyOf(rejectedTransitions));
        return Map.copyOf(facts);
    }
    private void requireOpen() { if (closed.get()) throw new CancellationException("geographic world closed"); }
    private static long cellCount(WorldBounds bounds, int cell) {
        return ((long) Math.floorDiv(bounds.maxXExclusive() - 1, cell) - Math.floorDiv(bounds.minX(), cell) + 1)
                * ((long) Math.floorDiv(bounds.maxZExclusive() - 1, cell) - Math.floorDiv(bounds.minZ(), cell) + 1);
    }
    @Override public synchronized void close() {
        closed.set(true); if (image != null) image.cancel(false);
        fields.values().forEach(field -> { if (field.future != null) field.future.cancel(false); }); fields.clear(); passages.values().forEach(value -> value.cancel(false)); passages.clear();
    }
}
