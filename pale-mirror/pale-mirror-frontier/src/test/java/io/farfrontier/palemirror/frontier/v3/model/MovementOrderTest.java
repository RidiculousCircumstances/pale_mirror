package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MovementOrderTest {
    @Test
    void declaredDestinationBecomesAWorkNeutralOrderWithBoundedKnownRoute() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:movement-order"), 71L);
        var target = SurfaceAnchor.at(bootstrap.bounds().minX() + 20, 63, bootstrap.bounds().minZ() + 20);
        var start = SurfaceAnchor.at(target.x() + 2, target.y(), target.z());
        var order = order(target);
        List<SurfaceAnchor> route = KnownPedestrianNavigation.route(bootstrap, start,
                order, Set.of(), (x, z) -> SurfaceAnchor.at(x, target.y(), z));
        assertEquals(start, route.getFirst());
        assertEquals(target, route.getLast());
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> KnownPedestrianNavigation.route(bootstrap, start, order,
                        Set.of(start.support().offset(0, 1, 0)), (x, z) -> SurfaceAnchor.at(x, target.y(), z)),
                "a blocked starting body cannot be accepted as a zero-length route");
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> KnownPedestrianNavigation.route(bootstrap, start, order,
                        Set.of(target.support().offset(0, 1, 0)), (x, z) -> SurfaceAnchor.at(x, target.y(), z)),
                "a blocked work station cannot be reported as reached");
    }

    @Test
    void routeOrderCannotSilentlyChangeCapabilityOrArrivalContract() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:movement-order"), 71L);
        var target = SurfaceAnchor.at(bootstrap.bounds().minX() + 20, 63, bootstrap.bounds().minZ() + 20);
        var order = order(target);
        assertThrows(IllegalArgumentException.class,
                () -> new MovementOrder(order.ownerId(), order.actorId(), order.goalOrdinal(),
                        order.goalRevision(), List.of(order.legalStations().getFirst(),
                                SurfaceAnchor.at(target.x() + 2, target.y(), target.z())),
                        order.capability(), MovementOrder.ArrivalPolicy.EXACT_STATION));
        MovementOrder rail = new MovementOrder(order.ownerId(), order.actorId(), order.goalOrdinal(),
                order.goalRevision(), order.legalStations(), TraversalCapability.RAIL_VEHICLE,
                order.arrivalPolicy());
        assertThrows(IllegalArgumentException.class,
                () -> KnownPedestrianNavigation.route(bootstrap,
                        SurfaceAnchor.at(target.x() + 2, target.y(), target.z()), rail,
                        Set.of(), (x, z) -> SurfaceAnchor.at(x, order.legalStations().getFirst().y(), z)));
    }

    @Test
    void malformedSurveyIsNotReclassifiedAsOrdinaryRouteUnavailability() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:movement-order"), 71L);
        var target = SurfaceAnchor.at(bootstrap.bounds().minX() + 20, 63, bootstrap.bounds().minZ() + 20);
        var order = order(target);
        SurfaceAnchor start = SurfaceAnchor.at(target.x() + 2, target.y(), target.z());
        IllegalArgumentException malformed = new IllegalArgumentException("invalid retained terrain survey");
        assertEquals(malformed, assertThrows(IllegalArgumentException.class,
                () -> KnownPedestrianNavigation.route(bootstrap, start, order, Set.of(),
                        (x, z) -> { throw malformed; })));
    }
    private static MovementOrder order(SurfaceAnchor target) {
        return new MovementOrder(new SubjectId("work:movement-owner"), new SubjectId("resident:movement-actor"),
                3, 7, List.of(target), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
    }

}
