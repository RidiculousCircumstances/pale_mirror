package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockFacts;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionNavigationCellsTest {
    private static NavigationBlockFacts facts(Optional<NavigationCell> cell) {
        return new NavigationBlockFacts(cell, cell.isPresent(), false);
    }
    @Test void localFactsSurviveRemoteChangesButNeverAnotherScopeBaselineOrBoundary() {
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var region = new PedestrianGeometryRevision.Region(-2, -2);
        var remote = new PedestrianGeometryRevision.Region(20, 20);
        var point = new BlockPosition(-17, 64, -17);
        var bounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(-64, -64, 128, 128);
        var revision = new PedestrianGeometryRevision("shared-reader", new Object(), java.util.Map.of(region,
                io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion.of("local air and unknown facts")));
        java.util.function.Function<BlockPosition, NavigationBlockFacts> read = position -> {
            reads.incrementAndGet(); return facts(position.equals(point) ? Optional.of(NavigationCell.AIR) : Optional.empty());
        };
        var first = new SectionNavigationCells(read, revision, bounds);
        assertEquals(Optional.of(NavigationCell.AIR), first.cell(point));
        assertEquals(Optional.empty(), first.cell(-18, 64, -17));
        var next = new SectionNavigationCells(read, revision.changed(java.util.Set.of(remote)), bounds);
        assertEquals(Optional.of(NavigationCell.AIR), next.cell(point));
        assertEquals(Optional.empty(), next.cell(-18, 64, -17));
        assertEquals(2, reads.get(), "unchanged known and unknown cells must not be reloaded for another view");
        var changed = new SectionNavigationCells(position -> facts(Optional.of(NavigationCell.SOLID)), revision.changed(java.util.Set.of(region)), bounds);
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(point));
        assertEquals(Optional.of(NavigationCell.AIR), first.cell(point), "RECENT cannot confuse old and changed local proofs");
        var foreignScope = new PedestrianGeometryRevision("another-reader", revision.baseline(), revision.revisions());
        assertEquals(Optional.of(NavigationCell.SOLID), new SectionNavigationCells(position -> facts(Optional.of(NavigationCell.SOLID)), foreignScope, bounds).cell(point));
        var foreignBounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(0, 0, 16, 16);
        assertEquals(Optional.empty(), new SectionNavigationCells(position -> facts(Optional.empty()), revision, foreignBounds).cell(point));
        var baselineOne = new String("equal-baseline"); var baselineTwo = new String("equal-baseline");
        var one = new PedestrianGeometryRevision("baseline-reader", baselineOne, revision.revisions());
        var two = new PedestrianGeometryRevision("baseline-reader", baselineTwo, revision.revisions());
        assertEquals(Optional.of(NavigationCell.AIR), new SectionNavigationCells(read, one, bounds).cell(point));
        assertEquals(Optional.of(NavigationCell.SOLID), new SectionNavigationCells(position -> facts(Optional.of(NavigationCell.SOLID)), two, bounds).cell(point),
                "value-equal baselines still identify different immutable terrain epochs");
    }
    @Test void independentViewsAndNegativeSectionBoundariesKeepExactCellFacts() {
        var knownAir = new BlockPosition(-1, -1, -1);
        var knownSolid = new BlockPosition(-17, -5, -17);
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var cells = new SectionNavigationCells(position -> {
            reads.incrementAndGet();
            if (position.equals(knownAir)) return facts(Optional.of(NavigationCell.AIR));
            if (position.equals(knownSolid)) return facts(Optional.of(NavigationCell.SOLID));
            return facts(Optional.empty());
        });

        var changed = new SectionNavigationCells(position -> facts(Optional.of(NavigationCell.SOLID)));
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
    @Test void sparseAndBulkReadsShareExactKnownUnknownAndSupportFactsAcrossLocalVersions() {
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var at = new BlockPosition(-17, -1, -17);
        var unavailable = new NavigationBlockFacts(Optional.of(NavigationCell.AIR), true, false, false);
        var excluded = new NavigationBlockFacts(Optional.of(NavigationCell.SOLID), true, true, false);
        var unknown = new NavigationBlockFacts(Optional.empty(), false, false, true);
        var region = new PedestrianGeometryRevision.Region(-2, -2);
        var remote = new PedestrianGeometryRevision.Region(20, 20);
        var revision = new PedestrianGeometryRevision("band-reader", new Object(), java.util.Map.of(region,
                io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion.of("band-facts")));
        var bounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(-64, -64, 128, 128);
        java.util.function.Function<BlockPosition, NavigationBlockFacts> read = position -> {
            reads.incrementAndGet();
            return position.equals(at) ? unavailable : position.equals(at.offset(-1, 0, 0)) ? excluded : unknown;
        };
        var cells = new SectionNavigationCells(read, revision, bounds);
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(at));
        assertEquals(Optional.empty(), cells.cell(at.offset(0, -1, 0)));
        var band = cells.band(-2, -1, -2);
        assertEquals(unavailable, band.facts(1023));
        assertEquals(excluded, band.facts(1022));
        assertEquals(unknown, band.facts(0));
        assertEquals(1024, reads.get(), "bulk capture reuses earlier sparse reads");
        var next = new SectionNavigationCells(read, revision.changed(java.util.Set.of(remote)), bounds);
        org.junit.jupiter.api.Assertions.assertSame(band, next.band(-2, -1, -2));
        assertEquals(unavailable, next.facts(at.x(), at.y(), at.z()));
        assertEquals(1024, reads.get(), "Java and native bulk reads reuse the same local immutable facts");
        var changed = new SectionNavigationCells(position -> facts(Optional.of(NavigationCell.SOLID)),
                revision.changed(java.util.Set.of(region)), bounds);
        assertEquals(Optional.of(NavigationCell.SOLID), changed.cell(at));
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(at));
    }

    @Test void bulkCaptureDoesNotBlockAnAlreadyKnownCellAndPublishesCompleteFacts() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var point = new BlockPosition(15, 3, 15);
        var cells = new SectionNavigationCells(position -> {
            if (position.equals(new BlockPosition(0, 0, 0))) {
                entered.countDown();
                try {
                    if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("capture gate timed out");
                } catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new AssertionError(failure); }
            }
            return facts(position.equals(point) ? Optional.of(NavigationCell.AIR) : Optional.empty());
        });
        assertEquals(Optional.of(NavigationCell.AIR), cells.cell(point));
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var capture = workers.submit(() -> cells.band(0, 0, 0));
            try {
                org.junit.jupiter.api.Assertions.assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
                var read = workers.submit(() -> cells.cell(point));
                assertEquals(Optional.of(NavigationCell.AIR), read.get(5, java.util.concurrent.TimeUnit.SECONDS));
            } finally { release.countDown(); }
            var band = capture.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(facts(Optional.of(NavigationCell.AIR)), band.facts(1023));
            for (int i = 0; i < 1023; i++) assertEquals(facts(Optional.empty()), band.facts(i));
            assertEquals(Optional.of(NavigationCell.AIR), cells.cell(point));
        } finally { release.countDown(); }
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
