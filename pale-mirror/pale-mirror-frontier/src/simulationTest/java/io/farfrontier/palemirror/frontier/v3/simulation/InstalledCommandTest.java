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
