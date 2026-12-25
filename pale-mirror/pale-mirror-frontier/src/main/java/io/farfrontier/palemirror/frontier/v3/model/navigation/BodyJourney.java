package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;

/** Body-owned clock and projected position. A forecast position grants no stock or service contact. */
public sealed interface BodyJourney permits TimedKnownRoute, GeographicJourney, WaterJourney {
    MovementOrder order();
    long authorityEpoch();
    long departedAtTick();
    long arrivalTick();
    boolean arrivedBy(long tick);
    TravelCorridor.Point pointAt(long tick);
    int waypointCount();
}
