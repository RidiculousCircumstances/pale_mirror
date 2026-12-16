package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import java.io.*;

/** Shared exact payload framing; codec registration belongs to each composition. */
final class FrontierPayloadIO {
    private FrontierPayloadIO() { }
    @FunctionalInterface public interface Encoder { void write(DataOutputStream output) throws IOException; } @FunctionalInterface interface Decoder { FrontierPayload read(DataInputStream input) throws IOException; }
    public static byte[] encodePayload(Encoder encoder) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) { encoder.write(output); }
            return bytes.toByteArray();
        } catch (IOException error) { throw new IllegalStateException("in-memory production payload encoding failed", error); }
    }
    static FrontierPayload decodePayload(byte[] bytes, Decoder decoder) {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            FrontierPayload payload = decoder.read(input);
            if (input.available() != 0) throw new IllegalArgumentException("trailing production payload bytes");
            return payload;
        } catch (IOException error) { throw new IllegalArgumentException("truncated production payload", error); }
    }
}
