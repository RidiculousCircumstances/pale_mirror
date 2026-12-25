package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.io.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierPayloadIO.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierValueCodec.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.ActorLocationCodec.*;

final class ContainerPlayerEditPayloadCodec implements PayloadCodec {
    @Override public String type() { return "frontier.container_player_edit_observed"; }
    @Override public byte[] encode(FrontierPayload payload) { return encodePayload(out -> {
        var edit = (ContainerPlayerEditObserved) payload;
        out.writeByte(4);
        writeString(out, edit.playerId().toString()); writeString(out, edit.interactionId().toString());
        out.writeByte(edit.members().size());
        for (var member : edit.members()) {
            writeSubject(out, member.containerId()); out.writeByte(member.accounts().size());
            for (var account : new TreeMap<>(member.accounts()).entrySet()) { writeString(out, account.getKey().value()); writeSubject(out, account.getValue()); }
            writeSubject(out, member.ownerId());
            out.writeLong(member.epoch()); stacks(out, member.before()); stacks(out, member.after());
        }
        out.writeBoolean(edit.returning().isPresent());
        if (edit.returning().isPresent()) {
            var source = edit.returning().orElseThrow(); writeSubject(out, source.bindingId()); writeSubject(out, source.accountId());
            out.writeLong(source.epoch()); out.writeInt(source.slot()); writeString(out, source.itemKind());
            out.writeInt(source.quantity()); out.writeInt(source.remaining());
        }
        out.writeBoolean(edit.exactChange().isPresent());
        if (edit.exactChange().isPresent()) {
            switch (edit.exactChange().orElseThrow()) {
                case ExactItemContainerChange.Contribution contribution -> {
                    out.writeByte(1); ExactItemStateCodec.write(out, contribution.after());
                }
                case ExactItemContainerChange.Transfer returned -> {
                    out.writeByte(2); ExactItemStateCodec.write(out, returned.before()); ExactItemStateCodec.write(out, returned.after());
                }
            }
        }
    }); }
    @Override public FrontierPayload decode(byte[] bytes) { return decodePayload(bytes, in -> {
        if (in.readUnsignedByte() != 4) throw new IllegalArgumentException("incompatible player interaction payload format");
        var player = UUID.fromString(readString(in)); var interaction = UUID.fromString(readString(in));
        int count = in.readUnsignedByte(); if (count < 1 || count > 54) throw new IllegalArgumentException("invalid composed member count");
        var members = new ArrayList<ContainerPlayerEditObserved.Member>();
        for (int i = 0; i < count; i++) {
            var container = readSubject(in).value(); int sections = in.readUnsignedByte();
            if (sections < 1 || sections > 4) throw new IllegalArgumentException("invalid compartment declaration count");
            var accounts = new TreeMap<ContainerSectionId, SubjectId>();
            for (int j = 0; j < sections; j++) if (accounts.put(new ContainerSectionId(readString(in)), readSubject(in).value()) != null)
                throw new IllegalArgumentException("duplicate compartment declaration");
            var owner = readSubject(in).value();
            long epoch = in.readLong(); members.add(new ContainerPlayerEditObserved.Member(container, accounts, owner, epoch,
                    stacks(in, container), stacks(in, container)));
        }
        Optional<ContainerPlayerEditObserved.PlayerReturn> source = in.readBoolean()
                ? Optional.of(new ContainerPlayerEditObserved.PlayerReturn(readSubject(in).value(), readSubject(in).value(),
                    in.readLong(), in.readInt(), readString(in), in.readInt(), in.readInt())) : Optional.empty();
        Optional<ExactItemContainerChange> exact = in.readBoolean() ? Optional.of(switch (in.readUnsignedByte()) {
            case 1 -> new ExactItemContainerChange.Contribution(ExactItemStateCodec.read(in));
            case 2 -> new ExactItemContainerChange.Transfer(ExactItemStateCodec.read(in), ExactItemStateCodec.read(in));
            default -> throw new IllegalArgumentException("unknown exact ingress provenance");
        }) : Optional.empty();
        return new ContainerPlayerEditObserved(player, interaction, members, source, exact);
    }); }
    private static void stacks(DataOutputStream out, List<FungiblePhysicalObservation.Stack> stacks) throws IOException {
        out.writeByte(stacks.size());
        for (var stack : stacks) {
            out.writeByte(((PhysicalStackAddress.ContainerSlot) stack.address()).slot().slot());
            writeString(out, stack.itemKind()); out.writeByte(stack.quantity());
        }
    }
    private static List<FungiblePhysicalObservation.Stack> stacks(DataInputStream in, SubjectId container) throws IOException {
        int count = in.readUnsignedByte(); if (count > 54) throw new IllegalArgumentException("unbounded composed layout");
        var stacks = new ArrayList<FungiblePhysicalObservation.Stack>();
        for (int i = 0; i < count; i++) stacks.add(new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(container, in.readUnsignedByte())),
                readString(in), in.readUnsignedByte()));
        return List.copyOf(stacks);
    }
}
