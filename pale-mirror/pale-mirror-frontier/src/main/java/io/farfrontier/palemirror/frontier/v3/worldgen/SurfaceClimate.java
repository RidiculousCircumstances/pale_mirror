package io.farfrontier.palemirror.frontier.v3.worldgen;

import java.util.Objects;

/** Native biome/climate facts at the exact surveyed ground; no economic role or crop permission. */
public record SurfaceClimate(String biome, int baseTemperatureMilli, int downfallMilli,
                             boolean precipitation, boolean frostAtSurface) {
    public SurfaceClimate {
        Objects.requireNonNull(biome);
        if(!biome.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || biome.length()>256
                || baseTemperatureMilli < -100_000 || baseTemperatureMilli > 100_000
                || downfallMilli < -10_000 || downfallMilli > 10_000)
            throw new IllegalArgumentException("unsupported surface climate declaration: "+biome
                    +" temperatureMilli="+baseTemperatureMilli+" downfallMilli="+downfallMilli);
    }
}
