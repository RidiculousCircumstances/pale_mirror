package io.farfrontier.palemirror.frontier.v3.model.land;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingVolume;

/** Ground a town keeps for its houses, workshops and streets. It is derived from the retained building plots, so it
 * follows the town when the town grows and is never stored. Husbandry belongs outside; the farm is part of the
 * husbandry and does not stretch the town. Bounds are inclusive. */
public record SettlementTerritory(int minX, int minZ, int maxX, int maxZ) {
    public SettlementTerritory {
        if (minX > maxX || minZ > maxZ) throw new IllegalArgumentException("empty settlement territory");
    }
    /** @param margin blocks kept free around the outermost plots */
    public static SettlementTerritory of(Settlement home, int margin) {
        var farms = home.structures().stream().filter(building -> building.kind() == StructureKind.FARM)
                .map(SettlementStructure::id).collect(java.util.stream.Collectors.toSet());
        return around(home.layout().plots().values().stream().filter(plot -> !farms.contains(plot.buildingId()))
                .map(SettlementLayout.Plot::bounds).toList(), margin);
    }
    public static SettlementTerritory around(java.util.Collection<BuildingVolume> plots, int margin) {
        if (margin < 0) throw new IllegalArgumentException("negative settlement margin");
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (var box : plots) {
            minX = Math.min(minX, box.min().x()); maxX = Math.max(maxX, box.max().x() - 1);
            minZ = Math.min(minZ, box.min().z()); maxZ = Math.max(maxZ, box.max().z() - 1);
        }
        return new SettlementTerritory(minX - margin, minZ - margin, maxX + margin, maxZ + margin);
    }
    public boolean contains(int x, int z) { return x >= minX && x <= maxX && z >= minZ && z <= maxZ; }
}
