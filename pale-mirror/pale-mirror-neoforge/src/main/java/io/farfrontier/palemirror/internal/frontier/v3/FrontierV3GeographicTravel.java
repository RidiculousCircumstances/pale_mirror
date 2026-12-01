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
        private final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<List<GeographicSurfacePassage.Footprint>, CompletableFuture<Optional<Transition>>> riverScreens =
                new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(2);
        // Evidence for this query's rejected endpoint alternatives must outlive
        // eviction/admission failure in the shared discovery cache.
        private final Set<GeographicSurfacePassage.Footprint> refusedConnectors = new HashSet<>();
        private Map<String, Object> selection = Map.of();
        Map<String, Object> selection() { return selection; }
    }
    private long fieldBuilds, fieldEvictions, retainedFieldReads, retainedAfterEviction;

    private volatile long sampledPassageColumns;
    private volatile long screenedBiomeColumns;
    private final java.util.concurrent.atomic.AtomicLong riverScreenCpuNanos = new java.util.concurrent.atomic.AtomicLong(),
            riverScreenBuilds = new java.util.concurrent.atomic.AtomicLong();
    private final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<GeographicSurfacePassage.Footprint, Boolean> screenedEdges =
            new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(2048);
    private final Map<GeographicSurfacePassage.Column, Boolean> waterBiomes = new LinkedHashMap<>();
    private record Transition(TravelCorridor.Point from, TravelCorridor.Point to) { }
    private final Set<Long> excludedArcs = new HashSet<>();
    private long riverRejectedArcs;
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
    /** Only the chosen coarse corridor is screened, not every atlas edge.
     * Its biome hints can trigger an exact negative column observation; a
     * positive screen never substitutes for the actual departure footprint. */
    private Optional<Transition> riverScreen(TravelCorridor corridor, Read read) {
        var points = corridor.points(); var keys = new ArrayList<GeographicSurfacePassage.Footprint>();
        for (int i = 1; i < points.size(); i++) keys.add(passageKey(points.get(i - 1), points.get(i)));
        var key = List.copyOf(keys);
        boolean missing = false;
        for (int i = 0; i < keys.size(); i++) {
            if (knownPassage(points.get(i), points.get(i + 1)).filter(value -> !value).isPresent())
                return Optional.of(new Transition(points.get(i), points.get(i + 1)));
            missing |= screenedEdges.find(keys.get(i)).isEmpty();
        }
        if (!missing) return Optional.empty();
        var retained = read.riverScreens.find(key);
        if (retained.isEmpty()) {
            var cursor = new RiverPreparation(List.copyOf(points), key);
            var admitted = environment.<Optional<Transition>>prepareOwnerSlices(read.schedulingOwner, ScheduledExecutionUrgency.ORDINARY, cursor::advance);
            if (admitted.isEmpty()) throw new Waiting(Optional.empty());
            riverScreenBuilds.incrementAndGet();
            var future = admitted.orElseThrow();
            retained = Optional.of(read.riverScreens.get(key, () -> future));
        }
        if (!retained.orElseThrow().isDone()) throw new Waiting(retained);
        return retained.orElseThrow().join();
    }
    private final class RiverPreparation {
        private final List<TravelCorridor.Point> points;
        private final List<GeographicSurfacePassage.Footprint> edges;
        private int next;
        private GeographicRiverScreen cursor;
        RiverPreparation(List<TravelCorridor.Point> points, List<GeographicSurfacePassage.Footprint> edges) {
            this.points = points; this.edges = edges;
        }
        Optional<Optional<Transition>> advance() {
            long began = FrontierV3CpuTime.read();
            try {
                requireOpen(); var budget = PreparationSliceBudget.bounded(32);
                while (next < edges.size()) {
                    var a = points.get(next); var b = points.get(next + 1);
                    if (knownPassage(a, b).filter(value -> !value).isPresent()) return Optional.of(Optional.of(new Transition(a, b)));
                    if (screenedEdges.find(edges.get(next)).isEmpty()) {
                        if (cursor == null) cursor = new GeographicRiverScreen(a, b);
                        var result = cursor.advance(FrontierV3GeographicTravel.this::riverOrOcean,
                                FrontierV3GeographicTravel.this::dry, budget::tryAcquire);
                        if (result.isEmpty()) return Optional.empty();
                        if (!result.orElseThrow()) {
                            synchronized (FrontierV3GeographicTravel.this) {
                                // A wet centreline column also disproves the
                                // wider footprint, even if another reader is
                                // already preparing its full positive result.
                                var existing = passages.get(edges.get(next));
                                if (existing != null) existing.complete(false);
                                else {
                                    if (passages.size() >= 1024) {
                                        var retired = passages.entrySet().stream().filter(entry -> entry.getValue().isDone()).findFirst();
                                        retired.ifPresent(entry -> passages.remove(entry.getKey()));
                                    }
                                    if (passages.size() < 1024) passages.put(edges.get(next), CompletableFuture.completedFuture(false));
                                }
                            }
                            return Optional.of(Optional.of(new Transition(a, b)));
                        }
                        screenedEdges.get(edges.get(next), () -> true);
                    } else if (!budget.tryAcquire()) return Optional.empty();
                    next++; cursor = null;
                }
                return next == edges.size() ? Optional.of(Optional.empty()) : Optional.empty();
            } finally { riverScreenCpuNanos.addAndGet(Math.max(0, FrontierV3CpuTime.read() - began)); }
        }
    }
    private boolean riverOrOcean(GeographicSurfacePassage.Column column) {
        synchronized (build.sampler) {
            var key = new GeographicSurfacePassage.Column(Math.floorDiv(column.x(), 4), Math.floorDiv(column.z(), 4));
            var known = waterBiomes.get(key); if (known != null) return known;
            screenedBiomeColumns++;
            boolean value = build.sampler.riverOrOcean(column.x(), column.z());
            if (waterBiomes.size() >= 8192) waterBiomes.remove(waterBiomes.keySet().iterator().next());
            waterBiomes.put(key, value); return value;
        }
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
    private synchronized void excludeArc(Image atlas, TravelCorridor.Point a, TravelCorridor.Point b, String source) {
        int ax=(int)Math.floor(a.x()/atlas.cellSize())-atlas.minCellX(), az=(int)Math.floor(a.z()/atlas.cellSize())-atlas.minCellZ();
        int bx=(int)Math.floor(b.x()/atlas.cellSize())-atlas.minCellX(), bz=(int)Math.floor(b.z()/atlas.cellSize())-atlas.minCellZ();
        long arc = GeographicTravelGraph.arcKey(az*atlas.width()+ax,bz*atlas.width()+bx);
        if (excludedArcs.add(arc)) {
            if (source.equals("RIVER_SCREEN")) riverRejectedArcs++;
            if (rejectedTransitions.size() == 16) rejectedTransitions.removeFirst();
            rejectedTransitions.addLast(Map.of("arc", arc, "from", a, "to", b, "exclusions", excludedArcs.size(), "source", source));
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
        final List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> attachments;
        Unavailable(GeographicTravelGraph.Status status, String reason) { this(status, reason, List.of()); }
        Unavailable(GeographicTravelGraph.Status status, String reason, List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> attachments) {
            super(reason, null, false, false); this.status = status; this.attachments = List.copyOf(attachments);
        }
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
        var targetByCell = endpointConnectors(atlas, targets, movement, read);
        var targetCells = List.copyOf(targetByCell.keySet());
        var fieldFuture = goals(atlas, targetCells, avoided, read);
        if (fieldFuture.isEmpty() || !fieldFuture.orElseThrow().isDone()) throw new Waiting(fieldFuture);
        var field = fieldFuture.orElseThrow().join();
        Estimate best = null; double bestCost=Double.POSITIVE_INFINITY;
        var starts = atlas.candidates(from);
        var reachable = starts.stream().filter(start -> field.from(start).status() == GeographicTravelGraph.Status.READY).toList();
        for (int start : starts) {
            var centre = atlas.graph().point(start).orElseThrow();
            if (!sameHorizontal(from, centre) && read.refusedConnectors.contains(passageKey(from, centre))) continue;
            if (avoided.stream().anyMatch(area -> !area.contains(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition((int)Math.floor(from.x()), 0, (int)Math.floor(from.z())))
                    && PassageRefinementArea.intersects(area, from, centre))) continue;
            var found = field.from(start);
            if (found.status() != GeographicTravelGraph.Status.READY) continue;
            var route = found.corridor().orElseThrow(); var last = route.points().getLast();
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
            var refusal = riverScreen(full, read);
            if (refusal.isPresent()) {
                var failed = refusal.orElseThrow();
                if (!sameHorizontal(failed.from(), failed.to()) && cellCentre(atlas, failed.from()) && cellCentre(atlas, failed.to())) {
                    excludeArc(atlas, failed.from(), failed.to(), "RIVER_SCREEN");
                    throw reconsider(atlas, targets, avoided, read);
                }
                read.refusedConnectors.add(passageKey(failed.from(), failed.to()));
                if (!sameHorizontal(from, centre) && sameHorizontal(failed.from(), from)) continue;
                throw reconsider(atlas, targets, avoided, read); // Refresh the failed final connector.
            }
            if (movement && !passage(from, centre, read)) continue;
            var accepted = full;
            if (movement && points.size()>1) {
                if (!passage(points.get(0),points.get(1),read)) {
                    if (Math.hypot(from.x()-centre.x(),from.z()-centre.z())<1e-7) {
                        if (route.points().size()>1) excludeArc(atlas,route.points().get(0),route.points().get(1), "FOOTPRINT");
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
                    if (!passage(a,b,read)) { excludeArc(atlas,a,b, "FOOTPRINT"); rejected = true; }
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
        if (best == null) {
            var attachments = reachable.stream().map(start -> atlas.graph().point(start).orElseThrow())
                    .filter(at -> Math.hypot(from.x() - at.x(), from.z() - at.z()) > 1e-7
                            && Math.hypot(from.x() - at.x(), from.z() - at.z()) <= 96)
                    .map(at -> io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at((int) Math.floor(at.x()),
                            (int) Math.floor(at.y()) - 1, (int) Math.floor(at.z()))).toList();
            long refused = starts.stream().map(start -> atlas.graph().point(start).orElseThrow())
                    .filter(at -> read.refusedConnectors.contains(passageKey(from, at)) || knownPassage(from, at).filter(value -> !value).isPresent()).count();
            throw new Unavailable(GeographicTravelGraph.Status.NO_FORECAST_ROUTE,
                    "FORECAST_EXHAUSTED startCandidates=" + starts.size() + " fieldReachable=" + reachable.size()
                        + " baseConnectedStarts=" + starts.stream().filter(start -> targetCells.stream().anyMatch(goal -> atlas.graph().sameCoarseComponent(start, goal))).count()
                        + " refusedStartConnectors=" + refused + " goalCells=" + targetCells.size(), attachments);
        }
        return best;
    }
    private Map<Integer, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> endpointConnectors(Image atlas,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, boolean movement, Read read) {
        var targetByCell = new LinkedHashMap<Integer, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor>();
        for (var target : targets) for (int cell : atlas.candidates(point(target))) {
            var centre = atlas.graph().point(cell).orElseThrow();
            // Only a completed negative removes this endpoint here.
            // The macro screen is advisory; exact footprint prefetch remains local.
            if (read.refusedConnectors.contains(passageKey(centre, point(target)))
                    || knownPassage(centre,point(target)).filter(value -> !value).isPresent()) continue;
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
        return new Waiting(goals(atlas, endpointConnectors(atlas, targets, true, read).keySet(), avoided, read));
    }
    private static boolean sameHorizontal(TravelCorridor.Point a, TravelCorridor.Point b) {
        return Math.hypot(a.x() - b.x(), a.z() - b.z()) < 1e-7;
    }
    private static boolean cellCentre(Image atlas, TravelCorridor.Point point) {
        int x = (int) Math.floor(point.x() / atlas.cellSize()) - atlas.minCellX();
        int z = (int) Math.floor(point.z() / atlas.cellSize()) - atlas.minCellZ();
        if (x < 0 || z < 0 || x >= atlas.width() || z >= atlas.depth()) return false;
        return atlas.graph().point(z * atlas.width() + x)
                .filter(centre -> Math.hypot(centre.x() - point.x(), centre.z() - point.z()) < 1e-7).isPresent();
    }
    static TravelCorridor.Point point(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor surface) {
        return new TravelCorridor.Point(surface.x() + .5, surface.y() + 1, surface.z() + .5);
    }
    synchronized Map<String, Object> diagnostic() {
        var facts = new LinkedHashMap<String, Object>(Map.of("status", image == null ? "NOT_REQUESTED" : !image.isDone() ? "PREPARING" : image.isCompletedExceptionally() ? "FAILED" : "READY",
                "cells", build.size, "cellSize", build.cellSize, "sampled", build.sample, "fields", fields.size(), "fieldReads", Map.of("builds", fieldBuilds, "evictions", fieldEvictions, "retained", retainedFieldReads, "retainedAfterEviction", retainedAfterEviction), "passages", passages.size(), "excludedWetArcs", excludedArcs.size(), "sampledPassageColumns", sampledPassageColumns));
        facts.put("recentRejectedTransitions", List.copyOf(rejectedTransitions));
        facts.put("riverScreen", Map.of("builds", riverScreenBuilds.get(), "biomeColumns", screenedBiomeColumns,
                "cpuNanos", riverScreenCpuNanos.get(), "rejectedArcs", riverRejectedArcs));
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
