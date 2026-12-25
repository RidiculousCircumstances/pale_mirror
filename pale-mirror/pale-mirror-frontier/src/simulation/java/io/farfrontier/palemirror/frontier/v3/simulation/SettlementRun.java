package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.*;
import java.nio.file.*;
import java.util.*;

final class SettlementRun {
    private SettlementRun() { }

    static int execute(String action, Map<String, String> options, ScenarioRun.Scenario scenario, PrintStream out) throws IOException {
        var validate = action.equals("validate");
        var legal = validate ? Set.of("scenario", "foundation") : Set.of("scenario", "foundation", "out", "days", "ticks", "mode", "journal");
        if (!legal.containsAll(options.keySet()) || !options.containsKey("foundation"))
            throw new IllegalArgumentException("settlement requires --scenario and --foundation");
        var state = SettlementPackage.open(Path.of(options.get("foundation")));
        var rules = state.world.ruleset();
        if (!rules.id().equals(scenario.rules()) || state.world.seed() != scenario.seed()
                || scenario.startTick() != 0 || scenario.resident() != -1 || scenario.settlement() != 0)
            throw new IllegalArgumentException("different settlement, opening time, rules or seed");
        var summary = state.declaration();
        if (validate) {
            out.println(ScenarioRun.JSON.toJson(summary));
            return 0;
        }
        if (!action.equals("run") || !options.containsKey("out")
                || options.containsKey("days") == options.containsKey("ticks"))
            throw new IllegalArgumentException("run settlement expects --out and one interval");
        if (!options.getOrDefault("mode", "tick").equals("tick"))
            throw new UnsupportedOperationException("settlement requires tick until the full readiness proof");
        var interval = options.containsKey("days")
                ? Math.multiplyExact(rules.residentLife().dayTicks(), Long.parseLong(options.get("days")))
                : Long.parseLong(options.get("ticks"));
        if (interval < 1 || interval > 100_000_000L) throw new IllegalArgumentException("invalid interval");
        var target = Path.of(options.get("out")).toAbsolutePath().normalize();
        ScenarioRun.createOutput(target);
        Files.write(target.resolve("opening.json"), SettlementPackage.encode(summary), StandardOpenOption.CREATE_NEW);
        throw new UnsupportedOperationException("first owner turn not admitted");
    }
}
