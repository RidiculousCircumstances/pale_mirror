package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Single native lifecycle for independent persistent owners and whole-world checkpoints. */
public final class FrontierV3ServerLifecycle {
    private static final String ENABLED_PROPERTY = "pale_mirror.frontier_v3.enabled";
    private static final Map<MinecraftServer, Boolean> STOPPING = new IdentityHashMap<>();
    private static final Set<MinecraftServer> RESTORING_SAVED_WORLD = Collections.newSetFromMap(new IdentityHashMap<>());
    private FrontierV3ServerLifecycle() { }

    /** Reject retired campaign data before any owner or SavedData can open the world. */
    public static void assertSupportedSave(java.nio.file.Path worldRoot) {
        Objects.requireNonNull(worldRoot, "world root");
        for (var directory : java.util.List.of(worldRoot.resolve("data"),
                worldRoot.resolve("dimensions/pale_mirror/frontier_graybox/data"))) {
            for (var name : java.util.List.of("pale_mirror.dat", "pale_mirror_frontier.dat",
                    "pale_mirror_source_graybox_presentation.dat", "pale_mirror_visual_genesis.dat",
                    "pale_mirror_frontier_graybox.dat")) {
                var marker = directory.resolve(name);
                if (java.nio.file.Files.exists(marker)) {
                    throw new IllegalStateException("Unsupported retired Pale Mirror simulation save: " + marker);
                }
            }
        }
    }
    public static java.util.concurrent.CompletableFuture<Void> prepareSourceChunk(ServerLevel level,
            net.minecraft.world.level.chunk.ChunkAccess chunk) {
        if (!enabled() || !FrontierV3PhysicalWorld.isPhysical(level)) return java.util.concurrent.CompletableFuture.completedFuture(null);
        return FrontierV3SourceChunkAdmission.prepare(level, chunk);
    }
    public static boolean blocksNativeCropGrowth(ServerLevel level, net.minecraft.core.BlockPos position) {
        if (!enabled() || !FrontierV3PhysicalWorld.isPhysical(level)) return false;
        var host = FrontierV3PersistentHosts.get(level.getServer());
        return host != null && host.blocksNativeCropGrowth(position);
    }
    public static boolean ownsSapling(ServerLevel level, net.minecraft.core.BlockPos position, boolean fertilized) {
        if (!enabled() || !FrontierV3PhysicalWorld.isPhysical(level)) return false;
        var host = FrontierV3PersistentHosts.get(level.getServer());
        return host != null && host.ownsSapling(position, fertilized);
    }
    public static boolean gatheredCrown(ServerLevel level, net.minecraft.core.BlockPos position, String leaves) {
        if (!enabled() || !FrontierV3PhysicalWorld.isPhysical(level)) return false;
        var host = FrontierV3PersistentHosts.get(level.getServer());
        return host != null && host.gatheredCrown(position, leaves);
    }
    public static boolean ownsPhysicalWorld(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        return v3LaunchOwnsPhysicalWorld();
    }

    static boolean v3LaunchOwnsPhysicalWorld() { return enabled(); }

    public static boolean beforeExactSelectedDrop(ServerPlayer player) {
        return FrontierV3ServerPhysicalInteractions.beforeExactSelectedDrop(player);
    }

    public static boolean presentResident(ServerPlayer player, Entity entity) {
        var host = FrontierV3PersistentHosts.get(player.getServer());
        return host != null && host.phase() == FrontierV3PersistentHost.Phase.REGISTERED && host.playerInformation() != null
                && FrontierV3PhysicalWorld.isPhysical(player.serverLevel()) && host.playerInformation().resident(player.serverLevel(), player, entity);
    }
    public static boolean presentObjectBoard(ServerPlayer player, Entity entity) {
        var host = FrontierV3PersistentHosts.get(player.getServer());
        return host != null && host.phase() == FrontierV3PersistentHost.Phase.REGISTERED && host.playerInformation() != null
                && FrontierV3PhysicalWorld.isPhysical(player.serverLevel()) && host.playerInformation().display(player.serverLevel(), player, entity);
    }
    public static boolean presentBuilding(ServerPlayer player, net.minecraft.core.BlockPos position) {
        var host = FrontierV3PersistentHosts.get(player.getServer());
        return host != null && host.phase() == FrontierV3PersistentHost.Phase.REGISTERED && host.playerInformation() != null
                && FrontierV3PhysicalWorld.isPhysical(player.serverLevel()) && host.playerInformation().building(player.serverLevel(), player, position);
    }
    public static void sourceChunkChanged(ServerLevel level, net.minecraft.world.level.ChunkPos column) {
        if (!enabled() || !FrontierV3PhysicalWorld.isPhysical(level)) return;
        var host = FrontierV3PersistentHosts.get(level.getServer());
        if (host != null && host.phase() == FrontierV3PersistentHost.Phase.REGISTERED) host.sourceChunkChanged(column);
    }

    public static boolean holdExactItemDrop(net.minecraft.world.item.ItemStack stack) {
        return FrontierV3ServerPhysicalInteractions.holdExactItemDrop(stack);
    }

    public static boolean admittedExactMenuDrop(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,
            net.minecraft.world.inventory.ClickType kind) {
        return FrontierV3OwnedExactToss.performing(player,menu,slot,button,kind);
    }

    public static boolean holdExactMenuDrop(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,
            net.minecraft.world.inventory.ClickType kind) {
        return FrontierV3ServerPhysicalInteractions.holdExactMenuDrop(player,menu,slot,button,kind);
    }

    public static boolean admittedExactMenuMove(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,
            net.minecraft.world.inventory.ClickType kind) {
        return FrontierV3OwnedExactMenuMove.performing(player,menu,slot,button,kind);
    }

    public static boolean admittedQuantityMenuMove(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,net.minecraft.world.inventory.ClickType kind) {
        return FrontierV3PlayerStockMenu.performing(player,menu,slot,button,kind);
    }
    public static boolean holdQuantityMenuMove(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,net.minecraft.world.inventory.ClickType kind) {
        var service=FrontierV3PersistentHosts.stockNative(player.serverLevel());
        return service!=null && service.holdPlayerMenu(player,menu,slot,button,kind);
    }

    public static boolean holdExactMenuMove(ServerPlayer player,net.minecraft.world.inventory.AbstractContainerMenu menu,int slot,int button,
            net.minecraft.world.inventory.ClickType kind) {
        var service=FrontierV3PersistentHosts.exactMenuMove(player.serverLevel());
        if(service!=null)return service.hold(player,menu,slot,button,kind);
        return menu!=player.inventoryMenu && FrontierV3ExactMenuMoveSource.affects(player,menu,slot,button,kind);
    }

    public static String status(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        if (!ownsPhysicalWorld(server)) return "Frontier v3 is not selected for this server.";
        var host = FrontierV3PersistentHosts.get(server);
        if (host == null) return "Frontier v3 has no persistent world host; inspect the server log.";
        return "Frontier v3 " + host.phase() + " | world=" + host.worldId().value() + " | " + host.residentStatus();
    }

    public static String diagnostic(MinecraftServer server, String view, String id) {
        try { return FrontierV3ServerDiagnostic.render(server, view, id); }
        catch (RuntimeException failure) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_DIAGNOSTIC_FAILED view={} id={}", view, id, failure);
            throw failure;
        }
    }

    public static boolean chunkPresentationReady(ServerLevel level, net.minecraft.world.level.ChunkPos chunk) {
        if (!ownsPhysicalWorld(level.getServer()) || !FrontierV3PhysicalWorld.isPhysical(level)) return true;
        var host = FrontierV3PersistentHosts.get(level.getServer());
        return host != null && host.phase() == FrontierV3PersistentHost.Phase.REGISTERED && host.presentationReady(chunk);
    }

    public static void beginStopping(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        STOPPING.put(server, Boolean.TRUE);
    }

    public static boolean permitsBodyRemoval(Entity entity, Entity.RemovalReason reason) {
        if (!reason.shouldDestroy() || !(entity.level() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return true;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        if (declaration == null || !declaration.entityId().equals(entity.getUUID())) return true;
        var key = FrontierV3PhysicalWorld.WORLD_ID.value() + "/epoch:" + declaration.epoch() + "/residence:"
                + entity.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY);
        return FrontierV3OperationLedger.get(level).find(FrontierV3OperationReceipt.Protocol.OWNED_BODY_FATALITY, declaration.actorId(), key)
                .filter(operation -> !operation.ownerClosed()).isEmpty();
    }

    public static java.util.concurrent.CompletableFuture<Void> writeEntityChunkWithFootprint(ServerLevel level,
            net.minecraft.world.level.ChunkPos chunk, net.minecraft.nbt.CompoundTag data,
            FrontierV3OrderedStorageSubmission submissions,
            java.util.function.Supplier<java.util.concurrent.CompletableFuture<Void>> write) {
        if (FrontierV3PhysicalWorld.isPhysical(level)) {
            FrontierV3EntityWriteEpochs.began(level, chunk);
        }
        return submissions.submit(write);
    }

    public static java.util.concurrent.CompletableFuture<java.util.Optional<net.minecraft.nbt.CompoundTag>> observeEntityChunkRead(
            ServerLevel level, net.minecraft.world.level.ChunkPos chunk,
            java.util.concurrent.CompletableFuture<java.util.Optional<net.minecraft.nbt.CompoundTag>> read,
            java.util.concurrent.Executor deserializer) {
        return FrontierV3DepartureReturnReadFence.observeRead(level, chunk, read, deserializer);
    }

    static boolean stopping(MinecraftServer server) { return STOPPING.containsKey(server); }

    static boolean enabled() { return Boolean.getBoolean(ENABLED_PROPERTY); }

    static void beginSavedWorldRecovery(ServerLevel level) {
        if (FrontierV3WorldNamespace.get(level).hasRegisteredWorld()) RESTORING_SAVED_WORLD.add(level.getServer());
    }

    /** Recover work against the saved clock before native simulation can spend elapsed time. */
    public static boolean holdsRecoveryClock(MinecraftServer server) {
        if (!enabled()) return false;
        var host = FrontierV3PersistentHosts.get(server);
        return host == null ? RESTORING_SAVED_WORLD.contains(server) : host.environment() == null;
    }

    public static void start(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        if (!enabled() || FrontierV3PersistentHosts.contains(server)) return;
        STOPPING.remove(server);
        var level = FrontierV3PhysicalWorld.require(server);
        var rules=FrontierV3WorldgenSettings.ruleset();
        if(!FrontierV3WorldGenesis.ready(level,rules))return;
        FrontierV3PersistentHosts.start(server, FrontierV3WorldGenesis.prepare(level,rules));
        RESTORING_SAVED_WORLD.remove(server);
    }
    public static void tick(MinecraftServer server) {
        if(!stopping(server) && enabled() && !FrontierV3PersistentHosts.contains(server))start(server);
        if (stopping(server) || !FrontierV3PersistentHosts.advance(server)) return;
        FrontierV3PersistentHosts.tickNative(server);
    }
    public static void stop(MinecraftServer server) {
        beginStopping(server);
        try {
            var host = FrontierV3PersistentHosts.get(server);
            boolean checkpoint = host != null && host.phase() == FrontierV3PersistentHost.Phase.REGISTERED;
            var namespace = checkpoint ? host.incarnation() : null;
            FrontierV3PersistentHosts.stop(server);
            FrontierV3PhysicalStores.finish(server);
            if (checkpoint) FrontierV3CheckpointStop.completed(server, host.database(), namespace);
        } finally {
            FrontierV3OwnedResultControl.forget(server);
            FrontierV3PlayerNativeInputs.forget(server);
            FrontierV3DiagnosticTrace.forget(server);
            RESTORING_SAVED_WORLD.remove(server);
            STOPPING.remove(server);
        }
    }
    public static JoinFirewallProof observeSourceJoin(ServerLevel level, Entity entity) {
        return FrontierV3ActorSourceAdmission.observeSourceJoin(level, entity);
    }
    public static void observeRejectedJoin(ServerLevel level, Entity entity) {
        var bodies = FrontierV3PersistentHosts.bodies(level);
        if (bodies != null && bodies.rejectRetiredJoin(level, entity)) return;
        if (FrontierV3ActorCarrierComposition.hasDeclarationMetadata(entity.getPersistentData()))
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_BODY_JOIN_REJECTED entity={} declaration={} reason=UNRECOGNIZED_OWNER",
                    entity.getUUID(), FrontierV3ActorCarrierComposition.declaredBy(entity));
    }
    public static boolean recognizesManagedCarrier(ServerLevel level, Entity entity) {
        var bodies = FrontierV3PersistentHosts.bodies(level);
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        return bodies != null && declaration != null && bodies.state(declaration.actorId())
                .filter(body -> FrontierV3ActorBodyRecognition.recorded(level, body, entity)).isPresent();
    }
    public static boolean holdsAttachedDeath(ServerLevel level, Entity entity) {
        var bodies = FrontierV3PersistentHosts.bodies(level); var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        return bodies != null && declaration != null && bodies.holdsAttachedDeath(level, entity, declaration.actorId());
    }
    public static boolean commitLivingDeath(ServerLevel level, Entity entity, Entity source,
            Runnable nativeDeath, java.util.function.BooleanSupplier died) {
        var bodies = FrontierV3PersistentHosts.bodies(level);
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        return bodies != null && declaration != null && bodies.owns(declaration.actorId())
                && bodies.commitDeath(level, entity, source, nativeDeath, died);
    }
    public static boolean observeFinalChunkDeparture(ServerLevel level, Entity entity) {
        if (entity.getRemovalReason() != Entity.RemovalReason.UNLOADED_TO_CHUNK
                || !FrontierV3PhysicalWorld.isPhysical(level)) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredByUnloading(entity).orElse(null);
        var bodies = FrontierV3PersistentHosts.bodies(level);
        return declaration != null && bodies != null && bodies.owns(declaration.actorId()) && bodies.leave(level, entity);
    }
    public static ExactCustodyObservation observeExactItemToss(ServerLevel level, ServerPlayer player, ItemEntity item) {
        if (!FrontierV3PhysicalWorld.isPhysical(level) || !FrontierV3OwnedExactAddress.declared(item.getItem()))
            return ExactCustodyObservation.NOT_MANAGED;
        return FrontierV3OwnedExactToss.observe(player, item) ? ExactCustodyObservation.ACCEPTED : ExactCustodyObservation.REJECTED;
    }
    public enum ExactCustodyObservation { NOT_MANAGED, ACCEPTED, REJECTED }
    public enum EntityJoinAdmission { NOT_MANAGED, RETAINED, DUPLICATE_UNINDEXED }
    public record JoinFirewallProof(EntityJoinAdmission lifecycleAdmission, boolean verifiedV3Carrier) {
        public JoinFirewallProof { Objects.requireNonNull(lifecycleAdmission); }
        /** A legacy entity tag never substitutes for the current owner's verified carrier. */
        public boolean rejectsMob(boolean mob) {
            return mob && (!verifiedV3Carrier || lifecycleAdmission == EntityJoinAdmission.DUPLICATE_UNINDEXED);
        }
    }
}
