package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Observes the actual accepted owner transition, with its retained preimage.
 * A matched physical stage cannot establish that the next operation is feasible. */
public final class ActivityTraceReplanEvents {
    private ActivityTraceReplanEvents() { }

    public static void stock(ActivityTrace.Scope scope, ResourceStockChange change, ResourceStockState before, ResourceStockState after) {
        if (!ActivityTrace.enabled(scope)) return;
        try {
            var facts = describe(change, before, after);
            if (facts.isEmpty()) return;
            facts.put("owner", before.owner().toString());
            facts.put("priorRevision", before.revision());
            facts.put("planSequence", before.allocations().sequence());
            facts.put("successorPlanSequence", after.allocations().sequence());
            facts.put("searchDisposition", "UNKNOWN_UNTIL_RECONCILIATION");
            ActivityTrace.record(scope, null, "production-replan-effect", ActivityTrace.Kind.EVENT,
                    "ACCEPTED_STOCK_EFFECT", facts.get("classification").toString(), before.owner() + "/" + change.operation(), -1, after.revision(),
                    "BOOKKEEPING", ActivityTrace.boundedSamples(facts, "attributions"));
        } catch (RuntimeException unavailable) {
            ActivityTrace.record(scope, null, "production-replan-effect", ActivityTrace.Kind.EVENT,
                    "UNRESOLVED", "EVIDENCE_UNAVAILABLE", before.owner() + "/" + change.operation(), -1, after.revision(), "BOOKKEEPING", Map.of());
        }
    }

    static Map<String, Object> describe(ResourceStockChange change, ResourceStockState before, ResourceStockState after) {
        var facts = new LinkedHashMap<String, Object>();
        if (before.revision() == after.revision()) return facts;
        if (after.revision() - before.revision() != 1 || !change.target().equals(before.owner()) || !before.owner().equals(after.owner())) {
            facts.put("classification", "OWNER_SEQUENCE_GAP");
            return facts;
        }
        if (change instanceof ResourceStockColdChange.Transfer transfer)
            transfer(facts, before, transfer.access(), transfer.order());
        else if (change instanceof ResourceStockChange.Observed observed && observed.request() instanceof ResourceStockChange.Transfer transfer) {
            if (observed.outcome() == ResourceStockChange.Outcome.APPLIED) transfer(facts, before, transfer.access(), transfer.order());
            else facts.put("classification", "TRANSFER_" + observed.outcome());
        } else if (change instanceof ResourceCargoChange cargo) cargo(facts, before, after, cargo);
        else if (change instanceof StationStockCold cold) station(facts, before, after, cold.use(), cold.operation());
        else if (change instanceof ResourceStockNativeChange.Observed observed && observed.request().effect() instanceof StationStockNative station) {
            if (observed.outcome() != ResourceStockChange.Outcome.APPLIED) facts.put("classification", "STATION_" + observed.outcome());
            else station(facts, before, after, station.use(), observed.request().operation());
        } else if (change instanceof ResourceExtractionAccrued extraction) {
            facts.put("item", extraction.output().itemKind());
            facts.put("quantity", extraction.output().quantity());
            facts.put("source", extraction.operation().producer().toString());
            extraction.sourceUse().ifPresent(use -> facts.put("sourceUse", use.toString()));
            material(facts, before, after, extraction.operation());
        } else if (change instanceof ResourceStockColdChange.Consume consume) consumption(facts, before, consume.access(), consume.lots());
        else if (change instanceof ResourceStockChange.Observed observed && observed.request() instanceof ResourceStockChange.Consume consume) {
            if (observed.outcome() == ResourceStockChange.Outcome.APPLIED) consumption(facts, before, consume.access(), consume.lots());
            else facts.put("classification", "CONSUMPTION_" + observed.outcome());
        }
        return facts;
    }

    private static void transfer(Map<String, Object> facts, ResourceStockState before, ResourceStockChange.Borrow access, ActorResourceItemOrder order) {
        if (!(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)) return;
        if (access.economicUse().isEmpty() && access.obligation().isEmpty()) return;
        facts.put("direction", order.direction().name());
        facts.put("item", portion.itemKind());
        facts.put("quantity", portion.quantity());
        facts.put("sourceAccount", portion.sourceAccountId().value());
        facts.put("destinationAccount", portion.destinationAccountId().value());
        facts.put("execution", access.activity().execution().toString());
        var use = access.economicUse().orElse(null);
        var obligation = access.obligation().orElse(null);
        if (use != null) {
            facts.put("order", use.step().value());
            facts.put("producer", use.producer().toString());
            facts.put("intendedDestination", use.destination().toString());
        }
        if (obligation != null) {
            facts.put("obligation", obligation.consumer().toString());
            facts.put("role", obligation.role().name());
            facts.put("obligationQuantity", obligation.quantity());
        }
        boolean current = use != null && before.allocations().plan().isPresent() && before.allocations().retainsDelivery(use)
                && use.item().equals(portion.itemKind())
                && (order.direction() != ActorContainerItemOrder.Direction.PLACE || use.destination().equals(portion.destinationCustody()));
        boolean exactObligation = obligation == null || obligation.item().equals(portion.itemKind())
                && portion.quantity() <= obligation.quantity() && before.allocations().currentIntent(obligation.consumer()).orElse(false)
                && use != null && obligation.consumer().owner().equals(use.producer()) && obligation.consumer().subject().equals(use.step());
        facts.put("classification", current && exactObligation ? "MATCHED_TRANSFER_STAGE" : "DELIVERY_BINDING_UNRESOLVED");
        // A matched pickup is not a delivery. A deposit needs subsequent order
        // reconciliation; its deadline and next-step capacity are not proven here.
        facts.put("deadlineKnown", false);
    }

    private static void cargo(Map<String, Object> facts, ResourceStockState before, ResourceStockState after, ResourceCargoChange cargo) {
        var permit = cargo.permit();
        facts.put("delivery", permit.delivery().value());
        facts.put("source", permit.source().toString());
        facts.put("destination", permit.destination().toString());
        facts.put("role", cargo.role().name());
        facts.put("item", permit.claim().itemKind());
        facts.put("quantity", permit.claim().quantity());
        var prior = before.cargo().entry(permit.carrier().controller(), permit.delivery());
        var current = after.cargo().entry(permit.carrier().controller(), permit.delivery());
        facts.put("priorStage", prior == null ? "NOT_ADMITTED" : prior.phase().name());
        facts.put("nextStage", current == null ? "NO_RETAINED_ENTRY" : current.phase().name());
        facts.put("stage", cargo.operation().kind().name());
        boolean loss = cargo instanceof ResourceCargoChange.Cancel || cargo instanceof ResourceCargoChange.Abandon;
        boolean match = prior != null && prior.permit().equals(permit);
        boolean admitted = cargo instanceof ResourceCargoChange.Admit && prior == null && current != null && current.permit().equals(permit);
        facts.put("classification", loss ? "CARGO_PERMISSION_LOST" : admitted ? "NEW_CARGO_ADMISSION"
                : match ? "MATCHED_CARGO_STAGE" : "CARGO_BINDING_UNRESOLVED");
        facts.put("deadlineKnown", false);
    }

    private static void consumption(Map<String, Object> facts, ResourceStockState before, ResourceStockChange.Borrow access,
            Map<SubjectId, Integer> lots) {
        facts.put("execution", access.activity().execution().toString());
        facts.put("items", items(before, lots));
        facts.put("quantity", lots.values().stream().mapToInt(Integer::intValue).sum());
        facts.put("classification", "CONSUMPTION_COVERAGE_UNKNOWN");
        access.consumption().ifPresent(slice -> facts.put("consumption", slice.use().toString()));
    }

    private static Map<String, Integer> items(ResourceStockState before, Map<SubjectId, Integer> lots) {
        var result = new TreeMap<String, Integer>();
        lots.forEach((id, quantity) -> result.merge(before.resources().lots().get(id).itemKind(), quantity, Math::addExact));
        return Map.copyOf(result);
    }

    private static void station(Map<String, Object> facts, ResourceStockState before, ResourceStockState after,
            StationStockUse use, OwnerOperationId effect) {
        facts.put("producer", use.producer().toString());
        facts.put("station", use.station().id().value());
        facts.put("inputItems", items(before, use.lots()));
        if (use instanceof StationStockUse.Recipe recipe) {
            facts.put("order", recipe.operation().outputId().value());
            facts.put("recipe", recipe.operation().recipeId().value());
            facts.put("item", recipe.output().itemKind());
            facts.put("quantity", recipe.output().quantity());
            material(facts, before, after, effect);
            return;
        }
        var selected = before.allocations().plan().flatMap(plan -> plan.step(use.producer()));
        if (use instanceof StationStockUse.Fuel fuel) {
            facts.put("item", fuel.burn().itemKind());
            facts.put("heatTicks", fuel.burn().durationTicks());
            fuel.intent().ifPresent(intent -> facts.put("intent", intent.toString()));
            boolean match = selected.filter(step -> step.fuels().containsKey(fuel.burn().itemKind())).isPresent()
                    && fuel.intent().filter(intent -> before.allocations().currentIntent(intent).orElse(false)).isPresent();
            facts.put("classification", match ? "MATCHED_FUEL_STAGE" : "FUEL_BINDING_UNRESOLVED");
        } else {
            var operation = use instanceof StationStockUse.Manufacture manufacture ? manufacture.operation()
                    : ((StationStockUse.Repair) use).operation();
            facts.put("order", operation.outputId().value());
            facts.put("recipe", operation.recipeId().value());
            if (use instanceof StationStockUse.Repair repair) facts.put("repairTarget", repair.maintenance().target().toString());
            boolean match = selected.filter(step -> step.recipe().equals(operation.recipeId())
                    && step.preparation().filter(order -> order.output().equals(operation.outputId())).isPresent()).isPresent();
            // Materials, not an equipment owner's later publication of a new or
            // repaired exact item, are acknowledged by this stock consequence.
            facts.put("classification", match ? "MATCHED_EQUIPMENT_INPUT_STAGE" : "EQUIPMENT_INPUT_BINDING_UNRESOLVED");
        }
        facts.put("deadlineKnown", false);
    }

    private static void material(Map<String, Object> facts, ResourceStockState before, ResourceStockState after, OwnerOperationId effect) {
        var initial = before.allocations().materialProgress();
        var current = after.allocations().materialProgress();
        var added = current.receipts().values().stream().filter(receipt -> receipt.effect().equals(effect) && !initial.receipts().containsKey(receipt.identity())).toList();
        if (added.size() == 1) facts.put("receipt", added.getFirst().identity());
        if (!initial.complete() || !current.complete() || !initial.programme().equals(current.programme()) || current.programme().isEmpty()) {
            facts.put("classification", "MATERIAL_ATTRIBUTION_UNRESOLVED");
            return;
        }
        if (current.receipts().size() > 64 || current.programme().orElseThrow().witness().events().size() > 64) {
            facts.put("classification", "MATERIAL_ATTRIBUTION_BOUND_EXCEEDED");
            return;
        }
        if (added.size() != 1 || current.receipts().size() != initial.receipts().size() + 1
                || !initial.receipts().entrySet().stream().allMatch(entry -> entry.getValue().equals(current.receipts().get(entry.getKey())))) {
            facts.put("classification", "MATERIAL_ATTRIBUTION_UNRESOLVED");
            return;
        }
        var receipt = added.getFirst();
        facts.put("receipt", receipt.identity());
        facts.put("item", receipt.item());
        facts.put("quantity", receipt.quantity());
        receipt.output().ifPresent(output -> facts.put("order", output.value()));
        var assignments = current.fulfillment();
        // A newly sorted receipt could redistribute older effects to other
        // witness events. Such redistribution is not new completed material.
        if (!initial.fulfillment().equals(assignments.stream().filter(value -> !value.receipt().equals(receipt.identity())).toList())) {
            facts.put("classification", "MATERIAL_ATTRIBUTION_REBOUND");
            return;
        }
        var releases = current.programme().orElseThrow().witness().events();
        var applied = assignments.stream().filter(value -> value.receipt().equals(receipt.identity())).toList();
        facts.put("attributions", applied.stream().map(value -> Map.of("event", value.event(), "quantity", value.quantity(),
                "plannedRelease", releases.stream().filter(event -> event.id().equals(value.event())).findFirst().orElseThrow().releasedAt())).toList());
        long matched = applied.stream().mapToLong(ProductionMaterialProgress.Fulfillment::quantity).sum();
        facts.put("matchedQuantity", matched);
        facts.put("unmatchedQuantity", receipt.quantity() - matched);
        facts.put("classification", matched == receipt.quantity() ? "MATCHED_MATERIAL_EFFECT" : "PARTIAL_OR_UNMATCHED_MATERIAL_EFFECT");
    }
}
