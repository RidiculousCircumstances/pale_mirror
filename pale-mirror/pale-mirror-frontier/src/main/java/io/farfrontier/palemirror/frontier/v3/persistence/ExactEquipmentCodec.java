package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWireTags;
import io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Exact equipment events reuse the existing item, activity and endpoint grammars. */
public final class ExactEquipmentCodec {
    private static final int FORMAT = 22, MAX_BYTES = 128 * 1024;
    private static final io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs BODIES = ActorBodyPayloadCodecs.create();
    private ExactEquipmentCodec() { }
    public static byte[] event(ExactEquipmentChange change) {
        return write(out -> { out.writeByte(FORMAT); change(out, change); });
    }
    public static ExactEquipmentChange event(byte[] bytes) { return read(bytes, in -> { format(in); return change(in); }); }
    private static void tossSource(DataOutputStream out,EquipmentPlayerToss.Source source) throws IOException {
        switch(source) {
            case EquipmentPlayerToss.SelectedSlot selected -> {out.writeByte(1);out.writeInt(selected.slot());}
            case EquipmentPlayerToss.MenuSlot slot -> {
                out.writeByte(2);out.writeInt(slot.menuId());out.writeLong(slot.menuIncarnation());
                out.writeInt(slot.slot());out.writeInt(slot.inventorySlot());tossButton(out,slot.button());
            }
            case EquipmentPlayerToss.MenuCursor cursor -> {
                out.writeByte(3);out.writeInt(cursor.menuId());out.writeLong(cursor.menuIncarnation());
                out.writeByte(switch(cursor.action()){case PICKUP -> 1;case QUICK_MOVE -> 2;});tossButton(out,cursor.button());
            }
        }
    }
    private static EquipmentPlayerToss.Source tossSource(DataInputStream in) throws IOException {
        return switch(in.readUnsignedByte()) {
            case 1 -> new EquipmentPlayerToss.SelectedSlot(in.readInt());
            case 2 -> new EquipmentPlayerToss.MenuSlot(in.readInt(),in.readLong(),in.readInt(),in.readInt(),tossButton(in));
            case 3 -> new EquipmentPlayerToss.MenuCursor(in.readInt(),in.readLong(),switch(in.readUnsignedByte()) {
                case 1 -> EquipmentPlayerToss.CursorAction.PICKUP;case 2 -> EquipmentPlayerToss.CursorAction.QUICK_MOVE;
                default -> throw new IOException("unknown exact cursor action");
            },tossButton(in));
            default -> throw new IOException("unknown exact toss source");
        };
    }
    private static void tossButton(DataOutputStream out,EquipmentPlayerToss.Button button) throws IOException {
        out.writeByte(switch(button){case PRIMARY -> 1;case SECONDARY -> 2;});
    }
    private static EquipmentPlayerToss.Button tossButton(DataInputStream in) throws IOException {
        return switch(in.readUnsignedByte()) {
            case 1 -> EquipmentPlayerToss.Button.PRIMARY;case 2 -> EquipmentPlayerToss.Button.SECONDARY;
            default -> throw new IOException("unknown exact toss button");
        };
    }
    static void menuStorage(DataOutputStream out,EquipmentContainerMove.Source storage) throws IOException {
        out.writeByte(switch(storage){case EquipmentContainerMove.Storage ignored->1;case EquipmentContainerMove.StationOutput ignored->2;});
        out.writeByte(storage.capacityAuthority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER?1:2);
        out.writeUTF(storage.container().id().value());ContainerRecordStateCodec.write(out,Map.of(storage.container().id(),storage.container()));
        out.writeUTF(storage.surface().containerId().value());FrontierWorldStateCodec.writePosition(out,storage.surface().position());
        out.writeByte(storage.surface().status().wireTag());PhysicalReplicaCustodyPayloadCodecs.writeLease(out,storage.custody());
    }
    static EquipmentContainerMove.Source menuStorage(DataInputStream in) throws IOException {
        int role=in.readUnsignedByte();
        var authority=switch(in.readUnsignedByte()) {
            case 1->EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER;
            case 2->EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS;
            default->throw new IOException("missing or unknown container capacity authority");
        };
        if(role==2 && authority!=EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER)throw new IOException("station output has another capacity owner");
        var id=new io.farfrontier.palemirror.frontier.v3.api.SubjectId(in.readUTF());var containers=ContainerRecordStateCodec.read(in);
        if(containers.size()!=1 || !containers.containsKey(id))throw new IOException("exact menu storage lost its declared container");
        var surfaceId=new io.farfrontier.palemirror.frontier.v3.api.SubjectId(in.readUTF());
        var position=FrontierWorldStateCodec.readPosition(in);
        var status=FrontierWireTags.require(io.farfrontier.palemirror.frontier.v3.model.ContainerSurfaceStatus.class,in.readUnsignedByte());
        var surface=new io.farfrontier.palemirror.frontier.v3.model.ContainerSurface(surfaceId,position,status);
        var lease=PhysicalReplicaCustodyPayloadCodecs.readLease(in);
        return switch(role){case 1->new EquipmentContainerMove.Storage(containers.get(id),surface,lease,authority);
            case 2->new EquipmentContainerMove.StationOutput(containers.get(id),surface,lease);default->throw new IOException("unknown exact container source role");};
    }
    static void providerRemoval(DataOutputStream out,EquipmentContainerMove.ProviderRemoval value)throws IOException {
        out.writeByte(value.authority()==EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER?1:2);
        CombatWire.uuid(out,value.ticket());out.writeLong(value.sequence());out.writeLong(value.chunkIncarnation());
    }
    static EquipmentContainerMove.ProviderRemoval providerRemoval(DataInputStream in)throws IOException {
        var authority=switch(in.readUnsignedByte()) {
            case 1->EquipmentContainerMove.CapacityAuthority.KERNEL_PROVIDER;
            case 2->EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS;
            default->throw new IOException("provider departure lacks its complete parent authority");
        };
        return new EquipmentContainerMove.ProviderRemoval(authority,CombatWire.uuid(in),in.readLong(),in.readLong());
    }
    static void change(DataOutputStream out, ExactEquipmentChange change) throws IOException {
        out.writeByte(switch (change) {
            case EquipmentMaintenance.Prepared ignored -> 35; case EquipmentMaintenance.Applied ignored -> 36; case EquipmentMaintenance.Cancelled ignored -> 37;
            case ExactEquipmentChange.WorkUsed ignored -> 34; case ExactEquipmentChange.Reserve ignored -> 1; case ExactEquipmentChange.Release ignored -> 2;
            case ExactEquipmentChange.Unattempted ignored -> 39; case ExactEquipmentChange.SourceTransfer ignored -> 38; case ExactEquipmentChange.Transfer ignored -> 3; case ExactEquipmentChange.Observed ignored -> 4; case ExactEquipmentChange.Closed ignored -> 5;
            case MeleeEquipmentUse.Prepared ignored -> 6; case MeleeEquipmentUse.Observed ignored -> 7; case MeleeEquipmentUse.Closed ignored -> 8;
            case EquipmentDeath.Prepared ignored -> 9; case EquipmentDeath.Observed ignored -> 10; case EquipmentDeath.Closed ignored -> 11;
            case RangedEquipmentUse.Prepared ignored -> 12; case RangedEquipmentUse.Observed ignored -> 13; case RangedEquipmentUse.Closed ignored -> 14;
            case EquipmentGroundPickup.Prepared ignored -> 15; case EquipmentGroundPickup.Observed ignored -> 16; case EquipmentGroundPickup.Closed ignored -> 17;
            case EquipmentPlayerToss.Prepared ignored -> 18; case EquipmentPlayerToss.Observed ignored -> 19; case EquipmentPlayerToss.Closed ignored -> 20;
            case EquipmentGroundLoss.Prepared ignored -> 21; case EquipmentGroundLoss.Observed ignored -> 22; case EquipmentGroundLoss.Closed ignored -> 23;
            case EquipmentContainerMove.DropPrepared ignored -> 27;
            case ColdEquipmentUse.Prepared ignored -> 31; case ColdEquipmentUse.Applied ignored -> 32; case ColdEquipmentUse.Closed ignored -> 33;
            case EquipmentActorDrop.Prepared ignored -> 28; case EquipmentActorDrop.Observed ignored -> 29; case EquipmentActorDrop.Closed ignored -> 30;
            case EquipmentContainerMove.Prepared ignored -> 24; case EquipmentContainerMove.Observed ignored -> 25; case EquipmentContainerMove.Closed ignored -> 26;
        });
        ResidentAuthorityCodec.owner(out, change.target()); ResidentAuthorityCodec.operation(out, change.operation());
        switch (change) {
            case ExactEquipmentChange.WorkUsed request -> {
                ResidentAuthorityCodec.operation(out, request.reservation()); ExactItemStateCodec.write(out, request.use().before()); out.writeInt(request.use().wear()); OwnedWorkEffectCodec.write(out, request.effect());
            }
            case EquipmentMaintenance.Prepared request -> {
                out.writeLong(request.expectedRevision()); change(out, request.claim()); ProductionStationSpecCodec.write(out, request.station());
                ProductionOperationCodec.write(out, request.completed()); ExactItemStateCodec.write(out, request.after());
            }
            case EquipmentMaintenance.Applied result -> { change(out, result.request()); ProductionOperationCodec.write(out, result.completed()); }
            case EquipmentMaintenance.Cancelled result -> {
                change(out, result.request()); var station = ProductionStationOwnerCodec.snapshot(result.station()); out.writeInt(station.length); out.write(station);
                out.writeBoolean(result.unused().isPresent()); if (result.unused().isPresent()) ResourceStockNativeCodec.change(out, result.unused().orElseThrow());
            }
            case ColdEquipmentUse.Prepared request -> {
                out.writeLong(request.expectedRevision()); ResidentAuthorityCodec.operation(out, request.reservation()); ResidentAuthorityCodec.grant(out, request.activity());
                ResourceStockColdCodec.actor(out, new ResourceStockColdChange.Actor(request.actor(), request.vacancy())); ResourceStockSourceCodec.claim(out, request.source());
            }
            case ColdEquipmentUse.Applied applied -> { change(out, applied.request()); ResourceStockSourceCodec.lease(out, applied.lease()); }
            case ColdEquipmentUse.Closed closed -> { change(out, closed.request()); out.writeBoolean(closed.applied()); }
            case ExactEquipmentChange.Reserve reserve -> {
                out.writeLong(reserve.expectedRevision()); ExactItemStateCodec.write(out, reserve.expectedItem());
                ResidentAuthorityCodec.change(out, reserve.activity()); ShipmentStateCodec.endpoint(out, reserve.source());
            }
            case ExactEquipmentChange.Release release -> ResidentAuthorityCodec.operation(out, release.reservation());
            case ExactEquipmentChange.Transfer transfer -> {
                ResidentAuthorityCodec.operation(out, transfer.reservation()); out.writeLong(transfer.expectedRevision()); ExactItemStateCodec.write(out, transfer.expectedItem());
                out.writeUTF(transfer.actuation().body().actorId().value()); out.writeLong(transfer.actuation().body().physicalEpoch());
                ActorExecutionStateCodec.writeId(out, transfer.actuation().execution());
                out.writeByte(transfer.visit().direction() == io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder.Direction.TAKE ? 1 : 2);
                EquipmentServiceRequestCodec.write(out, Optional.of(transfer.visit().service()));
                out.writeLong(transfer.visit().origin().x().raw()); out.writeLong(transfer.visit().origin().y().raw()); out.writeLong(transfer.visit().origin().z().raw());
                ShipmentStateCodec.endpoint(out, transfer.endpoint()); out.writeUTF(transfer.slot().containerId().value()); out.writeByte(transfer.slot().slot()); PhysicalReplicaCustodyPayloadCodecs.writeLease(out, transfer.containerCustody());
            }
            case ExactEquipmentChange.SourceTransfer transfer -> {
                ResidentAuthorityCodec.operation(out, transfer.reservation()); out.writeLong(transfer.expectedRevision()); ExactItemStateCodec.write(out, transfer.expectedItem());
                ResidentAuthorityCodec.grant(out, transfer.activity()); ResourceStockColdCodec.actor(out, transfer.actor());
                out.writeByte(transfer.visit().direction() == ActorContainerItemOrder.Direction.TAKE ? 1 : 2);
                EquipmentServiceRequestCodec.write(out, Optional.of(transfer.visit().service()));
                out.writeLong(transfer.visit().origin().x().raw()); out.writeLong(transfer.visit().origin().y().raw()); out.writeLong(transfer.visit().origin().z().raw());
                ShipmentStateCodec.endpoint(out, transfer.endpoint()); out.writeUTF(transfer.slot().containerId().value()); out.writeByte(transfer.slot().slot());
                PhysicalReplicaCustodyPayloadCodecs.writeLease(out, transfer.containerCustody()); ResourceStockSourceCodec.source(out, transfer.source());
            }
            case ExactEquipmentChange.Unattempted unused -> change(out, unused.transfer());
            case ExactEquipmentChange.Observed observed -> {
                change(out, observed.transfer()); out.writeByte(switch (observed.outcome()) { case APPLIED -> 1; case UNUSED -> 2; case AMBIGUOUS -> 3; });
                out.writeLong(observed.nativeTicket().getMostSignificantBits()); out.writeLong(observed.nativeTicket().getLeastSignificantBits()); out.writeUTF(observed.nativeFingerprint());
            }
            case ExactEquipmentChange.Closed closed -> change(out, closed.observed());
            case MeleeEquipmentUse.Prepared request -> {
                ResidentAuthorityCodec.operation(out, request.reservation()); out.writeLong(request.expectedRevision());
                ExactItemStateCodec.write(out, request.expectedItem()); CombatWire.strike(out, request.strike()); out.writeLong(request.attackerIncarnation());
            }
            case MeleeEquipmentUse.Observed observed -> {
                change(out, observed.request());
                out.writeByte(switch (observed.outcome()) { case APPLIED -> 1; case UNUSED -> 2; case AMBIGUOUS -> 3; });
                out.writeBoolean(observed.impact().isPresent()); if (observed.impact().isPresent()) out.writeByte(observed.impact().orElseThrow().wireTag());
                out.writeBoolean(observed.condition().isPresent()); if (observed.condition().isPresent()) CombatWire.condition(out, observed.condition().orElseThrow());
                out.writeLong(observed.atTick()); CombatWire.uuid(out, observed.nativeTicket()); out.writeUTF(observed.nativeFingerprint());
            }
            case MeleeEquipmentUse.Closed closed -> change(out, closed.observed());
            case EquipmentDeath.Prepared request -> {
                out.writeLong(request.expectedRevision()); ExactItemStateCodec.write(out, request.expectedItem()); ResidentAuthorityCodec.operation(out, request.reservation());
                var death = BODIES.encode(request.death()); out.writeInt(death.length); out.write(death);
                CombatWire.uuid(out, request.fatalityTicket()); out.writeLong(request.sourceIncarnation()); CombatWire.uuid(out, request.carrier());
                out.writeLong(request.carrierIncarnation()); FrontierWorldPayloadCodecs.writeBody(out, request.position());
            }
            case EquipmentDeath.Observed observed -> { change(out, observed.request()); CombatWire.uuid(out, observed.nativeTicket()); out.writeUTF(observed.nativeFingerprint()); }
            case EquipmentDeath.Closed closed -> change(out, closed.observed());
            case RangedEquipmentUse.Prepared request -> {
                ResidentAuthorityCodec.operation(out, request.reservation()); out.writeLong(request.expectedRevision());
                ExactItemStateCodec.write(out, request.expectedItem()); RangedWire.shot(out, request.shot());
                resource(out, request.ammunition()); out.writeLong(request.attackerIncarnation());
            }
            case RangedEquipmentUse.Observed observed -> {
                change(out, observed.request()); resource(out, observed.ammunition()); out.writeLong(observed.atTick());
            }
            case RangedEquipmentUse.Closed closed -> change(out, closed.observed());
            case EquipmentGroundPickup.Prepared request -> {
                out.writeLong(request.expectedRevision()); ExactItemStateCodec.write(out,request.expectedItem());
                out.writeLong(request.sourceIncarnation()); out.writeInt(request.sourceChunkX()); out.writeInt(request.sourceChunkZ());
                out.writeLong(request.sourceColumnIncarnation()); CombatWire.uuid(out,request.player()); out.writeLong(request.playerIncarnation());
                out.writeByte(switch(request.disposition()){case INVENTORY -> 1;case CREATIVE_DISCARD -> 2;});
            }
            case EquipmentGroundPickup.Observed observed -> {
                change(out,observed.request()); out.writeByte(switch(observed.outcome()){case APPLIED -> 1; case UNUSED -> 2; case AMBIGUOUS -> 3;});
                CombatWire.uuid(out,observed.nativeTicket()); out.writeUTF(observed.nativeFingerprint());
            }
            case EquipmentGroundPickup.Closed closed -> change(out,closed.observed());
            case EquipmentPlayerToss.Prepared request -> {
                out.writeLong(request.expectedRevision());ExactItemStateCodec.write(out,request.expectedItem());
                CombatWire.uuid(out,request.player());out.writeLong(request.playerIncarnation());tossSource(out,request.source());
                CombatWire.uuid(out,request.carrier());out.writeLong(request.carrierIncarnation());out.writeInt(request.destinationChunkX());
                out.writeInt(request.destinationChunkZ());out.writeLong(request.destinationColumnIncarnation());
            }
            case EquipmentPlayerToss.Observed observed -> {
                change(out,observed.request()); out.writeByte(switch(observed.outcome()){case APPLIED -> 1; case UNUSED -> 2; case AMBIGUOUS -> 3;});
                CombatWire.uuid(out,observed.nativeTicket()); out.writeUTF(observed.nativeFingerprint());
            }
            case EquipmentPlayerToss.Closed closed -> change(out,closed.observed());
            case EquipmentGroundLoss.Prepared request -> {
                ResidentAuthorityCodec.operation(out,request.intention());out.writeLong(request.expectedRevision());ExactItemStateCodec.write(out,request.expectedItem());
                out.writeLong(request.sourceIncarnation());out.writeInt(request.chunkX());out.writeInt(request.chunkZ());out.writeLong(request.columnIncarnation());
                out.writeByte(switch(request.removal()){case KILLED -> 1;case DISCARDED -> 2;});
            }
            case EquipmentGroundLoss.Observed observed -> {
                change(out,observed.request());out.writeByte(switch(observed.outcome()){case APPLIED -> 1;case UNUSED -> 2;case AMBIGUOUS -> 3;});
                CombatWire.uuid(out,observed.nativeTicket());out.writeUTF(observed.nativeFingerprint());
            }
            case EquipmentGroundLoss.Closed closed -> change(out,closed.observed());
            case EquipmentActorDrop.Prepared request -> {
                out.writeLong(request.expectedRevision()); ExactItemStateCodec.write(out,request.expectedItem()); ResidentAuthorityCodec.operation(out,request.reservation());
                CombatWire.actuation(out,request.actuation());out.writeLong(request.sourceIncarnation());CombatWire.uuid(out,request.carrier());
                out.writeLong(request.carrierIncarnation());FrontierWorldPayloadCodecs.writeBody(out,request.position());
            }
            case EquipmentActorDrop.Observed observed -> {
                change(out,observed.request());out.writeByte(switch(observed.outcome()){case APPLIED->1;case UNUSED->2;case AMBIGUOUS->3;});
                CombatWire.uuid(out,observed.nativeTicket());out.writeUTF(observed.nativeFingerprint());
            }
            case EquipmentActorDrop.Closed closed -> change(out,closed.observed());
            case EquipmentContainerMove.Prepared request -> {
                out.writeLong(request.expectedRevision());ExactItemStateCodec.write(out,request.expectedItem());
                out.writeByte(switch(request.direction()){case TAKE -> 1;case RETURN -> 2;});menuStorage(out,request.storage());
                out.writeLong(request.storageIncarnation());CombatWire.uuid(out,request.player());out.writeLong(request.playerIncarnation());
                out.writeInt(request.menuId());out.writeLong(request.menuIncarnation());
                out.writeInt(request.playerSlot().menuSlot());out.writeInt(request.playerSlot().inventorySlot());
                out.writeInt(request.containerSlot().menuSlot());out.writeInt(request.containerSlot().inventorySlot());out.writeByte(request.button());
            }
            case EquipmentContainerMove.DropPrepared request -> {
                out.writeLong(request.expectedRevision());ExactItemStateCodec.write(out,request.expectedItem());menuStorage(out,request.storage());
                out.writeLong(request.storageIncarnation());out.writeBoolean(request.expectedReservation().isPresent());
                if(request.expectedReservation().isPresent())change(out,request.expectedReservation().orElseThrow());
                CombatWire.uuid(out,request.carrier());out.writeLong(request.carrierIncarnation());FrontierWorldStateCodec.writePosition(out,request.position());
                providerRemoval(out,request.removal());
            }
            case EquipmentContainerMove.Observed observed -> {
                change(out,observed.request());out.writeByte(switch(observed.outcome()){case APPLIED -> 1;case UNUSED -> 2;case AMBIGUOUS -> 3;});
                CombatWire.uuid(out,observed.nativeTicket());out.writeUTF(observed.nativeFingerprint());
            }
            case EquipmentContainerMove.Closed closed -> change(out,closed.observed());

        }
    }
    static ExactEquipmentChange change(DataInputStream in) throws IOException { return change(in, 0); }
    private static ExactEquipmentChange change(DataInputStream in, int depth) throws IOException {
        if (depth > 3) throw new IOException("equipment operation nesting bound");
        int tag = in.readUnsignedByte(); var target = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in);
        return switch (tag) {
            case 35 -> {
                long revision = in.readLong();
                if (!(change(in, depth + 1) instanceof ExactEquipmentChange.Reserve claim)) throw new IOException("repair lost its loan");
                yield new EquipmentMaintenance.Prepared(target, operation, revision, claim, ProductionStationSpecCodec.read(in), ProductionOperationCodec.read(in), ExactItemStateCodec.read(in));
            }
            case 36 -> {
                if (!(change(in, depth + 1) instanceof EquipmentMaintenance.Prepared request)) throw new IOException("repair lost its exact fence");
                yield new EquipmentMaintenance.Applied(request, operation, ProductionOperationCodec.read(in));
            }
            case 37 -> {
                if (!(change(in, depth + 1) instanceof EquipmentMaintenance.Prepared request)) throw new IOException("cancelled repair lost its exact fence");
                int length = in.readInt(); if (length < 1 || length > MAX_BYTES) throw new IOException("repair station proof bound");
                var station = ProductionStationOwnerCodec.snapshot(in.readNBytes(length));
                var unused = Optional.<ResourceStockNativeChange.Terminal>empty();
                if (in.readBoolean()) {
                    if (!(ResourceStockNativeCodec.change(in, depth + 1) instanceof ResourceStockNativeChange.Terminal closed)) throw new IOException("repair refusal lost its closure");
                    unused = Optional.of(closed);
                }
                yield new EquipmentMaintenance.Cancelled(request, operation, station, unused);
            }
            case 34 -> new ExactEquipmentChange.WorkUsed(target, operation, ResidentAuthorityCodec.operation(in),
                    new io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse(ExactItemStateCodec.read(in), in.readInt()), OwnedWorkEffectCodec.read(in));
            case 31 -> {
                long revision = in.readLong(); var reservation = ResidentAuthorityCodec.operation(in); var activity = ResidentAuthorityCodec.grant(in); var actor = ResourceStockColdCodec.actor(in);
                yield new ColdEquipmentUse.Prepared(target, operation, revision, reservation, activity, actor.state(), actor.vacancy(), ResourceStockSourceCodec.claim(in));
            }
            case 32 -> {
                if (!(change(in, depth + 1) instanceof ColdEquipmentUse.Prepared request)) throw new IOException("COLD application lost its typed request");
                var result = new ColdEquipmentUse.Applied(request, ResourceStockSourceCodec.lease(in));
                if (!result.target().equals(target) || !result.operation().equals(operation)) throw new IOException("COLD application declaration changed"); yield result;
            }
            case 33 -> {
                if (!(change(in, depth + 1) instanceof ColdEquipmentUse.Prepared request)) throw new IOException("COLD closure lost its typed request");
                var result = new ColdEquipmentUse.Closed(request, in.readBoolean());
                if (!result.target().equals(target) || !result.operation().equals(operation)) throw new IOException("COLD closure declaration changed"); yield result;
            }
            case 1 -> {
                long revision = in.readLong(); var item = ExactItemStateCodec.read(in); var activity = ResidentAuthorityCodec.change(in);
                if (!(activity instanceof ResidentAuthorityChange.Acquire acquire)) throw new IOException("equipment use lacks an explicit activity request");
                yield new ExactEquipmentChange.Reserve(target, operation, revision, item, acquire, ShipmentStateCodec.endpoint(in));
            }
            case 2 -> new ExactEquipmentChange.Release(target, operation, ResidentAuthorityCodec.operation(in));
            case 3 -> {
                var claim = ResidentAuthorityCodec.operation(in); long revision = in.readLong(); var item = ExactItemStateCodec.read(in);
                var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(in.readUTF()), in.readLong());
                var actuation = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(body, ActorExecutionStateCodec.readId(in));
                var direction = switch (in.readUnsignedByte()) {
                    case 1 -> io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder.Direction.TAKE;
                    case 2 -> io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder.Direction.PLACE;
                    default -> throw new IOException("unknown owned equipment direction");
                };
                var service = EquipmentServiceRequestCodec.read(in).orElseThrow(() -> new IOException("missing owned equipment service"));
                var origin = new io.farfrontier.palemirror.frontier.v3.api.FixedPosition(new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(in.readLong()),
                        new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(in.readLong()), new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(in.readLong()));
                var visit = new EquipmentVisit(direction, service, origin); var endpoint = ShipmentStateCodec.endpoint(in);
                var slot = new io.farfrontier.palemirror.frontier.v3.model.InventoryCustody.ContainerSlot(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(in.readUTF()), in.readUnsignedByte());
                yield new ExactEquipmentChange.Transfer(target, operation, claim, revision, item, actuation, visit, endpoint, slot, PhysicalReplicaCustodyPayloadCodecs.readLease(in));
            }
            case 38 -> {
                var claim = ResidentAuthorityCodec.operation(in); long revision = in.readLong(); var item = ExactItemStateCodec.read(in);
                var grant = ResidentAuthorityCodec.grant(in); var actor = ResourceStockColdCodec.actor(in);
                var direction = switch (in.readUnsignedByte()) { case 1 -> ActorContainerItemOrder.Direction.TAKE; case 2 -> ActorContainerItemOrder.Direction.PLACE;
                    default -> throw new IOException("unknown source-only equipment direction"); };
                var service = EquipmentServiceRequestCodec.read(in).orElseThrow(() -> new IOException("missing source-only equipment service"));
                var origin = new io.farfrontier.palemirror.frontier.v3.api.FixedPosition(new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(in.readLong()),
                        new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(in.readLong()), new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(in.readLong()));
                var visit = new EquipmentVisit(direction, service, origin); var endpoint = ShipmentStateCodec.endpoint(in);
                var slot = new InventoryCustody.ContainerSlot(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(in.readUTF()), in.readUnsignedByte());
                yield new ExactEquipmentChange.SourceTransfer(target, operation, claim, revision, item, grant, actor, visit, endpoint, slot,
                        PhysicalReplicaCustodyPayloadCodecs.readLease(in), ResourceStockSourceCodec.source(in));
            }
            case 39 -> {
                var request = change(in, depth + 1);
                if (!(request instanceof ExactEquipmentChange.SourceTransfer transfer) || !target.equals(transfer.target()))
                    throw new IOException("unused equipment outcome lacks its source-only transfer");
                var unused = new ExactEquipmentChange.Unattempted(transfer, operation.producer());
                if (!operation.equals(unused.operation())) throw new IOException("unused equipment operation differs from its request");
                yield unused;
            }
            case 4 -> {
                var request = change(in, depth + 1);
                if (!(request instanceof ExactEquipmentChange.TransferRequest transfer) || !target.equals(transfer.target())) throw new IOException("native equipment outcome lacks its exact transfer");
                var outcome = switch (in.readUnsignedByte()) { case 1 -> ExactEquipmentChange.Outcome.APPLIED; case 2 -> ExactEquipmentChange.Outcome.UNUSED;
                    case 3 -> ExactEquipmentChange.Outcome.AMBIGUOUS; default -> throw new IOException("unknown native equipment outcome"); };
                yield new ExactEquipmentChange.Observed(transfer, operation, outcome, new UUID(in.readLong(), in.readLong()), in.readUTF());
            }
            case 5 -> {
                var receipt = change(in, depth + 1);
                if (!(receipt instanceof ExactEquipmentChange.Observed observed) || !target.equals(observed.target())) throw new IOException("native equipment closure lacks its exact outcome");
                yield new ExactEquipmentChange.Closed(observed, operation);
            }
            case 6 -> new MeleeEquipmentUse.Prepared(target, operation, ResidentAuthorityCodec.operation(in), in.readLong(),
                    ExactItemStateCodec.read(in), CombatWire.strike(in), in.readLong());
            case 7 -> {
                if (!(change(in, depth + 1) instanceof MeleeEquipmentUse.Prepared request) || !target.equals(request.target()))
                    throw new IOException("melee equipment outcome lacks its exact use");
                var outcome = switch (in.readUnsignedByte()) { case 1 -> ExactEquipmentChange.Outcome.APPLIED; case 2 -> ExactEquipmentChange.Outcome.UNUSED;
                    case 3 -> ExactEquipmentChange.Outcome.AMBIGUOUS; default -> throw new IOException("unknown melee equipment outcome"); };
                var impact = in.readBoolean() ? Optional.of(io.farfrontier.palemirror.frontier.v3.model.combat.MeleeOutcome.require(in.readUnsignedByte()))
                        : Optional.<io.farfrontier.palemirror.frontier.v3.model.combat.MeleeOutcome>empty();
                var condition = in.readBoolean() ? Optional.of(CombatWire.condition(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.ItemCondition>empty();
                yield new MeleeEquipmentUse.Observed(request, operation, outcome, impact, condition, in.readLong(), CombatWire.uuid(in), in.readUTF());
            }
            case 8 -> {
                if (!(change(in, depth + 1) instanceof MeleeEquipmentUse.Observed observed) || !target.equals(observed.target()))
                    throw new IOException("melee equipment closure lacks its exact outcome");
                yield new MeleeEquipmentUse.Closed(observed, operation);
            }
            case 9 -> {
                long revision = in.readLong(); var item = ExactItemStateCodec.read(in); var loan = ResidentAuthorityCodec.operation(in);
                int size = in.readInt(); if (size < 1 || size > 32768 || size > in.available()) throw new IOException("equipment fatality size bound");
                var death = (io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied) BODIES.decode("frontier.actor_body_died", in.readNBytes(size));
                yield new EquipmentDeath.Prepared(target, operation, revision, item, loan, death, CombatWire.uuid(in), in.readLong(), CombatWire.uuid(in),
                        in.readLong(), FrontierWorldPayloadCodecs.readBody(in));
            }
            case 10 -> {
                if (!(change(in, depth + 1) instanceof EquipmentDeath.Prepared request) || !target.equals(request.target())) throw new IOException("equipment death outcome lost its intention");
                yield new EquipmentDeath.Observed(request, operation, CombatWire.uuid(in), in.readUTF());
            }
            case 11 -> {
                if (!(change(in, depth + 1) instanceof EquipmentDeath.Observed observed) || !target.equals(observed.target())) throw new IOException("equipment death closure lost its observation");
                yield new EquipmentDeath.Closed(observed, operation);
            }
            case 12 -> {
                var loan = ResidentAuthorityCodec.operation(in); long revision = in.readLong();
                var item = ExactItemStateCodec.read(in); var shot = RangedWire.shot(in);
                if (!(resource(in) instanceof ResourceStockChange.Consume consume)) throw new IOException("ranged use lacks its ammunition participant");
                yield new RangedEquipmentUse.Prepared(target, operation, loan, revision, item, shot, consume, in.readLong());
            }
            case 13 -> {
                if (!(change(in, depth + 1) instanceof RangedEquipmentUse.Prepared request) || !target.equals(request.target()))
                    throw new IOException("ranged weapon outcome lost its intention");
                if (!(resource(in) instanceof ResourceStockChange.Observed observed)) throw new IOException("ranged outcome lost its ammunition receipt");
                yield new RangedEquipmentUse.Observed(request, operation, observed, in.readLong());
            }
            case 14 -> {
                if (!(change(in, depth + 1) instanceof RangedEquipmentUse.Observed observed) || !target.equals(observed.target()))
                    throw new IOException("ranged weapon closure lost its native observation");
                yield new RangedEquipmentUse.Closed(observed, operation);
            }
            case 15 -> new EquipmentGroundPickup.Prepared(target,operation,in.readLong(),ExactItemStateCodec.read(in),in.readLong(),in.readInt(),in.readInt(),in.readLong(),CombatWire.uuid(in),in.readLong(),switch(in.readUnsignedByte()) {
                case 1 -> EquipmentGroundPickup.Disposition.INVENTORY;case 2 -> EquipmentGroundPickup.Disposition.CREATIVE_DISCARD;
                default -> throw new IOException("unknown exact pickup disposition");
            });
            case 16 -> {
                if(!(change(in,depth+1) instanceof EquipmentGroundPickup.Prepared request) || !target.equals(request.target()))
                    throw new IOException("exact pickup lost its intention");
                var outcome=switch(in.readUnsignedByte()){case 1 -> ExactEquipmentChange.Outcome.APPLIED; case 2 -> ExactEquipmentChange.Outcome.UNUSED;
                    case 3 -> ExactEquipmentChange.Outcome.AMBIGUOUS; default -> throw new IOException("unknown exact pickup outcome");};
                yield new EquipmentGroundPickup.Observed(request,operation,outcome,CombatWire.uuid(in),in.readUTF());
            }
            case 17 -> {
                if(!(change(in,depth+1) instanceof EquipmentGroundPickup.Observed observed) || !target.equals(observed.target()))
                    throw new IOException("exact pickup lost its observation");
                yield new EquipmentGroundPickup.Closed(observed,operation);
            }
            case 18 -> new EquipmentPlayerToss.Prepared(target,operation,in.readLong(),ExactItemStateCodec.read(in),CombatWire.uuid(in),
                    in.readLong(),tossSource(in),CombatWire.uuid(in),in.readLong(),in.readInt(),in.readInt(),in.readLong());
            case 19 -> {
                if(!(change(in,depth+1) instanceof EquipmentPlayerToss.Prepared request) || !target.equals(request.target()))
                    throw new IOException("exact toss lost its intention");
                var outcome=switch(in.readUnsignedByte()){case 1 -> ExactEquipmentChange.Outcome.APPLIED; case 2 -> ExactEquipmentChange.Outcome.UNUSED;
                    case 3 -> ExactEquipmentChange.Outcome.AMBIGUOUS; default -> throw new IOException("unknown exact toss outcome");};
                yield new EquipmentPlayerToss.Observed(request,operation,outcome,CombatWire.uuid(in),in.readUTF());
            }
            case 20 -> {
                if(!(change(in,depth+1) instanceof EquipmentPlayerToss.Observed observed) || !target.equals(observed.target()))
                    throw new IOException("exact toss lost its observation");
                yield new EquipmentPlayerToss.Closed(observed,operation);
            }
            case 21 -> {
                var intention=ResidentAuthorityCodec.operation(in);
                yield new EquipmentGroundLoss.Prepared(target,operation,in.readLong(),ExactItemStateCodec.read(in),intention,
                    in.readLong(),in.readInt(),in.readInt(),in.readLong(),switch(in.readUnsignedByte()) {
                        case 1 -> EquipmentGroundLoss.Removal.KILLED;case 2 -> EquipmentGroundLoss.Removal.DISCARDED;
                        default -> throw new IOException("unknown exact loss removal");
                    });
            }
            case 22 -> {
                if(!(change(in,depth+1) instanceof EquipmentGroundLoss.Prepared request) || !target.equals(request.target()))
                    throw new IOException("exact loss lost its intention");
                var outcome=switch(in.readUnsignedByte()){case 1 -> ExactEquipmentChange.Outcome.APPLIED;case 2 -> ExactEquipmentChange.Outcome.UNUSED;
                    case 3 -> ExactEquipmentChange.Outcome.AMBIGUOUS;default -> throw new IOException("unknown exact loss outcome");};
                yield new EquipmentGroundLoss.Observed(request,operation,outcome,CombatWire.uuid(in),in.readUTF());
            }
            case 23 -> {
                if(!(change(in,depth+1) instanceof EquipmentGroundLoss.Observed observed) || !target.equals(observed.target()))
                    throw new IOException("exact loss lost its observation");
                yield new EquipmentGroundLoss.Closed(observed,operation);
            }
            case 28 -> new EquipmentActorDrop.Prepared(target,operation,in.readLong(),ExactItemStateCodec.read(in),ResidentAuthorityCodec.operation(in),
                    CombatWire.actuation(in),in.readLong(),CombatWire.uuid(in),in.readLong(),FrontierWorldPayloadCodecs.readBody(in));
            case 29 -> {
                if(!(change(in,depth+1) instanceof EquipmentActorDrop.Prepared request) || !target.equals(request.target()))throw new IOException("foreign actor drop preparation");
                var outcome=switch(in.readUnsignedByte()){case 1->ExactEquipmentChange.Outcome.APPLIED;case 2->ExactEquipmentChange.Outcome.UNUSED;case 3->ExactEquipmentChange.Outcome.AMBIGUOUS;
                    default->throw new IOException("unknown actor drop outcome");};
                yield new EquipmentActorDrop.Observed(request,operation,outcome,CombatWire.uuid(in),in.readUTF());
            }
            case 30 -> {
                if(!(change(in,depth+1) instanceof EquipmentActorDrop.Observed observed) || !target.equals(observed.target()))throw new IOException("foreign actor drop receipt");
                yield new EquipmentActorDrop.Closed(observed,operation);
            }
            case 24 -> new EquipmentContainerMove.Prepared(target,operation,in.readLong(),ExactItemStateCodec.read(in),
                    switch(in.readUnsignedByte()){case 1 -> EquipmentContainerMove.Direction.TAKE;case 2 -> EquipmentContainerMove.Direction.RETURN;
                        default -> throw new IOException("unknown exact menu move direction");},menuStorage(in),in.readLong(),CombatWire.uuid(in),in.readLong(),
                    in.readInt(),in.readLong(),new EquipmentContainerMove.PlayerSlot(in.readInt(),in.readInt()),
                    new EquipmentContainerMove.ContainerSlot(in.readInt(),in.readInt()),in.readUnsignedByte());
            case 25 -> {
                if(!(change(in,depth+1) instanceof EquipmentContainerMove.Request request) || !target.equals(request.target()))
                    throw new IOException("exact menu move lost its preparation");
                var outcome=switch(in.readUnsignedByte()){case 1 -> ExactEquipmentChange.Outcome.APPLIED;case 2 -> ExactEquipmentChange.Outcome.UNUSED;
                    case 3 -> ExactEquipmentChange.Outcome.AMBIGUOUS;default -> throw new IOException("unknown exact menu move outcome");};
                yield new EquipmentContainerMove.Observed(request,operation,outcome,CombatWire.uuid(in),in.readUTF());
            }
            case 27 -> {
                long revision=in.readLong();var item=ExactItemStateCodec.read(in);var storage=menuStorage(in);long incarnation=in.readLong();
                Optional<ExactEquipmentChange.Reserve> reservation=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in,depth+1) instanceof ExactEquipmentChange.Reserve value))throw new IOException("untyped storage drop claim");
                    reservation=Optional.of(value);
                }
                var carrier=CombatWire.uuid(in);long carrierEpoch=in.readLong();var position=FrontierWorldStateCodec.readPosition(in);
                var removal=providerRemoval(in);
                yield new EquipmentContainerMove.DropPrepared(target,operation,revision,item,storage,incarnation,reservation,carrier,carrierEpoch,position,removal);
            }
            case 26 -> {
                if(!(change(in,depth+1) instanceof EquipmentContainerMove.Observed observed) || !target.equals(observed.target()))
                    throw new IOException("exact menu move lost its observation");
                yield new EquipmentContainerMove.Closed(observed,operation);
            }
            default -> throw new IOException("unknown equipment event");
        };
    }
    public static byte[] snapshot(ExactEquipmentState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); ExactItemStateCodec.write(out, state.lastItem()); out.writeLong(state.revision());
            out.writeByte(state.acceptedSequences().size());
            for (var controller : state.acceptedSequences().entrySet().stream().sorted(Comparator.comparing(
                    (Map.Entry<CanonicalOwnerId, Long> entry) -> entry.getKey().kind().wireTag()).thenComparing(entry -> entry.getKey().subject().value())).toList()) {
                ResidentAuthorityCodec.owner(out, controller.getKey()); out.writeLong(controller.getValue());
                var uses = state.permittedUses().get(controller.getKey()); out.writeByte(uses.size());
                for (var use : uses.stream().sorted(Comparator.comparingInt(FrontierWireTags::tag)).toList()) out.writeByte(FrontierWireTags.tag(use));
            }
            out.writeBoolean(state.reservation().isPresent());
            if (state.reservation().isPresent()) change(out, state.reservation().orElseThrow());
            out.writeBoolean(state.lastAccepted().isPresent());
            if (state.lastAccepted().isPresent()) change(out, state.lastAccepted().orElseThrow());
            out.writeBoolean(state.transfer().isPresent());
            if (state.transfer().isPresent()) {
                var transfer = state.transfer().orElseThrow(); change(out, transfer.request()); out.writeBoolean(transfer.observed().isPresent());
                if (transfer.observed().isPresent()) change(out, transfer.observed().orElseThrow());
            }
            out.writeBoolean(state.lastSettled().isPresent()); if (state.lastSettled().isPresent()) change(out, state.lastSettled().orElseThrow());
            out.writeBoolean(state.meleeUse().pending().isPresent());
            if (state.meleeUse().pending().isPresent()) {
                var use = state.meleeUse().pending().orElseThrow(); change(out, use.request());
                out.writeBoolean(use.observed().isPresent()); if (use.observed().isPresent()) change(out, use.observed().orElseThrow());
            }
            out.writeBoolean(state.meleeUse().lastClosed().isPresent()); if (state.meleeUse().lastClosed().isPresent()) change(out, state.meleeUse().lastClosed().orElseThrow());
            out.writeBoolean(state.death().pending().isPresent());
            if (state.death().pending().isPresent()) {
                var pending = state.death().pending().orElseThrow(); change(out, pending.request());
                out.writeBoolean(pending.observed().isPresent()); if (pending.observed().isPresent()) change(out, pending.observed().orElseThrow());
            }
            out.writeBoolean(state.death().lastClosed().isPresent()); if (state.death().lastClosed().isPresent()) change(out, state.death().lastClosed().orElseThrow());
            out.writeBoolean(state.rangedUse().pending().isPresent());
            if (state.rangedUse().pending().isPresent()) {
                var pending = state.rangedUse().pending().orElseThrow(); change(out, pending.request());
                out.writeBoolean(pending.observed().isPresent()); if (pending.observed().isPresent()) change(out, pending.observed().orElseThrow());
            }
            out.writeBoolean(state.rangedUse().lastClosed().isPresent()); if (state.rangedUse().lastClosed().isPresent()) change(out, state.rangedUse().lastClosed().orElseThrow());
            out.writeBoolean(state.groundPickup().pending().isPresent());
            if(state.groundPickup().pending().isPresent()) {
                var pickup=state.groundPickup().pending().orElseThrow(); change(out,pickup.request()); out.writeBoolean(pickup.observed().isPresent());
                if(pickup.observed().isPresent())change(out,pickup.observed().orElseThrow());
            }
            out.writeBoolean(state.groundPickup().lastClosed().isPresent());if(state.groundPickup().lastClosed().isPresent())change(out,state.groundPickup().lastClosed().orElseThrow());
            out.writeBoolean(state.playerToss().pending().isPresent());
            if(state.playerToss().pending().isPresent()) {
                var toss=state.playerToss().pending().orElseThrow(); change(out,toss.request()); out.writeBoolean(toss.observed().isPresent());
                if(toss.observed().isPresent())change(out,toss.observed().orElseThrow());
            }
            out.writeBoolean(state.playerToss().lastClosed().isPresent());if(state.playerToss().lastClosed().isPresent())change(out,state.playerToss().lastClosed().orElseThrow());
            out.writeBoolean(state.groundLoss().pending().isPresent());
            if(state.groundLoss().pending().isPresent()) {
                var loss=state.groundLoss().pending().orElseThrow();change(out,loss.request());out.writeBoolean(loss.observed().isPresent());
                if(loss.observed().isPresent())change(out,loss.observed().orElseThrow());
            }
            out.writeBoolean(state.groundLoss().lastClosed().isPresent());if(state.groundLoss().lastClosed().isPresent())change(out,state.groundLoss().lastClosed().orElseThrow());
            out.writeBoolean(state.containerMove().pending().isPresent());
            if(state.containerMove().pending().isPresent()) {
                var move=state.containerMove().pending().orElseThrow();change(out,move.request());out.writeBoolean(move.observed().isPresent());
                if(move.observed().isPresent())change(out,move.observed().orElseThrow());
            }
            out.writeBoolean(state.containerMove().lastClosed().isPresent());if(state.containerMove().lastClosed().isPresent())change(out,state.containerMove().lastClosed().orElseThrow());
            out.writeBoolean(state.actorDrop().pending().isPresent());
            if(state.actorDrop().pending().isPresent()) {
                var drop=state.actorDrop().pending().orElseThrow();change(out,drop.request());out.writeBoolean(drop.observed().isPresent());
                if(drop.observed().isPresent())change(out,drop.observed().orElseThrow());
            }
            out.writeBoolean(state.actorDrop().lastClosed().isPresent());if(state.actorDrop().lastClosed().isPresent())change(out,state.actorDrop().lastClosed().orElseThrow());

            cold(out, state.coldUse());
            out.writeBoolean(state.lastWork().isPresent()); if (state.lastWork().isPresent()) change(out, state.lastWork().orElseThrow());

        });
    }
    public static ExactEquipmentState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = ResidentAuthorityCodec.owner(in); var item = ExactItemStateCodec.read(in); long revision = in.readLong();
            int controllers = in.readUnsignedByte();
            if (controllers == 0 || controllers > ExactEquipmentState.MAX_CONTROLLERS) throw new IOException("equipment controller bound");
            var sequences = new LinkedHashMap<CanonicalOwnerId, Long>(); var permissions = new LinkedHashMap<CanonicalOwnerId, Set<ActorActivityKind>>();
            for (int index = 0; index < controllers; index++) {
                var controller = ResidentAuthorityCodec.owner(in);
                if (sequences.putIfAbsent(controller, in.readLong()) != null) throw new IOException("duplicate equipment controller");
                int size = in.readUnsignedByte(); if (size == 0 || size > ActorActivityKind.values().length) throw new IOException("equipment use bound");
                var uses = EnumSet.noneOf(ActorActivityKind.class);
                for (int use = 0; use < size; use++) if (!uses.add(FrontierWireTags.require(ActorActivityKind.class, in.readUnsignedByte())))
                    throw new IOException("duplicate equipment use");
                permissions.put(controller, Set.copyOf(uses));
            }
            Optional<ExactEquipmentChange.Reserve> claim = Optional.empty();
            if (in.readBoolean()) {
                var value = change(in);
                if (!(value instanceof ExactEquipmentChange.Reserve reserve)) throw new IOException("equipment claim is not a reservation");
                claim = Optional.of(reserve);
            }
            var receipt = in.readBoolean() ? Optional.of(change(in)) : Optional.<ExactEquipmentChange>empty();
            Optional<ExactEquipmentState.PendingTransfer> pending = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof ExactEquipmentChange.TransferRequest request)) throw new IOException("pending equipment operation is not a transfer");
                Optional<ExactEquipmentChange.Observed> observed = Optional.empty();
                if (in.readBoolean()) {
                    if (!(change(in) instanceof ExactEquipmentChange.Observed result)) throw new IOException("pending native result is not an observation");
                    observed = Optional.of(result);
                }
                pending = Optional.of(new ExactEquipmentState.PendingTransfer(request, observed));
            }
            Optional<ExactEquipmentChange.TransferTerminal> settled = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof ExactEquipmentChange.TransferTerminal closed)) throw new IOException("equipment settlement is not a terminal transfer result");
                settled = Optional.of(closed);
            }
            Optional<MeleeEquipmentUse.Pending> use = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof MeleeEquipmentUse.Prepared request)) throw new IOException("pending melee use lacks its typed intention");
                Optional<MeleeEquipmentUse.Observed> observed = Optional.empty();
                if (in.readBoolean()) {
                    if (!(change(in) instanceof MeleeEquipmentUse.Observed value)) throw new IOException("pending melee outcome is not an observation");
                    observed = Optional.of(value);
                }
                use = Optional.of(new MeleeEquipmentUse.Pending(request, observed));
            }
            Optional<MeleeEquipmentUse.Closed> used = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof MeleeEquipmentUse.Closed value)) throw new IOException("melee equipment receipt is not a closure");
                used = Optional.of(value);
            }
            Optional<EquipmentDeath.Pending> dying = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof EquipmentDeath.Prepared request)) throw new IOException("equipment death lost its typed intention");
                Optional<EquipmentDeath.Observed> observation = Optional.empty();
                if (in.readBoolean()) {
                    if (!(change(in) instanceof EquipmentDeath.Observed value)) throw new IOException("equipment death has an untyped observation");
                    observation = Optional.of(value);
                }
                dying = Optional.of(new EquipmentDeath.Pending(request, observation));
            }
            Optional<EquipmentDeath.Closed> died = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof EquipmentDeath.Closed value)) throw new IOException("equipment death lost its closure");
                died = Optional.of(value);
            }
            Optional<RangedEquipmentUse.Pending> ranged = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof RangedEquipmentUse.Prepared request)) throw new IOException("ranged weapon lost its typed intention");
                Optional<RangedEquipmentUse.Observed> observation = Optional.empty();
                if (in.readBoolean()) {
                    if (!(change(in) instanceof RangedEquipmentUse.Observed value)) throw new IOException("ranged weapon lost its typed outcome");
                    observation = Optional.of(value);
                }
                ranged = Optional.of(new RangedEquipmentUse.Pending(request, observation));
            }
            Optional<RangedEquipmentUse.Closed> shot = Optional.empty();
            if (in.readBoolean()) {
                if (!(change(in) instanceof RangedEquipmentUse.Closed value)) throw new IOException("ranged weapon lost its typed closure");
                shot = Optional.of(value);
            }
            Optional<EquipmentGroundPickup.Pending> pickup=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentGroundPickup.Prepared request))throw new IOException("untyped exact pickup intention");
                Optional<EquipmentGroundPickup.Observed> observation=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in) instanceof EquipmentGroundPickup.Observed value))throw new IOException("untyped exact pickup observation");
                    observation=Optional.of(value);
                }
                pickup=Optional.of(new EquipmentGroundPickup.Pending(request,observation));
            }
            Optional<EquipmentGroundPickup.Closed> picked=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentGroundPickup.Closed value))throw new IOException("untyped exact pickup closure");
                picked=Optional.of(value);
            }
            Optional<EquipmentPlayerToss.Pending> toss=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentPlayerToss.Prepared request))throw new IOException("untyped exact toss intention");
                Optional<EquipmentPlayerToss.Observed> observation=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in) instanceof EquipmentPlayerToss.Observed value))throw new IOException("untyped exact toss observation");
                    observation=Optional.of(value);
                }
                toss=Optional.of(new EquipmentPlayerToss.Pending(request,observation));
            }
            Optional<EquipmentPlayerToss.Closed> tossed=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentPlayerToss.Closed value))throw new IOException("untyped exact toss closure");
                tossed=Optional.of(value);
            }
            Optional<EquipmentGroundLoss.Pending> loss=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentGroundLoss.Prepared request))throw new IOException("untyped exact loss intention");
                Optional<EquipmentGroundLoss.Observed> observation=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in) instanceof EquipmentGroundLoss.Observed value))throw new IOException("untyped exact loss observation");
                    observation=Optional.of(value);
                }
                loss=Optional.of(new EquipmentGroundLoss.Pending(request,observation));
            }
            Optional<EquipmentGroundLoss.Closed> lost=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentGroundLoss.Closed value))throw new IOException("untyped exact loss closure");lost=Optional.of(value);
            }
            Optional<EquipmentContainerMove.Pending> moving=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentContainerMove.Request request))throw new IOException("untyped exact menu move preparation");
                Optional<EquipmentContainerMove.Observed> observed=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in) instanceof EquipmentContainerMove.Observed value))throw new IOException("untyped exact menu move observation");
                    observed=Optional.of(value);
                }
                moving=Optional.of(new EquipmentContainerMove.Pending(request,observed));
            }
            Optional<EquipmentContainerMove.Closed> moved=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentContainerMove.Closed value))throw new IOException("untyped exact menu move closure");moved=Optional.of(value);
            }
            Optional<EquipmentActorDrop.Pending> actorDrop=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentActorDrop.Prepared request))throw new IOException("untyped actor drop preparation");
                Optional<EquipmentActorDrop.Observed> observed=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in) instanceof EquipmentActorDrop.Observed value))throw new IOException("untyped actor drop observation");observed=Optional.of(value);
                }
                actorDrop=Optional.of(new EquipmentActorDrop.Pending(request,observed));
            }
            Optional<EquipmentActorDrop.Closed> actorDropped=Optional.empty();
            if(in.readBoolean()) {
                if(!(change(in) instanceof EquipmentActorDrop.Closed value))throw new IOException("untyped actor drop closure");actorDropped=Optional.of(value);
            }
            return new ExactEquipmentState(owner, item, revision, permissions, sequences, claim, receipt, pending, settled,
                    new MeleeEquipmentUse.State(use, used), new EquipmentDeath.State(dying, died), new RangedEquipmentUse.State(ranged, shot),
                    new EquipmentGroundPickup.State(pickup,picked),new EquipmentPlayerToss.State(toss,tossed),new EquipmentGroundLoss.State(loss,lost),
                    new EquipmentContainerMove.State(moving,moved),new EquipmentActorDrop.State(actorDrop,actorDropped), cold(in), lastWork(in));
        });
    }
    private static Optional<ExactEquipmentChange.WorkUsed> lastWork(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return Optional.empty();
        if (!(change(in) instanceof ExactEquipmentChange.WorkUsed work)) throw new IOException("work adoption lost its typed receipt");
        return Optional.of(work);
    }
    private static void cold(DataOutputStream out, ColdEquipmentUse.State state) throws IOException {
        out.writeBoolean(state.pending().isPresent());
        if (state.pending().isPresent()) {
            var value = state.pending().orElseThrow(); change(out, value.request()); out.writeBoolean(value.lease().isPresent());
            if (value.lease().isPresent()) ResourceStockSourceCodec.lease(out, value.lease().orElseThrow());
        }
        out.writeBoolean(state.last().isPresent()); if (state.last().isPresent()) change(out, state.last().orElseThrow());
    }
    private static ColdEquipmentUse.State cold(DataInputStream in) throws IOException {
        var pending = Optional.<ColdEquipmentUse.Pending>empty();
        if (in.readBoolean()) {
            if (!(change(in) instanceof ColdEquipmentUse.Prepared request)) throw new IOException("untyped COLD item request");
            pending = Optional.of(new ColdEquipmentUse.Pending(request, in.readBoolean() ? Optional.of(ResourceStockSourceCodec.lease(in)) : Optional.empty()));
        }
        var last = Optional.<ColdEquipmentUse.Closed>empty();
        if (in.readBoolean()) { if (!(change(in) instanceof ColdEquipmentUse.Closed closed)) throw new IOException("untyped COLD item closure"); last = Optional.of(closed); }
        return new ColdEquipmentUse.State(pending, last);
    }
    static void resource(DataOutputStream out, ResourceStockChange value) throws IOException {
        byte[] bytes = ResourceStockCodec.event(value); out.writeInt(bytes.length); out.write(bytes);
    }
    static ResourceStockChange resource(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size < 1 || size > MAX_BYTES || size > in.available()) throw new IOException("ranged ammunition participant size bound");
        return ResourceStockCodec.event(in.readNBytes(size));
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported equipment owner format; create a fresh world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("equipment owner size bound"); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("equipment owner size bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            T value = reader.read(in); if (in.available() != 0) throw new IOException("trailing equipment owner data"); return value;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
