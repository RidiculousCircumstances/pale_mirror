package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ServiceAccessCapabilitiesTest {
    @Test void occupiedContactsPreserveExactHeightAndAllOverlappingDeclarations() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:exact-service-contacts"), 91L));
        var declarations = ServiceBoundaryComposition.operationalDeclarations(state).values();
        var contacts = new java.util.HashSet<SurfaceAnchor>();
        declarations.stream().limit(4).forEach(point -> {
            var surface = point.boundary().occupiedSurfaces().iterator().next();
            contacts.add(surface); contacts.add(surface.offset(0, 40, 0));
        });
        var expected = declarations.stream().filter(point -> contacts.stream().anyMatch(contact -> point.boundary().occupied(contact.standingBody())))
                .map(ServiceBoundaryProvider.Declaration::pointId).collect(java.util.stream.Collectors.toSet());
        assertFalse(expected.isEmpty());
        assertEquals(expected, ServiceBoundaryComposition.pointsOccupiedBy(state, contacts));
        assertTrue(ServiceBoundaryComposition.pointsOccupiedBy(state, List.of()).isEmpty());
        var upperOnly = contacts.stream().map(point -> point.offset(0, 80, 0)).toList();
        assertTrue(ServiceBoundaryComposition.pointsOccupiedBy(state, upperOnly).isEmpty(), "horizontal overlap cannot invent another floor's occupancy");
    }
    @Test void temporaryFootprintIndexMatchesDeclaredGeometryAndTracksDamageAndRecovery() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:temporary-footprint-index"), 91L));
        var points = ServiceBoundaryComposition.geometries(initial);
        var declarations = ServiceBoundaryComposition.operationalDeclarations(initial).values();
        var geometryById = new java.util.HashMap<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ServiceAccessPoint>();
        for (var declaration : declarations)
            geometryById.put(declaration.pointId(), ServiceBoundaryComposition.geometry(initial, declaration.identity()));
        var samples = new java.util.HashSet<SurfaceAnchor>();
        var temporaryById = new java.util.HashMap<SubjectId, java.util.Set<SurfaceAnchor>>();
        for (var entry : geometryById.entrySet()) {
            var point = entry.getValue();
            var footprint = new java.util.HashSet<SurfaceAnchor>(point.boundary().occupiedSurfaces());
            footprint.addAll(point.waitingSurfaces()); footprint.addAll(point.egressSurfaces());
            temporaryById.put(entry.getKey(), footprint);
            samples.addAll(footprint);
        }
        assertFalse(samples.isEmpty());
        for (var surface : samples) {
            var nearby = ServiceBoundaryComposition.nearbyDeclarations(initial, new TerrainColumn(surface.x(), surface.z()));
            assertTrue(nearby.size() < points.size(), "local turnover cannot require every world's service geometry");
            var expected = declarations.stream()
                    .filter(value -> value.idleClearanceAt(surface) || temporaryById.get(value.pointId()).contains(surface))
                    .min(java.util.Comparator.<ServiceBoundaryProvider.Declaration>comparingInt(value ->
                            value.boundary().occupied(surface.standingBody()) ? 0 : value.idleClearanceAt(surface) ? 1 : 2)
                            .thenComparing(ServiceBoundaryProvider.Declaration::pointId));
            assertEquals(expected, ServiceBoundaryComposition.turnoverPoint(initial, surface));
            var wakePoints = ServiceBoundaryComposition.turnoverWakePoints(initial, surface);
            expected.ifPresent(declaration -> assertTrue(wakePoints.contains(declaration.pointId()),
                    "declaration-only scheduler dependencies must retain every actual turnover cause"));
            assertTrue(wakePoints.size() < points.size(), "wake indexing must stay local to the resident");
            assertTrue(expected.isEmpty() || nearby.contains(expected.orElseThrow()),
                    "declaration-only broad phase cannot omit a valid waiting/egress surface");
        }
        var pointEntry = geometryById.entrySet().stream()
                .filter(value -> !value.getValue().waitingSurfaces().isEmpty())
                .sorted(java.util.Map.Entry.comparingByKey()).findFirst().orElseThrow();
        var point = pointEntry.getValue();
        var pointIdentity = ServiceBoundaryComposition.declaration(initial, pointEntry.getKey()).identity();
        var waiting = point.waitingSurfaces().getFirst();
        var column = TerrainColumn.at(waiting.support());
        var candidates = ServiceBoundaryComposition.nearbyDeclarations(initial, column);
        var stock = initial.inventory();
        var warehouse = stock.containers().values().stream().filter(value -> value.storage().isPresent()).findFirst().orElseThrow();
        var policy = warehouse.storage().orElseThrow();
        var containers = new java.util.HashMap<>(stock.containers());
        containers.put(warehouse.id(), warehouse.withStorage(new ResourceStoragePolicy(policy.endpoint(),
                policy.filter(), policy.priority() == 1000 ? 999 : policy.priority() + 1, policy.role())));
        var reprioritized = initial.withChanges(FrontierWorldStateUpdate.begin().inventory(new ExactInventory(containers,
                stock.items(), stock.cargo(), stock.playerItems(), stock.worldCarrierItems(), stock.conflicts(),
                stock.surfaces(), stock.economics(), stock.fungibleResources())));
        assertSame(candidates, ServiceBoundaryComposition.nearbyDeclarations(reprioritized, column),
                "warehouse priority does not change the producer-declared spatial search footprint");
        var changed = initial.recordPhysicalDelta(new PhysicalDelta(waiting.support().offset(0, 1, 0),
                PhysicalDeltaKind.UNKNOWN_SCAR, java.util.Optional.empty(), java.util.Optional.empty(), "test obstacle"));
        assertNotSame(points, ServiceBoundaryComposition.geometries(changed));
        assertFalse(ServiceBoundaryComposition.geometry(changed, pointIdentity).waitingSurfaces().contains(waiting),
                "an obstructed old waiting surface cannot remain a usable buffer; the facility still owns its clearance volume");
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var recovered = codec.decode(codec.encode(changed));
        assertFalse(ServiceBoundaryComposition.geometry(recovered, pointIdentity).waitingSurfaces().contains(waiting));
        assertEquals(ServiceBoundaryComposition.geometries(changed), ServiceBoundaryComposition.geometries(recovered));
    }


    private static final SubjectId POINT = new SubjectId("container:1-depot");
    private static final ServiceAccessDemand.Identity IDENTITY = new ServiceAccessDemand.Identity(
            ServiceAccessDemand.Kind.PRODUCTION, new SubjectId("job:test-production"), new SubjectId("resident:1-1"), POINT);



    @Test void incompleteNominalIdentityCannotBeConstructed() {
        assertThrows(NullPointerException.class, () -> new ServiceAccessDemand.Identity(null, IDENTITY.ownerId(), IDENTITY.actorId(), POINT));
        assertThrows(NullPointerException.class, () -> new ServiceAccessDemand.Identity(IDENTITY.kind(), null, IDENTITY.actorId(), POINT));
        assertThrows(NullPointerException.class, () -> new ServiceAccessDemand.Identity(IDENTITY.kind(), IDENTITY.ownerId(), null, POINT));
        assertThrows(NullPointerException.class, () -> new ServiceAccessDemand.Identity(IDENTITY.kind(), IDENTITY.ownerId(), IDENTITY.actorId(), null));
    }


}
