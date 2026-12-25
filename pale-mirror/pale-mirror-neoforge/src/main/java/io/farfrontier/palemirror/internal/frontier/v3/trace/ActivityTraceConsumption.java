package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Actual consumed lot quantities and their separate nutritional consequence.
 * Called after new owner events only; tracing never performs either effect. */
public final class ActivityTraceConsumption {
    private ActivityTraceConsumption() { }
    public static void stock(ActivityTrace.Scope scope, ResourceStockChange change, long revision) {
        if (!ActivityTrace.enabled(scope)) return;
        if (change instanceof ResourceStockColdChange.Consume cold) consumed(scope, cold, cold.access(), cold.lots(), revision, "COLD");
        else if (change instanceof ResourceStockChange.Closed closed && closed.observed().outcome() == ResourceStockChange.Outcome.APPLIED
                && closed.observed().request() instanceof ResourceStockChange.Consume hot)
            consumed(scope, hot, hot.access(), hot.lots(), revision, "HOT");
    }
    private static void consumed(ActivityTrace.Scope scope, ResourceStockChange request, ResourceStockChange.Borrow access,
            Map<SubjectId, Integer> lots, long revision, String mode) {
        String key = new OwnerOperationDependency(request.target(), request.operation()).resultKey();
        var execution = access.activity().execution();
        ActivityTrace.record(scope, execution, "resource-consumption", ActivityTrace.Kind.EVENT, "APPLIED", "STOCK_CONFIRMED", key, -1, revision, mode,
                Map.of("resultKey", key, "lots", lots(lots), "quantity", lots.values().stream().mapToInt(Integer::intValue).sum(),
                        "mealExecution", execution.toString(), "meaning", "MATERIAL_CONSUMED_NOT_NUTRITION_APPLIED"));
    }
    public static void meal(ActivityTrace.Scope scope, SettlementActivityState before, SettlementActivityState after, long tick) {
        if (!ActivityTrace.enabled(scope)) return;
        for (var entry : after.people().entrySet()) {
            var old = before.people().get(entry.getKey()); var current = entry.getValue();
            if (old == null || current.mealsConsumed() == old.mealsConsumed()) continue;
            var pending = before.stock().filter(value -> value.resident().equals(entry.getKey()));
            if (old.meal().isEmpty() || pending.isEmpty()) {
                ActivityTrace.record(scope, null, "causal-gap", ActivityTrace.Kind.EVENT, "UNKNOWN", "NUTRITION_PARENT_NOT_CAPTURED",
                        entry.getKey().value(), tick, after.revision(), "OBSERVATION_ONLY", Map.of("mealsAfter", current.mealsConsumed()));
                continue;
            }
            var meal = old.meal().orElseThrow(); var execution = meal.activity().executionId();
            var request = pending.orElseThrow().request();
            String stockKey = new OwnerOperationDependency(request.target(), request.operation()).resultKey();
            String result = "meal-result:" + after.owner().subject().value() + "/" + entry.getKey().value() + "/" + current.mealsConsumed();
            ActivityTrace.record(scope, execution, "meal-consequence", ActivityTrace.Kind.EVENT, "APPLIED", "NUTRITION_APPLIED", result, tick, after.revision(), "OWNER_COMMITTED",
                    Map.of("resultKey", result, "dependsOnResult", stockKey, "lots", lots(meal.activity().portion().lotQuantities()),
                            "mealsBefore", old.mealsConsumed(), "mealsAfter", current.mealsConsumed(),
                            "satietyBefore", old.nutrition().satietyUnits(), "satietyAfter", current.nutrition().satietyUnits()));
        }
    }
    static Map<String, Integer> lots(Map<SubjectId, Integer> values) {
        var result = new TreeMap<String, Integer>(); values.forEach((id, quantity) -> result.put(id.value(), quantity)); return result;
    }
}
