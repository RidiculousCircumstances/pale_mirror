package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Offline adapter for retained snapshot/tail evidence. Never opens a world or database. */
public final class LabourLegacyImport {
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private LabourLegacyImport() { }
    private record Row(String owner, long sequence, String at, byte[] bytes) { }
    private interface Reader { void accept(Row row) throws IOException; }
    private static void rows(Path file, String incarnation, Reader reader) throws IOException {
        Path actual = Files.exists(file) ? file : Path.of(file + ".gz");
        if (!Files.exists(actual)) throw new IOException("missing retained source: " + file.getFileName());
        InputStream stream = Files.newInputStream(actual);
        if (actual.toString().endsWith(".gz")) stream = new GZIPInputStream(stream);
        try (var lines = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.length() > 16 * 1024 * 1024) throw new IOException("retained row exceeds import limit");
                if (line.isBlank()) continue;
                String[] columns = line.split("\t", 4);
                if (columns.length != 4 || !columns[0].contains("-" + incarnation + "|"))
                    throw new IOException("retained source has another world incarnation");
                reader.accept(new Row(columns[0], Long.parseLong(columns[1]), columns[2], HexFormat.of().parseHex(columns[3])));
            }
        }
    }
    private static void emit(BufferedWriter out, Map<String, ?> event) throws IOException {
        out.write(JSON.toJson(event)); out.newLine();
    }
    private static Map<String, Object> state(ResidentAuthorityState state) {
        var result = new LinkedHashMap<String, Object>();
        result.put("domain", state.current().map(grant -> grant.execution().activityKind().name()).orElse("NO_CURRENT_GRANT"));
        result.put("execution", state.current().map(grant -> grant.execution().activityOwnerId().value()).orElse(""));
        result.put("pending", state.pending().isPresent()); result.put("alive", state.alive());
        return result;
    }
    private static void authority(BufferedWriter out, Row row, ResidentAuthorityState value, boolean baseline, String transition) throws IOException {
        var person = value.profile().orElseThrow();
        emit(out, Map.of("kind", "authority", "id", row.owner() + ":" + row.sequence(), "resident", person.id().value(),
                "settlement", person.settlementId().value(), "state", state(value), "at", baseline ? "BASELINE" : row.at(),
                "baseline", baseline, "transition", transition, "sequence", row.sequence()));
    }
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 4) throw new IllegalArgumentException("baseline-directory delta-directory incarnation output-jsonl");
        Path baseline = Path.of(arguments[0]), delta = Path.of(arguments[1]), output = Path.of(arguments[3]);
        String incarnation = arguments[2];
        var states = new HashMap<String, ResidentAuthorityState>(); var sequences = new HashMap<String, Long>();
        rows(baseline.resolve("resident-authority-snapshots.tsv"), incarnation, row -> {
            states.put(row.owner(), ResidentAuthorityCodec.snapshot(row.bytes())); sequences.put(row.owner(), row.sequence());
        });
        rows(baseline.resolve("resident-authority-events.tsv"), incarnation, row -> {
            long previous = sequences.getOrDefault(row.owner(), -1L);
            if (row.sequence() <= previous) return;
            if (row.sequence() != previous + 1) throw new IOException("authority baseline sequence gap");
            states.put(row.owner(), ResidentAuthorityCodec.event(row.bytes()).apply(states.get(row.owner())));
            sequences.put(row.owner(), row.sequence());
        });
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (var out = Files.newBufferedWriter(output)) {
            for (var entry : new TreeMap<>(states).entrySet()) {
                var value = entry.getValue(); var person = value.profile().orElseThrow();
                emit(out, Map.of("kind", "member", "resident", person.id().value(), "settlement", person.settlementId().value(),
                        "world", value.owner().world().value()));
                authority(out, new Row(entry.getKey(), sequences.get(entry.getKey()), "", new byte[0]), value, true, "BASELINE");
            }
            rows(delta.resolve("resident-authority-delta.tsv"), incarnation, row -> {
                long previous = sequences.getOrDefault(row.owner(), -1L);
                if (row.sequence() <= previous) return;
                if (row.sequence() != previous + 1) throw new IOException("authority delta sequence gap");
                var event = ResidentAuthorityCodec.event(row.bytes());
                var next = event.apply(states.get(row.owner())); states.put(row.owner(), next); sequences.put(row.owner(), row.sequence());
                String transition = "PUBLICATION";
                if (event instanceof ResidentAuthorityEvent.Completed completed) {
                    if (completed.change() instanceof ResidentAuthorityChange.Acquire acquire)
                        transition = acquire.predecessor().isPresent() ? "INTERRUPT" : "START";
                    else if (completed.change() instanceof ResidentAuthorityChange.Release) transition = "COMPLETE";
                }
                authority(out, row, next, false, transition);
            });
            var field = new HashMap<String, Map<String, Object>>();
            rows(delta.resolve("cultivation-delta.tsv"), incarnation, row -> {
                var event = CultivationOwnerCodec.event(row.bytes());
                if (!(event instanceof CultivationOwnerState.CellApplied applied)) return;
                var job = applied.expected(); var work = job.work().orElseThrow();
                var facts = new LinkedHashMap<String, Object>();
                facts.put("id", row.owner() + ":" + row.sequence()); facts.put("tick", applied.tick());
                facts.put("kind", "operation"); facts.put("resident", job.actor().value());
                facts.put("settlement", job.admission().operation().producer().subject().value());
                facts.put("execution", job.admission().activity().owner().value());
                facts.put("outcome", work.outcome().name()); facts.put("result_key", work.intent().toString());
                facts.put("confirmed", true); facts.put("required_milliwork", work.progress().requiredMilliWork());
                work.sourceUse().ifPresent(use -> facts.put("request_key", use.id().value()));
                emit(out, facts); field.put(work.intent().toString(), facts);
            });
            rows(delta.resolve("fungible-stock-delta.tsv"), incarnation, row -> {
                var event = ResourceStockCodec.event(row.bytes());
                if (!(event instanceof ResourceExtractionAccrued accrued)) return;
                String intent = accrued.effect().intent().toString(); var matched = field.get(intent);
                var facts = new LinkedHashMap<String, Object>();
                facts.put("id", row.owner() + ":" + row.sequence()); facts.put("at", row.at());
                facts.put("kind", "result"); facts.put("result_key", intent); facts.put("confirmed", true);
                facts.put("settlement", accrued.target().subject().value());
                facts.put("resident", accrued.effect().activity().execution().actorId().value());
                facts.put("execution", accrued.effect().activity().execution().activityOwnerId().value());
                facts.put("time_basis", matched == null ? "STOCK_PUBLICATION_INTERPOLATED" : "FIELD_EFFECT_TICK");
                facts.put("effect_correlated", matched != null);
                facts.put("item", accrued.output().itemKind()); facts.put("quantity", accrued.output().quantity());
                facts.put("lot", accrued.part().id().value()); facts.put("outcome", matched == null ? "EXTRACTION" : matched.get("outcome"));
                if (matched != null) facts.put("tick", matched.get("tick"));
                accrued.sourceUse().ifPresent(use -> facts.put("request_key", use.id().value()));
                emit(out, facts);
            });
        }
    }
}
