package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove;
import java.util.*;
import java.util.function.Supplier;

/** Exact parent callback for slot drops; the surviving chunk records the source's actual removal. */
final class FrontierV3ContainerRemovalContext {
    record Source(SubjectId container,EquipmentContainerMove.ProviderRemoval parent,FrontierV3MinecraftOperation.Participant port) {
        Source {
            Objects.requireNonNull(container);Objects.requireNonNull(parent);Objects.requireNonNull(port);
            if(port.identity().medium()!=FrontierV3OperationReceipt.Medium.CHUNK_BLOCKS || port.identity().incarnation()!=parent.chunkIncarnation())
                throw new IllegalArgumentException("container removal lost its surviving native chunk");
        }
    }
    private static final ThreadLocal<Source> CURRENT=new ThreadLocal<>();
    private FrontierV3ContainerRemovalContext() { }
    static Source source(SubjectId container,EquipmentContainerMove.CapacityAuthority authority,
            FrontierV3OperationReceipt operation,FrontierV3MinecraftOperation.Participant port) {
        var protocol=authority==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER?FrontierV3OperationReceipt.Protocol.CONTAINER_REMOVAL
                :FrontierV3OperationReceipt.Protocol.OWNED_CONTAINER_REMOVAL;
        if(operation.declaration().protocol()!=protocol || !operation.declaration().participants().equals(Set.of(port.identity())))
            throw new IllegalArgumentException("container departure has another parent's protocol or participant");
        return new Source(container,new EquipmentContainerMove.ProviderRemoval(authority,operation.ticket(),operation.sequence(),port.identity().incarnation()),port);
    }
    static Optional<Source> current(SubjectId container) {
        var source=CURRENT.get();
        if(source!=null && !source.container().equals(container))throw new IllegalStateException("slot drop cannot borrow another provider's destruction");
        return Optional.ofNullable(source);
    }
    static <T>T perform(Source source,Supplier<T> mutation) {
        var previous=CURRENT.get();CURRENT.set(source);
        try{return mutation.get();}finally{if(previous==null)CURRENT.remove();else CURRENT.set(previous);}
    }
}
