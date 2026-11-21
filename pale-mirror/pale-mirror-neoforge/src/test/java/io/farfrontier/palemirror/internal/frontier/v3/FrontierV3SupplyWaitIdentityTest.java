package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3SupplyWaitIdentityTest {
    @Test void anUnavailableOriginClosesItsProposalWithoutFailingTheSharedNativeTurn() {
        var refused = java.util.concurrent.CompletableFuture.supplyAsync(() -> FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new KnownPedestrianNavigation.RouteUnavailable("retained departure violates known hard scope");
        }));
        var result = refused.join().orElseThrow();
        assertTrue(result.complete()); assertTrue(result.selected().isEmpty());
        assertTrue(result.gate().contains("retained departure"), "retain the diagnostic cause without authorizing a transfer");
        assertTrue(FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.PLANNING, "still preparing");
        }).isEmpty(), "pending work must not become a conclusive refusal");
        assertThrows(IllegalStateException.class, () -> FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new IllegalStateException("unexpected calculation failure");
        }), "unexpected errors must remain visible");
    }
    @Test void abandoningHungryResidentsMealSearchCannotDeleteTheirProductionWait() {
        var world = new WorldId("test:independent-supply-waits"); var home = new SubjectId("settlement:one"); var actor = new SubjectId("resident:one");
        var meal = new ActorExecutionId(actor, ActorActivityKind.MEAL, new SubjectId("claim:meal"), 7);
        var work = new ActorExecutionId(actor, ActorActivityKind.PRODUCTION, new SubjectId("work:production"), 7);
        var mealKey = FrontierV3OwnedSupplyPlanning.waitKey(world, home, meal, 2, 1);
        var workKey = FrontierV3OwnedSupplyPlanning.waitKey(world, home, work, 2, 1);
        var waits = new PedestrianPreparationWaitIndex();
        var pending = new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(false, List.of(), PedestrianCalculationMemory.empty()), Map.of());
        waits.retain(mealKey, pending); waits.retain(workKey, pending);
        waits.remove(mealKey);
        assertTrue(waits.contains(workKey), "a competing proposal cannot retire the producer's route subscription");
        assertNotEquals(workKey, FrontierV3OwnedSupplyPlanning.waitKey(world, home, work, 3, 1), "separate material goals cannot alias");
        assertNotEquals(workKey, FrontierV3OwnedSupplyPlanning.waitKey(world, home,
                new ActorExecutionId(actor, ActorActivityKind.PRODUCTION, new SubjectId("work:replacement"), 7), 2, 1));
    }
}
