package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import java.util.*;

/** An economic decision shared by independent executors. Quantities here are
 * requirements; only the stock owner can admit assignments against real stock. */
public record SettlementProductionPlan(CanonicalOwnerId owner, long sequence,
        Set<SubjectId> stores, Set<String> managedItems, List<Step> steps, Map<String, Long> shortfalls,
        List<ProductionChainAllocation.PlannedProcess> chain, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan supply, Map<String, Long> targets) {
    public enum Phase { SUPPLY, WORK, DISPATCH }
    public record Step(SubjectId id, CanonicalOwnerId producer, ProductionRecipe.Id recipe,
            Phase phase, ResourceCustody.Container input, Optional<ResourceCustody.Container> fuelPort,
            Map<String, Integer> materials, Optional<StationSupplyOrder> preparation,
            Map<String, Long> fuels, Optional<String> preferredFuel, long heat, long currentHeat, Map<String, Long> dependencies) {
        public Step {
            Objects.requireNonNull(id); Objects.requireNonNull(producer); Objects.requireNonNull(recipe); Objects.requireNonNull(phase);
            Objects.requireNonNull(input); Objects.requireNonNull(fuelPort);
            materials = Map.copyOf(materials); Objects.requireNonNull(preparation); fuels = Map.copyOf(fuels); Objects.requireNonNull(preferredFuel); dependencies = Map.copyOf(dependencies);
            if (producer.kind() != CanonicalOwnerId.Kind.PRODUCTION_STATION || materials.size() > 256 || fuels.size() > 256
                    || dependencies.size() > 256 || heat < 0 || currentHeat < 0 || currentHeat > heat
                    || materials.values().stream().anyMatch(value -> value < 1)
                    || dependencies.values().stream().anyMatch(value -> value < 1)
                    || fuels.values().stream().anyMatch(value -> value < 1) || preferredFuel.isPresent() && !fuels.containsKey(preferredFuel.orElseThrow())
                    || preparation.filter(order -> !order.producer().equals(producer) || !order.output().equals(id) || !order.recipe().equals(recipe)).isPresent())
                throw new IllegalArgumentException("invalid economic production step");
        }
    }
    public SettlementProductionPlan {
        targets = Map.copyOf(targets); Objects.requireNonNull(supply); Objects.requireNonNull(owner); stores = Set.copyOf(stores); managedItems = Set.copyOf(managedItems); steps = List.copyOf(steps); shortfalls = Map.copyOf(shortfalls); chain = List.copyOf(chain);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || sequence < 1 || steps.size() > 4096 || managedItems.size() > 256 || stores.size() > 4096
                || targets.size() > 256 || targets.values().stream().anyMatch(value -> value < 0) || chain.size() > 256 || shortfalls.size() > 256 || shortfalls.values().stream().anyMatch(value -> value < 0)
                || steps.stream().map(Step::id).distinct().count() != steps.size()
                || steps.stream().anyMatch(step -> !step.producer().world().equals(owner.world())))
            throw new IllegalArgumentException("invalid settlement production decision");
    }
    public Optional<Step> step(CanonicalOwnerId producer) {
        return steps.stream().filter(step -> step.producer().equals(producer) && step.phase() != Phase.DISPATCH).findFirst();
    }
    public boolean sameDecision(SettlementProductionPlan other) {
        return owner.equals(other.owner) && stores.equals(other.stores) && managedItems.equals(other.managedItems)
                && steps.equals(other.steps) && shortfalls.equals(other.shortfalls) && chain.equals(other.chain) && supply.equals(other.supply) && targets.equals(other.targets);
    }
}
