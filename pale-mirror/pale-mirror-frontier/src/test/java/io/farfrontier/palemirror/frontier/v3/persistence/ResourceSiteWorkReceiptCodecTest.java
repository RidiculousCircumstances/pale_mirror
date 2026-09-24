package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldCycle;
import io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout;
import io.farfrontier.palemirror.frontier.v3.model.ResourceSiteHarvestProgressed;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResourceSiteWorkReceiptCodecTest {
    @Test void retainsExactCellAndOutcomeAndRejectsUnknownWireMeaning() {
        var codec = ResourceSitePayloadCodecs.harvestProgressed();
        var receipt = new ResourceSiteHarvestProgressed(new SubjectId("job:site-harvest-test"), 1,
                2, new ResourceFieldLayout.CellId(97), ResourceFieldCycle.WorkOutcome.TILLED_AND_PLANTED,
                new ScheduleId("schedule:resource-site-harvest-cold-progress-site-harvest-test"), 22_301L);
        byte[] encoded = codec.encode(receipt);
        assertEquals(receipt, codec.decode(encoded));

        byte[] unknownOutcome = encoded.clone();
        int outcomeOffset = 1 + Byte.toUnsignedInt(unknownOutcome[0]) + Integer.BYTES + Long.BYTES * 2;
        unknownOutcome[outcomeOffset] = 99;
        org.junit.jupiter.api.Assertions.assertTrue(assertThrows(IllegalArgumentException.class,
                () -> codec.decode(unknownOutcome)).getMessage().contains("work outcome"),
                "the negative must reach the outcome tag, not fail on a corrupted cell count");
        assertThrows(IllegalArgumentException.class, () -> codec.decode(Arrays.copyOf(encoded, encoded.length - 1)));
    }
}
