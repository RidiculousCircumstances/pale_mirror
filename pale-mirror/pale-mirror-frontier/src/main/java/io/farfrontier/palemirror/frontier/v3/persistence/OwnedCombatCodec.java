package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.Optional;

/** Local mechanical history uses the existing shared combat and exact-item wire formats. */
public final class OwnedCombatCodec {
    private static final int FORMAT = 3, MAX_BYTES = 1024 * 1024;
    private OwnedCombatCodec() { }
    public static byte[] event(OwnedCombatEvent event) {
        return write(out -> {
            out.writeByte(FORMAT);
            switch (event) {
                case OwnedCombatEvent.Prepared prepared -> { out.writeByte(1); ExactEquipmentCodec.change(out, prepared.request()); out.writeLong(prepared.expectedRevision()); }
                case OwnedCombatEvent.CoordinationRequested value -> {
                    out.writeByte(4); ExactEquipmentCodec.change(out, value.request()); out.writeLong(value.expectedRevision()); OwnedEncounterCodec.key(out, value.key());
                }
                case OwnedCombatEvent.Coordinated value -> { out.writeByte(5); ExactEquipmentCodec.change(out, value.request()); }
                case OwnedCombatEvent.Closed closed -> { out.writeByte(2); ExactEquipmentCodec.change(out, closed.receipt()); out.writeLong(closed.tick()); }
                case OwnedCombatEvent.Refused refused -> { out.writeByte(3); ExactEquipmentCodec.change(out, refused.request()); out.writeLong(refused.tick()); }
            }
        });
    }
    public static OwnedCombatEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in);
            return switch (in.readUnsignedByte()) {
                case 1 -> new OwnedCombatEvent.Prepared(prepared(in), in.readLong());
                case 2 -> new OwnedCombatEvent.Closed(closed(in), in.readLong());
                case 3 -> new OwnedCombatEvent.Refused(prepared(in), in.readLong());
                case 4 -> new OwnedCombatEvent.CoordinationRequested(prepared(in), in.readLong(), OwnedEncounterCodec.key(in));
                case 5 -> new OwnedCombatEvent.Coordinated(prepared(in));
                default -> throw new IOException("unknown local combat event");
            };
        });
    }
    public static byte[] snapshot(OwnedCombatState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeLong(state.lastAttempt()); out.writeLong(state.atTick());
            CombatStateCodec.write(out, state.mechanics()); out.writeBoolean(state.pending().isPresent());
            if (state.pending().isPresent()) ExactEquipmentCodec.change(out, state.pending().orElseThrow());
            out.writeBoolean(state.lastClosed().isPresent());
            if (state.lastClosed().isPresent()) ExactEquipmentCodec.change(out, state.lastClosed().orElseThrow());
            out.writeBoolean(state.coordination().isPresent()); if (state.coordination().isPresent()) OwnedEncounterCodec.key(out, state.coordination().orElseThrow());
        });
    }
    public static OwnedCombatState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(), lastAttempt = in.readLong(), tick = in.readLong();
            var mechanics = CombatStateCodec.read(in); var pending = in.readBoolean() ? Optional.of(prepared(in)) : Optional.<MeleeEquipmentUse.Prepared>empty();
            var closed = in.readBoolean() ? Optional.of(closed(in)) : Optional.<MeleeEquipmentUse.Closed>empty();
            var coordination = in.readBoolean() ? Optional.of(OwnedEncounterCodec.key(in)) : Optional.<io.farfrontier.palemirror.frontier.v3.model.combat.CombatEngagement.Key>empty();
            return new OwnedCombatState(owner, revision, lastAttempt, tick, mechanics, pending, closed, coordination);
        });
    }
    private static MeleeEquipmentUse.Prepared prepared(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof MeleeEquipmentUse.Prepared request) return request;
        throw new IOException("combat event lacks its exact melee use intention");
    }
    private static MeleeEquipmentUse.Closed closed(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof MeleeEquipmentUse.Closed result) return result;
        throw new IOException("combat event lacks its exact resolved native closure");
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported local combat format; create a new world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("local combat retention bound");
            return bytes.toByteArray();
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("local combat retention bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing local combat data"); return value;
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }
}
