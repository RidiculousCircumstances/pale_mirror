package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocalGeometryPreparationTest {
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
