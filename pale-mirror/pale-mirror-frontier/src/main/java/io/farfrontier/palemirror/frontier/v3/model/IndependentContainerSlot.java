package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;

/** Provider-owned capacity delegation. It contains no current item or quantity. */
public record IndependentContainerSlot(InventoryCustody.ContainerSlot slot,SubjectId economicOwner,CanonicalOwnerId receiver,Cause cause) {
    public static IndependentContainerSlot manufactured(io.farfrontier.palemirror.frontier.v3.model.ownership.ManufacturedEquipmentOrigin request) {
        return new IndependentContainerSlot((InventoryCustody.ContainerSlot)request.item().custody(),request.item().economicOwnerId(),
                request.owner(request.authority().world().owner().world()),new Manufacture(request.authority().producer(),request.operation().id()));
    }
    public static IndependentContainerSlot returned(io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove.Prepared request) {
        if(request.direction()!=io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove.Direction.RETURN)
            throw new IllegalArgumentException("only a returned item delegates its destination slot");
        return new IndependentContainerSlot((InventoryCustody.ContainerSlot)request.successor().custody(),request.expectedItem().economicOwnerId(),
                request.target(),new Move(request.operation()));
    }
    public sealed interface Cause permits Manufacture,Move { }
    public record Manufacture(CanonicalOwnerId producer,ProductionOperation.Id operation) implements Cause {
        public Manufacture {
            Objects.requireNonNull(producer);Objects.requireNonNull(operation);
            if(producer.kind()!=CanonicalOwnerId.Kind.PRODUCTION_STATION)throw new IllegalArgumentException("manufacturing slot grant requires its declared station publisher");
        }
    }
    public record Move(OwnerOperationId operation) implements Cause {
        public Move {
            Objects.requireNonNull(operation);
            if(operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE && operation.kind()!=OwnerOperationId.Kind.EQUIPMENT_TRANSFER)
                throw new IllegalArgumentException("independent slot grant requires its exact native move operation");
        }
    }
    public IndependentContainerSlot {
        Objects.requireNonNull(slot);Objects.requireNonNull(economicOwner);Objects.requireNonNull(receiver);Objects.requireNonNull(cause);
        if(receiver.kind()!=CanonicalOwnerId.Kind.EXACT_CUSTODY)throw new IllegalArgumentException("slot receiver must declare the exact custody role");
        switch(cause) {
            case Manufacture source->{if(!source.producer().world().equals(receiver.world()))throw new IllegalArgumentException("station slot grant crosses registered worlds");}
            case Move source->{
                var operation=source.operation();var producer=operation.producer();
                if(!producer.world().equals(receiver.world())
                        || operation.kind()==OwnerOperationId.Kind.EQUIPMENT_MENU_MOVE_PREPARE
                            && (producer.kind()!=CanonicalOwnerId.Kind.EXACT_PHYSICAL_EXECUTION || !producer.subject().equals(receiver.subject()))
                        || operation.kind()==OwnerOperationId.Kind.EQUIPMENT_TRANSFER
                            && (producer.kind()!=CanonicalOwnerId.Kind.SETTLEMENT_SECURITY && producer.kind()!=CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                                || !producer.subject().equals(economicOwner)))
                    throw new IllegalArgumentException("slot move grant lost its complete producer/receiver/operation tuple");
            }
        }
    }
}
