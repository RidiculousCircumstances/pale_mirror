package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWireTags;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Exact equipment events reuse the existing item, activity and endpoint grammars. */
public final class ExactEquipmentCodec {
    private static final int FORMAT = 1, MAX_BYTES = 32 * 1024;
    private ExactEquipmentCodec() { }
    public static byte[] event(ExactEquipmentChange change) {
        return write(out -> { out.writeByte(FORMAT); change(out, change); });
    }
    public static ExactEquipmentChange event(byte[] bytes) { return read(bytes, in -> { format(in); return change(in); }); }
    static void change(DataOutputStream out, ExactEquipmentChange change) throws IOException {
        out.writeByte(change instanceof ExactEquipmentChange.Reserve ? 1 : 2);
        ResidentAuthorityCodec.owner(out, change.target()); ResidentAuthorityCodec.operation(out, change.operation());
        if (change instanceof ExactEquipmentChange.Reserve reserve) {
            out.writeLong(reserve.expectedRevision()); ExactItemStateCodec.write(out, reserve.expectedItem());
            ResidentAuthorityCodec.change(out, reserve.activity()); ShipmentStateCodec.endpoint(out, reserve.source());
        } else ResidentAuthorityCodec.operation(out, ((ExactEquipmentChange.Release) change).reservation());
    }
    static ExactEquipmentChange change(DataInputStream in) throws IOException {
        int tag = in.readUnsignedByte(); var target = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in);
        if (tag == 2) return new ExactEquipmentChange.Release(target, operation, ResidentAuthorityCodec.operation(in));
        if (tag != 1) throw new IOException("unknown equipment event");
        long revision = in.readLong(); var item = ExactItemStateCodec.read(in); var activity = ResidentAuthorityCodec.change(in);
        if (!(activity instanceof ResidentAuthorityChange.Acquire acquire)) throw new IOException("equipment use lacks an explicit activity request");
        return new ExactEquipmentChange.Reserve(target, operation, revision, item, acquire, ShipmentStateCodec.endpoint(in));
    }
    public static byte[] snapshot(ExactEquipmentState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); ExactItemStateCodec.write(out, state.item()); out.writeLong(state.revision());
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
            return new ExactEquipmentState(owner, item, revision, permissions, sequences, claim, receipt);
        });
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
