package io.farfrontier.palemirror.frontier.v3.model.ownership;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CropDispatchCohortTest {
    @Test void replenishmentDoesNotRecallEveryPartialPocketAfterTheFirstRecipeIsCovered() {
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two"); var c = new SubjectId("resident:three");
        var batch = new OwnedCropDemand.DeliveryBatch(3, 12);
        assertEquals(Set.of(a), OwnedCropDemand.dispatchProducers(batch, 2, 0, Map.of(a, 1, b, 1, c, 1)),
                "one actual missing item restarts the recipe without recalling three farmers");
        assertTrue(OwnedCropDemand.dispatchProducers(batch, 2, 1, Map.of(a, 1, b, 1, c, 1)).isEmpty(),
                "the admitted delivery covers restart; partial pockets can keep cultivating");
        assertEquals(Set.of(b), OwnedCropDemand.dispatchProducers(batch, 3, 0, Map.of(a, 1, b, 3, c, 1)),
                "one covered recipe is not the consumer's declared lead reserve");
        var leadReserve = new OwnedCropDemand.DeliveryBatch(3, 64);
        assertEquals(Set.of(a, b, c), OwnedCropDemand.dispatchProducers(leadReserve, 5, 0, Map.of(a, 5, b, 12, c, 4)),
                "distributed stock must not wait for one farmer to accumulate the entire uncovered reserve");
        assertEquals(Set.of(a, c), OwnedCropDemand.dispatchProducers(leadReserve, 5, 12, Map.of(a, 5, c, 4)),
                "an in-flight load covers only its quantity, not the whole remaining lead reserve");
        assertTrue(OwnedCropDemand.dispatchProducers(leadReserve, 5, 59, Map.of(a, 5, c, 4)).isEmpty(),
                "stored and committed crop together cover the buffer without further departures");
        assertEquals(Set.of(b), OwnedCropDemand.dispatchProducers(batch, 3, 0, Map.of(a, 3, b, 9, c, 3)),
                "one substantial load covers the remaining buffer while other farmers keep working");
        assertEquals(Set.of(a, b), OwnedCropDemand.dispatchProducers(batch, 0, 0, Map.of(a, 1, b, 2)),
                "an empty consumer can still restart from several incomplete pockets");
        assertTrue(OwnedCropDemand.dispatchProducers(batch, 9, 3, Map.of(a, 3, b, 3)).isEmpty());
    }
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
