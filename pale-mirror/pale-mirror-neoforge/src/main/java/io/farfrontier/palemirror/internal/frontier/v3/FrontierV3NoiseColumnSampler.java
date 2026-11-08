package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import java.util.LinkedHashMap;
import java.util.function.BooleanSupplier;

/**
 * Query-local density-column sampler, retaining at most four native interpolation rows.
 * Only the pre-surface OCEAN_FLOOR height is supported: aquifer fluid and ore palette
 * cannot change whether positive terrain density supplies solid support. Neither
 * settings nor chunks belonging to the actual generator are modified.
 */
final class FrontierV3NoiseColumnSampler {
    private static final int MAX_ROWS = 4;
    private enum NoStructures implements DensityFunctions.BeardifierOrMarker {
        INSTANCE;
        @Override public double compute(DensityFunction.FunctionContext context) { return 0; }
        @Override public double minValue() { return 0; }
        @Override public double maxValue() { return 0; }
    }
    private final NoiseGeneratorSettings settings;
    private final NoiseSettings noise;
    private final RandomState random;
    private final BooleanSupplier cancelled;
    private final LinkedHashMap<Integer, Row> rows = new LinkedHashMap<>(8,0.75f,true);
    private int rowsBuilt;

    FrontierV3NoiseColumnSampler(NoiseBasedChunkGenerator generator, RandomState random,
                               LevelHeightAccessor height, BooleanSupplier cancelled) {
        var source = generator.generatorSettings().value();
        if (!net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG.isOpaque().test(source.defaultBlock())
                || net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG.isOpaque().test(source.defaultFluid()))
            throw new IllegalArgumentException("density-only survey requires solid default terrain and non-solid default fluid");
        this.settings = new NoiseGeneratorSettings(source.noiseSettings(),source.defaultBlock(),source.defaultFluid(),
                source.noiseRouter(),source.surfaceRule(),source.spawnTarget(),source.seaLevel(),true,false,false,source.useLegacyRandomSource());
        this.noise = source.noiseSettings().clampToHeightAccessor(height);
        this.random = random; this.cancelled = cancelled;
    }
    int rowsBuilt() { return rowsBuilt; }
    int firstAir(int x, int z) {
        check();
        if (noise.height() < noise.getCellHeight()) return noise.minY();
        int rowZ = Math.floorDiv(z,noise.getCellWidth()) * noise.getCellWidth();
        Row row = rows.get(rowZ);
        if (row == null) {
            if (rows.size() == MAX_ROWS) rows.remove(rows.keySet().iterator().next());
            row = new Row(random,noise,settings,rowZ); rows.put(rowZ,row); rowsBuilt++;
        }
        return row.height(x,z);
    }
    private void check() {
        if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException("column survey cancelled");
    }
    private final class Row extends NoiseChunk {
        private final int cellHeight, cellWidth, cellCountY, minCellY;
        Row(RandomState random, NoiseSettings noise, NoiseGeneratorSettings settings, int z) {
            // Fluid state is irrelevant to OCEAN_FLOOR support; using AIR avoids
            // aquifer indexing outside a native chunk while traversing a query row.
            super(1,random,0,z,noise,NoStructures.INSTANCE,settings,
                    (x,y,bz) -> new Aquifer.FluidStatus(settings.seaLevel(),Blocks.AIR.defaultBlockState()),Blender.empty());
            cellHeight = noise.getCellHeight(); cellWidth = noise.getCellWidth();
            cellCountY = noise.height()/cellHeight; minCellY = Math.floorDiv(noise.minY(),cellHeight);
        }
        int height(int x, int z) {
            initializeForFirstCellX();
            try {
                // Populate both native boundary slices at this requested X cell;
                // coordinates need not be consecutive and negative cells retain floor division.
                int cellX = Math.floorDiv(x,cellWidth);
                advanceCellX(cellX-1); swapSlices(); advanceCellX(cellX);
                double dx = (double)Math.floorMod(x,cellWidth)/cellWidth;
                double dz = (double)Math.floorMod(z,cellWidth)/cellWidth;
                for (int cy=cellCountY-1;cy>=0;cy--) {
                    check(); selectCellYZ(cy,0);
                    for (int dy=cellHeight-1;dy>=0;dy--) {
                        int y=(minCellY+cy)*cellHeight+dy;
                        updateForY(y,(double)dy/cellHeight); updateForX(x,dx); updateForZ(z,dz);
                        var block=getInterpolatedState();
                        if (block == null || Heightmap.Types.OCEAN_FLOOR_WG.isOpaque().test(block)) return y+1;
                    }
                }
                return noise.minY();
            } finally { stopInterpolation(); }
        }
    }
}
