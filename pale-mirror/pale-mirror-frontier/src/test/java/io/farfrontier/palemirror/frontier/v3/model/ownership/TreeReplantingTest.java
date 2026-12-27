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
        return state(tree, saved, cold, ripeAt, ripeAt.isPresent());
    }
    private static ForestryOwnerState state(ForestTree tree, Map<Integer, BlockExtraction.Block> saved, boolean cold, Optional<Long> ripeAt, boolean planted) {
        var area = new SiteUseState.Area(new SubjectId("area:forestry"), SiteUseState.Kind.FORESTRY, new BlockVolume(ORIGIN, ORIGIN.offset(0, 1, 0)), Set.of(HOME));
        var source = new ForestryOwnerState.Source(tree, new SiteUseState.Operation(area.kind(), area.id()), area,
                new SiteUseState.Grant(area.id(), area.kind(), HOME, 1), Optional.of(new ForestrySurface(tree.reference(), 3, saved, Set.of(), cold, planted)), ripeAt);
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

    private static final BlockExtraction.Block SAPLING = new BlockExtraction.Block("minecraft:oak_sapling", Map.of("stage", "0"));
    private static ForestryOwnerState.Source only(ForestryOwnerState state) { return state.sources().values().iterator().next(); }
    private static ForestryOwnerState through(ForestryOwnerState state, ForestryOwnerState.Change change) {
        var next = ForestryOwnerCodec.event(ForestryOwnerCodec.event(change)).apply(state);
        assertEquals(next, ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(next)));
        return next;
    }

    @Test void aSaplingInSightIsShownThenGrowsWhereItStands() {
        var state = state(felled(), Map.of(0, ForestrySurface.AIR, 1, ForestrySurface.AIR), false, Optional.of(1000L));
        assertFalse(only(state).ripeInSight(2000), "nobody has seen a sapling yet");
        var shown = through(state, new ForestryOwnerState.SaplingsShown(only(state), Set.of(0)));
        assertEquals(SAPLING, only(shown).surface().orElseThrow().saved().get(0));
        assertFalse(only(shown).ripeInSight(999)); assertTrue(only(shown).ripeInSight(1000));
        assertThrows(IllegalArgumentException.class, () -> new ForestryOwnerState.Regrown(only(shown), 999).apply(shown));
        var grown = through(shown, new ForestryOwnerState.Regrown(only(shown), 1000));
        assertEquals(2, only(grown).tree().remaining()); assertFalse(only(grown).surface().orElseThrow().cold());
        assertEquals(Map.of(0, LOG, 1, LOG), only(grown).surface().orElseThrow().saved());
    }
    @Test void boneMealEndsTheWaitAndABrokenSaplingEndsThePlanting() {
        var state = state(felled(), Map.of(0, SAPLING, 1, ForestrySurface.AIR), false, Optional.of(1000L), true);
        var fed = through(state, new ForestryOwnerState.Fertilized(only(state), 10));
        assertTrue(only(fed).ripeInSight(10));
        var lost = through(state, new ForestryOwnerState.SaplingLost(only(state), 0));
        assertTrue(only(lost).ripeAt().isEmpty()); assertFalse(only(lost).surface().orElseThrow().saved().containsValue(SAPLING));
        assertTrue(lost.regrowth(5000).isEmpty());
    }
    @Test void aSaplingSetUnseenIsShownOnLoadingAndMayBeBrokenBetweenVisits() {
        var region = ForestRegion.containing(ORIGIN);
        var state = state(felled(), Map.of(0, LOG, 1, LOG), true, Optional.of(1000L)); var source = only(state);
        var loading = source.surface().orElseThrow().beginLoad(source.tree(), region);
        assertEquals(Optional.of(SAPLING), loading.desired(source.tree(), 0)); assertEquals(Optional.of(ForestrySurface.AIR), loading.desired(source.tree(), 1));
        var shown = loading.loaded(source.tree(), region, Map.of(0, SAPLING, 1, ForestrySurface.AIR), Set.of());
        assertTrue(shown.source().felled());
        var watched = source.changed(shown.source(), shown.surface());
        var away = new ForestryOwnerState(state.owner(), 6, Map.of(source.tree().declaration().id(), watched), Optional.empty(), 0, 0, Map.of());
        var kept = through(away, new ForestryOwnerState.SourceCaptured(watched, Map.of(0, SAPLING, 1, ForestrySurface.AIR), Set.of()));
        var next = through(kept, kept.regrowth(1000).orElseThrow());
        assertTrue(only(next).surface().orElseThrow().permitsCold(only(next).tree()), "a tree grown from its sapling can be felled unseen");
        var broken = through(away, new ForestryOwnerState.SourceCaptured(watched, Map.of(0, ForestrySurface.AIR, 1, ForestrySurface.AIR), Set.of()));
        assertTrue(only(broken).ripeAt().isEmpty()); assertTrue(broken.regrowth(1000).isEmpty());
    }
    @Test void aCrownDropsSaplingsAtTheNativeRateAndAWideTrunkNeedsFour() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15").forestry().replanting().orElseThrow();
        long total = 0, none = 0; int trees = 4000;
        for (int i = 0; i < trees; i++) {
            var tree = tree(new UUID(77, i), "minecraft:oak", 5, 1); int found = rules.saplings(tree);
            assertEquals(found, rules.saplings(tree)); total += found; if (found == 0) none++;
        }
        assertEquals(2.5, (double) total / trees, 0.1); assertEquals(0.077, (double) none / trees, 0.02);
        assertEquals(Set.of(tree(new UUID(1, 1), "minecraft:oak", 5, 1).logs().indexOf(ORIGIN, ORIGIN)), tree(new UUID(1, 1), "minecraft:oak", 5, 1).roots());
        assertEquals(4, tree(new UUID(1, 1), "minecraft:dark_oak", 6, 2).roots().size());
    }
    private static TreeDescriptor tree(UUID id, String species, int height, int width) {
        var logs = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) for (int z = 0; z < width; z++) logs.put(ORIGIN.offset(x, y, z), new BlockExtraction.Block(species + "_log", Map.of("axis", "y")));
        return new TreeDescriptor(new TreeId(id), 1, "minecraft:tree_feature", species, ORIGIN, TreeBlocks.capture(ORIGIN, logs));
    }
}
