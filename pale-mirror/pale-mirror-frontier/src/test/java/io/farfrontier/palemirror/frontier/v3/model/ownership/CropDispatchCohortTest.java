package io.farfrontier.palemirror.frontier.v3.model.ownership;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CropDispatchCohortTest {
    private static Set<SubjectId> dispatch(OwnedCropDemand.DeliveryBatch batch, int stored, int committed, Map<SubjectId, Integer> ready) {
        return OwnedCropDemand.dispatchProducers(batch, stored, committed, ready, batch.minimum());
    }
    @Test void backedFirstRecipeLetsSmallPocketsKeepHarvesting() {
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two"); var c = new SubjectId("resident:three");
        var batch = new OwnedCropDemand.DeliveryBatch(3, 90);
        int load = OwnedCropDemand.replenishmentLoad(batch, 80, 10);
        assertTrue(OwnedCropDemand.dispatchProducers(batch, 10, 0, Map.of(a, 3, b, 3, c, 3), load).isEmpty());
        assertEquals(Set.of(b), OwnedCropDemand.dispatchProducers(batch, 10, 0, Map.of(a, 3, b, 8, c, 3), load));
        assertEquals(Set.of(a), OwnedCropDemand.dispatchProducers(batch, 2, 0, Map.of(a, 1, b, 1), load));
    }
    @Test void criticalCoverageAllowsOneCombinedLoadBeforeIndividualPocketsFill() {
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two"); var c = new SubjectId("resident:three");
        var batch = new OwnedCropDemand.DeliveryBatch(3, 112);
        var pockets = Map.of(a, 11, b, 8, c, 3);
        assertEquals(Set.of(a, b), OwnedCropDemand.dispatchProducers(batch, 4, 0, pockets, 18));
        assertTrue(OwnedCropDemand.dispatchProducers(batch, 4, 19, Map.of(c, 3), 18).isEmpty());
    }

    @Test void lowBufferRefillsFromAsynchronousUsefulOffersWithoutWaitingForAFullCohort() {
        var batch = new OwnedCropDemand.DeliveryBatch(3, 112);
        int committed = 0;
        for (int offer = 0; offer < 5; offer++) {
            var actor = new SubjectId("resident:ready-" + offer);
            assertEquals(Set.of(actor), OwnedCropDemand.dispatchProducers(batch, 4, committed, Map.of(actor, 3), 18),
                    "each useful ready load can advance refill while its peers work on their next cells");
            committed += 3;
        }
        assertTrue(OwnedCropDemand.dispatchProducers(batch, 4, committed, Map.of(new SubjectId("resident:next"), 3), 18).isEmpty(),
                "admitted cargo covers one normal load without recalling every remaining pocket");
        assertTrue(OwnedCropDemand.dispatchProducers(batch, 4, 0, Map.of(new SubjectId("resident:partial"), 2), 18).isEmpty(),
                "ordinary buffer refill does not dispatch less than a consumer recipe");
    }

    @Test void aHomeWithBreadWaitsForAWholeLoadAndAHungryOneDoesNot() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15"); long day = rules.residentLife().dayTicks();
        var production = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        var fed = new HouseholdFoodDemand.Demand(300, 240, 900, 900, SupplyReservePlanner.Rate.of(180, day), 0);
        var hungry = new HouseholdFoodDemand.Demand(300, 241, 900, 900, SupplyReservePlanner.Rate.of(180, day), 0);
        var whole = OwnedCropDemand.deliveryBatches(rules, production, fed).get(ResourceSiteKind.WHEAT_FIELD);
        assertEquals(whole.minimum(), whole.load());
        assertEquals(1, OwnedCropDemand.deliveryBatches(rules, production, hungry).get(ResourceSiteKind.WHEAT_FIELD).load());
        var before = OwnedCropDemand.deliveryBatches(FrontierRulesets.installed("frontier-v3-natural-solo-30-r14"), production, fed).get(ResourceSiteKind.WHEAT_FIELD);
        assertEquals(1, before.load(), "earlier rules keep their behaviour");
    }

    @Test void aSubRecipeReserveGapDoesNotRecallACompletePocket() {
        var actor = new SubjectId("resident:ready");
        for (int buffer : List.of(72, 95)) {
            var batch = new OwnedCropDemand.DeliveryBatch(3, buffer);
            assertEquals(Set.of(), dispatch(batch, buffer - 1, 0, Map.of(actor, 3)),
                    "the covered recipe and nearly full reserve allow another harvest");
            assertEquals(Set.of(actor), dispatch(batch, buffer - 3, 0, Map.of(actor, 3)),
                    "a complete consumer batch now needs replenishment");
            assertEquals(Set.of(actor), dispatch(batch, 2, 0, Map.of(actor, 1)),
                    "the immediate recipe restart still sends a useful partial pocket");
        }
    }

    @Test void aggregateLeadReserveCanRequireSeveralBoundedProducerLoads() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
        long lead = rules.goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks();
        var food = new HouseholdFoodDemand.Demand(256, 256, 768, 768, SupplyReservePlanner.Rate.of(128, lead), 0);
        var production = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        var reserve = OwnedCropDemand.deliveryBatches(rules, production, food).get(ResourceSiteKind.WHEAT_FIELD);
        assertEquals(128, reserve.buffer(), "the declared consumption over one replenishment lead exceeds one pocket");
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two"); var c = new SubjectId("resident:three");
        assertEquals(Set.of(a, b), dispatch(reserve, 64, 16, Map.of(a, 20, b, 28, c, 4)),
                "cover the remaining 48 items with real loads even though one stack is already stored");
        assertTrue(dispatch(reserve, 64, 64, Map.of(a, 20, b, 28, c, 4)).isEmpty(),
                "the same in-flight stock covers the reserve once and prevents extra departures");
        assertThrows(IllegalArgumentException.class, () -> new OwnedCropDemand.DeliveryBatch(65, 128),
                "a consumer recipe threshold must still fit one actual producer pocket");
    }
    /** Three grains a trip took a farmer to the store and back five hundred times in twelve days. */
    @Test void aFedSettlementCarriesGrainInLotsAndAHungryOneByTheFirstRecipe() {
        var lots = FrontierRulesets.installed("frontier-v3-natural-solo-30-r10");
        var before = FrontierRulesets.installed("frontier-v3-natural-solo-30-r7");
        long day = lots.residentLife().dayTicks();
        var production = new OwnedProductionDemand.Result(List.of(), Map.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of());
        var fed = new HouseholdFoodDemand.Demand(300, 240, 900, 900, SupplyReservePlanner.Rate.of(180, day), 0);
        var hungry = new HouseholdFoodDemand.Demand(300, 241, 900, 900, SupplyReservePlanner.Rate.of(180, day), 0);
        java.util.function.BiFunction<FrontierRuleset, HouseholdFoodDemand.Demand, OwnedCropDemand.DeliveryBatch> batch = (rules, food) ->
                OwnedCropDemand.deliveryBatches(rules, production, food).get(ResourceSiteKind.WHEAT_FIELD);
        assertEquals(15, batch.apply(lots, fed).minimum());
        assertEquals(3, batch.apply(lots, hungry).minimum());
        assertEquals(3, batch.apply(before, fed).minimum());
        var farmer = new SubjectId("resident:one");
        assertTrue(dispatch(batch.apply(lots, fed), 0, 0, Map.of(farmer, 14)).isEmpty());
        assertEquals(Set.of(farmer), dispatch(batch.apply(lots, fed), 0, 0, Map.of(farmer, 15)));
        assertEquals(Set.of(farmer), dispatch(batch.apply(lots, hungry), 0, 0, Map.of(farmer, 3)));
    }
    @Test void replenishmentDoesNotRecallEveryPartialPocketAfterTheFirstRecipeIsCovered() {
        var a = new SubjectId("resident:one"); var b = new SubjectId("resident:two"); var c = new SubjectId("resident:three");
        var batch = new OwnedCropDemand.DeliveryBatch(3, 12);
        assertEquals(Set.of(a), dispatch(batch, 2, 0, Map.of(a, 1, b, 1, c, 1)),
                "one actual missing item restarts the recipe without recalling three farmers");
        assertTrue(dispatch(batch, 2, 1, Map.of(a, 1, b, 1, c, 1)).isEmpty(),
                "the admitted delivery covers restart; partial pockets can keep cultivating");
        assertEquals(Set.of(b), dispatch(batch, 3, 0, Map.of(a, 1, b, 3, c, 1)),
                "one covered recipe is not the consumer's declared lead reserve");
        var leadReserve = new OwnedCropDemand.DeliveryBatch(3, 64);
        assertEquals(Set.of(a, b, c), dispatch(leadReserve, 5, 0, Map.of(a, 5, b, 12, c, 4)),
                "distributed stock must not wait for one farmer to accumulate the entire uncovered reserve");
        assertEquals(Set.of(a, c), dispatch(leadReserve, 5, 12, Map.of(a, 5, c, 4)),
                "an in-flight load covers only its quantity, not the whole remaining lead reserve");
        assertTrue(dispatch(leadReserve, 5, 59, Map.of(a, 5, c, 4)).isEmpty(),
                "stored and committed crop together cover the buffer without further departures");
        assertEquals(Set.of(b), dispatch(batch, 3, 0, Map.of(a, 3, b, 9, c, 3)),
                "one substantial load covers the remaining buffer while other farmers keep working");
        assertEquals(Set.of(a, b), dispatch(batch, 0, 0, Map.of(a, 1, b, 2)),
                "an empty consumer can still restart from several incomplete pockets");
        assertTrue(dispatch(batch, 9, 3, Map.of(a, 3, b, 3)).isEmpty());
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
