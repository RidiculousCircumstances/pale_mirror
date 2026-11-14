package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.world.entity.npc.Villager;

/** Shared native station witness used by independent equipment and resource owners. */
final class FrontierV3EquipmentServicePort {
    private static final double STATION_BODY_RADIUS_SQUARED = 0.5625D;
    private FrontierV3EquipmentServicePort() { }
    static boolean bodyAtAssignedStation(Villager resident, BlockPosition support) {
        double dx = resident.getX() - (support.x() + 0.5D);
        double dy = resident.getY() - (support.y() + 1.0D);
        double dz = resident.getZ() - (support.z() + 0.5D);
        return dx * dx + dy * dy + dz * dz <= STATION_BODY_RADIUS_SQUARED;
    }
}
