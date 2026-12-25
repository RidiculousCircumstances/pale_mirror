package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;

final class ExtractionServiceBoundaries implements ServiceBoundaryProvider {
    private final ServicePointGeometryCache geometry = new ServicePointGeometryCache();
    @Override public ServicePointId.Kind kind() { return ServicePointId.Kind.EXTRACTIVE_STORAGE; }
    @Override public Object version(FrontierWorldState state) { return state.inventory().containers(); }
    @Override public List<Declaration> declarations(FrontierWorldState state) {
        return state.inventory().containers().values().stream()
                .filter(container -> container.purpose() == ContainerPurpose.EXTRACTIVE_STORAGE)
                .map(container -> endpoint(state, container.id())).map(endpoint -> new Declaration(
                    new ServicePointId(kind(), endpoint.settlementId(), endpoint.containerId()),
                    new ServiceAccessBoundary(Set.of(endpoint.station())))).toList();
    }
    private ShipmentEndpoint.ExtractiveSite endpoint(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId container) {
        var declared = state.inventory().containers().get(container).storage().orElseThrow().endpoint();
        if (!(declared instanceof ShipmentEndpoint.ExtractiveSite endpoint))
            throw new IllegalArgumentException("extractive storage lacks its declared endpoint");
        ShipmentEndpointComposition.validate(state, endpoint);
        return endpoint;
    }
    @Override public KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state, Declaration declaration) {
        declaration.identity().validate(state.inventory());
        return KnownPedestrianRouteKnowledge.forFrontier(state);
    }
    @Override public ServiceAccessPoint geometry(FrontierWorldState state, Declaration declaration) {
        return geometry.get(declaration.pointId(), request(state, declaration), knowledge(state, declaration), knowledge(state,declaration), FacilityPedestrianContacts.of(state.bootstrap()).noParking());
    }
    @Override public GeometryPreparation prepareTurnover(FrontierWorldState state,Declaration declaration) {
        var known=knowledge(state,declaration);
        return new GeometryPreparation(declaration.identity(),geometry.prepare(declaration.pointId(),request(state,declaration),
                known,known,FacilityPedestrianContacts.of(state.bootstrap()).noParking()));
    }
    @Override public SearchFootprint searchFootprint(FrontierWorldState state, Declaration declaration) {
        return request(state, declaration).searchFootprint();
    }
    private ServicePointGeometryCache.Request request(FrontierWorldState state, Declaration declaration) {
        var endpoint = endpoint(state, declaration.pointId());
        return new ServicePointGeometryCache.Request(
                endpoint.siteId(), endpoint.settlementId(), endpoint.station(), declaration.boundary(),
                endpoint.station(), List.of(), 0, false);
    }
}
