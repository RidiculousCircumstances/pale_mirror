package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteHarvestColdGoalHeld;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteHarvestGoal;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteHarvestNavigationBlock;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ResourceSiteHarvestRefusalCodecTest {
    @Test void everySupportedDiagnosticSizeRoundTripsWithoutTruncation() {
        var codec = ResourceSitePayloadCodecs.harvestColdGoalHeld();
        for (String detail : List.of("NO_CONNECTED_KNOWN_REGION_PATH", "a".repeat(256),
                "a".repeat(257), "a".repeat(1024), "界".repeat(1024), "🙂".repeat(512))) {
            var held = held(detail);
            assertEquals(held, codec.decode(codec.encode(held)));
        }
        assertThrows(IllegalArgumentException.class, () -> held("a".repeat(1025)),
                "the domain diagnostic limit remains bounded");
    }

    @Test void oldWireFramingAndOrdinaryIdentityLimitsRemainUnchanged() throws Exception {
        var codec = ResourceSitePayloadCodecs.harvestColdGoalHeld();
        var bytes = codec.encode(held("short-detail"));
        int detailStart = bytes.length - "short-detail".length();
        assertEquals(0, bytes[detailStart - 2]);
        assertEquals("short-detail".length(), Byte.toUnsignedInt(bytes[detailStart - 1]));
        assertThrows(IllegalArgumentException.class, () -> FrontierWorldPayloadCodecs.writeString(
                new java.io.DataOutputStream(new java.io.ByteArrayOutputStream()), "a".repeat(257)));
    }

    @Test void corruptAndTruncatedDiagnosticFramesAreRejected() {
        var codec = ResourceSitePayloadCodecs.harvestColdGoalHeld();
        var bytes = codec.encode(held("short-detail"));
        assertThrows(IllegalArgumentException.class, () -> codec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
        int lengthOffset = bytes.length - "short-detail".length() - 2;
        var oversized = bytes.clone(); oversized[lengthOffset] = 12; oversized[lengthOffset + 1] = 1;
        assertThrows(IllegalArgumentException.class, () -> codec.decode(oversized));
    }

    private static ResourceSiteHarvestColdGoalHeld held(String detail) {
        var actor = new SubjectId("resident:2-13"); var job = new SubjectId("job:site-harvest-cultivation-settlement-2-3-138");
        return new ResourceSiteHarvestColdGoalHeld(new SubjectId("site:cultivation-settlement-2-3"), job, actor,
                1, 0, ResourceSiteHarvestGoal.Kind.WORK_CELL, SurfaceAnchor.at(3504, 67, 2773),
                ResourceSiteHarvestNavigationBlock.Reason.KNOWN_GEOMETRY_UNAVAILABLE,
                new ScheduleId("schedule:resource-site-harvest-cold-progress-site-harvest-cultivation-settlement-2-3-138"),
                596447, 1, SurfaceAnchor.at(3504, 67, 2773),
                new ActorExecutionId(actor, ActorActivityKind.FIELD_HARVEST, job, 1),
                PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, detail);
    }
}
