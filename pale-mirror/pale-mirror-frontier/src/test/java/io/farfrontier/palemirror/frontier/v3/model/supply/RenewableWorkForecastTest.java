package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RenewableWorkForecastTest {
    private static final RenewableWorkForecast.Source RIPE = new RenewableWorkForecast.Source(1, 0, 10, 0, 100, 5, true, false);
    private static final RenewableWorkForecast.Source BARE = new RenewableWorkForecast.Source(1, 15, 10, 100, 100, 5, false, true);
    @Test void simultaneousMaturityAndShiftBoundariesFenceEveryWorkerAndCachedForecast() {
        var shifts = new SettlementDailySchedule(100, List.of(
                new SettlementDailySchedule.Segment(0, 50, SettlementDailySchedule.Window.WORK),
                new SettlementDailySchedule.Segment(50, 100, SettlementDailySchedule.Window.FREE)));
        var growing = new RenewableWorkForecast.Source(1, 0, 10, 20, 100, 5, true, false);
        var both = List.of(growing, growing);
        var memo = new RenewableWorkForecast.Memo(4);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(30, 2)), memo.forecast(both, 2, shifts, 0, 100).releases());
        assertTrue(memo.forecast(both, 2, shifts, 0, 29).releases().isEmpty());
        // Both ripen during time off; at the next shift neither worker can predate the other.
        assertEquals(List.of(new SupplyPlanner.OutputRelease(70, 2)), memo.forecast(both, 2, shifts, 40, 100).releases());
        assertEquals(List.of(new SupplyPlanner.OutputRelease(30, 2)), memo.forecast(both, 2, shifts, 100, 100).releases());
    }
    @Test void retainedOwnerForecastsStillRecheckEveryChangedBiologyAndWorkInput() {
        var memo = new RenewableWorkForecast.Memo(4);
        var sources = List.of(BARE, BARE);
        var original = memo.assess(sources, 1, 1000, 1000, 260);
        assertEquals(RenewableWorkForecast.assess(sources, 1, 1000, 1000, 260), original);
        assertEquals(RenewableWorkForecast.assess(List.of(RIPE, BARE), 1, 1000, 1000, 260),
                memo.assess(List.of(RIPE, BARE), 1, 1000, 1000, 260));
        assertEquals(RenewableWorkForecast.assess(sources, 2, 1000, 1000, 260), memo.assess(sources, 2, 1000, 1000, 260));
        assertEquals(RenewableWorkForecast.assess(sources, 1, 1000, 500, 500), memo.assess(sources, 1, 1000, 500, 500));
        assertEquals(original, memo.assess(sources, 1, 1000, 1000, 260));
        assertThrows(IllegalArgumentException.class, () -> memo.assess(sources, 0, 1000, 1000, 260));
    }

    @Test void addedBareLandDoesNotDelayFirstRipeYieldAndSharedWorkersAreNotMultiplied() {
        var sources = new ArrayList<RenewableWorkForecast.Source>(); sources.add(RIPE);
        sources.addAll(Collections.nCopies(100, BARE));
        var forecast = RenewableWorkForecast.assess(sources, 1, 1000, 1000, 1000);
        assertEquals(new SupplyPlanner.OutputRelease(10, 1), forecast.getFirst());
        assertTrue(forecast.getLast().recipes() <= 100, "finite shared work, not a worker per cell");
        var parallel = RenewableWorkForecast.assess(List.of(RIPE, RIPE), 2, 1000, 1000, 100);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(10, 2)), parallel);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(10, 1), new SupplyPlanner.OutputRelease(20, 2)),
                RenewableWorkForecast.assess(List.of(RIPE, RIPE), 1, 1000, 1000, 100));
    }
    @Test void aPreparedCellSowerPaysOnlyItsOwnPreparationInTheHarvestPrefix() {
        var forecast = new RenewableWorkForecast.Memo(1).forecast(List.of(RIPE, BARE), 2, 1, 1000, 1000, 130);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(10, 1), new SupplyPlanner.OutputRelease(125, 2)), forecast.releases());
        assertEquals(List.of(new FiniteProductionCapacity.Limit(1, 10), new FiniteProductionCapacity.Limit(2, 35)),
                forecast.labour());
        assertEquals(List.of(new FiniteProductionCapacity.Limit(1, 0), new FiniteProductionCapacity.Limit(2, 15)),
                forecast.bareLabour());
    }
    @Test void firstMatureHarvestDoesNotPrepayAllBareSoilAndRenewalDoesNotRetillIt() {
        var ripe = new RenewableWorkForecast.Source(1, 0, 10, 0, 100, 5, true, false, 0, 1);
        var bare = new RenewableWorkForecast.Source(1, 15, 10, 100, 100, 5, false, true, 1, 1);
        var forecast = new RenewableWorkForecast.Memo(1).forecast(List.of(ripe, bare), 1, 1000, 1000, 260);
        assertEquals(new FiniteProductionCapacity.Limit(1, 1), forecast.wear().getFirst(), "first harvest needs only its own wear");
        assertEquals(new FiniteProductionCapacity.Limit(3, 4), forecast.wear().getLast(), "two bare-cell harvests share one initial till, not two");
        assertEquals(List.of(new FiniteProductionCapacity.Limit(1, 1), new FiniteProductionCapacity.Limit(2, 2),
                new FiniteProductionCapacity.Limit(3, 3)), forecast.harvestWear(), "protect harvesting without reserving already paid soil work twice");
        assertEquals(List.of(new FiniteProductionCapacity.Limit(1, 10), new FiniteProductionCapacity.Limit(2, 35),
                new FiniteProductionCapacity.Limit(3, 50)), forecast.labour(), "only the chosen source's preparation and harvest occupy labour; growth does not");
    }
    @Test void growthDoesNotOccupyWorkersAndRenewalNeedsNewSowingAndGrowth() {
        var forecast = RenewableWorkForecast.assess(List.of(BARE, BARE), 1, 1000, 1000, 260);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(125, 1), new SupplyPlanner.OutputRelease(140, 2),
                new SupplyPlanner.OutputRelease(240, 3), new SupplyPlanner.OutputRelease(255, 4)), forecast);
        assertTrue(RenewableWorkForecast.assess(List.of(BARE), 1, 1000, 500, 500).isEmpty());
    }

    @Test void aSecondWorkerOnlyChangesHarvestAfterRelease() {
        var calendar = io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.initial();
        var cells = java.util.Collections.nCopies(6, new RenewableWorkForecast.Source(1, 0, 100, 0, 1000, 10, true, false, 0, 1));
        var memo = new RenewableWorkForecast.Memo(8);
        for (long horizon : List.of(300L, 550L, 800L)) {
            var single = memo.forecast(cells, 1, calendar, 0, horizon);
            var both = memo.forecast(cells, List.of(0L, 0L), calendar, 0, horizon);
            var delayed = memo.forecast(cells, List.of(0L, 300L), calendar, 0, horizon);
            assertEquals(Math.min(6, horizon / 100), single.releases().getLast().recipes());
            assertEquals(6, both.releases().getLast().recipes());
            assertEquals(6, both.wear().getLast().units());
            assertEquals(horizon == 300 ? 3 : 6, delayed.releases().getLast().recipes());
            assertEquals(6, both.firstRecipe().size());
        }
    }
    @Test void additionalSowersDoNotMultiplyTheAvailableHarvestTools() {
        var memo = new RenewableWorkForecast.Memo(8);
        var ripe = new RenewableWorkForecast.Source(1, 0, 10, 0, 100, 5, true, false, 0, 1);
        var prepared = new RenewableWorkForecast.Source(1, 15, 10, 100, 100, 5, false, false, 0, 1);
        var untilled = new RenewableWorkForecast.Source(1, 15, 10, 100, 100, 5, false, false, 1, 1);
        assertEquals(List.of(new SupplyPlanner.OutputRelease(10, 1), new SupplyPlanner.OutputRelease(125, 2)),
                memo.forecast(List.of(ripe, prepared), 2, 1, 1000, 1000, 150).releases());
        assertEquals(memo.forecast(List.of(ripe, untilled), 1, 1000, 1000, 150).releases(),
                memo.forecast(List.of(ripe, untilled), 2, 1, 1000, 1000, 150).releases());
        assertEquals(List.of(new SupplyPlanner.OutputRelease(10, 1), new SupplyPlanner.OutputRelease(20, 2)),
                memo.forecast(List.of(ripe, ripe), 2, 1, 1000, 1000, 150).releases());
    }
}
