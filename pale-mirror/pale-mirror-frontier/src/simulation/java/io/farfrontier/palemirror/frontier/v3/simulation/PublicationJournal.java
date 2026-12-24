package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Hash every dispatch in the same order regardless of the selected export.
 * A prefix check snapshots the digest without consuming it. */
final class PublicationJournal implements AutoCloseable {
    private static final int TAIL = 128;
    private final MessageDigest digest;
    private final ArrayDeque<byte[]> tail = new ArrayDeque<>();
    private final OutputStream file;
    private final boolean compact;
    private long count;
    private long nanos;

    PublicationJournal(Path destination, boolean compact) throws IOException {
        this.compact = compact;
        try {
            digest = MessageDigest.getInstance("SHA-256");
            digest.clone();
        } catch (NoSuchAlgorithmException | CloneNotSupportedException unsupported) {
            throw new UnsupportedOperationException("SHA-256 prefix snapshots unavailable", unsupported);
        }
        file = new BufferedOutputStream(Files.newOutputStream(destination, StandardOpenOption.WRITE));
    }

    void append(TurnQueue.Wake dispatch, Object payload) {
        long start = System.nanoTime();
        var ordered = payload instanceof Map<?, ?> values ? new TreeMap<>(values) : payload;
        var row = ScenarioRun.JSON.toJsonTree(ordered).getAsJsonObject();
        if (row.has("dispatch")) throw new IllegalStateException("ambiguous publication metadata");
        row.add("dispatch", ScenarioRun.JSON.toJsonTree(dispatch));
        byte[] bytes = (ScenarioRun.JSON.toJson(row) + "\n").getBytes(StandardCharsets.UTF_8);
        digest.update(bytes);
        count++;
        if (compact) {
            if (tail.size() == TAIL) tail.removeFirst();
            tail.addLast(bytes);
        } else {
            try { file.write(bytes); }
            catch (IOException failed) { throw new UncheckedIOException(failed); }
        }
        nanos += System.nanoTime() - start;
    }

    long nanos() { return nanos; }
    long count() { return count; }
    long retained() { return compact ? tail.size() : count; }

    String hash() {
        try { return HexFormat.of().formatHex(((MessageDigest) digest.clone()).digest()); }
        catch (CloneNotSupportedException unavailable) { throw new IllegalStateException(unavailable); }
    }

    @Override public void close() throws IOException {
        try (file) {
            for (var row : tail) file.write(row);
        }
    }
}
