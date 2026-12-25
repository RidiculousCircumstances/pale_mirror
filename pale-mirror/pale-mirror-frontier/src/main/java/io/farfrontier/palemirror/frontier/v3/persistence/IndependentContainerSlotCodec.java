package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;

/** Provider-owned allocation only; current item contents remain in the receiving owner's journal. */
final class IndependentContainerSlotCodec {
    private IndependentContainerSlotCodec() { }
    static void write(DataOutputStream out,IndependentContainerSlot value)throws IOException {
        out.writeUTF(value.slot().containerId().value());out.writeByte(value.slot().slot());out.writeUTF(value.economicOwner().value());
        ResidentAuthorityCodec.owner(out,value.receiver());
        switch(value.cause()) {
            case IndependentContainerSlot.Manufacture source->{out.writeByte(1);ResidentAuthorityCodec.owner(out,source.producer());out.writeUTF(source.operation().value().value());}
            case IndependentContainerSlot.Move source->{out.writeByte(2);ResidentAuthorityCodec.operation(out,source.operation());}
        }
    }
    static IndependentContainerSlot read(DataInputStream in)throws IOException {
        var slot=new InventoryCustody.ContainerSlot(new SubjectId(in.readUTF()),in.readUnsignedByte());var home=new SubjectId(in.readUTF());
        var receiver=ResidentAuthorityCodec.owner(in);
        IndependentContainerSlot.Cause cause=switch(in.readUnsignedByte()) {
            case 1->new IndependentContainerSlot.Manufacture(ResidentAuthorityCodec.owner(in),new ProductionOperation.Id(new SubjectId(in.readUTF())));
            case 2->new IndependentContainerSlot.Move(ResidentAuthorityCodec.operation(in));
            default->throw new IOException("unknown independent slot allocation cause");
        };
        return new IndependentContainerSlot(slot,home,receiver,cause);
    }
}
