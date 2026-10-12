package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockExclusions;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class ExtractionTerrainFactsTest {
    private static FrontierBootstrap bootstrap(String rules) {
        return FrontierBootstrapper.create(new WorldId("frontier:terrain-facts"), 20260918065L, FrontierRulesets.installed(rules));
    }

    @Test void coverageAndRetainedSamplesAgreeAcrossStratumCapAndUnknownWorldBounds() {
        var bootstrap = bootstrap("frontier-v3-quarry-graybox-r7");
        for (int y : new int[]{-64, -63, 62, 63, 64, 2047}) {
            var position = new BlockPosition(0, y, 0);
            assertEquals(ExtractionTerrainFacts.at(bootstrap, position).isPresent(), ExtractionTerrainFacts.contains(bootstrap, position));
        }
        var stone = new BlockPosition(0, 62, 0);
        assertSame(ExtractionTerrainFacts.at(bootstrap, stone).orElseThrow(),
                ExtractionTerrainFacts.at(bootstrap, new BlockPosition(1, 61, 1)).orElseThrow(),
                "unchanged terrain queries reuse the validated immutable sample, not per-voxel regex/block construction");
        var outside = new BlockPosition(10000, 62, 10000);
        assertFalse(ExtractionTerrainFacts.contains(bootstrap, outside));
        assertTrue(ExtractionTerrainFacts.at(bootstrap, outside).isEmpty());
    }

    @Test void immutableCoverageProofCannotAuthorizeChangedExclusionsOrDifferentBootstrap() {
        var known = bootstrap("frontier-v3-quarry-graybox-r7");
        var exclusions = new KnownBlockExclusions(Set.of(new BlockPosition(0, 62, 0)));
        assertDoesNotThrow(() -> ExtractionTerrainFacts.validateExclusions(known, exclusions));
        assertDoesNotThrow(() -> ExtractionTerrainFacts.validateExclusions(known, exclusions));
        var invalid = exclusions.invalidate(new BlockPosition(10000, 62, 10000));
        assertThrows(IllegalArgumentException.class, () -> ExtractionTerrainFacts.validateExclusions(known, invalid));
        var withoutGeology = bootstrap("frontier-v3-quarry-graybox-r1");
        assertThrows(IllegalArgumentException.class, () -> ExtractionTerrainFacts.validateExclusions(withoutGeology, exclusions));
        assertTrue(ExtractionTerrainFacts.at(withoutGeology, new BlockPosition(0, 62, 0)).isEmpty());
        assertEquals("minecraft:stone", ExtractionTerrainFacts.at(known, new BlockPosition(0, 62, 0)).orElseThrow().block().kind());
    }

    @Test void appendedInvalidationsRemainImmutableAndValidatedAcrossCompactionAndRecovery() {
        var known = bootstrap("frontier-v3-quarry-graybox-r7");
        var supplied = new java.util.HashSet<BlockPosition>();
        supplied.add(new BlockPosition(0, 62, 0));
        var initial = new KnownBlockExclusions(supplied); supplied.clear();
        var current = initial;
        for (int x = 1; x <= 150; x++) {
            var next = current.invalidate(new BlockPosition(x, 62, 0));
            assertFalse(current.positions().contains(new BlockPosition(x, 62, 0)));
            assertEquals(x + 1, next.positions().size());
            assertDoesNotThrow(() -> ExtractionTerrainFacts.validateExclusions(known, next));
            current = next;
        }
        assertEquals(Set.of(new BlockPosition(0, 62, 0)), initial.positions());
        var retained = current;
        assertSame(retained, retained.invalidate(new BlockPosition(150, 62, 0)));
        assertThrows(UnsupportedOperationException.class, () -> retained.positions().add(new BlockPosition(200, 62, 0)));
        assertThrows(UnsupportedOperationException.class, () -> retained.positions().iterator().remove());
        var state = FrontierWorldState.initial(known).withChanges(FrontierWorldStateUpdate.begin()
                .extractionSites(new io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState(
                        java.util.Map.of(), java.util.Map.of(), 1, retained)));
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        assertEquals(state, codec.decode(codec.encode(state)));
        var invalid = retained.invalidate(new BlockPosition(10000, 62, 0));
        assertThrows(IllegalArgumentException.class, () -> ExtractionTerrainFacts.validateExclusions(known, invalid));
        var full = new java.util.HashSet<BlockPosition>();
        for (int x = 0; x < KnownBlockExclusions.MAX_POSITIONS; x++) full.add(new BlockPosition(x, 62, 0));
        var exhausted = new KnownBlockExclusions(full);
        assertThrows(IllegalArgumentException.class, () -> exhausted.invalidate(new BlockPosition(-1, 62, 0)));
        assertSame(exhausted, exhausted.invalidate(new BlockPosition(0, 62, 0)));
    }

    @Test void remoteChangesDoNotRebuildSitesButLocalInvalidationsStillReachTheirProviderAndRecovery() {
        var before = FrontierWorldState.initial(bootstrap("frontier-v3-quarry-graybox-r7"));
        var sites = KnownSiteGeometry.forState(before);
        var provider = new ExtractionKnownGeometry(); var priorVersion = provider.version(before);
        var remote = new ExtractionGeologyInvalidated(new BlockPosition(0, 65, 0), 1)
                .apply(before, ExtractionGeologyInvalidated.OWNER);
        assertSame(sites, KnownSiteGeometry.forState(remote));
        assertSame(priorVersion, provider.version(remote));
        var local = before.extractionSites().deposits().values().stream()
                .flatMap(deposit -> deposit.site().layout().terrainSupports().keySet().stream())
                .filter(position -> before.extractionSites().deposits().values().stream().noneMatch(deposit ->
                        deposit.site().layout().fixedBlocks().containsKey(position)
                        || deposit.site().layout().cells().stream().anyMatch(cell -> cell.source().equals(position))))
                .findFirst().orElseThrow();
        var changed = new ExtractionGeologyInvalidated(local, 1).apply(remote, ExtractionGeologyInvalidated.OWNER);
        assertNotSame(priorVersion, provider.version(changed), "local natural geometry changes must still reach the site owner");
        assertTrue(ExtractionGroundKnowledge.forState(changed).at(local).isEmpty());
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var recovered = codec.decode(codec.encode(changed));
        assertTrue(ExtractionGroundKnowledge.forState(recovered).at(local).isEmpty());
        assertEquals(KnownSiteGeometry.forState(changed), KnownSiteGeometry.forState(recovered));
    }
}
