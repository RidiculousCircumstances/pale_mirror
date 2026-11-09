package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServicePointGeometryCacheTest {
    @Test void preparationAndOwnerLanesShareTheSameImmutableFacilityContactsAndServicePoint() throws Exception {
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:service-lanes"),139));
        var home=state.bootstrap().settlements().getFirst();
        var pantry=CommunalDiningPlan.initialFoodStorage(state.bootstrap(),home.id());
        var identity=ServiceBoundaryComposition.declaration(state,pantry).identity();
        var contacts=FacilityPedestrianContacts.of(state.bootstrap());
        var point=ServiceBoundaryComposition.geometry(state,identity);
        try(var worker=java.util.concurrent.Executors.newSingleThreadExecutor()) {
            assertSame(contacts,worker.submit(()->FacilityPedestrianContacts.of(state.bootstrap()))
                    .get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertSame(point,worker.submit(()->ServiceBoundaryComposition.geometry(state,identity))
                    .get(30,java.util.concurrent.TimeUnit.SECONDS),
                    "an unchanged preparation-to-owner handoff must not rebuild local service geometry");
            assertSame(point,ServiceBoundaryComposition.geometry(state,identity));
        }
        var other=FrontierBootstrapper.create(state.bootstrap().worldId(),139);
        assertNotSame(contacts,FacilityPedestrianContacts.of(other),
                "a world identifier cannot substitute for the exact immutable bootstrap input");
        assertSame(contacts,FacilityPedestrianContacts.of(state.bootstrap()));
    }

    @Test void fallbackStorageContactSurvivesRemoteChangesButNotALocalNewWall() {
        var initial=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:storage-contact-regions"),41));
        var home=initial.bootstrap().settlements().getFirst().id();var bounds=initial.bootstrap().bounds();
        int x=bounds.minX()+16,z=bounds.minZ()+16;
        int y=initial.bootstrap().terrain().supportYAt(x,z);
        var hint=SurfaceAnchor.at(x+1,y,z);var exterior=hint.offset(0,0,-2);var position=new BlockPosition(x,y+1,z);
        var id=new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:contact-region-fixture");
        var endpoint=new ShipmentEndpoint.Storage(home,id,hint,Optional.empty(),exterior);
        var policy=new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE);
        var declared=new ResourceStorageDeclared(ContainerRecord.storage(id,home,27,StorageBlockKind.CHEST,policy),position).apply(initial,home);
        var state=new NavigationGeometryObserved(declared.navigationGeometry().revision(),
                Map.of(hint.support().offset(0,1,0),NavigationObservation.known(NavigationCell.SOLID)))
                .apply(declared,NavigationGeometryObserved.OWNER);
        var contact=ShipmentEndpointComposition.interactionStation(state,endpoint);
        assertNotEquals(hint,contact,"the fixture needs an actual connected fallback, not the original blocked hint");
        var remote=new NavigationGeometryObserved(state.navigationGeometry().revision(),
                Map.of(position.offset(160,0,160),NavigationObservation.known(NavigationCell.SOLID)))
                .apply(state,NavigationGeometryObserved.OWNER);
        assertSame(contact,ShipmentEndpointComposition.interactionStation(remote,endpoint),
                "an unrelated field edit must not rediscover the container's local walking contact");
        var blocked=new NavigationGeometryObserved(remote.navigationGeometry().revision(),
                Map.of(contact.support().offset(0,1,0),NavigationObservation.known(NavigationCell.SOLID)))
                .apply(remote,NavigationGeometryObserved.OWNER);
        assertNotEquals(contact,ShipmentEndpointComposition.interactionStation(blocked,endpoint),
                "local obstruction invalidates the retained contact before any interaction can use it");
        assertTrue(ShipmentEndpointComposition.knowledge(state,List.of(endpoint)).clearStation(contact),
                "later geometry cannot poison the immutable predecessor");
    }
    @Test void egressBroadPhaseRetainsEveryActualExitWithoutTreatingWaitingApronsAsImmediateExits() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:egress-broad-phase"), 41));
        var home = state.bootstrap().settlements().getFirst();
        var depot = home.structures().stream().filter(s -> s.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
        var point = SettlementServiceAccessPoints.forDepot(state, home, depot);
        assertFalse(point.egressSurfaces().isEmpty());
        for (var exit : point.egressSurfaces())
            assertTrue(ServiceClearanceTargets.egressMayContainColumn(point.boundary(), new TerrainColumn(exit.x(), exit.z())));
        var elevated = new ServiceAccessBoundary(Set.of(point.station().offset(0, 20, 0)));
        assertTrue(ServiceClearanceTargets.egressMayContainColumn(elevated,
                new TerrainColumn(point.station().x() + 1, point.station().z())), "height is not a broad-phase exclusion");
        assertFalse(ServiceClearanceTargets.egressMayContainColumn(point.boundary(),
                new TerrainColumn(point.station().x() + 100, point.station().z())));
    }

    @Test void storageBufferUsesTheDeclaredExteriorAndOnlyItsConnectedSurface() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:indoor-storage-buffer"),139));
        var home = state.bootstrap().settlements().getFirst();
        var id = CommunalDiningPlan.initialFoodStorage(state.bootstrap(),home.id());
        var declaration = ServiceBoundaryComposition.declaration(state,id);
        var point = ServiceBoundaryComposition.geometry(state,declaration.identity());
        var endpoint = (ShipmentEndpoint.Storage) ResourceStorageAccess.at(state,id).endpoint();
        var knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(state,home.id(),List.of());
        var connected = io.farfrontier.palemirror.frontier.v3.model.geometry.ReachableSurfaceArea.select(
                knowledge.geometry(),List.of(endpoint.exteriorApproach()),endpoint.exteriorApproach(),
                ServiceWaitingTargets.radius(home.residents().size()),4096,2048,p -> true).selected();
        assertFalse(point.waitingSurfaces().isEmpty(),"the ordinary kitchen retains an accessible outdoor buffer");
        assertTrue(connected.containsAll(point.waitingSurfaces()),"isolated upper surfaces cannot become waiting destinations");
        for(var candidate:point.waitingSurfaces()) {
            assertTrue(Math.abs(candidate.x()-endpoint.exteriorApproach().x()) <= ServiceWaitingTargets.radius(home.residents().size()));
            assertTrue(Math.abs(candidate.z()-endpoint.exteriorApproach().z()) <= ServiceWaitingTargets.radius(home.residents().size()));
            assertTrue(point.boundary().cleared(candidate.standingBody()));
            assertTrue(knowledge.clearStation(candidate),"waiting cannot require private service access");
            assertFalse(FacilityPedestrianContacts.of(state.bootstrap()).noParking().contains(candidate.support()),
                    "declared circulation and interior work floors are never waiting parking");
        }
    }

    @Test void remoteChangeReusesServiceGeometryButLocalObstructionRemovesAnExit() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:local-service"), 41));
        var settlement = state.bootstrap().settlements().getFirst();
        var depot = settlement.structures().stream().filter(s -> s.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
        var point = SettlementServiceAccessPoints.forDepot(state, settlement, depot);
        var cache = new ServicePointGeometryCache();
        var request = new ServicePointGeometryCache.Request(depot.id(), settlement.id(), point.station(), point.boundary(),
                point.station(), List.of(), settlement.residents().size(), true);
        var passages = List.of(new KnownPedestrianRouteKnowledge.Passage(depot, KnownPedestrianRouteKnowledge.Passage.Reach.PUBLIC_ACCESS));
        var before = cache.get(depot.id(), request, KnownPedestrianRouteKnowledge.forSettlement(state, settlement.id(), passages),
                KnownPedestrianRouteKnowledge.forPublicJourney(state,settlement.id(),List.of()),
                FacilityPedestrianContacts.of(state.bootstrap()).noParking());
        assertFalse(before.egressSurfaces().isEmpty());
        var far = point.station().support().offset(160, 1, 160);
        state = new NavigationGeometryObserved(state.navigationGeometry().revision(), Map.of(far, NavigationObservation.known(NavigationCell.SOLID)))
                .apply(state, NavigationGeometryObserved.OWNER);
        var unchanged = cache.get(depot.id(), request, KnownPedestrianRouteKnowledge.forSettlement(state, settlement.id(), passages),
                KnownPedestrianRouteKnowledge.forPublicJourney(state,settlement.id(),List.of()),
                FacilityPedestrianContacts.of(state.bootstrap()).noParking());
        assertSame(before, unchanged, "unrelated region changes must perform zero service geometry rebuilds");
        var exit = before.egressSurfaces().iterator().next();
        state = new NavigationGeometryObserved(state.navigationGeometry().revision(), Map.of(exit.support().offset(0, 1, 0), NavigationObservation.known(NavigationCell.SOLID)))
                .apply(state, NavigationGeometryObserved.OWNER);
        var obstructed = cache.get(depot.id(), request, KnownPedestrianRouteKnowledge.forSettlement(state, settlement.id(), passages),
                KnownPedestrianRouteKnowledge.forPublicJourney(state,settlement.id(),List.of()),
                FacilityPedestrianContacts.of(state.bootstrap()).noParking());
        assertNotSame(before, obstructed);
        assertFalse(obstructed.egressSurfaces().contains(exit), "a local new wall cannot inherit a cached escape cell");
        assertTrue(before.egressSurfaces().contains(exit), "immutable prior knowledge must remain unchanged");
    }
}
