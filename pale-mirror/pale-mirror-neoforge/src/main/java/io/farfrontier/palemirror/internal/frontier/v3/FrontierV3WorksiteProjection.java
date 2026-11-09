package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

/** Shared bounded block projection. Never re-evaluates loot, force-loads or overwrites foreign facts. */
final class FrontierV3WorksiteProjection {
    private static final Map<ServerLevel, FrontierV3PendingProjection> QUEUES = new WeakHashMap<>();
    private record PreparedWindow(List<FrontierV3WorksiteBlockWitness> writes,
                                  FrontierV3JournaledSavedData.DurabilityFence fence) { }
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
        return level.players().stream().anyMatch(player -> player.getChunkTrackingView().contains(chunkX, chunkZ));
    }
    static int pending(ServerLevel level, FrontierWorldState state, net.minecraft.world.level.ChunkPos chunk) {
        return queue(level, state).pending(chunk.toLong());
    }
    private static long chunk(WorksiteBlock block) {
        return net.minecraft.world.level.ChunkPos.asLong(block.position().x() >> 4, block.position().z() >> 4);
    }
    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        var state = runtime.decodedState().orElse(null);
        if (state == null || !state.bootstrap().ruleset().extraction().enabled() && !state.bootstrap().ruleset().forestry().enabled()) return;
        var progress = PROGRESS.computeIfAbsent(level, ignored -> new Progress()); progress.turns++;
        for (var owner : FrontierV3WorksiteRegistry.OWNERS) owner.beforeTurn(level, runtime);
        var windows = PREPARING.computeIfAbsent(level, ignored -> new ArrayList<>());
        // Shared admission limits NEW preparation, not completion of an already
        // fenced window. Its physical write ceiling still applies on every turn.
        boolean prepare = !runtime.awaitingCanonicalPredecessor() && windows.size() < MAX_PREPARING_WINDOWS
                && FrontierV3PhysicalExecutors.registry().admitPreparation(level, "worksite-projection");
        if (!prepare) progress.admissionWaits++;
        state = runtime.decodedState().orElseThrow();
        var ledger = FrontierV3GrayboxLedger.get(level);
        var writes = new ArrayList<FrontierV3WorksiteBlockWitness>();
        int budget = state.bootstrap().ruleset().extraction().projectionWritesPerTurn();
        int readBudget = io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_WEIGHT_BUDGET.get();
        var queue = queue(level, state);
        for (long address : ledger.takeWorksiteChanges()) {
            var position = BlockPos.of(address);
            queue.invalidate(net.minecraft.world.level.ChunkPos.asLong(position.getX() >> 4, position.getZ() >> 4),
                    new BlockPosition(position.getX(), position.getY(), position.getZ()));
        }
        var preparing = new HashSet<BlockPosition>();
        windows.forEach(window -> window.writes().forEach(write -> {
            if (!preparing.add(write.declaration().position()))
                throw new IllegalStateException("overlapping worksite preparation windows");
        }));
        var probes = prepare ? queue.batch(key -> {
            var chunk = new net.minecraft.world.level.ChunkPos(key);
            var loaded = level.getChunkSource().getChunkNow(chunk.x, chunk.z);
            if (loaded == null) return null;
            boolean ticking = level.shouldTickBlocksAt(new BlockPos(chunk.x * 16, level.getMinBuildHeight(), chunk.z * 16));
            // Loaded neighbours outside native activity and packet demand are not new
            // projection requests. Existing fenced windows still finish independently.
            return ticking || requested(level, chunk.x, chunk.z) ? new Availability(loaded, ticking) : null;
        }, key -> {
            var chunk = new net.minecraft.world.level.ChunkPos(key);
            // Packet-blocking geometry gets the preferred turns. Already-presented
            // HOT sources still receive fair turns, including renewed custody work;
            // proximity alone must not keep a farther withheld chunk behind them.
            if (FrontierV3GrayboxExecutor.presentationReady(runtime, chunk)) return Long.MAX_VALUE;
            return level.players().stream().filter(player -> player.getChunkTrackingView().contains(chunk.x, chunk.z))
                    .map(net.minecraft.server.level.ServerPlayer::chunkPosition)
                    .mapToLong(viewer -> Math.abs((long) viewer.x - chunk.x) + Math.abs((long) viewer.z - chunk.z))
                    .min().orElse(Long.MAX_VALUE);
        }, readBudget, preparing) : Collections.<WorksiteBlock>emptyIterator();
        var preparation = new FrontierV3FirstVisibilityBudget(readBudget, budget,
                (long) (io.farfrontier.palemirror.internal.world.PaleMirrorServerConfig.RUNTIME_BUDGET_MILLIS.get() * 1_000_000D),
                System::nanoTime);
        var iterator = probes;
        // A queued canonical predecessor refuses NEW owner commands. Do not spend
        // cell/chunk fairness on those unattempted requests; retained fenced windows
        // still resume below through their own current authority and durability checks.
        while (iterator.hasNext() && writes.size() < Math.min(budget, FrontierV3ManagedBlockWrites.MAX_PLANNED_WRITES)
                && !runtime.awaitingCanonicalPredecessor() && preparation.takeRead()) {
            progress.probes++;
            var declared = iterator.next();
            var owner = FrontierV3WorksiteRegistry.owner(declared.key().family());
            if (declared.key().family() != owner.family()) throw new IllegalStateException("worksite owner returned foreign declaration");
            progress.probe(declared, "consumed");
            var position = position(declared);
            if (!FrontierV3LoadedWorld.ready(level, position)) continue;
            var current = owner.current(state, declared); var prior = alignDeclaration(ledger, state, current);
            boolean generationOnly = prior == null;
            if (prior == null) prior = FrontierV3WorksiteEvidence.initial(level, state, current);
            if (prior != null && !prior.declaration().key().equals(current.key())) continue;
            if (prior != null && prior.phase() == FrontierV3WorksiteBlockWitness.Phase.EFFECT_BLOCK_APPLIED) {
                var committed = owner.committedEffect(state, prior);
                if (committed.isEmpty()) {
                    // The effect owner, not projection, resumes this split. Handoff still
                    // checks its exact operation/postimage before allowing that owner back.
                    queue.complete(chunk(current), current); continue;
                }
                if (!owner.beforeProjection(level, runtime, state, current)) continue;
                prior = committed.orElseThrow(); ledger.worksite(prior);
            }
            if (prior != null && (prior.phase() == FrontierV3WorksiteBlockWitness.Phase.EXTERNAL
                    || prior.phase() == FrontierV3WorksiteBlockWitness.Phase.EXTERNAL_PENDING
                    || prior.phase() == FrontierV3WorksiteBlockWitness.Phase.EFFECT_BLOCK_APPLIED)) {
                queue.complete(chunk(current), current); continue;
            }
            var actual = FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(position));
            // A matching view-only source needs no mutation authority. Its native
            // ticking transition requeues these cells through Availability; HOT
            // source admission and every physical change still cross the owner.
            if (prior != null && prior.settledCurrent(current, actual) && !level.shouldTickBlocksAt(position)) {
                queue.complete(chunk(current), current); continue;
            }
            if (!owner.beforeProjection(level, runtime, state, current)) {
                progress.probe(current, "owner_wait");
                state = runtime.decodedState().orElseThrow(); continue;
            }
            if (prior != null && prior.phase() == FrontierV3WorksiteBlockWitness.Phase.SETTLED && prior.declaration().equals(current)) {
                // Native mutation observation owns later facts (including a container
                // installed in its prepared socket). Only an untouched generation
                // baseline needs first-observation comparison here.
                if (generationOnly && !actual.equals(current.block())) {
                    ledger.worksite(new FrontierV3WorksiteBlockWitness(current, actual, FrontierV3WorksiteBlockWitness.Phase.EXTERNAL));
                }
                queue.complete(chunk(current), current); continue;
            }
            if (prior != null && (prior.phase() == FrontierV3WorksiteBlockWitness.Phase.PREPARED
                    || prior.phase() == FrontierV3WorksiteBlockWitness.Phase.EFFECT_COMMITTED)) {
                // Only a retained preimage or its exact postimage can finish that intent.
                if (!prior.declaration().equals(current)) throw new IllegalStateException("canonical worksite advanced through an unresolved physical write");
                if (!actual.equals(prior.before()) && !actual.equals(current.block())) {
                    ledger.worksite(new FrontierV3WorksiteBlockWitness(current, actual, FrontierV3WorksiteBlockWitness.Phase.EXTERNAL));
                    continue;
                }
                writes.add(prior); continue;
            }
            // An undeclared natural source cannot be manufactured over an empty host.
            // Its family explicitly requires a generation receipt; actual absence is
            // external ingress and never permission to reconstruct a missing tree.
            if (prior == null && owner.initialPlacement() == FrontierV3WorksiteProjectionOwner.InitialPlacement.GENERATION_RECEIPT) {
                ledger.worksite(new FrontierV3WorksiteBlockWitness(current, actual, FrontierV3WorksiteBlockWitness.Phase.EXTERNAL));
                queue.complete(chunk(current), current); continue;
            }
            var preimage = prior == null ? generatedBase(level, position) : prior.declaration().block();
            if (ledger.claim(position) != null) continue; // Another declared owner is never overwritten or adopted.
            if (level.getBlockEntity(position) != null || !actual.equals(preimage) && (prior == null || !actual.equals(current.block()))) {
                ledger.worksite(new FrontierV3WorksiteBlockWitness(current, actual, FrontierV3WorksiteBlockWitness.Phase.EXTERNAL)); continue;
            }
            var prepared = new FrontierV3WorksiteBlockWitness(current, preimage, FrontierV3WorksiteBlockWitness.Phase.PREPARED);
            ledger.worksite(prepared); writes.add(prepared); progress.probe(current, "prepared");
        }
        // Wait for THIS immutable window, not for all other owners to stop writing.
        // The fence is only durability evidence; current authority/preimages are
        // revalidated below even when later unrelated rows remain dirty.
        if (!writes.isEmpty()) {
            progress.prepared += writes.size();
            windows.add(new PreparedWindow(List.copyOf(writes), ledger.worksiteFence(writes)));
        }
        completePrepared(level, runtime);
        for (var owner : FrontierV3WorksiteRegistry.OWNERS) owner.afterProjection(level, runtime);
    }
    /** Continue only retained exact windows; do not run new observation/preparation
     * between an acknowledged geometry fence and its physical action. */
    private static void completePrepared(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        var windows = PREPARING.get(level); if (windows == null || windows.isEmpty()) return;
        var progress = PROGRESS.get(level);
        var ledger = FrontierV3GrayboxLedger.get(level);
        var queue = queue(level, runtime.decodedState().orElseThrow());
        var viewers = level.players().stream().map(net.minecraft.server.level.ServerPlayer::chunkPosition).toList();
        var writes = new ArrayList<FrontierV3WorksiteBlockWitness>();
        var effects = FrontierV3ProjectionWriteBudget.current(level);
        // Independent immutable windows share ONE turn allowance. A pending fence
        // withholds only its own cells, not already-durable neighbouring work.
        windows.sort(Comparator.comparingLong(window -> window.writes().stream()
                .mapToLong(write -> viewers.stream().mapToLong(viewer ->
                        Math.abs((long) viewer.x - (write.declaration().position().x() >> 4))
                        + Math.abs((long) viewer.z - (write.declaration().position().z() >> 4)))
                        .min().orElse(Long.MAX_VALUE)).min().orElse(Long.MAX_VALUE)));
        var retained = new ArrayList<PreparedWindow>();
        for (var pending : windows) {
            if (!ledger.durable(pending.fence())) {
                progress.durabilityWaits++; retained.add(pending); continue;
            }
            writes.clear(); writes.addAll(pending.writes());
            writes.removeIf(write -> !currentPreparation(level, runtime.decodedState().orElseThrow(), ledger, write)
                    || !FrontierV3WorksiteRegistry.owner(write.declaration().key().family())
                        .beforeProjection(level, runtime, runtime.decodedState().orElseThrow(), write.declaration()));
            var planned = writes.stream().filter(write -> FrontierV3LoadedWorld.ready(level, position(write.declaration()))
                            && !FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(position(write.declaration())))
                                .equals(write.declaration().block()))
                    .limit(Math.min(effects.remaining(), FrontierV3ManagedBlockWrites.MAX_PLANNED_WRITES))
                    .map(write -> new FrontierV3ManagedBlockWrites.PlannedWrite(position(write.declaration()),
                            FrontierV3MinecraftBlockExtraction.block(write.declaration().block()))).toList();
            if (!planned.isEmpty() && !FrontierV3ManagedBlockWrites.preparePlannedWrites(level, runtime, planned,
                    () -> completePrepared(level, runtime))) {
                retained.add(new PreparedWindow(List.copyOf(writes), pending.fence())); continue;
            }
            var permitted = planned.stream().map(FrontierV3ManagedBlockWrites.PlannedWrite::position)
                    .collect(java.util.stream.Collectors.toSet());
            var remaining = new ArrayList<FrontierV3WorksiteBlockWitness>();
            for (var write : writes) {
                var position = position(write.declaration());
                if (!FrontierV3LoadedWorld.ready(level, position)) continue;
                var actual = FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(position));
                if (!actual.equals(write.declaration().block())) {
                    if (!actual.equals(write.before())) {
                        ledger.worksite(new FrontierV3WorksiteBlockWitness(write.declaration(), actual, FrontierV3WorksiteBlockWitness.Phase.EXTERNAL));
                        continue;
                    }
                    // Current preimages need a durable witness, not a block-write permit.
                    // Unused prepared intents remain pending if actual mutations exhaust
                    // this turn's allowance; their owner/recovery proof is unchanged.
                    if (!permitted.contains(position) || !effects.take()) { remaining.add(write); continue; }
                    if (!FrontierV3WorksiteWrites.apply(write.declaration().key(), () ->
                            level.setBlock(position, FrontierV3MinecraftBlockExtraction.block(write.declaration().block()), 3))) {
                        remaining.add(write); continue;
                    }
                    progress.applied++;
                }
                if (FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(position)).equals(write.declaration().block())) {
                    ledger.worksite(new FrontierV3WorksiteBlockWitness(write.declaration(), write.before(), FrontierV3WorksiteBlockWitness.Phase.SETTLED));
                    queue.complete(chunk(write.declaration()), write.declaration());
                    progress.settled++;
                }
            }
            if (!remaining.isEmpty()) retained.add(new PreparedWindow(List.copyOf(remaining), pending.fence()));
        }
        PREPARING.put(level, retained);
        if (ledger.isDirty()) ledger.persistAsync(level);
    }
    private static boolean currentPreparation(ServerLevel level, FrontierWorldState state,
            FrontierV3GrayboxLedger ledger, FrontierV3WorksiteBlockWitness write) {
        var position = position(write.declaration());
        return FrontierV3LoadedWorld.ready(level, position) && ledger.claim(position) == null
                && write.equals(ledger.worksite(position))
                && FrontierV3WorksiteRegistry.point(state, position).filter(write.declaration()::equals).isPresent();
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
    private static io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Block generatedBase(ServerLevel level, BlockPos position) {
        // The native generator supplies the initial terrain preimage. A foreign observed
        // block is not a permission to carve it just because a plan wants an empty pit.
        return FrontierV3MinecraftBlockExtraction.describe(
                io.farfrontier.palemirror.internal.world.GeneratedTerrainBaseline.block(level, position));
    }
    static BlockPos position(WorksiteBlock cell) { return new BlockPos(cell.position().x(), cell.position().y(), cell.position().z()); }
}
