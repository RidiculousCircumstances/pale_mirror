package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class OutputCollectionTest {
    private static final FrontierRuleset LOTS = FrontierRulesets.installed("frontier-v3-natural-solo-30-r5");
    private static final SubjectId HOME = new SubjectId("settlement:1");
    private static final long EVENING = LOTS.residentLife().workTicks() - 1;

    private static CargoDeliveryNeed loaves(int count, boolean blocks) { return finished(FoodCatalog.BREAD, count, blocks); }
    private static CargoDeliveryNeed finished(String goods, int count, boolean blocks) {
        var station = new ProductionStationSpec(new SubjectId("station:oven"), new SubjectId("facility:oven"), new SubjectId("container:oven"),
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("oven"), SurfaceAnchor.at(0, 64, 0),
                SurfaceAnchor.at(0, 64, 1), FacilityFacing.NORTH, List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.of(4));
        return new CargoDeliveryNeed(new CanonicalOwnerId(new WorldId("test:lots"), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.id()),
                new SubjectId("delivery:oven-bread"),
                new CargoDeliveryNeed.Collect(new ShipmentEndpoint.ProductionPort(HOME, station, ActorContainerItemOrder.StationPort.OUTPUT, SurfaceAnchor.at(2, 64, 1))),
                new CargoDeliveryNeed.Material(goods, count), blocks);
    }
    private static boolean fetched(FrontierRuleset rules, CargoDeliveryNeed need, int stored, List<CargoDeliveryNeed> previous, long tick) {
        return !OutputCollection.worthwhile(rules, List.of(need), Map.of(FoodCatalog.BREAD, stored), Map.of(FoodCatalog.BREAD, 60L), previous, List.of(), tick).isEmpty();
    }

    @Test void aFewLoavesWaitWhileTheStoreHoldsADayOfFood() {
        assertFalse(fetched(LOTS, loaves(3, false), 60, List.of(), EVENING));
        assertTrue(fetched(LOTS, loaves(16, false), 60, List.of(), EVENING), "a full lot is worth the walk");
        assertTrue(fetched(LOTS, loaves(3, false), 59, List.of(), EVENING), "food is short");
        assertTrue(fetched(LOTS, loaves(3, true), 60, List.of(), EVENING), "the oven cannot continue");
        assertTrue(fetched(LOTS, loaves(3, false), 60, List.of(), 0), "the morning round leaves nothing behind for long");
    }
    @Test void anIssuedRequestIsNotWithdrawnBetweenReviews() {
        var need = loaves(3, false);
        assertTrue(fetched(LOTS, need, 60, List.of(need), EVENING));
    }
    @Test void earlierRulesFetchEveryLoafAtOnce() {
        assertTrue(fetched(FrontierRulesets.installed("frontier-v3-natural-solo-30-r3"), loaves(1, false), 600, List.of(), EVENING));
    }
    @Test void charcoalWaitsForALotWhileTheStoreHoldsOne() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
        java.util.function.BiFunction<Integer, Integer, Boolean> carried = (count, stored) -> !OutputCollection.worthwhile(rules,
                List.of(finished("minecraft:charcoal", count, false)), Map.of("minecraft:charcoal", stored), Map.of(), List.of(), List.of(), EVENING).isEmpty();
        assertFalse(carried.apply(3, 8));
        assertTrue(carried.apply(8, 8), "a full lot is worth the walk");
        assertTrue(carried.apply(3, 7), "the store runs low");
    }
}
