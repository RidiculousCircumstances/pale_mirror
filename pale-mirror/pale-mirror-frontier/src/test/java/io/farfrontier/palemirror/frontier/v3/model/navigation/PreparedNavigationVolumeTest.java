package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PreparedNavigationVolumeTest {
    private static NavigationCollisionView view(SectionNavigationCells cells) {
        return new NavigationCollisionView() {
            public Optional<NavigationCell> cell(BlockPosition p) { return cells.cell(p); }
            public Optional<NavigationCell> cell(int x, int y, int z) { return cells.cell(x, y, z); }
            public PreparedVolume preparedVolume(double x0, double y0, double z0, double x1, double y1, double z1) {
                return cells.preparedVolume(x0, y0, z0, x1, y1, z1);
            }
        };
    }
    private static void prepare(SectionNavigationCells cells) {
        for (int x = -5; x <= 21; x++) for (int y = -3; y <= 12; y++)
            for (int z = -5; z <= 21; z++) cells.cell(x, y, z);
    }
    @Test void preparedRowsMatchExactBodyAndSweepAcrossSignedSectionEdgesAndTouchingCubes() {
        Function<BlockPosition, Optional<NavigationCell>> source = p -> Optional.of(
                p.y() < 0 || p.x() == 16 ? NavigationCell.SOLID : NavigationCell.AIR);
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var cells = new SectionNavigationCells(p -> { reads.incrementAndGet(); return source.apply(p); });
        assertEquals(NavigationCollisionView.PreparedVolume.UNPREPARED, cells.preparedVolume(0, 0, 0, 1, 2, 1));
        assertEquals(0, reads.get(), "a compiled peek must never observe/load source facts");
        prepare(cells); int count = reads.get();
        var prepared = view(cells); NavigationCollisionView exact = source::apply;
        for (var profile : List.of(UnitNavigationProfile.VILLAGER, UnitNavigationProfile.DONKEY))
            for (double x : new double[]{-1.5, -.1, 0, .5, 14.5, 15.3, 15.3000001, 16.5})
                for (double feet : new double[]{-1e-7, 0, .0000001, 1, 4})
                    for (double z : new double[]{.5, 3.5}) {
                    assertEquals(NavigationBodyGeometry.clearance(exact, profile, x, feet, z),
                            NavigationBodyGeometry.clearance(prepared, profile, x, feet, z), x+":"+feet);
                    var a = new NavigationContact(SurfaceAnchor.at((int)Math.floor(x), (int)Math.floor(feet)-1, 0), x, feet, z);
                    var b = new NavigationContact(SurfaceAnchor.at((int)Math.floor(x+1), (int)Math.floor(feet)-1, 0), x+1, feet, z);
                    assertEquals(NavigationBodyGeometry.traversable(exact, profile, a, b),
                            NavigationBodyGeometry.traversable(prepared, profile, a, b));
                }
        assertEquals(count, reads.get(), "prepared queries use already-read immutable sections");
    }
    @Test void neighbourProtrusionUnknownAndObservedSuccessorCannotBorrowClearVolume() {
        var bounds = new WorldBounds(-32, -32, 64, 64);
        var rev = PedestrianGeometryRevision.initial();
        var old = new SectionNavigationCells(p -> Optional.of(NavigationCell.AIR), rev, bounds); prepare(old);
        assertEquals(NavigationCollisionView.PreparedVolume.CLEAR, old.preparedVolume(15.2, 0, .2, 15.8, 1.95, .8));
        var changedRev = rev.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0)));
        var protruding = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(-1, 0, 0, 1, 2, 1))), true);
        var changed = new SectionNavigationCells(p -> Optional.of(p.x() == 16 && p.y() == 0 && p.z() == 0 ? protruding : NavigationCell.AIR), changedRev, bounds);
        prepare(changed);
        assertEquals(NavigationCollisionView.PreparedVolume.UNPREPARED, changed.preparedVolume(15.2, 0, .2, 15.8, 1.95, .8));
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED, NavigationBodyGeometry.clearance(view(changed), UnitNavigationProfile.VILLAGER, 15.5, 0, .5));
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR, NavigationBodyGeometry.clearance(view(old), UnitNavigationProfile.VILLAGER, 15.5, 0, .5));
        var missing = new BlockPosition(16, 0, 0);
        var unknown = new SectionNavigationCells(p -> p.equals(missing) ? Optional.empty() : Optional.of(NavigationCell.AIR), changedRev.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0))), bounds);
        prepare(unknown);
        assertEquals(NavigationBodyGeometry.Clearance.UNKNOWN, NavigationBodyGeometry.clearance(view(unknown), UnitNavigationProfile.VILLAGER, 15.5, 0, .5));
        var observed = new SectionNavigationCells(p -> Optional.of(NavigationCell.AIR), changedRev.changed(Set.of(new PedestrianGeometryRevision.Region(1, 0))), bounds);
        prepare(observed);
        assertEquals(NavigationBodyGeometry.Clearance.CLEAR, NavigationBodyGeometry.clearance(view(observed), UnitNavigationProfile.VILLAGER, 15.5, 0, .5));
    }
    @Test void preparedPassagesRetainSeparatePlainAndOperatedBodyChecks() {
        var door = new NavigationCell(NavigationShape.FULL, true, Optional.empty(), Optional.of(NavigationShape.EMPTY));
        var cells = new SectionNavigationCells(p -> Optional.of(p.y() < 0 ? NavigationCell.SOLID : p.x() == 0 && p.y() == 0 && p.z() == 0 ? door : NavigationCell.AIR));
        prepare(cells);
        assertEquals(NavigationCollisionView.PreparedVolume.UNPREPARED, cells.preparedVolume(.2, 0, .2, .8, 1.95, .8));
        var collision = view(cells);
        var raw = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(-32, -32, 64, 64); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, -1, z); }
            public boolean blocked(SurfaceAnchor p) { return false; }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(collision); }
        };
        var profiled = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, ignored -> false);
        assertFalse(profiled.clearStation(SurfaceAnchor.at(0, -1, 0)));
        assertTrue(profiled.clearBody(SurfaceAnchor.at(0, -1, 0)));
        assertFalse(profiled.clearStation(SurfaceAnchor.at(0, -1, 0)));
    }
}
