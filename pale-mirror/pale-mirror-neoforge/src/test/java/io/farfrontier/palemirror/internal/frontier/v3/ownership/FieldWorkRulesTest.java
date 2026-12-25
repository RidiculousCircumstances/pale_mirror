package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.CellId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldWorkRulesTest {
    @Test void sustainedDeficitStillResowsEachReachedHarvestedPatchBeforeDrainingAllRipeCrops() {
        var cells = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.Cell>();
        for (int i = 0; i < 3; i++) {
            var at = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(i * 8, 63, 0);
            cells.add(new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.Cell(new CellId(i + 1), at.support().offset(0, 1, 0), at, at));
        }
        var cycle = ResourceFieldCycle.seeded(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("site:continuous-shortage"),
                new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout(1, 4, cells, List.of()), 1);
        for (int i = 0; i < 7; i++) cycle = cycle.advanceGrowthStage();
        var deficit = new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0);
        try (var rules = new FieldWorkRules()) {
            var origin = cells.getFirst().workstation();
            for (int i = 0; i < 2; i++) {
                rules.update(project(cycle), deficit, Set.of());
                var harvest = rules.select(cycle, origin).orElseThrow();
                assertEquals(ResourceFieldCycle.WorkOutcome.HARVESTED, cycle.expectedWorkOutcome(harvest.cellId()));
                origin = cycle.layout().requireCell(harvest.cellId()).workstation();
                cycle = cycle.harvested(harvest.cellId());
                rules.update(project(cycle), deficit, Set.of());
                var renewal = rules.select(cycle, origin).orElseThrow();
                assertEquals(harvest.cellId(), renewal.cellId(), "a continuously empty consumer buffer cannot suppress the just-reached renewal");
                assertEquals(ResourceFieldCycle.WorkOutcome.PLANTED, cycle.expectedWorkOutcome(renewal.cellId()));
                cycle = cycle.planted(renewal.cellId());
                assertEquals(ResourceFieldCycle.Crop.MATURE, cycle.cell(cells.getLast().id()).crop());
            }
        }
    }
    private static List<FieldWorkRules.Cell> project(ResourceFieldCycle cycle) {
        return cycle.layout().cells().stream().map(cell -> {
            var state = cycle.cell(cell.id());
            return new FieldWorkRules.Cell(cell.id(), state.soil(), state.crop(), state.accounted(), state.workAccessBlocked(),
                    cycle.pendingPlayerBreaks().containsKey(cell.id()), cycle.sowing().cells().contains(cell.id()));
        }).toList();
    }
    @Test void realSelectionHarvestsAnUncoveredBatchThenResowsWhileOtherRipeCellsRemain() {
        var origin = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at(0, 63, 0);
        var distant = origin.offset(8, 0, 0);
        var cells = List.of(new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.Cell(new CellId(1), origin.offset(1, 0, 0).support().offset(0, 1, 0), origin.offset(1, 0, 0), origin.offset(1, 0, 0)),
                new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.Cell(new CellId(2), distant.support().offset(0, 1, 0), distant, distant));
        var cycle = ResourceFieldCycle.seeded(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("site:economic-choice"),
                new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout(1, 3, cells, List.of()), 1);
        for (int i = 0; i < 7; i++) cycle = cycle.advanceGrowthStage();
        cycle = cycle.harvested(cells.getFirst().id());
        var projected = List.of(new FieldWorkRules.Cell(cells.getFirst().id(), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, true, false, false, true),
                new FieldWorkRules.Cell(cells.getLast().id(), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false));
        try (var rules = new FieldWorkRules()) {
            rules.update(projected, new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of());
            assertEquals(cells.getLast().id(), rules.select(cycle, origin).orElseThrow().cellId(), "a nearby investment must not hide the current consumer shortage");
            rules.update(projected, new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 30, 0, 0), Set.of());
            var sow = rules.select(cycle, origin).orElseThrow();
            assertEquals(ResourceFieldCycle.WorkOutcome.PLANTED, cycle.expectedWorkOutcome(sow.cellId()));
            cycle = cycle.planted(sow.cellId());
            assertEquals(ResourceFieldCycle.Crop.GROWING, cycle.cell(cells.getFirst().id()).crop());
            assertEquals(ResourceFieldCycle.Crop.MATURE, cycle.cell(cells.getLast().id()).crop());
            rules.update(projected, new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of(cells.getLast().id()));
            assertTrue(rules.select(cycle, origin).isEmpty(), "urgency cannot take another worker's reserved cell or a now-growing plant");
        }
    }
    @Test void currentConsumerCoverageRetractsHarvestPriorityWithoutWithdrawingRipeOrSowingWork() {
        var bare = new FieldWorkRules.Cell(new CellId(1), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, true, false, false, true);
        var ripe = new FieldWorkRules.Cell(new CellId(2), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false);
        try (var rules = new FieldWorkRules()) {
            var eligible = rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of());
            assertEquals(Set.of(bare.id(), ripe.id()), eligible.keySet(), "urgency must not erase admitted sowing");
            assertEquals(Optional.of(FieldWorkRules.Kind.HARVEST), rules.preferred());
            rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(1, 0, 500, 100, 3, 30, 2, 0, 0), Set.of());
            assertEquals(Optional.of(FieldWorkRules.Kind.HARVEST), rules.preferred(), "net missing one still leaves a three-item recipe uncovered at stored two");
            rules.update(List.of(bare, ripe), FieldWorkRules.Demand.from(100, 0, 0, 100,
                    new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedCropDemand.Dispatch(3, 30, 0, 10, 20, 0, 1)), Set.of());
            assertEquals(Optional.of(FieldWorkRules.Kind.HARVEST), rules.preferred(), "departing cargo is a subset of producer cargo, not extra coverage");
            assertEquals(eligible, rules.update(List.of(bare, ripe), FieldWorkRules.Demand.from(100, 0, 0, 100,
                    new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedCropDemand.Dispatch(3, 30, 0, 10, 30, 0, 1)), Set.of()));
            assertTrue(rules.preferred().isEmpty(), "real current stored/departing/carried coverage releases the investment turn before all ripe crops are gone");
            rules.update(List.of(bare, ripe), FieldWorkRules.Demand.from(100, 0, 0, 100,
                    new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedCropDemand.Dispatch(3, 30, 0, 10, 20, 10, 1)), Set.of());
            assertTrue(rules.preferred().isEmpty(), "consumer inputs supplement coverage without subtracting from producer cargo");
            rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(100, 0, 500, 100, 3, 30, 3, 0, 0), Set.of());
            assertTrue(rules.preferred().isEmpty(), "a distant replenishment deadline does not trump spatially useful renewal");
            rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(0, 0, 0, 100, 3, 30, 0, 0, 0), Set.of());
            assertTrue(rules.preferred().isEmpty(), "withdrawn demand retracts the derived priority as well");
        }
    }
    @Test void ripeCropDoesNotExcludeSowingAndChangedDependenciesRetractOnlyTheirCells() {
        var bare = new FieldWorkRules.Cell(new CellId(1), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, true, false, false, true);
        var ripe = new FieldWorkRules.Cell(new CellId(2), ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false);
        try (var rules = new FieldWorkRules()) {
            assertEquals(Map.of(bare.id(), FieldWorkRules.Kind.PREPARE_OR_SOW, ripe.id(), FieldWorkRules.Kind.HARVEST),
                    rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()));
            assertEquals(Map.of(bare.id(), FieldWorkRules.Kind.PREPARE_OR_SOW),
                    rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(0, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()));
            assertTrue(rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(0, 0, 0, 100, 3, 30, 0, 0, 0), Set.of(bare.id())).isEmpty());
            assertEquals(Map.of(bare.id(), FieldWorkRules.Kind.PREPARE_OR_SOW),
                    rules.update(List.of(bare, ripe), new FieldWorkRules.Demand(0, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()));
            var withdrawn = new FieldWorkRules.Cell(bare.id(), bare.soil(), bare.crop(), bare.accounted(), false, false, false);
            assertTrue(rules.update(List.of(withdrawn, ripe), new FieldWorkRules.Demand(0, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()).isEmpty());
        }
    }
    @Test void unknownOrInterferedCellsCannotAcquireWorkAndRecoveryRestoresEligibility() {
        var id = new CellId(1);
        try (var rules = new FieldWorkRules()) {
            for (var cell : List.of(
                    new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.UNKNOWN, ResourceFieldCycle.Crop.UNKNOWN, false, false, false, true),
                    new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.ABSENT, false, true, false, true),
                    new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, true, true)))
                assertTrue(rules.update(List.of(cell), new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()).isEmpty());
            var recovered = new FieldWorkRules.Cell(id, ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, false, false, false, false);
            assertEquals(Map.of(id, FieldWorkRules.Kind.HARVEST), rules.update(List.of(recovered), new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()));
            assertTrue(rules.update(List.of(), new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0), Set.of()).isEmpty());
        }
    }
}
