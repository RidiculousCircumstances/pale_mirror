package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

/** Derived geometry and immutable generation provenance; no engine, domain command or file WAL.
 * Resident authority/resources come from their persistent owners, never this geometry carrier. */
final class FrontierV3ResidentWorldContent {
    private final FrontierBootstrap bootstrap;
    private volatile FrontierWorldState geometry;
    private final RegionalBlockMap<GrayboxCell> fabric;
    private final Map<LevelChunk, Boolean> admitted = new WeakHashMap<>();
    private final LinkedHashSet<BlockPosition> dirty = new LinkedHashSet<>();
    private final Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Seen> seen = new HashMap<>();
    private Iterator<BlockPosition> demandCursor = Collections.emptyIterator();
    private int actorCursor;
    private long observedAt = Long.MIN_VALUE;
    private record Seen(BodyPosition position, java.lang.ref.WeakReference<LevelChunk> chunk) { }
    private static final int MAX_PENDING = 8192;

    FrontierV3ResidentWorldContent(FrontierV3WorldGenesis.Prepared genesis) {
        bootstrap = genesis.bootstrap();
        if (!bootstrap.hive().seedNests().isEmpty() || !bootstrap.hive().bioforms().isEmpty())
            throw new IllegalArgumentException("resident-only world cannot declare an active hive");
        geometry = FrontierWorldState.initial(bootstrap, genesis.forest());
        fabric = RegionalBlockMap.copyOf(FrontierGrayboxPlan.compileInitialSettlementFabric(bootstrap).cells());
    }
    FrontierWorldState geometry() { return geometry; }
    void observe(ServerLevel level, Collection<FrontierV3ResidentOwners.ResidentHandle> residents, FrontierV3ResidentEnvironment environment) {
        // Ready callbacks reuse this native tick's observation allowance.
        if (observedAt == level.getGameTime()) return;
        observedAt = level.getGameTime();
        if (!demandCursor.hasNext()) demandCursor = FrontierV3ResidentNavigation.knowledgeDemands(environment).iterator();
        for (int i = 0; i < 125 && demandCursor.hasNext() && dirty.size() < MAX_PENDING; i++) enqueue(demandCursor.next());
        var roster = List.copyOf(residents);
        for (int i = 0; i < Math.min(8, roster.size()); i++) {
            actorCursor = Math.floorMod(actorCursor, roster.size()); var resident = roster.get(actorCursor++);
            var body = resident.bodyView().map(value -> value.state().body()).orElse(null); if (body == null) continue;
            var position = body.location().body();
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), resident.declaration().id()));
            if (entity instanceof net.minecraft.world.entity.Mob mob && mob.isAlive()
                    && FrontierV3ActorBodyRecognition.recorded(level, body, mob)) {
                var p = mob.blockPosition(); position = new BodyPosition(p.getX(), p.getY(), p.getZ());
            }
            var chunk = level.getChunkSource().getChunkNow(position.x() >> 4, position.z() >> 4);
            var prior = seen.get(resident.declaration().id());
            if (chunk == null || prior != null && prior.position().equals(position) && prior.chunk().get() == chunk) continue;
            int radius = Math.max(2, body.location().navigationProfile().footprintRadius() + 1);
            int top = body.location().navigationProfile().bodyLayers() + 1;
            if (dirty.size() + (radius * 2 + 1) * (radius * 2 + 1) * (top + 3) > MAX_PENDING) break;
            for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) for (int y = -2; y <= top; y++)
                enqueue(new BlockPosition(position.x() + x, position.y() + y, position.z() + z));
            seen.put(resident.declaration().id(), new Seen(position, new java.lang.ref.WeakReference<>(chunk)));
        }
        var batch = dirty.stream().limit(125).toList();
        for (var p : batch) { dirty.remove(p); dirty.add(p); }
        var observations = FrontierV3NavigationObservation.captureAvailable(batch,
                p -> level.getChunkSource().getChunkNow(p.x() >> 4, p.z() >> 4) != null,
                p -> presentationReady(level, new ChunkPos(p.x() >> 4, p.z() >> 4)), p -> FrontierV3NavigationShapes.capture(level, p));
        if (observations.isEmpty()) return;
        publish(environment, observations); dirty.removeAll(observations.keySet());
    }
    private void enqueue(BlockPosition position) { if (bootstrap.bounds().contains(position) && dirty.size() < MAX_PENDING) dirty.add(position); }
    void changed(FrontierV3ResidentEnvironment environment, BlockPos position) {
        var unknown = new LinkedHashMap<BlockPosition, NavigationObservation>();
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            var p = new BlockPosition(position.getX() + x, position.getY() + y, position.getZ() + z);
            if (bootstrap.bounds().contains(p)) { enqueue(p); unknown.put(p, NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)); }
        }
        if (!unknown.isEmpty()) publish(environment, unknown);
    }
    private void publish(FrontierV3ResidentEnvironment environment, Map<BlockPosition, NavigationObservation> observations) {
        var before = geometry.navigationGeometry(); var after = before.observe(before.revision(), observations);
        if (after != before) {
            geometry = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(after));
            FrontierV3ResidentNavigation.geometryObserved(environment, observations.keySet());
        } else {
            var confirmed = observations.entrySet().stream().filter(entry -> entry.getValue().cell().isPresent())
                    .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
            if (!confirmed.isEmpty()) FrontierV3ResidentNavigation.geometryObserved(environment, confirmed);
        }
    }
    /** Receipt validation is independent of subsequent player block changes. Never force-load. */
    boolean presentationReady(ServerLevel level, ChunkPos column) {
        var chunk = level.getChunkSource().getChunkNow(column.x, column.z);
        if (chunk == null) return false;
        if (admitted.containsKey(chunk)) return true;
        var expected = fabric.in(new Region(column.x, column.z));
        if (!expected.isEmpty()) {
            var receipt = FrontierV3GeneratedStructures.loaded(level, new BlockPos(column.getMinBlockX(), 0, column.getMinBlockZ())).orElse(null);
            if (receipt == null) return false;
            FrontierV3GenerationConfiguration.require(bootstrap, receipt.seed(), receipt.configuration());
            if (receipt.cells().size() != expected.size() || expected.entrySet().stream().anyMatch(entry -> {
                var p = entry.getKey(); return !entry.getValue().equals(receipt.cells().get(new BlockPos(p.x(), p.y(), p.z())));
            })) throw new IllegalStateException("generated settlement fabric differs from its declared genesis");
        }
        admitted.put(chunk, Boolean.TRUE); return true;
    }
}
