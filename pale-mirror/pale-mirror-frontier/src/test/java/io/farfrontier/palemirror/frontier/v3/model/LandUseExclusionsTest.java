package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LandUseExclusionsTest {
    private static final FrontierWorldState WORLD = NativeResourceParityTest.world();

    @Test void stockChangesAndOtherWorkersShareLandButFieldChangesCannotReuseStaleColumns() {
        var fieldId = new SubjectId("field:land-use");
        var column = freeColumn();
        var soil = SurfaceAnchor.at(column.x(), 64, column.z());
        var layout = new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(
                new ResourceFieldLayout.CellId(1), soil.support().offset(0, 1, 0), soil, soil)), List.of());
        var empty = LandUseExclusions.columns(WORLD, Map.of());
        var fields = Map.of(fieldId, layout);
        var occupied = LandUseExclusions.columns(WORLD, fields);
        assertFalse(empty.contains(column)); assertTrue(occupied.contains(column));
        var home = WORLD.bootstrap().settlements().getFirst();
        var lot = new ResourceLot(new SubjectId("lot:land-use-stock"), home.id(), "minecraft:wheat", 1, "test", List.of());
        var account = new CustodyAccount(new SubjectId("custody:land-use-stock"),
                new ResourceCustody.Container(FrontierWorldState.depotId(home.id())), Map.of(lot.id(), 1), Map.of());
        var inventory = WORLD.inventory();
        var stocked = WORLD.withInventory(inventory.withFungibleResources(inventory.fungibleResources().issue(lot, account)));
        assertSame(occupied, LandUseExclusions.columns(stocked, fields), "stock is not a land change");
        assertSame(occupied, CompletableFuture.supplyAsync(() -> LandUseExclusions.columns(stocked, fields)).join(),
                "preparation workers share the completed image, not just equal copies");
        var reconstructed = new ResourceFieldLayout(2, 2, layout.cells(), List.of());
        assertSame(occupied, LandUseExclusions.columns(stocked, Map.of(fieldId, reconstructed)),
                "a reconstructed layout with the same footprint is not a land change");
        assertSame(empty, LandUseExclusions.columns(stocked, Map.of()), "removing a field removes its protected footprint");
        assertTrue(occupied.contains(column), "older immutable views retain their own facts");
    }

    @Test void newStorageFootprintInvalidatesSharedLandAndOldSnapshotsRemainIndependent() {
        var before = LandUseExclusions.columns(WORLD, Map.of());
        var column = freeColumn(); var home = WORLD.bootstrap().settlements().getFirst();
        var id = new SubjectId("container:land-use-added");
        var station = SurfaceAnchor.at(column.x() + 1, 64, column.z());
        var endpoint = new ShipmentEndpoint.Storage(home.id(), id, station, Optional.empty(), station);
        var container = ContainerRecord.storage(id, home.id(), 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var changed = new ResourceStorageDeclared(container, new BlockPosition(column.x(), 64, column.z())).apply(WORLD, home.id());
        var after = LandUseExclusions.columns(changed, Map.of());
        assertFalse(before.contains(column)); assertTrue(after.contains(column));
        assertSame(after, CompletableFuture.supplyAsync(() -> LandUseExclusions.columns(changed, Map.of())).join());
        assertSame(before, LandUseExclusions.columns(WORLD, Map.of()));
    }

    @Test void boundaryVersionsPreserveExactEqualityDespiteHashCollisionsAndMutableInputs() {
        var first = SurfaceAnchor.at(0, 64, 0); var colliding = SurfaceAnchor.at(0, 63, 31);
        assertEquals(first.hashCode(), colliding.hashCode());
        var input = new HashSet<>(Set.of(first)); var boundary = new ServiceAccessBoundary(input); input.clear();
        assertEquals(Set.of(first), boundary.occupiedSurfaces());
        assertEquals(new ServiceAccessBoundary(Set.of(first)), boundary);
        assertEquals(new ServiceAccessBoundary(Set.of(first)).hashCode(), boundary.hashCode());
        assertNotEquals(new ServiceAccessBoundary(Set.of(colliding)), boundary);
        assertThrows(UnsupportedOperationException.class, () -> boundary.occupiedSurfaces().clear());
    }

    private static TerrainColumn freeColumn() {
        var protectedLand = LandUseExclusions.columns(WORLD, Map.of());
        var anchor = WORLD.bootstrap().settlements().getFirst().anchor();
        for (int x = 80; x < 240; x++) {
            var candidate = new TerrainColumn(anchor.x() + x, anchor.z() + 80);
            if (!protectedLand.contains(candidate)) return candidate;
        }
        throw new AssertionError("fixture has no unprotected test column");
    }
}
