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
    public record Requirement(Plan plan, long requiredHeat, long successorHeat) {
        public Requirement { Objects.requireNonNull(plan); if (successorHeat < 0 || requiredHeat < successorHeat) throw new IllegalArgumentException("invalid producer fuel requirement"); }
    }
    public static boolean pending(ProductionStationOwnerState station, FungibleResourceLedger stock,
            ActorContainerItemOrder delivery, Optional<Requirement> requirement, ProductionCatalog catalog, long tick) {
        if (delivery.direction() != ActorContainerItemOrder.Direction.PLACE || !(delivery.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port)
                || port.port() != ActorContainerItemOrder.StationPort.FUEL || !port.spec().equals(station.station())
                || catalog.fuels().stream().noneMatch(fuel -> fuel.itemKind().equals(delivery.portion().itemKind()))) return false;
        var current = requirement.filter(value -> value.plan().equals(Plan.read(station)));
        boolean consuming = station.machine().operation().filter(operation -> !operation.transformed()
                && catalog.require(operation.recipeId()).requiresCombustion()).isPresent()
                || station.supply().filter(order -> catalog.require(order.recipe()).requiresCombustion()).isPresent();
        if (!consuming && current.map(value -> value.successorHeat() == 0).orElse(true)
                || current.map(value -> value.requiredHeat() == 0).orElse(false)) return false;
        var account = stock.accounts().get(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL)));
        if (account == null) return false;
        var kinds = new HashSet<String>(); long backed = station.machine().burnRemaining(tick);
        for (var id : account.lotQuantities().keySet()) {
            var lot = stock.lots().get(id);
            if (!lot.economicOwnerId().equals(station.home()) || catalog.fuels().stream().noneMatch(fuel -> fuel.itemKind().equals(lot.itemKind()))) return false;
            kinds.add(lot.itemKind());
            backed = Math.addExact(backed, Math.multiplyExact(account.lotQuantities().get(id), catalog.requireFuel(lot.itemKind()).burnTicks()));
        }
        long availableHeat = backed;
        return current.map(value -> value.requiredHeat() > availableHeat).orElse(true)
                && kinds.size() == 1 && !kinds.contains(delivery.portion().itemKind());
    }
}
