package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianDemandKey;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeDescriptor;
import io.farfrontier.palemirror.internal.forestry.ForestRegistration;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.block.state.BlockState;
import org.popcraft.chunky.platform.NeoForgeWorld;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;

/** Demand-only native knowledge window. Chunky owns native futures; the common
 * Pekko scheduler compresses copied palettes. No managedBlock or second pool. */
final class FrontierV3NavigationTerrain implements AutoCloseable {
    private static final int WINDOW = 2;
    private static final TicketType<UUID> TICKET = TicketType.create("pale_mirror_navigation_survey", UUID::compareTo);
    private final UUID ticket = UUID.randomUUID();
    private final Map<Region, Pending> pending = new LinkedHashMap<>();
    private final LinkedHashMap<Region, Long> failedUntil = new LinkedHashMap<>();
    private final Map<Region, ProspectRequest> prospects = new LinkedHashMap<>();
    private static final class ProspectRequest {
        final CompletableFuture<Prospect> result = new CompletableFuture<Prospect>().orTimeout(3, java.util.concurrent.TimeUnit.MINUTES);
        boolean ground;
        boolean geometry;
        final Set<BlockPosition> points = new LinkedHashSet<>();
    }
    record Prospect(Region region, List<TreeDescriptor> trees, Optional<SurveyedTerrain> terrain) {
        Prospect { trees = List.copyOf(trees); }
    }
    Optional<CompletableFuture<Prospect>> prospect(Region region, boolean ground) {
        var request = prospects.get(region);
        if (request == null) {
            if (prospects.size() >= WINDOW) return Optional.empty();
            request = new ProspectRequest();
            prospects.put(region, request);
        }
        request.ground |= ground;
        return Optional.of(request.result);
    }
    /** Unlike economic prospecting, completion acknowledges a full published
     * navigation snapshot and the requested native collision observations. */
    Optional<CompletableFuture<Prospect>> geometry(Region region, Set<BlockPosition> points) {
        if (points.stream().anyMatch(point -> !Region.at(point).equals(region)))
            throw new IllegalArgumentException("geometry request contains a foreign column");
        var result = prospect(region, false);
        result.ifPresent(ignored -> {
            var request = prospects.get(region); request.geometry = true; request.points.addAll(points);
        });
        return result;
    }
    private ServerLevel level;
    private int cursor;
    private long completed, failures, abandoned;
    private long maxCopyMicros, observedColumns;
    private String lastFailure = "NONE";
    static final class Pending {
        final CompletableFuture<Void> loaded;
        final long deadline = System.nanoTime() + java.time.Duration.ofMinutes(2).toNanos();
        long writes;
        long copiedAt;
        long prospectedAt;
        FrontierV3TerrainCapture.LoadedSurvey prospect;
        Snapshot snapshot;
        CompletableFuture<SurveyedTerrain> compressed;
        SurveyedTerrain published;
        long publishedAt = -1;
        final Set<PedestrianDemandKey> consumers = new HashSet<>();
        final Set<BlockPosition> points;
        boolean observing;
        Pending(CompletableFuture<Void> loaded, Set<PedestrianDemandKey> consumers, List<BlockPosition> points) {
            this.loaded = loaded; this.consumers.addAll(consumers); this.points = new LinkedHashSet<>(points);
        }
        /** Queue acceptance is not native observation. Keep the lease until capture acknowledges each point. */
        boolean observe(Consumer<BlockPosition> enqueue, int budget) {
            observing = true;
            if(points.isEmpty())return true;
            points.stream().limit(budget).forEach(enqueue);
            return false;
        }
        void observed(Collection<BlockPosition> captured) { if(observing) points.removeAll(captured); }
        boolean geometryCurrent() { return published != null && publishedAt == writes; }
        void published(SurveyedTerrain survey) { published = survey; publishedAt = copiedAt; }
    }

    void observed(Collection<BlockPosition> captured) {
        pending.values().forEach(work -> work.observed(captured));
        prospects.values().forEach(request -> request.points.removeAll(captured));
    }

    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, Set<BlockPosition> demands, Set<BlockPosition> shortcuts,
            Set<PedestrianDemandKey> liveConsumers, Function<Region, Set<PedestrianDemandKey>> consumers,
            Predicate<Region> needsSurvey, Predicate<ChunkPos> presented,
            Consumer<SurveyedTerrain> publish, Consumer<BlockPosition> observe) {
        if (this.level != null && this.level != level) throw new IllegalStateException("foreign navigation terrain lifetime");
        this.level = level;
        var requested = new LinkedHashMap<Region, List<BlockPosition>>();
        for (var point : demands) {
            var region = new Region(point.x() >> 4, point.z() >> 4);
            if (needsSurvey.test(region) || level.getChunkSource().getChunkNow(region.x(), region.z()) == null)
                requested.computeIfAbsent(region, ignored -> new ArrayList<>()).add(point);
        }
        var required = List.copyOf(requested.keySet());
        for (var point : shortcuts) {
            var region = new Region(point.x() >> 4, point.z() >> 4);
            if (needsSurvey.test(region) || level.getChunkSource().getChunkNow(region.x(), region.z()) == null)
                requested.computeIfAbsent(region, ignored -> new ArrayList<>()).add(point);
        }
        prospects.values().removeIf(request -> request.result.isDone());
        prospects.forEach((region, request) -> requested.computeIfAbsent(region, ignored -> new ArrayList<>()).addAll(request.points));
        // Snapshot publication and ticket changes stay on the native owner.
        boolean copied = false;
        for (var entry : List.copyOf(pending.entrySet())) {
            var region = entry.getKey(); var work = entry.getValue(); var column = new ChunkPos(region.x(), region.z());
            work.consumers.retainAll(liveConsumers);
            if (requested.containsKey(region)) work.consumers.addAll(consumers.apply(region));
            var prospect = prospects.get(region);
            if (prospect != null) work.points.addAll(prospect.points);
            // A changed coverage result is recomputed before it republishes its
            // missing samples. The actual addressed consumer still owns that wait.
            if (work.consumers.isEmpty() && !prospects.containsKey(region)) { abandoned++; release(region); continue; }
            try {
                if (System.nanoTime() >= work.deadline) throw new IllegalStateException("native terrain prerequisite timed out");
                if (!work.loaded.isDone()) continue;
                work.loaded.join();
                if (!presented.test(column)) continue;
                boolean needsGeometry = prospect != null && prospect.geometry && !work.geometryCurrent();
                if (!needsGeometry && (work.observing || !needsSurvey.test(region))) {
                    boolean prospectReady = completeProspect(environment, region, column, work);
                    if(work.observe(observe,FrontierV3NavigationObservation.BATCH_SIZE) && prospectReady) { observedColumns++;release(region); }
                    continue;
                }
                if (work.compressed != null && work.compressed.isDone()) {
                    var result = work.compressed.join(); work.compressed = null;
                    if (work.copiedAt == work.writes) {
                        publish.accept(result); work.published(result); completed++;
                        boolean prospectReady = completeProspect(environment, region, column, work);
                        if(work.observe(observe,FrontierV3NavigationObservation.BATCH_SIZE) && prospectReady) { observedColumns++;release(region); }
                        continue;
                    }
                    work.snapshot = null; // Only a changed sampled column restarts, not unrelated world writes.
                }
                if (work.compressed == null) {
                    if (work.snapshot == null) {
                        if (copied) continue;
                        long began = System.nanoTime();
                        work.snapshot = Snapshot.copy(level, region); work.copiedAt = work.writes; copied = true;
                        maxCopyMicros = Math.max(maxCopyMicros, (System.nanoTime()-began)/1_000);
                    }
                    var snapshot = work.snapshot;
                    var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.TERRAIN,
                            new SubjectId("terrain:column/" + region.x() + "/" + region.z()));
                    work.compressed = environment.prepareOwnerSlices(owner, ScheduledExecutionUrgency.BACKGROUND, snapshot::advance).orElse(null);
                }
            } catch (RuntimeException failure) {
                failed(region, failure);
            }
        }
        if (pending.size() == WINDOW || requested.isEmpty() || required.isEmpty() && !pending.isEmpty()) return;
        // Live blocking routes have first claim on the bounded terrain window.
        var candidates = new ArrayList<>(required);
        if (candidates.isEmpty() || !prospects.isEmpty()) {
            requested.keySet().stream().filter(region -> !required.contains(region)).forEach(candidates::add);
        }
        for (int visits = 0; visits < candidates.size() && pending.size() < WINDOW; visits++) {
            cursor = Math.floorMod(cursor, candidates.size()); var region = candidates.get(cursor++);
            if (pending.containsKey(region) || failedUntil.getOrDefault(region, Long.MIN_VALUE) > level.getGameTime()) continue;
            if (prospects.containsKey(region) && !required.contains(region) && pending.keySet().stream().anyMatch(prospects::containsKey)) continue;
            var bounds = environment.geometry().bootstrap().bounds();
            if (!bounds.contains(new BlockPosition(region.x() * 16, 0, region.z() * 16))
                    || !bounds.contains(new BlockPosition(region.x() * 16 + 15, 0, region.z() * 16 + 15))) continue;
            var column = new ChunkPos(region.x(), region.z());
            var interested = consumers.apply(region);
            if (interested.isEmpty() && !prospects.containsKey(region)) continue;
            level.getChunkSource().addRegionTicket(TICKET, column, 0, ticket);
            FrontierV3ChunkTrace.record(level, column, "SURVEY_REQUEST", null);
            try { pending.put(region, new Pending(new NeoForgeWorld(level).getChunkAtAsync(region.x(), region.z()), interested, requested.get(region))); }
            catch (RuntimeException failure) { failed(region, failure); }
            if (required.isEmpty()) break;
        }
    }
    private boolean completeProspect(FrontierV3ResidentEnvironment environment, Region region, ChunkPos column, Pending work) {
        var request = prospects.get(region);
        if (request == null) return true;
        var chunk = level.getChunkSource().getChunkNow(column.x, column.z);
        if (chunk == null) return false;
        Optional<SurveyedTerrain> terrain = Optional.empty();
        if (request.geometry) {
            if (!work.geometryCurrent() || !request.points.isEmpty()) return false;
            terrain = Optional.of(work.published);
        }
        // A coalesced economic prospect still needs its ground/climate data;
        // navigation publication is not a substitute for that separate result.
        if (request.ground) {
            if (work.prospect == null || work.prospectedAt != work.writes) {
                int depth = environment.geometry().bootstrap().ruleset().extraction().nativeSources()
                        .map(rules -> rules.maximumInitialDepth() + 4).orElse(8);
                work.prospect = new FrontierV3TerrainCapture.LoadedSurvey(level, region.x(), region.z(), depth);
                work.prospectedAt = work.writes;
            }
            terrain = work.prospect.advance(8).map(FrontierV3TerrainCapture.Captured::terrain);
            if (terrain.isEmpty()) return false;
        }
        var forest = chunk.getData(ForestRegistration.GENERATED).orElse(null);
        List<TreeDescriptor> trees = List.of();
        if (forest != null) {
            var bootstrap = environment.geometry().bootstrap();
            FrontierV3GenerationConfiguration.require(bootstrap, forest.seed(), forest.configuration());
            trees = forest.trees().stream().filter(tree -> tree.footprint().size() == 1
                    && tree.logs().size() <= bootstrap.ruleset().forestry().cargoItems())
                    .filter(tree -> FrontierV3ForestryObservation.currentTree(level, tree) == FrontierV3ForestryObservation.TreeReading.CURRENT)
                    .toList();
        }
        prospects.remove(region);
        request.result.complete(new Prospect(region, trees, terrain));
        return true;
    }
    private void failed(Region region, RuntimeException failure) {
        var prospect = prospects.remove(region);
        if (prospect != null) prospect.result.completeExceptionally(failure);
        failures++; lastFailure = region + ":" + failure.getClass().getSimpleName() + ":" + failure.getMessage();
        if (failedUntil.size() >= 128 && !failedUntil.containsKey(region)) failedUntil.remove(failedUntil.keySet().iterator().next());
        failedUntil.put(region, level.getGameTime() + 200); release(region);
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_NAVIGATION_TERRAIN_FAILURE {}", lastFailure);
    }
    void changed(int x, int z) {
        var work = pending.get(new Region(x >> 4, z >> 4)); if (work != null) work.writes++;
    }
    private void release(Region region) {
        var work = pending.remove(region);
        if (work != null && work.compressed != null) work.compressed.cancel(false);
        level.getChunkSource().removeRegionTicket(TICKET, new ChunkPos(region.x(), region.z()), 0, ticket);
        FrontierV3ChunkTrace.record(level, new ChunkPos(region.x(), region.z()), "SURVEY_RELEASE", null);
    }
    Map<String, Object> diagnostic() {
        return Map.of("tickets", pending.size(), "completed", completed, "failures", failures, "abandoned", abandoned,
                "lastFailure", lastFailure, "maxCopyMicros", maxCopyMicros,
                "observedColumns", observedColumns, "pendingObservationPoints", pending.values().stream().filter(work -> work.observing).mapToInt(work -> work.points.size()).sum(), "columns", pending.keySet().stream().map(Region::toString).toList());
    }
    @Override public void close() {
        for (var region : List.copyOf(pending.keySet())) release(region);
        prospects.values().forEach(request -> request.result.cancel(false));
        prospects.clear();
    }

    /** All engine reads/collision declarations happen before dispatch. A worker
     * sees independent palette/storage copies and immutable collision values. */
    private static final class Snapshot {
        final Region region;
        final int min, max;
        final List<PalettedContainer<BlockState>> sections;
        final Map<BlockState, Short> ids;
        final List<NavigationCell> palette;
        final int[] starts = new int[257];
        final short[] ground = new short[256];
        final List<Short> ends = new ArrayList<>(), cells = new ArrayList<>();
        int column;
        Snapshot(Region region, int min, int max, List<PalettedContainer<BlockState>> sections,
                Map<BlockState, Short> ids, List<NavigationCell> palette) {
            this.region=region; this.min=min; this.max=max; this.sections=List.copyOf(sections); this.ids=Map.copyOf(ids); this.palette=List.copyOf(palette);
            Arrays.fill(ground, SurveyedTerrain.NO_GROUND);
        }
        static Snapshot copy(ServerLevel level, Region region) {
            var chunk = level.getChunkSource().getChunkNow(region.x(), region.z());
            if (chunk == null) throw new IllegalStateException("FULL terrain column disappeared before snapshot");
            var sections = new ArrayList<PalettedContainer<BlockState>>(); var blocks = new LinkedHashSet<BlockState>();
            for (var section : chunk.getSections()) { var copy=section.getStates().copy(); sections.add(copy); copy.getAll(blocks::add); }
            var palette = new ArrayList<NavigationCell>(); var paletteIds = new HashMap<NavigationCell, Short>(); var ids = new HashMap<BlockState, Short>();
            for (var block : blocks) {
                var cell = FrontierV3NavigationShapes.declared(block, new BlockPosition(0,64,0), level.getHeight(), level.getMinBuildHeight()).cell();
                if (cell.isEmpty()) ids.put(block, SurveyedTerrain.UNKNOWN_CELL);
                else ids.put(block, paletteIds.computeIfAbsent(cell.orElseThrow(), value -> { short id=(short)palette.size(); palette.add(value); return id; }));
            }
            if (palette.isEmpty()) throw new IllegalStateException("native column has no position-independent collision facts");
            return new Snapshot(region, level.getMinBuildHeight(), level.getMaxBuildHeight(), sections, ids, palette);
        }
        Optional<SurveyedTerrain> advance() {
            // Fixed columns plus shared scheduler deadline; no world access or waiting.
            var budget = PreparationSliceBudget.bounded(8);
            while (column < 256 && budget.tryAcquire()) {
                starts[column]=ends.size(); int x=column/16, z=column%16; short prior=SurveyedTerrain.UNKNOWN_CELL;
                for (int y=min; y<max; y++) {
                    short id=ids.get(sections.get((y-min)>>4).get(x,y&15,z));
                    if (y==min) prior=id;
                    else if (id!=prior) { ends.add((short)y); cells.add(prior); prior=id; }
                    if (id!=SurveyedTerrain.UNKNOWN_CELL) {
                        var fact=palette.get(Short.toUnsignedInt(id));
                        if (fact.dry() && fact.supportSafe() && !fact.shape().boxes().isEmpty()) ground[column]=(short)y;
                    }
                }
                ends.add((short)max); cells.add(prior); column++;
            }
            if (column<256) return Optional.empty();
            starts[256]=ends.size(); var endArray=new short[ends.size()]; var cellArray=new short[cells.size()];
            for(int i=0;i<ends.size();i++) {endArray[i]=ends.get(i);cellArray[i]=cells.get(i);}
            return Optional.of(new SurveyedTerrain(min,max,palette,Map.of(region,new SurveyedTerrain.Tile(min,max,starts,endArray,cellArray,ground))));
        }
    }
}
