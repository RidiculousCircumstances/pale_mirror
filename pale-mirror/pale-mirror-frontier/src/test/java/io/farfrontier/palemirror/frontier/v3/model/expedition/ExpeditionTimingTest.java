package io.farfrontier.palemirror.frontier.v3.model.expedition;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets;
import io.farfrontier.palemirror.frontier.v3.model.FoodCatalog;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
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

    @Test void minimumDistanceRejectsOnlyUnsupportedWalkingCapacityAndKeepsNearOrActuallySuppliedCrew() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var policy = rules.expedition(); var life = rules.residentLife(); var food = life.foods().require(FoodCatalog.BREAD);
        var actor = new SubjectId("resident:traveller");
        var fed = new ExpeditionProvisioning.Member(actor, life.satietyCapacityUnits(), life.metabolismDefaultPermille(), 0, 0);
        var receiver = List.of(new BlockPosition(0, 65, 0));
        long far = ExpeditionJourneyBounds.minimumCargoLegEdges(List.of(new BlockPosition(6_000, 65, 0)), receiver);
        assertTrue(ExpeditionProvisioning.plan(List.of(fed), 0, 0, 0, Integer.MAX_VALUE, false, food, life, policy).feasible());
        assertEquals(ExpeditionProvisioning.Refusal.NO_TRANSPORT,
                ExpeditionProvisioning.plan(List.of(fed), far, far, 0, Integer.MAX_VALUE, false, food, life, policy).refusal());
        assertTrue(ExpeditionProvisioning.planWithAsset(List.of(fed), far, far, 1, Integer.MAX_VALUE, 15, food, life, policy).feasible());
        long near = ExpeditionJourneyBounds.minimumCargoLegEdges(List.of(new BlockPosition(400, 65, 0)), receiver);
        assertTrue(ExpeditionProvisioning.plan(List.of(fed), near, near, 0, Integer.MAX_VALUE, false, food, life, policy).feasible(),
                "route edges are converted to time once; a short lane keeps its walking alternative");
        var supplied = new ExpeditionProvisioning.Member(actor, life.satietyCapacityUnits(), life.metabolismDefaultPermille(), 1, 0, 64, 0);
        assertTrue(ExpeditionProvisioning.plan(List.of(supplied), far, far, 0, 0, false, food, life, policy).feasible(),
                "the existing carried-food exception survives the lower-bound check");
    }

    @Test void necessaryFreightBoundCannotRejectAnAffordableDiagonalGeographicTrip() {
        var policy = ExpeditionRules.initial();
        var from = List.of(new BlockPosition(0, 65, 0)); var to = List.of(new BlockPosition(10_000, 65, 10_000));
        long feasibleGeographicWork = 14_143; // A direct diagonal, before any terrain surcharge.
        assertTrue(ExpeditionJourneyBounds.minimumCargoLegEdges(from, to) <= feasibleGeographicWork,
                "a necessary rejection bound cannot charge a cardinal detour which execution does not require");
        assertTrue(ExpeditionJourneyBounds.minimumCargoRoundTrip(policy, from, to)
                <= policy.plannedDuration(feasibleGeographicWork, feasibleGeographicWork));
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
