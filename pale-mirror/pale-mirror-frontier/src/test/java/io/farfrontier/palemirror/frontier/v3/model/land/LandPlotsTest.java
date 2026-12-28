package io.farfrontier.palemirror.frontier.v3.model.land;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.Test;

class LandPlotsTest {
    private static final LandPlots.Rules RULES = new LandPlots.Rules(8, 1, 500, 250);
    private static final SurfaceAnchor HOME = SurfaceAnchor.at(0, 64, 0);
    private static List<SurfaceAnchor> ground(int from, int to, BiPredicate<Integer, Integer> suitable) {
        var result = new ArrayList<SurfaceAnchor>();
        for (int x = from; x < to; x++) for (int z = from; z < to; z++) if (suitable.test(x, z)) result.add(SurfaceAnchor.at(x, 64, z));
        return result;
    }
    private static Set<List<Integer>> tiles(Collection<SurfaceAnchor> cells) {
        var result = new HashSet<List<Integer>>();
        cells.forEach(cell -> result.add(List.of(Math.floorDiv(cell.x(), 9), Math.floorDiv(cell.z(), 9))));
        return result;
    }

    @Test void oneTurnOpensOneWholePlotAndLeavesThePassages() {
        var chosen = LandPlots.choose(RULES, 16, HOME, ground(-40, 40, (x, z) -> true), List.of(), 256, 64);
        assertEquals(64, chosen.size());
        assertEquals(1, tiles(chosen).size());
        assertTrue(chosen.stream().noneMatch(cell -> RULES.passage(cell.x(), cell.z())));
    }
    @Test void aBegunPlotIsFinishedAndTheNextOneTouchesIt() {
        var ground = ground(-60, 60, (x, z) -> true);
        var worked = new ArrayList<>(LandPlots.choose(RULES, 16, HOME, ground, List.of(), 256, 40));
        ground.removeAll(worked);
        var next = LandPlots.choose(RULES, 16, HOME, ground, worked, 216, 24);
        assertEquals(tiles(worked), tiles(next));
        worked.addAll(next); ground.removeAll(next);
        var beside = tiles(LandPlots.choose(RULES, 16, HOME, ground, worked, 192, 64)).iterator().next();
        var first = tiles(worked).iterator().next();
        assertTrue(Math.abs(beside.get(0) - first.get(0)) <= 1 && Math.abs(beside.get(1) - first.get(1)) <= 1);
    }
    @Test void goodCloseGroundBeatsNearScrapsAndDistantMeadows() {
        // Scraps at the door, a full meadow at sixty blocks and the same meadow at two hundred.
        var ground = ground(-20, 20, (x, z) -> Math.floorMod(x + z, 9) < 4);
        for (int x = 54; x < 90; x++) for (int z = 0; z < 36; z++) { ground.add(SurfaceAnchor.at(x, 64, z)); ground.add(SurfaceAnchor.at(x + 144, 64, z)); }
        var chosen = LandPlots.choose(RULES, 16, HOME, ground, List.of(), 256, 64);
        assertTrue(chosen.stream().allMatch(cell -> cell.x() >= 54 && cell.x() < 90), chosen.toString());
    }
    @Test void newLandStaysByTheOldFieldWhenAnotherMeadowIsNoBetter() {
        var ground = ground(-60, 60, (x, z) -> Math.abs(x) >= 27);
        var worked = ground(27, 35, (x, z) -> true); ground.removeAll(worked);
        assertTrue(LandPlots.choose(RULES, 16, HOME, ground, worked, 128, 64).stream().allMatch(cell -> cell.x() > 0));
    }
    @Test void levelMeadowBeatsNearerMoundsButNotAtAnyDistance() {
        var level = RULES.preferringLevel(60);
        // Mounds at the door; the same land without them forty blocks on, or very far away.
        for (int far : new int[]{45, 450}) {
            var ground = new ArrayList<SurfaceAnchor>();
            for (int x = 9; x < 45; x++) for (int z = 0; z < 36; z++) {
                ground.add(SurfaceAnchor.at(x, 64 + Math.floorMod(x / 2 + z / 2, 5), z)); ground.add(SurfaceAnchor.at(x + far, 64, z));
            }
            assertTrue(LandPlots.choose(RULES, 16, HOME, ground, List.of(), 256, 64).stream().allMatch(cell -> cell.x() < 45));
            assertEquals(far == 45, LandPlots.choose(level, 16, HOME, ground, List.of(), 256, 64).stream().allMatch(cell -> cell.x() >= 45), "meadow at " + far);
        }
    }
    @Test void oneFieldKeepsToOneTerrace() {
        // The second terrace starts beside the first plots, five blocks up; the first goes on behind them.
        var ground = new ArrayList<SurfaceAnchor>();
        for (int x = 9; x < 27; x++) for (int z = 0; z < 72; z++) ground.add(SurfaceAnchor.at(x, z < 45 ? 64 : 69, z));
        var chosen = LandPlots.choose(RULES.preferringLevel(60), 16, HOME, ground, List.of(), 512, 512);
        assertEquals(512, chosen.size());
        assertTrue(chosen.stream().allMatch(cell -> cell.y() == 64), chosen.toString());
    }
    @Test void landWithoutOneDecentPlotGivesNoDistrict() {
        assertTrue(LandPlots.choose(RULES, 16, HOME, ground(-20, 20, (x, z) -> Math.floorMod(x, 4) == 0), List.of(), 64, 64).isEmpty());
    }
}
