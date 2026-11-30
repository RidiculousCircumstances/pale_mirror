package io.farfrontier.palemirror.frontier.v3.model.expedition;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.StorageInteractionStations;
import io.farfrontier.palemirror.frontier.v3.model.TransportOrganization;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExpeditionTimingTest {
    @Test void sellerDeliversBeforeReturningButBuyerMustCollectAndBringGoodsHome() {
        var rules = ExpeditionRules.initial();
        var seller = ExpeditionTiming.assess(rules, 300, 400, TransportOrganization.Itinerary.SOURCE_DELIVERY);
        var buyer = ExpeditionTiming.assess(rules, 400, 300, TransportOrganization.Itinerary.DESTINATION_COLLECTION);
        assertEquals(rules.plannedDuration(300, 0), seller.deliveryTicks());
        assertTrue(seller.deliveryTicks() < seller.durationTicks());
        assertEquals(seller.durationTicks(), buyer.durationTicks());
        assertEquals(buyer.durationTicks(), buyer.deliveryTicks());
    }

    @Test void cargoFundingBoundAllowsTheNearestRealContactAndAlternateWarehouse() {
        var rules = ExpeditionRules.initial();
        var far = new BlockPosition(-2_000, 65, 300);
        var near = new BlockPosition(-49, 65, -48);
        var receiver = new BlockPosition(1, 68, -50);
        long farBound = ExpeditionJourneyBounds.minimumCargoRoundTrip(rules, List.of(far), List.of(receiver));
        long nearest = StorageInteractionStations.potential(near).stream().flatMap(from ->
                StorageInteractionStations.potential(receiver).stream().map(to ->
                        Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z())))
                .mapToLong(Long::longValue).min().orElseThrow();
        long alternative = ExpeditionJourneyBounds.minimumCargoRoundTrip(rules, List.of(far, near), List.of(receiver));
        assertTrue(farBound > rules.plannedDuration(nearest, nearest));
        assertTrue(alternative <= rules.plannedDuration(nearest, nearest), "reach and a second available depot can shorten the trip");
        assertEquals(rules.plannedDuration(0, 0),
                ExpeditionJourneyBounds.minimumCargoRoundTrip(rules, List.of(far, near), List.of(near)));
    }
}
