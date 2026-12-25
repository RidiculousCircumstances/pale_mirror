package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** The onward route a loaded resident will need, described before anyone starts walking it. */
public final class OnwardApproach {
    private OnwardApproach() { }

    public static PedestrianRouteRequest request(SubjectId home, KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor pickup, SurfaceAnchor receiver) {
        return knowledge.localPlaceRequest(home, pickup, List.of(receiver), PedestrianRouteExtent.ACTIVITY_SEGMENT);
    }

    public static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry, ShipmentEndpoint endpoint) {
        if (endpoint instanceof ShipmentEndpoint.ProductionPort port)
            return PedestrianLocalDeparture.interiorPassages(geometry, port.settlementId(), port.spec().workerStation());
        return ShipmentEndpointComposition.passages(geometry, endpoint);
    }

    public static KnownPedestrianRouteKnowledge knowledge(FrontierWorldState geometry,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> passages, UnitNavigationProfile profile) {
        return (passages.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(geometry)
                : KnownPedestrianRouteKnowledge.forJourney(geometry, passages)).forProfile(profile);
    }
}
