package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.function.BiConsumer;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.world.level.block.state.BlockState;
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
    private static final Map<MinecraftServer, Map<net.minecraft.world.level.ChunkPos, List<FrontierV3OwnedStockSources.Declaration>>> STOCK_SOURCE_READS = new IdentityHashMap<>();
    private static final Map<MinecraftServer, Set<net.minecraft.world.level.ChunkPos>> FIELD_SOURCE_READS = new IdentityHashMap<>();
    private static final Map<MinecraftServer, Set<net.minecraft.world.level.ChunkPos>> MINING_SOURCE_READS = new IdentityHashMap<>();
    private static final Map<MinecraftServer, Set<net.minecraft.world.level.ChunkPos>> FOREST_SOURCE_READS = new IdentityHashMap<>();
    /** Conservative read routing only. No cell, grant, source or work authority.
     * Current natural land parcels are sealed from this exact genesis survey. */
    private static void declareSourceReadScopes(MinecraftServer server, io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap bootstrap) {
        var columns = new HashSet<net.minecraft.world.level.ChunkPos>();
        if (bootstrap.ruleset().genesis().natural().isPresent() && (bootstrap.ruleset().extraction().nativeSources().isPresent() || bootstrap.ruleset().fields().cultivation().isPresent()
                || bootstrap.ruleset().forestry().source() == io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Source.NATIVE_TREES)) {
            int side = bootstrap.ruleset().genesis().natural().orElseThrow().landParcelChunks();
            var parcels = new HashSet<net.minecraft.world.level.ChunkPos>();
            bootstrap.terrain().surveyedTerrain().orElseThrow().tiles().keySet().forEach(tile ->
                    parcels.add(new net.minecraft.world.level.ChunkPos(Math.floorDiv(tile.x(), side), Math.floorDiv(tile.z(), side))));
            for (var parcel : parcels) for (int x = 0; x < side; x++) for (int z = 0; z < side; z++) columns.add(new net.minecraft.world.level.ChunkPos(parcel.x * side + x, parcel.z * side + z));
        }
        var scope = Set.copyOf(columns);
        var discoverable = new HashSet<>(scope);
        bootstrap.settlements().forEach(home -> FrontierV3ResourceProspecting.columns(bootstrap, home)
                .forEach(region -> discoverable.add(new net.minecraft.world.level.ChunkPos(region.x(), region.z()))));
        var possibleProspects = Set.copyOf(discoverable);
        MINING_SOURCE_READS.put(server, bootstrap.ruleset().extraction().nativeSources().isPresent() ? possibleProspects : Set.of());
        FIELD_SOURCE_READS.put(server, bootstrap.ruleset().fields().cultivation().isPresent() ? possibleProspects : Set.of());
        FOREST_SOURCE_READS.put(server, bootstrap.ruleset().forestry().source() == io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Source.NATIVE_TREES
                ? possibleProspects : Set.of());
    }
    static void declareStockSources(ServerLevel level, List<io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis> stock) {
        var declarations = new LinkedHashMap<SubjectId, FrontierV3OwnedStockSources.Declaration>();
        for (var home : stock) {
            var owner = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(FrontierV3PhysicalWorld.WORLD_ID,
                    io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home.settlement());
            for (var source : home.sources()) {
                var declaration = new FrontierV3OwnedStockSources.Declaration(owner, source);
                var prior = declarations.putIfAbsent(source.container().id(), declaration);
                if (prior != null && !prior.equals(declaration)) throw new IllegalArgumentException("source read has competing declared owners");
            }
        }
        var columns = declarations.values().stream().sorted(Comparator.comparing(value -> value.source().container().id()))
                .collect(java.util.stream.Collectors.groupingBy(FrontierV3OwnedStockSources.Declaration::chunk, java.util.stream.Collectors.toUnmodifiableList()));
        var prior = STOCK_SOURCE_READS.putIfAbsent(level.getServer(), Map.copyOf(columns));
        if (prior != null && !prior.equals(columns)) throw new IllegalStateException("source read catalogue changed within its world");
    }
    /** Called only for actual chunk construction, not auxiliary storage reads. */
    static boolean hasSourceScope(ServerLevel level, net.minecraft.world.level.ChunkPos column) {
        var server = level.getServer();
        if (STOCK_SOURCE_READS.getOrDefault(server, Map.of()).containsKey(column)) return true;
        boolean possible = FIELD_SOURCE_READS.getOrDefault(server, Set.of()).contains(column)
                || FOREST_SOURCE_READS.getOrDefault(server, Set.of()).contains(column)
                || MINING_SOURCE_READS.getOrDefault(server, Set.of()).contains(column);
        if (!possible) return false;
        var host = get(server);
        // The broad genesis scope is a recovery fence, not a declaration that
        // every prospective source needs a serialized native image forever.
        return host == null || host.requiresNativeSourceImage(column);
    }
    static CompletableFuture<Optional<net.minecraft.nbt.CompoundTag>> restoreSourceImage(ServerLevel level, net.minecraft.world.level.ChunkPos column,
            CompletableFuture<Optional<net.minecraft.nbt.CompoundTag>> read, BiConsumer<BlockPosition, BlockState> edits) {
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return read;
        var catalogue = STOCK_SOURCE_READS.getOrDefault(level.getServer(), Map.of());
        boolean possibleField = FIELD_SOURCE_READS.getOrDefault(level.getServer(), Set.of()).contains(column);
        boolean possibleMining = MINING_SOURCE_READS.getOrDefault(level.getServer(), Set.of()).contains(column);
        boolean possibleForest = FOREST_SOURCE_READS.getOrDefault(level.getServer(), Set.of()).contains(column);
        var address = BODY_READ_HOSTS.get(level.getServer());
        if (!possibleField && !possibleForest && !possibleMining && !catalogue.containsKey(column)) return read; // Genesis precedes active owned sources.
        var declarations = catalogue.getOrDefault(column, List.of());
        var hosted = address == null ? BODY_READ_HOSTS.computeIfAbsent(level.getServer(), ignored -> new CompletableFuture<>()) : address;
        var restoring = read.thenCompose(raw -> hosted.thenCompose(host -> host.stockSources().thenComposeAsync(port -> {
            var chain = CompletableFuture.completedFuture(raw.map(net.minecraft.nbt.CompoundTag::copy).orElse(null));
            for (var declaration : declarations) chain = chain.thenCompose(image -> port.restore(level, declaration, image));
            // Independent native source domains share only this before-exposure stage.
            return chain.thenCompose(image -> !possibleField ? CompletableFuture.completedFuture(image) : host.fieldSources().thenComposeAsync(fields -> fields.restore(level, column, image, edits), FrontierV3StoredTerrainInspection.loadExecutor(level)))
                    .thenCompose(image -> !possibleForest ? CompletableFuture.completedFuture(image) : host.forestrySources().thenComposeAsync(forest -> forest.restore(level, column, image, edits), FrontierV3StoredTerrainInspection.loadExecutor(level)))
                    .thenCompose(image -> !possibleMining ? CompletableFuture.completedFuture(image) : host.miningSources().thenComposeAsync(mines -> mines.restore(level, column, image, edits), FrontierV3StoredTerrainInspection.loadExecutor(level)))
                    .thenComposeAsync(image -> FrontierV3StoredSourcePresentation.persistBeforeExposure(raw, image,
                            saved -> level.getChunkSource().chunkMap.write(column, saved)), FrontierV3StoredTerrainInspection.loadExecutor(level));
        }, FrontierV3StoredTerrainInspection.loadExecutor(level))));
        var delivered = new CompletableFuture<Optional<net.minecraft.nbt.CompoundTag>>();
        restoring.whenComplete((image, failure) -> {
            if (failure == null) delivered.complete(image);
            // ChunkMap treats ordinary failed loads as replaceable empty chunks.
            // An unavailable canonical owner must never authorize that replacement.
            else delivered.completeExceptionally(new SourceLoadFailure(failure));
        });
        return delivered;
    }
    private static final class SourceLoadFailure extends Error {
        private static final long serialVersionUID = 1L;
        SourceLoadFailure(Throwable cause) { super("cannot restore the owned source image before chunk admission", cause); }
    }

    static void tickNative(MinecraftServer server) {
        var host = get(server); if (host != null) host.tickNative();
    }
    static boolean contains(MinecraftServer server) { return PERSISTENT_HOSTS.containsKey(server); }
    static FrontierV3PersistentHost get(MinecraftServer server) {
        var binding = PERSISTENT_HOSTS.get(server); return binding == null ? null : binding.host();
    }
    static void stop(MinecraftServer server) {
        STOCK_SOURCE_READS.remove(server); FIELD_SOURCE_READS.remove(server); FOREST_SOURCE_READS.remove(server); MINING_SOURCE_READS.remove(server);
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
        start(server, genesis, equipment, resources, io.farfrontier.palemirror.frontier.v3.model.EconomicLedger.bootstrap(genesis.bootstrap()), Map.of());
    }
    /** Explicit finite genesis; finance and household actors own their initial facts. */
    static void start(MinecraftServer server, FrontierV3WorldGenesis.Prepared genesis,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentGenesis> equipment,
            List<io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockGenesis> resources,
            io.farfrontier.palemirror.frontier.v3.model.EconomicLedger finance,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.ResidentNutrition> nutrition) {
        declareSourceReadScopes(server, genesis.bootstrap());
        FrontierV3CheckpointStop.begin(server);
        var host = new FrontierV3PersistentHost(FrontierV3PhysicalWorld.require(server), genesis, equipment, resources, finance, nutrition);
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
