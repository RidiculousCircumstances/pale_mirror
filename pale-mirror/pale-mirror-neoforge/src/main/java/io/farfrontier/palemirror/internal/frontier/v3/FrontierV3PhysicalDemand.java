package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/** Read-only ordinary-player or explicit diagnostic-area demand gate for physical effects that mutate the loaded world. */
final class FrontierV3PhysicalDemand {
    static final int EFFECT_RADIUS_BLOCKS = 64;
    /**
     * Read-only presentation envelope for an exact container surface.  It is wider than the
     * physical interaction radius: a player can make a surface present without becoming an
     * eligible physical interaction observer.  Neither value grants custody.
     */
    static final int PRESENTATION_RADIUS_BLOCKS = 96;

    private FrontierV3PhysicalDemand() { }

    /** Current network tracking includes chunks waiting for presentation, unlike sent-chunk queries. */
    static boolean presentationRequested(ServerLevel level, BlockPos position) {
        return FrontierV3LoadedWorld.ready(level, position) && (FrontierV3HotRegion.requested(level, position.getX() >> 4, position.getZ() >> 4)
                || ordinaryPlayers(level).anyMatch(player -> player.getChunkTrackingView().contains(position.getX() >> 4, position.getZ() >> 4)));
    }

    /** Bounded by player tracking views and the one capped diagnostic area. */
    static void forEachRequestedChunk(ServerLevel level, java.util.function.Consumer<net.minecraft.world.level.ChunkPos> consumer) {
        var seen = new java.util.HashSet<net.minecraft.world.level.ChunkPos>();
        FrontierV3HotRegion.forEachRequestedChunk(level, chunk -> { if(seen.add(chunk)) consumer.accept(chunk); });
        ordinaryPlayers(level).forEach(player -> player.getChunkTrackingView().forEach(chunk -> {
            if (seen.add(chunk)) consumer.accept(chunk);
        }));
    }

    private static java.util.stream.Stream<net.minecraft.server.level.ServerPlayer> ordinaryPlayers(ServerLevel level) {
        return level.players().stream().filter(player -> !player.isSpectator()
                && !"test-mock-player".equals(player.getGameProfile().getName()));
    }

    static boolean exists(ServerLevel level, BlockPos position) {
        return readiness(level, position).runnable();
    }

    /**
     * Read-only explanation of the ordinary-player gate.  Executors use the same value that an
     * operator sees; reading this value cannot load a chunk or turn demand on.
     */
    static Readiness readiness(ServerLevel level, BlockPos position) {
        boolean loaded = FrontierV3LoadedWorld.ready(level, position);
        List<net.minecraft.server.level.ServerPlayer> ordinaryPlayers = ordinaryPlayers(level).toList();
        int eligibleObservers = (int) ordinaryPlayers.stream()
                .filter(player -> player.blockPosition().closerThan(position, EFFECT_RADIUS_BLOCKS)).count();
        int presentationObservers = (int) ordinaryPlayers.stream()
                .filter(player -> player.blockPosition().closerThan(position, PRESENTATION_RADIUS_BLOCKS)).count();
        boolean diagnostic=FrontierV3HotRegion.activeAt(level,position.getX() >> 4,position.getZ() >> 4);
        return new Readiness(loaded, eligibleObservers > 0, presentationObservers > 0 || diagnostic, eligibleObservers, presentationObservers, diagnostic);
    }

    record Readiness(boolean chunkLoaded, boolean ordinaryPlayerNearby, boolean presentationDemand,
                     int eligibleObserverCount, int presentationObserverCount, boolean diagnosticHot) {
        boolean runnable() { return chunkLoaded && (ordinaryPlayerNearby || diagnosticHot); }
    }
}
