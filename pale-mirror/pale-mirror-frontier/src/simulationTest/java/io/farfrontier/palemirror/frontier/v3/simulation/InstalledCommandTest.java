package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class InstalledCommandTest {
    @Test void miningIdentitySurvivesASeparateProcessAfterTheFirstOwnerGrant(@TempDir Path root) throws Exception {
        var input = Files.writeString(root.resolve("scenario.json"), """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        var run = root.resolve("run");
        var continued = root.resolve("continued");
        command(root, "run", "--scenario", input.toString(), "--ticks", "199", "--out", run.toString());
        command(root, "resume", "--checkpoint", run.resolve("checkpoints").toString(),
                "--ticks", "301", "--out", continued.toString());
        var home = RunCheckpoint.read(continued.resolve("checkpoints/tick-500"));
        assertEquals(500, home.tick());
        assertEquals(199, com.google.gson.JsonParser.parseString(Files.readString(continued.resolve("manifest.json")))
                .getAsJsonObject().get("replayedPrefixTicks").getAsLong());
    }

    private static void command(Path root, String... options) throws Exception {
        var args = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp", Path.of(System.getProperty("staged.simulation.lib"), "*").toString(),
                SimulationMain.class.getName()));
        args.addAll(List.of(options));
        var log = root.resolve(options[0] + ".log");
        var process = new ProcessBuilder(args).directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(45, TimeUnit.SECONDS), "installed command exceeded its test window");
            assertEquals(0, process.exitValue(), () -> {
                try { return Files.readString(log); }
                catch (java.io.IOException unavailable) { return unavailable.toString(); }
            });
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    @Test void oneTownCannotBeCountedTwiceAsIndependentObservations(@TempDir Path root) throws Exception {
        var panel = Files.createDirectory(root.resolve("towns"));
        var input = Files.writeString(panel.resolve("first.json"), """
                {"schema":1,"profile":"workshop-continuous","rules":"frontier-v3-natural-twelve-r43","seed":140,"startTick":0,"resident":0}
                """);
        Files.copy(input, panel.resolve("again.json"));
        var target = root.resolve("ineligible");
        assertEquals(2, SimulationMain.execute(new String[]{"batch", "--panel", panel.toString(),
                "--left", "never-start-left", "--right", "never-start-right", "--out", target.toString(),
                "--ticks", "100", "--policy", "exact"}, System.out, System.err));
        assertFalse(Files.exists(target));
    }

    @Test void incompleteTransportIsRejectedBeforeWritingTheWindow(@TempDir Path root) throws Exception {
        var dir = Path.of(System.getProperty("staged.simulation.lib"));
        var dependencies = new ArrayList<String>();
        boolean kernel = false;
        try (var files = Files.list(dir)) {
            for (var jar : files.filter(file -> file.toString().endsWith(".jar")).sorted().toList()) {
                try (var archive = new JarFile(jar.toFile())) {
                    assertFalse(archive.stream().anyMatch(entry -> entry.getName().startsWith("net/minecraft/")
                            || entry.getName().startsWith("net/neoforged/")), jar.toString());
                }
                if (jar.getFileName().toString().contains("navigation-native")) kernel = true;
                else dependencies.add(jar.toString());
            }
        }
        assertTrue(kernel);
        var scenario = Files.writeString(root.resolve("seed.json"), """
                {"schema":1,"profile":"workshop","rules":"frontier-v3-production-r15","seed":140,"startTick":0,"resident":0}
                """);
        var target = root.resolve("rejected");
        var output = root.resolve("command.log");
        var command = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", String.join(File.pathSeparator, dependencies), SimulationMain.class.getName(), "run",
                "--scenario", scenario.toString(), "--ticks", "1000", "--out", target.toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(command.waitFor(30, TimeUnit.SECONDS));
            assertEquals(3, command.exitValue(), () -> output.toString());
            assertTrue(Files.readString(output).contains("UNSUPPORTED native navigation unavailable"));
            assertFalse(Files.exists(target));
        } finally {
            if (command.isAlive()) command.destroyForcibly();
        }
    }
}
