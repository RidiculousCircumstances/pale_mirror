package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import net.minecraft.world.level.ChunkPos;

/** Finite disconnected operator areas. Gaps are never loaded or treated as HOT demand. */
final class FrontierV3HotRegionSelection {
    private static final int MAX_AREAS = 12, MAX_CORE = 1024, MAX_FULL = 2048;
    final List<FrontierV3HotRegionBounds> areas;
    final List<ChunkPos> core, full;

    FrontierV3HotRegionSelection(List<FrontierV3HotRegionBounds> areas) {
        if (areas.isEmpty() || areas.size() > MAX_AREAS) throw new IllegalArgumentException("select1..12 HOT areas");
        this.areas = List.copyOf(areas);
        var selected = new LinkedHashSet<ChunkPos>();
        var halo = new LinkedHashSet<ChunkPos>();
        for (var area : this.areas) { selected.addAll(area.core()); halo.addAll(area.full()); }
        if (selected.size() > MAX_CORE || halo.size() > MAX_FULL)
            throw new IllegalArgumentException("HOT selection exceeds1024 core/2048 FULL columns in total");
        core = List.copyOf(selected); full = List.copyOf(halo);
    }

    static FrontierV3HotRegionSelection parse(String value) {
        var parts = value.split(";", -1);
        if (parts.length > MAX_AREAS) throw new IllegalArgumentException("select1..12 HOT areas");
        var areas = new ArrayList<FrontierV3HotRegionBounds>();
        for (var part : parts) {
            var coordinates = part.trim().split(",", -1);
            if (coordinates.length != 4) throw new IllegalArgumentException("areas must be minX,minZ,maxX,maxZ separated by semicolons");
            try {
                areas.add(new FrontierV3HotRegionBounds(Integer.parseInt(coordinates[0].trim()), Integer.parseInt(coordinates[1].trim()),
                        Integer.parseInt(coordinates[2].trim()), Integer.parseInt(coordinates[3].trim())));
            } catch (NumberFormatException invalid) { throw new IllegalArgumentException("HOT area coordinates must be integers", invalid); }
        }
        return new FrontierV3HotRegionSelection(areas);
    }

    boolean contains(int x, int z) { return areas.stream().anyMatch(area -> area.contains(x, z)); }
    boolean includesHalo(int x, int z) { return areas.stream().anyMatch(area -> area.includesHalo(x, z)); }
}
