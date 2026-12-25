package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** One station-owned material consequence, independent of native representation.
 * The resource ingress validates the recipe against its registered catalog; this
 * value retains the exact finite input and station operation across delivery. */
public sealed interface StationStockUse permits StationStockUse.Fuel, StationStockUse.Recipe, StationStockUse.Manufacture, StationStockUse.Repair {
    CanonicalOwnerId producer();
    ProductionStationSpec station();
    CustodyAccount expected();
    Map<SubjectId,Integer> lots();
    Set<SubjectId> accounts();
    void validate(ProductionCatalog recipes, WorkCatalog work, FungibleResourceLedger resources);
    FungibleResourceLedger apply(CanonicalOwnerId stock, FungibleResourceLedger resources);

    record Fuel(CanonicalOwnerId producer, ProductionStationSpec station, CustodyAccount expected,
            ProductionStationFuelBurn burn, Optional<OwnerIntentReference> intent) implements StationStockUse {
        public Fuel(CanonicalOwnerId producer, ProductionStationSpec station, CustodyAccount expected, ProductionStationFuelBurn burn) {
            this(producer, station, expected, burn, Optional.empty());
        }
        public Fuel {
            Objects.requireNonNull(intent);
            if (intent.filter(value -> !value.owner().equals(producer)).isPresent()) throw new IllegalArgumentException("fuel changed its consuming owner");
            declaration(producer, station, expected, ActorContainerItemOrder.StationPort.FUEL);
            Objects.requireNonNull(burn);
            if (!burn.stationId().equals(station.id()) || !burn.containerId().equals(station.containerId()) || !burn.accountId().equals(expected.id()))
                throw new IllegalArgumentException("fuel consequence has another installed station or fuel account");
        }
        @Override public Map<SubjectId,Integer> lots() { return burn.lots(); }
        @Override public Set<SubjectId> accounts() { return Set.of(expected.id()); }
        @Override public void validate(ProductionCatalog recipes, WorkCatalog work, FungibleResourceLedger resources) {
            if (recipes.requireFuel(burn.itemKind()).burnTicks() != burn.durationTicks()
                    || lots().keySet().stream().anyMatch(id -> (resources.lots().get(id) == null || !resources.lots().get(id).itemKind().equals(burn.itemKind()))))
                throw new IllegalArgumentException("fuel consequence differs from its registered fuel definition");
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId stock, FungibleResourceLedger resources) {
            current(this, stock, resources); return resources.destroy(expected.id(), lots(), Map.of());
        }
    }
    record Recipe(CanonicalOwnerId producer, ProductionStationSpec station, CustodyAccount expected,
            ProductionOperation operation, ResourceLot output) implements StationStockUse {
        public Recipe {
            declaration(producer, station, expected, ActorContainerItemOrder.StationPort.INPUT);
            Objects.requireNonNull(operation); Objects.requireNonNull(output);
            if (!operation.stationId().equals(station.id()) || !operation.complete() || operation.transformed()
                    || !(operation.inputCustody() instanceof ProductionOperation.FungibleInput input) || !input.accountId().equals(expected.id()) || !input.claims().isEmpty()
                    || !operation.outputId().equals(output.id()) || operation.outputQuantity() != output.quantity()
                    || !new HashSet<>(output.lineage()).equals(input.lots().keySet())
                    || !(operation.initiator() instanceof ProductionOperation.SettlementInitiator initiator) || !initiator.settlementId().equals(output.economicOwnerId()))
                throw new IllegalArgumentException("recipe consequence lost its completed station operation or exact unclaimed inputs");
        }
        @Override public Map<SubjectId,Integer> lots() { return ((ProductionOperation.FungibleInput) operation.inputCustody()).lots(); }
        public ResourceCustody.Container outputCustody() { return station.custody(ActorContainerItemOrder.StationPort.OUTPUT); }
        public SubjectId outputAccount() { return ContainerResourceAccounts.id(outputCustody()); }
        @Override public Set<SubjectId> accounts() { return Set.of(expected.id(), outputAccount()); }
        @Override public void validate(ProductionCatalog recipes, WorkCatalog work, FungibleResourceLedger resources) {
            var recipe = recipes.require(operation.recipeId()); recipes.requireEquipment(station.equipmentType()).require(recipe);
            if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)) throw new IllegalArgumentException("resource recipe cannot manufacture equipment");
            var kinds = new TreeMap<String,Integer>();
            lots().forEach((id, quantity) -> {
                var lot = resources.lots().get(id); if (lot == null) throw new IllegalArgumentException("recipe lost its retained material lot");
                kinds.merge(lot.itemKind(), quantity, Math::addExact);
            });
            recipe.requireTransformation(station.capability(), kinds, output.itemKind(), output.quantity());
            long required = Math.multiplyExact(work.require(output.itemKind(), WorkOperation.PRODUCE).workUnits(), operation.inputQuantity() / recipe.inputUnitsPerBatch());
            if (operation.progress().orElseThrow().requiredMilliWork() != Math.multiplyExact(required, 1000L))
                throw new IllegalArgumentException("recipe completion differs from the registered work requirement");
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId stock, FungibleResourceLedger resources) {
            current(this, stock, resources);
            if (!output.economicOwnerId().equals(stock.subject())) throw new IllegalArgumentException("station output changed economic title");
            if (StationOutputCapacity.remaining(resources, station, output.economicOwnerId(), output.itemKind()) < output.quantity())
                throw new IllegalArgumentException("station output exceeds its compatible finite slot");
            return resources.transformCold(expected.id(), lots(), Map.of(), output, outputAccount(), outputCustody());
        }
    }
    /** Materials are consumed by the stock owner; the producer retains birth of
     * the exact output in its own state. It is never inserted in a fungible lot. */
    record Manufacture(CanonicalOwnerId producer, ProductionStationSpec station, CustodyAccount expected,
            ProductionOperation operation, ExactItemStack output) implements StationStockUse {
        public Manufacture {
            declaration(producer, station, expected, ActorContainerItemOrder.StationPort.INPUT);
            Objects.requireNonNull(operation); Objects.requireNonNull(output);
            if (!operation.stationId().equals(station.id()) || !operation.complete() || operation.transformed()
                    || !(operation.inputCustody() instanceof ProductionOperation.FungibleInput input) || !input.accountId().equals(expected.id()) || !input.claims().isEmpty()
                    || !operation.outputId().equals(output.id()) || operation.outputQuantity() != 1 || output.count() != 1
                    || !output.custody().equals(new InventoryCustody.ContainerSlot(station.containerId(), station.outputSlot()))
                    || !output.condition().durable() || output.condition().damage() != 0
                    || !(operation.initiator() instanceof ProductionOperation.SettlementInitiator home) || !home.settlementId().equals(output.economicOwnerId()))
                throw new IllegalArgumentException("manufacture lost its completed operation, materials or fresh exact output");
        }
        @Override public Map<SubjectId,Integer> lots() { return ((ProductionOperation.FungibleInput) operation.inputCustody()).lots(); }
        @Override public Set<SubjectId> accounts() { return Set.of(expected.id()); }
        @Override public void validate(ProductionCatalog recipes, WorkCatalog work, FungibleResourceLedger resources) {
            var recipe = recipes.require(operation.recipeId()); recipes.requireEquipment(station.equipmentType()).require(recipe);
            if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Individual)) throw new IllegalArgumentException("manufacture requires an individual recipe");
            var kinds = new TreeMap<String,Integer>();
            lots().forEach((id, quantity) -> {
                var lot = resources.lots().get(id); if (lot == null) throw new IllegalArgumentException("manufacture lost its input lot");
                kinds.merge(lot.itemKind(), quantity, Math::addExact);
            });
            recipe.requireTransformation(station.capability(), kinds, output.itemKind(), 1);
            long required = work.require(output.itemKind(), WorkOperation.PRODUCE).workUnits();
            if (operation.progress().orElseThrow().requiredMilliWork() != Math.multiplyExact(required, 1000L))
                throw new IllegalArgumentException("manufacture completion differs from its registered work");
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId stock, FungibleResourceLedger resources) {
            current(this, stock, resources);
            if (!output.economicOwnerId().equals(stock.subject())) throw new IllegalArgumentException("manufacture changed economic title");
            return resources.destroy(expected.id(), lots(), Map.of());
        }
    }
    /** Consume only the finite repair materials. The existing exact owner
     * retains the target; this operation never creates an equipment owner. */
    record Repair(CanonicalOwnerId producer, ProductionStationSpec station, CustodyAccount expected,
            ProductionOperation operation, EquipmentMaintenance.Prepared maintenance) implements StationStockUse {
        public Repair {
            declaration(producer, station, expected, ActorContainerItemOrder.StationPort.INPUT);
            Objects.requireNonNull(operation); Objects.requireNonNull(maintenance);
            if (!operation.complete() || operation.transformed() || !operation.samePlan(maintenance.completed()) || !station.equals(maintenance.station())
                    || !operation.inputCustody().materials().orElseThrow().accountId().equals(expected.id())
                    || !operation.inputCustody().materials().orElseThrow().claims().isEmpty()
                    || !producer.world().equals(maintenance.target().world())) throw new IllegalArgumentException("repair lost its completed work, source or exact fence");
        }
        @Override public Map<SubjectId, Integer> lots() { return operation.inputCustody().materials().orElseThrow().lots(); }
        @Override public Set<SubjectId> accounts() { return Set.of(expected.id()); }
        @Override public void validate(ProductionCatalog recipes, WorkCatalog work, FungibleResourceLedger resources) {
            var recipe = recipes.require(operation.recipeId()); recipes.requireEquipment(station.equipmentType()).require(recipe);
            if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Repair repair)
                    || !recipe.product().itemKind().equals(maintenance.before().itemKind())
                    || !repair.repaired(maintenance.before().condition()).equals(maintenance.after().condition()))
                throw new IllegalArgumentException("repair result differs from its registered bounded restoration");
            var kinds = new TreeMap<String, Integer>();
            lots().forEach((id, quantity) -> { var lot = resources.lots().get(id); if (lot == null) throw new IllegalArgumentException("repair lost its finite input");
                kinds.merge(lot.itemKind(), quantity, Math::addExact); });
            recipe.requireTransformation(station.capability(), kinds, maintenance.after().itemKind(), 1);
            if (operation.progress().orElseThrow().requiredMilliWork() != Math.multiplyExact(work.require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L))
                throw new IllegalArgumentException("repair did not complete its registered work");
        }
        @Override public FungibleResourceLedger apply(CanonicalOwnerId stock, FungibleResourceLedger resources) {
            current(this, stock, resources);
            if (!maintenance.after().economicOwnerId().equals(stock.subject())) throw new IllegalArgumentException("repair changed economic title");
            return resources.destroy(expected.id(), lots(), Map.of());
        }
    }
    private static void declaration(CanonicalOwnerId producer, ProductionStationSpec station, CustodyAccount expected, ActorContainerItemOrder.StationPort port) {
        Objects.requireNonNull(producer); Objects.requireNonNull(station); Objects.requireNonNull(expected);
        if (producer.kind() != CanonicalOwnerId.Kind.PRODUCTION_STATION || !producer.subject().equals(station.id())
                || !expected.custody().equals(station.custody(port)) || !expected.claimQuantities().isEmpty())
            throw new IllegalArgumentException("station material consequence lacks its explicit producer or unclaimed port");
    }
    private static void current(StationStockUse use, CanonicalOwnerId stock, FungibleResourceLedger resources) {
        if (stock.kind() != CanonicalOwnerId.Kind.RESOURCE_CUSTODY || !stock.world().equals(use.producer().world())
                || !use.expected().equals(resources.accounts().get(use.expected().id()))
                || use.lots().entrySet().stream().anyMatch(entry -> entry.getValue() < 1 || use.expected().lotQuantities().getOrDefault(entry.getKey(), 0) < entry.getValue()
                    || resources.lots().get(entry.getKey()) == null || !resources.lots().get(entry.getKey()).economicOwnerId().equals(stock.subject())))
            throw new IllegalArgumentException("station material use changed its finite source or economic title");
    }
}
