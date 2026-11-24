package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.CellId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldWorkRulesTest {
    @Test void ripeCropDoesNotExcludeSowingAndChangedDependenciesRetractOnlyTheirCells() {
        var bare = new FieldWorkRules.Cell(new CellId(1), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, true, false, false, true);
        var ripe = new FieldWorkRules.Cell(new CellId(2), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false);
        try (var rules = new FieldWorkRules()) {
            assertEquals(Map.of(bare.id(), FieldWorkRules.Kind.PREPARE_OR_SOW, ripe.id(), FieldWorkRules.Kind.HARVEST),
                    rules.update(List.of(bare, ripe), new FieldWorkRules.HarvestDemand(true), Set.of()));
            assertEquals(Map.of(bare.id(), FieldWorkRules.Kind.PREPARE_OR_SOW),
                    rules.update(List.of(bare, ripe), new FieldWorkRules.HarvestDemand(false), Set.of()));
            assertTrue(rules.update(List.of(bare, ripe), new FieldWorkRules.HarvestDemand(false), Set.of(bare.id())).isEmpty());
            assertEquals(Map.of(bare.id(), FieldWorkRules.Kind.PREPARE_OR_SOW),
                    rules.update(List.of(bare, ripe), new FieldWorkRules.HarvestDemand(false), Set.of()));
            var withdrawn = new FieldWorkRules.Cell(bare.id(), bare.soil(), bare.crop(), bare.accounted(), false, false, false);
            assertTrue(rules.update(List.of(withdrawn, ripe), new FieldWorkRules.HarvestDemand(false), Set.of()).isEmpty());
        }
    }
    @Test void unknownOrInterferedCellsCannotAcquireWorkAndRecoveryRestoresEligibility() {
        var id = new CellId(1);
        try (var rules = new FieldWorkRules()) {
            for (var cell : List.of(
                    new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.UNKNOWN, ResourceFieldCycle.Crop.UNKNOWN, false, false, false, true),
                    new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, false, true, false, true),
                    new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, true, true)))
                assertTrue(rules.update(List.of(cell), new FieldWorkRules.HarvestDemand(true), Set.of()).isEmpty());
            var recovered = new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false);
            assertEquals(Map.of(id, FieldWorkRules.Kind.HARVEST), rules.update(List.of(recovered), new FieldWorkRules.HarvestDemand(true), Set.of()));
            assertTrue(rules.update(List.of(), new FieldWorkRules.HarvestDemand(true), Set.of()).isEmpty());
        }
    }
}
