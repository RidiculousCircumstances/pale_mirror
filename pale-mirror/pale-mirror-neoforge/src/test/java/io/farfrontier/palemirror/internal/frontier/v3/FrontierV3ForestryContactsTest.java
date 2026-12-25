package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ForestryContactsTest {
    private record Fixture(FrontierWorldState state, KnownPedestrianRouteKnowledge knowledge, TreeFelling felling,
                           SurfaceAnchor leaf, SurfaceAnchor ground, SurfaceAnchor permanent, SurfaceAnchor cut, ResidentProfile profile) { }
    private Fixture fixture() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("test:forestry-footing"), 140, FrontierRulesets.installed("frontier-v3-forestry-graybox-r28")));
        var home = state.bootstrap().ruleset().forestry().patches().getFirst().knownBy();
        var settlement = state.bootstrap().settlements().stream().filter(value -> value.id().equals(home)).findFirst().orElseThrow();
        var profile = HumanPopulation.initialProfile(state.bootstrap(), settlement.residents().getFirst(), 0);
        var origin = settlement.anchor().offset(32, 0, 32);
        var leaf = new SurfaceAnchor(origin);
        var ground = leaf.offset(4, 0, 0);
        var permanent = leaf.offset(2, 0, 0);
        var cut = leaf.offset(6, 1, 0);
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
        var execution = new ActorExecutionId(profile.id(), ActorActivityKind.FORESTRY, new SubjectId("forest-work:test"), 1);
        var felling = TreeFelling.prepareKnown(tree, execution, ground, "forest-work:test", state.bootstrap().ruleset().forestry());
        return new Fixture(state, knowledge, felling, leaf, ground, permanent, cut, profile);
    }
    @Test void workSelectionSkipsDisappearingFootingButRetainsGroundAndPermanentAuthoredFoliage() {
        var fixture = fixture(); var knowledge = fixture.knowledge(); var felling = fixture.felling();
        var leaf = fixture.leaf(); var ground = fixture.ground(); var permanent = fixture.permanent(); var cut = fixture.cut();
        assertTrue(knowledge.clearStation(leaf), "present leaves can support walking but are not durable work footing");
        assertTrue(knowledge.clearStation(cut), "the prepared cut has not happened yet");
        var selected = List.of(leaf, cut, ground).stream()
                .filter(point -> io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.stableWorkStation(knowledge, felling, point)).findFirst();
        assertEquals(Optional.of(ground), selected, "eligible ground must win over doomed contacts instead of abandoning the tree after tool pickup");
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.stableWorkStation(knowledge, felling, permanent));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.stableWorkStation(knowledge.withTaskExclusions(Set.of(ground)), felling, ground),
                "durable support cannot override an actual route exclusion");
    }

    @Test void pendingClearancePublishesADependencyAndResumesWhileKnownBlockedClearanceStillRefuses() {
        var f = fixture(); var state = f.state(); var station = f.ground();
        var profile = f.profile();
        var facts = new ActorActuationFacts(state.bootstrap().worldId(), profile.id(),
                ActorLocation.standingOn(station.offset(-8, 0, 0), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                Optional.empty(), Optional.empty(), false);
        var head = station.support().offset(0, 2, 0);
        var unknown = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().observe(
                state.navigationGeometry().revision(), Map.of(head, NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)))));
        var cursor = new io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.ExitPreparation(f.felling(), profile, facts);
        PedestrianRoutePlanner pending = (geometry, from, target) -> new PedestrianRouteResult(
                PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "endpoint observation pending");
        var wait = FrontierV3ResidentNavigation.captureStep(pending, PedestrianCalculationMemory.empty(), () -> cursor.advance(unknown)).orElseThrow();
        assertTrue(wait.observation().result().isEmpty(), "unknown clearance cannot cancel the admitted felling");
        assertFalse(wait.observation().requests().isEmpty(), "an external wait must retain its actual wake dependency");
        assertEquals(station, wait.observation().requests().getFirst().start());
        var current = unknown.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(unknown.navigationGeometry().observe(
                unknown.navigationGeometry().revision(), Map.of(head, NavigationObservation.known(NavigationCell.AIR)))));
        PedestrianRoutePlanner ready = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor target) {
                return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, List.of(from), 0, 0, "clear endpoint");
            }
            public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                assertTrue(request.targets().contains(station));
                return query(request.geometry(), request.start(), station);
            }
        };
        var resumed = FrontierV3ResidentNavigation.captureStep(ready, PedestrianCalculationMemory.empty(), () -> cursor.advance(current)).orElseThrow();
        assertEquals(station, resumed.observation().result().orElseThrow().orElseThrow());
        var blocked = current.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(current.navigationGeometry().observe(
                current.navigationGeometry().revision(), Map.of(head, NavigationObservation.known(NavigationCell.SOLID)))));
        PedestrianRoutePlanner forbidden = (geometry, from, target) -> { throw new AssertionError("known blocked footing needs no route wait"); };
        var refused = FrontierV3ResidentNavigation.captureStep(forbidden, PedestrianCalculationMemory.empty(), () -> cursor.advance(blocked)).orElseThrow();
        assertTrue(refused.observation().result().orElseThrow().isEmpty());
    }

    @Test void unknownTreeContactRequestsOnlyMissingGeometryAndCanResumeAfterPublication() {
        var target = new BlockPosition(15, 70, 10);
        var support = SurfaceAnchor.at(14, 69, 10);
        var head = support.support().offset(0, 2, 0);
        var unknownColumn = new PedestrianGeometryRevision.Region(1, 0);
        var unknownClearance = PedestrianGeometryRevision.Region.at(head);
        class Knowledge implements PedestrianRouteGeometry {
            boolean known;
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 32); }
            public SurfaceAnchor supportAt(int x, int z) {
                return x == support.x() && z == support.z() ? support : null;
            }
            public boolean supportColumnKnown(int x, int z) { return known || x != 16 || z != 10; }
            public boolean clearanceKnown(SurfaceAnchor surface) { return known; }
            public Set<BlockPosition> missingGeometry(SurfaceAnchor surface) {
                return known ? Set.of() : Set.of(head);
            }
            public boolean blocked(SurfaceAnchor surface) { return true; }
        }
        var knowledge = new Knowledge();
        var missing = BlockWorkAccess.assess(knowledge, target, BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
        assertTrue(missing.candidates().isEmpty());
        assertFalse(missing.coverageComplete());
        assertEquals(Map.of(unknownColumn, Set.of(), unknownClearance, Set.of(head)), missing.missingGeometry());

        var tree = fixture().felling().tree();
        var request = new io.farfrontier.palemirror.frontier.v3.model.ownership.TimberWorkSelection.ContactSurvey(new SubjectId("item:test-axe"), tree, missing.missingGeometry(), "revision");
        var work = new FrontierV3OwnedForestryWork.ContactSurveyWork(request);
        var futures = new HashMap<PedestrianGeometryRevision.Region, java.util.concurrent.CompletableFuture<FrontierV3NavigationTerrain.Prospect>>();
        var wakes = new java.util.concurrent.atomic.AtomicInteger();
        var pending = work.advance((region, points) -> {
            assertEquals(missing.missingGeometry().get(region), points);
            if (region.equals(unknownColumn)) return Optional.empty();
            assertFalse(futures.containsKey(region));
            var future = new java.util.concurrent.CompletableFuture<FrontierV3NavigationTerrain.Prospect>();
            futures.put(region, future);
            return Optional.of(future);
        }, wakes::incrementAndGet);
        assertEquals(FrontierV3OwnedForestryWork.ContactSurveyWork.State.PENDING, pending);
        futures.get(unknownClearance).complete(null);
        assertEquals(1, wakes.get());
        assertEquals(FrontierV3OwnedForestryWork.ContactSurveyWork.State.PENDING, work.advance((region, points) -> {
            assertEquals(unknownColumn, region);
            var future = new java.util.concurrent.CompletableFuture<FrontierV3NavigationTerrain.Prospect>();
            futures.put(region, future);
            return Optional.of(future);
        }, wakes::incrementAndGet));
        futures.get(unknownColumn).complete(null);
        assertTrue(work.terminal());
        assertEquals(FrontierV3OwnedForestryWork.ContactSurveyWork.State.READY,
                work.advance((region, points) -> { throw new AssertionError("observed contact must not resubmit"); }, wakes::incrementAndGet));
        assertEquals(2, wakes.get());
        knowledge.known = true;
        var observed = BlockWorkAccess.assess(knowledge, target, BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
        assertTrue(observed.coverageComplete());
        assertTrue(observed.candidates().isEmpty(), "known blocked clearance does not become admissible from survey alone");
        assertTrue(observed.missingGeometry().isEmpty());
    }

}
