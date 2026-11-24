package io.farfrontier.palemirror.frontier.v3.model.ownership;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CropDispatchCohortTest {
    @Test void aSingleConsumerBatchDoesNotRecallEveryFarmer() {
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two"); var c = new SubjectId("resident:three");
        assertEquals(Set.of(b), OwnedCropDemand.urgentProducers(3, Map.of(a, 1, b, 3, c, 1)));
        assertEquals(3, OwnedCropDemand.urgentProducers(3, Map.of(a, 1, b, 1, c, 1)).size());
        assertTrue(OwnedCropDemand.urgentProducers(0, Map.of(a, 1, b, 3)).isEmpty(), "committed deliveries or stored stock already cover the consumer");
    }
    @Test void incompletePocketsRemainProductiveUntilTheirCombinedCropCanRestartTheConsumer() {
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two");
        assertTrue(OwnedCropDemand.urgentProducers(3, Map.of(a, 1, b, 1)).isEmpty());
        assertEquals(Set.of(a, b), OwnedCropDemand.urgentProducers(3, Map.of(a, 1, b, 2)));
    }
}
