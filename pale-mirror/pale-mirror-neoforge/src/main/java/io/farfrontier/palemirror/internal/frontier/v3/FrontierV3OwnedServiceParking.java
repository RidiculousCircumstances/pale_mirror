package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentAuthorityState;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** A stopped service visitor can find nearby parking using its own declared exit. */
final class FrontierV3OwnedServiceParking {
    private record Search(ActorExecutionId execution, SurfaceAnchor from, SurfaceAnchor previous,
            FrontierWorldState geometry, WorldBounds searchBounds, UnitNavigationProfile profile, CompletableFuture<Optional<SurfaceAnchor>> result) { }
    private Search search;

    Optional<SurfaceAnchor> select(FrontierV3ResidentEnvironment environment, FrontierWorldState geometry,
            ResidentAuthorityState authority, ActorActuationFacts body, ActorExecutionId execution, SurfaceAnchor previous,
            Supplier<List<KnownPedestrianRouteKnowledge.SettlementPassage>> passages,
            Predicate<SurfaceAnchor> available, Runnable ready) {
        var from = body.location().supportingSurface();
        var navigation = body.location().navigationProfile();
        if (search != null && (!search.execution().equals(execution) || !search.from().equals(from)
                || !search.previous().equals(previous) || !search.profile().equals(navigation)
                || !KnownPedestrianRouteKnowledge.sameGeometryInputs(search.geometry(), geometry, search.searchBounds()))) clear();
        if (search == null) {
            var profile = authority.profile().orElseThrow();
            var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, profile.settlementId());
            environment.<Optional<SurfaceAnchor>>prepareOwnerSlices(owner, ScheduledExecutionUrgency.ORDINARY,
                    () -> Optional.of(ImmutablePlanningScope.within(() -> {
                        var departure = PedestrianLocalDeparture.forOwnedResident(geometry, profile, body, passages.get());
                        var clearance = ServiceClearanceRoutes.fromOwned(geometry, body, departure, Set.of());
                        return ServiceAreaDestinations.select(clearance, execution.actorId(), from, Set.of(previous), available, point -> true);
                    }))).ifPresent(result -> {
                        search = new Search(execution, from, previous, geometry, ServiceAreaDestinations.searchBounds(from, navigation), navigation, result);
                        result.whenComplete((ignored, failure) -> ready.run());
                    });
        }
        return search == null || !search.result().isDone() ? Optional.empty() : search.result().join();
    }

    boolean selected(ActorExecutionId execution, SurfaceAnchor target, FrontierWorldState geometry) {
        return search != null && search.execution().equals(execution)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(search.geometry(), geometry, search.searchBounds())
                && search.result().isDone() && search.result().join().filter(target::equals).isPresent();
    }

    void clear() {
        if (search == null) return;
        search.result().cancel(false);
        search = null;
    }
}
