package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

/** Exact pre-load source evidence shared by route construction and repair recovery. */
final class RouteMaterialSource {
    private RouteMaterialSource() { }

    static boolean matches(ExactInventory inventory, SubjectId sourceItemId, int count) {
        ExactItemStack source = inventory.items().get(sourceItemId);
        if (count == 0) return source == null;
        if (source == null || source.count() != count || !(source.custody() instanceof InventoryCustody.ContainerSlot slot)
                || !slot.containerId().equals(FrontierRouteNetwork.MAINTENANCE_CONTAINER)) return false;
        ContainerSurface surface = inventory.surfaces().get(slot.containerId());
        return surface != null && surface.status() == ContainerSurfaceStatus.ACTIVE;
    }
}
