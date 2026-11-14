package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.IndependentContainerSlotChanged;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;

final class IndependentContainerSlotPayloadCodec implements PayloadCodec {
    @Override public String type(){return IndependentContainerSlotChanged.TYPE;}
    @Override public byte[] encode(FrontierPayload payload) {
        var value=(IndependentContainerSlotChanged)payload;
        try {
            var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);IndependentContainerSlotCodec.write(out,value.grant());
            switch(value.transition()) {
                case IndependentContainerSlotChanged.Delegated delegated->{out.writeByte(1);out.writeLong(delegated.authorityEpoch());}
                case IndependentContainerSlotChanged.Released released->{
                    byte[] proof=switch(released.proof()) {
                        case IndependentContainerSlotChanged.MenuRelease menu->{out.writeByte(2);yield ExactEquipmentCodec.event(menu.observed());}
                        case IndependentContainerSlotChanged.TransferRelease transfer->{out.writeByte(3);yield ExactEquipmentCodec.event(transfer.observed());}
                    };
                    out.writeInt(proof.length);out.write(proof);
                }
            }
            return bytes.toByteArray();
        }catch(IOException error){throw new UncheckedIOException(error);}
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        try {
            var in=new DataInputStream(new ByteArrayInputStream(bytes));var grant=IndependentContainerSlotCodec.read(in);int kind=in.readUnsignedByte();
            IndependentContainerSlotChanged.Transition transition;
            if(kind==1)transition=new IndependentContainerSlotChanged.Delegated(in.readLong());
            else if(kind==2 || kind==3) {
                int size=in.readInt();if(size<1 || size>128*1024 || size>in.available())throw new IOException("invalid slot release proof size");
                var proof=ExactEquipmentCodec.event(in.readNBytes(size));
                if(kind==2 && proof instanceof EquipmentContainerMove.Observed menu)transition=new IndependentContainerSlotChanged.Released(new IndependentContainerSlotChanged.MenuRelease(menu));
                else if(kind==3 && proof instanceof ExactEquipmentChange.Observed transfer)transition=new IndependentContainerSlotChanged.Released(new IndependentContainerSlotChanged.TransferRelease(transfer));
                else throw new IOException("slot release lost its explicitly declared terminal proof");
            }else throw new IOException("unknown independent slot allocation transition");
            var result=new IndependentContainerSlotChanged(grant,transition);
            if(in.available()!=0)throw new IOException("trailing independent slot allocation bytes");return result;
        }catch(IOException error){throw new IllegalArgumentException("malformed independent slot allocation",error);}
    }
}
