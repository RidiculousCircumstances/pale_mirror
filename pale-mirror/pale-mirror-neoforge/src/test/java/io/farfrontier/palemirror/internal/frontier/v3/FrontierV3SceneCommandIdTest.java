package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ensures opaque durable scene IDs cannot overflow the bounded command-identifier namespace. */
class FrontierV3SceneCommandIdTest {
    @Test
    void waterGeometryKeysAndBothShoreHashesStayValidWithoutCollapsingTheirIdentity() {
        var body = java.util.UUID.fromString("0959cfac-14c3-3625-addc-d977dfbeef82");
        var phase = "water-geometry-" + Integer.MIN_VALUE + "/" + Integer.MAX_VALUE;
        var current = FrontierV3CommandIds.bodyTravel(phase, body, Long.MAX_VALUE);
        assertNotEquals(current, FrontierV3CommandIds.bodyTravel(phase, body, Long.MAX_VALUE - 1));
        assertNotEquals(current, FrontierV3CommandIds.bodyTravel("water-geometry-0/0", body, Long.MAX_VALUE));
        assertNotEquals(current, FrontierV3CommandIds.bodyTravel(phase, new java.util.UUID(0, 0), Long.MAX_VALUE));
        assertTrue(current.value().split(":", 2)[1].length() <= 128);
    }

    @Test
    void physicalCommandIdentityStaysBoundedForTheSerializedRevision() {
        var current = FrontierV3CommandIds.scene("explosion-prepare", 249L);
        var cargoRelease = FrontierV3CommandIds.physical("cargo-carrier-release", 273L);

        assertEquals("executor:explosion-prepare-r249", current.value());
        assertEquals("executor:cargo-carrier-release-r273", cargoRelease.value());
        assertTrue(cargoRelease.value().length() < 128);
        assertNotEquals(current, FrontierV3CommandIds.scene("explosion-prepare", 250L));
        assertNotEquals(current, FrontierV3CommandIds.scene("scene-strike-confirm", 249L));
    }
}
