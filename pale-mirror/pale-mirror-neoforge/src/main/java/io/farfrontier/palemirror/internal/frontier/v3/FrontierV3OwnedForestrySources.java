package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ForestryOwnerState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ForestrySurface;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentForestry;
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

/** Bounded saved-source observation and before-exposure presentation. This
 * adapter never loads a tree, issues stock, or interprets another domain's job. */
final class FrontierV3OwnedForestrySources {
    private static final class Capture {
        final ForestryOwnerState.Source expected;
        final List<ForestRegion> columns;
        final Map<ForestRegion, FrontierV3StoredTerrainInspection.Snapshot> snapshots = new HashMap<>();
        final Map<ForestRegion, FrontierV3StoredForestryImage> images = new HashMap<>();
        final Set<Integer> foreign = new HashSet<>();
        final Map<Integer, BlockExtraction.Block> logs = new HashMap<>();
        CompletableFuture<FrontierV3StoredTerrainInspection.Snapshot> reading;
        CompletableFuture<PersistentForestry.Receipt> delivery;
        int column, log;
        Capture(ForestryOwnerState.Source source) { expected = source; columns = source.tree().declaration().footprint().stream().sorted().toList(); }
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Capture> captures = new HashMap<>();
    private final Map<SubjectId, Integer> cursors = new HashMap<>();
    private final Map<SubjectId, Long> tended = new HashMap<>();
    private final FrontierV3TreeSaplings saplings = new FrontierV3TreeSaplings();
    FrontierV3OwnedForestrySources(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.system = system; this.ready = ready;
    }
    private CompletableFuture<PersistentForestry.Receipt> ask(FrontierV3SecurityOwners.ForestryHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentForestry.Receipt>, PersistentForestry.Command> request) {
        var future = AskPattern.<PersistentForestry.Command, PersistentForestry.Receipt>ask(owner.actor, request::apply, Duration.ofSeconds(5), system.scheduler()).toCompletableFuture();
        future.whenComplete((ignored, error) -> bindings.signalEconomicReady(owner.owner, ready)); return future;
    }
    void advance(ServerLevel level, FrontierV3SecurityOwners.ForestryHandle owner) {
        var state = owner.state().orElse(null); if (state == null || state.sources().isEmpty()) return;
        var id = owner.owner.subject(); var capture = captures.get(id);
        if (capture != null && capture.delivery != null) {
            if (!capture.delivery.isDone()) return;
            if (capture.delivery.isCompletedExceptionally()) { captures.remove(id); return; }
            var receipt = capture.delivery.join(); owner.published(new PersistentForestry.Projection(receipt.state().revision(), receipt.state())); captures.remove(id); return;
        }
        if (capture == null) {
            var growth = state.regrowth(level.getGameTime());
            if (growth.isPresent()) {
                var grown = new Capture(growth.orElseThrow().expected());
                grown.delivery = ask(owner, reply -> new PersistentForestry.Grow(growth.orElseThrow(), reply));
                captures.put(id, grown); return;
            }
            if (level.getGameTime() - tended.getOrDefault(id, -20L) >= 20) {
                tended.put(id, level.getGameTime());
                var change = saplings.tend(level, state);
                if (change.isPresent()) {
                    var kept = new Capture(change.orElseThrow().source());
                    kept.delivery = ask(owner, reply -> new PersistentForestry.Tend(change.orElseThrow().change(), reply));
                    captures.put(id, kept); return;
                }
            }
            var sources = state.sources().values().stream().sorted(Comparator.comparing(value -> value.tree().declaration().id())).toList();
            int selected = Math.floorMod(cursors.getOrDefault(id, 0), sources.size()); cursors.put(id, selected + 1); var source = sources.get(selected);
            if (source.tree().declaration().footprint().stream().anyMatch(column -> bindings.forestColumns().getOrDefault(column, List.of()).stream()
                    .noneMatch(declaration -> declaration.owner() == owner && declaration.tree().equals(source.tree().reference())))) return;
            // A felled site waiting for its sapling needs its saved image back after a visit by a player.
            // An open grove place needs it once before anything is planted there.
            if (source.tree().remaining() == 0 && source.ripeAt().isEmpty() && (!source.tree().declaration().inGrove() || source.surface().isPresent()) || source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isPresent()) return;
            captures.put(id, new Capture(source)); bindings.signalEconomicReady(owner.owner, ready); return;
        }
        if (!capture.expected.equals(state.sources().get(capture.expected.tree().declaration().id())) || capture.columns.stream().anyMatch(column ->
                !FrontierV3StoredTerrainInspection.coldReadable(level, new ChunkPos(column.x(), column.z())))) { captures.remove(id); return; }
        if (capture.column < capture.columns.size()) {
            var column = capture.columns.get(capture.column);
            if (capture.reading == null) {
                capture.reading = FrontierV3StoredTerrainInspection.inspect(level, new ChunkPos(column.x(), column.z())); capture.reading.whenComplete((ignored, error) -> bindings.signalEconomicReady(owner.owner, ready)); return;
            }
            if (!capture.reading.isDone()) return;
            var snapshot = capture.reading.join(); capture.reading = null;
            if (!snapshot.current(level) || !snapshot.hasData()) { captures.remove(id); return; }
            var image = new FrontierV3StoredForestryImage(snapshot.data().orElseThrow(), column); var tree = capture.expected.tree().declaration();
            var known = image.foreignFabric(bootstrap, tree);
            if (known.isEmpty()) { captures.remove(id); return; } var fabric = known.orElseThrow();
            for (int log = 0; log < tree.logs().size(); log++) {
                var position = tree.logs().position(tree.origin(), log);
                if (fabric.contains(new net.minecraft.core.BlockPos(position.x(), position.y(), position.z()))) capture.foreign.add(log);
            }
            capture.snapshots.put(column, snapshot); capture.images.put(column, image); capture.column++; bindings.signalEconomicReady(owner.owner, ready); return;
        }
        var tree = capture.expected.tree().declaration(); int end = Math.min(tree.logs().size(), capture.log + 16);
        while (capture.log < end) {
            int log = capture.log++; var region = ForestRegion.containing(tree.logs().position(tree.origin(), log)); capture.logs.put(log, capture.images.get(region).read(tree, log));
        }
        if (capture.log < tree.logs().size()) { bindings.signalEconomicReady(owner.owner, ready); return; }
        if (capture.snapshots.values().stream().anyMatch(snapshot -> !snapshot.current(level))) { captures.remove(id); return; }
        var observation = new ForestryOwnerState.SourceCaptured(capture.expected, capture.logs, capture.foreign);
        capture.delivery = ask(owner, reply -> new PersistentForestry.Capture(observation, reply));
    }
    private java.util.stream.Stream<ForestryOwnerState.Source> replanted(BlockPosition near, int reach) {
        var columns = new HashSet<ForestRegion>();
        for (int x = -reach; x <= reach; x += Math.max(1, reach)) for (int z = -reach; z <= reach; z += Math.max(1, reach)) columns.add(ForestRegion.containing(near.offset(x, 0, z)));
        return columns.stream().flatMap(column -> bindings.forestColumns().getOrDefault(column, List.of()).stream()).distinct()
                .flatMap(declaration -> declaration.owner().state().map(state -> state.sources().get(declaration.tree().id())).stream())
                .filter(source -> source.ripeAt().isPresent()).distinct();
    }
    /** A sapling of the settlement keeps the settlement's time, near a player and away from one. Bone meal ends the wait. */
    boolean ownsSapling(net.minecraft.core.BlockPos position, long tick, boolean fertilized) {
        var at = new BlockPosition(position.getX(), position.getY(), position.getZ());
        var source = replanted(at, 0).filter(value -> value.tree().declaration().roots().contains(
                value.tree().declaration().logs().indexOf(value.tree().declaration().origin(), at))).findFirst();
        if (source.isPresent() && fertilized) saplings.fertilized(source.orElseThrow().tree().declaration().id(), tick);
        return source.isPresent();
    }
    /** The woodcutter already took what this crown drops. */
    boolean gatheredCrown(net.minecraft.core.BlockPos position, String leaves, long tick) {
        var growth = bootstrap.ruleset().forestry().replanting(); if (growth.isEmpty()) return false;
        var at = new BlockPosition(position.getX(), position.getY(), position.getZ());
        return replanted(at, 6).anyMatch(source -> {
            var tree = source.tree().declaration();
            if (!(tree.species() + "_leaves").equals(leaves) || source.ripeAt().orElseThrow() - growth.orElseThrow().growthTicks() + 24_000 < tick) return false;
            for (int log = 0; log < tree.logs().size(); log++) {
                var point = tree.logs().position(tree.origin(), log);
                if (Math.abs(point.x() - at.x()) + Math.abs(point.y() - at.y()) + Math.abs(point.z() - at.z()) <= 6) return true;
            }
            return false;
        });
    }
    CompletableFuture<CompoundTag> restore(ServerLevel level, ChunkPos column, CompoundTag raw, BiConsumer<BlockPosition, BlockState> edits) {
        var key = new ForestRegion(column.x, column.z); var chain = CompletableFuture.completedFuture(raw);
        FrontierV3ChunkTrace.declarations(level, column, "RESTORE_FOREST", bindings.forestColumns().getOrDefault(key, List.of()).size());
        for (var declaration : bindings.forestColumns().getOrDefault(key, List.of()))
            chain = chain.thenComposeAsync(image -> restore(level, declaration, key, image, edits), FrontierV3StoredTerrainInspection.loadExecutor(level));
        return chain;
    }
    private CompletableFuture<CompoundTag> restore(ServerLevel level, FrontierV3SecurityOwners.ForestryColumn declaration, ForestRegion column, CompoundTag raw, BiConsumer<BlockPosition, BlockState> edits) {
        var owner = declaration.owner();
        var current = owner.state().map(state -> state.sources().get(declaration.tree().id())).orElse(null);
        if (current != null && current.tree().reference().equals(declaration.tree())
                && current.tree().remaining() == 0 && current.ripeAt().isEmpty() && !current.tree().declaration().inGrove() && alreadyPresented(current, column, raw))
            return CompletableFuture.completedFuture(raw);
        return ask(owner, reply -> new PersistentForestry.BeginLoad(declaration.tree(), column, reply)).thenComposeAsync(receipt -> {
            if (!receipt.accepted()) throw new IllegalStateException("forest source load lost its admitted generation");
            var source = receipt.state().sources().get(declaration.tree().id()); var surface = source.surface().orElseThrow();
            boolean owned = surface.saved().keySet().stream().anyMatch(log -> ForestRegion.containing(source.tree().declaration().logs().position(source.tree().declaration().origin(), log)).equals(column));
            if (raw == null && owned) throw new IllegalStateException("saved forest source column disappeared");
            var image = owned ? new FrontierV3StoredForestryImage(raw, column, edits).project(source.tree(), surface) : new FrontierV3StoredForestryImage.Projection(raw, Map.of(), Set.of());
            var change = new ForestryOwnerState.SourcePresented(source, column, image.presented(), image.conflicts());
            return ask(owner, reply -> new PersistentForestry.Presented(change, reply)).thenComposeAsync(adopted -> {
                if (!adopted.accepted()) return restore(level, declaration, column, raw, edits);
                if (!image.conflicts().isEmpty()) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_FOREST_SOURCE_CONFLICT tree={} column={} logs={}", declaration.tree(), column, image.conflicts());
                return CompletableFuture.completedFuture(image.raw());
            }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
    }
    private static boolean alreadyPresented(ForestryOwnerState.Source source, ForestRegion column, CompoundTag raw) {
        var surface = source.surface().orElse(null);
        if (surface == null) return true;
        if (surface.loading().contains(column)) return false;
        var tree = source.tree().declaration();
        var image = raw == null ? null : new FrontierV3StoredForestryImage(raw, column);
        for (var log : surface.saved().entrySet()) {
            if (!ForestRegion.containing(tree.logs().position(tree.origin(), log.getKey())).equals(column)) continue;
            if (!ForestrySurface.AIR.equals(log.getValue()) || image == null
                    || !ForestrySurface.AIR.equals(image.read(tree, log.getKey()))) return false;
        }
        return true;
    }

}
