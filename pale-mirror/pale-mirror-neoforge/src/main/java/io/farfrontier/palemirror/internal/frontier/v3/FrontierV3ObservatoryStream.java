package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjection.row;

/** One bounded diagnostic channel. Its sole writer retains an encoded batch
 * until atomic publication succeeds; retries preserve the collector's IDs. */
final class FrontierV3ObservatoryStream {
    static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    private static final Gson JSON = new Gson();
    private final Path directory;
    private final UUID session;
    private final AtomicLong sequence;
    private final ArrayBlockingQueue<Map<String, Object>> queue;
    private final AtomicLong dropped = new AtomicLong();
    @FunctionalInterface interface Publisher { void write(Path target, byte[] bytes) throws IOException; }
    private final Publisher publisher;
    private final byte[] prefix;
    private final int maximumBytes;
    private Map<String, Object> deferred;
    private byte[] pending;
    private Path target;
    FrontierV3ObservatoryStream(Path directory, UUID world, String name, UUID session, AtomicLong sequence, int capacity) {
        this(directory, world, name, session, sequence, capacity, MAX_FILE_BYTES);
    }
    FrontierV3ObservatoryStream(Path directory, UUID world, String name, UUID session, AtomicLong sequence, int capacity, int maximumBytes) {
        this(directory, world, name, session, sequence, capacity, maximumBytes, FrontierV3ObservatoryStream::publish);
    }
    FrontierV3ObservatoryStream(Path directory, UUID world, String name, UUID session, AtomicLong sequence, int capacity, int maximumBytes, Publisher publisher) {
        this.publisher = Objects.requireNonNull(publisher);
        this.directory = directory; this.session = session; this.sequence = sequence;
        queue = new ArrayBlockingQueue<>(capacity); this.maximumBytes = maximumBytes;
        String header = JSON.toJson(row("schema", 1, "world", world.toString(), "name", name, "session", session.toString()));
        prefix = (header.substring(0, header.length() - 1) + ",\"records\":[").getBytes(StandardCharsets.UTF_8);
        if (maximumBytes <= prefix.length + 2) throw new IllegalArgumentException("diagnostic file cannot hold a record");
    }
    boolean offer(Map<String, Object> record) { return queue.offer(Collections.unmodifiableMap(new LinkedHashMap<>(record))); }
    void event(Map<String, Object> record) { if (!offer(record)) dropped.incrementAndGet(); }
    void invalid() { dropped.incrementAndGet(); }
    /** A failed write leaves pending intact; disk backpressure never drains a
     * record that this channel cannot retain. The publisher is never blocked. */
    void drain(long tick) throws IOException {
        while (true) {
            if (!available()) return;
            if (pending == null) {
                long id = sequence.updateAndGet(before -> Math.max(before + 1, System.currentTimeMillis()));
                long missing = dropped.getAndSet(0);
                var bytes = new ByteArrayOutputStream(); bytes.writeBytes(prefix);
                int count = 0;
                if (missing > 0) {
                    bytes.writeBytes(JSON.toJson(row("id", "gap:" + session + ":" + id, "kind", "gap", "tick", tick,
                            "revision", id, "reason", "observer_overrun", "dropped", missing)).getBytes(StandardCharsets.UTF_8));
                    count++;
                }
                for (int read = 0; read <= queue.size() + queue.remainingCapacity(); read++) {
                    var record = deferred == null ? queue.poll() : deferred; deferred = null;
                    if (record == null) break;
                    var encoded = JSON.toJson(record).getBytes(StandardCharsets.UTF_8);
                    if (prefix.length + encoded.length + 2 > maximumBytes) { dropped.incrementAndGet(); continue; }
                    if (bytes.size() + encoded.length + (count > 0 ? 1 : 0) + 2 > maximumBytes) { deferred = record; break; }
                    if (count++ > 0) bytes.write(','); bytes.writeBytes(encoded);
                }
                if (count == 0) return;
                bytes.writeBytes(new byte[]{']', '}'}); pending = bytes.toByteArray();
                target = directory.resolve("batch-" + session + "-" + id + ".json");
            }
            synchronized (sequence) {
                // Both channels share this spool budget. Encoding stays outside
                // the short publication section, and neither may overfill it.
                if (!available()) return;
                publisher.write(target, pending);
            }
            pending = null; target = null;
            if (deferred == null && queue.isEmpty() && dropped.get() == 0) return;
        }
    }
    static void publish(Path target, byte[] bytes) throws IOException {
        var temporary = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(temporary, bytes); Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
    private boolean available() throws IOException {
        Files.createDirectories(directory);
        try (var paths = Files.list(directory)) {
            long bytes = 0; int count = 0;
            for (var path : paths.filter(p -> p.getFileName().toString().endsWith(".json")).limit(129).toList()) {
                try { bytes += Files.size(path); count++; } catch (NoSuchFileException collected) { /* Already committed by the collector. */ }
            }
            return count < 128 && bytes < 56L * 1024 * 1024;
        }
    }
}
