package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.*;
import java.util.*;

/** Bounded offline projection of declared identities and applied lot maps.
 * No recipe inference, virtual inventory, scheduling or gameplay callbacks. */
final class ActivityCausalGraph {
    private static final int MAX_NODES = 30_000, MAX_EDGES = 100_000;
    private final Map<String, JsonObject> nodes = new TreeMap<>();
    private final Set<Edge> edges = new LinkedHashSet<>();
    private final Set<String> declared = new HashSet<>(), producedLots = new HashSet<>(), consumedLots = new HashSet<>(), applied = new HashSet<>();
    private final Set<String> seenEffects = new HashSet<>();
    private final Set<String> requiredResults = new HashSet<>();
    private record LotOrigin(long stockRevision, long preexistingQuantity) { }
    private final Map<String, LotOrigin> firstYields = new HashMap<>();
    private final Map<String, String> scope = new TreeMap<>();
    private boolean truncated;
    private record Edge(String from, String to, String relation, long quantity, String effect) { }
    void accept(JsonObject row) {
        for (String field : List.of("capture", "world", "incarnation", "settlement")) scope.putIfAbsent(field, text(row, field));
        var facts = row.getAsJsonObject("facts"); String intent = text(facts, "intentKey"), result = text(facts, "resultKey");
        String component = text(row, "component"), phase = text(row, "phase"), kind = text(row, "kind");
        if (!intent.isEmpty()) {
            node(intent, "INTENT"); observe(intent, row);
            var intention = nodes.get(intent);
            if (intention != null) {
                for (String field : List.of("orderBatches", "operationLimit", "batches", "inputQuantity", "outputQuantity"))
                    if (facts.has(field)) intention.add(field, facts.get(field));
            }
            if (component.equals("station-order") && phase.equals("ADMITTED") || component.equals("production-release") && phase.equals("ACCEPTED")) declared.add(intent);
        }
        if (!result.isEmpty()) {
            node(result, "RESULT"); observe(result, row);
            if (facts.has("service") && nodes.containsKey(result)) {
                var target = nodes.get(result); long at = number(facts, "atNanos");
                if (!target.has("serviceAtNanos") || at >= number(target,"serviceAtNanos")) {
                    target.add("service", facts.get("service")); target.addProperty("serviceAtNanos", at);
                    var service = facts.getAsJsonObject("service"); var timing = new JsonObject();
                    for (String field : List.of("queuedNanos", "runningNanos", "completedSliceCpuNanos", "readyUnobservedNanos", "slices", "yields", "observed"))
                        if (service.has(field)) timing.add(field, service.get(field));
                    timing.addProperty("scope", "EXACT_CALCULATION_LIFETIME_NOT_SUM_OF_PARALLEL_TASKS");
                    target.add("calculationTiming", timing);
                }
            }
            if (!intent.isEmpty()) {
                if (component.equals("production-release")) edge(result, intent, "SELECTED_INTENT", 0, "");
                else edge(intent, result, "HAS_EXECUTION", 0, "");
            }
        }
        String selection = text(facts, "selectionKey");
        if (!selection.isEmpty() && !result.isEmpty() && !selection.equals(result)) {
            node(selection, "SELECTION"); edge(selection, result, "SELECTION_ATTEMPT", 0, "");
        }
        String preparation = text(facts, "preparationKey");
        if (!preparation.isEmpty() && !result.isEmpty() && !preparation.equals(result)) {
            node(preparation, "RESULT"); edge(preparation, result, "PREPARED_OWNER_REQUEST", 0, "");
        }
        if (!result.isEmpty() && facts.has("admissionKeys")) for (var admission : facts.getAsJsonArray("admissionKeys")) {
            String key = admission.getAsString(); node(key, "RESULT"); edge(result, key, "OWNER_REPLY_ADOPTION", 0, "");
        }
        if (!kind.equals("EVENT")) return;
        boolean confirmed = text(row, "reason").equals("APPLIED") || phase.equals("APPLIED");
        if (!confirmed || result.isEmpty() || !seenEffects.add(component + "/" + result)) return;
        applied.add(result);
        String parent = text(facts, "dependsOnResult");
        if (!parent.isEmpty()) { node(parent, "RESULT"); requiredResults.add(parent); edge(parent, result, "CONFIRMED_PREDECESSOR", 0, result); }
        if (component.equals("resource") && phase.equals("EXTRACTION_ACCRUED")) {
            String lot = "lot/" + text(facts, "lot"); node(lot, "LOT");
            long quantity = number(facts, "quantity");
            // Carried quantity is the cumulative physical part, not this yield.
            // JFR buffers from different worker threads need not be read in
            // owner order. The stock revision selects the earliest receipt.
            var origin = new LotOrigin(number(row, "revision"), Math.max(0, number(facts, "carriedQuantity") - quantity));
            firstYields.merge(lot, origin, (before, next) -> before.stockRevision() <= next.stockRevision() ? before : next);
            producedLots.add(lot); edge(result, lot, "PRODUCED", quantity, result);
        } else if (component.equals("resource") && phase.equals("STATION_RECIPE")) {
            lots(facts, "inputs", result, "CONSUMED_INPUT", true);
            String output = text(facts, "output");
            if (!output.isEmpty()) {
                String lot = "lot/" + output; node(lot, "LOT"); producedLots.add(lot);
                edge(result, lot, "PRODUCED", number(facts, "quantity"), result);
            }
        } else if (component.equals("resource") && phase.equals("STATION_FUEL")) {
            lots(facts, "inputs", result, "BURNED_INPUT", true);
        } else if (component.equals("resource-consumption")) {
            lots(facts, "lots", result, "CONSUMED_PORTION", true);
        } else if (component.equals("transfer")) {
            lots(facts, "lots", result, text(facts, "direction").equals("PLACE") ? "PLACED_PORTION" : "TAKEN_PORTION", false);
        }
    }
    private void lots(JsonObject facts, String field, String result, String relation, boolean consumes) {
        if (!facts.has(field) || !facts.get(field).isJsonObject()) return;
        facts.getAsJsonObject(field).entrySet().forEach(entry -> {
            String lot = "lot/" + entry.getKey(); node(lot, "LOT");
            if (consumes) consumedLots.add(lot);
            edge(lot, result, relation, entry.getValue().getAsLong(), result);
        });
    }
    private void node(String key, String kind) {
        if (nodes.containsKey(key)) return;
        if (nodes.size() == MAX_NODES) { truncated = true; return; }
        var value = new JsonObject(); value.addProperty("id", key); value.addProperty("kind", kind); nodes.put(key, value);
    }
    private void observe(String key, JsonObject row) {
        var node = nodes.get(key); if (node == null) return;
        String at = text(row, "at");
        String state = text(row, "component") + "/" + text(row, "phase") + "/" + text(row, "reason");
        if (!state.equals(text(node, "lastTransition"))) {
            var history = node.has("transitions") ? node.getAsJsonArray("transitions") : new JsonArray();
            if (history.size() == 32) { history.remove(0); node.addProperty("transitionsTruncated", true); }
            var transition = new JsonObject(); transition.addProperty("at", at); transition.addProperty("tick", number(row, "tick"));
            transition.addProperty("state", state); history.add(transition); node.add("transitions", history); node.addProperty("lastTransition", state);
        }
        if (!node.has("firstAt") || at.compareTo(text(node, "firstAt")) < 0) node.addProperty("firstAt", at);
        if (!node.has("lastAt") || at.compareTo(text(node, "lastAt")) >= 0) {
            node.addProperty("lastAt", at); node.addProperty("lastTick", number(row, "tick"));
            node.addProperty("phase", text(row, "phase")); node.addProperty("component", text(row, "component"));
            node.addProperty("reason", text(row, "reason"));
        }
    }
    private void edge(String from, String to, String relation, long quantity, String effect) {
        if (!nodes.containsKey(from) || !nodes.containsKey(to)) { truncated = true; return; }
        if (edges.size() == MAX_EDGES) { truncated = true; return; }
        edges.add(new Edge(from, to, relation, quantity, effect));
    }
    JsonObject finish(boolean completeCapture) {
        var result = new JsonObject(); var missing = new JsonArray();
        for (var entry : nodes.entrySet()) {
            String key = entry.getKey(), kind = text(entry.getValue(), "kind");
            String reason = kind.equals("INTENT") && !declared.contains(key) ? "INTENT_ORIGIN_OUTSIDE_CAPTURE"
                    : kind.equals("LOT") && consumedLots.contains(key) && firstYields.containsKey(key) && firstYields.get(key).preexistingQuantity() > 0 ? "PART_OF_LOT_PREDATES_FIRST_CAPTURED_YIELD"
                    : kind.equals("LOT") && consumedLots.contains(key) && !producedLots.contains(key) ? "LOT_ORIGIN_NOT_JOINED_IN_CAPTURE"
                    : kind.equals("RESULT") && requiredResults.contains(key) && !applied.contains(key) ? "PREDECESSOR_EFFECT_OUTSIDE_CAPTURE" : "";
            if (!reason.isEmpty()) { var gap = new JsonObject(); gap.addProperty("id", key); gap.addProperty("reason", reason);
                if (firstYields.containsKey(key)) gap.addProperty("preexistingQuantity", firstYields.get(key).preexistingQuantity()); missing.add(gap); }
        }
        result.addProperty("schema", 1); result.addProperty("completeCapture", completeCapture);
        result.addProperty("projectionScope", "Station intents, neutral deliveries, applied stock yields/recipes/consumption and nutrition; not all producer-work links or game admission conditions.");
        result.add("scope", new Gson().toJsonTree(scope));
        result.addProperty("truncated", truncated); result.addProperty("causalCoverage", nodes.isEmpty() ? "NO_CAUSAL_RECORDS"
                : completeCapture && !truncated && missing.isEmpty() ? "CAPTURED_REFERENCES_RESOLVED" : "PARTIAL");
        result.add("nodes", new Gson().toJsonTree(nodes.values())); result.add("edges", new Gson().toJsonTree(edges)); result.add("missingOrigins", missing);
        result.addProperty("meaning", "Actual identities and lot quantities only. Placement is not consumption. Independent durations overlap; no summed critical-path or potential-output-loss claim.");
        return result;
    }
    private static String text(JsonObject value, String field) { return value.has(field) && value.get(field).isJsonPrimitive() ? value.get(field).getAsString() : ""; }
    private static long number(JsonObject value, String field) { return value.has(field) ? value.get(field).getAsLong() : 0; }
}
