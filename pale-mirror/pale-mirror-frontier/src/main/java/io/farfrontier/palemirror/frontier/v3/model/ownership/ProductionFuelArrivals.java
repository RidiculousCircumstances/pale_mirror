package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One planning round's finite further heat. These quantities can justify
 * staging other inputs, but never authorize withdrawal or manufacturing. */
final class ProductionFuelArrivals {
    private final Map<String, Long> fuelTicks;
    private final Map<String, Long> quantities = new TreeMap<>();

    private ProductionFuelArrivals(ProductionCatalog catalog) {
        fuelTicks = new HashMap<>();
        catalog.fuels().forEach(fuel -> fuelTicks.put(fuel.itemKind(), fuel.burnTicks()));
    }

    static ProductionFuelArrivals read(ProductionCatalog catalog, ResourceStockState stock,
            Collection<ProductionStationOwnerState> stations, Collection<LogisticsJob> couriers) {
        var arrivals = new ProductionFuelArrivals(catalog);
        var ledger = stock.resources();
        var home = stock.owner().subject();
        for (var station : stations) {
            var source = stock.sources().containers().get(station.station().containerId());
            if (source == null || !source.available()) continue;
            var output = ledger.accounts().get(ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
            if (output != null) output.lotQuantities().keySet().stream().map(id -> ledger.lots().get(id).itemKind()).distinct()
                    .filter(arrivals.fuelTicks::containsKey).forEach(kind -> arrivals.add(kind, ledger.unclaimedQuantity(output.id(), home, kind)));

            var operation = station.machine().operation().filter(value -> !value.transformed()).orElse(null);
            if (operation != null) {
                var recipe = catalog.require(operation.recipeId());
                if (arrivals.fuelTicks.containsKey(recipe.product().itemKind()) && !recipe.requiresCombustion()
                        && recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                        && !ledger.lots().containsKey(operation.outputId()) && operation.materialsPresent(ledger))
                    arrivals.add(recipe.product().itemKind(), operation.outputQuantity());
            }
            if (operation == null) station.supply().filter(stock.allocations()::acceptsPreparation).ifPresent(order -> {
                var recipe = catalog.require(order.recipe());
                if (arrivals.fuelTicks.containsKey(recipe.product().itemKind()) && !recipe.requiresCombustion()
                        && recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)
                    order.readyBatch(recipe, stock, station.station(), home)
                            .ifPresent(batch -> arrivals.add(recipe.product().itemKind(), (long) batch.batches() * recipe.product().quantity()));
            });
        }
        for (var job : couriers) {
            if (job.economicUse().isPresent() || job.phase() != LogisticsJob.Phase.TO_DESTINATION && job.phase() != LogisticsJob.Phase.PLACE
                    || !(job.cargo() instanceof LogisticsJob.Materials cargo)) continue;
            var load = CargoTrip.material(cargo.trip().place());
            if (!(load.destinationCustody() instanceof ResourceCustody.Container container)
                    || !container.section().equals(ContainerSectionId.STOCK)) continue;
            var source = stock.sources().containers().get(container.containerId());
            if (source != null && source.available() && ledger.accounts().containsKey(load.sourceAccountId()))
                arrivals.add(load.itemKind(), Math.min(load.quantity(), ledger.unclaimedQuantity(load.sourceAccountId(), home, load.itemKind())));
        }
        return arrivals;
    }

    private void add(String item, long count) {
        if (count > 0 && fuelTicks.containsKey(item)) quantities.merge(item, count, Math::addExact);
    }

    long availableHeat() {
        return quantities.entrySet().stream().map(entry -> Math.multiplyExact(entry.getValue(), fuelTicks.get(entry.getKey())))
                .sorted(Comparator.reverseOrder()).limit(2).mapToLong(Long::longValue).reduce(0L, Math::addExact);
    }

    boolean canCover(Map<String, Long> fuels, long missing) {
        return !provision(fuels, Optional.empty(), missing).isEmpty();
    }

    void commit(Map<String, Long> fuels, Optional<String> preferred, long missing) {
        var selected = provision(fuels, preferred, missing);
        if (selected.isEmpty()) throw new IllegalArgumentException("future fuel is no longer available");
        selected.forEach((kind, count) -> quantities.merge(kind, -count, Math::addExact));
    }

    private Map<String, Long> provision(Map<String, Long> fuels, Optional<String> preferred, long missing) {
        var candidates = quantities.keySet().stream().filter(kind -> fuels.containsKey(kind) && quantities.get(kind) > 0)
                .sorted(Comparator.comparing((String kind) -> preferred.filter(kind::equals).isEmpty())
                        .thenComparing(Comparator.<String>comparingLong(kind -> Math.multiplyExact(quantities.get(kind), fuels.get(kind))).reversed())
                        .thenComparing(String::compareTo)).toList();
        for (String kind : candidates) {
            long count = Math.ceilDiv(missing, fuels.get(kind));
            if (count <= quantities.get(kind)) return Map.of(kind, count);
        }
        for (String first : candidates) {
            long count = quantities.get(first);
            long left = missing - Math.multiplyExact(count, fuels.get(first));
            for (String second : candidates) {
                if (first.equals(second)) continue;
                long secondCount = Math.ceilDiv(left, fuels.get(second));
                if (secondCount <= quantities.get(second)) return Map.of(first, count, second, secondCount);
            }
        }
        return Map.of();
    }
}
