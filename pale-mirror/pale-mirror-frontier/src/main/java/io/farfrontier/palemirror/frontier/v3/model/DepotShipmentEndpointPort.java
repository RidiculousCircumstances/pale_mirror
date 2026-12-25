package io.farfrontier.palemirror.frontier.v3.model;

import java.util.List;

final class DepotShipmentEndpointPort implements ShipmentEndpointPort {
    @Override public ShipmentEndpoint.Kind kind() { return ShipmentEndpoint.Kind.SETTLEMENT_DEPOT; }
    @Override public ShipmentReceiverReplacement replacementPolicy() { return StorageShipmentReceiverReplacement.INSTANCE; }
    @Override public java.util.Optional<SettlementStructure> supportingFacility(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint); return java.util.Optional.of(facility(state, endpoint));
    }
    private SettlementStructure facility(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return facility(state.bootstrap(), endpoint);
    }
    private SettlementStructure facility(FrontierBootstrap bootstrap, ShipmentEndpoint endpoint) {
        if (!(endpoint instanceof ShipmentEndpoint.Depot declared))
            throw new IllegalArgumentException("depot endpoint has a foreign nominal schema");
        var home = FrontierWorldStateSupport.settlement(bootstrap, declared.settlementId());
        return home.structures().stream().filter(value -> value.id().equals(declared.facilityId()) && value.kind() == StructureKind.DEPOT)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("shipment declared an unknown settlement depot"));
    }
    @Override public List<ImmutableReferenceIndex.Read<FrontierWorldState>> validationReads(ShipmentEndpoint endpoint) {
        return List.of(ShipmentEndpointReferences.CONTAINERS.at(endpoint.containerId()));
    }
    @Override public void validate(FrontierWorldState state, ShipmentEndpoint endpoint) {
        var depot = facility(state, endpoint);
        var container = state.inventory().containers().get(endpoint.containerId());
        if (!FrontierWorldState.depotId(endpoint.settlementId()).equals(endpoint.containerId())
                || container == null || container.purpose() != ContainerPurpose.SETTLEMENT_DEPOT
                || container.storage().isEmpty()
                || !container.storage().orElseThrow().endpoint().withStation(endpoint.station()).equals(endpoint)
                || !SettlementDepotServicePort.forDepot(depot).ownedAccessSurfaces().contains(endpoint.station()))
            throw new IllegalArgumentException("shipment endpoint is not a declared depot service station");
    }
    @Override public List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint);
        return List.of(new KnownPedestrianRouteKnowledge.SettlementPassage(endpoint.settlementId(),
                new KnownPedestrianRouteKnowledge.Passage(facility(state, endpoint), KnownPedestrianRouteKnowledge.Passage.Reach.PUBLIC_ACCESS)));
    }
    @Override public SurfaceAnchor exteriorApproach(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint); return SettlementDepotServicePort.forDepot(facility(state, endpoint)).exteriorApproach();
    }
    @Override public List<SurfaceAnchor> stations(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint); return declaredStations(state.bootstrap(), endpoint);
    }
    @Override public List<SurfaceAnchor> declaredStations(FrontierBootstrap bootstrap, ShipmentEndpoint endpoint) {
        return SettlementDepotServicePort.forDepot(facility(bootstrap, endpoint)).stations();
    }
    @Override public SurfaceAnchor interactionStation(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint); return SettlementDepotServicePort.forDepot(facility(state, endpoint)).serviceSurface();
    }
}
