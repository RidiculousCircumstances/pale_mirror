package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningEvidence;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Offline, version-local replay of the actual bounded algorithms. Never opens a world or database. */
public final class ProductionChoiceReplay {
    private ProductionChoiceReplay() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("usage: ProductionChoiceReplay PACKET_DIRECTORY");
        var report = replay(Path.of(args[0]));
        System.out.println(ProductionChoiceJson.JSON.toJson(report));
        if (!Boolean.TRUE.equals(report.get("matched"))) throw new IllegalStateException("choice replay mismatch");
    }

    public static Map<String, Object> replay(Path directory) throws Exception {
        var manifest = read(directory.resolve("manifest.json"));
        if (manifest.get("schema").getAsInt() != 1 || !manifest.get("complete").getAsBoolean())
            throw new IOException("incomplete/unsupported packet; not a reproducible complete choice");
        var files = manifest.getAsJsonArray("files");
        if (files.size() > 256) throw new IOException("too many evidence files");
        long total = 0;
        var inputs = new HashMap<Long, ProductionChoiceJson.Input>();
        var results = new ArrayList<JsonObject>();
        var witnessFiles = new HashSet<String>();
        String selectedQuery = manifest.get("selectedMaterialQuery").getAsString();
        if (selectedQuery.isBlank()) throw new IOException("missing chosen material query");
        var names = new HashSet<String>();
        for (var element : files) {
            var row = element.getAsJsonObject();
            String name = row.get("file").getAsString();
            if (!name.matches("[a-z0-9-]+\\.json") || !names.add(name)) throw new IOException("invalid/duplicate evidence filename");
            var path = directory.resolve(name);
            long size = Files.size(path);
            total = Math.addExact(total, size);
            if (size != row.get("bytes").getAsLong() || total > 64L * 1024 * 1024 || Files.isSymbolicLink(path))
                throw new IOException("evidence size/type mismatch");
            try (var stream = Files.newInputStream(path)) {
                var digest = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[8192]; int count;
                while ((count = stream.read(buffer)) >= 0) digest.update(buffer, 0, count);
                if (!HexFormat.of().formatHex(digest.digest()).equals(row.get("sha256").getAsString()))
                    throw new IOException("evidence checksum mismatch");
            }
            String phase = row.get("phase").getAsString();
            if (phase.equals("INPUT") || phase.equals("TRIAL_INPUT")) {
                if (inputs.put(row.get("id").getAsLong(), ProductionChoiceJson.read(path)) != null)
                    throw new IOException("duplicate query input");
            } else if (phase.equals("CHECKPOINT") || phase.equals("RESULT") || phase.startsWith("TRIAL_")) {
                var recorded = read(path); results.add(recorded);
                if (Set.of("CHECKPOINT", "RESULT").contains(phase)) {
                    Object typed = ProductionChoiceJson.JSON.fromJson(recorded.get("result"),
                            ProductionPlanningEvidence.resultType(row.get("kind").getAsString()));
                    if (ProductionPlanningEvidence.selectedWitnessQueries(typed).contains(selectedQuery)) witnessFiles.add(name);
                }
            }
        }
        var declaredWitnesses = new HashSet<String>();
        manifest.getAsJsonArray("witnessRecords").forEach(value -> declaredWitnesses.add(value.getAsString()));
        if (witnessFiles.isEmpty() || !witnessFiles.equals(declaredWitnesses)) throw new IOException("chosen witness is missing/unbound");
        if (total != manifest.get("bytes").getAsLong()) throw new IOException("packet byte accounting mismatch");
        var comparisons = new ArrayList<Map<String, Object>>();
        for (var recorded : results) {
            long id = recorded.get("id").getAsLong();
            var input = inputs.get(id);
            if (input == null) throw new IOException("result without input");
            int steps = recorded.get("step").getAsInt();
            Object actual = null;
            String failure = "";
            boolean complete = false;
            try {
                var repeated = ProductionPlanningEvidence.replay(input.query(), input.workLimit(), recorded.get("phase").getAsString().startsWith("TRIAL_") ? 4096 : Math.max(1, steps));
                actual = repeated.result(); complete = repeated.complete();
            } catch (ProductionPlanningIncomplete incomplete) {
                failure = incomplete.reason() + ":" + incomplete.getMessage(); complete = true;
            }
            var retained = new HashSet<String>();
            collectStrings(ProductionChoiceJson.JSON.toJsonTree(input.query()), retained);
            Object expected = ProductionChoiceJson.JSON.fromJson(recorded.get("result"), ProductionPlanningEvidence.resultType(input.kind()));
            boolean matched = ProductionChoiceJson.semantic(expected, retained)
                    .equals(ProductionChoiceJson.semantic(actual, retained))
                    && recorded.get("failure").getAsString().equals(failure)
                    && recorded.get("complete").getAsBoolean() == complete;
            comparisons.add(Map.of("id", id, "step", steps, "phase", recorded.get("phase").getAsString(), "matched", matched));
        }
        boolean matched = !comparisons.isEmpty() && comparisons.stream().allMatch(row -> Boolean.TRUE.equals(row.get("matched")));
        return Map.of("calculation", manifest.get("calculation").getAsString(), "matched", matched,
                "comparisons", comparisons, "queryInputs", inputs.size(), "bytes", total,
                "boundary", "exact recorded advance count; fresh output invocation UUIDs normalized only");
    }

    private static JsonObject read(Path path) throws IOException {
        if (Files.size(path) > ProductionChoiceJson.MAX_BYTES || Files.isSymbolicLink(path)) throw new IOException("invalid evidence file");
        try (var reader = Files.newBufferedReader(path)) { return JsonParser.parseReader(reader).getAsJsonObject(); }
    }

    private static void collectStrings(JsonElement value, Set<String> target) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) target.add(value.getAsString());
        else if (value.isJsonArray()) value.getAsJsonArray().forEach(child -> collectStrings(child, target));
        else if (value.isJsonObject()) value.getAsJsonObject().entrySet().forEach(entry -> collectStrings(entry.getValue(), target));
    }
}
