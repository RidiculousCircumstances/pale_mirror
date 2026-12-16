package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeographicSurface;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeographicSurface.Hint;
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
    record FieldKey(List<Integer> goals, Set<WorldBounds> avoided, Set<Long> excluded) {
        Map<String, Object> diagnostic() {
            return Map.of("goals", goals, "avoided", avoided.stream()
                    .sorted(Comparator.comparingInt(WorldBounds::minX).thenComparingInt(WorldBounds::minZ)
                            .thenComparingInt(WorldBounds::width).thenComparingInt(WorldBounds::depth)).limit(32).toList(),
                    "avoidedCount", avoided.size(), "excluded", excluded.stream().sorted().limit(128).toList(),
                    "excludedCount", excluded.size(), "complete", avoided.size() <= 32 && excluded.size() <= 128);
        }
    }
    private record FieldBase(List<Integer> goals, Set<WorldBounds> avoided) { }
    static final class FieldRead {
        FieldKey key;
        CompletableFuture<GeographicTravelGraph.GoalField> future;
        FieldRead(FieldKey key) { this.key = key; }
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
        private final ScheduledExecutionUrgency urgency;
        Read(ScheduledExecutionOwner schedulingOwner) { this(schedulingOwner, ScheduledExecutionUrgency.ORDINARY); }
        Read(ScheduledExecutionOwner schedulingOwner, ScheduledExecutionUrgency urgency) {
            this.schedulingOwner = Objects.requireNonNull(schedulingOwner); this.urgency = Objects.requireNonNull(urgency);
        }
        private final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<FieldBase, FieldRead> fields =
                new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(2);
        FieldRead field(FieldKey requested, boolean refresh) {
            var retained = fields.get(new FieldBase(requested.goals(), requested.avoided()), () -> new FieldRead(requested));
            // Edge removals cannot improve a route. Finish an existing producer,
            // then validate its selected path instead of restarting on unrelated discoveries.
            if (refresh && !retained.key.equals(requested)) {
                retained.key = requested;
                retained.future = null;
            }
            return retained;
        }
        private FieldKey selectedField;
        // Evidence for this query's rejected endpoint alternatives must outlive
        // eviction/admission failure in the shared discovery cache.
        private final Set<GeographicSurfacePassage.Footprint> refusedConnectors = new HashSet<>();
        private Map<String, Object> selection = Map.of();
        Map<String, Object> selection() { return selection; }
        private volatile String stage = "NOT_STARTED";
        private volatile PassagePreparation currentPassage;
        Map<String, Object> diagnostic() {
            var passage = currentPassage;
            var facts = new LinkedHashMap<String, Object>();
            facts.put("stage", stage);
            if (passage != null) facts.put("passage", passage.diagnostic());
            if (!selection.isEmpty()) facts.put("selection", selection);
            if (selectedField != null) facts.put("currentField", selectedField.diagnostic());
            facts.put("refusedConnectors", refusedConnectors.stream().sorted(Comparator.comparingDouble(GeographicSurfacePassage.Footprint::fromX)
                    .thenComparingDouble(GeographicSurfacePassage.Footprint::fromZ).thenComparingDouble(GeographicSurfacePassage.Footprint::toX)
                    .thenComparingDouble(GeographicSurfacePassage.Footprint::toZ)).limit(16).toList());
            facts.put("refusedConnectorCount", refusedConnectors.size());
            return facts;
        }
    }
    private long retainedFieldReads, retainedAfterEviction;

    private volatile long sampledPassageColumns, publishedPassageColumns;
    private final ThreadLocal<FrontierV3NoiseColumnSampler> passageSamplers;
    private final java.util.concurrent.atomic.AtomicLong detoursStarted=new java.util.concurrent.atomic.AtomicLong(),
            detoursReady=new java.util.concurrent.atomic.AtomicLong(),detoursExhausted=new java.util.concurrent.atomic.AtomicLong();
    // Only atlas centre-to-centre transitions selected by a funded journey enter
    // this set. Refinement policy survives eviction of the detailed corridor.
    private final Set<GeographicSurfacePassage.Footprint> fundedCrossings = new HashSet<>();
    private final Set<Long> excludedArcs = new HashSet<>();
    private final ArrayDeque<Map<String, Object>> rejectedTransitions = new ArrayDeque<>();
    private record Passage(PassagePreparation cursor, CompletableFuture<Optional<TravelCorridor>> future) { }
    private final LinkedHashMap<GeographicSurfacePassage.Footprint, Passage> passages = new LinkedHashMap<>(16, .75f, true);
    private final LinkedHashMap<GeographicSurfacePassage.Column, FrontierV3NoiseColumnSampler.Surface> dryColumns = new LinkedHashMap<>(256, .75f, true);
    private final FieldCache fields = new FieldCache(MAX_FIELDS);
    static final class Field {
        final FieldKey key;
        final GeographicTravelGraph.GoalPreparation cursor;
        final ScheduledExecutionOwner schedulingOwner;
        CompletableFuture<GeographicTravelGraph.GoalField> future;
        Field(FieldKey key, GeographicTravelGraph.GoalPreparation cursor, ScheduledExecutionOwner schedulingOwner) {
            this.key = key; this.cursor = cursor; this.schedulingOwner = schedulingOwner;
        }
    }
    /** One shared version per goal domain. A new read may use a completed or
     * pending predecessor; selected routes still pass current arc validation. */
    static final class FieldCache {
        private final int capacity;
        private final LinkedHashMap<FieldBase, Field> values = new LinkedHashMap<>(16, .75f, true);
        private long builds, evictions;
        FieldCache(int capacity) { this.capacity = capacity; }
        Optional<Field> acquire(FieldKey requested, boolean refresh, java.util.function.Supplier<Field> create) {
            var base = new FieldBase(requested.goals(), requested.avoided());
            var previous = values.get(base);
            if (previous != null && (!refresh || previous.key.equals(requested)
                    || previous.future != null && !previous.future.isDone())) return Optional.of(previous);
            if (previous == null && values.size() == capacity) {
                var retired = values.entrySet().stream().filter(entry -> entry.getValue().future == null
                        || entry.getValue().future.isDone()).findFirst();
                if (retired.isEmpty()) return Optional.empty();
                values.remove(retired.orElseThrow().getKey()); evictions++;
            }
            var field = create.get(); values.put(base, field); builds++;
            return Optional.of(field);
        }
        boolean retains(FieldKey key, CompletableFuture<GeographicTravelGraph.GoalField> future) {
            var field = values.get(new FieldBase(key.goals(), key.avoided()));
            return field != null && field.future == future;
        }
        int size() { return values.size(); }
        void cancel() {
            values.values().forEach(field -> { if (field.future != null) field.future.cancel(false); });
            values.clear();
        }
    }
    record Image(String identity, WorldBounds bounds, int cellSize, int minCellX, int minCellZ, int width, int depth,
                 GeographicTravelGraph graph) {
        int cell(TravelCorridor.Point point) {
            return ((int) Math.floor(point.z() / cellSize) - minCellZ) * width
                    + (int) Math.floor(point.x() / cellSize) - minCellX;
        }
        long arc(TravelCorridor.Point a, TravelCorridor.Point b) {
            return GeographicTravelGraph.arcKey(cell(a), cell(b));
        }
        boolean affected(TravelCorridor route, Set<Long> excluded) {
            for (int i=1;i<route.points().size();i++)
                if (excluded.contains(arc(route.points().get(i-1),route.points().get(i)))) return true;
            return false;
        }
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
                var forecast = sampler.surface(x, z);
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
        passageSamplers = ThreadLocal.withInitial(() -> build.definition.open(closed::get).columns);
    }
    /** Thread-safe admission only; all generator/graph work remains on the common bounded preparation lane. */
    synchronized Optional<CompletableFuture<Image>> image() {
        requireOpen();
        if (image == null) environment.prepareOwnerSlices(owner, ScheduledExecutionUrgency.BACKGROUND, build::advance).ifPresent(value -> image = value);
        return Optional.ofNullable(image);
    }
    synchronized Optional<CompletableFuture<GeographicTravelGraph.GoalField>> goals(Image expected, Collection<Integer> goals, Set<WorldBounds> avoided, Read read, boolean refresh) {
        requireOpen();
        if (image == null || !image.isDone() || image.join() != expected) throw new IllegalArgumentException("foreign geographic image");
        var requested = new FieldKey(goals.stream().distinct().sorted().toList(), avoided, Set.copyOf(excludedArcs));
        if (requested.goals().isEmpty()) throw new IllegalArgumentException("geographic endpoint has no candidate cells");
        var retained = read.field(requested, refresh);
        read.selectedField = retained.key;
        if (retained.future != null) {
            environment.prioritizePreparation(retained.future, read.urgency);
            retainedFieldReads++;
            if (!fields.retains(retained.key, retained.future)) retainedAfterEviction++;
            return Optional.of(retained.future);
        }
        var shared = fields.acquire(requested, refresh, () -> new Field(requested,
                expected.graph().prepareGoals(requested.goals(), requested.avoided(), requested.excluded()), read.schedulingOwner));
        if (shared.isEmpty()) return Optional.empty();
        var field = shared.orElseThrow();
        retained.key = field.key; read.selectedField = field.key;
        if (field.future == null) {
            var selected = field;
            environment.prepareOwnerSlices(selected.schedulingOwner, read.urgency, () -> {
                if (closed.get()) throw new CancellationException("geographic world closed");
                var allowance = PreparationSliceBudget.bounded(256);
                selected.cursor.advance(256, allowance::tryAcquire);
                return selected.cursor.finished() ? Optional.of(selected.cursor.result()) : Optional.empty();
            }).ifPresent(value -> selected.future = value);
        }
        var future = field.future;
        if (future == null) return Optional.empty();
        environment.prioritizePreparation(future, read.urgency);
        retained.future = future;
        return Optional.of(future);
    }
    /** Shared generator evaluation, sliced on the existing preparation lane. */
    private Optional<TravelCorridor> passage(TravelCorridor.Point a, TravelCorridor.Point b, Read read) {
        return passage(a, b, read, false);
    }
    private synchronized Optional<TravelCorridor> passage(TravelCorridor.Point a, TravelCorridor.Point b, Read read, boolean funded) {
        if (a.equals(b)) return Optional.of(new TravelCorridor(build.identity, List.of(a), List.of()));
        var key = passageKey(a,b); var pending = passages.get(key);
        if (funded) fundedCrossings.add(key);
        boolean canWiden = funded || fundedCrossings.contains(key);
        boolean widen = canWiden && pending != null && pending.future().isDone()
                && pending.future().join().isEmpty() && !pending.cursor().wider;
        if (pending == null || widen) {
            if (pending == null && passages.size() >= 1024) {
                var retired=passages.entrySet().stream().filter(e -> e.getValue().future().isDone()).findFirst();
                if (retired.isEmpty()) throw new Waiting(Optional.empty());
                passages.remove(retired.orElseThrow().getKey());
            }
            var cursor = new PassagePreparation(a, b, widen);
            var accepted = environment.<Optional<TravelCorridor>>prepareOwnerSlices(read.schedulingOwner, read.urgency, cursor::advance);
            if (accepted.isEmpty()) throw new Waiting(Optional.empty());
            pending=new Passage(cursor,accepted.orElseThrow()); passages.put(key,pending);
        }
        read.stage = "PASSAGE"; read.currentPassage = pending.cursor();
        environment.prioritizePreparation(pending.future(), read.urgency);
        if (!pending.future().isDone()) throw new Waiting(Optional.of(pending.future()));
        var result = pending.future().join();
        if (result.isEmpty() && canWiden && !pending.cursor().wider)
            throw new Waiting(Optional.of(pending.future()));
        return result.map(path -> oriented(path,a,b));
    }
    static TravelCorridor oriented(TravelCorridor path, TravelCorridor.Point from, TravelCorridor.Point to) {
        if(path.points().size()==1)return new TravelCorridor(path.geography(),from.equals(to)?List.of(from):List.of(from,to),
                from.equals(to)?List.of():List.of(from.distance(to)));
        boolean forward = sameHorizontal(path.points().getFirst(),from);
        var points = new ArrayList<>(path.points());
        if (!forward) Collections.reverse(points);
        points.set(0,from); points.set(points.size()-1,to);
        var costs = new ArrayList<Double>();
        for (int i=1;i<points.size();i++) {
            var a=points.get(i-1);var b=points.get(i);double rise=b.y()-a.y();
            costs.add(a.distance(b)+Math.max(0,rise)*2+Math.max(0,-rise)*.5);
        }
        return new TravelCorridor(path.geography(),points,costs);
    }
    private final class PassagePreparation {
        final TravelCorridor.Point from,to;
        GeographicSurfacePassage straight;
        GeographicPassageDetour detour;
        private final long createdNanos = System.nanoTime();
        private volatile long slices, checkedColumns, cpuNanos, wallNanos, maximumGapNanos, completedNanos;
        private long previousSliceEnd = createdNanos;
        private volatile String stage = "QUEUED";
        final boolean wider;
        PassagePreparation(TravelCorridor.Point from, TravelCorridor.Point to, boolean wider) {
            this.from = from; this.to = to; this.wider = wider;
            if (wider) detour = GeographicPassageDetour.forFundedCrossing(from, to, 1.5);
            else straight = new GeographicSurfacePassage(from, to, 1.5);
        }
        Optional<Optional<TravelCorridor>> advance() {
            long start = System.nanoTime(), cpu = FrontierV3CpuTime.read();
            maximumGapNanos = Math.max(maximumGapNanos, start - previousSliceEnd);
            try {
                var result = advancePortion();
                if (result.isPresent()) completedNanos = System.nanoTime();
                return result;
            }
            finally {
                cpuNanos += FrontierV3CpuTime.read() - cpu;
                previousSliceEnd = System.nanoTime(); wallNanos += previousSliceEnd - start;
            }
        }
        private Optional<Optional<TravelCorridor>> advancePortion() {
            slices++;
            requireOpen();var budget=PreparationSliceBudget.bounded(256);
            if(straight!=null) {
                stage = "STRAIGHT";
                var answer=straight.advance(this::dry,budget::tryAcquire);
                if(answer.isEmpty())return Optional.empty();
                straight=null;
                if(answer.orElseThrow()) { stage = "READY"; return Optional.of(Optional.of(new TravelCorridor(build.identity,List.of(from,to),List.of(from.distance(to))))); }
                detour = new GeographicPassageDetour(from, to, 1.5);detoursStarted.incrementAndGet();
            }
            stage = wider ? "WIDER_DETOUR" : "DETOUR";
            var result=detour.advance(this::dry,column -> surface(column).firstAir(),budget::tryAcquire);
            result.ifPresent(path -> {stage = path.isPresent() ? "READY" : "EXHAUSTED";if(path.isPresent())detoursReady.incrementAndGet();else detoursExhausted.incrementAndGet();});
            return result.map(path -> path.map(value -> new TravelCorridor(build.identity,value.points(),value.costs())));
        }
        private boolean dry(GeographicSurfacePassage.Column column) { checkedColumns++; return FrontierV3GeographicTravel.this.dry(column); }
        Map<String, Object> diagnostic() {
            return Map.of("from", from, "to", to, "stage", stage, "slices", slices, "checkedColumns", checkedColumns,
                    "cpuMicros", TimeUnit.NANOSECONDS.toMicros(cpuNanos), "wallMicros", TimeUnit.NANOSECONDS.toMicros(wallNanos),
                    "maximumSliceGapMillis", TimeUnit.NANOSECONDS.toMillis(maximumGapNanos),
                    "ageMillis", TimeUnit.NANOSECONDS.toMillis((completedNanos == 0 ? System.nanoTime() : completedNanos) - createdNanos));
        }
    }
    private static GeographicSurfacePassage.Footprint passageKey(TravelCorridor.Point a, TravelCorridor.Point b) {
        return GeographicSurfacePassage.footprint(a,b,1.5);
    }
    private synchronized Optional<Boolean> knownPassage(TravelCorridor.Point a, TravelCorridor.Point b) {
        var key = passageKey(a, b);
        var value = passages.get(key);
        if (value == null || !value.future().isDone()) return Optional.empty();
        if (value.future().join().isPresent()) return Optional.of(true);
        return !value.cursor().wider && fundedCrossings.contains(key) ? Optional.empty() : Optional.of(false);
    }
    /** Called only by navigation workers; shares the existing bounded sampler
     * cache and thread-confined noise interpolation with geographic travel. */
    Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeographicSurface.Column> navigationSurface(int x, int z) {
        if (closed.get()) return Optional.empty();
        var value = surface(new GeographicSurfacePassage.Column(x,z));
        return Optional.of(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeographicSurface.Column(value.firstAir(),value.wet()));
    }
    PedestrianGeographicSurface.CorridorCursor navigationCorridor(
            SurfaceAnchor start,
            List<SurfaceAnchor> targets) {
        var read = new Read(owner, ScheduledExecutionUrgency.ORDINARY);
        return new NavigationAdvice(read, () -> estimate(point(start),targets,read),
                link -> passage(link.from(),link.to(),read), (proposal,link) -> {
                    if (link.endpoint()) read.refusedConnectors.add(passageKey(link.from(),link.to()));
                    else excludeArc(proposal.leg().image(),link.from(),link.to(),"NAVIGATION_ADVICE_EXHAUSTED");
                }, proposal -> {
                    if (closed.get()) throw new CancellationException("geographic world closed");
                    synchronized (this) { return !proposal.leg().image().affected(proposal.leg().centres(),excludedArcs); }
                });
    }
    /** Validates one forecast link per grant. The cursor never promotes a dry
     * generator footprint into a collision proof or a resident arrival. */
    static final class NavigationAdvice implements PedestrianGeographicSurface.CorridorCursor {
        private final Read read;
        private final java.util.function.Supplier<Estimate> estimates;
        private final java.util.function.Function<ForecastConnection,Optional<TravelCorridor>> passage;
        private final java.util.function.BiConsumer<Estimate,ForecastConnection> refused;
        private final java.util.function.Predicate<Estimate> current;
        private Estimate proposal;
        private Hint terminal;
        private int next;
        private final ArrayList<TravelCorridor.Point> points = new ArrayList<>();
        private final ArrayList<Double> costs = new ArrayList<>();
        NavigationAdvice(Read read, java.util.function.Supplier<Estimate> estimates,
                java.util.function.Function<ForecastConnection,Optional<TravelCorridor>> passage,
                java.util.function.BiConsumer<Estimate,ForecastConnection> refused,
                java.util.function.Predicate<Estimate> current) {
            this.read=read; this.estimates=estimates; this.passage=passage; this.refused=refused; this.current=current;
        }
        @Override public Hint advance() {
            if (terminal!=null) return terminal;
            try {
                if (proposal == null) { proposal=estimates.get(); points.add(proposal.corridor().points().getFirst()); }
                if (!current.test(proposal)) return terminal=Hint.none("REGIONAL_ADVICE_OBSOLETE");
                var raw=proposal.corridor().points();
                if (next==raw.size()-1) return Hint.ready(new TravelCorridor(proposal.corridor().geography(),points,costs));
                var link=new ForecastConnection(raw.get(next),raw.get(next+1),
                        next==0&&proposal.leg().sourceConnector() || next==raw.size()-2&&proposal.leg().destinationConnector());
                var prepared=passage.apply(link);
                if (prepared.isEmpty()) {
                    // This optional accelerator validates one proposed
                    // corridor, not every possible world/endpoint detour.
                    refused.accept(proposal,link);
                    return terminal=Hint.none("REGIONAL_ADVICE_LINK_REFUSED");
                }
                var path=prepared.orElseThrow();
                if (!path.points().getFirst().equals(points.getLast()) || !path.points().getLast().equals(link.to())
                        || !path.geography().equals(proposal.corridor().geography()))
                    throw new IllegalArgumentException("foreign geographic advisory refinement");
                if ((long)points.size()+path.points().size()-1>TravelCorridor.MAX_POINTS)
                    return Hint.none("REGIONAL_ADVICE_POINT_LIMIT");
                points.addAll(path.points().subList(1,path.points().size())); costs.addAll(path.costs()); next++;
                return Hint.progress("REGIONAL_ADVICE_REFINING");
            } catch (Waiting pending) {
                return pending.dependency.map(future -> Hint.waiting(future,read.stage))
                        .orElseGet(() -> Hint.none("ADMISSION_UNAVAILABLE"));
            } catch (Unavailable unavailable) {
                return Hint.none(unavailable.getMessage());
            } catch (CompletionException | CancellationException failed) {
                return Hint.none("REGIONAL_PRODUCER_UNAVAILABLE");
            }
        }
        @Override public long retainedBytes() {
            return 96L*points.size()+(proposal==null?0:128L*proposal.corridor().points().size());
        }
    }
    private boolean dry(GeographicSurfacePassage.Column column) { return !surface(column).wet(); }
    private FrontierV3NoiseColumnSampler.Surface surface(GeographicSurfacePassage.Column column) {
        synchronized (dryColumns) {
            var known=dryColumns.get(column); if (known != null) return known;
            sampledPassageColumns++;
        }
        // Noise samplers own mutable interpolation caches. Share the immutable
        // result, not the sampler or a generator-sized monitor critical section.
        var value = passageSamplers.get().surface(column.x(), column.z());
        synchronized (dryColumns) {
            var known = dryColumns.get(column); if (known != null) return known;
            if (dryColumns.size() >= 8192) dryColumns.remove(dryColumns.keySet().iterator().next());
            dryColumns.put(column,value); publishedPassageColumns++; return value;
        }
    }
    private synchronized void excludeArc(Image atlas, TravelCorridor.Point a, TravelCorridor.Point b, String source) {
        long arc = atlas.arc(a,b);
        if (excludedArcs.add(arc)) {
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
    /** Endpoint roles are retained when constructing the polyline. A connector
     * rejection must not remove a centre arc merely because coordinates match. */
    record ForecastConnection(TravelCorridor.Point from, TravelCorridor.Point to, boolean endpoint) { }
    record ForecastLeg(Image image, TravelCorridor centres, Read read, boolean sourceConnector, boolean destinationConnector) { }
    record Estimate(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor destination, TravelCorridor corridor, ForecastLeg leg) {
        long equivalentEdges() { return Math.max(0, (long) Math.ceil(corridor.totalCost())); }
    }
    /** Before a funded departure, investigate one geographically narrow link.
     * Selecting it independently of cache completion keeps a retry from
     * progressively demanding the entire itinerary. Actual movement still
     * checks every next footprint on approach. */
    void checkFundedJourney(List<ForecastLeg> legs) {
        Set<Long> excluded;
        synchronized (this) { excluded = Set.copyOf(excludedArcs); }
        for (var leg : legs) {
            var atlas = leg.image();
            var points = leg.centres().points();
            for (int i = 1; i < points.size(); i++) {
                var a = points.get(i - 1);
                var b = points.get(i);
                int from = atlas.cell(a);
                int to = atlas.cell(b);
                if (atlas.graph().hasLocalBypass(from, to, excluded)) continue;
                if (passage(a, b, leg.read(), true).isPresent()) return;
                excludeArc(atlas, a, b, "FUNDED_CROSSING_EXHAUSTED");
                // Finalization will estimate again on the shared updated mask.
                throw new Waiting(Optional.empty());
            }
        }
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
        imageFuture.ifPresent(future -> environment.prioritizePreparation(future, read.urgency));
        read.stage = "IMAGE"; read.currentPassage = null;
        if (imageFuture.isEmpty() || !imageFuture.orElseThrow().isDone()) throw new Waiting(imageFuture);
        var atlas = imageFuture.orElseThrow().join();
        var targetByCell = endpointConnectors(atlas, targets, read);
        var targetCells = List.copyOf(targetByCell.keySet());
        var fieldFuture = goals(atlas, targetCells, avoided, read, false);
        read.stage = "GOAL_FIELD";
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
            var route = found.corridor().orElseThrow();
            // A retained field can predate discoveries elsewhere. Never publish
            // a forecast/prefix containing an arc rejected since that field began.
            synchronized (this) {
                if (atlas.affected(route, excludedArcs)) throw reconsider(atlas,targets,avoided,read);
            }
            var last = route.points().getLast();
            int goalX=(int)Math.floor(last.x()/atlas.cellSize())-atlas.minCellX(), goalZ=(int)Math.floor(last.z()/atlas.cellSize())-atlas.minCellZ();
            var target = targetByCell.get(goalZ*atlas.width()+goalX);
            if (target == null) throw new IllegalStateException("prepared geographic goal lost its validated endpoint connector");
            var points = new ArrayList<TravelCorridor.Point>(); var costs = new ArrayList<Double>(); points.add(from);
            boolean sourceConnector=false;
            for (int index = 0; index < route.points().size(); index++) {
                var next = route.points().get(index);
                if (points.getLast().equals(next) || index==0
                        && Math.hypot(from.x()-next.x(),from.z()-next.z())<1e-7) continue;
                if (index==0) sourceConnector=true;
                costs.add(index == 0 ? points.getLast().distance(next) : route.costs().get(index - 1)); points.add(next);
            }
            var end = point(target);
            boolean destinationConnector=!points.getLast().equals(end);
            if (destinationConnector) {
                costs.add(points.getLast().distance(end)); points.add(end);
            }
            var full = new TravelCorridor(atlas.identity(), points, costs);
            var accepted = full;
            if (movement && points.size()>1) {
                var current = passage(points.get(0),points.get(1),read);
                if (current.isEmpty()) {
                    // Segment role comes from construction, never from whether
                    // the two contacts happen to coincide with coarse centres.
                    if (sameHorizontal(from,centre) && route.points().size()>1)
                        excludeArc(atlas,route.points().get(0),route.points().get(1), "BOUNDED_PASSAGE_EXHAUSTED");
                    else read.refusedConnectors.add(passageKey(points.get(0),points.get(1)));
                    throw reconsider(atlas,targets,avoided,read);
                }
                accepted=current.orElseThrow();
                int lookahead = sameHorizontal(from,centre) ? 1 : 0;
                boolean rejected=false;
                if (lookahead+1<route.points().size()) try {
                    var a=route.points().get(lookahead); var b=route.points().get(lookahead+1);
                    if (passage(a,b,read).isEmpty()) {excludeArc(atlas,a,b,"BOUNDED_PASSAGE_EXHAUSTED");rejected=true;}
                } catch (Waiting pending) { /* one addressed lookahead; current departure stays ready */ }
                else if (route.points().size()==1 && !sameHorizontal(from,centre))
                    try { if(passage(centre,point(target),read).isEmpty()){read.refusedConnectors.add(passageKey(centre,point(target)));rejected=true;} }
                    catch (Waiting pending) { /* final connector is only lookahead */ }
                if(rejected)throw reconsider(atlas,targets,avoided,read);
            }
            var estimate = new Estimate(target, accepted, new ForecastLeg(atlas, route, read,sourceConnector,destinationConnector));
            if (movement) {
                read.selection = Map.of("origin", from, "startCell", start, "start", centre,
                        "next", accepted.points().getLast(), "destination", target,
                        "field", read.selectedField.diagnostic(), "requestedBy", read.schedulingOwner,
                        "currentLegPoints",accepted.points().size(),"currentLegCost",accepted.totalCost());
                return estimate;
            }
            if (best == null || full.totalCost() < bestCost) { best = estimate; bestCost=full.totalCost(); }
        }
        if (best == null) {
            var attachments = reachable.stream().map(start -> atlas.graph().point(start).orElseThrow())
                    // The atlas supplies a bounded neighbouring-cell set.
                    // Its adaptive cells can be wider than 96 blocks.
                    .filter(at -> Math.hypot(from.x() - at.x(), from.z() - at.z()) > 1e-7)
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
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets, Read read) {
        var targetByCell = new LinkedHashMap<Integer, io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor>();
        for (var target : targets) for (int cell : atlas.candidates(point(target))) {
            var centre = atlas.graph().point(cell).orElseThrow();
            // Only a completed negative removes this endpoint here.
            // Exact generator-footprint preparation remains local to a current leg.
            if (read.refusedConnectors.contains(passageKey(centre, point(target)))
                    || knownPassage(centre,point(target)).filter(value -> !value).isPresent()) continue;
            var previous = targetByCell.get(cell);
            if (previous == null || centre.distance(point(target)) < centre.distance(point(previous))) targetByCell.put(cell,target);
        }
        if (targetByCell.isEmpty()) throw new Unavailable(GeographicTravelGraph.Status.NO_FORECAST_ROUTE,
                "forecast has no usable endpoint connector");
        return targetByCell;
    }
    private Waiting reconsider(Image atlas,
            List<io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor> targets,
            Set<WorldBounds> avoided, Read read) {
        // Rebuild from all alternatives: the failed nearest connector must not
        // hide another legal contact that shares its coarse goal cell.
        read.stage = "GOAL_FIELD"; read.currentPassage = null;
        return new Waiting(goals(atlas, endpointConnectors(atlas, targets, read).keySet(), avoided, read, true));
    }
    private static boolean sameHorizontal(TravelCorridor.Point a, TravelCorridor.Point b) {
        return Math.hypot(a.x() - b.x(), a.z() - b.z()) < 1e-7;
    }
    static TravelCorridor.Point point(io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor surface) {
        return new TravelCorridor.Point(surface.x() + .5, surface.y() + 1, surface.z() + .5);
    }
    synchronized Map<String, Object> diagnostic() {
        var facts = new LinkedHashMap<String, Object>(Map.of("status", image == null ? "NOT_REQUESTED" : !image.isDone() ? "PREPARING" : image.isCompletedExceptionally() ? "FAILED" : "READY",
                "cells", build.size, "cellSize", build.cellSize, "sampled", build.sample, "fields", fields.size(), "fieldReads", Map.of("builds", fields.builds, "evictions", fields.evictions, "retained", retainedFieldReads,
                    "retainedAfterEviction", retainedAfterEviction), "passages", passages.size(), "excludedWetArcs", excludedArcs.size(), "sampledPassageColumns", sampledPassageColumns));
        facts.put("fundedCrossings", fundedCrossings.size());
        facts.put("recentRejectedTransitions", List.copyOf(rejectedTransitions));
        facts.put("publishedPassageColumns", publishedPassageColumns);
        facts.put("localDetours",Map.of("started",detoursStarted.get(),"ready",detoursReady.get(),"exhausted",detoursExhausted.get()));
        return Map.copyOf(facts);
    }
    private void requireOpen() { if (closed.get()) throw new CancellationException("geographic world closed"); }
    private static long cellCount(WorldBounds bounds, int cell) {
        return ((long) Math.floorDiv(bounds.maxXExclusive() - 1, cell) - Math.floorDiv(bounds.minX(), cell) + 1)
                * ((long) Math.floorDiv(bounds.maxZExclusive() - 1, cell) - Math.floorDiv(bounds.minZ(), cell) + 1);
    }
    @Override public synchronized void close() {
        closed.set(true); if (image != null) image.cancel(false);
        fields.cancel(); passages.values().forEach(value -> value.future().cancel(false)); passages.clear();
    }
}
