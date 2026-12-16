package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import java.util.*;

/** Closed production genesis composition. Provider identity is declared by the immutable profile. */
@net.neoforged.fml.common.EventBusSubscriber(modid=io.farfrontier.palemirror.PaleMirrorMod.MOD_ID)
public final class FrontierV3WorldGenesis {
    record Prepared(FrontierBootstrap bootstrap,io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState forest) { }
    private record Preparation(java.util.concurrent.CompletableFuture<Prepared> result,Thread coordinator) { }
    private static final Map<ServerLevel,Preparation> LOADED=new java.util.concurrent.ConcurrentHashMap<>();
    private record Owner(java.util.function.BiConsumer<ServerLevel,FrontierRuleset> levelLoad,
                         java.util.function.BiFunction<ServerLevel,FrontierRuleset,Prepared> prepare,
                         java.util.function.BiConsumer<ServerLevel,FrontierBootstrap> validate) { }
    private static final Map<WorldGenesisSpec.Provider,Owner> OWNERS=Map.of(
            WorldGenesisSpec.Provider.AUTHORED_GRAYBOX,new Owner((level,rules)->{},(level,rules)->new Prepared(FrontierBootstrapper.create(
                    FrontierV3PhysicalWorld.WORLD_ID,level.getSeed(),rules),io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()),
                    FrontierV3GeneratedTerrainBaseline::requireAuthored),
            WorldGenesisSpec.Provider.NATURAL_NOISE,new Owner((level,rules)-> {
                if(LOADED.containsKey(level))throw new IllegalStateException("natural level prepared twice");
                var result=new java.util.concurrent.CompletableFuture<Prepared>();
                var coordinator=Thread.ofVirtual().name("PM-NativePreparation").unstarted(()-> {
                    try {
                        // Build the immutable serializer registry on the existing
                        // preparation lane, before native bodies/player admission.
                        // First physical confirmation must not initialize the
                        // physical serializer inventory during an ordinary server tick.
                        FrontierV3OperationConfirmation.payloadCodecs();
                        result.complete(FrontierV3NaturalGenesis.prepare(level,rules));
                    }catch(Throwable error){result.completeExceptionally(error);}
                });
                LOADED.put(level,new Preparation(result,coordinator));coordinator.start();
            },(level,rules)->Objects.requireNonNull(LOADED.remove(level),"natural preparation was not started").result().join(),(level,bootstrap)-> {
                var survey=bootstrap.terrain().surveyedTerrain().orElseThrow(()->new IllegalStateException("natural bootstrap lost its terrain survey"));
                survey.requireWorld(FrontierV3PhysicalWorld.WORLD_ID,level.getSeed());
                if(!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator)
                        || bootstrap.ruleset().fields().agriculture().isPresent() || bootstrap.ruleset().extraction().geology().isPresent())
                    throw new IllegalStateException("natural genesis cannot declare a synthetic terrain baseline");
            }));
    static {
        if(!OWNERS.keySet().equals(EnumSet.allOf(WorldGenesisSpec.Provider.class)))throw new ExceptionInInitializerError("incomplete genesis owners");
    }
    // Chunky initializes at NORMAL ServerStarting, after levels are available.
    // A coordinator yields between bounded native windows; ordinary ticks and
    // the unchanged watchdog remain live while resident/player admission waits.
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void starting(net.neoforged.neoforge.event.server.ServerStartingEvent event) {
        if(FrontierV3ServerLifecycle.v3LaunchOwnsPhysicalWorld()) {
            var level=FrontierV3PhysicalWorld.require(event.getServer());
            var rules=FrontierV3WorldgenSettings.ruleset();
            if(rules.genesis().provider()==WorldGenesisSpec.Provider.NATURAL_NOISE && !net.neoforged.fml.ModList.get().isLoaded("chunky"))
                throw new IllegalStateException("natural geography preparation requires Chunky1.4.23");
            FrontierV3ServerLifecycle.beginSavedWorldRecovery(level);
            OWNERS.get(rules.genesis().provider()).levelLoad().accept(level,rules);
        }
    }
    static boolean ready(ServerLevel level,FrontierRuleset rules) {
        if(rules.genesis().provider()!=WorldGenesisSpec.Provider.NATURAL_NOISE)return true;
        var preparation=Objects.requireNonNull(LOADED.get(level),"natural preparation was not started");
        if(!preparation.result().isDone())return false;
        preparation.result().join();return true;
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void negotiating(net.neoforged.neoforge.event.entity.player.PlayerNegotiationEvent event) {
        var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if(LOADED.entrySet().stream().anyMatch(entry->entry.getKey().getServer()==server
                && (!entry.getValue().result().isDone() || entry.getValue().result().isCompletedExceptionally())))
            event.getConnection().disconnect(net.minecraft.network.chat.Component.literal("World preparation is in progress. Please reconnect when it is ready."));
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        LOADED.forEach((level,preparation)->{if(level.getServer()==event.getServer())cancel(level);});
    }
    private static void cancel(ServerLevel level) {
        var preparation=LOADED.remove(level);
        if(preparation!=null){preparation.result().completeExceptionally(new java.util.concurrent.CancellationException("native preparation stopped"));preparation.coordinator().interrupt();}
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void unloaded(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level)cancel(level);
    }
    static FrontierV3InitialResources initialResources(Prepared genesis) {
        return FrontierV3InitialResources.from(genesis.bootstrap(), FrontierWorldState.initial(genesis.bootstrap(), genesis.forest()).inventory());
    }
    static Prepared prepare(ServerLevel level,FrontierRuleset rules) {
        var prepared = OWNERS.get(rules.genesis().provider()).prepare().apply(level,rules);
        FrontierV3PersistentHosts.declareStockSources(level, initialResources(prepared).stock());
        return prepared;
    }
    static void validate(ServerLevel level,FrontierBootstrap bootstrap) {OWNERS.get(bootstrap.ruleset().genesis().provider()).validate().accept(level,bootstrap);}
    private FrontierV3WorldGenesis() { }
}
