package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Single-resident clock control. No meal, worker assignment or harvest is implied. */
final class NutritionProbe {
    private NutritionProbe() { }

    static int run(FrontierBootstrap bootstrap, ResidentProfile resident, ScenarioRun.Scenario scenario, long end,
            Path directory, PrintStream output) throws IOException {
        var owner = new ResidentControl(bootstrap, resident);
        var clock = new VirtualClock(scenario.startTick(), end);
        var queue = new TurnQueue(clock.now(), 64);
        long published = 0;
        long processed = 0;
        long cpuStart = System.nanoTime();
        try (var stream = Files.newBufferedWriter(directory.resolve("events.jsonl"), StandardOpenOption.CREATE_NEW)) {
            var receipts = new ArrayDeque<OwnerMailbox.Receipt<io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementActivityState.Changed>>();
            owner.schedule(queue, end, receipts::addLast);
            while (clock.ready()) {
                long tick = clock.now();
                processed += queue.closeTurn(tick, 64);
                while (!receipts.isEmpty()) {
                    var receipt = receipts.removeFirst();
                    var event = new LinkedHashMap<String, Object>();
                    event.put("tick", tick);
                    event.put("order", ++published);
                    event.put("owner", owner.published().owner().toString());
                    event.put("before", receipt.before());
                    event.put("after", receipt.after());
                    event.put("command", receipt.command().sequence());
                    event.put("resident", resident.id().value());
                    event.put("outcome", receipt.outcome().name());
                    var change = receipt.event().orElseThrow();
                    event.put("nutrition", change.person().nutrition());
                    event.put("starvation", change.person().starvation());
                    event.put("meals", change.person().mealsConsumed());
                    event.put("wake", owner.due());
                    stream.write(ScenarioRun.JSON.toJson(event));
                    stream.write(10);
                }
                clock.finishTick();
            }
        }
        var state = owner.read(end - 1);
        long elapsed = System.nanoTime() - cpuStart;
        var manifest = new LinkedHashMap<String, Object>();
        try (var origin = NutritionProbe.class.getResourceAsStream("/pm-sim-source.txt")) {
            if (origin == null) throw new IOException("missing simulator revision");
            manifest.put("revision", new String(origin.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII).strip());
        }
        manifest.put("revisionOfActivity", owner.published().revision());
        manifest.put("nextReview", owner.due());
        manifest.put("schema", 1);
        manifest.put("input", scenario);
        manifest.put("mode", "tick");
        manifest.put("scope", "nutrition-clock-only");
        manifest.put("world", bootstrap.worldId().value());
        manifest.put("settlement", resident.settlementId().value());
        manifest.put("resident", resident.id().value());
        manifest.put("endExclusive", end);
        manifest.put("state", state);
        manifest.put("status", "COMPLETE");
        manifest.put("jdk", Runtime.version().toString());
        manifest.put("platform", System.getProperty("os.name") + "/" + System.getProperty("os.arch"));
        Files.writeString(directory.resolve("performance.json"), ScenarioRun.JSON.toJson(
                Map.of("hostNanos", elapsed, "ticks", end - scenario.startTick(), "publications", published, "queuePeak", queue.peak(), "deliveries", processed, "skippedTicks", 0)),
                StandardOpenOption.CREATE_NEW);
        Files.writeString(directory.resolve("manifest.json"), ScenarioRun.JSON.toJson(manifest), StandardOpenOption.CREATE_NEW);
        output.println("COMPLETE nutrition-clock " + state.status() + " " + state.satietyUnits());
        return 0;
    }
}
