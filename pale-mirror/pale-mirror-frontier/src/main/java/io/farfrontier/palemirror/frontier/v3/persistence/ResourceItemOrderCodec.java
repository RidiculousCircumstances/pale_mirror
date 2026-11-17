package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.Optional;
import static io.farfrontier.palemirror.frontier.v3.persistence.CombatWire.*;

/** Explicit personal and claimed material grammars. The enclosing declared activity selects the grammar; payload shape never selects authority. */
final class ResourceItemOrderCodec {
    private ResourceItemOrderCodec() { }
    static void write(DataOutputStream out, ActorResourceItemOrder order) throws IOException { write(out, order, false); }
    static void writeClaimed(DataOutputStream out, ActorResourceItemOrder order) throws IOException { write(out, order, true); }
    private static void write(DataOutputStream out, ActorResourceItemOrder order, boolean claimed) throws IOException {
        id(out, order.ownerId()); id(out, order.actorId());
        out.writeByte(order.direction() == ActorContainerItemOrder.Direction.TAKE ? 1 : 2);
        var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
        if (claimed != portion.claimId().isPresent() || portion.delegation().isPresent()) throw new IllegalArgumentException("resource order differs from its explicitly declared claim grammar");
        id(out, portion.sourceAccountId()); FungibleResourceStateCodec.writeResourceCustody(out, portion.sourceCustody());
        id(out, portion.destinationAccountId()); FungibleResourceStateCodec.writeResourceCustody(out, portion.destinationCustody());
        if (claimed) id(out, portion.claimId().orElseThrow());
        out.writeUTF(portion.itemKind()); ShipmentStateCodec.lots(out, portion.lotQuantities());
        switch (order) {
            case ActorGroundItemOrder ground -> { out.writeByte(3); uuid(out, ground.entityId()); out.writeLong(ground.sourceEpoch()); }
            case ActorContainerItemOrder container -> {
                switch (container.containerEndpoint()) {
                    case ActorContainerItemOrder.ContainerEndpoint.FungibleContainer endpoint -> { out.writeByte(1); id(out, endpoint.containerId()); }
                    case ActorContainerItemOrder.ContainerEndpoint.FungibleStation endpoint -> {
                        out.writeByte(2); ProductionStationSpecCodec.write(out, endpoint.spec());
                        out.writeByte(switch (endpoint.port()) { case INPUT -> 1; case OUTPUT -> 2; case FUEL -> 3; case MAINTENANCE_TARGET -> 4; });
                    }
                    default -> throw new IllegalArgumentException("resource order has an exact-item endpoint");
                }
            }
        }
        FrontierWorldStateCodec.writePosition(out, order.station().support()); ActorItemSlotCodec.write(out, order.actorSlot());
        out.writeLong(order.goalOrdinal()); out.writeLong(order.goalRevision());
    }
    static ActorResourceItemOrder read(DataInputStream in) throws IOException { return read(in, false); }
    static ActorResourceItemOrder readClaimed(DataInputStream in) throws IOException { return read(in, true); }
    private static ActorResourceItemOrder read(DataInputStream in, boolean claimed) throws IOException {
        var owner = id(in); var actor = id(in);
        var direction = switch (in.readUnsignedByte()) { case 1 -> ActorContainerItemOrder.Direction.TAKE; case 2 -> ActorContainerItemOrder.Direction.PLACE; default -> throw new IOException("unknown material direction"); };
        var from = id(in); var source = FungibleResourceStateCodec.readResourceCustody(in);
        var to = id(in); var destination = FungibleResourceStateCodec.readResourceCustody(in);
        var portion = new ActorContainerItemOrder.Portion.Fungible(from, source, to, destination, claimed ? Optional.of(id(in)) : Optional.empty(), in.readUTF(), ShipmentStateCodec.lots(in));
        int kind = in.readUnsignedByte(); ActorContainerItemOrder.ContainerEndpoint endpoint = null; java.util.UUID entity = null; long epoch = 0;
        switch (kind) {
            case 1 -> endpoint = new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(id(in));
            case 2 -> {
                var spec = ProductionStationSpecCodec.read(in);
                var port = switch (in.readUnsignedByte()) { case 1 -> ActorContainerItemOrder.StationPort.INPUT; case 2 -> ActorContainerItemOrder.StationPort.OUTPUT;
                    case 3 -> ActorContainerItemOrder.StationPort.FUEL; case 4 -> ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET; default -> throw new IOException("unknown material port"); };
                endpoint = new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, port);
            }
            case 3 -> { entity = uuid(in); epoch = in.readLong(); }
            default -> throw new IOException("unknown material endpoint");
        }
        var station = new SurfaceAnchor(FrontierWorldStateCodec.readPosition(in)); var slot = ActorItemSlotCodec.read(in); long ordinal = in.readLong(), revision = in.readLong();
        if (kind == 3) {
            if (direction != ActorContainerItemOrder.Direction.TAKE) throw new IOException("ground material is not a deposit port");
            return new ActorGroundItemOrder(owner, actor, portion, entity, epoch, station, slot, ordinal, revision);
        }
        return new ActorContainerItemOrder(owner, actor, direction, portion, endpoint, station, slot, ordinal, revision);
    }
}
