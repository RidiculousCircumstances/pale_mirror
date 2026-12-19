package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import jdk.jfr.consumer.*;

/** Streaming evidence export for bounded captures; no histories, timelines or causal graph in server heap. */
public final class LabourTraceExport {
    private static final Gson JSON = new Gson();
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int MAX_EVENTS = 100_000;
    private LabourTraceExport() { }

    public static JsonObject write(Path input) throws IOException {
        if (Files.size(input) > 256L * 1024 * 1024) throw new IOException("activity recording exceeds256MiB");
        Path stream = Path.of(input + ".events.jsonl");
        Path partial = Path.of(stream + ".partial");
        var sequences = new HashSet<Long>();
        String identity = null;
        long bytes = 0, events = 0, loss = 0, errors = 0, evictions = 0;
        long first = Long.MAX_VALUE, last = Long.MIN_VALUE;
        boolean start = false, end = false, truncated = false, eventLimit = false;
        try (var recording = new RecordingFile(input); var output = Files.newOutputStream(partial)) {
            while (recording.hasMoreEvents()) {
                var event = recording.readEvent();
                if (event.getEventType().getName().equals("jdk.DataLoss")) { loss++; continue; }
                if (!event.getEventType().getName().equals("pale_mirror.ResidentActivity")) continue;
                if (event.getInt("schema") != 1) throw new IOException("unsupported trace schema");
                String actual = event.getString("capture") + '/' + event.getString("incarnation") + '/' + event.getString("world");
                if (identity == null) identity = actual;
                else if (!identity.equals(actual)) throw new IOException("mixed capture identities");
                if (events >= MAX_EVENTS) { truncated = true; break; }
                long sequence = event.getLong("sequence");
                if (!sequences.add(sequence)) throw new IOException("duplicate trace sequence");
                first = Math.min(first, sequence); last = Math.max(last, sequence);
                var row = new JsonObject();
                row.addProperty("at", event.getStartTime().toString());
                for (String field : List.of("capture", "world", "incarnation", "settlement", "actor", "execution",
                        "activity", "component", "kind", "phase", "reason", "reference", "mode"))
                    row.addProperty(field, event.getString(field));
                for (String field : List.of("sequence", "tick", "revision", "generation")) row.addProperty(field, event.getLong(field));
                var facts = JsonParser.parseString(event.getString("facts")).getAsJsonObject();
                row.add("facts", facts);
                byte[] line = (JSON.toJson(row) + '\n').getBytes(StandardCharsets.UTF_8);
                if (bytes + line.length > MAX_BYTES || line.length > 65_536) { truncated = true; break; }
                output.write(line); bytes += line.length; events++;
                if (event.getString("component").equals("capture")) {
                    String phase = event.getString("phase");
                    start |= phase.equals("START"); end |= phase.equals("END");
                    if (phase.equals("END")) {
                        errors += facts.get("errors").getAsLong(); evictions += facts.get("evictedKeys").getAsLong();
                        eventLimit |= facts.has("limitReached") && facts.get("limitReached").getAsBoolean();
                    }
                    if (phase.equals("SAMPLE_FAILED")) errors++;
                }
            }
        }
        if (events == 0) throw new IOException("no activity events");
        long missing = last - first + 1 - events;
        var summary = new JsonObject();
        summary.addProperty("schema", 1); summary.addProperty("streamingEvidenceOnly", true);
        summary.addProperty("events", events); summary.addProperty("bytes", bytes);
        summary.addProperty("containsStart", start); summary.addProperty("containsEnd", end);
        summary.addProperty("eventsTruncated", truncated); summary.addProperty("limitReached", eventLimit);
        summary.addProperty("missingSequencesInsideWindow", missing); summary.addProperty("jfrDataLossEvents", loss);
        summary.addProperty("producerErrors", errors); summary.addProperty("dedupCacheEvictions", evictions);
        summary.addProperty("completeCapture", start && end && !truncated && !eventLimit && missing == 0 && loss == 0 && errors == 0 && evictions == 0);
        Files.move(partial, stream, StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(Path.of(input + ".summary.json"), JSON.toJson(summary) + '\n');
        return summary;
    }
}
