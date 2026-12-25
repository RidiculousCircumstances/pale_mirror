package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StorageOccupancyIndexTest {
    @Test void regionalCandidatesPreserveExactSeamsHeightOverlapAndRetirementAcrossRetainedViews() {
        var state = NativeResourceParityTest.world(); var provider = new StorageServiceBoundaries();
        var all = provider.declarations(state); var contacts = new HashSet<SurfaceAnchor>();
        all.stream().limit(5).forEach(point -> contacts.addAll(point.boundary().occupiedSurfaces()));
        var expected = all.stream().filter(point -> contacts.stream().anyMatch(point.boundary().occupiedSurfaces()::contains))
                .map(ServiceBoundaryProvider.Declaration::pointId).collect(java.util.stream.Collectors.toSet());
        assertEquals(expected, provider.occupiedDeclarations(state, contacts).stream().map(ServiceBoundaryProvider.Declaration::pointId)
                .collect(java.util.stream.Collectors.toSet()), "including overlapping storage envelopes across region seams");
        assertTrue(provider.occupiedDeclarations(state, contacts.stream().map(point -> point.offset(0, 80, 0)).toList()).isEmpty());
        var empty = all.stream().filter(point -> state.inventory().items().values().stream().noneMatch(item ->
                item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(point.pointId())))
                .findFirst().orElseThrow();
        var contact = empty.boundary().occupiedSurfaces().iterator().next();
        assertEquals(ContainerSurfaceStatus.UNMATERIALIZED, state.inventory().surfaces().get(empty.pointId()).status());
        var retired = state.withInventory(state.inventory().withSurfaceStatus(empty.pointId(), ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(empty.pointId(), ContainerSurfaceStatus.ACTIVE).withSurfaceStatus(empty.pointId(), ContainerSurfaceStatus.RETIRED));
        assertTrue(provider.occupiedDeclarations(retired, List.of(contact)).stream().noneMatch(point -> point.pointId().equals(empty.pointId())));
        assertTrue(provider.occupiedDeclarations(state, List.of(contact)).stream().anyMatch(point -> point.pointId().equals(empty.pointId())),
                "retiring the current view cannot mutate a retained older input");
    }
}
