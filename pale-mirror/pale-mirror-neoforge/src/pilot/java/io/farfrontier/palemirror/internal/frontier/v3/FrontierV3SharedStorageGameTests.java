package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import net.minecraft.nbt.*;
import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.*;
import java.util.*;
import java.util.function.*;

/** Actual level-owned composition and flush; no world/canonical mutation or test player. */
@GameTestHolder(PaleMirrorMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierV3SharedStorageGameTests {
    @GameTest(batch="pm-frontier-v3-shared-storage",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=40)
    public static void scheduledNativeSuffixRetainsItsOriginalOrderAndPersistentChunkOwner(GameTestHelper helper) {
        var clock = new java.util.concurrent.atomic.AtomicLong();
        var allowance = new FrontierV3EnvironmentalAdmission(clock::get); allowance.begin(1);
        var ticks = new net.minecraft.world.ticks.LevelTicks<net.minecraft.world.level.block.Block>(chunk -> true,
                () -> net.minecraft.util.profiling.InactiveProfiler.INSTANCE);
        var chunk = new net.minecraft.world.ticks.LevelChunkTicks<net.minecraft.world.level.block.Block>();
        ticks.addContainer(new net.minecraft.world.level.ChunkPos(0, 0), chunk);
        var first = new net.minecraft.world.ticks.ScheduledTick<>(net.minecraft.world.level.block.Blocks.STONE, new net.minecraft.core.BlockPos(1, 63, 1),
                0L, net.minecraft.world.ticks.TickPriority.HIGH, 3L);
        var second = new net.minecraft.world.ticks.ScheduledTick<>(net.minecraft.world.level.block.Blocks.DIRT, new net.minecraft.core.BlockPos(2, 63, 1),
                0L, net.minecraft.world.ticks.TickPriority.NORMAL, 4L);
        var future = new net.minecraft.world.ticks.ScheduledTick<>(net.minecraft.world.level.block.Blocks.COBBLESTONE, new net.minecraft.core.BlockPos(3, 63, 1),
                100L, net.minecraft.world.ticks.TickPriority.NORMAL, 5L);
        // Collection consumes only the first record of the NORMAL queue. Lithium
        // retains a consumed prefix in that queue when its remaining tail is sorted.
        var third = new net.minecraft.world.ticks.ScheduledTick<>(net.minecraft.world.level.block.Blocks.SAND,
                new net.minecraft.core.BlockPos(4, 63, 1), 0L, net.minecraft.world.ticks.TickPriority.NORMAL, 5L);
        ticks.schedule(first); ticks.schedule(second); ticks.schedule(third); ticks.schedule(future);
        var executed = new ArrayList<net.minecraft.world.level.block.Block>();
        java.util.function.BiConsumer<net.minecraft.core.BlockPos, net.minecraft.world.level.block.Block> callback = (position, type) -> {
            executed.add(type); clock.addAndGet(2);
            if (type == first.type()) ticks.schedule(new net.minecraft.world.ticks.ScheduledTick<>(net.minecraft.world.level.block.Blocks.DIRT, second.pos(),
                    50L, net.minecraft.world.ticks.TickPriority.NORMAL, 6L));
        };
        FrontierV3ScheduledNativeTicks.within(allowance::scheduledAvailable, allowance::scheduled,
                () -> ticks.tick(1L, 2, callback));
        helper.assertTrue(executed.equals(List.of(first.type())), "one admitted callback finishes, suffix must not execute");
        helper.assertTrue(chunk.getAll().toList().containsAll(List.of(second, third, future)) && chunk.count() == 3,
                "deferred exact record including its deadline/priority/order belongs to vanilla's saved chunk queue");
        helper.assertTrue(!FrontierV3ScheduledNativeTicks.active(), "scheduler allowance cannot escape its native batch");
        allowance.begin(1);
        FrontierV3ScheduledNativeTicks.within(allowance::scheduledAvailable, allowance::scheduled,
                () -> ticks.tick(1L, 256, callback));
        helper.assertTrue(executed.equals(List.of(first.type(), second.type())), "original due tick must not be postponed by its later duplicate");
        ticks.tick(100L, 256, callback);
        helper.assertTrue(executed.equals(List.of(first.type(), second.type(), third.type(), future.type())), "ordinary native scheduling remains intact");
        helper.succeed();
    }
    private record Entry(FrontierV3CheckpointData ledger, Function<CompoundTag,FrontierV3CheckpointData> decode) { }
    @GameTest(batch="pm-frontier-v3-shared-storage",templateNamespace="minecraft",template="bastion/mobs/empty",timeoutTicks=40)
    public static void everyPhysicalStoreUsesCompleteRecoveryAndSharedFlush(GameTestHelper helper) {
        var level=helper.getLevel();
        var entries=List.of(
            new Entry(FrontierV3ResourceSiteLedger.get(level),tag -> FrontierV3ResourceSiteLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3GrayboxLedger.get(level),tag -> FrontierV3GrayboxLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3DepotClickLedger.get(level),tag -> FrontierV3DepotClickLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3ObjectBoardLedger.get(level),tag -> FrontierV3ObjectBoardLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3HopperCarrierLedger.get(level),tag -> FrontierV3HopperCarrierLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3PhysicalObservationLedger.get(level),tag -> FrontierV3PhysicalObservationLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3ManagedExplosionLedger.get(level),tag -> FrontierV3ManagedExplosionLedger.load(tag,level.registryAccess())),
            new Entry(FrontierV3InfectionOverlayLedger.get(level),tag -> FrontierV3InfectionOverlayLedger.load(tag,level.registryAccess())));
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        for(var entry:entries) {
            var ledger=entry.ledger; var kind=ledger.storeKind(); ledger.checkpointSave();
            final FrontierV3CheckpointData recovered;
            try { recovered=entry.decode.apply(net.minecraft.nbt.NbtIo.readCompressed(FrontierV3CheckpointData.storageFile(level,kind),
                    net.minecraft.nbt.NbtAccounter.create(64L*1024*1024)).getCompound("data")); }
            catch(java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
            helper.assertValueEqual(recovered.save(new CompoundTag(),level.registryAccess()),
                    ledger.save(new CompoundTag(),level.registryAccess()),"shared flush must persist each real adapter including its tail: "+kind);
            helper.assertTrue(!ledger.isDirty(),"a durable flush clears dirty state only after receipt: "+kind);
        }
        helper.assertTrue(FrontierV3PhysicalStores.diagnostic(level).contains("\"kind\":\"FIELDS\""),
                "common diagnostics include the non-actor stores");
        helper.succeed();
    }
}
