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
    private record Result(Optional<SurfaceAnchor> point, PreparedNavigationGeometry.Proof geometry) { }
    private record Search(ActorExecutionId execution, SurfaceAnchor from, SurfaceAnchor previous,
            UnitNavigationProfile profile, CompletableFuture<Result> result) { }
    private Search search;

    Optional<SurfaceAnchor> select(FrontierV3ResidentEnvironment environment, FrontierWorldState geometry,
            ResidentAuthorityState authority, ActorActuationFacts body, ActorExecutionId execution, SurfaceAnchor previous,
            Supplier<List<KnownPedestrianRouteKnowledge.SettlementPassage>> passages,
            Predicate<SurfaceAnchor> available, Runnable ready) {
        var from = body.location().supportingSurface();
        var navigation = body.location().navigationProfile();
        if (search != null && (!search.execution().equals(execution) || !search.from().equals(from)
                || !search.previous().equals(previous) || !search.profile().equals(navigation))) clear();
        // An immutable calculation is allowed to finish while other owners publish.
        // Only its completed local physical proof decides whether it is reusable.
        if (search != null && search.result().isDone()
                && (!matches(search.result().join(), geometry) || search.result().join().point().filter(available.negate()).isPresent())) clear();
        if (search == null) {
            var profile = authority.profile().orElseThrow();
            var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, profile.settlementId());
            var bounds = ServiceAreaDestinations.searchBounds(from, navigation);
            var footprint = new HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region>();
            for (int x = bounds.minX() >> 4; x <= (bounds.maxXExclusive() - 1) >> 4; x++)
                for (int z = bounds.minZ() >> 4; z <= (bounds.maxZExclusive() - 1) >> 4; z++)
                    footprint.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x, z));
            environment.<Result>prepareAssignedSlices(owner, FrontierV3ResidentEnvironment.actionCommand("service-parking", execution), ScheduledExecutionUrgency.ORDINARY,
                    () -> Optional.of(ImmutablePlanningScope.within(() -> {
                        var departure = PedestrianLocalDeparture.forOwnedResident(geometry, profile, body, passages.get());
                        var clearance = ServiceClearanceRoutes.fromOwned(geometry, body, departure, Set.of());
                        var point = ServiceAreaDestinations.select(clearance, execution.actorId(), from, Set.of(previous), available, candidate -> true);
                        return new Result(point, PreparedNavigationGeometry.capture(geometry, footprint));
                    }))).ifPresent(result -> {
                        search = new Search(execution, from, previous, navigation, result);
                        result.whenComplete((ignored, failure) -> ready.run());
                    });
        }
        if (search == null || !search.result().isDone()) return Optional.empty();
        var result = search.result().join();
        if (!matches(result, geometry) || result.point().filter(available.negate()).isPresent()) {
            clear(); ready.run(); return Optional.empty();
        }
        // No negative policy receipt exists: an empty result must not freeze a
        // later vacancy. Retry only on the next ordinary wake, without spinning.
        if (result.point().isEmpty()) clear();
        return result.point();
    }

    boolean selected(ActorExecutionId execution, SurfaceAnchor target, FrontierWorldState geometry, Predicate<SurfaceAnchor> available) {
        return search != null && search.execution().equals(execution)
                && search.result().isDone() && matches(search.result().join(), geometry)
                && search.result().join().point().filter(target::equals).filter(available).isPresent();
    }

    private static boolean matches(Result result, FrontierWorldState geometry) {
        var proof = result.geometry();
        return PreparedNavigationGeometry.find(geometry, proof.regions()).filter(proof::matches).isPresent();
    }
    Map<String, Object> diagnostic() {
        if (search == null) return Map.of("status", "IDLE");
        if (search.result().isCompletedExceptionally()) return Map.of("status", "FAILED");
        return Map.of("status", search.result().isDone() ? "READY" : "PREPARING",
                "from", search.from(), "previous", search.previous(),
                "target", search.result().isDone() ? search.result().join().point().toString() : "");
    }

    void clear() {
        if (search == null) return;
        search.result().cancel(false);
        search = null;
    }
}
