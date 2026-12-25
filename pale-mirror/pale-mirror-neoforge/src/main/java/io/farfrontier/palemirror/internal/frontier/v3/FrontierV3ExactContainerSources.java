package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove;
import net.minecraft.server.level.ServerLevel;

/** Reads an explicitly declared shared provider. This cache never adopts its inventory or native lease. */
final class FrontierV3ExactContainerSources {
    private FrontierV3ExactContainerSources() { }
    static EquipmentContainerMove.Source resolve(ServerLevel level,FrontierV3SecurityOwners.Bindings bindings,SubjectId id) {
        var source = bindings.equipmentSources().get(id);
        // Production capacity has not moved to its persistent owner yet.
        return source != null && source.capacityAuthority() == EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS ? source : null;
    }
}
