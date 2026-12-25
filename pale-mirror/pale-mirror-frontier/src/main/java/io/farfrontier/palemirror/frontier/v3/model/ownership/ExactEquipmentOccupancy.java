package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation;
import java.util.*;

/** Disposable slot index of a captured exact-custody publication, not permission
 * to move an item. All occupants are retained, including conflicting occupants. */
public final class ExactEquipmentOccupancy {
    private record Key(List<ExactEquipmentState> equipment)
            implements ProductionPlanningContinuation.ValueKey<ExactEquipmentOccupancy> {
        @Override public int hashCode() { return System.identityHashCode(equipment); }
        @Override public boolean equals(Object other) { return other instanceof Key key && equipment == key.equipment; }
    }
    private final Map<InventoryCustody.ContainerSlot, Set<SubjectId>> slots;
    private ExactEquipmentOccupancy(List<ExactEquipmentState> equipment) {
        var occupied = new HashMap<InventoryCustody.ContainerSlot, Set<SubjectId>>();
        for (var state : equipment) state.currentItem().ifPresent(item -> {
            if (item.custody() instanceof InventoryCustody.ContainerSlot slot)
                occupied.computeIfAbsent(slot, ignored -> new HashSet<>()).add(state.owner().subject());
        });
        occupied.replaceAll((slot, occupants) -> Set.copyOf(occupants));
        slots = Map.copyOf(occupied);
    }
    public static boolean availableTo(Collection<ExactEquipmentState> equipment, InventoryCustody.ContainerSlot slot, SubjectId target) {
        if (!ProductionPlanningContinuation.active()) return equipment.stream().noneMatch(state -> !state.owner().subject().equals(target)
                && state.currentItem().filter(item -> item.custody().equals(slot)).isPresent());
        var captured = List.copyOf(equipment);
        return ProductionPlanningContinuation.prepared(new Key(captured), () -> new ExactEquipmentOccupancy(captured)).availableTo(slot, target);
    }
    private boolean availableTo(InventoryCustody.ContainerSlot slot, SubjectId target) {
        var occupants = slots.get(slot);
        return occupants == null || occupants.size() == 1 && occupants.contains(target);
    }
}
