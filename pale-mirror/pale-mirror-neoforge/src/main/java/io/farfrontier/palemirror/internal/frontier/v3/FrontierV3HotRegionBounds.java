package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import net.minecraft.world.level.ChunkPos;

/** Operator request, not a movement boundary. Includes the native FULL halo of level-31 tickets. */
record FrontierV3HotRegionBounds(int minX, int minZ, int maxX, int maxZ) {
    static final int MAX_CORE_COLUMNS = 256, MAX_FULL_COLUMNS = 512;
    FrontierV3HotRegionBounds {
        if (minX > maxX || minZ > maxZ || minX < -29_999_984 || minZ < -29_999_984 || maxX > 29_999_983 || maxZ > 29_999_983)
            throw new IllegalArgumentException("invalid HOT area coordinates/order");
        long width = ((long) maxX >> 4) - (minX >> 4) + 1, depth = ((long) maxZ >> 4) - (minZ >> 4) + 1;
        if (width * depth > MAX_CORE_COLUMNS || (width + 4) * (depth + 4) > MAX_FULL_COLUMNS)
            throw new IllegalArgumentException("HOT area exceeds256 core/512 FULL columns including native halo");
    }
    boolean contains(int chunkX, int chunkZ) { return chunkX >= (minX >> 4) && chunkX <= (maxX >> 4) && chunkZ >= (minZ >> 4) && chunkZ <= (maxZ >> 4); }
    boolean includesHalo(int chunkX, int chunkZ) { return chunkX >= (minX >> 4) - 2 && chunkX <= (maxX >> 4) + 2 && chunkZ >= (minZ >> 4) - 2 && chunkZ <= (maxZ >> 4) + 2; }
    List<ChunkPos> core() { return columns(0); }
    List<ChunkPos> full() { return columns(2); }
    private List<ChunkPos> columns(int halo) {
        var result = new ArrayList<ChunkPos>();
        for (int x = (minX >> 4) - halo; x <= (maxX >> 4) + halo; x++)
            for (int z = (minZ >> 4) - halo; z <= (maxZ >> 4) + halo; z++) result.add(new ChunkPos(x, z));
        return List.copyOf(result);
    }
}
