package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Each side is a separate installed pm-sim process. No database, launcher
 * script from the input package, or shared output directory is required. */
final class PairedExperiment {
    private PairedExperiment() { }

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
        if (!inputs.keySet().equals(Set.of("left", "right", "scenario", "ticks", "policy", "out")))
            throw new IllegalArgumentException("batch expects --left INSTALL --right INSTALL --scenario FILE --ticks N --policy exact|economy --out DIR");
        var policy = inputs.get("policy");
        if (!Set.of("exact", "economy").contains(policy)) throw new UnsupportedOperationException("unsupported pair policy");
        var target = Path.of(inputs.get("out")).toAbsolutePath().normalize();
        var input = Path.of(inputs.get("scenario")).toAbsolutePath();
        var scenario = ScenarioRun.Scenario.read(input);
        long ticks = Long.parseLong(inputs.get("ticks"));
        if (!scenario.profile().equals("workshop-continuous") || ticks < 1 || ticks > 100_000_000L)
            throw new IllegalArgumentException("batch requires a bounded continuous workshop");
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
