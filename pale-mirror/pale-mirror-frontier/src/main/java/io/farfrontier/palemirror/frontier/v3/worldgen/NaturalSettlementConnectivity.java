package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;

/** Optional read-only audit of declared survey links; not a world admission requirement.
 * A walking proof grants no road, order or shipment. */
public final class NaturalSettlementConnectivity {
    public static List<PedestrianPathProof> require(FrontierWorldState state) {
        var bootstrap=state.bootstrap();
        if(bootstrap.ruleset().genesis().provider()!=WorldGenesisSpec.Provider.NATURAL_NOISE)
            throw new IllegalArgumentException("natural connectivity requires declared natural geography");
        var links=bootstrap.ruleset().genesis().natural().orElseThrow().connections(bootstrap.settlements().size());
        var proofs=new ArrayList<PedestrianPathProof>();
        for(var link:links) {
            var endpoints=List.of(bootstrap.settlements().get(link.from()),bootstrap.settlements().get(link.to())).stream().map(home ->
                    state.inventory().containers().get(FrontierWorldState.depotId(home.id())).storage().orElseThrow().endpoint()).toList();
            var knowledge=ShipmentEndpointComposition.knowledge(state,endpoints).forProfile(UnitNavigationProfile.VILLAGER);
            proofs.add(knowledge.plannedItinerary(endpoints.getFirst().station(),endpoints.getLast().station()));
        }
        return List.copyOf(proofs);
    }
    private NaturalSettlementConnectivity() { }
}
