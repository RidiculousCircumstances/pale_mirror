package io.farfrontier.palemirror.frontier.v3.simulation;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Tag("long-offline")
final class ExtendedWorkshopTest {
    private static void succeeds(String... args) {
        assertEquals(0, SimulationMain.execute(args, System.out, System.err));
    }

    @Test void theFirstUnsupportedHarvestPreservesTheActualAdmissionEvenWithoutTheJournal(@TempDir Path dir) throws Exception {
        var seed = dir.resolve("hard-case.json");
        Files.writeString(seed, """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var output = dir.resolve("report");
        assertEquals(3, SimulationMain.execute(new String[]{"run", "--scenario", seed.toString(), "--out", output.toString(),
                "--mode", "event", "--journal", "totals", "--days", "42"}, System.out, System.err));
        var manifest = com.google.gson.JsonParser.parseString(Files.readString(output.resolve("manifest.json"))).getAsJsonObject();
        assertEquals("BLOCKED", manifest.get("status").getAsString());
        assertEquals(0, Files.size(output.resolve("events.jsonl")));
        var review = manifest.getAsJsonObject("blockedHarvest");
        assertEquals(review.get("tick").getAsLong() + 1, manifest.get("endExclusive").getAsLong());
        assertTrue(manifest.get("endExclusive").getAsLong() < manifest.get("requestedEndExclusive").getAsLong());
        assertFalse(review.get("harvestAdmitted").getAsBoolean());
        assertEquals(0, review.get("claimedSources").getAsInt());
        var gate = review.getAsJsonObject("fieldGate");
        assertEquals("NO_ACCEPTED_SOURCE", gate.get("admission").getAsString());
        assertEquals(3, gate.get("eligibleRipeCells").getAsLong());
        assertEquals(3, gate.get("receivingMinimum").getAsInt());
        assertEquals(2, gate.get("usableHarvestWear").getAsInt());
        var hoe = Files.readAllLines(output.resolve("tools.csv")).stream().filter(line -> line.contains(",minecraft:stone_hoe,"))
                .findFirst().orElseThrow().split(",");
        assertEquals(gate.get("serviceReserve").getAsInt(), Integer.parseInt(hoe[15]));
        assertEquals(gate.get("usableHarvestWear").getAsInt(), Integer.parseInt(hoe[17]));
        assertEquals(605, Long.parseLong(hoe[18]));
        assertEquals(0, Long.parseLong(hoe[9]));
        assertEquals(3, gate.getAsJsonArray("harvestWear").get(2).getAsJsonObject().get("units").getAsLong());
    }

    @Test void aMonthOfReceiptsAgreesAcrossCalendarModesAndAColdMealBoundary(@TempDir Path root) throws Exception {
        var seed = Files.writeString(root.resolve("seed.json"), """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var baseline = root.resolve("tick");
        var cut = root.resolve("cut");
        var fast = root.resolve("event");
        var resumed = root.resolve("resumed");
        succeeds("run", "--scenario", seed.toString(), "--out", baseline.toString(), "--days", "30");
        succeeds("run", "--scenario", seed.toString(), "--mode", "event", "--journal", "tail", "--out", fast.toString(), "--days", "30");
        succeeds("run", "--scenario", seed.toString(), "--out", cut.toString(), "--ticks", "50800");
        succeeds("resume", "--checkpoint", cut.resolve("checkpoints/tick-50800").toString(),
                "--ticks", "669200", "--mode", "event", "--journal", "totals", "--out", resumed.toString());
        assertEquals(0, Files.size(resumed.resolve("events.jsonl")));
        for (var candidate : List.of(fast, resumed)) {
            succeeds("compare", "--left", baseline.toString(), "--right", candidate.toString(), "--policy", "exact");
            var barrier = RunCheckpoint.read(candidate.resolve("checkpoints/day-30"));
            assertEquals(720000, barrier.tick());
            assertTrue(barrier.stockRevision() > 0);
            assertFalse(barrier.frontier().pending().isEmpty());
        }
        var compact = fast.resolve("events.jsonl");
        var history = Files.readAllLines(baseline.resolve("events.jsonl"));
        assertTrue(history.size() > 128);
        assertEquals(history.subList(history.size() - 128, history.size()), Files.readAllLines(compact));
        var exhausted = root.resolve("exhausted");
        assertEquals(3, SimulationMain.execute(new String[] {
                "resume", "--checkpoint", fast.resolve("checkpoints/day-30").toString(),
                "--days", "30", "--mode", "event", "--out", exhausted.toString()
        }, System.out, System.err));
        var manifest = com.google.gson.JsonParser.parseString(Files.readString(exhausted.resolve("manifest.json")))
                .getAsJsonObject();
        assertEquals("BLOCKED", manifest.get("status").getAsString());
        assertEquals("MATURE", manifest.get("lastSupportedBoundary").getAsString());
        assertEquals(1440000, manifest.get("requestedEndExclusive").getAsLong());
        assertEquals(1002001, manifest.get("endExclusive").getAsLong());
        assertEquals(20, manifest.get("closedMeals").getAsInt());
        assertFalse(Files.exists(exhausted.resolve("checkpoints")));
        try (var lines = Files.lines(exhausted.resolve("events.jsonl"))) {
            var last = com.google.gson.JsonParser.parseString(lines.reduce((a, b) -> b).orElseThrow()).getAsJsonObject();
            assertFalse(last.get("harvestAdmitted").getAsBoolean());
            assertEquals(0, last.get("timberAdmitted").getAsInt());
            assertEquals(1, last.getAsJsonObject("shortages").get("minecraft:oak_log").getAsInt());
        }
        Files.writeString(compact, "{}\n", StandardOpenOption.APPEND);
        assertEquals(2, SimulationMain.execute(new String[]{
                "compare", "--left", baseline.toString(), "--right", fast.toString(), "--policy", "exact"
        }, System.out, System.err));
        var windows = EconomicWindow.summarize(fast.resolve("daily.csv"), 720000, 24000);
        assertEquals(4, windows.size());
        assertEquals(4_320_000, windows.subList(1, 4).stream().mapToLong(EconomicWindow::residentTicks).sum());
        assertTrue(windows.getLast().meals() > 0);
        var terminal = EconomicWindow.schedule(fast.resolve("daily.csv"), 720000, 24000).lastThree();
        assertEquals(28, terminal.firstDay());
        assertEquals(30, terminal.lastDay());
        assertEquals(432000, terminal.residentTicks());
        assertEquals(14, windows.subList(1, 4).stream().mapToLong(EconomicWindow::loavesReleased).sum());
        assertTrue(terminal.starvationAtClose() > 0);
        assertTrue(terminal.affectedAtClose() > 0);
        var recipients = new TreeSet<String>();
        try (var lines = Files.lines(baseline.resolve("events.jsonl"))) {
            lines.map(line -> com.google.gson.JsonParser.parseString(line).getAsJsonObject())
                    .filter(record -> record.has("carriedBread") && record.get("closed").getAsBoolean())
                    .forEach(meal -> recipients.add(meal.get("resident").getAsString()));
        }
        assertEquals(6, recipients.size(), "a resident with a new signal displaced earlier publications");
    }
}
