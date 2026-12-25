package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocalGeometryPreparationTest {
    @Test void completedRouteKeepsOnlyItsDeclaredRegionsButRejectsUnknownHaloAndStructuralChanges() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:route-inputs"), 140L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var origin = state.bootstrap().settlements().getFirst().structures().getFirst().anchor();
        var first = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region.at(origin);
        var lastPoint = origin.offset(128, 0, 128);
        var last = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region.at(lastPoint);
        var halo = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(first.x() + 1, first.z());
        var footprint = java.util.Set.of(first, last, halo);
        var remotePoint = origin.offset(64, 0, 64);
        var remote = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry().observe(
                state.navigationGeometry().revision(), Map.of(remotePoint, NavigationObservation.known(NavigationCell.SOLID)))));
        assertTrue(KnownPedestrianRouteKnowledge.sameGeometryInputs(state, remote, footprint),
                "a gap in a sparse route footprint is not a dependency just because its enclosing rectangle contains it");
        for (var position : java.util.List.of(lastPoint, new BlockPosition(halo.x() * 16, origin.y(), halo.z() * 16))) {
            for (var observation : java.util.List.of(NavigationObservation.known(NavigationCell.SOLID),
                    NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING))) {
                var changed = remote.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(remote.navigationGeometry().observe(
                        remote.navigationGeometry().revision(), Map.of(position, observation))));
                assertFalse(KnownPedestrianRouteKnowledge.sameGeometryInputs(remote, changed, footprint));
            }
        }
        var structural = remote.recordPhysicalDelta(new PhysicalDelta(remotePoint, PhysicalDeltaKind.UNKNOWN_SCAR,
                java.util.Optional.empty(), java.util.Optional.empty(), "test:changed-access"));
        assertFalse(KnownPedestrianRouteKnowledge.sameGeometryInputs(remote, structural, footprint));
        assertThrows(IllegalArgumentException.class, () -> KnownPedestrianRouteKnowledge.sameGeometryInputs(state, state, java.util.Set.of()));
    }
    @Test void localBirthPreparationSurvivesRemoteObservationButNotALocalEditOrUnknownCell() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:local-birth-inputs"), 140L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var origin = state.bootstrap().settlements().getFirst().structures().getFirst().anchor();
        var area = new WorldBounds(origin.x() - 4, origin.z() - 4, 9, 9);
        var remote = origin.offset(64, 0, 64);
        var observed = state.navigationGeometry().observe(state.navigationGeometry().revision(),
                Map.of(remote, NavigationObservation.known(NavigationCell.AIR)));
        var current = state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(observed));
        assertTrue(KnownPedestrianRouteKnowledge.sameGeometryInputs(state, current, area),
                "a remote native observation must not reschedule every resident's bounded placement search");
        for (var fact : java.util.List.of(NavigationObservation.known(NavigationCell.SOLID),
                NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING))) {
            var changed = observed.observe(observed.revision(), Map.of(origin, fact));
            var local = current.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(changed));
            assertFalse(KnownPedestrianRouteKnowledge.sameGeometryInputs(current, local, area),
                    "both a changed obstacle and a missing native fact reopen local placement preparation");
        }
        var replaced = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:foreign-birth-inputs"), 140L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        assertFalse(KnownPedestrianRouteKnowledge.sameGeometryInputs(state, replaced, area), "a foreign world cannot inherit the prepared region");
    }
}
