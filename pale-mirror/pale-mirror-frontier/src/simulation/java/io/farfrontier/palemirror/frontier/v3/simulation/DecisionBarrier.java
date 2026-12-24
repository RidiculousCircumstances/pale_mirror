package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import com.google.gson.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** A production-model sample publishes multiple owners independently. Only
 * the selected request can be compared using the issuing owner's plan alone. */
final class DecisionBarrier {
    private final TreeMap<Long, List<Map<String, Object>>> plans = new TreeMap<>();
    private final TreeMap<Long, Long> revisions = new TreeMap<>();
    private final boolean readings;
    private final boolean credits;
    private CanonicalOwnerId home;

    DecisionBarrier(boolean readings, boolean credits) {
        this.readings = readings;
        this.credits = credits;
    }
    private record Credit(long revision, int quantity, String item, String town) { }
    private final Map<String, Credit> receipts = new LinkedHashMap<>();

    ResourceStockState stock(ResourceStockState before, byte[] data) {
        var action = ResourceStockCodec.event(data);
        var after = before.apply(action);
        if (credits && action instanceof ResourceExtractionAccrued gain) {
            String kind = gain.output().itemKind();
            var town = before.owner().subject();
            long change = after.resources().totalQuantity(town, kind) - before.resources().totalQuantity(town, kind);
            if (gain.output().quantity() != change) throw new IllegalArgumentException("accrual differs from physical balance");
            String identity = before.owner() + "/" + gain.operation() + "/EXTRACTION/" + kind;
            if (receipts.putIfAbsent(identity, new Credit(after.revision(), Math.toIntExact(change), kind, town.value())) != null)
                throw new IllegalArgumentException("same extraction operation posted twice");
        }
        return after;
    }

    Map<String, Object> verifyReceipts(Path file, UUID incarnation) throws IOException {
        var side = new HashSet<String>();
        int matches = 0;
        int differing = 0;
        var output = new TreeMap<String, Object>();
        try (var stream = Files.newBufferedReader(file)) {
            String row;
            while ((row = stream.readLine()) != null) {
                var sample = JsonParser.parseString(row).getAsJsonObject();
                if (!incarnation.toString().equals(sample.get("incarnation").getAsString())
                        || !sample.get("category").getAsString().equals("EXTRACTION"))
                    throw new IllegalArgumentException("unexpected flow identity or category");
                var id = sample.get("id").getAsString();
                if (!side.add(id)) throw new IllegalArgumentException("duplicate flow publication");
                var credit = receipts.get(id);
                if (credit == null) continue;
                if (credit.quantity() != sample.get("quantity").getAsLong()
                        || !credit.item().equals(sample.get("item").getAsString())
                        || !credit.town().equals(sample.get("home").getAsString())) {
                    differing++;
                    output.put("firstDifference", Map.of("ownerReceipt", id, "revision", credit.revision(),
                            "sampleTick", sample.get("tick"), "physical", credit, "observed", sample));
                    break;
                }
                if (matches == 0) output.put("firstMatch", Map.of("revision", credit.revision(),
                        "sampleTick", sample.get("tick"), "physical", credit));
                matches++;
            }
        }
        output.put("status", output.containsKey("firstDifference") ? "DIVERGED" :
                matches == 0 ? "NO_COMMON_RECEIPT" : "PAIRED_RECEIPTS");
        output.put("matched", matches);
        output.put("replayedWithoutSample", receipts.size() - matches - differing);
        output.put("sampledWithoutReplay", side.size() - matches - differing);
        return output;
    }

    SettlementEconomyState observe(SettlementEconomyState state) {
        if (!readings) return state;
        if (home == null) home = state.owner();
        if (!home.equals(state.owner())) throw new UnsupportedOperationException("one economy required for unscoped production samples");
        state.production().ifPresent(plan -> {
            var choices = plan.sourceRequests().stream().map(request -> {
                var witness = request.witness();
                return Map.<String, Object>of("id", request.id().value(), "producer", witness.producer().subject().value(),
                        "item", witness.item(), "quantity", request.quantity(), "process", witness.process(),
                        "capturedAtTick", witness.capturedAtTick());
            }).toList();
            var previous = plans.putIfAbsent(plan.sequence(), choices);
            if (previous != null && !previous.equals(choices)) throw new IllegalArgumentException("selection changed within one sequence");
            revisions.putIfAbsent(plan.sequence(), state.revision());
        });
        return state;
    }

    Map<String, Object> compare(Path packet, UUID incarnation) throws IOException {
        if (home == null || plans.isEmpty()) throw new IllegalArgumentException("no recorded household publication");
        int rows = 0, matched = 0, unavailable = 0, partial = 0;
        long lastSample = -1, firstValid = -1;
        var common = new TreeSet<Long>();
        var result = new TreeMap<String, Object>();
        result.put("owner", home.subject().value());
        result.put("retainedFirstPlan", plans.firstKey());
        result.put("retainedLastPlan", plans.lastKey());
        try (var lines = Files.newBufferedReader(packet)) {
            String row;
            while ((row = lines.readLine()) != null) {
                rows++;
                var input = JsonParser.parseString(row).getAsJsonObject();
                if (!incarnation.toString().equals(input.get("worldInstance").getAsString())
                        || !home.world().value().equals(input.get("world").getAsString()))
                    throw new IllegalArgumentException("different world in server observation");
                if (!input.get("productionPlanKnown").getAsBoolean() || input.get("sourceRequestsTruncated").getAsBoolean()) {
                    partial++;
                    continue;
                }
                long number = input.get("productionPlanSequence").getAsLong();
                lastSample = Math.max(lastSample, number);
                if (!plans.containsKey(number)) {
                    unavailable++;
                    continue;
                }
                var requests = input.getAsJsonArray("sourceRequests");
                if (requests.size() != input.get("sourceRequestCount").getAsInt())
                    throw new IllegalArgumentException("incomplete server selection at line " + rows);
                var expected = plans.get(number);
                String field = requests.size() == expected.size() ? "" : "sourceRequestCount";
                for (int i = 0; field.isEmpty() && i < requests.size(); i++) {
                    var sample = requests.get(i).getAsJsonObject();
                    for (var key : new TreeSet<>(expected.get(i).keySet())) {
                        if (!ScenarioRun.JSON.toJsonTree(expected.get(i).get(key)).equals(sample.get(key))) {
                            field = "sourceRequests[" + i + "]." + key;
                            break;
                        }
                    }
                }
                if (!field.isEmpty()) {
                    result.put("firstDifference", Map.of("row", rows, "tick", input.get("worldTick"),
                            "sequence", number, "revision", revisions.get(number), "field", field));
                    break;
                }
                if (firstValid == -1) firstValid = input.get("worldTick").getAsLong();
                common.add(number);
                matched++;
            }
        }
        result.put("status", result.containsKey("firstDifference") ? "DIVERGED" : matched > 0 ? "SAMPLED" : "NO_COMMON_BARRIER");
        result.put("firstPairedTick", firstValid);
        result.put("sampleLastPlan", lastSample);
        result.put("pairedSequences", common);
        result.put("matchedSamples", matched);
        result.put("missingSequence", unavailable);
        result.put("truncatedOrUnknown", partial);
        return result;
    }
}
