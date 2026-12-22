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
    @Test void conditionMetricCountsOnlyWholeOperationsBeyondTheReserve() {
        var tool = new ToolDefinition("test:hoe", Map.of("test:field", 1), 59, 1000, 2);
        var catalog = new ToolCatalog(Map.of(tool.itemKind(), tool));
        for (int remaining : List.of(0, 1, 2, 3, 4, 5, 59)) {
            var item = item(59 - remaining);
            for (int wear : List.of(1, 3)) {
                int expected = Math.max(0, remaining - 2) / wear * wear;
                assertEquals(expected, tool.usableWear(item.condition(), wear));
                var requirement = new ToolRequirement("test:field", 1, wear);
                assertEquals(expected > 0, catalog.serviceable(item, requirement));
                var demand = new EquipmentDemand("field", List.of(requirement), 1, 20, 100);
                assertEquals(expected, demand.usableWear(tool, item.condition()));
            }
        }
    }
    private static ExactItemStack item(int damage) {
        return new ExactItemStack(new SubjectId("item:hoe"), new SubjectId("settlement:1"), "test:hoe", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:test"), 0), new ItemCondition(59, damage));
    }
}
