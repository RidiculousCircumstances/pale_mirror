package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** The next COLD leg toward a goal, as the server's body host selects it: the dry way to the goal or to a
 * shore, and from that shore one water crossing. After landfall the job asks again from the far bank. */
record BodyWalk(BodyJourney journey, Optional<ActorBodyOwnerEvent.ColdSettled> settling) {

    static BodyWalk toward(PedestrianRouteRequest request, ActorLocation origin,
            MovementOrder order, long tick, long ticksPerEdge, long generation, ActorBodyTravel.Vacancy vacancy) {
        var found = KnownPedestrianNavigation.approach(request);
        if (found.waterCrossing().isPresent() && found.route().size() == 1) {
            var crossing = found.waterCrossing().orElseThrow();
            var contact = origin.contact().equals(crossing.entry()) ? Optional.<ActorBodyOwnerEvent.ColdSettled>empty()
                    : Optional.of(new ActorBodyOwnerEvent.ColdSettled(vacancy, origin.body(), crossing.entry()));
            return new BodyWalk(WaterJourney.depart(order, crossing, tick, 1d / ticksPerEdge, generation), contact);
        }
        if (found.status() != PedestrianRouteResult.Status.FOUND && found.waterCrossing().isEmpty())
            throw new IllegalStateException("complete route request returned an unfinished walk to " + order.legalStations());
        var goal = found.status() == PedestrianRouteResult.Status.FOUND ? order : ActorMovement.segmentOrder(order, found.route().getLast());
        return new BodyWalk(new TimedKnownRoute(goal, found.route(), tick, ticksPerEdge, generation), Optional.empty());
    }

    /** The far bank of an unchanged crossing. A crossing blocked behind the swimmer needs the server's pause and
     * retreat, which COLD simulation does not have: the run stops instead of inventing a landing. */
    static ActorBodyOwnerEvent.WaterLanded landing(ActorBodyTravel travel, WaterJourney water, PedestrianRouteGeometry current, long tick) {
        var check = WaterCrossingSearch.validatePath(current, water.crossing(), water.trajectory().corridor(), water.targetShore());
        WaterCrossingSearch.Result result;
        do result = check.advance(4096, () -> true); while (result.status() == WaterCrossingSearch.Status.PLANNING);
        if (result.status() != WaterCrossingSearch.Status.FOUND)
            throw new UnsupportedOperationException("water crossing changed under a swimmer at " + tick + ": " + result.status());
        return new ActorBodyOwnerEvent.WaterLanded(travel, water.targetShore(), tick);
    }
}
