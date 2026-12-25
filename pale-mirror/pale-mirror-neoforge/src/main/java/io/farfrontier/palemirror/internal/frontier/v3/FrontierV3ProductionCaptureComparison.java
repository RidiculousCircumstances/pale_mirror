package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonElement;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import java.util.*;

/** The temporary bounded parity observer computes a second, reference decision
 * from the captured inputs. Only the caller's original physical proposal can be published. */
final class FrontierV3ProductionCaptureComparison {
    private static final boolean ENABLED = Boolean.getBoolean("pale_mirror.productionCaptureParity");
    private FrontierV3ProductionCaptureComparison() { }
    static boolean enabled() { return ENABLED; }

    static void verify(FrontierV3OwnedProductionAllocation.Snapshot snapshot, OwnedProductionDemand.Result proposal,
            Map<String, Long> limits, OwnedProductionDemand.Execution execution, SettlementProductionPlan plan, long tick) {
        var input = snapshot.input();
        ProductionCaptureParity.readReference(() -> {
            var reference = snapshot.market().projectExecution(input, proposal, limits);
            var referencePlan = SettlementProductionPlanning.choose(input.rules(), input.economy(), input.stock(), input.stores(),
                    input.equipment(), input.living(), input.activities(), input.stations(), snapshot.couriers(), reference, tick);
            if (!execution.equals(reference) || !plan.equals(referencePlan)) {
                // The existing replay comparison preserves captured invocation IDs.
                var retained = new HashSet<String>();
                collect(ProductionChoiceJson.JSON.toJsonTree(proposal), retained);
                collect(ProductionChoiceJson.JSON.toJsonTree(input.economy().production()), retained);
                if (!ProductionChoiceJson.semantic(execution, retained).equals(ProductionChoiceJson.semantic(reference, retained))
                        || !ProductionChoiceJson.semantic(plan, retained).equals(ProductionChoiceJson.semantic(referencePlan, retained)))
                    throw new IllegalStateException("production decision differs from reference for " + input.home() + " at " + tick);
            }
            return true;
        });
    }

    private static void collect(JsonElement element, Set<String> retained) {
        if (element.isJsonObject()) element.getAsJsonObject().entrySet().forEach(entry -> collect(entry.getValue(), retained));
        else if (element.isJsonArray()) element.getAsJsonArray().forEach(value -> collect(value, retained));
        else if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) retained.add(element.getAsString());
    }
}
