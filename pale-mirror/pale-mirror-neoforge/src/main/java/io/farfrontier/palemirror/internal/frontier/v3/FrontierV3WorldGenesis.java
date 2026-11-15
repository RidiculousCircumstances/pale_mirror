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
    private static final Map<ServerLevel,Prepared> LOADED=new WeakHashMap<>();
    private record Owner(java.util.function.BiConsumer<ServerLevel,FrontierRuleset> levelLoad,
                         java.util.function.BiFunction<ServerLevel,FrontierRuleset,Prepared> prepare,
                         java.util.function.BiConsumer<ServerLevel,FrontierBootstrap> validate) { }
    private static final Map<WorldGenesisSpec.Provider,Owner> OWNERS=Map.of(
            WorldGenesisSpec.Provider.AUTHORED_GRAYBOX,new Owner((level,rules)->{},(level,rules)->new Prepared(FrontierBootstrapper.create(
                    FrontierV3PhysicalWorld.WORLD_ID,level.getSeed(),rules),io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()),
                    FrontierV3GeneratedTerrainBaseline::requireAuthored),
            WorldGenesisSpec.Provider.NATURAL_NOISE,new Owner((level,rules)-> {
                if(LOADED.containsKey(level))throw new IllegalStateException("natural level prepared twice");
                LOADED.put(level,FrontierV3NaturalGenesis.prepare(level,rules));
            },(level,rules)->Objects.requireNonNull(LOADED.remove(level),"natural genesis must complete during level loading"),(level,bootstrap)-> {
                var survey=bootstrap.terrain().surveyedTerrain().orElseThrow(()->new IllegalStateException("natural bootstrap lost its terrain survey"));
                survey.requireWorld(FrontierV3PhysicalWorld.WORLD_ID,level.getSeed());
                if(!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator)
                        || bootstrap.ruleset().fields().agriculture().isPresent() || bootstrap.ruleset().extraction().geology().isPresent())
                    throw new IllegalStateException("natural genesis cannot declare a synthetic terrain baseline");
            }));
    static {
        if(!OWNERS.keySet().equals(EnumSet.allOf(WorldGenesisSpec.Provider.class)))throw new ExceptionInInitializerError("incomplete genesis owners");
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void loaded(net.neoforged.neoforge.event.level.LevelEvent.Load event) {
        if(event.getLevel() instanceof ServerLevel level && FrontierV3PhysicalWorld.isPhysical(level)
                && FrontierV3ServerLifecycle.v3LaunchOwnsPhysicalWorld()) {
            var rules=FrontierV3WorldgenSettings.ruleset();OWNERS.get(rules.genesis().provider()).levelLoad().accept(level,rules);
            var prepared = LOADED.get(level);
            if (prepared != null) FrontierV3PersistentHosts.declareStockSources(level, initialResources(prepared).stock());
        }
    }
    @net.neoforged.bus.api.SubscribeEvent
    public static void unloaded(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level)LOADED.remove(level);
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
