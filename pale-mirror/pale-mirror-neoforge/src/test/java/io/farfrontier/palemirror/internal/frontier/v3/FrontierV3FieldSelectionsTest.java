package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.FieldWorkRules;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3FieldSelectionsTest {
    @Test void oldHarvestScopeCannotSelectNewCellsAndFreshScopeReopensAnEmptyChoice() {
        var origin = SurfaceAnchor.at(0, 63, 0); var oldId = new ResourceFieldLayout.CellId(1); var newId = new ResourceFieldLayout.CellId(2);
        var oldCell = new ResourceFieldLayout.Cell(oldId, origin.support().offset(0, 1, 0), origin, origin);
        var at = origin.offset(1, 0, 0); var newCell = new ResourceFieldLayout.Cell(newId, at.support().offset(0, 1, 0), at, at);
        var layout = new ResourceFieldLayout(1, 2, List.of(oldCell), List.of());
        var cycle = ResourceFieldCycle.seeded(new SubjectId("site:extended-choice"), layout, 1);
        for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowthStage();
        var ground = Map.of(newId, ResourceFieldCycle.Soil.DIRT);
        cycle = cycle.extended(layout.extend(List.of(newCell), 3, ground), ground);
        cycle = cycle.withSowing(cycle.sowing().revise(Set.of(oldId, newId))).tilled(newId).planted(newId);
        for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowth(newId);
        var ripe = cycle; var results = new ArrayList<FrontierV3FieldSelections.Choice>();
        var demand = new FieldWorkRules.Demand(3, 3, 0, 100, 3, 30, 0, 0, 0); var actor = new SubjectId("resident:scope");
        try (var sessions = new FrontierV3FieldSelections.Sessions()) {
            var old = new FrontierV3FieldSelections(List.of(() -> new FrontierV3FieldSelections.Request(actor, ripe, at, demand, Set.of(), true, Set.of(), 2)), sessions, results::add);
            old.advance().orElseThrow();
            assertEquals(oldId, results.removeFirst().target().orElseThrow().cellId(), "the closer appended crop is outside the accepted forecast");
            var occupiedOld = Set.of(oldId);
            var waiting = new FrontierV3FieldSelections(List.of(() -> new FrontierV3FieldSelections.Request(actor, ripe, at, demand, occupiedOld, true, Set.of(), 2)), sessions, results::add);
            waiting.advance().orElseThrow(); var empty = results.removeFirst();
            assertTrue(empty.target().isEmpty());
            assertTrue(empty.current(ripe, at, true, 2, occupiedOld));
            assertEquals(Optional.of("HARVEST_CELL_SCOPE_CHANGED"), empty.rejection(ripe, at, true, 3, occupiedOld),
                    "fresh source authority must wake selection even though both booleans are true and crops did not change");
            var refreshed = new FrontierV3FieldSelections(List.of(() -> new FrontierV3FieldSelections.Request(actor, ripe, at, demand, occupiedOld, true, Set.of(), 3)), sessions, results::add);
            refreshed.advance().orElseThrow();
            assertEquals(newId, results.removeFirst().target().orElseThrow().cellId());
        }
    }
    @Test void emptyChoiceBeforeSourceAdmissionMustBeReconsideredEvenWithUnchangedRipeCells() {
        var origin = SurfaceAnchor.at(0, 63, 0);
        var cell = new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1), origin.support().offset(0, 1, 0), origin, origin);
        var cycle = ResourceFieldCycle.seeded(new SubjectId("site:waiting-source"), new ResourceFieldLayout(1, 2, List.of(cell), List.of()), 1);
        for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowthStage();
        var ripe = cycle; var result = new ArrayList<FrontierV3FieldSelections.Choice>();
        var demand = new FieldWorkRules.Demand(3, 3, 0, 100, 3, 30, 0, 0, 0);
        try (var sessions = new FrontierV3FieldSelections.Sessions()) {
            var batch = new FrontierV3FieldSelections(List.of(() -> new FrontierV3FieldSelections.Request(new SubjectId("resident:waiting-source"),
                    ripe, origin, demand, Set.of(), false, Set.of(), 0)), sessions, result::add);
            assertEquals(1, batch.advance().orElseThrow());
            var choice = result.getFirst(); assertTrue(choice.target().isEmpty());
            assertTrue(choice.current(ripe, origin, false, 0, Set.of()));
            assertFalse(choice.current(ripe, origin, true, ripe.layout().nextCellId(), Set.of()), "a newly admitted harvest must wake the same chooser without a body or crop mutation");
        }
    }
    @Test void yieldingCohortDoesNotDoubleBookCellsAndRechecksOnlyTheSelectedFacts() {
        var origin = SurfaceAnchor.at(0, 63, 0);
        var cells = List.of(new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(1), origin.support().offset(0, 1, 0), origin, origin),
                new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(2), origin.offset(1, 0, 0).support().offset(0, 1, 0), origin.offset(1, 0, 0), origin.offset(1, 0, 0)));
        var cycle = ResourceFieldCycle.seeded(new SubjectId("site:selection"), new ResourceFieldLayout(1, 3, cells, List.of()), 1);
        for (int stage = 0; stage < 7; stage++) cycle = cycle.advanceGrowthStage();
        for (var cell : cells) cycle = cycle.harvested(cell.id());
        // Immediate renewal uses the same admission as the full chooser. The
        // cell can be occupied, resown or removed from the economic sowing plan.
        var here = cells.getFirst().id();
        assertEquals(here, FrontierV3FieldSelections.localRenewal(cycle, origin, Set.of()).orElseThrow().cellId());
        assertTrue(FrontierV3FieldSelections.localRenewal(cycle, origin, Set.of(here)).isEmpty());
        var withdrawn = cycle.withSowing(cycle.sowing().revise(Set.of(cells.getLast().id())));
        assertTrue(FrontierV3FieldSelections.localRenewal(withdrawn, origin, Set.of()).isEmpty());
        assertTrue(FrontierV3FieldSelections.localRenewal(cycle, origin.offset(0, 0, 1), Set.of()).isEmpty());
        var before = cycle;
        var first = new SubjectId("resident:first"); var second = new SubjectId("resident:second");
        var demand = new FieldWorkRules.Demand(100, 0, 0, 100, 3, 30, 0, 0, 0);
        var sessions = new FrontierV3FieldSelections.Sessions();
        try {
            var delivered = new LinkedHashMap<SubjectId, FrontierV3FieldSelections.Choice>();
            var batch = new FrontierV3FieldSelections(List.of(
                    () -> new FrontierV3FieldSelections.Request(first, before, origin, demand, Set.of(), true, Set.of(), before.layout().nextCellId()),
                    () -> new FrontierV3FieldSelections.Request(second, before, origin, demand, Set.of(), true, Set.of(), before.layout().nextCellId())), sessions, choice -> assertNull(delivered.put(choice.request().actor(), choice)));
            assertTrue(batch.advance().isEmpty());
            assertEquals(Set.of(first), delivered.keySet(), "the first worker receives a choice while the second still waits");
            var a = delivered.remove(first);
            assertEquals(2, batch.advance().orElseThrow().intValue());
            assertEquals(Set.of(second), delivered.keySet(), "completion must not reissue an already consumed choice");
            var b = delivered.get(second);
            var aCell = a.target().orElseThrow().cellId(); var bCell = b.target().orElseThrow().cellId();
            assertNotEquals(aCell, bCell, "workers prepared across separate CPU slices must receive distinct cells");
            var changed = before.planted(aCell);
            assertFalse(a.current(changed, origin, true, changed.layout().nextCellId(), Set.of()), "a crop planted during preparation cannot be planted twice");
            assertTrue(b.current(changed, origin, true, changed.layout().nextCellId(), Set.of()), "another worker's progress must not invalidate an independent prepared cell");
            assertFalse(b.current(before, origin, true, before.layout().nextCellId(), Set.of(bCell)), "a newly occupied cell requires another selection");
            assertFalse(b.current(before, origin.offset(2, 0, 0), true, before.layout().nextCellId(), Set.of()), "spatial selection cannot follow an old body origin");
            sessions.close();
            var stopped = new FrontierV3FieldSelections(List.of(() -> { throw new AssertionError("closed world cannot resume a queued preparation"); }), sessions, ignored -> { });
            assertEquals(0, stopped.advance().orElseThrow().intValue());
        } finally { sessions.close(); }
    }
}
