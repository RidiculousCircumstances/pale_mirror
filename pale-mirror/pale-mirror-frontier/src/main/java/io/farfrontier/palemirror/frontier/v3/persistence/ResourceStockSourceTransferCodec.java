package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

final class ResourceStockSourceTransferCodec {
    private ResourceStockSourceTransferCodec() { }
    static void write(DataOutputStream out,ResourceStockSourceTransfer value)throws IOException {
        ResidentAuthorityCodec.owner(out,value.target());ResidentAuthorityCodec.operation(out,value.operation());ResourceStockCodec.borrow(out,value.access());
        ResourceStockColdCodec.actor(out,value.actor());ResourceStockCodec.order(out,value.access(),value.order());ResourceStockSourceCodec.source(out,value.source());
        FungibleResourceStateCodec.writeResourceCustody(out,value.authority().custody());PhysicalReplicaCustodyPayloadCodecs.writeLease(out,value.authority().authority());
        out.writeByte(value.layout().capacity());out.writeByte(value.layout().sections().size());
        for(var entry:new TreeMap<>(value.layout().sections()).entrySet()) {
            out.writeUTF(entry.getKey().value());out.writeByte(entry.getValue().size());for(int slot:new TreeSet<>(entry.getValue()))out.writeByte(slot);
        }
        out.writeByte(value.individualSlots().size());for(int slot:new TreeSet<>(value.individualSlots()))out.writeByte(slot);
        account(out,value.containerBefore());account(out,value.actorBefore());out.writeByte(value.bindings().size());
        for(var binding:value.bindings())PhysicalStackBindingCodec.write(out,binding);
    }
    static ResourceStockSourceTransfer read(DataInputStream in)throws IOException {
        var target=ResidentAuthorityCodec.owner(in);var operation=ResidentAuthorityCodec.operation(in);var access=ResourceStockCodec.borrow(in);var actor=ResourceStockColdCodec.actor(in);
        if(!(ResourceStockCodec.order(in,access) instanceof ActorContainerItemOrder order))throw new IOException("native source transfer requires a fixed container");
        var source=ResourceStockSourceCodec.source(in);
        if(!(FungibleResourceStateCodec.readResourceCustody(in) instanceof ResourceCustody.Container custody))throw new IOException("native source transfer has another custody");
        var authority=new ResourceStockLayout.Container(target,custody,PhysicalReplicaCustodyPayloadCodecs.readLease(in));
        int capacity=in.readUnsignedByte(),count=in.readUnsignedByte();if(capacity<1 || capacity>27 || count<1 || count>capacity)throw new IOException("source compartment layout bound");
        var sections=new TreeMap<ContainerSectionId,Set<Integer>>();
        for(int i=0;i<count;i++) {
            var section=new ContainerSectionId(in.readUTF());int size=in.readUnsignedByte();if(size<1 || size>capacity)throw new IOException("source section bound");
            var slots=new HashSet<Integer>();for(int j=0;j<size;j++)if(!slots.add(in.readUnsignedByte()))throw new IOException("repeated source slot");
            if(sections.put(section,slots)!=null)throw new IOException("repeated source section");
        }
        count=in.readUnsignedByte();if(count>capacity)throw new IOException("source exact slots bound");
        var occupied=new HashSet<Integer>();for(int i=0;i<count;i++)if(!occupied.add(in.readUnsignedByte()))throw new IOException("repeated source exact slot");
        var container=account(in);var carried=account(in);count=in.readUnsignedByte();if(count>27)throw new IOException("source bindings bound");
        var bindings=new ArrayList<PhysicalStackBinding>();for(int i=0;i<count;i++)bindings.add(PhysicalStackBindingCodec.read(in));
        return new ResourceStockSourceTransfer(target,operation,access,actor,order,source,authority,new ContainerCompartmentLayout(capacity,sections),occupied,container,carried,bindings);
    }
    private static void account(DataOutputStream out,Optional<CustodyAccount> value)throws IOException {
        out.writeBoolean(value.isPresent());if(value.isPresent())FungibleResourceStateCodec.writeAccount(out,value.orElseThrow());
    }
    private static Optional<CustodyAccount> account(DataInputStream in)throws IOException {return in.readBoolean()?Optional.of(FungibleResourceStateCodec.readAccount(in)):Optional.empty();}
}
