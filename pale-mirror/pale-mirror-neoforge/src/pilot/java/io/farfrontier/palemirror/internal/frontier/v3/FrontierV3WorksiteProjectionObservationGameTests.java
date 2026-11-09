package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.TransactionRecord;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldConfigurationFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3WorksiteProjectionObservationGameTests {
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="pale_mirror",template="gametest/forestry_view_only",timeoutTicks=100)
    public static void matchingSettledTreeNeedsNoCustodyTransactionOrPhysicalWrite(GameTestHelper helper) {
        run(helper, false, false);
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=100)
    public static void matchingTickingSourceStillAcquiresCustodyForHotWork(GameTestHelper helper) {
        run(helper, true, false);
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=100)
    public static void canonicalPredecessorMustNotConsumeUnattemptedProjectionWork(GameTestHelper helper) {
        run(helper, true, true);
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="pale_mirror",template="gametest/forestry_view_only",timeoutTicks=100)
    public static void viewedColdPreparationSurvivesUntilViewLeavesThenWithdraws(GameTestHelper helper) {
        run(helper, false, false, true, true);
    }
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="pale_mirror",template="gametest/forestry_view_only",timeoutTicks=100)
    public static void unrequestedColdTreeDoesNotStartProjectionOrCustody(GameTestHelper helper) {
        run(helper, false, false, true, false);
    }
    private static void run(GameTestHelper helper, boolean ticking, boolean pending) {
        run(helper, ticking, pending, false, !ticking);
    }
    private static void run(GameTestHelper helper, boolean ticking, boolean pending, boolean extracted, boolean requested) {
        if (!ticking) {
            withViewOnlySource(helper, at -> runAt(helper, false, pending, extracted, requested, at));
            return;
        }
        runAt(helper, true, pending, extracted, requested, helper.absolutePos(new BlockPos(1, 1, 1)));
    }

    /** Only this template's already-loaded, framework-owned chunk tickets are released.
     * No borrowed border block, foreign player view or adjacent test cell supplies the fixture. */
    private static void withViewOnlySource(GameTestHelper helper, java.util.function.Consumer<BlockPos> test) {
        var level = helper.getLevel();
        var bounds = helper.getBounds();
        BlockPos selected = null;
        search: for (int x = 32; x <= 96; x += 16) for (int z = 32; z <= 96; z += 16) {
            var candidate = helper.absolutePos(new BlockPos(x, 1, z));
            var chunk = new net.minecraft.world.level.ChunkPos(candidate);
            if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null
                    && !FrontierV3WorksiteProjection.requested(level, chunk.x, chunk.z)
                    && level.getBlockState(candidate).isAir()) {
                selected = candidate; break search;
            }
        }
        helper.assertTrue(selected != null, "view-only fixture requires an unrequested source inside its own template");
        final BlockPos at = selected;
        var sourceChunk = new net.minecraft.world.level.ChunkPos(at);
        var tickets = new ArrayList<net.minecraft.world.level.ChunkPos>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            var chunk = new net.minecraft.world.level.ChunkPos(sourceChunk.x + dx, sourceChunk.z + dz);
            helper.assertTrue(bounds.contains(net.minecraft.world.phys.Vec3.atLowerCornerOf(
                            new BlockPos(chunk.getMinBlockX(), at.getY(), chunk.getMinBlockZ())))
                            && bounds.contains(net.minecraft.world.phys.Vec3.atLowerCornerOf(
                            new BlockPos(chunk.getMaxBlockX(), at.getY(), chunk.getMaxBlockZ()))),
                    "view-only ticket must belong wholly to this fixture");
            helper.assertTrue(level.getForcedChunks().contains(chunk.toLong()), "fixture owns the original forced ticket");
            tickets.add(chunk);
        }
        tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
        Runnable restore = () -> tickets.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true));
        boolean[] completed = {false};
        long deadline = helper.getTick() + 80;
        helper.onEachTick(() -> {
            if (completed[0]) return;
            if (level.getChunkSource().getChunkNow(sourceChunk.x, sourceChunk.z) == null || level.shouldTickBlocksAt(at)) {
                if (helper.getTick() >= deadline) {
                    completed[0] = true; restore.run();
                    helper.fail("fixture never reached loaded non-ticking readiness after releasing its own tickets");
                }
                return;
            }
            completed[0] = true;
            try {
                helper.assertTrue(!FrontierV3WorksiteProjection.requested(level, sourceChunk.x, sourceChunk.z),
                        "no unrelated tracking view may supply the fixture's observation demand");
                test.accept(at);
            } finally { restore.run(); }
        });
    }

    private static void runAt(GameTestHelper helper, boolean ticking, boolean pending, boolean extracted,
                              boolean requested, BlockPos at) {
        var level = helper.getLevel();
        helper.assertTrue(level.shouldTickBlocksAt(at) == ticking, "fixture distinguishes view-only and HOT sources");
        var original = FrontierBootstrapper.create(new WorldId("frontier:matching-source-observation-"+ticking), 140,
                FrontierRulesets.installed("frontier-v3-forestry-graybox-r28"));
        var anchor = original.settlements().getFirst().anchor();
        var bootstrap = FrontierV3BootstrapGameTestFixtures.translatedBootstrap(original,
                at.getX()-anchor.x(), at.getY()-anchor.y(), at.getZ()-anchor.z());
        level.setBlock(at, Blocks.OAK_LOG.defaultBlockState(), 3);
        var position = new BlockPosition(at.getX(), at.getY(), at.getZ());
        var material = FrontierV3MinecraftBlockExtraction.describe(level.getBlockState(at));
        var descriptor = new TreeDescriptor(new TreeId(UUID.randomUUID()), 1, "minecraft:tree_feature", "minecraft:oak",
                position, TreeBlocks.capture(position, Map.of(position, material)));
        var initialTree = ForestTree.initial(descriptor);
        var tree = extracted ? initialTree.extract(0, "fixture:cold-harvest") : initialTree;
        var forest = new ForestState(Map.of(descriptor.owningRegion(), Map.of(descriptor.id(), tree)));
        var base = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(bootstrap);
        var initial = base.initialState().withChanges(FrontierWorldStateUpdate.begin().forest(forest));
        var configuration = new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(
                base.worldId(), initial, base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                base.stateCodec(), base.projectionMapper(), base.limits(), base.initialSchedules(), base.transactionCommitter(),
                base.stateValidator(), base.executionMetrics(), base.kernelQuarantineReporter());
        var store = new EphemeralStore();
        var runtime = FrontierV3ServerRuntime.start(configuration, store, 20_000);
        var ledger = FrontierV3GrayboxLedger.get(level); var cell = ForestryWorksiteBlocks.cell(initialTree, 0);
        ledger.worksite(new FrontierV3WorksiteBlockWitness(cell, cell.block(), FrontierV3WorksiteBlockWitness.Phase.SETTLED));
        var viewer = new net.neoforged.neoforge.common.util.FakePlayer(level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "projection-view"));
        if (requested) {
            viewer.setChunkTrackingView(net.minecraft.server.level.ChunkTrackingView.of(new net.minecraft.world.level.ChunkPos(at), 2));
            // A view-only native fixture: tracking demand without player/chunk tickets
            // or adding a live ticking body. Removed synchronously in finally.
            level.players().add(viewer);
        }
        var before = runtime.canonicalState().orElseThrow().revision();
        PaleMirrorMod.LOGGER.info("PMV3_OBSERVATION_FIXTURE ticking={} at={}", level.shouldTickBlocksAt(at), at);
        try {
            if (extracted) {
                if (requested) {
                    FrontierV3ForestryWorksiteOwner.prepare(runtime, runtime.decodedState().orElseThrow(), tree);
                    ledger.persist(level);
                    var preparedRevision = runtime.canonicalState().orElseThrow().revision();
                    var owner = new FrontierV3ForestryWorksiteOwner();
                    owner.beforeTurn(level, runtime);
                    var lease = runtime.decodedState().orElseThrow().replicaCustody().custodyByScope().get(ForestrySourceCustody.scope(tree.reference()));
                    helper.assertTrue(lease.status() == PhysicalCustodyLeaseStatus.PREPARING
                                    && runtime.canonicalState().orElseThrow().revision().equals(preparedRevision),
                            "a viewed non-ticking changed source keeps its exact preparation instead of withdrawing it");
                    level.players().remove(viewer);
                    helper.assertTrue(!FrontierV3WorksiteProjection.requested(level, at.getX() >> 4, at.getZ() >> 4),
                            "leaving the fixture view must remove all observation demand before withdrawal");
                    owner.beforeTurn(level, runtime);
                    helper.assertTrue(runtime.decodedState().orElseThrow().replicaCustody().custodyByScope()
                                    .get(ForestrySourceCustody.scope(tree.reference())).status() == PhysicalCustodyLeaseStatus.RELEASED,
                            "leaving the view still permits proven unwritten projection withdrawal");
                } else {
                    FrontierV3WorksiteProjection.tick(level, runtime);
                    helper.assertTrue(runtime.canonicalState().orElseThrow().revision().equals(before)
                                    && runtime.decodedState().orElseThrow().replicaCustody().custodyByScope()
                                        .get(ForestrySourceCustody.scope(tree.reference())) == null,
                            "an unrequested non-ticking loaded neighbour starts no custody transaction");
                }
                helper.assertTrue(level.getBlockState(at).is(Blocks.OAK_LOG), "admission never fabricates the unwritten postimage");
                helper.succeed(); return;
            }
            if (pending) {
                store.blocked = true;
                FrontierV3ForestryWorksiteOwner.prepare(runtime, runtime.decodedState().orElseThrow(), tree);
                helper.assertTrue(runtime.awaitingCanonicalPredecessor(), "fixture retains an actual unacknowledged canonical append");
                FrontierV3WorksiteProjection.tick(level, runtime);
                helper.assertTrue(FrontierV3WorksiteProjection.progressDiagnostic(level, new net.minecraft.world.level.ChunkPos(at))
                                .contains("\"probes\":0,"),
                        "predecessor refusal must preserve unattempted queue work instead of consuming its turn");
                helper.assertTrue(FrontierV3WorksiteProjection.pending(level, runtime.decodedState().orElseThrow(),
                        new net.minecraft.world.level.ChunkPos(at)) == 1 && level.getBlockState(at).is(Blocks.OAK_LOG),
                        "deferred source stays pending without physical mutation");
                helper.succeed(); return;
            }
            FrontierV3WorksiteProjection.tick(level, runtime);
            var after = runtime.decodedState().orElseThrow();
            var custody = after.replicaCustody().custodyByScope().get(ForestrySourceCustody.scope(tree.reference()));
            if (ticking) {
                helper.assertTrue(!runtime.canonicalState().orElseThrow().revision().equals(before) && custody != null && custody.live(),
                        "HOT source still prepares custody before work may mutate it");
            } else {
                helper.assertTrue(runtime.canonicalState().orElseThrow().revision().equals(before),
                        "read-only matching source must not submit PREPARE/CONFIRM or any other canonical transaction");
                helper.assertTrue(custody == null, "view-only matching observation never acquires mutation custody");
                helper.assertTrue(FrontierV3WorksiteProjection.pending(level, after, new net.minecraft.world.level.ChunkPos(at)) == 0,
                        "matching observation retires its pending probe");
            }
            helper.assertTrue(level.getBlockState(at).is(Blocks.OAK_LOG) && after.forest().require(tree.reference()).equals(tree),
                    "observation/custody admission never harvests or changes its source");
            helper.succeed();
        } finally { level.players().remove(viewer); store.blocked = false; FrontierV3WorksiteProjection.forget(level); runtime.shutdown(); }
    }
    private static final class EphemeralStore implements FrontierStore {
        boolean blocked;
        public Submission prepareAppend(TransactionRecord transaction, Durability durability) {
            var receipt = append(transaction, durability);
            return () -> blocked ? Optional.empty() : Optional.of(receipt);
        }
        public RecoveryImage recover(WorldId world) { return new RecoveryImage(world, Optional.empty(), List.of()); }
        public AppendReceipt append(TransactionRecord transaction, Durability durability) {
            return new AppendReceipt(transaction.id(), transaction.revision(), durability, transaction.revision().value());
        }
        public SnapshotReceipt installSnapshot(SnapshotRecord snapshot) { return new SnapshotReceipt(snapshot.checkpoint().revision(), snapshot.coveredWalSequence()); }
        public CompactionReceipt compact(WorldId world, Revision covered) { throw new UnsupportedOperationException("no compaction in fixture"); }
    }
}
