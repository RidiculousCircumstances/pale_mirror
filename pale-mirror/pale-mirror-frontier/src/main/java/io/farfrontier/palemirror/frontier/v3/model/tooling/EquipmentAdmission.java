package io.farfrontier.palemirror.frontier.v3.model.tooling;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import java.util.Map;

/** One predicate result used by work and explanation; contains no item authority. */
public record EquipmentAdmission(boolean permitted, String reason, Map<String, String> facts) {
    private static final EquipmentAdmission PERMITTED = new EquipmentAdmission(true, "SERVICEABLE", Map.of());
    public EquipmentAdmission { facts = Map.copyOf(facts); }
    static EquipmentAdmission allowed() { return PERMITTED; }
    static EquipmentAdmission assess(ToolCatalog catalog, ExactItemStack item, EquipmentRequirement requirement) {
        var definition = catalog.find(item.itemKind()).orElse(null);
        String ability; int grade, wear;
        if (requirement instanceof EquipmentRequirement.Operation op) {
            ability = op.requirement().ability(); grade = op.requirement().minimumGrade(); wear = op.requirement().wear();
        } else {
            var cap = (EquipmentRequirement.Capability) requirement;
            ability = cap.ability(); grade = cap.minimumGrade(); wear = 0;
        }
        String reason = item.count() != 1 ? "ITEM_COUNT" : definition == null ? "UNKNOWN_TOOL_PROFILE"
                : !requirement.supports(definition) ? "ABILITY_OR_GRADE"
                : !item.condition().durable() ? "NOT_DURABLE"
                : item.condition().remaining() < wear ? "WORK_WEAR"
                : item.condition().remaining() < (long) definition.maintenanceReserve() + Math.max(1, wear) ? "MAINTENANCE_RESERVE" : null;
        if (reason == null) return PERMITTED;
        return new EquipmentAdmission(false, reason, Map.of("item", item.itemKind(), "count", "" + item.count(),
                "remaining", "" + item.condition().remaining(), "requiredAbility", ability, "minimumGrade", "" + grade,
                "actualGrade", "" + (definition == null ? -1 : definition.abilities().getOrDefault(ability, -1)),
                "wear", "" + wear, "reserve", "" + (definition == null ? -1 : definition.maintenanceReserve()),
                "minimumRemaining", "" + (definition == null ? -1 : (long) definition.maintenanceReserve() + Math.max(1, wear))));
    }
}
