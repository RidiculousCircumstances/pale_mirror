package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/** Captured generation inputs shared by atlas/travel. Sampling never loads or requests a native chunk. */
final class FrontierV3GeneratorForecast {
    record Definition(JsonElement encoded, Function<BooleanSupplier, FrontierV3GeneratorForecast> create) {
        FrontierV3GeneratorForecast open(BooleanSupplier cancelled) { return create.apply(cancelled); }
    }
    record Surface(int firstAir, Holder<Biome> biome, boolean wet) { }
    final NoiseBasedChunkGenerator generator;
    final RandomState random;
    final FrontierV3NoiseColumnSampler columns;
    private FrontierV3GeneratorForecast(NoiseBasedChunkGenerator generator, RandomState random,
            LevelHeightAccessor height, BooleanSupplier cancelled) {
        this.generator = generator; this.random = random;
        columns = new FrontierV3NoiseColumnSampler(generator, random, height, cancelled);
    }
    /** Capture on the native owner; create the independent sampler on a leased preparation thread. */
    static Definition capture(ServerLevel level) {
        long seed = level.getSeed(); var registry = level.registryAccess();
        var ops = RegistryOps.create(JsonOps.INSTANCE, registry);
        var encoded = ChunkGenerator.CODEC.encodeStart(ops, level.getChunkSource().getGenerator()).getOrThrow();
        var height = LevelHeightAccessor.create(level.getMinBuildHeight(), level.getHeight());
        return new Definition(encoded, cancelled -> {
            var generator = (NoiseBasedChunkGenerator) ChunkGenerator.CODEC.parse(ops, encoded).getOrThrow();
            var random = RandomState.create(generator.generatorSettings().value(), registry.lookupOrThrow(Registries.NOISE), seed);
            return new FrontierV3GeneratorForecast(generator, random, height, cancelled);
        });
    }
    Surface surface(int x, int z) { return surface(x, z, false); }
    boolean riverOrOcean(int x, int z) {
        var biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x),
                QuartPos.fromBlock(generator.getSeaLevel()), QuartPos.fromBlock(z), random.sampler());
        return biome.is(net.minecraft.tags.BiomeTags.IS_RIVER) || biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN);
    }
    Surface surface(int x, int z, boolean classifyWater) {
        int y = columns.firstAir(x, z);
        var biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x),
                QuartPos.fromBlock(Math.max(y, generator.getSeaLevel())), QuartPos.fromBlock(z), random.sampler());
        return new Surface(y, biome, classifyWater && columns.firstWorldSurface(x, z) > y);
    }
}
