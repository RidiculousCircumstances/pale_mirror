package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Native resource events are part of ResourceStockCodec's current schema. */
final class ResourceStockNativeCodec {
    private static final io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs BODIES=ActorBodyPayloadCodecs.create();
    static void change(DataOutputStream out,ResourceStockNativeChange change)throws IOException {
        switch(change) {
            case ResourceStockNativeChange.Prepared value -> {
                out.writeByte(1);ResidentAuthorityCodec.owner(out,value.target());ResidentAuthorityCodec.operation(out,value.operation());effect(out,value.effect());
                CombatWire.uuid(out,value.intentId());out.writeUTF(value.fingerprint());
            }
            case ResourceStockNativeChange.Observed value -> {
                out.writeByte(2);change(out,value.request());ResidentAuthorityCodec.operation(out,value.operation());
                out.writeByte(switch(value.outcome()){case APPLIED->1;case UNUSED->2;case AMBIGUOUS->3;});
                CombatWire.uuid(out,value.nativeTicket());out.writeUTF(value.nativeFingerprint());
            }
            case ResourceStockNativeChange.Closed value -> {out.writeByte(3);change(out,value.observed());ResidentAuthorityCodec.operation(out,value.operation());}
            case ResourceStockNativeChange.Acknowledged value -> {out.writeByte(4);change(out,value.closed());ResidentAuthorityCodec.operation(out,value.operation());}
            case ResourceStockNativeChange.UnusedBeforeNative value -> {out.writeByte(5);change(out,value.request());ResidentAuthorityCodec.operation(out,value.operation());}
        }
    }
    static ResourceStockNativeChange change(DataInputStream in,int depth)throws IOException {
        if(depth>3)throw new IOException("native resource event nesting bound");
        return switch(in.readUnsignedByte()) {
            case 1 -> new ResourceStockNativeChange.Prepared(ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.operation(in),effect(in),CombatWire.uuid(in),in.readUTF());
            case 2 -> {
                if(!(change(in,depth+1) instanceof ResourceStockNativeChange.Prepared request))throw new IOException("native resource observation lost its exact preparation");
                var operation=ResidentAuthorityCodec.operation(in);var outcome=switch(in.readUnsignedByte()) {
                    case 1->ResourceStockChange.Outcome.APPLIED;case 2->ResourceStockChange.Outcome.UNUSED;case 3->ResourceStockChange.Outcome.AMBIGUOUS;
                    default->throw new IOException("unknown native resource outcome");
                };
                yield new ResourceStockNativeChange.Observed(request,operation,outcome,CombatWire.uuid(in),in.readUTF());
            }
            case 3 -> {
                if(!(change(in,depth+1) instanceof ResourceStockNativeChange.Observed observed))throw new IOException("native resource closure lost its exact observation");
                yield new ResourceStockNativeChange.Closed(observed,ResidentAuthorityCodec.operation(in));
            }
            case 4 -> {
                if(!(change(in,depth+1) instanceof ResourceStockNativeChange.Terminal closed))throw new IOException("native resource acknowledgement lost its exact closed reply");
                yield new ResourceStockNativeChange.Acknowledged(closed,ResidentAuthorityCodec.operation(in));
            }
            case 5 -> {
                if(!(change(in,depth+1) instanceof ResourceStockNativeChange.Prepared request))throw new IOException("unused native preparation lost its intention");
                yield new ResourceStockNativeChange.UnusedBeforeNative(request,ResidentAuthorityCodec.operation(in));
            }
            default->throw new IOException("unknown native resource event tag");
        };
    }
    static void effect(DataOutputStream out,ResourceStockNativeEffect effect)throws IOException {
        out.writeByte(switch(effect) {
            case ResourceStockNativeEffect.CorpseDrop ignored->1;case ResourceStockNativeEffect.GroundExit ignored->2;
            case ResourceStockNativeEffect.GroundHandoff ignored->3;case ResourceStockNativeEffect.ContainerDrop ignored->4; case StationStockNative ignored -> 5;
            case ResourceStockNativeEffect.AttachedCorpseDrop ignored -> 6; case PlayerStockContainerMove ignored -> 7;
        });
        switch(effect) {
            case PlayerStockContainerMove value -> {
                ResidentAuthorityCodec.owner(out,value.source().stock());
                FungibleResourceStateCodec.writeResourceCustody(out,value.source().custody());
                PhysicalReplicaCustodyPayloadCodecs.writeLease(out,value.source().authority());
                out.writeBoolean(value.before().isPresent());if(value.before().isPresent())FungibleResourceStateCodec.writeAccount(out,value.before().orElseThrow());
                bindings(out,value.bindings());PhysicalObservationStackCodec.writeStacks(out,value.after());
                CombatWire.uuid(out,value.player());CombatWire.uuid(out,value.interaction());
                out.writeLong(value.sourceIncarnation());out.writeLong(value.playerIncarnation());out.writeInt(value.menuId());out.writeLong(value.menuIncarnation());
                out.writeInt(value.slot());out.writeByte(value.button());out.writeUTF(value.playerBefore());out.writeUTF(value.playerAfter());
            }
            case ResourceStockNativeEffect.AttachedCorpseDrop value -> {
                source(out, value.expected(), value.bindings().getFirst(), value.sourceIncarnation()); bindings(out, value.bindings());
                TransportFleetStateCodec.write(out, new io.farfrontier.palemirror.frontier.v3.model.expedition.TransportFleet(Map.of(value.asset().actorId(), value.asset())));
                var bytes = BODIES.encode(value.death()); out.writeInt(bytes.length); out.write(bytes);
                CombatWire.uuid(out, value.fatalityTicket()); out.writeLong(value.fatalitySequence()); out.writeByte(value.portions().size());
                for (var part : value.portions()) {
                    out.writeInt(part.slot()); out.writeInt(part.quantity()); CombatWire.uuid(out, part.carrier()); out.writeLong(part.incarnation()); FrontierWorldStateCodec.writePosition(out, part.position());
                }
            }
            case StationStockNative station -> StationStockCodec.hot(out, station);
            case ResourceStockNativeEffect.ContainerDrop value -> {
                source(out,value.expected(),value.binding(),value.sourceIncarnation());bindings(out,value.bindings());ExactEquipmentCodec.menuStorage(out,value.storage());
                ExactEquipmentCodec.providerRemoval(out,value.removal());
                out.writeInt(value.portions().size());for(var part:value.portions()) {
                    out.writeInt(part.slot());out.writeInt(part.quantity());CombatWire.uuid(out,part.carrier());out.writeLong(part.incarnation());FrontierWorldStateCodec.writePosition(out,part.position());
                }
            }
            case ResourceStockNativeEffect.CorpseDrop value -> {
                source(out,value.expected(),value.binding(),value.sourceIncarnation());
                var bytes=BODIES.encode(value.death());out.writeInt(bytes.length);out.write(bytes);
                CombatWire.uuid(out,value.fatalityTicket());out.writeLong(value.fatalitySequence());FungibleResourceStateCodec.writeResourceCustody(out,value.destination());out.writeLong(value.carrierIncarnation());
            }
            case ResourceStockNativeEffect.GroundExit value -> {
                source(out,value.expected(),value.binding(),value.sourceIncarnation());
                out.writeByte(switch(value.exit()){case PLAYER_PICKUP->1;case DESTROYED->2;});
                out.writeBoolean(value.player().isPresent());if(value.player().isPresent())CombatWire.uuid(out,value.player().orElseThrow());
                ShipmentStateCodec.lots(out,value.departed());out.writeBoolean(value.removal().isPresent());
                if(value.removal().isPresent())out.writeByte(switch(value.removal().orElseThrow()){case KILLED->1;case DISCARDED->2;});
            }
            case ResourceStockNativeEffect.GroundHandoff value -> {
                source(out,value.expected(),value.binding(),value.sourceIncarnation());
                switch(value.destination()) {
                    case ResourceStockNativeEffect.GroundDestination ground -> {
                        out.writeByte(1);source(out,ground.expected(),ground.binding(),ground.incarnation());
                    }
                    case ResourceStockNativeEffect.ContainerDestination container -> {
                        out.writeByte(2);FungibleResourceStateCodec.writeAccount(out,container.expected());bindings(out,container.bindings());
                        ResidentAuthorityCodec.owner(out,container.authority().stock());
                        FungibleResourceStateCodec.writeResourceCustody(out,container.authority().custody());
                        PhysicalReplicaCustodyPayloadCodecs.writeLease(out,container.authority().authority());
                        out.writeByte(container.slots().size());for(var slot:container.slots()) {
                            FungibleResourceStateCodec.writePhysicalAddress(out,slot.address());out.writeInt(slot.quantity());
                        }
                    }
                }
            }
        }
    }
    private record Source(CustodyAccount account,PhysicalStackBinding binding,long incarnation) { }
    private static void source(DataOutputStream out,CustodyAccount account,PhysicalStackBinding binding,long incarnation)throws IOException {
        FungibleResourceStateCodec.writeAccount(out,account);PhysicalStackBindingCodec.write(out,binding);out.writeLong(incarnation);
    }
    private static Source source(DataInputStream in)throws IOException{return new Source(FungibleResourceStateCodec.readAccount(in),PhysicalStackBindingCodec.read(in),in.readLong());}
    private static ResourceStockNativeEffect effect(DataInputStream in)throws IOException {
        int tag=in.readUnsignedByte(); if (tag == 5) return StationStockCodec.hot(in);
        if(tag==7) {
            var owner=ResidentAuthorityCodec.owner(in);var holder=FungibleResourceStateCodec.readResourceCustody(in);
            if(!(holder instanceof ResourceCustody.Container container))throw new IOException("player move needs a declared container");
            var authority=new ResourceStockLayout.Container(owner,container,PhysicalReplicaCustodyPayloadCodecs.readLease(in));
            var before=in.readBoolean()?Optional.of(FungibleResourceStateCodec.readAccount(in)):Optional.<CustodyAccount>empty();
            return new PlayerStockContainerMove(authority,before,bindings(in),PhysicalObservationStackCodec.readStacks(in),CombatWire.uuid(in),CombatWire.uuid(in),
                    in.readLong(),in.readLong(),in.readInt(),in.readLong(),in.readInt(),in.readUnsignedByte(),in.readUTF(),in.readUTF());
        }
        var source=source(in);
        return switch(tag) {
            case 6 -> {
                var bindings = bindings(in); var fleet = TransportFleetStateCodec.read(in);
                int size = in.readInt(); if (size < 1 || size > 32768 || size > in.available()) throw new IOException("attached fatality evidence bound");
                var death = (ActorBodyDied) BODIES.decode("frontier.actor_body_died", in.readNBytes(size)); var ticket = CombatWire.uuid(in); long sequence = in.readLong();
                int count = in.readUnsignedByte();
                if (count < 1 || count > 15 || fleet.assets().size() != 1 || !fleet.assets().containsKey(death.body().actorId())
                        || bindings.isEmpty() || !bindings.getFirst().equals(source.binding())) throw new IOException("attached fatality lost its declared finite inventory");
                var portions = new ArrayList<ResourceStockNativeEffect.DropPortion>();
                for (int i = 0; i < count; i++) portions.add(new ResourceStockNativeEffect.DropPortion(in.readInt(), in.readInt(), CombatWire.uuid(in), in.readLong(), FrontierWorldStateCodec.readPosition(in)));
                yield new ResourceStockNativeEffect.AttachedCorpseDrop(source.account(), bindings, fleet.assets().get(death.body().actorId()), death, ticket, sequence, source.incarnation(), portions);
            }
            case 4 -> {
                var bindings=bindings(in);var provider=ExactEquipmentCodec.menuStorage(in);
                if(!(provider instanceof EquipmentContainerMove.Storage storage))throw new IOException("quantity drop requires its declared warehouse source");
                var removal=ExactEquipmentCodec.providerRemoval(in);
                int size=in.readInt();
                if(size<1 || size>256 || bindings.isEmpty() || !bindings.getFirst().equals(source.binding()))throw new IOException("native storage drop portion/preimage bound");
                var portions=new ArrayList<ResourceStockNativeEffect.DropPortion>();
                for(int i=0;i<size;i++)portions.add(new ResourceStockNativeEffect.DropPortion(in.readInt(),in.readInt(),CombatWire.uuid(in),in.readLong(),FrontierWorldStateCodec.readPosition(in)));
                yield new ResourceStockNativeEffect.ContainerDrop(source.account(),bindings,storage,source.incarnation(),portions,removal);
            }
            case 1 -> {
                int size=in.readInt();if(size<1 || size>32768 || size>in.available())throw new IOException("native resource fatality bound");
                var death=(ActorBodyDied)BODIES.decode("frontier.actor_body_died",in.readNBytes(size));var ticket=CombatWire.uuid(in);long sequence=in.readLong();
                var custody=FungibleResourceStateCodec.readResourceCustody(in);
                if(!(custody instanceof ResourceCustody.Ground ground))throw new IOException("native corpse drop lost its declared ground destination");
                yield new ResourceStockNativeEffect.CorpseDrop(source.account(),source.binding(),death,ticket,sequence,source.incarnation(),ground,in.readLong());
            }
            case 2 -> {
                var exit=switch(in.readUnsignedByte()){case 1->ResourceStockNativeEffect.Exit.PLAYER_PICKUP;case 2->ResourceStockNativeEffect.Exit.DESTROYED;default->throw new IOException("unknown ground exit kind");};
                var player=in.readBoolean()?Optional.of(CombatWire.uuid(in)):Optional.<UUID>empty();
                var departed=ShipmentStateCodec.lots(in);Optional<ResourceStockNativeEffect.Removal> removal=Optional.empty();
                if(in.readBoolean())removal=Optional.of(switch(in.readUnsignedByte()) {
                    case 1->ResourceStockNativeEffect.Removal.KILLED;case 2->ResourceStockNativeEffect.Removal.DISCARDED;
                    default->throw new IOException("unknown native ground removal reason");
                });
                yield new ResourceStockNativeEffect.GroundExit(source.account(),source.binding(),source.incarnation(),exit,player,departed,removal);
            }
            case 3 -> {
                ResourceStockNativeEffect.Destination destination=switch(in.readUnsignedByte()) {
                    case 1 -> {var target=source(in);yield new ResourceStockNativeEffect.GroundDestination(target.account(),target.binding(),target.incarnation());}
                    case 2 -> {
                        var account=FungibleResourceStateCodec.readAccount(in);var bindings=bindings(in);var owner=ResidentAuthorityCodec.owner(in);
                        var custody=FungibleResourceStateCodec.readResourceCustody(in);
                        if(!(custody instanceof ResourceCustody.Container container))throw new IOException("native ground handoff lost its declared container");
                        var authority=new ResourceStockLayout.Container(owner,container,PhysicalReplicaCustodyPayloadCodecs.readLease(in));
                        int size=in.readUnsignedByte();if(size<1 || size>27)throw new IOException("native ground handoff slot bound");
                        var slots=new ArrayList<FungiblePhysicalHandoff.SlotAmount>();for(int i=0;i<size;i++)slots.add(new FungiblePhysicalHandoff.SlotAmount(FungibleResourceStateCodec.readPhysicalAddress(in),in.readInt()));
                        yield new ResourceStockNativeEffect.ContainerDestination(account,bindings,authority,slots);
                    }
                    default->throw new IOException("unknown native ground handoff destination");
                };
                yield new ResourceStockNativeEffect.GroundHandoff(source.account(),source.binding(),source.incarnation(),destination);
            }
            default->throw new IOException("unknown native resource effect tag");
        };
    }
    private static void bindings(DataOutputStream out,List<PhysicalStackBinding> bindings)throws IOException {
        out.writeByte(bindings.size());for(var binding:bindings)PhysicalStackBindingCodec.write(out,binding);
    }
    private static List<PhysicalStackBinding> bindings(DataInputStream in)throws IOException {
        int count=in.readUnsignedByte();if(count>54)throw new IOException("native resource binding bound");
        var result=new ArrayList<PhysicalStackBinding>();for(int i=0;i<count;i++)result.add(PhysicalStackBindingCodec.read(in));return List.copyOf(result);
    }
    private ResourceStockNativeCodec(){ }
}
