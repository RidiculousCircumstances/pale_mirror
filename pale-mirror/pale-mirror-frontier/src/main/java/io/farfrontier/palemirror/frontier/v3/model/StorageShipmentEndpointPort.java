package io.farfrontier.palemirror.frontier.v3.model;

import java.util.List;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;

/** Registered ordinary storage geometry; the logistics coordinator does not interpret buildings. */
final class StorageShipmentEndpointPort implements ShipmentEndpointPort {
    private static final int CONTACT_SEARCH_RADIUS=16;
    private record ContactQuery(ShipmentEndpoint.Storage endpoint,BlockPosition position) { }
    private record Contact(java.util.Optional<PedestrianGeometryRevision> revision,SurfaceAnchor station,
                           java.util.Set<PedestrianGeometryRevision.Region> dependencies) { }
    private static final ImmutableResultView<ContactQuery,java.util.concurrent.atomic.AtomicReference<Contact>> CONTACTS = new ImmutableResultView<>(512);
    @Override public ShipmentEndpoint.Kind kind() { return ShipmentEndpoint.Kind.DECLARED_STORAGE; }
    @Override public ShipmentReceiverReplacement replacementPolicy() { return StorageShipmentReceiverReplacement.INSTANCE; }
    @Override public java.util.Optional<SettlementStructure> supportingFacility(FrontierWorldState state, ShipmentEndpoint endpoint) {
        var storage = declaration(state, endpoint);
        return storage.facilityId().map(id -> facility(state, storage));
    }
    private ShipmentEndpoint.Storage declaration(FrontierWorldState state, ShipmentEndpoint endpoint) {
        if (!(endpoint instanceof ShipmentEndpoint.Storage storage))
            throw new IllegalArgumentException("storage endpoint has a foreign nominal schema");
        var container = state.inventory().containers().get(storage.containerId());
        var surface = state.inventory().surfaces().get(storage.containerId());
        if (container == null || surface == null || !container.ownerId().equals(storage.settlementId())
                || container.storage().isEmpty() || !container.storage().orElseThrow().endpoint().withStation(storage.station()).equals(storage)
                || !surface.fixed() || !BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(storage.station(), surface.position()))
            throw new IllegalArgumentException("storage endpoint lost its exact declared owner, policy or reachable surface");
        return storage;
    }
    @Override public List<ImmutableReferenceIndex.Read<FrontierWorldState>> validationReads(ShipmentEndpoint endpoint) {
        return List.of(ShipmentEndpointReferences.CONTAINERS.at(endpoint.containerId()),
                ShipmentEndpointReferences.SURFACES.at(endpoint.containerId()));
    }
    @Override public void validate(FrontierWorldState state, ShipmentEndpoint endpoint) {
        var storage = declaration(state, endpoint);
        if (storage.facilityId().isPresent()) facility(state, storage);
    }
    private SettlementStructure facility(FrontierWorldState state, ShipmentEndpoint.Storage storage) {
        return FrontierWorldStateSupport.settlement(state.bootstrap(), storage.settlementId()).structures().stream()
                .filter(value -> storage.facilityId().filter(value.id()::equals).isPresent()).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("storage access lost its declared facility"));
    }
    @Override public List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState state, ShipmentEndpoint endpoint) {
        var storage = declaration(state, endpoint);
        // A registered in-building container grants its declared interaction passage,
        // including threshold/interior floors. This is walking knowledge, not a machine,
        // resource or service permit; witnessed obstructions remain hard barriers.
        return storage.facilityId().isEmpty() ? List.of() : List.of(new KnownPedestrianRouteKnowledge.SettlementPassage(
                storage.settlementId(), new KnownPedestrianRouteKnowledge.Passage(facility(state, storage),
                    KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)));
    }
    @Override public List<KnownPedestrianRouteKnowledge.SettlementPassage> departurePassages(
            FrontierWorldState state, ShipmentEndpoint endpoint, SurfaceAnchor start) {
        var storage = declaration(state, endpoint);
        var position = state.inventory().surfaces().get(storage.containerId()).position();
        if (!BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(start, position)) return List.of();
        // A selected contact may differ from the retained preferred station. Its
        // exact container/facility declaration survives both a return and interruption.
        return passages(state, storage.withStation(start));
    }
    @Override public SurfaceAnchor exteriorApproach(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint); return ((ShipmentEndpoint.Storage) endpoint).exteriorApproach();
    }
    @Override public List<SurfaceAnchor> stations(FrontierWorldState state,ShipmentEndpoint endpoint) {
        validate(state,endpoint); return List.of(endpoint.station());
    }
    @Override public List<SurfaceAnchor> approachStations(FrontierWorldState state,ShipmentEndpoint endpoint,KnownPedestrianRouteKnowledge actorKnowledge) {
        validate(state,endpoint);
        var position=state.inventory().surfaces().get(endpoint.containerId()).position();
        return actorKnowledge.interactionStations(position,BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN);
    }
    @Override public List<SurfaceAnchor> declaredStations(FrontierBootstrap bootstrap, ShipmentEndpoint endpoint) {
        if (!(endpoint instanceof ShipmentEndpoint.Storage))
            throw new IllegalArgumentException("storage endpoint has a foreign nominal schema");
        return List.of(endpoint.station());
    }
    @Override public SurfaceAnchor interactionStation(FrontierWorldState state, ShipmentEndpoint endpoint) {
        validate(state, endpoint);
        var knowledge = ShipmentEndpointComposition.knowledge(state, List.of(endpoint))
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        var storage=(ShipmentEndpoint.Storage)endpoint;
        var position=state.inventory().surfaces().get(endpoint.containerId()).position();
        var retained=CONTACTS.get(List.of(state.bootstrap()),new ContactQuery(storage,position),
                java.util.concurrent.atomic.AtomicReference::new);
        var before=retained.get();
        if(before!=null && compatible(before,knowledge))return before.station();
        SurfaceAnchor selected;
        if (knowledge.clearStation(endpoint.station())) selected=endpoint.station();
        // Old authored records can prefer the top of a lower barrel. Resolve an
        // actual connected contact for every consumer, including meals, without
        // changing that container's identity, contents or retained physical effects.
        else {
            var candidates = approachStations(state, endpoint, knowledge);
            var exterior = storage.exteriorApproach();
            var targets = java.util.Set.copyOf(candidates);
            selected=targets.isEmpty()?endpoint.station():io.farfrontier.palemirror.frontier.v3.model.geometry.ReachableSurfaceArea.select(
                knowledge.geometry(), List.of(exterior), exterior, CONTACT_SEARCH_RADIUS, 1, 4096, targets::contains).selected().stream().findFirst()
                // No positive geometry proof: keep an unresolved hint. Navigation
                // still rejects it; this does not declare the old contact usable.
                .orElse(endpoint.station());
        }
        // A remote field edit does not change this local contact. Retain only
        // walking facts under the complete profile/scope and exact regional versions.
        var dependencies=dependencies(storage,position);
        retained.compareAndSet(before,new Contact(knowledge.geometry().regionalRevision().map(value->value.restrictedTo(dependencies)),selected,dependencies));
        return selected;
    }
    private static boolean compatible(Contact before,KnownPedestrianRouteKnowledge knowledge) {
        var previous=before.revision();var current=knowledge.geometry().regionalRevision();
        return previous.isPresent() && current.isPresent()
                && current.orElseThrow().matches(previous.orElseThrow(),before.dependencies());
    }
    private static java.util.Set<PedestrianGeometryRevision.Region> dependencies(ShipmentEndpoint.Storage endpoint,BlockPosition position) {
        var regions=new java.util.HashSet<PedestrianGeometryRevision.Region>();
        // Search reads one neighbour beyond its radius; exact body collision has
        // another one-cell halo. Candidate contacts separately read the target's reach envelope.
        include(regions,endpoint.exteriorApproach().support(),CONTACT_SEARCH_RADIUS+2);
        include(regions,position,Math.ceilDiv(BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.radiusMilli(),1000)+1);
        return java.util.Set.copyOf(regions);
    }
    private static void include(java.util.Set<PedestrianGeometryRevision.Region> regions,BlockPosition center,int radius) {
        for(int x=(int)(((long)center.x()-radius)>>4);x<=(int)(((long)center.x()+radius)>>4);x++)
            for(int z=(int)(((long)center.z()-radius)>>4);z<=(int)(((long)center.z()+radius)>>4);z++)
                regions.add(new PedestrianGeometryRevision.Region(x,z));
    }
}
