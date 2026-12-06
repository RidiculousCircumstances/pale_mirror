package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionNavigationCellsTest {
    @Test void localFactsSurviveRemoteChangesButNeverAnotherScopeBaselineOrBoundary() {
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var region = new PedestrianGeometryRevision.Region(-2, -2);
        var remote = new PedestrianGeometryRevision.Region(20, 20);
        var point = new BlockPosition(-17, 64, -17);
        var bounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(-64, -64, 128, 128);
        var revision = new PedestrianGeometryRevision("shared-reader", new Object(), java.util.Map.of(region,
                io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion.of("local air and unknown facts")));
        java.util.function.Function<BlockPosition, Optional<NavigationCell>> read = position -> {
            reads.incrementAndGet(); return position.equals(point) ? Optional.of(NavigationCell.AIR) : Optional.empty();
        };
        var first = new SectionNavigationCells(read, revision, bounds);
        assertEquals(Optional.of(NavigationCell.AIR), first.cell(point));
        assertEquals(Optional.empty(), first.cell(-18, 64, -17));
        var next = new SectionNavigationCells(read, revision.changed(java.util.Set.of(remote)), bounds);
        assertEquals(Optional.of(NavigationCell.AIR), next.cell(point));
        assertEquals(Optional.empty(), next.cell(-18, 64, -17));
        assertEquals(2, reads.get(), "unchanged known and unknown cells must not be reloaded for another view");
        var changed = new SectionNavigationCells(position -> Optional.of(NavigationCell.SOLID), revision.changed(java.util.Set.of(region)), bounds);
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(point));
        assertEquals(Optional.of(NavigationCell.AIR), first.cell(point), "RECENT cannot confuse old and changed local proofs");
        var foreignScope = new PedestrianGeometryRevision("another-reader", revision.baseline(), revision.revisions());
        assertEquals(Optional.of(NavigationCell.SOLID), new SectionNavigationCells(position -> Optional.of(NavigationCell.SOLID), foreignScope, bounds).cell(point));
        var foreignBounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(0, 0, 16, 16);
        assertEquals(Optional.empty(), new SectionNavigationCells(position -> Optional.empty(), revision, foreignBounds).cell(point));
        var baselineOne = new String("equal-baseline"); var baselineTwo = new String("equal-baseline");
        var one = new PedestrianGeometryRevision("baseline-reader", baselineOne, revision.revisions());
        var two = new PedestrianGeometryRevision("baseline-reader", baselineTwo, revision.revisions());
        assertEquals(Optional.of(NavigationCell.AIR), new SectionNavigationCells(read, one, bounds).cell(point));
        assertEquals(Optional.of(NavigationCell.SOLID), new SectionNavigationCells(position -> Optional.of(NavigationCell.SOLID), two, bounds).cell(point),
                "value-equal baselines still identify different immutable terrain epochs");
    }
    @Test void independentViewsAndNegativeSectionBoundariesKeepExactCellFacts() {
        var knownAir = new BlockPosition(-1, -1, -1);
        var knownSolid = new BlockPosition(-17, -5, -17);
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var cells = new SectionNavigationCells(position -> {
            reads.incrementAndGet();
            if (position.equals(knownAir)) return Optional.of(NavigationCell.AIR);
            if (position.equals(knownSolid)) return Optional.of(NavigationCell.SOLID);
            return Optional.empty();
        });

        var changed = new SectionNavigationCells(position -> Optional.of(NavigationCell.SOLID));
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(knownAir));
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(knownAir));
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(knownAir));
        assertEquals(Optional.of(NavigationCell.SOLID), cells.cell(knownSolid));
        assertEquals(Optional.empty(), cells.cell(knownAir.offset(0, -16, -16)));
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(knownAir.offset(0, -16, -16)));
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(-1, -1, -1));
        assertEquals(Optional.of(NavigationCell.SOLID), cells.cell(-17, -5, -17));
        assertEquals(Optional.empty(), cells.cell(-1, -17, -17));
        assertEquals(3, reads.get(), "coordinate and object reads share known and unknown facts in the same view");
    }
    @Test void nativeObstacleCacheKeepsLocalMaskWhenAnotherRegionChanges() {
        var point = new BlockPosition(-17, 64, -17);
        var far = new BlockPosition(320, 64, 320);
        var local = new PedestrianGeometryRevision.Region(-2, -2);
        var remote = new PedestrianGeometryRevision.Region(20, 20);
        var first = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet.copyOf(java.util.Set.of(point));
        var next = first.overlay(java.util.Set.of(), java.util.Set.of(far));
        var oldView = io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView.indexed(first);
        var newView = io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObstacleView.indexed(next);
        org.junit.jupiter.api.Assertions.assertSame(oldView.regionalCacheIdentity(local.x(), local.z()).orElseThrow(),
                newView.regionalCacheIdentity(local.x(), local.z()).orElseThrow());
        org.junit.jupiter.api.Assertions.assertNotSame(oldView.regionalCacheIdentity(remote.x(), remote.z()).orElseThrow(),
                newView.regionalCacheIdentity(remote.x(), remote.z()).orElseThrow());
        org.junit.jupiter.api.Assertions.assertFalse(oldView.test(far));
        org.junit.jupiter.api.Assertions.assertTrue(newView.test(far));
    }

}
