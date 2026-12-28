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
    /** {@code firstBatchHeat} is what the hearth needs to begin; zero leaves it undeclared, as under older rules. */
    public record Requirement(Plan plan, long requiredHeat, long firstBatchHeat) {
        public Requirement { Objects.requireNonNull(plan); if (requiredHeat < 0 || firstBatchHeat < 0) throw new IllegalArgumentException("invalid producer fuel requirement"); }
        public Requirement(Plan plan, long requiredHeat) { this(plan, requiredHeat, 0); }
        static Requirement read(FrontierRuleset rules, ProductionStationOwnerState station, int speed, long tick) {
            var order = station.supply().orElse(null);
            var recipe = order != null ? rules.production().require(order.recipe()) : station.machine().operation()
                    .filter(operation -> !operation.transformed()).map(operation -> rules.production().require(operation.recipeId())).orElse(null);
            return new Requirement(Plan.read(station), recipe == null ? 0 : ProductionFuelPolicy.requiredBurnTicks(rules.workCatalog(), recipe,
                    station.machine(), order == null ? 1 : order.batches(), speed, tick, 0),
                    recipe == null || order == null || rules.labour().commonWork().isEmpty() ? 0 : ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed));
        }
    }
    /** A fuel port holds one kind. A remainder too small for any batch here, with too little in storage to add to it, keeps
     * every other fuel out for good. It is no heat to plan with; it goes back to storage. */
    static boolean stranded(FrontierRuleset rules, ProductionStationOwnerState station, ResourceStockState stock, String kind, long stored, int speed, long tick) {
        if (station.supply().isPresent() || station.machine().operation().isPresent()) return false;
        var batch = rules.production().recipes().stream().filter(ProductionRecipe::requiresCombustion)
                .filter(recipe -> rules.production().supports(station.station(), recipe))
                .mapToLong(recipe -> ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, Math.max(1, speed))).min();
        return batch.isPresent() && Math.addExact(StationSupplyPlanning.heatAtPort(rules.production(), station, stock, tick),
                Math.multiplyExact(stored, rules.production().requireFuel(kind).burnTicks())) < batch.orElseThrow();
    }
    public enum Decision { ORDINARY, WAIT_FOR_CAPACITY, SELECT_STORAGE }

    public static Decision decide(ProductionStationOwnerState station, FungibleResourceLedger stock,
            ActorContainerItemOrder delivery, Optional<Requirement> requirement, ProductionCatalog catalog, long tick) {
        if (delivery.direction() != ActorContainerItemOrder.Direction.PLACE || !(delivery.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation port)
                || port.port() != ActorContainerItemOrder.StationPort.FUEL || !port.spec().equals(station.station())
                || catalog.fuels().stream().noneMatch(fuel -> fuel.itemKind().equals(delivery.portion().itemKind()))) return Decision.ORDINARY;
        return decide(station, stock, delivery.portion().itemKind(), requirement, catalog, tick, true);
    }
    /** The same question before the fuel is taken. A cargo at the hearth can complete a short batch, a cargo
     * still in the store cannot: a scrap that never burns would keep its courier waiting for ever. */
    public static Decision beforePickup(ProductionStationOwnerState station, FungibleResourceLedger stock,
            ActorContainerItemOrder delivery, Optional<Requirement> requirement, ProductionCatalog catalog, long tick) {
        return decide(station, stock, delivery, requirement, catalog, tick) == Decision.ORDINARY ? Decision.ORDINARY
                : decide(station, stock, delivery.portion().itemKind(), requirement, catalog, tick, false);
    }
    /** A need is published on the same terms its courier meets at the source;
     * otherwise a refused pickup is offered again at once. */
    static Decision decide(ProductionStationOwnerState station, FungibleResourceLedger stock, String kind,
            Optional<Requirement> requirement, ProductionCatalog catalog, long tick) {
        return decide(station, stock, kind, requirement, catalog, tick, false);
    }
    private static Decision decide(ProductionStationOwnerState station, FungibleResourceLedger stock, String kind,
            Optional<Requirement> requirement, ProductionCatalog catalog, long tick, boolean loaded) {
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
        if (kinds.size() != 1 || kinds.contains(kind)) return Decision.ORDINARY;

        var current = requirement.filter(value -> value.plan().equals(Plan.read(station)));
        var operation = station.machine().operation().filter(value -> !value.transformed()).orElse(null);
        boolean canConsume;
        if (operation != null) {
            canConsume = !operation.complete() && operation.materialsPresent(stock) && catalog.require(operation.recipeId()).requiresCombustion();
        } else {
            // A supplied successor must be able to consume the old fuel with
            // its present inputs. Another delivery cannot be the prerequisite
            // for releasing the courier already occupying this delivery slot.
            long heat = backed;
            canConsume = (loaded || current.filter(value -> value.firstBatchHeat() > heat).isEmpty())
                    && station.pending().isEmpty() && station.supply().filter(order -> order.maintenance().isEmpty())
                    .filter(order -> {
                        var recipe = catalog.require(order.recipe());
                        return recipe.requiresCombustion() && order.readyBatch(recipe, stock, station.station(), station.home()).isPresent();
                    }).isPresent();
        }
        long availableHeat = backed;
        boolean exhaustsOldFuel = current.map(value -> value.requiredHeat() > availableHeat).orElse(true);
        return canConsume && account.claimQuantities().isEmpty() && exhaustsOldFuel
                ? Decision.WAIT_FOR_CAPACITY : Decision.SELECT_STORAGE;
    }
}
