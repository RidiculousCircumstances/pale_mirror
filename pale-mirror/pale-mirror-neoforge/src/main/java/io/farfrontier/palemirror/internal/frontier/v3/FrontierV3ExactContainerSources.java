package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove;
import net.minecraft.server.level.ServerLevel;

/** Reads an explicitly declared shared provider. This cache never adopts its inventory or native lease. */
final class FrontierV3ExactContainerSources {
    private FrontierV3ExactContainerSources() { }
    static EquipmentContainerMove.Source resolve(ServerLevel level,FrontierV3SecurityOwners.Bindings bindings,SubjectId id) {
        var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());var state=runtime==null?null:runtime.decodedState().orElse(null);
        var record=state==null?null:state.inventory().containers().get(id);
        if(record==null)return bindings.equipmentSources().get(id);
        var surface=state.inventory().surfaces().get(id);var lease=state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(id));
        if(surface==null || !surface.fixed() || surface.status()!=ContainerSurfaceStatus.ACTIVE || lease==null
                || !ReferenceContainerCustody.hasOperationalCustody(state,id) || ReferenceContainerCustody.blocksCanonicalUse(state,id))return null;
        var output=FrontierV3ProductionOutputSlots.retained(state,id);
        if(output.isPresent() && !FrontierV3ProductionOutputMaterialization.ready(level,output.orElseThrow()))return null;
        EquipmentContainerMove.Source source=switch(record.purpose()) {
            case RESOURCE_STORAGE->new EquipmentContainerMove.Storage(record,surface,lease,EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER);
            case PRODUCTION_STATION->new EquipmentContainerMove.StationOutput(record,surface,lease);
            default->null;
        };
        if(source!=null)bindings.provider(source);return source;
    }
}
