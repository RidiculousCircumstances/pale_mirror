package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Shared value grammar; independent owner snapshots do not depend on a whole-world codec. */
final class FrontierValueCodec {
    private static final int MAX_ENTRIES = 65_535;
    private FrontierValueCodec() { }
    static void writeCustody(DataOutputStream output, InventoryCustody custody) throws IOException {
        if (custody instanceof InventoryCustody.ContainerSlot slot) { output.writeByte(0); writeString(output, slot.containerId().value()); output.writeByte(slot.slot()); }
        else if (custody instanceof InventoryCustody.Cargo cargo) { output.writeByte(1); writeString(output, cargo.cargoId().value()); }
        else if (custody instanceof InventoryCustody.Player player) { output.writeByte(2); writeString(output, player.playerId().toString()); }
        else if (custody instanceof InventoryCustody.WorldCarrier carrier) { output.writeByte(3); writeString(output, carrier.carrierId().toString()); }
        else { output.writeByte(4); writeString(output, ((InventoryCustody.Actor) custody).actorId().value()); }
    } static InventoryCustody readCustody(DataInputStream input) throws IOException {
        return switch (input.readUnsignedByte()) {
            case 0 -> new InventoryCustody.ContainerSlot(new SubjectId(readString(input)), input.readUnsignedByte());
            case 1 -> new InventoryCustody.Cargo(new SubjectId(readString(input)));
            case 2 -> new InventoryCustody.Player(UUID.fromString(readString(input)));
            case 3 -> new InventoryCustody.WorldCarrier(UUID.fromString(readString(input))); case 4 -> new InventoryCustody.Actor(new SubjectId(readString(input)));
            default -> throw new IllegalArgumentException("unknown inventory custody");
        };
    } static void writePosition(DataOutputStream output, BlockPosition position) throws IOException {
        output.writeInt(position.x()); output.writeInt(position.y()); output.writeInt(position.z());
    }
    static BlockPosition readPosition(DataInputStream input) throws IOException { return new BlockPosition(input.readInt(), input.readInt(), input.readInt()); }
    static void writeCount(DataOutputStream output, int count) throws IOException {
        if (count > MAX_ENTRIES) throw new IllegalArgumentException("too many Frontier v3 state entries");
        output.writeShort(count);
    }
    static int readCount(DataInputStream input) throws IOException { return input.readUnsignedShort(); }
    static void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8); if (bytes.length > 256) throw new IllegalArgumentException("state identifier is too long");
        output.writeShort(bytes.length); output.write(bytes);
    }
    record SubjectIdHolder(SubjectId value) { }
    static void writeSubject(DataOutputStream output, SubjectId value) throws IOException { writeString(output, value.value()); }
    static SubjectIdHolder readSubject(DataInputStream input) throws IOException { return new SubjectIdHolder(new SubjectId(readString(input))); }
    static String readString(DataInputStream input) throws IOException { return readString(input, input.readUnsignedShort()); }
    static String readString(DataInputStream input, int length) throws IOException {
        if (length > 256) throw new IllegalArgumentException("state identifier is too long");
        byte[] bytes = input.readNBytes(length); if (bytes.length != length) throw new IOException("truncated state identifier");
        return new String(bytes, StandardCharsets.UTF_8);
    }
    static void writeDiagnosticTuple(DataOutputStream output, DiagnosticTuple diagnostic) throws IOException {
        output.writeShort(diagnostic.reason().wireTag()); output.writeByte(diagnostic.category().wireTag());
        output.writeByte(DiagnosticWireTags.ownerTag(diagnostic.owner().kind())); writeString(output, diagnostic.owner().id().value());
        output.writeByte(DiagnosticWireTags.subjectTag(diagnostic.subject().kind())); writeString(output, diagnostic.subject().id().value());
        output.writeByte(diagnostic.disposition().wireTag());
    }
    static DiagnosticTuple readDiagnosticTuple(DataInputStream input) throws IOException {
        return new DiagnosticTuple(DiagnosticWireTags.reason(input.readUnsignedShort()), DiagnosticWireTags.category(input.readUnsignedByte()),
                new DiagnosticOwner(DiagnosticWireTags.ownerKind(input.readUnsignedByte()), new SubjectId(readString(input))),
                new DiagnosticSubject(DiagnosticWireTags.subjectKind(input.readUnsignedByte()), new SubjectId(readString(input))),
                DiagnosticWireTags.disposition(input.readUnsignedByte()));
    }

}
