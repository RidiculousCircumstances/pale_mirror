package io.farfrontier.palemirror.frontier.v3.model.tooling;

import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Minimum usable units plus optional forecast work wear. Neither grants an item or mutates condition. */
public record EquipmentDemand(String pool, List<EquipmentRequirement> requirements, int concurrentUnits,
        Optional<Wear> workWear, Acquisition acquisition, Set<String> capacityConsumers,
        Optional<ActorActivityKind> maintenanceDuringLoan) {
    public enum Acquisition { PRODUCE_OR_BUY, PRODUCE_LOCAL }
    public record Wear(long units, long labourTicksPerUnit) {
        public Wear { if (units < 1 || labourTicksPerUnit < 1) throw new IllegalArgumentException("invalid equipment work forecast"); }
    }
    public EquipmentDemand {
        Objects.requireNonNull(pool); requirements = List.copyOf(requirements);
        Objects.requireNonNull(workWear); Objects.requireNonNull(acquisition); capacityConsumers = Set.copyOf(capacityConsumers);
        Objects.requireNonNull(maintenanceDuringLoan);
        if (pool.isBlank() || requirements.isEmpty() || concurrentUnits < 1)
            throw new IllegalArgumentException("invalid equipment availability demand");
    }
    public EquipmentDemand(String pool, List<EquipmentRequirement> requirements, int concurrentUnits,
            Optional<Wear> workWear, Acquisition acquisition) {
        this(pool, requirements, concurrentUnits, workWear, acquisition, Set.of(), Optional.empty());
    }
    public EquipmentDemand supporting(Set<String> consumers, ActorActivityKind returnsAtBatchBoundary) {
        return new EquipmentDemand(pool, requirements, concurrentUnits, workWear, acquisition, consumers, Optional.of(returnsAtBatchBoundary));
    }
    public EquipmentDemand(String pool, List<ToolRequirement> operations, int units, long wear, long labour) {
        this(pool, operations.stream().map(value -> (EquipmentRequirement) new EquipmentRequirement.Operation(value)).toList(),
                units, Optional.of(new Wear(wear, labour)), Acquisition.PRODUCE_OR_BUY);
    }
    public long plannedWear() { return workWear.map(Wear::units).orElse(0L); }
    public long labourTicksPerWear() { return workWear.map(Wear::labourTicksPerUnit).orElse(0L); }
    /** Stock and orders count tools of the trade. A makeshift substitute may do
     * the work, but it cannot cover this need or take a unit from its own trade. */
    public boolean supports(ToolDefinition definition) {
        return requirements.stream().allMatch(requirement -> requirement.supports(definition)
                && !(requirement instanceof EquipmentRequirement.Operation operation && definition.makeshift(operation.requirement())));
    }
    public long usableWear(ToolDefinition definition, io.farfrontier.palemirror.frontier.v3.model.ItemCondition condition) {
        int minimum = requirements.stream().filter(EquipmentRequirement.Operation.class::isInstance).map(EquipmentRequirement.Operation.class::cast)
                .mapToInt(value -> value.requirement().wear()).max().orElse(1);
        return supports(definition) ? definition.usableWear(condition, minimum) : 0;
    }
}
