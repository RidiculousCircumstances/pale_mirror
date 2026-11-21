package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentCultivation;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Field-domain native source adapter. No stock authority, physical journal or
 * second canonical cycle; all accepted footprints belong to Cultivation. */
final class FrontierV3OwnedFieldSources {
    record Declaration(FrontierV3SecurityOwners.CultivationHandle owner, SubjectId site) { }
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    static final class Capture {
        final CultivationOwnerState expected;
        final SubjectId site;
        final List<ResourceFieldLayout.ChunkColumn> columns;
        final Map<ResourceFieldLayout.ChunkColumn, FrontierV3StoredTerrainInspection.Snapshot> snapshots = new HashMap<>();
        final Map<ResourceFieldLayout.ChunkColumn, FrontierV3StoredFieldImage> images = new HashMap<>();
        final Map<ResourceFieldLayout.CellId, ResourceFieldCycle.CellState> cells = new HashMap<>();
        int column, cell;
        CompletableFuture<FrontierV3StoredTerrainInspection.Snapshot> reading;
        CompletableFuture<PersistentCultivation.Receipt> delivery;
        Capture(CultivationOwnerState expected, SubjectId site) {
            this.expected = expected; this.site = site;
            columns = expected.fields().cycle(site).layout().occupiedChunks().stream().sorted(Comparator.comparingInt(ResourceFieldLayout.ChunkColumn::x).thenComparingInt(ResourceFieldLayout.ChunkColumn::z)).toList();
        }
        boolean current(CultivationOwnerState state) {
            // Job phase changes and another field's biology do not change the
            // native predecessor being read. Restart only for this field's
            // declaration, cycle or source image. Native write stamps and
            // unload checks still validate every captured column before use.
            return expected.owner().equals(state.owner())
                    && Objects.equals(expected.fields().declarations().get(site), state.fields().declarations().get(site))
                    && expected.fields().cycle(site).equals(state.fields().cycles().get(site))
                    && Objects.equals(expected.surfaces().get(site), state.surfaces().get(site));
        }
    }
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Capture> captures = new HashMap<>();
    private final Map<SubjectId, Integer> cursors = new HashMap<>();
    FrontierV3OwnedFieldSources(FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, Runnable ready) { this.bindings = bindings; this.system = system; this.ready = ready; }
    private CompletableFuture<PersistentCultivation.Receipt> ask(FrontierV3SecurityOwners.CultivationHandle owner,
            java.util.function.Function<org.apache.pekko.actor.typed.ActorRef<PersistentCultivation.Receipt>, PersistentCultivation.Command> request) {
        var future = AskPattern.<PersistentCultivation.Command, PersistentCultivation.Receipt>ask(owner.actor, request::apply, TIMEOUT, system.scheduler()).toCompletableFuture();
        future.whenComplete((ignored, error) -> bindings.signalEconomicReady(owner.owner, ready)); return future;
    }
    void advance(ServerLevel level, FrontierV3SecurityOwners.CultivationHandle owner) {
        var state = owner.state().orElse(null); if (state == null || state.fields().cycles().isEmpty()) return;
        var sites = state.fields().cycles().keySet().stream().sorted().toList(); int selected = Math.floorMod(cursors.getOrDefault(owner.owner.subject(), 0), sites.size());
        cursors.put(owner.owner.subject(), selected + 1); var site = sites.get(selected); var surface = state.surfaces().get(site); var cycle = state.fields().cycle(site);
        var capture = captures.get(site);
        if (capture != null && capture.delivery != null) {
            if (!capture.delivery.isDone()) return;
            var reply = capture.delivery.join(); owner.published(new PersistentCultivation.Projection(reply.state().revision(), reply.state())); captures.remove(site); return;
        }
        if (surface != null && (surface.cold() || !surface.loading().isEmpty())
                || state.jobs().values().stream().anyMatch(job -> job.site().equals(site) && job.work().filter(work -> work.execution().isPresent() || work.progress().running()).isPresent())
                || cycle.layout().occupiedChunks().stream().anyMatch(column -> !FrontierV3StoredTerrainInspection.unloaded(level, new ChunkPos(column.x(), column.z())))) {
            captures.remove(site); return;
        }
        if (capture == null || !capture.current(state)) { captures.put(site, new Capture(state, site)); bindings.signalEconomicReady(owner.owner, ready); return; }
        if (capture.column < capture.columns.size()) {
            var column = capture.columns.get(capture.column);
            if (capture.reading == null) {
                capture.reading = FrontierV3StoredTerrainInspection.inspect(level, new ChunkPos(column.x(), column.z()));
                capture.reading.whenComplete((ignored, error) -> bindings.signalEconomicReady(owner.owner, ready)); return;
            }
            if (!capture.reading.isDone()) return;
            var snapshot = capture.reading.join(); capture.reading = null;
            if (!snapshot.current(level) || !snapshot.hasData()) { captures.remove(site); return; }
            capture.snapshots.put(column, snapshot); capture.images.put(column, new FrontierV3StoredFieldImage(snapshot.data().orElseThrow(), column)); capture.column++; bindings.signalEconomicReady(owner.owner, ready); return;
        }
        // Bounded observations; decoding one section is shared across its cells.
        int end = Math.min(cycle.layout().cells().size(), capture.cell + 16);
        while (capture.cell < end) {
            var cell = cycle.layout().cells().get(capture.cell++); var before = cycle.cell(cell.id());
            var actual = capture.images.get(ResourceFieldPhysicalSurface.chunkOf(cell)).read(state.fields().declarations().get(site).kind(), cell);
            var observed = actual.map(value -> new ResourceFieldCycle.CellState(value.soil(), value.crop(), value.growthStage(), before.accounted(), before.yielded(), before.workAccessBlocked()))
                    .orElseGet(() -> new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.OBSTRUCTED, ResourceFieldCycle.Crop.OBSTRUCTED, 0, before.accounted(), before.yielded(), before.workAccessBlocked()));
            capture.cells.put(cell.id(), observed);
        }
        if (capture.cell < cycle.layout().cells().size()) { bindings.signalEconomicReady(owner.owner, ready); return; }
        if (capture.snapshots.values().stream().anyMatch(snapshot -> !snapshot.current(level))) { captures.remove(site); return; }
        var change = new CultivationOwnerState.SurfaceCaptured(state.revision(), site, capture.cells);
        capture.delivery = ask(owner, reply -> new PersistentCultivation.ObserveSurface(change, reply));
    }
    boolean blocksNativeGrowth(ServerLevel level, net.minecraft.core.BlockPos position) {
        var key = new ResourceFieldLayout.ChunkColumn(position.getX() >> 4, position.getZ() >> 4);
        for (var declaration : bindings.fieldColumns().getOrDefault(key, List.of())) {
            var state = declaration.owner().state().orElse(null); if (state == null) continue;
            var cycle = state.fields().cycle(declaration.site()); var cell = cycle.layout().cropAt(new BlockPosition(position.getX(), position.getY(), position.getZ())).orElse(null);
            if (cell == null || cycle.cell(cell.id()).crop() != ResourceFieldCycle.Crop.GROWING) continue;
            var source = state.surfaces().get(declaration.site()); var saved = source == null ? null : source.saved().get(cell.id()); if (saved == null) continue;
            var actual = FrontierV3ResourceFieldObservation.read(level, state.fields().declarations().get(declaration.site()).kind(), cell, "owned-field-random-growth");
            if (actual instanceof FrontierV3ResourceFieldObservation.Owned value && value.condition().equalsOrGrowsFrom(saved)) return true;
        }
        return false;
    }
    CompletableFuture<CompoundTag> restore(ServerLevel level, ChunkPos column, CompoundTag raw) {
        var key = new ResourceFieldLayout.ChunkColumn(column.x, column.z);
        var declarations = bindings.fieldColumns().getOrDefault(key, List.of());
        var chain = CompletableFuture.completedFuture(raw);
        for (var declaration : declarations) chain = chain.thenComposeAsync(image -> restore(level, declaration, key, image), FrontierV3StoredTerrainInspection.loadExecutor(level));
        return chain;
    }
    private CompletableFuture<CompoundTag> restore(ServerLevel level, Declaration declaration, ResourceFieldLayout.ChunkColumn column, CompoundTag raw) {
        var owner = declaration.owner();
        return ask(owner, reply -> new PersistentCultivation.BeginSurfaceLoad(declaration.site(), column, reply)).thenComposeAsync(receipt -> {
            var state = receipt.state(); var surface = state.surfaces().get(declaration.site());
            if (surface == null) throw new IllegalStateException("field source load lost its capture exclusion");
            var cycle = state.fields().cycle(declaration.site());
            boolean owned = cycle.layout().cellsIn(column).stream().anyMatch(cell -> surface.saved().containsKey(cell.id()));
            if (raw == null && owned) throw new IllegalStateException("saved field source column disappeared");
            var image = owned ? new FrontierV3StoredFieldImage(raw, column).project(state.fields().declarations().get(declaration.site()).kind(), cycle, surface)
                    : new FrontierV3StoredFieldImage.Projection(raw, Map.of(), Set.of());
            var change = new CultivationOwnerState.SurfacePresented(declaration.site(), surface, column, image.presented(), image.conflicts());
            return ask(owner, reply -> new PersistentCultivation.SurfacePresented(change, reply)).thenComposeAsync(adopted -> {
                if (!adopted.accepted()) return restore(level, declaration, column, raw); // Another column/owner consequence changed the retained image.
                if (!image.conflicts().isEmpty()) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_FIELD_SOURCE_CONFLICT site={} column={} cells={}", declaration.site(), column, image.conflicts());
                return CompletableFuture.completedFuture(image.raw());
            }, FrontierV3StoredTerrainInspection.loadExecutor(level));
        }, FrontierV3StoredTerrainInspection.loadExecutor(level));
    }
}
