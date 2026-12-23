package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Large worlds retain the host counters and expose per-area detail separately. */
final class FrontierV3PerformanceDiagnostic {
    private static final List<String> READY_AREAS = List.of("ordinaryByHome", "completionByHome", "currentByHome",
            "residentContinuationsByHome", "ordinaryDeadlinesByHome", "currentDeadlinesByHome", "auditByHome",
            "serviceDeficitByHome", "routedOrdinaryDeadlinesByHome", "ordinaryDeadlineServiceByHome");
    private static final List<String> INPUT_AREAS = List.of("marketByHome", "captureByHome");
    private FrontierV3PerformanceDiagnostic() { }

    static boolean fits(String encoded, int maximumBytes) { return encoded.getBytes(StandardCharsets.UTF_8).length <= maximumBytes; }

    static String bounded(JsonObject value, int maximumBytes) {
        String encoded = value.toString();
        if (fits(encoded, maximumBytes)) return encoded;
        var omitted = new JsonArray();
        value.add("omittedDetails", omitted);
        value.addProperty("areaDetailView", "economic_area");
        var inputs = value.getAsJsonObject("economicInputs");
        if (inputs != null) for (String field : INPUT_AREAS) remove(inputs, field, "economicInputs.", omitted);
        var ready = value.getAsJsonObject("economicReady");
        if (ready != null) for (String field : READY_AREAS) remove(ready, field, "economicReady.", omitted);
        encoded = value.toString();
        if (fits(encoded, maximumBytes)) return encoded;
        var metrics = value.getAsJsonObject("metrics");
        if (metrics != null && metrics.has("stages")) {
            var retained = new JsonArray();
            for (var entry : metrics.getAsJsonArray("stages")) {
                var row = entry.getAsJsonObject();
                if (row.get("owner").getAsString().equals("world") || !row.get("kind").getAsString().startsWith("economy-exclusive/")) retained.add(entry);
            }
            metrics.add("stages", retained);
            omitted.add("metrics.stages.economy-exclusive");
        }
        encoded = value.toString();
        if (fits(encoded, maximumBytes)) return encoded;
        if (metrics != null && metrics.has("stages")) {
            var retained = new JsonArray();
            for (var entry : metrics.getAsJsonArray("stages")) {
                var row = entry.getAsJsonObject();
                String stage = row.get("stage").getAsString();
                if (row.get("owner").getAsString().equals("world") || stage.equals("HOST_TICK") || stage.equals("HOST_TURN")) retained.add(entry);
            }
            metrics.add("stages", retained); omitted.add("metrics.stages.non-host-owners");
            remove(metrics, "queues", "metrics.", omitted);
        }
        encoded = value.toString();
        if (fits(encoded, maximumBytes)) return encoded;
        remove(value, "planning", "", omitted); // Existing dedicated planning diagnostic.
        return value.toString();
    }

    private static void remove(JsonObject parent, String field, String prefix, JsonArray omitted) {
        if (parent.remove(field) != null) omitted.add(prefix+field);
    }

    static JsonObject area(JsonObject source, String home, boolean readiness) {
        var result = new JsonObject();
        for (String field : readiness ? READY_AREAS : INPUT_AREAS) {
            JsonElement rows = source.get(field);
            if (rows != null && rows.isJsonObject() && rows.getAsJsonObject().has(home))
                result.add(field, rows.getAsJsonObject().get(home));
        }
        return result;
    }
}
