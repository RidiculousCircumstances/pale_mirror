package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.ResidentWorkPermissions;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjection.row;

/** Compact evidence derived from the same immutable input as an advisory
 * forecast. No additional allocation, pathfinding or owner reads. */
final class FrontierV3ForecastEvidence {
    private FrontierV3ForecastEvidence() { }
    record Output(String item, String category) { }
    static Map<String, Object> read(FrontierV3OwnedManufacturing.Input input, OwnedProductionDemand.Result result, ProductionForecast forecast) {
        var definitions = new HashMap<String, SupplyPlanner.Process>();
        var sources = new HashSet<String>();
        result.definition().ifPresent(definition -> {
            definition.sources().forEach(process -> { definitions.put(process.id(), process); sources.add(process.id()); });
            definition.processes().forEach(process -> definitions.put(process.id(), process));
        });
        var missing = new TreeSet<String>();
        var plan = plannedFlows(result.chain(), definitions, sources, missing);
        result.sourcingSelections().forEach(selection ->
                plan.merge(new Output(selection.item(), "CARGO_RECEIVED"), selection.quantity(), Math::addExact));
        var witness = result.definition().flatMap(OwnedProductionDemand.Definition::materialProgramme).map(ProductionMaterialProgramme::witness);
        var rows = new ArrayList<Map<String,Object>>();
        plan.entrySet().stream().sorted(Comparator.comparing((Map.Entry<Output, Long> entry) -> entry.getKey().item())
                .thenComparing(entry -> entry.getKey().category())).forEach(entry ->
                    rows.add(row("item", entry.getKey().item(), "category", entry.getKey().category(), "type", "FEASIBLE_PLAN", "quantity", entry.getValue())));
        forecast.outlook().ifPresent(outlook -> {
            // These two fields are already expressed in individual units by
            // the actual planner. Preserve zero too, and avoid double counting.
            rows.removeIf(value -> value.get("item").equals("minecraft:wheat") && value.get("category").equals("EXTRACTION")
                    || value.get("item").equals("minecraft:bread") && value.get("category").equals("PRODUCTION_OUTPUT"));
            rows.add(row("item", "minecraft:wheat", "category", "EXTRACTION", "type", "FEASIBLE_PLAN", "quantity", outlook.plannedHarvest()));
            rows.add(row("item", "minecraft:bread", "category", "PRODUCTION_OUTPUT", "type", "FEASIBLE_PLAN", "quantity", outlook.plannedBake()));
            rows.add(row("item", "minecraft:bread", "category", "MEAL", "type", "NEED", "quantity", outlook.householdNeed()));
        });
        forecast.sourceCapacity().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                rows.add(exportableOutput(entry.getKey(), entry.getValue())));
        witness.ifPresent(evidence -> sharedMaterialDeliveries(evidence).forEach((item, quantity) ->
                rows.add(row("item", item, "category", "LOCAL_SUPPLY", "type", "SHARED_STOCK_DELIVERY_REQUIREMENT", "quantity", quantity))));
        var versions = row("stock", input.stock().revision(), "household", input.activities().revision(), "economy", input.economy().revision(),
                "field", input.field().map(CultivationOwnerState::revision).orElse(-1L),
                "forest", input.forest().map(ForestryOwnerState::revision).orElse(-1L),
                "mine", input.mining().map(ExtractionOwnerState::revision).orElse(-1L),
                "stations", input.stations().stream().map(station -> row("id", station.station().id().value(), "revision", station.revision())).toList(),
                "equipment", input.equipment().stream().map(FrontierV3ForecastEvidence::equipmentFact).toList());
        var commitments = result.definition().map(OwnedProductionDemand.Definition::commitments)
                .map(value -> row("inputs", value.inputs(), "workerTicks", value.workerTicks(),
                        "absences", value.absences(), "loading", value.loading())).orElse(null);
        return row("evidenceSchema", 3, "asOfTick", forecast.asOfTick(), "endTick", forecast.validUntilTick(),
                "basis", versions, "rows", rows, "missingProcesses", missing, "pending", forecast.pendingAssessments(),
                "living", input.living().size(), "permissions", permissionFacts(input.economy().permissions()),
                "mealBlocked", input.mealBlocked().stream().map(SubjectId::value).sorted().toList(),
                "incoming", input.incoming(), "blocked", result.blocked(), "demand", result.rawShortfalls(),
                "outlook", forecast.outlook().orElse(null), "localSupplyWitness", witness.isPresent(),
                "commitments", commitments, "materialBalance", witness.map(ProductionMaterialWitness::balance).orElse(null),
                "advisoryServices", result.chain().stream().filter(step -> step.product().startsWith("service:"))
                        .map(step -> row("process", step.process(), "service", step.product(), "batches", step.batches())).toList());
    }

    /** Key-set views of immutable maps are not reliably serialized by Gson. */
    static Map<String, List<String>> permissionFacts(ResidentWorkPermissions permissions) {
        var facts = new TreeMap<String, List<String>>();
        permissions.workers().forEach((kind, workers) ->
                facts.put(kind.name(), workers.stream().map(SubjectId::value).sorted().toList()));
        return facts;
    }

    static Map<String, Object> equipmentFact(ExactEquipmentState state) {
        var item = state.lastItem();
        var custody = item.custody();
        var holder = switch (custody) {
            case InventoryCustody.Actor actor -> actor.actorId().value();
            case InventoryCustody.ContainerSlot slot -> slot.containerId().value();
            case InventoryCustody.Cargo cargo -> cargo.cargoId().value();
            case InventoryCustody.Player ignored -> "";
            case InventoryCustody.WorldCarrier ignored -> "";
        };
        return row("id", state.owner().subject().value(), "revision", state.revision(),
                "item", item.itemKind(), "remaining", item.condition().remaining(),
                "retired", state.retired(), "usable", !state.retired() && item.condition().usable(),
                "reserved", state.reservation().isPresent(),
                "custody", custody.getClass().getSimpleName(), "holder", holder);
    }


    static Map<Output, Long> plannedFlows(List<ProductionChainAllocation.PlannedProcess> chain,
            Map<String, SupplyPlanner.Process> definitions, Set<String> sources, Set<String> missing) {
        var plan = new HashMap<Output, Long>();
        for (var step : chain) {
            var process = definitions.get(step.process());
            if (process == null) { missing.add(step.process()); continue; }
            boolean source = sources.contains(step.process());
            // A repair service may consume materials but does not manufacture
            // a new tool. Its exact equipment receipt is a different measure.
            if (!step.product().startsWith("service:"))
                plan.merge(new Output(step.product(), source ? "EXTRACTION" : "PRODUCTION_OUTPUT"),
                        Math.multiplyExact(step.batches(), process.outputPerBatch()), Math::addExact);
            if (!source) {
                step.inputs().forEach((item, quantity) -> {
                    if (!item.startsWith("service:")) plan.merge(new Output(item, "PRODUCTION_INPUT"), quantity, Math::addExact);
                });
                step.fuels().forEach((item, quantity) ->
                        plan.merge(new Output(item, "FUEL"), quantity, Math::addExact));
            }
        }
        return plan;
    }

    /** The witness binds shared warehouse material to a concrete station
     * requirement. Material already in the station or a merely expected
     * external arrival is not a new local supply assignment. */
    static Map<String, Long> sharedMaterialDeliveries(ProductionMaterialWitness witness) {
        var result = new TreeMap<String, Long>();
        for (var transfer : witness.transfers()) {
            var supply = witness.supplies().get(transfer.source());
            var requirement = witness.requirements().get(transfer.consumer());
            if (supply.origin() == ProductionMaterialWitness.Origin.STOCK && requirement.scope().isPresent()
                    && requirement.use() != ProductionMaterialWitness.Use.CONSUMER)
                result.merge(supply.item(), transfer.quantity(), Math::addExact);
        }
        return result;
    }

    /** The portfolio tests each additional exportable product independently,
     * after reserving domestic needs. It is neither gross extraction nor a
     * prediction of sales from both newly produced and opening stock. */
    static Map<String, Object> exportableOutput(String item, int quantity) {
        return row("item", item, "category", "CARGO_EXPORT", "type", "EXPORTABLE_NEW_OUTPUT_CAPACITY", "quantity", quantity);
    }
}
