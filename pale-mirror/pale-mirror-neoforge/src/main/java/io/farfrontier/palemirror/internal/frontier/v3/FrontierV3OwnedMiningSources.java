package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentExtraction;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.function.BiConsumer;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.world.level.block.state.BlockState;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Observes flushed, still-unloaded source columns and presents retained cuts
 * before native exposure. It creates neither chunks nor economic output. */
final class FrontierV3OwnedMiningSources {
    private static final Comparator<ExtractionGeometryIndex.Chunk> COLUMN_ORDER = Comparator.comparingInt(ExtractionGeometryIndex.Chunk::x).thenComparingInt(ExtractionGeometryIndex.Chunk::z);
    private record StoredRead(FrontierV3StoredTerrainInspection.Snapshot snapshot, long finishedNanos) { }
    private static final class Capture {
        final ExtractionOwnerState.Source expected;
        final List<ExtractionGeometryIndex.Chunk> columns;
        final List<BlockPosition> footprint;
        final Map<ExtractionGeometryIndex.Chunk, FrontierV3StoredTerrainInspection.Snapshot> snapshots = new HashMap<>();
        final Map<ExtractionGeometryIndex.Chunk, FrontierV3StoredMiningImage> images = new HashMap<>();
        final Set<BlockPosition> foreign = new HashSet<>();
        final Map<BlockPosition, BlockExtraction.Block> observed = new HashMap<>();
        CompletableFuture<StoredRead> reading;
        CompletableFuture<PersistentExtraction.Receipt> delivery;
        long readStartedNanos;
        int column, point;
        Capture(ExtractionOwnerState.Source source) {
            expected = source;
            columns = MiningSurface.regions(source.deposit()).stream().map(region -> new ExtractionGeometryIndex.Chunk(region.chunkX(), region.chunkZ())).sorted(COLUMN_ORDER).toList();
            footprint = MiningSurface.footprint(source.deposit()).stream().sorted(Comparator.comparingInt(BlockPosition::x).thenComparingInt(BlockPosition::y).thenComparingInt(BlockPosition::z)).toList();
        }
        boolean ready() { return delivery != null ? delivery.isDone() : reading == null || reading.isDone(); }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Capture> captures = new HashMap<>();
    private final Map<SubjectId, Integer> cursors = new HashMap<>();
    private final Map<SubjectId, ExtractionOwnerState.Source> soilReviewed = new HashMap<>();
    private record SoilReview(ExtractionOwnerState.Source source, CompletableFuture<PersistentExtraction.Receipt> receipt) { }
    private final Map<SubjectId, SoilReview> soilReviews = new HashMap<>();
    FrontierV3OwnedMiningSources(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.system = system; this.ready = ready;
    }
    private CompletableFuture<PersistentExtraction.Receipt> ask(FrontierV3SecurityOwners.ExtractionHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentExtraction.Receipt>, PersistentExtraction.Command> request) {
        return ask(owner, request, () -> bindings.signalEconomicReady(owner.owner, ready));
    }
    private CompletableFuture<PersistentExtraction.Receipt> ask(FrontierV3SecurityOwners.ExtractionHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentExtraction.Receipt>, PersistentExtraction.Command> request, Runnable onReady) {
        var future = AskPattern.<PersistentExtraction.Command, PersistentExtraction.Receipt>ask(owner.actor, request::apply, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture();
        future.whenComplete((ignored, error) -> onReady.run());
        return future;
    }
    void advance(ServerLevel level, FrontierV3SecurityOwners.ExtractionHandle owner) {
        var state = owner.state().orElse(null); if (state == null || state.sources().isEmpty()) return;
        var id = owner.owner.subject(); var capture = captures.get(id);
        var soil = soilReviews.get(id);
        if (soil != null) {
            if (!soil.receipt().isDone()) return;
            soilReviews.remove(id);
            if (soil.receipt().isCompletedExceptionally()) { soilReviewed.remove(soil.source().deposit().site().id()); return; }
            var receipt = soil.receipt().join();
            if (!receipt.accepted()) soilReviewed.remove(soil.source().deposit().site().id());
            owner.published(new PersistentExtraction.Projection(receipt.state().revision(), receipt.state())); return;
        }
        if (capture == null) {
            var sources = state.sources().values().stream().sorted(Comparator.comparing(value -> value.deposit().site().id())).toList();
            int selected = Math.floorMod(cursors.getOrDefault(id, 0), sources.size()); cursors.put(id, selected + 1); var source = sources.get(selected);
            if (MiningSurface.regions(source.deposit()).stream().anyMatch(region -> bindings.miningColumns().getOrDefault(new ExtractionGeometryIndex.Chunk(region.chunkX(), region.chunkZ()), List.of()).stream()
                    .noneMatch(declaration -> declaration.owner() == owner && declaration.site().equals(source.deposit().site().id())))) return;
            if (soilReviewed.get(source.deposit().site().id()) != source
                    && state.jobs().values().stream().flatMap(job -> job.work().stream()).noneMatch(work -> work.site().equals(source.deposit().site().id()))
                    && source.surface().filter(value -> !value.loading().isEmpty()).isEmpty()) {
                soilReviewed.put(source.deposit().site().id(), source);
                soilReviews.put(id, new SoilReview(source, ask(owner, reply -> new PersistentExtraction.ReclassifySoil(source, reply)))); return;
            }
            if (source.deposit().cells().values().stream().noneMatch(cell -> cell.disposition() == ExtractionDeposit.Disposition.PRESENT)
                    || source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isPresent()) return;
            capture = new Capture(source);
            captures.put(id, capture);
            trace(level, owner, capture, "STARTED", "", 0L, 0L);
            captureReady(owner);
            return;
        }
        if (capture.ready()) resumeCapture(level, owner, state, capture);
    }
    void resumeCurrent(ServerLevel level, FrontierV3SecurityOwners.ExtractionHandle owner, FrontierV3PhysicalTransitionBudget budget) {
        var capture = captures.get(owner.owner.subject());
        if (capture == null || !capture.ready()) return;
        if (!budget.tryStart()) { captureReady(owner); return; }
        owner.state().ifPresent(state -> resumeCapture(level, owner, state, capture));
    }
    private void resumeCapture(ServerLevel level, FrontierV3SecurityOwners.ExtractionHandle owner, ExtractionOwnerState state, Capture capture) {
        var id = owner.owner.subject();
        if (capture.delivery != null) {
            if (capture.delivery.isCompletedExceptionally()) { discard(level, owner, capture, "OWNER_REPLY_FAILED"); return; }
            var receipt = capture.delivery.join();
            owner.published(new PersistentExtraction.Projection(receipt.state().revision(), receipt.state()));
            trace(level, owner, capture, receipt.accepted() ? "CAPTURED" : "DISCARDED",
                    receipt.accepted() ? "" : "OWNER_REFUSED", 0L, 0L);
            captures.remove(id);
            if (receipt.accepted()) bindings.signalEconomicReady(owner.owner, ready);
            return;
        }
        if (!capture.expected.equals(state.sources().get(capture.expected.deposit().site().id()))) {
            discard(level, owner, capture, "SOURCE_CHANGED");
            return;
        }
        if (capture.columns.stream().anyMatch(column -> !FrontierV3StoredTerrainInspection.coldReadable(level, new ChunkPos(column.x(), column.z())))) {
            discard(level, owner, capture, "NATIVE_COLUMNS_BUSY");
            return;
        }
        if (capture.column < capture.columns.size()) {
            var column = capture.columns.get(capture.column);
            if (capture.reading == null) {
                capture.readStartedNanos = System.nanoTime();
                capture.reading = FrontierV3StoredTerrainInspection.inspect(level, new ChunkPos(column.x(), column.z()))
                        .thenApply(snapshot -> new StoredRead(snapshot, System.nanoTime()));
                capture.reading.whenComplete((ignored, error) -> captureReady(owner));
                return;
            }
            var read = capture.reading.join();
            var snapshot = read.snapshot();
            trace(level, owner, capture, "READ", "", read.finishedNanos() - capture.readStartedNanos, System.nanoTime() - read.finishedNanos());
            capture.reading = null;
            if (!snapshot.current(level) || !snapshot.hasData()) {
                discard(level, owner, capture, snapshot.hasData() ? "STORED_READ_STALE" : "NO_SAVED_COLUMN");
                return;
            }
            capture.snapshots.put(column, snapshot);
            capture.images.put(column, new FrontierV3StoredMiningImage(bootstrap, snapshot.data().orElseThrow(), column));
            capture.column++;
            captureReady(owner);
            return;
        }
        int end = Math.min(capture.footprint.size(), capture.point + 16);
        while (capture.point < end) {
            var point = capture.footprint.get(capture.point++); var image = capture.images.get(new ExtractionGeometryIndex.Chunk(point.x() >> 4, point.z() >> 4));
            capture.observed.put(point, image.read(point)); if (image.foreign(point)) capture.foreign.add(point);
        }
        if (capture.point < capture.footprint.size()) { captureReady(owner); return; }
        if (capture.snapshots.values().stream().anyMatch(snapshot -> !snapshot.current(level))) {
            discard(level, owner, capture, "STORED_READ_STALE");
            return;
        }
        var observation = new ExtractionOwnerState.SourceCaptured(capture.expected, capture.observed, capture.foreign);
        capture.delivery = ask(owner, reply -> new PersistentExtraction.Capture(observation, reply), () -> captureReady(owner));
    }
    private void captureReady(FrontierV3SecurityOwners.ExtractionHandle owner) {
        bindings.economicCompletionReady(owner.owner);
        ready.run();
    }
    private void discard(ServerLevel level, FrontierV3SecurityOwners.ExtractionHandle owner, Capture capture, String reason) {
        trace(level, owner, capture, "DISCARDED", reason, 0L, 0L);
        captures.remove(owner.owner.subject());
    }
    private static void trace(ServerLevel level, FrontierV3SecurityOwners.ExtractionHandle owner, Capture capture,
            String phase, String reason, long readNanos, long readyWaitNanos) {
        var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        if (!ActivityTrace.enabled(scope)) return;
        ActivityTrace.record(scope, null, "mining-source-capture", ActivityTrace.Kind.DECISION, phase, reason,
                capture.expected.deposit().site().id().value(), level.getGameTime(), owner.state().orElseThrow().revision(), "COLD",
                Map.of("columnsRead", capture.column, "columns", capture.columns.size(), "pointsRead", capture.point,
                        "points", capture.footprint.size(), "readNanos", readNanos, "readyWaitNanos", readyWaitNanos));
    }
    CompletableFuture<CompoundTag> restore(ServerLevel level, ChunkPos column, CompoundTag raw, BiConsumer<BlockPosition, BlockState> edits) {
        var key = new ExtractionGeometryIndex.Chunk(column.x, column.z); var chain = CompletableFuture.completedFuture(raw);
        FrontierV3ChunkTrace.declarations(level, column, "RESTORE_MINING", bindings.miningColumns().getOrDefault(key, List.of()).size());
        for (var declaration : bindings.miningColumns().getOrDefault(key, List.of()))
            chain = chain.thenComposeAsync(image -> restore(level, declaration, new ExtractionRegion(declaration.site(), column.x, column.z), image, edits), FrontierV3StoredTerrainInspection.loadExecutor(level));
        return chain;
    }
    private CompletableFuture<CompoundTag> restore(ServerLevel level, FrontierV3SecurityOwners.MiningColumn declaration, ExtractionRegion region, CompoundTag raw, BiConsumer<BlockPosition, BlockState> edits) {
        var owner = declaration.owner();
        return ask(owner, reply -> new PersistentExtraction.BeginLoad(declaration.site(), region, reply)).thenComposeAsync(receipt -> {
            if (!receipt.accepted()) throw new IllegalStateException("mining source load lost its admitted source");
            var source = receipt.state().sources().get(declaration.site()); var surface = source.surface().orElseThrow();
            boolean owned = surface.saved().keySet().stream().anyMatch(region::contains);
            if (raw == null && owned) throw new IllegalStateException("saved mining source column disappeared");
            var image = owned ? new FrontierV3StoredMiningImage(bootstrap, raw, new ExtractionGeometryIndex.Chunk(region.chunkX(), region.chunkZ()), edits).project(source.deposit(), surface)
                    : new FrontierV3StoredMiningImage.Projection(raw, Map.of(), Map.of());
            var change = new ExtractionOwnerState.SourcePresented(source, region, image.presented(), image.conflicts());
            return ask(owner, reply -> new PersistentExtraction.Presented(change, reply)).thenComposeAsync(adopted -> {
                if (!adopted.accepted()) return restore(level, declaration, region, raw, edits);
                if (!image.conflicts().isEmpty()) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_MINING_SOURCE_CONFLICT site={} region={} blocks={}", declaration.site(), region, image.conflicts());
                return CompletableFuture.completedFuture(image.raw());
            }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
    }
}
