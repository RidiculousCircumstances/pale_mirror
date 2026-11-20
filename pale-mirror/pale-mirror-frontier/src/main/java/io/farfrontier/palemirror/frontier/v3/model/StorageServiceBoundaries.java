package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;

/** Ordinary declared storage participates in the same access/clearance protocol as existing service points. */
final class StorageServiceBoundaries implements ServiceBoundaryProvider {
    private final ServicePointGeometryCache geometries = new ServicePointGeometryCache();
    private final ImmutableInputView<Map<Region,
            List<ContainerRecord>>> byRegion = new ImmutableInputView<>();
    private final ImmutableInputView<Object> versions=new ImmutableInputView<>();
    @Override public ServicePointId.Kind kind() { return ServicePointId.Kind.RESOURCE_STORAGE; }
    @Override public Object version(FrontierWorldState state) { return versions.get(List.of(state.inventory().containers(),state.inventory().surfaces()),Object::new); }
    @Override public List<Declaration> declarations(FrontierWorldState state) {
        return state.inventory().containers().values().stream().filter(record -> record.purpose() == ContainerPurpose.RESOURCE_STORAGE)
                .map(record -> declared(state, record)).toList();
    }
    private Declaration declared(FrontierWorldState state, ContainerRecord record) {
        var endpoint = endpoint(state, record.id());
        return new Declaration(new ServicePointId(kind(), endpoint.settlementId(), endpoint.containerId()),
                StorageInteractionStations.boundary(state.inventory().surfaces().get(record.id()).position()),
                ShipmentEndpointComposition.supportingFacility(state, endpoint).map(facility -> {
                    var area = facility.placement().volume(facility.definition().fabric());
                    return new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(area.min(), area.max().offset(-1, -1, -1));
                }));
    }
    @Override public List<Declaration> occupiedDeclarations(FrontierWorldState state, Collection<SurfaceAnchor> contacts) {
        if (contacts.isEmpty()) return List.of();
        var index = byRegion.get(List.of(state.inventory().containers(), state.inventory().surfaces()), () -> {
            var result = new HashMap<Region, List<ContainerRecord>>();
            for (var record : state.inventory().containers().values()) {
                if (record.purpose() != ContainerPurpose.RESOURCE_STORAGE) continue;
                var surface = state.inventory().surfaces().get(record.id());
                if (surface == null || surface.status() == ContainerSurfaceStatus.RETIRED) continue;
                var region = Region.at(surface.position());
                result.computeIfAbsent(region, ignored -> new ArrayList<>()).add(record);
            }
            result.replaceAll((region, values) -> List.copyOf(values)); return Collections.unmodifiableMap(result);
        });
        var found = new LinkedHashMap<SubjectId, Declaration>();
        // The physical reach is below one region. Neighbour regions cover seams,
        // including negative coordinates; height is checked by the exact envelope.
        for (var contact : contacts) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            var region = new Region((contact.x() >> 4) + dx, (contact.z() >> 4) + dz);
            for (var record : index.getOrDefault(region, List.of())) {
                if (found.containsKey(record.id())) continue;
                var position = state.inventory().surfaces().get(record.id()).position();
                if (BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(contact, position))
                    found.put(record.id(), declared(state, record));
            }
        }
        return List.copyOf(found.values());
    }
    private ShipmentEndpoint.Storage endpoint(FrontierWorldState state, SubjectId id) {
        var policy = state.inventory().containers().get(id).storage().orElseThrow();
        if (!(policy.endpoint() instanceof ShipmentEndpoint.Storage storage))
            throw new IllegalArgumentException("ordinary resource storage has no declared storage access geometry");
        ShipmentEndpointComposition.validate(state, storage); return storage;
    }
    @Override public KnownPedestrianRouteKnowledge knowledge(FrontierWorldState state, Declaration declaration) {
        declaration.identity().validate(state.inventory());
        return ShipmentEndpointComposition.knowledge(state, List.of(endpoint(state, declaration.pointId())));
    }
    @Override public ServiceAccessPoint geometry(FrontierWorldState state, Declaration declaration) {
        var contact = ShipmentEndpointComposition.interactionStation(state, endpoint(state, declaration.pointId()));
        return geometries.get(declaration.pointId(), request(state, declaration).atStation(contact), knowledge(state, declaration),
                KnownPedestrianRouteKnowledge.forPublicJourney(state,declaration.settlementId(),List.of()),
                FacilityPedestrianContacts.of(state.bootstrap()).noParking());
    }
    @Override public GeometryPreparation prepareTurnover(FrontierWorldState state,Declaration declaration) {
        return new GeometryPreparation(declaration.identity(),geometries.prepare(declaration.pointId(),request(state,declaration),
                knowledge(state,declaration),KnownPedestrianRouteKnowledge.forPublicJourney(state,declaration.settlementId(),List.of()),
                FacilityPedestrianContacts.of(state.bootstrap()).noParking()));
    }
    @Override public SearchFootprint searchFootprint(FrontierWorldState state, Declaration declaration) {
        return request(state, declaration).searchFootprint();
    }
    private ServicePointGeometryCache.Request request(FrontierWorldState state, Declaration declaration) {
        var endpoint = endpoint(state, declaration.pointId());
        int population = SettlementServiceAccessPoints.population(state, endpoint.settlementId());
        return new ServicePointGeometryCache.Request(
                endpoint.facilityId().orElse(endpoint.containerId()), endpoint.settlementId(), endpoint.station(),
                declaration.boundary(), endpoint.exteriorApproach(), List.of(endpoint.exteriorApproach()), population, true);
    }
}
