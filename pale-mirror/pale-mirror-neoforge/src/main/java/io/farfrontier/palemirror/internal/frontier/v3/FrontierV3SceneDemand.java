package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Comparator;
import java.util.function.Function;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only aggregate of ordinary observers and explicit operator HOT demand for one ready scene anchor.
 *
 * <p>This is deliberately neither a lease nor canonical state. It gives physical scene
 * executors one stable answer to the only question player presence may answer: whether the
 * existing canonical owner is currently eligible to use its already-admitted HOT authority.
 * Diagnostic demand remains distinct from player identities and grants no canonical custody.
 * Individual observers are never projected into members, schedules, progress or lease IDs.</p>
 */
final class FrontierV3SceneDemand {
    static final int RADIUS_BLOCKS = 96;

    private FrontierV3SceneDemand() { }

    /** Native residency follows the continuous feet position, even when its
     * supporting contact lies on the closed edge of the neighbouring cell. */
    static BlockPosition presentationPosition(io.farfrontier.palemirror.frontier.v3.model.ActorLocation location) {
        return location.departurePose().map(pose -> {
            var contact = pose.contact();
            return new BlockPosition((int) Math.floor(contact.x()), (int) Math.floor(contact.feetY()), (int) Math.floor(contact.z()));
        }).orElseGet(() -> new BlockPosition(location.body().x(), location.body().y(), location.body().z()));
    }

    static Snapshot observe(ServerLevel level, io.farfrontier.palemirror.frontier.v3.model.ActorLocation location) {
        return observe(level, presentationPosition(location));
    }

    static Snapshot observe(ServerLevel level, BlockPosition anchor) {
        Objects.requireNonNull(level, "scene demand level");
        Objects.requireNonNull(anchor, "scene demand anchor");
        BlockPos position = new BlockPos(anchor.x(), anchor.y(), anchor.z());
        if (!FrontierV3LoadedWorld.ready(level, position)) return Snapshot.unloaded();
        LinkedHashSet<UUID> observers = level.players().stream()
                .filter(player -> !player.isSpectator())
                .filter(player -> player.blockPosition().closerThan(position, RADIUS_BLOCKS))
                .map(net.minecraft.world.entity.player.Player::getUUID)
                .sorted(Comparator.comparing(UUID::toString))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        return new Snapshot(true, observers, FrontierV3HotRegion.activeAt(level, position.getX() >> 4, position.getZ() >> 4));
    }

    /**
     * Read-only safety-distance query for a retained body set.  This deliberately lives beside
     * aggregate scene demand so individual scene executors cannot reintroduce their own player
     * scans, radii or spectator policy while deciding whether a shared HOT lease may drain.
     */
    static boolean observerWithin(ServerLevel level, List<BlockPos> positions, int radiusBlocks) {
        Objects.requireNonNull(level, "scene observer level");
        List<BlockPos> retainedPositions = List.copyOf(Objects.requireNonNull(positions, "scene observer positions"));
        if (radiusBlocks < 1 || retainedPositions.isEmpty()) return false;
        return retainedPositions.stream().anyMatch(position -> FrontierV3HotRegion.activeAt(level,position.getX() >> 4,position.getZ() >> 4))
                || level.players().stream().filter(player -> !player.isSpectator())
                .anyMatch(player -> retainedPositions.stream().anyMatch(position -> player.blockPosition().closerThan(position, radiusBlocks)));
    }

    /** A native unload stores the whole entity column, so protect its nearest edge, not one NPC. */
    static boolean observerWithinColumn(ServerLevel level, net.minecraft.world.level.ChunkPos column, int radiusBlocks) {
        return FrontierV3HotRegion.activeAt(level,column.x,column.z) || level.players().stream().filter(player -> !player.isSpectator()).anyMatch(player -> {
            double x = Math.clamp(player.getX(), column.getMinBlockX(), column.getMinBlockX() + 16.0);
            double z = Math.clamp(player.getZ(), column.getMinBlockZ(), column.getMinBlockZ() + 16.0);
            double dx = player.getX() - x, dz = player.getZ() - z;
            return dx * dx + dz * dz <= (double) radiusBlocks * radiusBlocks;
        });
    }

    /** Filters the whole inventory before the service owner selects a turn. */
    static <Candidate> List<Candidate> demandedCandidates(ServerLevel level, List<Candidate> candidates,
                                                         Function<Candidate, BlockPosition> demandAnchor) {
        Objects.requireNonNull(level, "scene demand level");
        Objects.requireNonNull(candidates, "scene candidates");
        Objects.requireNonNull(demandAnchor, "scene demand anchor");
        return candidates.stream().filter(candidate -> {
            BlockPosition anchor = Objects.requireNonNull(demandAnchor.apply(candidate), "candidate demand anchor");
            return FrontierV3ServerLifecycle.chunkPresentationReady(level, new net.minecraft.world.level.ChunkPos(anchor.x() >> 4, anchor.z() >> 4)) && observe(level, anchor).active();
        }).toList();
    }

    /** Build read-only candidate facts only when some ordinary observer can demand
     * a new scene. Existing leases run/drain through the scheduler independently. */
    static <Candidate> List<Candidate> demandedCandidates(ServerLevel level,
            java.util.function.Supplier<List<Candidate>> candidates, Function<Candidate, BlockPosition> demandAnchor) {
        Objects.requireNonNull(level, "scene demand level"); Objects.requireNonNull(candidates, "scene candidates");
        Objects.requireNonNull(demandAnchor, "scene demand anchor");
        if (!FrontierV3HotRegion.hasDemand(level) && level.players().stream().noneMatch(player -> !player.isSpectator())) return List.of();
        return demandedCandidates(level, candidates.get(), demandAnchor);
    }

    /** Immutable bounded input to HOT admission and drain policy; it grants no ownership. */
    record Snapshot(boolean chunkLoaded, Set<UUID> observerIds, boolean diagnosticHot) {
        Snapshot {
            observerIds = Set.copyOf(Objects.requireNonNull(observerIds, "scene observer IDs"));
            if (observerIds.size() > 256) throw new IllegalArgumentException("scene observer demand exceeds bounded input");
        }

        static Snapshot unloaded() { return new Snapshot(false, Set.of(), false); }
        boolean active() { return chunkLoaded && (!observerIds.isEmpty() || diagnosticHot); }
    }
}
