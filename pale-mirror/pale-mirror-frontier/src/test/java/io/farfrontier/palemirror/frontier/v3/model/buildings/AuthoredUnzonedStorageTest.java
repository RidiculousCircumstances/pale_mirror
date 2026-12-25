package io.farfrontier.palemirror.frontier.v3.model.buildings;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AuthoredUnzonedStorageTest {
    @Test void actualForgeBarrelIsUsableWithoutAnOptionalStorageZoneAnnotation() {
        var forge = BuildingCatalog.standard().require(new BuildingTemplateId("pale_mirror:medieval_spruce/forge_5"));
        // Exact authored barrel behind Stonefield forge entrance: world3480,67,2804 at seed140.
        var barrel = new BlockPosition(9, 2, 8);
        assertEquals("minecraft:barrel", forge.blocks().get(barrel).state().kind());
        assertTrue(BuildingStorageZones.at(forge, barrel).isEmpty());
        var port = AuthoredStoragePlan.connectedInventoryPorts(forge).stream().filter(value -> value.block().equals(barrel)).findFirst();
        assertTrue(port.isPresent(), "reachable native storage must not vanish because the schematic has no optional warehouse zone");
        assertTrue(BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(port.orElseThrow().station(), barrel));
        assertEquals(StorageBlockKind.BARREL, port.orElseThrow().kind());
    }
}
