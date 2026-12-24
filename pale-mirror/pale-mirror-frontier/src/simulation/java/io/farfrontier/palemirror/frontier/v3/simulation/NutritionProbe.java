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
        var rules = bootstrap.ruleset().residentLife();
        var state = ResidentNutrition.nourishedAtTick(scenario.startTick(), rules);
        long sequence = 0;
        long cpuStart = System.nanoTime();
        try (var stream = Files.newBufferedWriter(directory.resolve("events.jsonl"), StandardOpenOption.CREATE_NEW)) {
            for (long tick = scenario.startTick(); tick < end; tick++) {
                var after = state.accrueThrough(tick, rules, resident.characteristics().effectiveMetabolismPermille(tick));
                if (after.status() != state.status()) {
                    var event = new LinkedHashMap<String, Object>();
                    event.put("tick", tick);
                    event.put("order", ++sequence);
                    event.put("resident", resident.id().value());
                    event.put("from", state.status());
                    event.put("to", after.status());
                    event.put("satiety", after.satietyUnits());
                    event.put("remainder", after.fractionalProgress());
                    stream.write(ScenarioRun.JSON.toJson(event));
                    stream.write(10);
                }
                state = after;
            }
        }
        long elapsed = System.nanoTime() - cpuStart;
        var manifest = new LinkedHashMap<String, Object>();
        try (var origin = NutritionProbe.class.getResourceAsStream("/pm-sim-source.txt")) {
            if (origin == null) throw new IOException("missing simulator revision");
            manifest.put("revision", new String(origin.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII).strip());
        }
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
                Map.of("hostNanos", elapsed, "ticks", end - scenario.startTick(), "statusChanges", sequence, "skippedTicks", 0)),
                StandardOpenOption.CREATE_NEW);
        Files.writeString(directory.resolve("manifest.json"), ScenarioRun.JSON.toJson(manifest), StandardOpenOption.CREATE_NEW);
        output.println("COMPLETE nutrition-clock " + state.status() + " " + state.satietyUnits());
        return 0;
    }
}
