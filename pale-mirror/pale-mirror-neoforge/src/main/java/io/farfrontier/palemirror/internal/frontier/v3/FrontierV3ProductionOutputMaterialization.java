package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** First COLD birth projection, authorized by the committed creation and exact provider allocation.
 * Native receipts remain open until the resource departs; an empty cell after an unknown attempt never permits replay. */
final class FrontierV3ProductionOutputMaterialization {
    private static final FrontierV3OperationReceipt.Protocol PROTOCOL=FrontierV3OperationReceipt.Protocol.PRODUCTION_OUTPUT;
    private FrontierV3ProductionOutputMaterialization() { }
    private static String key(ManufacturedEquipmentOrigin request){return request.operation().id().value().value();}
    static boolean ready(ServerLevel level,ProductionOutputAdmission admission) {
        if(admission.request().completion().stage()!=ProductionStationRecipeChanged.Stage.COLD_COMPLETED)return true;
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(PROTOCOL,admission.target().subject(),key(admission.request())).orElse(null);
        return operation!=null && !operation.cancelled() && operation.applied().equals(operation.declaration().participants())
                && FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())
                && journal.durableOperation(operation.ticket());
    }
    static void advance(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            ProductionOutputAdmission admission,FrontierV3SecurityOwners.EquipmentHandle owner,Runnable wake) {
        var request=admission.request();var state=runtime.decodedState().orElse(null);var current=owner.state().orElse(null);
        if(state==null || current==null || !current.owner().equals(admission.target()) || !current.item().equals(request.item())
                || current.retired() || current.transfer().isPresent() || current.containerMove().pending().isPresent() || current.combatPending())return;
        var slot=(InventoryCustody.ContainerSlot)request.item().custody();var provider=state.inventory().containers().get(slot.containerId());
        if(provider==null || !IndependentContainerSlot.manufactured(request).equals(provider.independentSlots().get(slot.slot()))
                || !ReferenceContainerCustody.hasOperationalCustody(state,provider.id()) || ReferenceContainerCustody.blocksCanonicalUse(state,provider.id()))return;
        var physical=FrontierV3PhysicalContainer.loaded(level,state,provider.id()).orElse(null);if(physical==null)return;
        if(request.completion().stage()==ProductionStationRecipeChanged.Stage.HOT_COMPLETED) {
            if(!FrontierV3ProductionOutputSlots.matches(physical.inventory().getItem(slot.slot()),admission))
                FrontierV3ContainerSurfaceExecutor.reportConflictResult(runtime,provider.id());
            return; // A HOT receipt never authorizes reconstruction of a missing item.
        }
        if(ready(level,admission)) {
            if(!FrontierV3ProductionOutputSlots.matches(physical.inventory().getItem(slot.slot()),admission))
                FrontierV3ContainerSurfaceExecutor.reportConflictResult(runtime,provider.id());
            return;
        }
        var port=FrontierV3OperationChunks.current(level,physical.position());var stack=FrontierV3OwnedExactAddress.materializedStack(current.owner(),current.item());
        var image=new CompoundTag();image.putString("container",provider.id().value());image.putInt("slot",slot.slot());
        image.putLong("providerIncarnation",physical.persistence().get().identity().incarnation());image.put("item",stack.save(level.registryAccess()));
        var declaration=new FrontierV3OperationReceipt.Declaration(PROTOCOL,owner.owner.subject(),key(request),FrontierV3OperationFingerprint.of(image),Set.of(port.identity()));
        var journal=FrontierV3OperationLedger.get(level);var previous=journal.find(PROTOCOL,owner.owner.subject(),key(request)).orElse(null);
        if(previous!=null && !previous.declaration().equals(declaration)) {
            FrontierV3ContainerSurfaceExecutor.reportConflictResult(runtime,provider.id());return;
        }
        var result=FrontierV3MinecraftOperation.applyDeferred(level,declaration,List.of(port),
                ()->physical.inventory().getItem(slot.slot()).isEmpty() && owner.state().filter(value->value.currentItem().filter(request.item()::equals).isPresent()
                        && value.containerMove().pending().isEmpty() && value.transfer().isEmpty()).isPresent()
                    && runtime.decodedState().filter(value->IndependentContainerSlot.manufactured(request).equals(value.inventory().containers().get(provider.id())
                            .independentSlots().get(slot.slot())) && ReferenceContainerCustody.hasOperationalCustody(value,provider.id())).isPresent(),
                FrontierV3NativeEffect.observed(()->{physical.inventory().setItem(slot.slot(),stack);physical.inventory().setChanged();return true;}),
                ()->FrontierV3ProductionOutputSlots.matches(physical.inventory().getItem(slot.slot()),admission));
        journal.find(declaration).ifPresent(operation->journal.notifyWhenDurable(operation.ticket(),wake));
        if(!result.pending() && !result.complete())FrontierV3ContainerSurfaceExecutor.reportConflictResult(runtime,provider.id());
    }
    static Optional<CompletableFuture<Void>> close(ServerLevel level,ProductionOutputAdmission admission) {
        if(admission.request().completion().stage()!=ProductionStationRecipeChanged.Stage.COLD_COMPLETED)return Optional.of(CompletableFuture.completedFuture(null));
        var journal=FrontierV3OperationLedger.get(level);var operation=journal.find(PROTOCOL,admission.target().subject(),key(admission.request())).orElse(null);
        if(operation==null)return Optional.of(CompletableFuture.completedFuture(null));
        if(!operation.cancelled() && (!operation.applied().equals(operation.declaration().participants())
                || !FrontierV3MinecraftOperation.recoverOutcome(level,operation.ticket())))return Optional.empty();
        journal.closeOwner(operation.ticket());if(journal.require(operation.ticket()).retirable())journal.retire(operation.ticket());
        return Optional.of(journal.persistAsync(level).thenApply(ignored->null));
    }
}
