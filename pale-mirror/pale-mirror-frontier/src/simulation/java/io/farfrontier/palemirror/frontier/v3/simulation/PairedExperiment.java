package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Each side is a separate installed pm-sim process. No database, launcher
 * script from the input package, or shared output directory is required. */
final class PairedExperiment {
    private PairedExperiment() { }

    private record Home(Path file, ScenarioRun.Scenario scenario) { }

    /** Each home owns a separate world. The numbers may be aggregated only
     * after both executions of that particular scenario pass the input checks. */
    private static int isolated(Map<String, String> inputs, PrintStream out, Path input, Path target, long ticks)
            throws IOException {
        var cases = new TreeMap<Integer, Home>();
        if (!Files.isDirectory(input, LinkOption.NOFOLLOW_LINKS)) throw new IOException("expected scenario directory");
        try (var files = Files.newDirectoryStream(input, "*.json")) {
            for (var file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    throw new IllegalArgumentException("panel requires regular scenario files");
                var scenario = continuous(file);
                if (cases.putIfAbsent(scenario.settlement(), new Home(file, scenario)) != null)
                    throw new IllegalArgumentException("duplicate isolated settlement " + scenario.settlement());
                if (cases.size() > 12) throw new IllegalArgumentException("too many settlements for this ruleset");
            }
        }
        if (cases.isEmpty()) throw new IllegalArgumentException("empty scenario panel");
        try (var quiet = new PrintStream(OutputStream.nullOutputStream())) {
            for (var entry : cases.values())
                ScenarioRun.execute("validate", Map.of("scenario", entry.file().toString()), quiet);
        }
        ScenarioRun.createOutput(target);
        var rows = new ArrayList<Map<String, Object>>();
        var index = new TreeMap<String, Object>();
        index.put("scope", "isolated JVM per home and side; no cross-world aid or traffic");
        index.put("policy", inputs.get("policy"));
        index.put("plannedHomes", cases.keySet());
        index.put("pairs", rows);
        var table = target.resolve("paired-windows.jsonl");
        for (var entry : cases.entrySet()) {
            var home = entry.getValue();
            var run = target.resolve("settlement-" + entry.getKey());
            int status = pair(inputs, out, home.file(), home.scenario(), run, ticks);
            if (status == 0) publishWindows(target, ticks, table, run);
            rows.add(Map.of("scenarioSha256", home.scenario().digest(), "settlementIndex", entry.getKey(),
                    "folder", run.getFileName().toString(), "status", status));
            index.put("completed", status == 0 && rows.size() == cases.size());
            Files.writeString(target.resolve("panel.json"), ScenarioRun.JSON.toJson(index));
            if (status != 0) return status;
        }
        return 0;
    }

    private static void publishWindows(Path target, long ticks, Path table, Path run) throws IOException {
        for (var side : List.of("left", "right")) {
            var result = run.resolve(side);
            var runFacts = com.google.gson.JsonParser.parseString(Files.readString(result.resolve("manifest.json"))).getAsJsonObject();
            long length = runFacts.get("calendarDayTicks").getAsLong();
            var book = EconomicWindow.schedule(result.resolve("daily.csv"), ticks, length);
            var cells = new TreeMap<String, Object>();
            cells.put("side", side);
            cells.put("revision", runFacts.get("revision"));
            cells.put("residentWindows", book.windows());
            cells.put("lastThreeCalendarDays", book.lastThree());
            cells.put("folder", target.relativize(result).toString());
            Files.writeString(table, ScenarioRun.JSON.toJson(cells) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
    }

    private static int run(Path installation, Path scenario, long ticks, String mode, Path destination) throws IOException {
        var command = installation.resolve("bin/pm-sim").toAbsolutePath();
        if (!Files.isRegularFile(command) || !Files.isExecutable(command))
            throw new IOException("expected installed pm-sim in " + installation);
        var process = new ProcessBuilder(command.toString(), "run", "--scenario", scenario.toString(),
                "--mode", mode, "--ticks", Long.toString(ticks), "--out", destination.toString())
                .redirectOutput(destination.resolveSibling(destination.getFileName() + ".stdout").toFile())
                .redirectError(destination.resolveSibling(destination.getFileName() + ".stderr").toFile()).start();
        try {
            return process.waitFor();
        } catch (InterruptedException interrupted) {
            process.destroy();
            Thread.currentThread().interrupt();
            throw new IOException("interrupted workshop pair", interrupted);
        }
    }

    static int execute(Map<String, String> inputs, PrintStream out) throws IOException {
        boolean panel = inputs.containsKey("panel");
        if (!inputs.keySet().equals(Set.of("left", "right", panel ? "panel" : "scenario", "ticks", "policy", "out")))
            throw new IllegalArgumentException("batch expects --left INSTALL --right INSTALL --scenario FILE or --panel DIR --ticks N --policy exact|economy --out DIR");
        var policy = inputs.get("policy");
        if (!Set.of("exact", "economy").contains(policy)) throw new UnsupportedOperationException("unsupported pair policy");
        var target = Path.of(inputs.get("out")).toAbsolutePath().normalize();
        var input = Path.of(inputs.get(panel ? "panel" : "scenario")).toAbsolutePath();
        long ticks = Long.parseLong(inputs.get("ticks"));
        if (ticks < 1 || ticks > 100_000_000L) throw new IllegalArgumentException("batch requires a bounded window");
        if (panel) return isolated(inputs, out, input, target, ticks);
        return pair(inputs, out, input, continuous(input), target, ticks);
    }

    private static ScenarioRun.Scenario continuous(Path file) throws IOException {
        var scenario = ScenarioRun.Scenario.read(file);
        if (!scenario.profile().equals("workshop-continuous"))
            throw new IllegalArgumentException("batch needs a continuous workshop");
        return scenario;
    }

    private static int pair(Map<String, String> inputs, PrintStream out, Path input, ScenarioRun.Scenario scenario,
            Path target, long ticks) throws IOException {
        var policy = inputs.get("policy");
        ScenarioRun.createOutput(target);
        var pinned = Files.copy(input, target.resolve("scenario.json"));
        if (!ScenarioRun.Scenario.read(pinned).equals(scenario)) throw new IOException("scenario changed during capture");
        var times = new TreeMap<String, Object>();
        for (var side : List.of("left", "right")) {
            var mode = side.equals("right") && policy.equals("exact") ? "event" : "tick";
            long launch = System.nanoTime();
            int status = run(Path.of(inputs.get(side)), pinned, ticks, mode, target.resolve(side));
            times.put(side, Map.of("wallNanos", System.nanoTime() - launch, "status", status, "driver", mode));
            Files.writeString(target.resolve("runs.json"), ScenarioRun.JSON.toJson(times));
            if (status != 0) return status;
        }
        var comparison = Map.of("policy", policy, "left", target.resolve("left").toString(),
                "right", target.resolve("right").toString());
        var result = new ByteArrayOutputStream();
        int code = ExperimentComparison.compare(comparison, new PrintStream(result, true, java.nio.charset.StandardCharsets.UTF_8));
        Files.write(target.resolve(code == 6 ? "first-difference.json" : "comparison.json"), result.toByteArray(),
                StandardOpenOption.CREATE_NEW);
        out.write(result.toByteArray());
        return code;
    }
}
