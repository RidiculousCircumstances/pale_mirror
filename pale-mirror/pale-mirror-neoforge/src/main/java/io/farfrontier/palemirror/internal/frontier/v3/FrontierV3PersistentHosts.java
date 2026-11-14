package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Ordinary persistent-host addresses, startup and native-read recovery fences.
 * This directory holds no canonical resident state and owns no physical executor.
 */
final class FrontierV3PersistentHosts {
    private FrontierV3PersistentHosts() { }
    private record PersistentHostBinding(FrontierV3PersistentHost host, FrontierV3WorldGenesis.Prepared genesis,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis> equipment,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis> resources) { }
    private static final Map<MinecraftServer, PersistentHostBinding> PERSISTENT_HOSTS = new IdentityHashMap<>();
    private static final Map<MinecraftServer, CompletableFuture<FrontierV3PersistentHost>> BODY_READ_HOSTS = new IdentityHashMap<>();
    static void tickNative(MinecraftServer server) {
        var host = get(server); if (host != null) host.tickNative();
    }
    static boolean contains(MinecraftServer server) { return PERSISTENT_HOSTS.containsKey(server); }
    static FrontierV3PersistentHost get(MinecraftServer server) {
        var binding = PERSISTENT_HOSTS.get(server); return binding == null ? null : binding.host();
    }
    static void stop(MinecraftServer server) {
        var reads = BODY_READ_HOSTS.remove(server);
        if (reads != null) reads.completeExceptionally(new IllegalStateException("world stopped before owner recovery"));
        var hosted = PERSISTENT_HOSTS.remove(server);
        if (hosted != null) hosted.host().close();
    }
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis) {
        var initial = FrontierV3WorldGenesis.initialResources(genesis);
        start(server, genesis, initial.equipment(), initial.stock());
    }
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis> equipment) {
        start(server,genesis,equipment,List.of());
    }
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis> equipment,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis> resources) {
        FrontierV3CheckpointStop.begin(server);
        var host = new FrontierV3PersistentHost(FrontierV3PhysicalWorld.require(server), genesis, equipment,resources);
        if (PERSISTENT_HOSTS.putIfAbsent(server, new PersistentHostBinding(host, genesis, List.copyOf(equipment),List.copyOf(resources))) != null) {
            host.close(); throw new IllegalStateException("ordinary persistent host started twice");
        }
        BODY_READ_HOSTS.computeIfAbsent(server, ignored -> new java.util.concurrent.CompletableFuture<>()).complete(host);
        advance(server);
    }
    static boolean advance(MinecraftServer server) {
        var hosted = PERSISTENT_HOSTS.get(server);
        if (hosted == null) return true; // Explicit moddev entry owns its separate bootstrap.
        var host = hosted.host();
        try {
            boolean registered = host.advance();
            if (host.phase() == FrontierV3PersistentHost.Phase.FAILED)
                throw new IllegalStateException("persistent world startup failed", host.failure().orElse(null));
            if (registered && host.claimRegisteredHost()) {
                host.activateNativeWorld();
                PaleMirrorMod.LOGGER.info("PMV3_PERSISTENT_WORLD_REGISTERED namespace={} world={} residentOwners={}", host.incarnation(), hosted.genesis().bootstrap().worldId(), host.residents().size());
            }
            return registered;
        } catch (RuntimeException error) {
            host.fail(error); FrontierV3ServerLifecycle.beginStopping(server);
            PaleMirrorMod.LOGGER.error("Frontier v3 persistent host rejected startup or lost its owner", error);
            server.halt(false); return false;
        }
    }
    static FrontierV3ResidentBodies bodies(ServerLevel level) {
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return null;
        var host = PERSISTENT_HOSTS.get(level.getServer());
        return host == null ? null : host.host().bodies();
    }
    static FrontierV3ResidentEconomy economy(ServerLevel level) {
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return null;
        var host = get(level.getServer()); return host == null ? null : host.economy();
    }
    static FrontierV3ResidentSecurity security(ServerLevel level) {
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return null;
        var host = get(level.getServer()); return host == null ? null : host.security();
    }
    static FrontierV3OwnedResourceObservation stockObservation(ServerLevel level) {
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return null;
        var host = get(level.getServer()); return host == null ? null : host.stockObservation();
    }
    static FrontierV3OwnedStockNative stockNative(ServerLevel level) {
        if(!FrontierV3PhysicalWorld.isPhysical(level))return null;
        var host=get(level.getServer());return host==null?null:host.stockNative();
    }
    static FrontierV3OwnedExactToss exactToss(ServerLevel level) {
        if(!FrontierV3PhysicalWorld.isPhysical(level))return null;
        var host=get(level.getServer());return host==null?null:host.exactToss();
    }
    static FrontierV3OwnedExactMenuMove exactMenuMove(ServerLevel level) {
        if(!FrontierV3PhysicalWorld.isPhysical(level))return null;
        var host=get(level.getServer());return host==null?null:host.exactMenuMove();
    }
    static FrontierV3OwnedExactGroundLoss exactLoss(ServerLevel level) {
        if(!FrontierV3PhysicalWorld.isPhysical(level))return null;
        var host=get(level.getServer());return host==null?null:host.exactLoss();
    }
    static FrontierV3OwnedExactPickup exactPickup(ServerLevel level) {
        if(!FrontierV3PhysicalWorld.isPhysical(level))return null;
        var host=get(level.getServer());return host==null?null:host.exactPickup();
    }
    static Optional<io.farfrontier.palemirror.frontier.v3.model.ActorBodyState> independentBody(ServerLevel level, SubjectId actor) {
        var bodies = bodies(level); return bodies == null ? Optional.empty() : bodies.state(actor);
    }
    /** Capture the lifecycle promise on the server thread; the native storage mailbox
     * may await only the owners actually declared in this chunk, without joining it early. */
    static java.util.function.Function<Optional<net.minecraft.nbt.CompoundTag>, java.util.concurrent.CompletableFuture<Void>> bodyReadiness(ServerLevel level) {
        if (!FrontierV3ServerLifecycle.enabled() || !FrontierV3PhysicalWorld.isPhysical(level))
            return ignored -> java.util.concurrent.CompletableFuture.completedFuture(null);
        var host = BODY_READ_HOSTS.computeIfAbsent(level.getServer(), ignored -> new java.util.concurrent.CompletableFuture<>());
        var nativeHistory = FrontierV3AmbientCarrierLedger.get(level, FrontierV3PhysicalWorld.WORLD_ID);
        return raw -> {
            if (raw.isEmpty()) return java.util.concurrent.CompletableFuture.completedFuture(null);
            var actors = FrontierV3StoredEntityInventory.serializedEntities(raw.orElseThrow()).stream()
                    .flatMap(entities -> entities.values().stream()).map(FrontierV3ActorCarrierComposition::declaredBySaved)
                    .flatMap(Optional::stream).filter(declaration -> declaration.kind() == io.farfrontier.palemirror.frontier.v3.model.ActorKind.RESIDENT)
                    .map(FrontierV3ActorCarrierComposition.Declaration::actorId).collect(java.util.stream.Collectors.toSet());
            return actors.isEmpty() ? java.util.concurrent.CompletableFuture.completedFuture(null)
                    : host.thenCompose(owner -> owner.recoveredBodies(actors, nativeHistory));
        };
    }
}
