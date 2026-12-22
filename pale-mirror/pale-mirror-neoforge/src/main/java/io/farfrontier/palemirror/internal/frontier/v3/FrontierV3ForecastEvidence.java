package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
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
        var plan = new HashMap<Output, Long>();
        var missing = new TreeSet<String>();
        for (var step : result.chain()) {
            var process = definitions.get(step.process());
            if (process == null) { missing.add(step.process()); continue; }
            plan.merge(new Output(step.product(), sources.contains(step.process()) ? "EXTRACTION" : "PRODUCTION_OUTPUT"),
                    Math.multiplyExact(step.batches(), process.outputPerBatch()), Math::addExact);
        }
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
            rows.add(row("item", entry.getKey(), "category", "EXTRACTION", "type", "FEASIBLE_CAPACITY", "quantity", entry.getValue())));
        var versions = row("stock", input.stock().revision(), "household", input.activities().revision(), "economy", input.economy().revision(),
                "field", input.field().map(CultivationOwnerState::revision).orElse(-1L),
                "forest", input.forest().map(ForestryOwnerState::revision).orElse(-1L),
                "mine", input.mining().map(ExtractionOwnerState::revision).orElse(-1L),
                "stations", input.stations().stream().map(station -> row("id", station.station().id().value(), "revision", station.revision())).toList(),
                "equipment", input.equipment().stream().map(item -> row("id", item.owner().subject().value(), "revision", item.revision())).toList());
        return row("asOfTick", forecast.asOfTick(), "endTick", forecast.validUntilTick(),
                "basis", versions, "rows", rows, "missingProcesses", missing, "pending", forecast.pendingAssessments(),
                "living", input.living().size(), "permissions", input.economy().permissions().workers(),
                "incoming", input.incoming(), "blocked", result.blocked(), "demand", result.rawShortfalls(),
                "outlook", forecast.outlook().orElse(null));
    }
}
