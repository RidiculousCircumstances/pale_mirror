package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.io.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierPayloadIO.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierValueCodec.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.ActorLocationCodec.*;

final class PhysicalInventoryTransfersPayloadCodec implements PayloadCodec {
    private static final int MAX_BYTES = 1_048_576;
    private final PayloadCodec handoff;
    PhysicalInventoryTransfersPayloadCodec(PayloadCodec handoff) { this.handoff = Objects.requireNonNull(handoff); }
    @Override public String type() { return "frontier.physical_inventory_transfers_observed"; }
    @Override public byte[] encode(FrontierPayload payload) {
        byte[] encoded = encodePayload(out -> {
            var batch = (PhysicalInventoryTransfersObserved) payload; out.writeByte(1); out.writeByte(batch.resources().size());
            for (var resource : batch.resources()) { byte[] bytes = handoff.encode(resource); out.writeInt(bytes.length); out.write(bytes); }
            out.writeByte(batch.exactItems().size());
            for (var item : batch.exactItems()) { writeSubject(out, item.itemId()); writeObservedCustody(out, item.from()); writeObservedCustody(out, item.to()); }
        });
        if (encoded.length > MAX_BYTES) throw new IllegalArgumentException("unbounded physical transfer batch encoding");
        return encoded;
    }
    @Override public FrontierPayload decode(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("unbounded physical transfer batch encoding");
        return decodePayload(bytes, in -> {
            if (in.readUnsignedByte() != 1) throw new IllegalArgumentException("unsupported physical transfer batch format");
            int count = in.readUnsignedByte(); if (count > 64) throw new IllegalArgumentException("unbounded resource transfer batch");
            var resources = new ArrayList<FungibleResourceHandoffObserved>();
            for (int i = 0; i < count; i++) {
                int size = in.readInt(); if (size < 1 || size > in.available()) throw new IllegalArgumentException("invalid embedded handoff size");
                resources.add((FungibleResourceHandoffObserved) handoff.decode(in.readNBytes(size)));
            }
            int exact = in.readUnsignedByte(); if (exact + count > 64) throw new IllegalArgumentException("unbounded exact transfer batch");
            var items = new ArrayList<ExactItemCustodyChanged>();
            for (int i = 0; i < exact; i++) items.add(new ExactItemCustodyChanged(readSubject(in).value(), readObservedCustody(in), readObservedCustody(in)));
            return new PhysicalInventoryTransfersObserved(resources, items);
        });
    }
    static void writeObservedCustody(DataOutputStream output, InventoryCustody custody) throws IOException {
        if (custody instanceof InventoryCustody.ContainerSlot slot) { output.writeByte(0); writeSubject(output, slot.containerId()); output.writeByte(slot.slot()); }
        else if (custody instanceof InventoryCustody.Player player) { output.writeByte(1); writeString(output, player.playerId().toString()); }
        else if (custody instanceof InventoryCustody.WorldCarrier carrier) { output.writeByte(2); writeString(output, carrier.carrierId().toString()); }
        else if (custody instanceof InventoryCustody.Actor actor) { output.writeByte(3); writeSubject(output, actor.actorId()); }
        else throw new IllegalArgumentException("observed item custody payload cannot encode cargo custody"); } static InventoryCustody readObservedCustody(DataInputStream input) throws IOException {
        return switch (input.readUnsignedByte()) { case 0 -> new InventoryCustody.ContainerSlot(readSubject(input).value(), input.readUnsignedByte());
            case 1 -> new InventoryCustody.Player(java.util.UUID.fromString(readString(input)));
            case 2 -> new InventoryCustody.WorldCarrier(java.util.UUID.fromString(readString(input))); case 3 -> new InventoryCustody.Actor(readSubject(input).value());
            default -> throw new IllegalArgumentException("unknown observed item custody kind"); };
    }
}
