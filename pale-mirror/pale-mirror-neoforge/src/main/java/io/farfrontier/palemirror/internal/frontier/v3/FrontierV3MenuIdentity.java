package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.inventory.AbstractContainerMenu;

/** Identity of one native menu instance. A reused network container ID is insufficient. */
public interface FrontierV3MenuIdentity {
    long frontierV3$menuIncarnation();
    static long allocate() {
        return FrontierV3NativeOperationMarkers.lifetime(new net.minecraft.nbt.CompoundTag());
    }
    static long current(AbstractContainerMenu menu) {
        if(!(menu instanceof FrontierV3MenuIdentity identity) || identity.frontierV3$menuIncarnation()<1)
            throw new IllegalStateException("native menu lacks its instance identity");
        return identity.frontierV3$menuIncarnation();
    }
}
