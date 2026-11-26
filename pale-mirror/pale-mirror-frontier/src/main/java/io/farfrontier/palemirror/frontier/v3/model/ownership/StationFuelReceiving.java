package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Producer-owned capacity wait; this grants no stock access or physical write. */
public final class StationFuelReceiving {
    private StationFuelReceiving() { }
    public record Plan(Optional<ProductionOperation.Id> operation, boolean transformed, Optional<io.farfrontier.palemirror.frontier.v3.api.SubjectId> supply) {
        public Plan { Objects.requireNonNull(operation); Objects.requireNonNull(supply); }
        public static Plan read(ProductionStationOwnerState station) {
            return new Plan(station.machine().operation().map(ProductionOperation::id), station.machine().operation().filter(ProductionOperation::transformed).isPresent(),
                    station.supply().map(StationSupplyOrder::output));
        }
    }
    public record Requirement(Plan plan, long requiredHeat) {
        public Requirement { Objects.requireNonNull(plan); if (requiredHeat < 0) throw new IllegalArgumentException("invalid producer fuel requirement"); }
    }
    public enum Decision { ORDINARY, WAIT_FOR_CAPACITY, SELECT_STORAGE }

    public static Decision decide(ProductionStationOwnerState station, FungibleResourceLedger stock,
            ActorContainerItemOrder delivery, Optional<Requirement> requirement, ProductionCatalog catalog, long tick) {
        if (delivery.direction() != ActorContainerItemOrder.Direction.PLACE || !(delivery.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port)
                || port.port() != ActorContainerItemOrder.StationPort.FUEL || !port.spec().equals(station.station())
                || catalog.fuels().stream().noneMatch(fuel -> fuel.itemKind().equals(delivery.portion().itemKind()))) return Decision.ORDINARY;
        var account = stock.accounts().get(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL)));
        if (account == null) return Decision.ORDINARY;
        var kinds = new HashSet<String>();
        long backed = station.machine().burnRemaining(tick);
        for (var id : account.lotQuantities().keySet()) {
            var lot = stock.lots().get(id);
            if (!lot.economicOwnerId().equals(station.home()) || catalog.fuels().stream().noneMatch(fuel -> fuel.itemKind().equals(lot.itemKind())))
                return Decision.ORDINARY;
            kinds.add(lot.itemKind());
            backed = Math.addExact(backed, Math.multiplyExact(account.lotQuantities().get(id), catalog.requireFuel(lot.itemKind()).burnTicks()));
        }
        if (kinds.size() != 1 || kinds.contains(delivery.portion().itemKind())) return Decision.ORDINARY;

        var current = requirement.filter(value -> value.plan().equals(Plan.read(station)));
        var operation = station.machine().operation().filter(value -> !value.transformed()).orElse(null);
        boolean canConsume;
        if (operation != null) {
            canConsume = !operation.complete() && operation.materialsPresent(stock) && catalog.require(operation.recipeId()).requiresCombustion();
        } else {
            // A supplied successor must be able to consume the old fuel with
            // its present inputs. Another delivery cannot be the prerequisite
            // for releasing the courier already occupying this delivery slot.
            canConsume = station.pending().isEmpty() && station.supply().filter(order -> order.maintenance().isEmpty())
                    .filter(order -> {
                        var recipe = catalog.require(order.recipe());
                        return recipe.requiresCombustion() && order.readyBatch(recipe, stock, station.station(), station.home())
                                .filter(batch -> batch.batches() == order.batches()).isPresent();
                    }).isPresent();
        }
        long availableHeat = backed;
        boolean exhaustsOldFuel = current.map(value -> value.requiredHeat() > availableHeat).orElse(true);
        return canConsume && account.claimQuantities().isEmpty() && exhaustsOldFuel
                ? Decision.WAIT_FOR_CAPACITY : Decision.SELECT_STORAGE;
    }
}
