package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A production promise before a worker is hired. Quantities are requirements,
 * never custody or permission to consume a warehouse's stock. */
public record StationSupplyOrder(CanonicalOwnerId producer, long sequence, ProductionRecipe.Id recipe, int batches,
        Map<String, Integer> materials, Optional<ExactItemStack> maintenance, SubjectId output) {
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
    public boolean materialsReady(ResourceStockState stock, ProductionStationSpec station, SubjectId home) {
        var account = ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT));
        return stock.resources().accounts().containsKey(account) && materials.entrySet().stream()
                .allMatch(value -> stock.resources().unclaimedQuantity(account, home, value.getKey()) >= value.getValue());
    }
}
