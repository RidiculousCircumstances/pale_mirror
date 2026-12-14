package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EquipmentAdmissionTest {
    @Test void exactWearAndReserveBoundaryHasTheSameDecisionAndMeasuredRefusal() {
        var catalog = new ToolCatalog(Map.of("test:hoe", new ToolDefinition("test:hoe", Map.of("test:field", 1), 59, 1000, 2)));
        var requirement = new ToolRequirement("test:field", 1, 1);
        var needs = EquipmentRequirements.allOf(Set.of(requirement));
        var worn = item(58); var rejected = needs.admission(catalog, worn);
        assertFalse(rejected.permitted()); assertEquals("MAINTENANCE_RESERVE", rejected.reason());
        assertEquals("1", rejected.facts().get("remaining")); assertEquals("3", rejected.facts().get("minimumRemaining"));
        assertFalse(catalog.serviceable(worn, requirement));
        assertTrue(needs.admission(catalog, item(56)).permitted(), "exactly wear+reserve remains usable");
        var alternatives = EquipmentRequirements.anyOf(Set.of(new ToolRequirement("test:field", 1, 3), requirement));
        assertTrue(alternatives.admission(catalog, item(56)).permitted(), "one failed alternative cannot deny a valid alternative");
        var wrong = needs.admission(new ToolCatalog(Map.of("test:hoe", new ToolDefinition("test:hoe", Map.of("test:mine", 1),59,1000,2))), item(0));
        assertFalse(wrong.permitted()); assertEquals("ABILITY_OR_GRADE", wrong.reason());
    }
    private static ExactItemStack item(int damage) {
        return new ExactItemStack(new SubjectId("item:hoe"), new SubjectId("settlement:1"), "test:hoe", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:test"), 0), new ItemCondition(59, damage));
    }
}
