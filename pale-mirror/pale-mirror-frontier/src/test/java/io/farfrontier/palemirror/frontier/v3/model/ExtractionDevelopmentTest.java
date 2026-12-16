package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Live contract: bounded adjacent opening changes admission, never physical history or resources. */
class ExtractionDevelopmentTest {
    @Test void aTorchInMinedClearanceNeitherSealsTheNextWorkFaceNorBecomesAResourceOrSupport() {
        var before = initial(); var original = deposit(before);
        var next = original.site().layout().cells().stream().filter(cell -> cell.prerequisites().stream()
                .anyMatch(id -> original.site().layout().require(id).source().equals(cell.workstation().support().offset(0, 2, 0))))
                .findFirst().orElseThrow();
        long prerequisite = next.prerequisites().stream().filter(id -> original.site().layout().require(id).source()
                .equals(next.workstation().support().offset(0, 2, 0))).findFirst().orElseThrow();
        var source = original.site().layout().require(prerequisite).source();
        var torch = new BlockExtraction.Block("minecraft:wall_torch", Map.of("facing", "south"));
        var changed = original;
        for (long id : next.prerequisites()) changed = changed.observe(id, 1,
                id == prerequisite ? torch : new BlockExtraction.Block("minecraft:air", Map.of()));
        var state = before.withChanges(FrontierWorldStateUpdate.begin().extractionSites(before.extractionSites().replace(changed)));
        assertSame(ExtractionGroundKnowledge.baseColumns(before), ExtractionGroundKnowledge.baseColumns(state),
                "mine observations must not recompile unchanged protected towns and roads");
        assertTrue(changed.accessibleSources(Set.of()).contains(next));
        assertTrue(new ExtractionWorkingSurfaces(state, changed).standable(next.workstation()));
        var projected = new ExtractionKnownGeometry().project(state);
        assertFalse(projected.obstacles().contains(source));
        assertTrue(projected.withdrawnSupports().contains(source));
        assertFalse(KnownPedestrianRouteKnowledge.forFrontier(state).geometry().blocked(next.workstation()));
        assertEquals(torch, changed.cells().get(prerequisite).knownBlock());
        assertEquals(before.inventory(), state.inventory());
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
        var blocked = changed.observe(prerequisite, changed.cells().get(prerequisite).revision(),
                new BlockExtraction.Block("minecraft:stone", Map.of()));
        assertFalse(blocked.accessibleSources(Set.of()).contains(next));
        var obstructed = state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(blocked)));
        assertTrue(KnownPedestrianRouteKnowledge.forFrontier(obstructed).geometry().blocked(next.workstation()));
    }
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:quarry-development"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r3")));
    }
    private static ExtractionDeposit deposit(FrontierWorldState state) {
        return state.extractionSites().deposits().values().stream().sorted(Comparator.comparing(value -> value.site().id())).findFirst().orElseThrow();
    }
    private static FrontierWorldState clearFirstFront(FrontierWorldState state) {
        var deposit = deposit(state);
        for (long cell : deposit.development().openedCells().stream().sorted().toList())
            deposit = deposit.extracted(cell, 1, "effect:first-front-" + cell);
        return state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(deposit)));
    }
    @Test void noMandateOrNoKnownPathDoesNotOpenOrDestroyAFront() {
        var state = clearFirstFront(initial()); var original = deposit(state); var home = original.site().settlementId();
        var policy = SettlementWorkPolicy.permissions(state, home);
        for (var actor : policy.workers(ResidentWorkKind.EXTRACTION)) policy = policy.withoutResident(actor);
        var withdrawn = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, policy));
        assertTrue(ExtractionDevelopment.proposal(withdrawn, original.site().id(), 0L).isEmpty());
        var broken = original;
        for (var cell : original.accessibleSources(Set.of())) {
            var support = cell.workstation().support();
            if (!broken.geometry().containsKey(support)) broken = broken.observeGeometry(support, 1, new BlockExtraction.Block("minecraft:air", Map.of()));
        }
        var blocked = state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(broken)));
        assertTrue(ExtractionDevelopment.proposal(blocked, original.site().id(), 0L).isEmpty());
        assertEquals(original.development(), deposit(blocked).development());
        assertEquals(state.inventory(), blocked.inventory());
    }
    @Test void genericAdjacencySkipsUnavailableCellsAndNeverJumpsToADisconnectedResourceIsland() {
        var cells = List.of(new AdjacentWorkArea.Cell(1, new BlockPosition(0, 0, 0)),
                new AdjacentWorkArea.Cell(2, new BlockPosition(1, 0, 0)),
                new AdjacentWorkArea.Cell(3, new BlockPosition(0, 0, 1)),
                new AdjacentWorkArea.Cell(4, new BlockPosition(20, 0, 0)));
        var opened = new WorkAreaDevelopment(1, Set.of(1L));
        assertEquals(Set.of(3L), AdjacentWorkArea.extend(cells, opened, id -> id != 2, 16));
        assertEquals(Set.of(2L), AdjacentWorkArea.extend(cells, opened, id -> true, 1));
        assertThrows(IllegalArgumentException.class, () -> opened.extend(1, Set.of(1L)));
        assertThrows(IllegalArgumentException.class, () -> opened.extend(2, Set.of(2L)));
    }
    @Test void exhaustedFiniteHistoryNeverCreatesAnotherFrontOrRegeneratesSources() {
        var state = initial(); var original = deposit(state);
        var opened = new WorkAreaDevelopment(2, original.cells().keySet());
        var exhausted = new ExtractionDeposit(original.site(), original.cells(), original.geometry(), opened);
        for (long cell : original.cells().keySet()) exhausted = exhausted.extracted(cell, 1, "effect:finite-" + cell);
        var end = state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(exhausted)));
        assertFalse(ExtractionWorkPolicy.remaining(exhausted));
        assertTrue(ExtractionDevelopment.proposal(end, original.site().id(), 0L).isEmpty());
        assertEquals(512, exhausted.cells().size());
        assertTrue(exhausted.cells().values().stream().allMatch(cell -> cell.knownBlock().kind().equals("minecraft:air")));
        assertEquals(state.inventory(), end.inventory(), "a history fixture is not a production receipt");
    }
}
