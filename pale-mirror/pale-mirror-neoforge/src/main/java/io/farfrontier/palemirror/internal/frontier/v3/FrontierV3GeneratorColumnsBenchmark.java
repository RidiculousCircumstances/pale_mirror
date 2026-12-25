package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Bounded comparison of exact native column queries on one captured generator; no chunk access. */
final class FrontierV3GeneratorColumnsBenchmark {
    private record Sample(int firstAir, boolean wet, long cpuNanos, long elapsedNanos) { }
    private static Sample sample(FrontierV3NoiseColumnSampler columns, int x, int z, boolean combined) {
        long cpu = FrontierV3CpuTime.read(), wall = System.nanoTime();
        FrontierV3NoiseColumnSampler.Surface surface;
        if (combined) surface = columns.surface(x, z);
        else {
            int floor = columns.firstAir(x, z);
            surface = new FrontierV3NoiseColumnSampler.Surface(floor, columns.firstWorldSurface(x, z) > floor);
        }
        return new Sample(surface.firstAir(), surface.wet(), FrontierV3CpuTime.read() - cpu, System.nanoTime() - wall);
    }
    static Map<String, Object> compare(FrontierV3GeneratorForecast.Definition definition, int x, int z, BooleanSupplier cancelled) {
        var columns = definition.open(cancelled).columns;
        var rows = new ArrayList<Map<String, Object>>();
        long baseline = 0, combined = 0; int wet = 0;
        // Discard warmup and alternate measurement order; each measured position is unique.
        for (int i = -4; i < 16; i++) {
            int px = x + Math.floorMod(i, 4) * 32 - 48, pz = z + Math.floorDiv(i, 4) * 32 - 48;
            Sample before, after;
            if ((i & 1) == 0) { before = sample(columns, px, pz, false); after = sample(columns, px, pz, true); }
            else { after = sample(columns, px, pz, true); before = sample(columns, px, pz, false); }
            if (before.firstAir() != after.firstAir() || before.wet() != after.wet())
                throw new IllegalStateException("native column mismatch at " + px + "," + pz + ": " + before + " vs " + after);
            if (i < 0) continue;
            baseline += before.cpuNanos(); combined += after.cpuNanos(); if (after.wet()) wet++;
            rows.add(Map.of("x", px, "z", pz, "baseline", before, "combined", after));
        }
        return Map.of("format", "pm-native-column-comparison-v1", "evidence", "EXACT_GENERATOR_BEFORE_FEATURES",
                "parityChecks", rows.size(), "wetColumns", wet, "baselineCpuNanos", baseline,
                "combinedCpuNanos", combined, "samples", rows);
    }
    private FrontierV3GeneratorColumnsBenchmark() { }
}
