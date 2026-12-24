package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OvenBoundaryTest {
    @Test void theFirstLoafCannotUseHeatAfterTheLastPlank(@org.junit.jupiter.api.io.TempDir Path root) throws Exception {
        var passport = root.resolve("continuous.json");
        Files.writeString(passport, """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var scenario = ScenarioRun.Scenario.read(passport);
        var rules = FrontierRulesets.installed(scenario.rules());
        var map = new WorkshopMap(AuthoredTerrain.plain(rules, true, 0), 0, false, true, true, 3, true, true, 0);
        try (var journal = new PublicationJournal(Files.createFile(root.resolve("events.jsonl")), PublicationJournal.Mode.TOTALS)) {
            var driver = new WorkshopProbe.Driver(map, scenario.profile(), journal, 1, 100);
            var seen = new TreeSet<ProductionStationReview.Reason>();
            var seed = new Random(scenario.seed());
            DecisionIdentifiers.withSource(() -> new UUID(seed.nextLong(), seed.nextLong()),
                    () -> driver.run(53000, null, scenario, "test", "event", snapshot -> {
                        var oven = driver.currentRun;
                        if (!driver.cooking || oven == null || seen.contains(ProductionStationReview.Reason.FUEL)) return;
                        var machine = oven.station().machine();
                        if (machine.burnRemaining(snapshot.tick()) == 0 || machine.operation().isEmpty()) return;
                        checkColdFork(map, oven, snapshot.tick());
                        seen.add(ProductionStationReview.Reason.FUEL);
                        // Read before the owner receives its actual completion.
                        // A same-tick renewal can move the next deadline, so read it
                        // only after that turn closes.
                        class Observe {
                            void before(long due) {
                                driver.queue.post(due, TurnQueue.Lane.INPUT, "inspect-oven", () -> {
                                    var operation = oven.station().machine().operation().orElseThrow();
                                    var work = operation.progress().orElseThrow();
                                    if (work.completedAt(due) < work.requiredMilliWork()) {
                                        before(Math.max(due + 1, oven.station().nextReviewTick()));
                                        return;
                                    }
                                    checkFullFork(map, oven, due);
                                    seen.add(ProductionStationReview.Reason.OUTPUT_SPACE);
                                });
                            }
                        }
                        new Observe().before(oven.station().nextReviewTick());
                    }));
            assertEquals(Set.of(ProductionStationReview.Reason.FUEL, ProductionStationReview.Reason.OUTPUT_SPACE), seen);
            assertTrue(driver.outputReady || driver.diningRounds > 0);
        }
    }

    private static void checkFullFork(WorkshopMap map, ForgeRun oven, long tick) {
        var state = oven.station();
        var stock = oven.stock();
        var output = state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var port = ContainerResourceAccounts.id(output);
        var prior = new SubjectId("lot:previous-bread");
        var lots = new TreeMap<>(stock.resources().lots());
        lots.put(prior, new ResourceLot(prior, map.home, "minecraft:bread", 64, "previous-batch", List.of()));
        var accounts = new TreeMap<>(stock.resources().accounts());
        assertNull(accounts.put(port, new CustodyAccount(port, output, Map.of(prior, 64), Map.of())));
        var busy = ResourceStockState.fresh(stock.owner(), new FungibleResourceLedger(lots,
                stock.resources().claims(), accounts, stock.resources().bindings()), stock.controllers(), stock.sources());
        var installed = map.ports.stream().filter(portState -> portState.container().id().equals(state.station().containerId()))
                .findFirst().orElseThrow();
        var blocked = ProductionStationReview.decide(state, busy, Optional.empty(), installed,
                map.rules.production(), map.rules.workCatalog(), map.rules.tools(), tick, Optional.empty());
        assertEquals(Set.of(ProductionStationReview.Reason.OUTPUT_SPACE), blocked.gate().reasons());
        assertTrue(blocked.gate().deadline().isEmpty());
        var idle = blocked.change().orElseThrow().apply(state);
        assertTrue(idle.pending().isEmpty());
        var held = idle.machine().operation().orElseThrow();
        assertTrue(held.complete());
        assertFalse(held.transformed());
        var unblocked = ProductionStationReview.decide(idle, stock, Optional.empty(), installed,
                map.rules.production(), map.rules.workCatalog(), map.rules.tools(), tick + 1, Optional.empty());
        var offer = unblocked.change().orElseThrow().apply(idle).pending().orElseThrow().cold().orElseThrow();
        var paid = stock.apply(offer);
        assertSame(paid, paid.apply(offer));
        assertEquals(1, paid.resources().totalQuantity(map.home, "minecraft:bread"));
        assertEquals(3, stock.resources().totalQuantity(map.home, "minecraft:wheat")
                - paid.resources().totalQuantity(map.home, "minecraft:wheat"));
    }

    private static void checkColdFork(WorkshopMap map, ForgeRun oven, long now) {
        var station = oven.station();
        var stock = oven.stock();
        var spec = station.station();
        var fuel = ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL));
        var input = ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT));
        var resources = stock.resources();
        var fuelLots = resources.accounts().get(fuel).lotQuantities();
        assertFalse(fuelLots.isEmpty());
        // Independent control for a fuel supply withdrawn after the first burn.
        var dry = ResourceStockState.fresh(stock.owner(), resources.destroy(fuel, fuelLots, Map.of()),
                stock.controllers(), stock.sources());
        var installed = map.ports.stream().filter(port -> port.container().id().equals(spec.containerId())).findFirst().orElseThrow();
        long at = now + station.machine().burnRemaining(now);
        var supplied = oven.reviewStation(at, Optional.empty());
        assertFalse(supplied.gate().reasons().contains(ProductionStationReview.Reason.FUEL));
        var blocked = ProductionStationReview.decide(station, dry, Optional.empty(), installed,
                map.rules.production(), map.rules.workCatalog(), map.rules.tools(), at, Optional.empty());
        var expected = EnumSet.copyOf(supplied.gate().reasons());
        expected.add(ProductionStationReview.Reason.FUEL);
        assertEquals(expected, blocked.gate().reasons());
        assertTrue(blocked.gate().deadline().isEmpty());
        var paused = blocked.change().orElseThrow().apply(station);
        assertTrue(paused.pending().isEmpty());
        var operation = paused.machine().operation().orElseThrow();
        assertFalse(operation.transformed());
        assertFalse(operation.progress().orElseThrow().running());
        assertEquals(3, dry.resources().accounts().get(input).lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
    }
}
