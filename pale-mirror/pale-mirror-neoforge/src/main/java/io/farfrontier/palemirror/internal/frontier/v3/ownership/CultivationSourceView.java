package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Read-only source facts shared by the economic model and dependency graph.
 * A portfolio review hint is not a refusal of this crop's current footprint,
 * and a preserved footprint is not proof of worker or route readiness. */
public final class CultivationSourceView {
    private CultivationSourceView() { }
    public static Map<String, Object> describe(SourceProductionRequest request, CultivationOwnerState owner,
            ResourceStockState stock, FrontierRuleset rules, List<ExactEquipmentState> equipment) {
        return describe(request, owner, stock, rules, equipment, List.of());
    }
    public static Map<String, Object> describe(SourceProductionRequest request, CultivationOwnerState owner,
            ResourceStockState stock, FrontierRuleset rules, List<ExactEquipmentState> equipment, Collection<ResidentProfile> workers) {
        var witness = (CultivationProductionWitness) request.witness();
        var result = new TreeMap<String, Object>();
        long remaining = CultivationProductionRequests.remaining(request, owner, stock);
        boolean admitted = stock.allocations().plan().stream().flatMap(plan -> plan.sourceRequests().stream()).anyMatch(request::equals);
        result.put("id", request.id().value()); result.put("producer", witness.producer().subject().value());
        result.put("producerKind", "CULTIVATION"); result.put("process", witness.process()); result.put("item", witness.item());
        result.put("quantity", request.quantity()); result.put("capturedAtTick", witness.capturedAtTick()); result.put("producedBefore", witness.producedBefore());
        result.put("workerCount", witness.labourCapacity().size()); result.put("toolCount", witness.tools().available().size());
        result.put("fieldCount", witness.layouts().size()); result.put("remaining", remaining);
        result.put("cropOutputSinceCapture", Math.max(0, CultivationProductionRequests.output(owner, stock, witness.crop()) - witness.producedBefore()));
        result.put("continuedSourceRequests", witness.continuations().stream().map(use -> use.id().value()).toList());
        result.put("stockOwnerAdmitted", admitted); result.put("stockPlanSequence", stock.allocations().sequence());
        var scopes = new ArrayList<Map<String, Object>>(); int usable = 0, preserved = 0;
        for (var entry : new TreeMap<>(witness.layouts()).entrySet()) {
            var field = owner.fields().declarations().get(entry.getKey());
            long revision = -1, currentLimit = 0, quotedLimit = 0;
            String status = "MISSING";
            if (field != null && field.kind() == witness.crop()) {
                var layout = owner.fields().cycle(entry.getKey()).layout();
                revision = layout.revision(); currentLimit = layout.nextCellId();
                quotedLimit = CultivationProductionRequests.quotedCellLimit(layout, entry.getValue());
                status = quotedLimit == 0 ? "UNPROVEN" : revision == entry.getValue() ? "CURRENT" : "PRESERVED_PREFIX";
            }
            if (quotedLimit > 0) usable++;
            if (status.equals("PRESERVED_PREFIX")) preserved++;
            if (scopes.size() < 32) scopes.add(Map.of("site", entry.getKey().value(), "quotedRevision", entry.getValue(), "currentRevision", revision,
                    "quotedCellLimit", quotedLimit, "currentCellLimit", currentLimit, "status", status));
        }
        result.put("fieldScopes", List.copyOf(scopes)); result.put("fieldScopesTruncated", witness.layouts().size() > scopes.size());
        result.put("usableFieldCount", usable); result.put("preservedPrefixCount", preserved);
        result.put("scopeReviewRequired", usable < witness.layouts().size() || preserved > 0);
        var review = CultivationProductionRequests.supportChange(owner, stock, rules, equipment, workers);
        result.put("portfolioReviewReason", review.map(Enum::name).orElse("NONE"));
        result.put("performanceFactsCaptured", !workers.isEmpty());
        result.put("forecastReadiness", review.isPresent() ? "REVIEW_REQUIRED" : workers.isEmpty() ? "PERFORMANCE_NOT_CAPTURED" : "CONDITIONAL_CAPTURE");
        // A forecast review does not revoke a finite, backed physical harvest.
        // These dates describe a captured estimate, never a confirmed receipt.
        result.put("status", !admitted ? "PENDING_STOCK_ADOPTION" : remaining == 0 ? "PRODUCED" : usable == 0 ? "SOURCE_SCOPE_UNAVAILABLE" : "SELECTED");
        return Collections.unmodifiableMap(result);
    }
}
