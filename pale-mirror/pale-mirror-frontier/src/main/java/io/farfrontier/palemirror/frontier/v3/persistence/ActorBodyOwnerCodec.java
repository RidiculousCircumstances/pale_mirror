package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerEvent;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.io.*;
import java.util.Map;

/** Bounded owner envelopes reuse the existing body, pose, profile and recovery formats. */
public final class ActorBodyOwnerCodec {
    private static final int FORMAT = 1, MAX_BYTES = 32 * 1024;
    private static final io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs PAYLOADS = ActorBodyPayloadCodecs.create();
    private ActorBodyOwnerCodec() { }
    public static byte[] event(ActorBodyOwnerEvent event) {
        return write(out -> {
            out.writeByte(FORMAT); owner(out, event.owner());
            out.writeLong(event.operation().getMostSignificantBits()); out.writeLong(event.operation().getLeastSignificantBits());
            out.writeLong(event.predecessorSequence());
            if (event.change() instanceof ActorBodyOwnerEvent.Prepared prepared) {
                out.writeByte(1); FrontierWorldStateCodec.writeString(out, prepared.body().actorId().value()); out.writeLong(prepared.body().physicalEpoch());
            } else {
                var observation = ((ActorBodyOwnerEvent.Observed) event.change()).observation();
                out.writeByte(2); FrontierWorldStateCodec.writeString(out, observation.type());
                var bytes = PAYLOADS.encode(observation); out.writeInt(bytes.length); out.write(bytes);
            }
        });
    }
    public static ActorBodyOwnerEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = owner(in);
            var operation = new java.util.UUID(in.readLong(), in.readLong()); long predecessor = in.readLong();
            return switch (in.readUnsignedByte()) {
                case 1 -> new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(
                        new SubjectId(FrontierWorldStateCodec.readString(in)), in.readLong())));
                case 2 -> {
                    var type = FrontierWorldStateCodec.readString(in); int length = in.readInt();
                    if (length < 0 || length > MAX_BYTES || length > in.available()) throw new IOException("invalid body event size");
                    yield new ActorBodyOwnerEvent(owner, operation, predecessor, new ActorBodyOwnerEvent.Observed(PAYLOADS.decode(type, in.readNBytes(length))));
                }
                default -> throw new IOException("unknown body owner event");
            };
        });
    }
    public static byte[] snapshot(ActorBodyOwnerState state) {
        return write(out -> {
            var body = state.body();
            out.writeByte(FORMAT); owner(out, body.owner());
            FrontierWorldStateCodec.writeActors(out, Map.of(body.owner().subject(), body.location()));
            FencedRecoveryStateCodec.write(out, body.recovery());
            out.writeBoolean(state.lastAccepted().isPresent());
            if (state.lastAccepted().isPresent()) {
                var receipt = event(state.lastAccepted().orElseThrow()); out.writeInt(receipt.length); out.write(receipt);
            }
        });
    }
    public static ActorBodyOwnerState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            format(in); var owner = owner(in); var locations = FrontierWorldStateCodec.readActors(in);
            if (locations.size() != 1 || !locations.containsKey(owner.subject())) throw new IOException("body snapshot names another actor");
            var body = new ActorBodyState(owner, locations.get(owner.subject()), FencedRecoveryStateCodec.read(in));
            java.util.Optional<ActorBodyOwnerEvent> receipt = java.util.Optional.empty();
            if (in.readBoolean()) {
                int size = in.readInt();
                if (size < 0 || size > MAX_BYTES || size > in.available()) throw new IOException("invalid body receipt size");
                receipt = java.util.Optional.of(event(in.readNBytes(size)));
            }
            return new ActorBodyOwnerState(body, receipt);
        });
    }
    private static void owner(DataOutputStream out, CanonicalOwnerId owner) throws IOException {
        FrontierWorldStateCodec.writeString(out, owner.world().value()); out.writeByte(owner.kind().wireTag());
        FrontierWorldStateCodec.writeString(out, owner.subject().value());
    }
    private static CanonicalOwnerId owner(DataInputStream in) throws IOException {
        return new CanonicalOwnerId(new WorldId(FrontierWorldStateCodec.readString(in)), CanonicalOwnerId.Kind.require(in.readUnsignedByte()),
                new SubjectId(FrontierWorldStateCodec.readString(in)));
    }
    private static void format(DataInputStream in) throws IOException {
        if (in.readUnsignedByte() != FORMAT) throw new IOException("unsupported body owner format; create a fresh world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("body owner size bound"); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("body owner size bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            T result = reader.read(in); if (in.available() != 0) throw new IOException("trailing body owner data"); return result;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
