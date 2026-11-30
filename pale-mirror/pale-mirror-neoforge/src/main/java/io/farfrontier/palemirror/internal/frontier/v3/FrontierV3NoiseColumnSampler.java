package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.*;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Query-local exact generator columns. No native chunks are requested or generator settings altered.
 * The search owner caches and budgets unique columns. Aquifer pressure can produce solid barriers
 * even at negative terrain density, so a density-only approximation is not an ocean-floor query. */
final class FrontierV3NoiseColumnSampler {
    private final NoiseBasedChunkGenerator generator;
    private final RandomState random;
    private final LevelHeightAccessor height;
    private final BooleanSupplier cancelled;
    private int columnsSampled;

    FrontierV3NoiseColumnSampler(NoiseBasedChunkGenerator generator,RandomState random,
                               LevelHeightAccessor height,BooleanSupplier cancelled) {
        this.generator=Objects.requireNonNull(generator);this.random=Objects.requireNonNull(random);
        this.height=Objects.requireNonNull(height);this.cancelled=Objects.requireNonNull(cancelled);
    }
    int columnsSampled() { return columnsSampled; }
    int firstAir(int x,int z) {
        check();
        int result=generator.getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,height,random);
        columnsSampled++;check();return result;
    }
    int firstWorldSurface(int x, int z) {
        check();
        int result = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, height, random);
        columnsSampled++; check(); return result;
    }
    private void check() {
        if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException("column survey cancelled");
    }
}
