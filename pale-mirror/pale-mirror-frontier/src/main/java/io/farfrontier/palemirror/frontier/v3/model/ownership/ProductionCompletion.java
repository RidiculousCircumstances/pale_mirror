package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Selected continuation of an existing station identity. This is captured
 * advice; only the station and stock owners can admit or advance the operation. */
public record ProductionCompletion(CanonicalOwnerId producer, ProductionRecipe.Id recipe, SubjectId output,
        Optional<StationSupplyOrder> preparation, Optional<ProductionOperation.Id> operation,
        int outputQuantity, int nextBatches, Map<String, Long> fuels) {
    public ProductionCompletion {
        Objects.requireNonNull(producer); Objects.requireNonNull(recipe); Objects.requireNonNull(output);
        Objects.requireNonNull(preparation); Objects.requireNonNull(operation); fuels = Map.copyOf(fuels);
        if (preparation.isPresent() == operation.isPresent() || outputQuantity < 1 || nextBatches < 1
                || preparation.isPresent() && outputQuantity % nextBatches != 0
                || fuels.values().stream().anyMatch(value -> value < 0)
                || preparation.filter(order -> !order.producer().equals(producer) || !order.recipe().equals(recipe)
                        || !order.output().equals(output) || nextBatches > order.batches()).isPresent())
            throw new IllegalArgumentException("invalid station completion binding");
    }
    public boolean matches(ProductionStationOwnerState station, ResourceStockState stock) {
        if (!producer.equals(station.owner())) return false;
        if (preparation.isPresent()) return StationSupplyPlanning.promisedOrder(station, stock).filter(preparation.orElseThrow()::equals).isPresent();
        return station.machine().operation().filter(value -> value.id().equals(operation.orElseThrow())
                && value.recipeId().equals(recipe) && value.outputId().equals(output)
                && value.outputQuantity() == outputQuantity && !value.transformed()).isPresent();
    }
    /** Binding a supplied prefix consumes the preparation and creates a real
     * operation under the same output identity. Follow that actual handoff. */
    public Optional<ProductionCompletion> current(ProductionStationOwnerState station, ResourceStockState stock) {
        if (preparation.isPresent() && !stock.allocations().retains(producer, output)) return Optional.empty();
        if (matches(station, stock)) {
            if (preparation.isEmpty()) return Optional.of(this);
            int limit = Math.min(nextBatches, stock.allocations().plan().flatMap(plan -> plan.operationAdmission(preparation.orElseThrow()))
                    .map(SettlementProductionPlan.Allocation::operationBatches).orElse(nextBatches));
            return Optional.of(new ProductionCompletion(producer, recipe, output, preparation, operation,
                    Math.multiplyExact(outputQuantity / nextBatches, limit), limit, fuels));
        }
        if (!producer.equals(station.owner()) || preparation.isEmpty()) return Optional.empty();
        return station.machine().operation().filter(value -> !value.transformed() && value.recipeId().equals(recipe)
                && value.outputId().equals(output) && value.outputQuantity() <= outputQuantity
                && value.intent().filter(preparation.orElseThrow().intent()::equals).isPresent())
                .map(value -> new ProductionCompletion(producer, recipe, output, Optional.empty(), Optional.of(value.id()), value.outputQuantity(), 1, fuels));
    }
}
