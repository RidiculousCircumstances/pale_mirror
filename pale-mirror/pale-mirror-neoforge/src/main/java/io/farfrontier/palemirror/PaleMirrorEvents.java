package io.farfrontier.palemirror;

import io.farfrontier.palemirror.internal.adapter.AdapterRegistry;

import net.neoforged.neoforge.event.tick.EntityTickEvent;
import io.farfrontier.palemirror.internal.adapter.SourceItemFirewall;
import io.farfrontier.palemirror.internal.presentation.PaleMirrorPlayerPresentation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import io.farfrontier.palemirror.internal.world.AmbientSpawnThrottle;

@EventBusSubscriber(modid = PaleMirrorMod.MOD_ID)
public final class PaleMirrorEvents {
    private PaleMirrorEvents() { }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        io.farfrontier.palemirror.internal.world.ProductProfilePreflight.verify();
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.assertSupportedSave(
                event.getServer().getWorldPath(LevelResource.ROOT));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        io.farfrontier.palemirror.internal.integration.zeta.ZetaRecipeStartup.finishPending(event.getServer());
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3SharedServerServices.start(event.getServer());
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.start(event.getServer());
    }



    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3HostTiming.endHostTick(event.getServer());
        AmbientSpawnThrottle.clear();
        PaleMirrorPlayerPresentation.clear(event.getServer());
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.stop(event.getServer());
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3SharedServerServices.stop(event.getServer());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        fertilizing = null;
        AmbientSpawnThrottle.tick(event.getServer());
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.tick(event.getServer());
        io.farfrontier.palemirror.internal.frontier.v3.FrontierV3SharedServerServices.tick(event.getServer());
    }

    /**
     * Runs before a server Mob tick, so v3 local motion is visible to the normal tracker pass.
     * This actuator is PM-owned boundary work, rather than vanilla AI: retain it even when a
     * pack listener cancels that vanilla tick, and run it before such listeners can do so.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.Mob mob
                && mob.level() instanceof net.minecraft.server.level.ServerLevel) {
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3MobMotionLifecycle.advanceAtEntityBoundary(mob);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSpawnPlacementCheck(MobSpawnEvent.SpawnPlacementCheck event) {
        AmbientSpawnThrottle.evaluate(event);
    }

    /** Exact Frontier fields grow only when their persisted canonical stage advances. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onManagedCropGrowth(CropGrowEvent.Pre event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                && io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.blocksNativeCropGrowth(level, event.getPos()))
            event.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
    }

    /** A settlement's sapling grows on the settlement's time; bone meal still works on it. */
    @SubscribeEvent
    public static void onManagedTreeGrowth(net.neoforged.neoforge.event.level.BlockGrowFeatureEvent event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                && io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.ownsSapling(level, event.getPos(), event.getPos().equals(fertilizing)))
            event.setCanceled(true);
    }
    private static net.minecraft.core.BlockPos fertilizing;
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFertilized(net.neoforged.neoforge.event.entity.player.BonemealEvent event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel) fertilizing = event.getPos().immutable();
    }
    /** The woodcutter already gathered the saplings of a crown the settlement felled; its leaves drop none a second time. */
    @SubscribeEvent
    public static void onLeavesDecayed(net.neoforged.neoforge.event.level.BlockDropsEvent event) {
        if (event.getBreaker() == null && event.getState().getBlock() instanceof net.minecraft.world.level.block.LeavesBlock
                && event.getDrops().stream().anyMatch(drop -> drop.getItem().is(net.minecraft.tags.ItemTags.SAPLINGS))
                && io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.gatheredCrown(event.getLevel(), event.getPos(),
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(event.getState().getBlock()).toString()))
            event.getDrops().removeIf(drop -> drop.getItem().is(net.minecraft.tags.ItemTags.SAPLINGS));
    }

    /** Source adapters may reject unmanaged native forms at the server boundary. */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            var joinProof = io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.observeSourceJoin(level, event.getEntity());
            if (io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.ownsPhysicalWorld(level.getServer())
                    && joinProof.rejectsMob(event.getEntity() instanceof net.minecraft.world.entity.Mob)) {
                // The source firewall consumes the exact lifecycle proof. A duplicate or an
                // unverified body is canceled before Minecraft can expose a second executor.
                event.setCanceled(true); return;
            }
        }
        if (AdapterRegistry.rejectsUnmanagedEntity(event.getEntity())) {
            event.setCanceled(true);
            return;
        }

    }

    /** Withdraw canceled joins after the firewall and higher-priority listeners. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onEntityJoinCanceled(EntityJoinLevelEvent event) {
        if (event.isCanceled() && event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.observeRejectedJoin(level, event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onLivingAttack(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer player
                && (denyExcludedItem(player.getMainHandItem())
                || denyExcludedItem(player.getOffhandItem()))) {
            event.setCanceled(true);
            return;
        }
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0.0F) return;
        if(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level)
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3SecurityExecutor.observedDamage(
                    level,event.getEntity(),event.getSource().getEntity(),event.getNewDamage());
    }

    @SubscribeEvent
    public static void onExcludedRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (denyExcludedItem(event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public static void onExcludedRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player
                && io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.presentBuilding(player, event.getPos())) {
            event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS); return;
        }
        if (denyExcludedItem(event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            return;
        }
    }

    @SubscribeEvent
    public static void onExcludedEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player
                && (io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.presentResident(player, event.getTarget())
                    || io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.presentObjectBoard(player, event.getTarget()))) {
            event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS); return;
        }
        if (denyExcludedItem(event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public static void onExcludedEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player
                && (io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.presentResident(player, event.getTarget())
                    || io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.presentObjectBoard(player, event.getTarget()))) {
            event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS); return;
        }
        if (denyExcludedItem(event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public static void onExcludedItemUse(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer player && (denyExcludedItem(event.getItem()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onExcludedItemPickup(ItemEntityPickupEvent.Pre event) {

        if (event.getPlayer() instanceof ServerPlayer player && denyExcludedItem(event.getItemEntity().getItem())) {
            event.setCanPickup(TriState.FALSE);
        }
    }

    /** Recipe events are post-craft; zeroing the live output prevents excluded stacks entering the inventory. */
    @SubscribeEvent
    public static void onExcludedCraft(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && (denyExcludedItem(event.getCrafting()))) {
            event.getCrafting().setCount(0);
            player.containerMenu.broadcastChanges();
        }
    }

    @SubscribeEvent
    public static void onExcludedSmelt(PlayerEvent.ItemSmeltedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && (denyExcludedItem(event.getSmelting()))) {
            event.getSmelting().setCount(0);
            player.containerMenu.broadcastChanges();
        }
    }

    @SubscribeEvent
    public static void onReservedItemToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var custody = io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.observeExactItemToss(level, player, event.getEntity());
            if (custody == io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.ExactCustodyObservation.REJECTED) {
                event.setCanceled(true); return;
            }
        }
    }

    @SubscribeEvent
    public static void onChunkLoaded(ChunkEvent.Load event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ChunkTrace.record(level, event.getChunk().getPos(), "FULL_LOAD", null);
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.sourceChunkChanged(level, event.getChunk().getPos());
        }
    }
    @SubscribeEvent
    public static void onChunkUnloaded(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ChunkTrace.record(level, event.getChunk().getPos(), "FULL_UNLOAD", null);
            io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.sourceChunkChanged(level, event.getChunk().getPos());
        }
    }

    private static boolean denyExcludedItem(ItemStack stack) {
        return SourceItemFirewall.classify(stack).isPresent();
    }

}
