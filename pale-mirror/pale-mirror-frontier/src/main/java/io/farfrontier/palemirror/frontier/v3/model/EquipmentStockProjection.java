package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Read-only equipment coverage includes retained production promises exactly once. Inventory owns reality. */
public final class EquipmentStockProjection {
    private static final ImmutableKeyedInputView<SubjectId, List<Unit>> UNITS = new ImmutableKeyedInputView<>(256);
    private static final ImmutableKeyedInputView<SubjectId, List<Deficit>> DEFICITS = new ImmutableKeyedInputView<>(256);
    private static final ImmutableKeyedInputView<SubjectId, Set<SubjectId>> RETAINED = new ImmutableKeyedInputView<>(256);
    public record Unit(SubjectId id, String kind, ItemCondition condition, Optional<SubjectId> assignedWorker) {
        public Unit(SubjectId id, String kind, ItemCondition condition) { this(id, kind, condition, Optional.empty()); }
        public Unit { Objects.requireNonNull(assignedWorker); }
        public Unit(ExactItemStack item) {
            this(item.id(), item.itemKind(), item.condition(), item.custody() instanceof InventoryCustody.Actor holder
                    ? Optional.of(holder.actorId()) : Optional.empty());
        }
    }
    public record Deficit(EquipmentDemand demand, int missingUnits, long missingWear) {
        public boolean immediate() { return missingUnits > 0; }
    }
    public static List<Unit> units(FrontierWorldState state, SubjectId home) {
        return UNITS.get(state.bootstrap(), home, List.of(state.inventory().items(), state.inventory().containers(),
                state.inventory().surfaces(), state.humanPopulation().residents(),
                ActorIdentityDeclarations.lifeStatuses(state.bootstrap(), state.actorLocations()),
                state.companies().goodsTrade().contracts(), state.productionJobs(), state.shipments().shipments()),
                () -> projectUnits(state, home));
    }
    private static List<Unit> projectUnits(FrontierWorldState state, SubjectId home) {
        var units = new TreeMap<SubjectId, Unit>(); var catalog = state.bootstrap().ruleset().tools();
        var sold = state.companies().goodsTrade().contracts().values().stream()
                .filter(c -> !c.terminal() && c.seller().id().equals(home))
                .flatMap(c -> c.individualAllocations().values().stream()).map(IndividualResourceAllocation::itemId)
                .collect(java.util.stream.Collectors.toSet());
        for (var item : ExactItemReadIndex.owned(state.inventory(), home)) {
            if (!item.economicOwnerId().equals(home) || sold.contains(item.id()) || catalog.find(item.itemKind()).isEmpty()) continue;
            boolean available = switch (item.custody()) {
                case InventoryCustody.ContainerSlot slot -> {
                    var record = state.inventory().containers().get(slot.containerId());
                    yield record != null && record.ownerId().equals(home)
                            && state.inventory().surfaces().get(record.id()).status() != ContainerSurfaceStatus.RETIRED
                            && state.inventory().surfaces().get(record.id()).status() != ContainerSurfaceStatus.CONFLICT;
                }
                case InventoryCustody.Actor actor -> state.humanPopulation().residents().containsKey(actor.actorId())
                        && state.humanPopulation().resident(actor.actorId()).settlementId().equals(home)
                        && state.actorLocations().get(actor.actorId()).condition().status() == ActorLifeStatus.ALIVE;
                default -> false;
            };
            if (available) units.put(item.id(), new Unit(item));
        }
        for (var job : state.productionJobs().values()) {
            if (!job.rights().resourceOwner().id().equals(home) || job.stationWork().isEmpty()
                    || job.stationWork().orElseThrow().phase() == StationWorkState.Phase.DELIVERED) continue;
            var definition = catalog.find(job.outputItemKind()); if (definition.isEmpty()) continue;
            var recipe = state.bootstrap().ruleset().production().require(job.stationWork().orElseThrow().recipeId());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Repair repair) {
                var item = state.inventory().items().get(job.outputItemId());
                if (item != null) units.put(item.id(), new Unit(item.id(), item.itemKind(), StationWorkCargo.output(job)
                        ? item.condition() : item.condition().restore(Math.min(item.condition().damage(), repair.restoredDurability()))));
            } else if (recipe.outcome() instanceof ProductionRecipeOutcome.Individual)
                units.put(job.outputItemId(), new Unit(job.outputItemId(), job.outputItemKind(), definition.orElseThrow().pristine()));
        }
        for (var contract : state.companies().goodsTrade().contracts().values()) {
            if (contract.terminal() || !contract.buyer().id().equals(home)) continue;
            for (var allocation : contract.individualAllocations().values())
                if (catalog.find(allocation.itemKind()).isPresent()) units.put(allocation.itemId(),
                        new Unit(allocation.itemId(), allocation.itemKind(), allocation.condition()));
        }
        for (var shipment : state.shipments().shipments().values()) {
            if (shipment.authorization().kind() != ResourceClaimDelegation.Kind.OWNED_GOODS_SHIPMENT
                    || !(shipment.cargo() instanceof ShipmentCargo.Individual item) || !item.ownerId().equals(home)
                    || shipment.terminal() && shipment.reception().isEmpty() || catalog.find(item.itemKind()).isEmpty()) continue;
            units.put(item.itemId(), new Unit(item.itemId(), item.itemKind(), item.condition()));
        }
        return List.copyOf(units.values());
    }
    /** Select the actual productive units to retain. Market quality and storage filtering remain in the trade adapter. */
    public static Set<SubjectId> retainedItems(FrontierWorldState state, SubjectId home) {
        var demands = EquipmentDemandComposition.read(state, home);
        var owned = ExactItemReadIndex.owned(state.inventory(), home);
        return RETAINED.get(state.bootstrap(), home, List.of(owned, state.inventory().containers(),
                state.inventory().surfaces(), state.humanPopulation().residents(),
                ActorIdentityDeclarations.lifeStatuses(state.bootstrap(), state.actorLocations()), demands),
                () -> projectRetained(state, home, demands, owned));
    }
    private static Set<SubjectId> projectRetained(FrontierWorldState state, SubjectId home, List<EquipmentDemand> demands,
            List<ExactItemStack> owned) {
        var retained = new HashSet<SubjectId>(); var catalog = state.bootstrap().ruleset().tools();
        var units = owned.stream()
                .filter(item -> item.economicOwnerId().equals(home) && catalog.find(item.itemKind()).isPresent())
                .filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot slot
                        && state.inventory().containers().get(slot.containerId()).ownerId().equals(home)
                        && state.inventory().surfaces().get(slot.containerId()).status() != ContainerSurfaceStatus.RETIRED
                        && state.inventory().surfaces().get(slot.containerId()).status() != ContainerSurfaceStatus.CONFLICT
                        || item.custody() instanceof InventoryCustody.Actor actor && state.humanPopulation().residents().containsKey(actor.actorId())
                            && state.humanPopulation().resident(actor.actorId()).settlementId().equals(home)
                            && state.actorLocations().get(actor.actorId()).condition().status() == ActorLifeStatus.ALIVE)
                .map(Unit::new).sorted(Comparator
                .comparing((Unit unit) -> state.inventory().items().containsKey(unit.id())
                        && state.inventory().items().get(unit.id()).custody() instanceof InventoryCustody.ContainerSlot)
                .thenComparing(Comparator.comparingInt((Unit unit) -> unit.condition().remaining()).reversed())
                .thenComparing(Unit::id)).toList();
        for (var demand : demands) {
            int count = 0; long wear = 0;
            var workers = new HashSet<SubjectId>();
            for (var unit : units) {
                if (count >= demand.concurrentUnits() && wear >= demand.plannedWear()) break;
                long usable = demand.usableWear(catalog.require(unit.kind()), unit.condition());
                if (usable == 0 || retained.contains(unit.id())) continue;
                if (wear >= demand.plannedWear() && unit.assignedWorker().filter(workers::contains).isPresent()) continue;
                retained.add(unit.id());
                if (unit.assignedWorker().map(workers::add).orElse(true)) count++;
                wear = Math.addExact(wear, usable);
            }
        }
        return Set.copyOf(retained);
    }
    public static List<Deficit> deficits(FrontierWorldState state, SubjectId home) {
        var units = units(state, home); var demands = EquipmentDemandComposition.read(state, home);
        return DEFICITS.get(state.bootstrap(), home, List.of(units, demands), () -> projectDeficits(state, units, demands));
    }
    private static List<Deficit> projectDeficits(FrontierWorldState state, List<Unit> units, List<EquipmentDemand> demands) {
        return deficits(state.bootstrap().ruleset().tools(), units, demands);
    }
    /** Shared finite coverage over explicit owner publications, without aggregate state or inventory mutation. */
    public static List<Deficit> deficits(ToolCatalog catalog, List<Unit> units, List<EquipmentDemand> demands) {
        var used = new HashSet<SubjectId>();
        var result = new ArrayList<Deficit>();
        for (var demand : demands) {
            int count = 0; long wear = 0;
            var workers = new HashSet<SubjectId>();
            for (var unit : units) {
                if (count >= demand.concurrentUnits() && wear >= demand.plannedWear()) break;
                var definition = catalog.require(unit.kind());
                long remaining = demand.usableWear(definition, unit.condition());
                if (remaining == 0 || used.contains(unit.id())) continue;
                if (wear >= demand.plannedWear() && unit.assignedWorker().filter(workers::contains).isPresent()) continue;
                used.add(unit.id());
                if (unit.assignedWorker().map(workers::add).orElse(true)) count++;
                wear = Math.addExact(wear, remaining);
            }
            int missingUnits = Math.max(0, demand.concurrentUnits() - count);
            long missingWear = Math.max(0, demand.plannedWear() - wear);
            if (missingUnits > 0 || missingWear > 0) result.add(new Deficit(demand, missingUnits, missingWear));
        }
        return List.copyOf(result);
    }
    private EquipmentStockProjection() { }
}
