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
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis) { start(server, genesis, List.of()); }
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis> equipment) {
        start(server,genesis,equipment,List.of());
    }
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis> equipment,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis> resources) {
        FrontierV3CheckpointStop.begin(server);
        var people = genesis.bootstrap().settlements().stream().flatMap(home -> home.residents().stream())
                .map(io.farfrontier.palemirror.frontier.v3.model.Resident::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
        genesis = new FrontierV3WorldGenesis.Prepared(genesis.bootstrap().withIndependentResidents(people), genesis.forest());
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
                // Resident body/activity owners have their separate addresses;
                // their immutable genesis assignment excludes competing legacy facts.
                // The remaining families and hive retain their existing writer.
                var genesis = hosted.genesis();
                var configuration = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldConfigurationFactory.create(genesis.bootstrap(),genesis.forest(),host.worldRegistration());
                for (var seed : hosted.equipment()) if (configuration.initialState().inventory().items().containsKey(seed.item().id())
                        || configuration.initialState().inventory().containers().containsKey(seed.container().id()))
                    throw new IllegalStateException("independent equipment input competes with a legacy item or container owner");
                var legacyStock=configuration.initialState().inventory().fungibleResources();
                for(var seed:hosted.resources())if(!Collections.disjoint(legacyStock.lots().keySet(),seed.resources().lots().keySet())
                        || !Collections.disjoint(legacyStock.accounts().keySet(),seed.resources().accounts().keySet())
                        || seed.sources().stream().anyMatch(source->configuration.initialState().inventory().containers().containsKey(source.container().id())))
                    throw new IllegalStateException("independent resource input competes with a legacy stock/container owner");
                FrontierV3ServerLifecycle.startConfigured(server, configuration);
                PaleMirrorMod.LOGGER.info("PMV3_PERSISTENT_WORLD_REGISTERED namespace={} world={} residentOwners={}", host.incarnation(), genesis.bootstrap().worldId(), host.residents().size());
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
        if (!FrontierV3ServerLifecycle.enabled() || !FrontierV3PhysicalWorld.isPhysical(level)
                || FrontierV3ServerLifecycle.runtimeFor(level.getServer()) != null && !PERSISTENT_HOSTS.containsKey(level.getServer()))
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
