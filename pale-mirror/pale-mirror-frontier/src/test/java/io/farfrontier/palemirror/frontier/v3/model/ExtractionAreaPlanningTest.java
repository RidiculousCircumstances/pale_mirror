package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExtractionAreaPlanningTest {
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:adjacent-quarry"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r4")));
    }
    private static ExtractionDeposit deposit(FrontierWorldState state) {
        return state.extractionSites().deposits().values().stream().min(Comparator.comparing(value -> value.site().id())).orElseThrow();
    }
    /** History fixture only: these transitions are not resource-production evidence. */
    private static FrontierWorldState exhausted() {
        return exhausted(initial());
    }
    private static FrontierWorldState exhausted(FrontierWorldState state) {
        var prior = deposit(state);
        var next = new ExtractionDeposit(prior.site(), prior.cells(), prior.geometry(), new WorkAreaDevelopment(prior.development().revision() + 1, prior.cells().keySet()));
        for (long cell : next.cells().keySet()) if (next.cells().get(cell).disposition() == ExtractionDeposit.Disposition.PRESENT)
            next = next.extracted(cell, next.cells().get(cell).revision(), "fixture:prior-work-" + cell);
        return state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(next)));
    }
    @Test void unknownProtectedDisconnectedAndOutOfBoundsGeometryCannotAuthorizeExcavation() {
        var station = SurfaceAnchor.at(0, 0, 0);
        var sample = new KnownBlockGeometry.Sample<>("stone", 7, KnownBlockGeometry.Sample.Permission.PUBLIC);
        KnownBlockGeometry<String> unknown = position -> Optional.empty();
        assertTrue(AdjacentExcavationPlanner.propose(List.of(station), unknown, ignored -> true, ignored -> true, "stone"::equals, "stone"::equals, 8).isEmpty());
        KnownBlockGeometry<String> protectedGeometry = position -> Optional.of(new KnownBlockGeometry.Sample<>("stone", 7,
                KnownBlockGeometry.Sample.Permission.PROTECTED));
        assertTrue(AdjacentExcavationPlanner.propose(List.of(station), protectedGeometry, ignored -> true, ignored -> true, "stone"::equals, "stone"::equals, 8).isEmpty());
        assertTrue(AdjacentExcavationPlanner.propose(List.of(station), position -> Optional.of(sample), ignored -> false, ignored -> true, "stone"::equals, "stone"::equals, 8).isEmpty());
        assertEquals(1, AdjacentExcavationPlanner.propose(List.of(station), position -> Optional.of(sample), ignored -> true, ignored -> true, "stone"::equals, "stone"::equals, 1).size());
        assertTrue(AdjacentExcavationPlanner.propose(List.of(station), position -> Optional.of(sample), ignored -> {
            fail("an unexecutable cut cannot request navigation"); return false;
        }, ignored -> true, "stone"::equals, "stone"::equals, 1, AdjacentExcavationPlanner.adjacentSelection(),
                ignored -> false).isEmpty());
        KnownBlockGeometry<String> nonFlat = position -> Optional.of(new KnownBlockGeometry.Sample<>(
                position.y() == 2 ? "protected-cap" : "stone", 7, KnownBlockGeometry.Sample.Permission.PUBLIC));
        assertTrue(AdjacentExcavationPlanner.propose(List.of(station), nonFlat, ignored -> true, ignored -> true,
                "stone"::equals, "stone"::equals, 1).isEmpty(), "a protected swept ceiling cannot be bypassed by lowering the floor");
        var elevatedAccess = SurfaceAnchor.at(0, 3, -1);
        var noUndermining = AdjacentExcavationPlanner.propose(List.of(station, elevatedAccess), position -> Optional.of(sample),
                surface -> surface.equals(station), ignored -> true, "stone"::equals, "stone"::equals, 8);
        assertFalse(noUndermining.isEmpty());
        assertTrue(noUndermining.stream().noneMatch(column -> column.floor().x() == elevatedAccess.x()
                && column.floor().z() == elevatedAccess.z()), "known rock under an existing ramp is not a second access surface");
        KnownBlockGeometry<String> oreOverStone = position -> Optional.of(new KnownBlockGeometry.Sample<>(
                position.y() == 0 ? "stone" : "ore", 7, KnownBlockGeometry.Sample.Permission.PUBLIC));
        assertEquals(1, AdjacentExcavationPlanner.propose(List.of(station), oreOverStone, ignored -> true, ignored -> true,
                "stone"::equals, "ore"::equals, 1).size(), "support is a geometric prerequisite, not another extractable resource");
        var stratum = new KnownBlockStratum(-63, 62, "minecraft:stone", 1);
        var bounds = new WorldBounds(-1, -1, 2, 2);
        assertTrue(stratum.at(bounds, new BlockPosition(10, 60, 0)).isEmpty());
        assertTrue(stratum.at(bounds, new BlockPosition(0, 63, 0)).isEmpty());
        assertTrue(ExtractionAreaPlanning.proposal(initial(), deposit(initial()).site().id(), 0L).isEmpty());
    }
}
