package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Shared bounded block projection. Never re-evaluates loot, force-loads or overwrites foreign facts. */
final class FrontierV3WorksiteProjection {
    private static final Map<ServerLevel, FrontierV3PendingProjection> QUEUES = new WeakHashMap<>();
    private record PreparedWindow(List<FrontierV3WorksiteBlockWitness> writes) { }
    private static final int MAX_PREPARING_WINDOWS = 4;
    private static final Map<ServerLevel, List<PreparedWindow>> PREPARING = new WeakHashMap<>();
    private static final Map<ServerLevel, Progress> PROGRESS = new WeakHashMap<>();
    private static final class Progress {
        long turns, admissionWaits, durabilityWaits, probes, prepared, applied, settled;
        private final LinkedHashMap<Long, ProbeProgress> chunks = new LinkedHashMap<>();
        void probe(WorksiteBlock cell, String outcome) {
            long key = chunk(cell); var prior = chunks.remove(key);
            chunks.put(key, new ProbeProgress((prior == null ? 0 : prior.probes()) + (outcome.equals("consumed") ? 1 : 0), cell, outcome));
            if (chunks.size() > 256) chunks.remove(chunks.keySet().iterator().next());
        }
        String json() {
            return "{\"turns\":" + turns + ",\"admissionWaits\":" + admissionWaits
                    + ",\"durabilityWaits\":" + durabilityWaits + ",\"probes\":" + probes
                    + ",\"prepared\":" + prepared + ",\"applied\":" + applied + ",\"settled\":" + settled + "}";
        }
    }
    private record ProbeProgress(long probes, WorksiteBlock cell, String outcome) { }
    static String progressDiagnostic(ServerLevel level, net.minecraft.world.level.ChunkPos chunk) {
        var progress = PROGRESS.get(level);
        if (progress == null) return "null";
        var sample = progress.chunks.get(chunk.toLong());
        return progress.json().replace("}", ",\"chunkProbe\":" + (sample == null ? "null" :
                "{\"probes\":" + sample.probes() + ",\"position\":\"" + sample.cell().position()
                        + "\",\"revision\":" + sample.cell().revision() + ",\"outcome\":\"" + sample.outcome() + "\"}") + "}");
    }
    private record Availability(net.minecraft.world.level.chunk.LevelChunk chunk, boolean ticking) { }
    private FrontierV3WorksiteProjection() { }
    static void forget(ServerLevel level) { QUEUES.remove(level); PREPARING.remove(level); PROGRESS.remove(level); }
    private static FrontierV3PendingProjection queue(ServerLevel level, FrontierWorldState state) {
        var queue = QUEUES.computeIfAbsent(level, ignored -> new FrontierV3PendingProjection());
        queue.update(FrontierV3WorksiteRegistry.currentChunks(state));
        return queue;
    }
    static boolean requested(ServerLevel level, int chunkX, int chunkZ) {
        return FrontierV3HotRegion.requested(level,chunkX,chunkZ) || level.players().stream().anyMatch(player -> player.getChunkTrackingView().contains(chunkX, chunkZ));
    }
    static int pending(ServerLevel level, FrontierWorldState state, net.minecraft.world.level.ChunkPos chunk) {
        return queue(level, state).pending(chunk.toLong());
    }
    private static long chunk(WorksiteBlock block) {
        return net.minecraft.world.level.ChunkPos.asLong(block.position().x() >> 4, block.position().z() >> 4);
    }

    /** Same metadata-only boundary for projection and an unloaded region's proven withdrawal. */
    static FrontierV3WorksiteBlockWitness alignDeclaration(FrontierV3GrayboxLedger ledger,
            FrontierWorldState state, WorksiteBlock current) {
        var prior = ledger.worksite(position(current));
        if (prior == null || prior.declaration().key().equals(current.key())) return prior;
        var owner = FrontierV3WorksiteRegistry.owner(current.key().family());
        var transition = owner.reclassification(state, prior.declaration(), current).orElseThrow(
                () -> new IllegalStateException("worksite projection crosses an undeclared physical owner at " + current.position()
                        + "; retained=" + prior.declaration().key() + "; proposed=" + current.key()));
        if (!transition.predecessor().equals(prior.declaration()) || !transition.successor().equals(current))
            throw new IllegalStateException("worksite owner returned a foreign reclassification proof");
        if (prior.phase() != FrontierV3WorksiteBlockWitness.Phase.SETTLED) return prior;
        // No block write or resource receipt: the following physical action still needs custody.
        return ledger.reclassify(prior, transition);
    }

    static BlockPos position(WorksiteBlock cell) { return new BlockPos(cell.position().x(), cell.position().y(), cell.position().z()); }
}
