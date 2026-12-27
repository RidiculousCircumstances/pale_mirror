package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TreeReplantingTest {
    private static final BlockExtraction.Block LOG = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
    private static final SubjectId HOME = new SubjectId("settlement:1");
    private static final BlockPosition ORIGIN = new BlockPosition(8, 70, 8);

    private static ForestTree standing() {
        return ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(1, 2)), 1, "minecraft:tree_feature", "minecraft:oak", ORIGIN,
                TreeBlocks.capture(ORIGIN, Map.of(ORIGIN, LOG, ORIGIN.offset(0, 1, 0), LOG))));
    }
    private static ForestryOwnerState state(ForestTree tree, Map<Integer, BlockExtraction.Block> saved, boolean cold, Optional<Long> ripeAt) {
        var area = new SiteUseState.Area(new SubjectId("area:forestry"), SiteUseState.Kind.FORESTRY, new BlockVolume(ORIGIN, ORIGIN.offset(0, 1, 0)), Set.of(HOME));
        var source = new ForestryOwnerState.Source(tree, new SiteUseState.Operation(area.kind(), area.id()), area,
                new SiteUseState.Grant(area.id(), area.kind(), HOME, 1), Optional.of(new ForestrySurface(tree.reference(), 3, saved, Set.of(), cold)), ripeAt);
        var owner = new CanonicalOwnerId(new WorldId("test:world"), CanonicalOwnerId.Kind.FORESTRY, HOME);
        return new ForestryOwnerState(owner, 5, Map.of(tree.declaration().id(), source), Optional.empty(), 0, 0, Map.of());
    }
    private static ForestTree felled() { return standing().extract(1, "work/1").extract(0, "work/0"); }

    @Test void aFelledTreeStandsAgainAfterItsGrowthTimeAsANewGeneration() {
        // One log was never shown as cut in the saved world, the other was.
        var state = state(felled(), Map.of(0, LOG, 1, ForestrySurface.AIR), true, Optional.of(1000L));
        assertEquals(state, ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(state)));
        assertTrue(state.regrowth(999).isEmpty());
        var growth = state.regrowth(1000).orElseThrow();
        var next = ForestryOwnerCodec.event(ForestryOwnerCodec.event(growth)).apply(state);
        var source = next.sources().values().iterator().next();
        assertEquals(2, source.tree().declaration().generation()); assertEquals(2, source.tree().remaining());
        assertTrue(source.surface().orElseThrow().permitsCold(source.tree()), "a tree grown unseen can be felled unseen");
        assertTrue(source.ripeAt().isEmpty()); assertTrue(next.regrowth(5000).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> growth.apply(next));
        assertEquals(next, ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(next)));

        var loading = source.surface().orElseThrow().beginLoad(source.tree(), ForestRegion.containing(ORIGIN));
        var shown = loading.loaded(source.tree(), ForestRegion.containing(ORIGIN), Map.of(0, LOG, 1, LOG), Set.of());
        assertEquals(2, shown.source().remaining());
    }
    @Test void aWatchedSiteWaitsAndASiteTakenByAStrangerIsLost() {
        var saved = Map.of(0, ForestrySurface.AIR, 1, ForestrySurface.AIR);
        assertTrue(state(felled(), saved, false, Optional.of(1000L)).regrowth(2000).isEmpty());
        var state = state(felled(), saved, false, Optional.of(1000L)); var source = state.sources().values().iterator().next();
        var free = new ForestryOwnerState.SourceCaptured(source, saved, Set.of()).apply(state);
        assertTrue(free.regrowth(2000).isPresent());
        var planks = new BlockExtraction.Block("minecraft:oak_planks", Map.of());
        var built = new ForestryOwnerState.SourceCaptured(source, Map.of(0, planks, 1, ForestrySurface.AIR), Set.of()).apply(state);
        assertTrue(built.sources().values().iterator().next().ripeAt().isEmpty());
    }
    @Test void aTreePartlyLostToAStrangerIsNotReplanted() {
        var tree = standing().without(1).extract(0, "work/0");
        assertFalse(tree.felled());
        assertThrows(IllegalArgumentException.class, () -> state(tree, Map.of(0, ForestrySurface.AIR), true, Optional.of(1000L)));
    }
    @Test void onlyTheCommonWorkRulesPlant() {
        assertTrue(FrontierRulesets.installed("frontier-v3-natural-solo-30-r15").forestry().replanting().isPresent());
        assertTrue(FrontierRulesets.installed("frontier-v3-natural-solo-30-r14").forestry().replanting().isEmpty());
    }
}
