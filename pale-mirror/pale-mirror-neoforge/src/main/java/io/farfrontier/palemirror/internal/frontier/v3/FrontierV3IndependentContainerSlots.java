package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.server.level.ServerLevel;

/** Native bridge to the explicitly declared provider's capacity owner, never to a second item ledger. */
final class FrontierV3IndependentContainerSlots {
    enum Allocation { READY,WAITING,REFUSED }
    private FrontierV3IndependentContainerSlots() { }
    static Allocation delegate(ServerLevel level,EquipmentContainerMove.Source source,IndependentContainerSlot grant) {
        if(source.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS)return Allocation.READY;
        var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());var state=runtime==null?null:runtime.decodedState().orElse(null);
        if(state==null)return Allocation.WAITING;
        var provider=state.inventory().containers().get(source.container().id());if(provider==null)return Allocation.REFUSED;
        var previous=provider.independentSlots().get(grant.slot().slot());
        if(grant.equals(previous))return Allocation.READY;
        if(previous!=null)return Allocation.REFUSED;
        var result=FrontierV3CommandSubmission.propose(runtime,"independent-slot-delegated",provider.id().value(),
                new IndependentContainerSlotChanged(grant,new IndependentContainerSlotChanged.Delegated(source.custody().authorityEpoch())));
        return result instanceof CommandResult.Rejected?Allocation.REFUSED:Allocation.WAITING;
    }
    static boolean holds(ServerLevel level,EquipmentContainerMove.Source source,InventoryCustody.ContainerSlot slot,CanonicalOwnerId receiver) {
        if(source.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS)return true;
        var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());var state=runtime==null?null:runtime.decodedState().orElse(null);
        var provider=state==null?null:state.inventory().containers().get(source.container().id());
        var grant=provider==null?null:provider.independentSlots().get(slot.slot());
        return grant!=null && grant.slot().equals(slot) && grant.receiver().equals(receiver);
    }
    /** The resource still retains its terminal observation until this provider has durably released the old allocation. */
    static boolean release(ServerLevel level,EquipmentContainerMove.Source source,int slot,CanonicalOwnerId receiver,IndependentContainerSlotChanged.ReleaseProof proof) {
        if(source.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS)return true;
        var runtime=FrontierV3ServerLifecycle.runtimeFor(level.getServer());var state=runtime==null?null:runtime.decodedState().orElse(null);
        if(state==null)return false;
        var provider=state.inventory().containers().get(source.container().id());if(provider==null)return false;
        var grant=provider.independentSlots().get(slot);
        if(grant==null || !grant.receiver().equals(receiver) || grant.cause() instanceof IndependentContainerSlot.Manufacture)return true;
        FrontierV3CommandSubmission.submit(runtime,"independent-slot-released",provider.id().value(),new IndependentContainerSlotChanged(
                grant,new IndependentContainerSlotChanged.Released(proof)));return false;
    }
}
