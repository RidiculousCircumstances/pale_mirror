package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServiceBoundaryPlanningIsolationTest {
    @Test void anotherWorkerCannotEvictTheCurrentWorkersDeclarationOrColumnImage() throws Exception {
        var state = initial("frontier:boundary-owner");
        var other = initial("frontier:boundary-worker");
        var declared = ServiceBoundaryComposition.declarations(state);
        var columns = ServiceBoundaryComposition.nearbyDeclarationIndex(state);
        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> {
                assertFalse(ServiceBoundaryComposition.declarations(other).isEmpty());
                assertFalse(ServiceBoundaryComposition.nearbyDeclarationIndex(other).isEmpty());
            }).get(10, TimeUnit.SECONDS);
        }
        assertSame(declared, ServiceBoundaryComposition.declarations(state),
                "an unchanged lane must not rebuild all service declarations after a foreign worker read");
        assertSame(columns, ServiceBoundaryComposition.nearbyDeclarationIndex(state),
                "an unchanged lane must retain its expanded service-column index");
    }


    @Test void aTurnoverQueryRetainsItsExactSurfaceAcrossCpuYieldsAndStillProtectsServiceEgress() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:sliced-turnover-query"), 41));
        var home = state.bootstrap().settlements().getFirst();
        var depot = home.structures().stream().filter(value -> value.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
        var point = SettlementServiceAccessPoints.forDepot(state, home, depot);
        var surface = point.egressSurfaces().stream().findFirst().orElseThrow();
        var search=new ServiceBoundaryComposition.TurnoverPreparation(state);
        assertTrue(search.advance(surface,io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1)).isEmpty());
        assertThrows(IllegalArgumentException.class,()->search.advance(surface.offset(40,0,40),
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1)),"a different candidate cannot inherit unfinished evidence");
        ServiceBoundaryComposition.TurnoverResult result=null;
        for(int turn=0;turn<100000 && result==null;turn++)result=search.advance(surface,
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1)).orElse(null);
        assertNotNull(result);assertTrue(result.point().isPresent(),"a declared service egress must remain unavailable for guard parking");
        assertTrue(search.advance(SurfaceAnchor.at(state.bootstrap().bounds().minX(),63,state.bootstrap().bounds().minZ()),
                io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow().point().isEmpty());
    }

    @Test void capturedClearanceDoesNotBorrowChangedDeclarationsOrGrantForeignAccess() {
        var initial = initial("frontier:boundary-branches");
        var home = initial.bootstrap().settlements().getFirst();
        var actor = new SubjectId("resident:independent-boundary-probe");
        var id = new SubjectId("container:boundary-branch");
        var position = new BlockPosition(0, 64, 0);
        var contact = SurfaceAnchor.at(1, 63, 1);
        var endpoint = new ShipmentEndpoint.Storage(home.id(), id, contact, Optional.empty(), contact);
        var record = ContainerRecord.storage(id, home.id(), 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var declared = new ResourceStorageDeclared(record, position).apply(initial, home.id());
        var facts = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts(initial.bootstrap().worldId(), actor,
                ActorLocation.standingOn(contact, ActorKind.RESIDENT, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER),
                Optional.empty(), Optional.empty(), false);
        ImmutablePlanningScope.within(() -> {
            assertFalse(ServiceBoundaryComposition.declarations(initial).containsKey(id));
            var clearance = ServiceClearanceRoutes.fromOwned(initial, facts, KnownPedestrianRouteKnowledge.forFrontier(initial), java.util.Set.of());
            assertFalse(clearance.temporary(contact));
            var after = ServiceBoundaryComposition.declarations(declared);
            assertTrue(after.containsKey(id));
            assertTrue(ServiceClearanceRoutes.fromOwned(declared, facts, KnownPedestrianRouteKnowledge.forFrontier(declared), java.util.Set.of()).temporary(contact),
                    "new storage interaction geometry must be visible to a new plan");
            assertFalse(clearance.temporary(contact), "the earlier plan retains only its captured immutable declarations");
            assertFalse(ServiceBoundaryComposition.declarations(initial).containsKey(id));
            assertTrue(ServiceBoundaryComposition.declarations(declared).containsKey(id));
            return true;
        });
        assertFalse(ServiceBoundaryComposition.declarations(initial).containsKey(id));
        assertThrows(IllegalArgumentException.class, () -> ServiceBoundaryComposition.require(initial,
                ServiceBoundaryComposition.declaration(declared, id).identity()),
                "a cached foreign declaration must never become access authority");
    }

    private static FrontierWorldState initial(String id) {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId(id), 421L));
    }
}
