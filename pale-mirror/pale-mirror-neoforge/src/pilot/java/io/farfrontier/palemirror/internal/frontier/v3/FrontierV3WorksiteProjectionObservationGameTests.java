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
    @GameTest(batch="pm-frontier-v3-forestry-observation",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=100)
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
    private static void run(GameTestHelper helper, boolean ticking, boolean pending) {
        var level = helper.getLevel(); var origin = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos at = origin;
        if (!ticking) {
            at = null;
            search: for (int dx=-8; dx<=8; dx++) for (int dz=-8; dz<=8; dz++) {
                var candidate = new BlockPos(((origin.getX()>>4)+dx)*16+8, origin.getY(), ((origin.getZ()>>4)+dz)*16+8);
                if (level.getChunkSource().getChunkNow(candidate.getX()>>4, candidate.getZ()>>4) != null
                        && !level.shouldTickBlocksAt(candidate) && level.getBlockState(candidate).isAir()) {
                    at = candidate; break search;
                }
            }
            helper.assertTrue(at != null, "fixture requires an already-loaded non-ticking border; never loads a source chunk");
        }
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
        var tree = ForestTree.initial(descriptor);
        var forest = new ForestState(Map.of(descriptor.owningRegion(), Map.of(descriptor.id(), tree)));
        var base = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(bootstrap);
        var initial = base.initialState().withChanges(FrontierWorldStateUpdate.begin().forest(forest));
        var configuration = new io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration<>(
                base.worldId(), initial, base.initialInstant(), base.commandPlanner(), base.scheduledPlanner(), base.reducer(),
                base.stateCodec(), base.projectionMapper(), base.limits(), base.initialSchedules(), base.transactionCommitter(),
                base.stateValidator(), base.executionMetrics(), base.kernelQuarantineReporter());
        var store = new EphemeralStore();
        var runtime = FrontierV3ServerRuntime.start(configuration, store, 20_000);
        var ledger = FrontierV3GrayboxLedger.get(level); var cell = ForestryWorksiteBlocks.cell(tree, 0);
        ledger.worksite(new FrontierV3WorksiteBlockWitness(cell, cell.block(), FrontierV3WorksiteBlockWitness.Phase.SETTLED));
        var before = runtime.canonicalState().orElseThrow().revision();
        PaleMirrorMod.LOGGER.info("PMV3_OBSERVATION_FIXTURE ticking={} at={}", level.shouldTickBlocksAt(at), at);
        try {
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
        } finally { store.blocked = false; FrontierV3WorksiteProjection.forget(level); runtime.shutdown(); }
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
