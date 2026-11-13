package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Uses the existing cooperative-plan and exact mechanical-request wire values. */
public final class OwnedEncounterCodec {
    private static final int FORMAT = 1, MAX_BYTES = 1024 * 1024;
    private OwnedEncounterCodec() { }
    public static byte[] event(OwnedEncounterEvent event) {
        return write(out -> {
            out.writeByte(FORMAT);
            switch (event) {
                case OwnedEncounterEvent.Planned value -> { out.writeByte(1); plans(out, value.plans()); out.writeLong(value.tick()); }
                case OwnedEncounterEvent.Granted value -> {
                    out.writeByte(2); ExactEquipmentCodec.change(out, value.request()); key(out, value.key()); out.writeLong(value.tick());
                }
                case OwnedEncounterEvent.Settled value -> { out.writeByte(3); ResidentAuthorityCodec.operation(out, value.operation()); out.writeLong(value.tick()); }
            }
        });
    }
    public static OwnedEncounterEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in);
            return switch (in.readUnsignedByte()) {
                case 1 -> new OwnedEncounterEvent.Planned(plans(in), in.readLong());
                case 2 -> new OwnedEncounterEvent.Granted(request(in), key(in), in.readLong());
                case 3 -> new OwnedEncounterEvent.Settled(ResidentAuthorityCodec.operation(in), in.readLong());
                default -> throw new IOException("unknown encounter event");
            };
        });
    }
    public static byte[] snapshot(OwnedEncounterState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision()); out.writeLong(state.atTick()); plans(out, state.plans());
            out.writeInt(state.committed().size());
            for (var request : state.committed().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) ExactEquipmentCodec.change(out, request.getValue());
        });
    }
    public static OwnedEncounterState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = ResidentAuthorityCodec.owner(in); long revision = in.readLong(), tick = in.readLong(); var plans = plans(in);
            int count = UnitGroupStateCodec.count(in, CombatEngagement.MAX_PARTICIPANTS); var requests = new LinkedHashMap<SubjectId, MeleeEquipmentUse.Prepared>();
            for (int i = 0; i < count; i++) {
                var request = request(in);
                if (requests.putIfAbsent(request.strike().owner(), request) != null) throw new IOException("duplicate encounter commitment");
            }
            return new OwnedEncounterState(owner, revision, tick, plans, requests);
        });
    }
    static void key(DataOutputStream out, CombatEngagement.Key value) throws IOException {
        CombatWire.id(out, value.party().value()); CombatWire.target(out, value.target());
    }
    static CombatEngagement.Key key(DataInputStream in) throws IOException {
        return new CombatEngagement.Key(new CombatPartyId(CombatWire.id(in)), CombatWire.target(in));
    }
    private static void plans(DataOutputStream out, Map<CombatEngagement.Key, CombatEngagement> values) throws IOException {
        out.writeInt(values.size());
        for (var value : values.values().stream().sorted(CombatEngagementCodec.order()).toList()) CombatEngagementCodec.write(out, value);
    }
    private static Map<CombatEngagement.Key, CombatEngagement> plans(DataInputStream in) throws IOException {
        int count = UnitGroupStateCodec.count(in, 16); var values = new LinkedHashMap<CombatEngagement.Key, CombatEngagement>();
        for (int i = 0; i < count; i++) {
            var value = CombatEngagementCodec.read(in);
            if (values.putIfAbsent(value.key(), value) != null) throw new IOException("duplicate encounter plan");
        }
        return Map.copyOf(values);
    }
    private static MeleeEquipmentUse.Prepared request(DataInputStream in) throws IOException {
        if (ExactEquipmentCodec.change(in) instanceof MeleeEquipmentUse.Prepared request) return request;
        throw new IOException("encounter commitment lacks its exact mechanical request");
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported encounter format; create a new world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IOException("encounter retention bound"); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("encounter retention bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing encounter data"); return value;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
