package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import java.util.*;

/** An economic decision shared by independent executors. Quantities here are
 * requirements; only the stock owner can admit assignments against real stock. */
public record SettlementProductionPlan(CanonicalOwnerId owner, long sequence,
        Set<SubjectId> stores, Set<String> managedItems, List<Step> steps, Map<String, Long> shortfalls,
        List<ProductionChainAllocation.PlannedProcess> chain, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan supply, Map<String, Long> targets,
        List<Allocation> allocations, List<ResourceConsumptionCommitment> consumptions, List<EconomicCoverageFloor> minimumUrgent,
        List<SourceProductionRequest> sourceRequests, Optional<ProductionMaterialProgramme> materialProgramme) {
    public SettlementProductionPlan(CanonicalOwnerId owner, long sequence, Set<SubjectId> stores, Set<String> managedItems,
            List<Step> steps, Map<String, Long> shortfalls, List<ProductionChainAllocation.PlannedProcess> chain,
            io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan supply, Map<String, Long> targets,
            List<Allocation> allocations, List<ResourceConsumptionCommitment> consumptions, List<EconomicCoverageFloor> minimumUrgent,
            List<SourceProductionRequest> sourceRequests) {
        this(owner, sequence, stores, managedItems, steps, shortfalls, chain, supply, targets, allocations, consumptions, minimumUrgent, sourceRequests, Optional.empty());
    }
    public SettlementProductionPlan(CanonicalOwnerId owner, long sequence, Set<SubjectId> stores, Set<String> managedItems,
            List<Step> steps, Map<String, Long> shortfalls, List<ProductionChainAllocation.PlannedProcess> chain,
            io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan supply, Map<String, Long> targets,
            List<Allocation> allocations, List<ResourceConsumptionCommitment> consumptions, List<EconomicCoverageFloor> minimumUrgent) {
        this(owner, sequence, stores, managedItems, steps, shortfalls, chain, supply, targets, allocations, consumptions, minimumUrgent, List.of());
    }
    public SettlementProductionPlan(CanonicalOwnerId owner, long sequence, Set<SubjectId> stores, Set<String> managedItems,
            List<Step> steps, Map<String, Long> shortfalls, List<ProductionChainAllocation.PlannedProcess> chain,
            io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan supply, Map<String, Long> targets,
            List<Allocation> allocations, List<ResourceConsumptionCommitment> consumptions) {
        this(owner, sequence, stores, managedItems, steps, shortfalls, chain, supply, targets, allocations, consumptions, List.of());
    }
    public SettlementProductionPlan(CanonicalOwnerId owner, long sequence, Set<SubjectId> stores,
            Set<String> managedItems, List<Step> steps, Map<String, Long> shortfalls,
            List<ProductionChainAllocation.PlannedProcess> chain,
            io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan supply,
            Map<String, Long> targets, List<Allocation> allocations) {
        this(owner, sequence, stores, managedItems, steps, shortfalls, chain, supply, targets, allocations, List.of());
    }
    public enum Phase { SUPPLY, WORK, DISPATCH, RESTOCK }
    /** One indivisible group of target quantities at a producer's ports.
     * An empty required group authorizes preparation after the earlier groups for that step. */
    public record Allocation(SubjectId step, boolean required, Map<String, Long> materials, Map<String, Long> fuel,
            int operationBatches, Map<String, Integer> operationMaterials) {
        public Allocation(SubjectId step, boolean required, Map<String, Long> materials, Map<String, Long> fuel) {
            this(step, required, materials, fuel, 0, Map.of());
        }
        public Allocation {
            Objects.requireNonNull(step);
            materials = Map.copyOf(materials);
            fuel = Map.copyOf(fuel);
            operationMaterials = Map.copyOf(operationMaterials);
            // Two assigned fuel tranches may be carried independently; the
            // material/physical owner still permits only one kind in a port.
            if (materials.size() > 256 || fuel.size() > 2 || materials.isEmpty() && fuel.isEmpty() && !required
                    || materials.values().stream().anyMatch(count -> count < 1)
                    || fuel.values().stream().anyMatch(count -> count < 1 || count > 64)
                    || operationBatches < 0 || operationBatches > 64 || operationBatches > 0 && (!required || !materials.isEmpty() || !fuel.isEmpty() || operationMaterials.isEmpty())
                    || operationBatches == 0 && !operationMaterials.isEmpty() || operationMaterials.size() > 256
                    || operationMaterials.values().stream().anyMatch(count -> count < 1 || count > 64))
                throw new IllegalArgumentException("invalid economic allocation group");
        }
        boolean authorizesPreparation() { return materials.isEmpty() && fuel.isEmpty(); }
        boolean matches(Step operation) {
            return operation.phase() != Phase.DISPATCH && step.equals(operation.id())
                    && (!authorizesPreparation() || operation.phase() == Phase.SUPPLY && operation.preparation().isPresent())
                    && materials.entrySet().stream().allMatch(entry -> entry.getValue() <= operation.materials().getOrDefault(entry.getKey(), 0))
                    && (fuel.isEmpty() || operation.fuelPort().isPresent() && operation.fuels().keySet().containsAll(fuel.keySet()))
                    && operationMaterials.entrySet().stream().allMatch(entry -> entry.getValue() <= operation.preparation()
                            .map(order -> order.materials().getOrDefault(entry.getKey(), 0)).orElse(0));
        }
    }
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
        Objects.requireNonNull(materialProgramme);
        if (materialProgramme.filter(value -> !value.stockOwner().world().equals(owner.world())
                || !value.stockOwner().subject().equals(owner.subject())).isPresent()) throw new IllegalArgumentException("foreign material programme");
        sourceRequests = List.copyOf(sourceRequests); minimumUrgent = List.copyOf(minimumUrgent);
        consumptions = List.copyOf(consumptions);
        targets = Map.copyOf(targets); Objects.requireNonNull(supply); Objects.requireNonNull(owner); stores = Set.copyOf(stores); managedItems = Set.copyOf(managedItems); steps = List.copyOf(steps); shortfalls =
            Map.copyOf(shortfalls); chain = List.copyOf(chain); allocations = List.copyOf(allocations);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || sequence < 1 || steps.size() > 4096 || managedItems.size() > 256 || stores.size() > 4096
                || targets.size() > 256 || targets.values().stream().anyMatch(value -> value < 0) || chain.size() > 256 || shortfalls.size() > 256 || shortfalls.values().stream().anyMatch(value -> value < 0)
                || steps.stream().map(Step::id).distinct().count() != steps.size()
                || steps.stream().anyMatch(step -> !step.producer().world().equals(owner.world())))
            throw new IllegalArgumentException("invalid settlement production decision");
        if (consumptions.size() > 256 || consumptions.stream().map(ResourceConsumptionCommitment::id).distinct().count() != consumptions.size()
                || consumptions.stream().map(ResourceConsumptionCommitment::consumer).distinct().count() != consumptions.size()
                || consumptions.stream().anyMatch(value -> !value.consumer().world().equals(owner.world())))
            throw new IllegalArgumentException("consumption commitments lost their unique current consumer");
        if (sourceRequests.size() > 256 || sourceRequests.stream().map(SourceProductionRequest::id).distinct().count() != sourceRequests.size()
                || sourceRequests.stream().anyMatch(request -> !request.witness().producer().world().equals(owner.world())
                        || !request.witness().producer().subject().equals(owner.subject())))
            throw new IllegalArgumentException("selected source requests lost their economic owner");
        var byId = new HashMap<SubjectId, Step>(); steps.forEach(step -> byId.put(step.id(), step));
        for (var allocation : allocations) {
            var operation = byId.get(allocation.step());
            if (operation == null || !allocation.matches(operation) || !managedItems.containsAll(allocation.materials().keySet())
                    || !managedItems.containsAll(allocation.fuel().keySet()))
                throw new IllegalArgumentException("economic allocation has no matching managed step: " + allocation + " for " + operation);
        }
        if (allocations.size() > 8192) throw new IllegalArgumentException("too many economic allocation groups");
    }
    public Optional<Step> step(CanonicalOwnerId producer) {
        return steps.stream().filter(step -> step.producer().equals(producer)
                && step.phase() != Phase.DISPATCH && step.phase() != Phase.RESTOCK).findFirst();
    }
    boolean authorizesPreparation(StationSupplyOrder order) {
        return step(order.producer()).flatMap(Step::preparation).filter(order::equals).isPresent()
                && allocations.stream().anyMatch(group -> group.step().equals(order.output()) && group.authorizesPreparation());
    }
    /** The stock owner's admitted first operation, not the staged order's
     * potentially larger horizon quantity. No second execution allowance. */
    public Optional<Allocation> operationAdmission(StationSupplyOrder order) {
        if (step(order.producer()).flatMap(Step::preparation).filter(order::equals).isEmpty()) return Optional.empty();
        return allocations.stream().filter(group -> group.step().equals(order.output()) && group.authorizesPreparation() && group.operationBatches() > 0)
                .min(Comparator.comparingInt(Allocation::operationBatches));
    }
    public boolean sameDecision(SettlementProductionPlan other) {
        return sameDecisionExceptSteps(other) && steps.equals(other.steps);
    }
    /** Continuing existing work publishes changed input authority, not the
     * passage of burn time. Resource grants, raw needs and step transitions
     * remain significant even when no new recipe is admitted. */
    public boolean sameSupplyDecision(SettlementProductionPlan other) {
        if (!sameDecisionExceptSteps(other) || !minimumUrgent.equals(other.minimumUrgent) || steps.size() != other.steps.size()) return false;
        for (int index = 0; index < steps.size(); index++) {
            var a = steps.get(index); var b = other.steps.get(index);
            if (!a.id().equals(b.id()) || !a.producer().equals(b.producer()) || !a.recipe().equals(b.recipe()) || a.phase() != b.phase()
                    || !a.input().equals(b.input()) || !a.fuelPort().equals(b.fuelPort()) || !a.materials().equals(b.materials())
                    || !a.preparation().equals(b.preparation()) || !a.fuels().equals(b.fuels()) || !a.preferredFuel().equals(b.preferredFuel())
                    || !a.dependencies().equals(b.dependencies())) return false;
        }
        return true;
    }
    private boolean sameDecisionExceptSteps(SettlementProductionPlan other) {
        return owner.equals(other.owner) && stores.equals(other.stores) && managedItems.equals(other.managedItems)
                && shortfalls.equals(other.shortfalls) && chain.equals(other.chain) && supply.equals(other.supply) && targets.equals(other.targets)
                && allocations.equals(other.allocations) && consumptions.equals(other.consumptions) && sourceRequests.equals(other.sourceRequests) && materialProgramme.equals(other.materialProgramme);
    }
}
