package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.*;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Query-local exact generator columns. No native chunks are requested or generator settings altered.
 * The search owner caches and budgets unique columns. Aquifer pressure can produce solid barriers
 * even at negative terrain density, so a density-only approximation is not an ocean-floor query. */
final class FrontierV3NoiseColumnSampler {
    record Surface(int firstAir, boolean wet) { }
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
    /** WORLD_SURFACE accepts non-air, OCEAN_FLOOR accepts motion-blocking states.
     * The first floor ends the same native descending iterator. Any non-air
     * state encountered earlier is exactly the former worldSurface > floor test.
     * No-floor and all-air columns retain the native minimum-height fallback. */
    Surface surface(int x, int z) {
        check();
        var floor = Heightmap.Types.OCEAN_FLOOR_WG.isOpaque();
        var world = Heightmap.Types.WORLD_SURFACE_WG.isOpaque();
        boolean[] wet = {false};
        int y = ((io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3NoiseColumnAccessor) generator)
                .frontierV3$iterateColumn(height, random, x, z, null, state -> {
                    if (floor.test(state)) return true;
                    if (world.test(state)) wet[0] = true;
                    return false;
                }).orElse(height.getMinBuildHeight());
        columnsSampled++; check(); return new Surface(y, wet[0]);
    }
    private void check() {
        if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException("column survey cancelled");
    }
}
