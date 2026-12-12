package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ForestryContactsTest {
    @Test void workSelectionSkipsDisappearingFootingButRetainsGroundAndPermanentAuthoredFoliage() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("test:forestry-footing"), 140, FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")));
        var origin = state.bootstrap().settlements().getFirst().anchor().offset(32, 0, 32);
        var leaf = new SurfaceAnchor(origin);
        var ground = leaf.offset(2, 0, 0);
        var permanent = leaf.offset(4, 0, 0);
        var cut = leaf.offset(6, 0, 0);
        var observations = new HashMap<BlockPosition, NavigationObservation>();
        for (var point : List.of(leaf, ground, permanent, cut)) {
            String kind = point.equals(leaf) || point.equals(permanent) ? "minecraft:acacia_leaves"
                    : point.equals(cut) ? "minecraft:oak_log" : "minecraft:dirt";
            var properties = kind.endsWith("leaves") ? Map.of("distance", "1", "persistent", point.equals(permanent) ? "true" : "false") : Map.<String, String>of();
            observations.put(point.support(), NavigationObservation.known(new NavigationCell(NavigationShape.FULL, true,
                    Optional.of(new NavigationBlockState(kind, properties)))));
            observations.put(point.support().offset(0, 1, 0), NavigationObservation.known(NavigationCell.AIR));
            observations.put(point.support().offset(0, 2, 0), NavigationObservation.known(NavigationCell.AIR));
        }
        state = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(
                state.navigationGeometry().observe(state.navigationGeometry().revision(), observations)));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var tree = ForestTree.initial(new TreeDescriptor(new TreeId(UUID.randomUUID()), 1, "minecraft:tree_feature", "minecraft:oak",
                cut.support(), TreeBlocks.capture(cut.support(), Map.of(cut.support(), new BlockExtraction.Block("minecraft:oak_log", Map.of())))));
        var execution = new ActorExecutionId(new SubjectId("resident:forester"), ActorActivityKind.FORESTRY, new SubjectId("forest-work:test"), 1);
        var felling = TreeFelling.prepareKnown(tree, execution, ground, "forest-work:test", state.bootstrap().ruleset().forestry());
        assertTrue(knowledge.clearStation(leaf), "present leaves can support walking but are not durable work footing");
        assertTrue(knowledge.clearStation(cut), "the prepared cut has not happened yet");
        var selected = List.of(leaf, cut, ground).stream()
                .filter(point -> FrontierV3OwnedForestryWork.stableWorkStation(knowledge, felling, point)).findFirst();
        assertEquals(Optional.of(ground), selected, "eligible ground must win over doomed contacts instead of abandoning the tree after tool pickup");
        assertTrue(FrontierV3OwnedForestryWork.stableWorkStation(knowledge, felling, permanent));
        assertFalse(FrontierV3OwnedForestryWork.stableWorkStation(knowledge.withTaskExclusions(Set.of(ground)), felling, ground),
                "durable support cannot override an actual route exclusion");
    }
}
