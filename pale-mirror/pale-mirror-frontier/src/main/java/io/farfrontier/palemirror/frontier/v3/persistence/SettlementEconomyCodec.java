package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current fresh-world format; no recovery of incomplete owner declarations. */
public final class SettlementEconomyCodec {
    private static final int FORMAT = 4, MAX_BYTES = 1024 * 1024;
    private SettlementEconomyCodec() { }
    public static byte[] event(SettlementEconomyEvent event) {
        return write(out -> {
            out.writeByte(FORMAT);
            if (event instanceof SettlementEconomyEvent.Reviewed review) {
                out.writeByte(1); out.writeLong(review.expectedRevision()); ResidentWorkPermissionsCodec.write(out, review.permissions()); out.writeInt(review.guardTarget());
                out.writeBoolean(review.offer().isPresent()); if (review.offer().isPresent()) GuardRecruitmentCodec.offer(out, review.offer().orElseThrow());
            } else if (event instanceof SettlementEconomyEvent.Completed done) {
                out.writeByte(2); GuardRecruitmentCodec.offer(out, done.offer()); out.writeBoolean(done.appointed());
            } else if (event instanceof SettlementEconomyEvent.Staffed staffing) {
                out.writeByte(3); ResidentWorkPermissionsCodec.write(out, staffing.previous()); out.writeInt(staffing.previousGuardTarget()); out.writeLong(staffing.expectedOfferSequence());
                ResidentWorkPermissionsCodec.write(out, staffing.permissions()); out.writeInt(staffing.guardTarget());
            } else throw new IllegalArgumentException("unknown economic event");
        });
    }
    public static SettlementEconomyEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in); return switch (in.readUnsignedByte()) {
                case 1 -> new SettlementEconomyEvent.Reviewed(in.readLong(), ResidentWorkPermissionsCodec.read(in), in.readInt(),
                        in.readBoolean() ? Optional.of(GuardRecruitmentCodec.offer(in)) : Optional.empty());
                case 2 -> new SettlementEconomyEvent.Completed(GuardRecruitmentCodec.offer(in), in.readBoolean());
                case 3 -> new SettlementEconomyEvent.Staffed(ResidentWorkPermissionsCodec.read(in), in.readInt(), in.readLong(), ResidentWorkPermissionsCodec.read(in), in.readInt());
                default -> throw new IOException("unknown economic event tag");
            };
        });
    }
    public static byte[] snapshot(SettlementEconomyState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeLong(state.revision());
            ResidentWorkPermissionsCodec.write(out, state.permissions()); out.writeInt(state.guardTarget()); out.writeLong(state.offerSequence());
            out.writeBoolean(state.pending().isPresent()); if (state.pending().isPresent()) GuardRecruitmentCodec.offer(out, state.pending().orElseThrow());
            out.writeBoolean(state.lastSettled().isPresent()); if (state.lastSettled().isPresent()) {
                GuardRecruitmentCodec.offer(out, state.lastSettled().orElseThrow().offer()); out.writeBoolean(state.lastSettled().orElseThrow().appointed());
            }
        });
    }
    public static SettlementEconomyState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); return new SettlementEconomyState(ResidentAuthorityCodec.owner(in), in.readLong(), ResidentWorkPermissionsCodec.read(in), in.readInt(), in.readLong(),
                    in.readBoolean() ? Optional.of(GuardRecruitmentCodec.offer(in)) : Optional.empty(),
                    in.readBoolean() ? Optional.of(new SettlementEconomyState.Settled(GuardRecruitmentCodec.offer(in), in.readBoolean())) : Optional.empty());
        });
    }
    private interface Writer { void write(DataOutputStream out) throws IOException; }
    private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static void format(DataInputStream in) throws IOException { if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported economic format"); }
    private static byte[] write(Writer writer) {
        try { var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("economic record exceeds bound"); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("economic record exceeds bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var value = reader.read(in); if (in.available() != 0) throw new IOException("trailing economic bytes"); return value;
        } catch (IOException failure) { throw new IllegalArgumentException("invalid economic record", failure); }
    }
}
