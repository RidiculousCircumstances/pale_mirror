package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A production promise before a worker is hired. Quantities are requirements,
 * never custody or permission to consume a warehouse's stock. */
public record StationSupplyOrder(CanonicalOwnerId producer, long sequence, ProductionRecipe.Id recipe, int batches,
        Map<String, Integer> materials, Optional<ExactItemStack> maintenance, SubjectId output) {
    /** Travel changes custody. It cannot refresh an old quotation after work or repair. */
    boolean matchesMaintenance(ExactItemStack actual) {
        return maintenance.filter(expected -> expected.id().equals(actual.id())
                && expected.economicOwnerId().equals(actual.economicOwnerId())
                && expected.itemKind().equals(actual.itemKind()) && expected.condition().equals(actual.condition())).isPresent();
    }

    public OwnerIntentReference intent() { return new OwnerIntentReference(producer, output, sequence); }
    public StationSupplyOrder {
        Objects.requireNonNull(producer); Objects.requireNonNull(recipe); Objects.requireNonNull(output);
        materials = Map.copyOf(materials); Objects.requireNonNull(maintenance);
        if (producer.kind() != CanonicalOwnerId.Kind.PRODUCTION_STATION || sequence < 1 || batches < 1 || batches > 64
                || materials.isEmpty() || materials.size() > 10 || materials.values().stream().anyMatch(value -> value < 1 || value > 64)
                || maintenance.filter(value -> !value.id().equals(output)).isPresent())
            throw new IllegalArgumentException("invalid production supply order");
    }
    public void require(ProductionCatalog catalog, ProductionStationSpec station) {
        var selected = catalog.require(recipe); catalog.requireEquipment(station.equipmentType()).require(selected);
        if (!producer.subject().equals(station.id()) || (selected.outcome() instanceof ProductionRecipeOutcome.Repair) != maintenance.isPresent()
                || selected.allocate(materials, batches).filter(value -> value.quantities().equals(materials)).isEmpty()
                || maintenance.isPresent() && (batches != 1 || station.maintenanceSlot().isEmpty()))
            throw new IllegalArgumentException("supply order differs from its station or recipe");
    }
    public record ReadyBatch(int batches, Map<String, Integer> materials) {
        public ReadyBatch { materials = Map.copyOf(materials); }
    }
    /** A promise is an upper bound, not a demand to idle with usable inputs.
     * Only complete recipe batches already delivered to this input port count.
     * Keep the retained item choices and output identity; do not borrow another
     * order's material or count warehouse/in-transit stock as supplied. */
    public Optional<ReadyBatch> readyBatch(ProductionRecipe definition, ResourceStockState stock, ProductionStationSpec station, SubjectId home) {
        return readyBatch(definition, stock.resources(), station, home);
    }
    Optional<ReadyBatch> readyBatch(ProductionRecipe definition, FungibleResourceLedger stock, ProductionStationSpec station, SubjectId home) {
        return readyBatch(definition, stock, station, home, batches);
    }
    Optional<ReadyBatch> readyBatch(ProductionRecipe definition, FungibleResourceLedger stock, ProductionStationSpec station, SubjectId home, int supportedBatches) {
        if (!recipe.equals(definition.id())) throw new IllegalArgumentException("supply batch has a foreign recipe");
        var account = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT));
        if (!stock.accounts().containsKey(account)) return Optional.empty();
        var actual = new TreeMap<String, Integer>();
        materials.forEach((kind, quantity) -> actual.put(kind, Math.min(quantity, Math.toIntExact(stock.unclaimedQuantity(account, home, kind)))));
        int maximum = Math.min(Math.min(batches, supportedBatches), actual.values().stream().mapToInt(Integer::intValue).sum() / definition.inputUnitsPerBatch());
        if (definition.outcome() instanceof ProductionRecipeOutcome.Fungible)
            maximum = Math.min(maximum, StationOutputCapacity.remaining(stock, station, home, definition.product().itemKind()) / definition.product().quantity());
        else if (stock.accounts().containsKey(ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.OUTPUT))))
            return Optional.empty();
        for (int count = maximum; count > 0; count--) {
            var allocation = definition.allocate(actual, count);
            if (allocation.isPresent()) return Optional.of(new ReadyBatch(count, allocation.orElseThrow().quantities()));
        }
        return Optional.empty();
    }
    /** The owner rechecks the actual finite input separately. A later delivery
     * may enable more batches; that must not invalidate an already prepared
     * smaller operation. */
    public boolean permits(ProductionRecipe definition, ProductionOperation operation, Map<String, Integer> actual) {
        int perBatch = definition.product().quantity();
        int count = operation.outputQuantity() / perBatch;
        return recipe.equals(definition.id()) && recipe.equals(operation.recipeId()) && output.equals(operation.outputId())
                && operation.outputQuantity() % perBatch == 0 && count > 0 && count <= batches
                && operation.inputQuantity() == Math.multiplyExact(definition.inputUnitsPerBatch(), count)
                && actual.entrySet().stream().allMatch(entry -> entry.getValue() > 0 && entry.getValue() <= materials.getOrDefault(entry.getKey(), 0))
                && definition.allocate(actual, count).filter(allocation -> allocation.quantities().equals(actual)).isPresent();
    }
}
