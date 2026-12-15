package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrontierV3LaunchOwnershipTest {
    private static final String PROPERTY = "pale_mirror.frontier_v3.enabled";
    private static final String FIXTURE_PROFILE_PROPERTY = "pale_mirror.frontier_v3.pilot.profile";
    private static final String FIXTURE_RUN_ID_PROPERTY = "pale_mirror.frontier_v3.pilot.run_id";

    @Test void freshWorldSelectsOnlyAnExplicitInstalledRuleset() {
        String property = "pale_mirror.frontier_v3.ruleset";
        String prior = System.getProperty(property);
        try {
            System.setProperty(property, "frontier-v3-trade-playtest-r3");
            var selected = FrontierV3WorldgenSettings.ruleset();
            assertEquals("frontier-v3-trade-playtest-r3", selected.id());
            System.setProperty(property, "not-installed");
            assertThrows(IllegalArgumentException.class, () -> FrontierV3WorldgenSettings.ruleset());
        } finally { restore(property, prior); }
    }

    @Test
    void enabledV3LaunchRetainsPhysicalWorldOwnershipEvenWithoutAnActiveRuntime() {
        String prior = System.getProperty(PROPERTY);
        try {
            System.clearProperty(PROPERTY);
            assertFalse(FrontierV3ServerLifecycle.v3LaunchOwnsPhysicalWorld(),
                    "an unselected V3 launch does not own the physical world");
            System.setProperty(PROPERTY, "true");
            assertTrue(FrontierV3ServerLifecycle.v3LaunchOwnsPhysicalWorld(),
                    "launch selection owns the world before startup and after quarantine");
        } finally {
            if (prior == null) System.clearProperty(PROPERTY);
            else System.setProperty(PROPERTY, prior);
        }
    }

    @Test
    void arbitraryPilotPropertiesCannotChangeTheProductionInitialConfiguration() {
        String priorProfile = System.getProperty(FIXTURE_PROFILE_PROPERTY);
        String priorRunId = System.getProperty(FIXTURE_RUN_ID_PROPERTY);
        try {
            var expected = FrontierV3WorldgenSettings.ruleset();
            System.setProperty(FIXTURE_PROFILE_PROPERTY, "settlement-assault");
            System.setProperty(FIXTURE_RUN_ID_PROPERTY, "an-arbitrary-live-jvm");
            WorldId world = new WorldId("frontier:production-bootstrap");
            var actual = FrontierV3WorldgenSettings.ruleset();
            assertEquals(expected, actual);
        } finally {
            restore(FIXTURE_PROFILE_PROPERTY, priorProfile);
            restore(FIXTURE_RUN_ID_PROPERTY, priorRunId);
        }
    }

    private static void restore(String property, String prior) {
        if (prior == null) System.clearProperty(property);
        else System.setProperty(property, prior);
    }
}
