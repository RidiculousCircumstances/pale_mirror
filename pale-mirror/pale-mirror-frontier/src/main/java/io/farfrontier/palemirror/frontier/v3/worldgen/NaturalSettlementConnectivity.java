package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;

/** Read-only initial geography admission. A walking proof grants no road, order or shipment. */
public final class NaturalSettlementConnectivity {
    public static PedestrianPathProof require(FrontierWorldState state) {
        if(state.bootstrap().ruleset().genesis().provider()!=WorldGenesisSpec.Provider.NATURAL_NOISE
                || state.bootstrap().settlements().size()!=2)
            throw new IllegalArgumentException("natural connectivity requires the declared two-settlement geography");
        var endpoints=state.bootstrap().settlements().stream().map(home ->
                state.inventory().containers().get(FrontierWorldState.depotId(home.id())).storage().orElseThrow().endpoint()).toList();
        var knowledge=ShipmentEndpointComposition.knowledge(state,endpoints).forProfile(UnitNavigationProfile.VILLAGER);
        var from=endpoints.getFirst().station();var to=endpoints.getLast().station();
        return knowledge.plannedItinerary(from,to);
    }
    private NaturalSettlementConnectivity() { }
}
