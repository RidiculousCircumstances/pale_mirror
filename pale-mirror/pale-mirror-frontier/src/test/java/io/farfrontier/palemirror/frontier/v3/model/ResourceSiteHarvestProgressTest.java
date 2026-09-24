package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceSiteHarvestProgressTest {
    @Test void completionUsesTheAdmittedFieldSizeNotTheLegacySixtyFourCells() {
        ResourceSiteHarvestProgress one = ResourceSiteHarvestProgress.notStarted(1);
        assertFalse(one.complete());
        assertTrue(one.prepareNextCrop().confirmPreparedCrop().complete());

        ResourceSiteHarvestProgress sixtyFive = new ResourceSiteHarvestProgress(65, 64, -1);
        assertFalse(sixtyFive.complete());
        assertTrue(sixtyFive.prepareNextCrop().confirmPreparedCrop().complete());
        assertThrows(IllegalArgumentException.class, () -> new ResourceSiteHarvestProgress(65, 66, -1));
        assertThrows(IllegalArgumentException.class, () -> new ResourceSiteHarvestProgress(65, 64, 63));
    }

    @Test void largeCellIndexesRoundTripThroughCurrentWalPayloadsWithoutByteTruncation() {
        SubjectId job = new SubjectId("job:site-harvest-large-field-1");
        ResourceSiteHarvestCropPrepared prepared = new ResourceSiteHarvestCropPrepared(job, 256);
        ResourceSiteHarvestProgressed progressed = new ResourceSiteHarvestProgressed(job, 257, 2,
                new ResourceFieldLayout.CellId(257), ResourceFieldCycle.WorkOutcome.HARVESTED,
                new ScheduleId("schedule:resource-site-harvest-cold-progress-site-harvest-large-field-1"), 22_301L);
        assertEquals(prepared, FrontierWorldRuntimeDefinition.payloadCodecs().decode(prepared.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(prepared)));
        assertEquals(progressed, FrontierWorldRuntimeDefinition.payloadCodecs().decode(progressed.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(progressed)));
    }
}
