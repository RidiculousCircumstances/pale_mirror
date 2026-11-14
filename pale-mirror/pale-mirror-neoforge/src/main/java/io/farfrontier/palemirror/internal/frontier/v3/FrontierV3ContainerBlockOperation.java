package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.*;
import java.util.function.Supplier;

/** Fixed-storage owner of an actual block replacement, before palette mutation/onRemove.
 * Slot drops keep their own custody owner; an emptying call cannot retire a provider. */
public final class FrontierV3ContainerBlockOperation {
    private FrontierV3ContainerBlockOperation() { }
    public static BlockState replace(LevelChunk chunk, BlockPos position, BlockState replacement, Supplier<BlockState> mutation) {
        if (!(chunk.getLevel() instanceof ServerLevel level) || !FrontierV3PhysicalWorld.isPhysical(level)) return mutation.get();
        var before = chunk.getBlockState(position);
        if (before.is(replacement.getBlock())) return mutation.get();
        var service = FrontierV3PersistentHosts.exactMenuMove(level);
        if (service == null || !service.owns(level, position)) return mutation.get();
        if (FrontierV3ServerLifecycle.stopping(level.getServer()) || service.blocks(position)) return null;
        var writes = List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(position, replacement));
        if (!service.prepareWrites(level, writes)) return null;
        try { return service.replace(level, chunk, position, replacement, mutation); }
        finally { service.finishWrites(level, writes); }
    }
    static BlockState replace(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            LevelChunk chunk, BlockPos position, BlockState replacement, Supplier<BlockState> mutation) {
        var before = chunk.getBlockState(position);
        // Same-block property updates (including double-chest shape) keep the native provider.
        if (before.is(replacement.getBlock())) return mutation.get();
        var exactMenu=FrontierV3PersistentHosts.exactMenuMove(level);
        if(exactMenu!=null && exactMenu.blocks(position))return null;
        var entity = chunk.getBlockEntities().get(position);
        var inventory = entity instanceof Container container ? container : entity == null ? null : FrontierV3ItemHandlerStorage.inventory(entity);
        if(inventory==null)return mutation.get();
        var state = runtime.decodedState().orElseThrow();
        var physical = FrontierV3PhysicalContainer.observedFixed(level, state, inventory).orElse(null);
        if(physical==null || !ReferenceContainerCustody.isReferenceContainer(state,physical.containerId()))
            return exactMenu!=null && exactMenu.owns(level,position)?exactMenu.replace(level,chunk,position,replacement,mutation):mutation.get();
        var provider=state.inventory().containers().get(physical.containerId());
        boolean independent=!provider.independentSlots().isEmpty();
        for(int slot=0;slot<inventory.getContainerSize();slot++)independent|=FrontierV3OwnedExactAddress.declared(inventory.getItem(slot));
        if(independent && (exactMenu==null || !exactMenu.owns(level,position) || !exactMenu.prepareWrites(level,List.of(new FrontierV3ManagedBlockWrites.PlannedWrite(position,replacement)))))return null;
        var prepared=prepare(level,runtime,physical,before,replacement);if(prepared==null)return null;
        var witness=prepared.witness();var operation=witness.operation();var port=prepared.port();
        var id=physical.containerId();var operations=FrontierV3OperationLedger.get(level);
        var context=FrontierV3ContainerRemovalContext.source(id,io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER,operation,port);
        var returned = new BlockState[1];
        var result = FrontierV3MinecraftOperation.apply(level,operation.declaration(),List.of(port),
                () -> chunk.getBlockState(position).equals(before) && chunk.getBlockEntities().get(position) == entity,
                FrontierV3NativeEffect.observed(() -> {returned[0]=FrontierV3ContainerRemovalContext.perform(context,mutation);return returned[0]!=null;}),
                () -> chunk.getBlockState(position).equals(replacement) && chunk.getBlockEntities().get(position) != entity);
        if (result.pending()
                && operations.sealUnattemptedCancellation(operation.ticket())) {
            operations.setDirty();
            FrontierV3ContainerRemovalExecutor.cancel(level, witness);
            return null; // Vanilla retry; no block, inventory or canonical surface changed.
        }
        if (!result.complete())
            throw new IllegalStateException("container removal awaits exact native outcome: " + result.status() + " container=" + id);
        return returned[0];
    }
    record Preparation(FrontierV3ContainerRemovalWitness witness,FrontierV3MinecraftOperation.Participant port) { }
    static Preparation prepare(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,
            FrontierV3PhysicalContainer physical,BlockState before,BlockState replacement) {
        var state=runtime.decodedState().orElseThrow();var position=physical.position();
        var id = physical.containerId(); var record = state.inventory().containers().get(id);
        var surface = state.inventory().surfaces().get(id);
        var lease = state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(id));
        var recovery = state.fencedRecovery().current().get(FencedRecoveryContainerSupport.bindingId(record));
        if (surface.status() != ContainerSurfaceStatus.ACTIVE || lease == null || recovery == null
                || !ReferenceContainerCustody.hasOperationalCustody(state, id)
                || FrontierV3ContainerEffectFence.pending(level,state,id) && FrontierV3ResourceHandoffLedger.get(level).removal(id).isEmpty())return null;
        var port = FrontierV3OperationChunks.current(level, position);
        var intent = new CompoundTag(); intent.putString("container", id.value());
        intent.putLong("custodyEpoch", lease.authorityEpoch()); intent.putLong("recoveryEpoch", recovery.authorityEpoch());
        intent.putLong("providerIncarnation", physical.persistence().get().identity().incarnation());
        intent.put("before", NbtUtils.writeBlockState(before)); intent.put("after", NbtUtils.writeBlockState(replacement));
        var consequence = new ContainerSurfaceTransition(id, ContainerSurfaceStatus.RETIRED);
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.CONTAINER_REMOVAL,
                FrontierExecutionSubjects.PHYSICAL_EXECUTOR, id.value() + "/" + recovery.authorityEpoch() + "/" + FrontierV3OperationFingerprint.of(intent),
                FrontierV3OperationConfirmation.fingerprint(consequence), Set.of(port.identity()));
        var operations = FrontierV3OperationLedger.get(level); var journal = FrontierV3ResourceHandoffLedger.get(level);
        var existing=journal.removal(id).orElse(null);
        if(existing!=null) {
            if(!existing.operation().declaration().equals(declaration))throw new IllegalStateException("provider destruction replaced its retained intent");
            return new Preparation(existing,port);
        }
        if (!operations.canPrepare(declaration) || !journal.canPrepareRemoval(id))return null;
        var operation = operations.prepare(declaration);
        var witness = new FrontierV3ContainerRemovalWitness(id, record.ownerId(), surface.position(),
                lease.authorityEpoch(), recovery.authorityEpoch(), operation);
        // The common journal is a self-contained outbox before the family index is
        // published. A crash between these independent writes cannot lose the owner.
        operations.retainOwnerIntent(operation.ticket(), new FrontierV3OperationLedger.OwnerCommand(
                new io.farfrontier.palemirror.frontier.v3.api.CommandId("physical-operation:" + operation.ticket()), consequence,
                FrontierV3OperationLedger.OwnerCommand.Closure.EXPLICIT_OWNER, witness.encode()));
        operations.setDirty();
        journal.prepareRemoval(witness); journal.setDirty();
        return new Preparation(witness,port);
    }
}
