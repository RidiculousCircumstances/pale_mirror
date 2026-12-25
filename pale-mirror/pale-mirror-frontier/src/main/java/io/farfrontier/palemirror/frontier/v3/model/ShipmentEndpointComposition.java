package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;

/** Facility capabilities validate a declared physical station; carriers do not guess geometry. */
public final class ShipmentEndpointComposition {
    private static final ImmutableInputView<Map<Region, List<ShipmentEndpoint>>> DEPARTURES = new ImmutableInputView<>();
    private static final List<ShipmentEndpointPort> PROVIDERS = List.of(new DepotShipmentEndpointPort(), new ExtractiveShipmentEndpointPort(),
            new StorageShipmentEndpointPort(), new ProductionShipmentEndpointPort());
    private static final Map<ShipmentEndpoint.Kind, ShipmentEndpointPort> PORTS = PROVIDERS.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(ShipmentEndpointPort::kind, value -> value));
    static {
        if (!PORTS.keySet().equals(EnumSet.allOf(ShipmentEndpoint.Kind.class)))
            throw new IllegalArgumentException("missing shipment endpoint capability");
    }
    private static ShipmentEndpointPort port(ShipmentEndpoint endpoint) {
        var port = PORTS.get(endpoint.kind());
        if (port == null) throw new IllegalArgumentException("unregistered shipment endpoint provider");
        return port;
    }
    /** Explicit consumer access to finished output; INPUT/FUEL remain producer-owned. */
    public static Optional<ShipmentEndpoint> withdrawal(FrontierBootstrap bootstrap, ContainerRecord container,
            io.farfrontier.palemirror.frontier.v3.api.SubjectId home, ResourceCustody custody, boolean productionOutput) {
        if (ResourceStorageSelection.permitsWithdrawal(container, home, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
            return container.storage().map(ResourceStoragePolicy::endpoint).filter(endpoint -> endpoint.custody().equals(custody)).map(value -> value);
        if (!productionOutput || container == null || !container.ownerId().equals(home)) return Optional.empty();
        return container.productionStation().filter(spec -> spec.custody(ActorContainerItemOrder.StationPort.OUTPUT).equals(custody)).map(spec -> {
            var facility = FrontierWorldStateSupport.settlement(bootstrap, home).structures().stream()
                    .filter(value -> value.id().equals(spec.facilityId())).findFirst().orElseThrow();
            return new ShipmentEndpoint.ProductionPort(home, spec, ActorContainerItemOrder.StationPort.OUTPUT,
                    SettlementWorkshopServicePort.forWorkplace(facility, spec.workplaceId()).exteriorApproach());
        });
    }
    public static Object[] validationInputs(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return port(endpoint).validationInputs(state, endpoint);
    }
    static List<ImmutableReferenceIndex.Read<FrontierWorldState>> validationReads(ShipmentEndpoint endpoint) {
        return port(endpoint).validationReads(endpoint);
    }
    public static void validate(FrontierWorldState state, ShipmentEndpoint endpoint) {
        port(endpoint).validate(state, endpoint);
    }
    public static Optional<SettlementStructure> supportingFacility(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return port(endpoint).supportingFacility(state, endpoint);
    }
    static ShipmentReceiverReplacement replacementPolicy(ShipmentEndpoint endpoint) { return port(endpoint).replacementPolicy(); }
    public static KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state, List<ShipmentEndpoint> endpoints) {
        endpoints = List.copyOf(endpoints);
        if (endpoints.isEmpty() || endpoints.size() > 8) throw new IllegalArgumentException("shipment journey needs bounded endpoints");
        var passages = endpoints.stream().flatMap(endpoint -> port(endpoint).passages(state, endpoint).stream()).distinct().toList();
        return passages.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(state) : KnownPedestrianRouteKnowledge.forJourney(state, passages);
    }
    public static SurfaceAnchor exteriorApproach(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return port(endpoint).exteriorApproach(state, endpoint);
    }
    public static List<SurfaceAnchor> stations(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return port(endpoint).stations(state, endpoint);
    }
    public static List<SurfaceAnchor> approachStations(FrontierWorldState state,ShipmentEndpoint endpoint,KnownPedestrianRouteKnowledge actorKnowledge) {
        return port(endpoint).approachStations(state,endpoint,actorKnowledge);
    }
    /** Shared structural validation can check a saved port without constructing a world or searching. */
    public static List<SurfaceAnchor> declaredStations(FrontierBootstrap bootstrap, ShipmentEndpoint endpoint) {
        return port(endpoint).declaredStations(bootstrap, endpoint);
    }
    public static SurfaceAnchor interactionStation(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return port(endpoint).interactionStation(state, endpoint);
    }
    public static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState state, ShipmentEndpoint endpoint) {
        return port(endpoint).passages(state, endpoint);
    }
    /** Nearby fixed declarations only. Providers validate their own contact policy;
     * this index never chooses a task owner or grants a container transaction. */
    static List<KnownPedestrianRouteKnowledge.SettlementPassage> departurePassages(
            FrontierWorldState state, SurfaceAnchor start) {
        var index = DEPARTURES.get(List.of(state.bootstrap(), state.inventory().containers(), state.inventory().surfaces()), () -> {
            var values = new HashMap<Region, List<ShipmentEndpoint>>();
            for (var record : state.inventory().containers().values()) {
                var surface = state.inventory().surfaces().get(record.id());
                if (record.storage().isEmpty() || surface == null || !surface.fixed()
                        || surface.status() == ContainerSurfaceStatus.RETIRED) continue;
                var position = surface.position();
                values.computeIfAbsent(new Region(position.x() >> 4, position.z() >> 4),
                        ignored -> new ArrayList<>()).add(record.storage().orElseThrow().endpoint());
            }
            values.replaceAll((region, endpoints) -> List.copyOf(endpoints));
            return Map.copyOf(values);
        });
        var result = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
        // Six blocks is the maximum admitted physical interaction envelope, not a
        // navigation search radius. Actual reach remains the endpoint provider's.
        for (int x = (start.x() - 6) >> 4; x <= (start.x() + 6) >> 4; x++)
            for (int z = (start.z() - 6) >> 4; z <= (start.z() + 6) >> 4; z++)
                for (var endpoint : index.getOrDefault(new Region(x, z), List.of()))
                    result.addAll(port(endpoint).departurePassages(state, endpoint, start));
        return result.stream().distinct().toList();
    }
    private ShipmentEndpointComposition() { }
}
