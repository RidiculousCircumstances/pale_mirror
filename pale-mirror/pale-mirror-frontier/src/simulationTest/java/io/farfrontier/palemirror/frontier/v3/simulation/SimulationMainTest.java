package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SimulationMainTest {
    private static final String CLOCK = """
            {"schema": 1, "profile": "nutrition-clock", "rules": "frontier-v3-production-r15", "seed": 140, "startTick": 0, "resident": 0}
            """;

    @Test void onlyCoreAndPortableReplayAreOnTheHostClasspath() {
        for (var missing : List.of("net.minecraft.server.MinecraftServer", "net.neoforged.fml.ModList",
                "org.apache.pekko.actor.ActorSystem", "org.postgresql.Driver", "org.junit.vintage.engine.VintageTestEngine"))
            assertThrows(ClassNotFoundException.class, () -> Class.forName(missing));
    }

    @Test void runOutsideTheGameAndReopenNeitherTheSameOutputNorAGameWorld(@TempDir Path root) throws Exception {
        Path input = Files.writeString(root.resolve("facts.json"), CLOCK);
        assertEquals(0, run("validate", "--scenario", input.toString()));
        for (String dir : List.of("one", "two")) {
            String output = root.resolve(dir).toString();
            var args = new String[]{"run", "--out", output, "--mode", "tick", "--scenario", input.toString(), "--ticks", "96000"};
            assertEquals(0, run(args));
            assertEquals(2, run(args));
        }
        assertEquals(-1, Files.mismatch(root.resolve("one/events.jsonl"), root.resolve("two/events.jsonl")));
        assertFalse(Files.readAllLines(root.resolve("one/events.jsonl")).isEmpty());
        Path world = Files.createDirectory(root.resolve("world"));
        Files.writeString(world.resolve("level.dat"), "do not write");
        assertEquals(2, run("run", "--out", world.resolve("run").toString(), "--scenario", input.toString(), "--ticks", "5"));
        assertFalse(Files.exists(world.resolve("run")));
    }

    @Test void unknownFieldsAndMissingTerrainCannotCreateAWorld(@TempDir Path root) throws Exception {
        Path input = root.resolve("bad.json");
        Files.writeString(input, CLOCK.replace("{", "{\"seed\":22,"));
        assertEquals(2, run("validate", "--scenario", input.toString()));
        Files.writeString(input, CLOCK.replace("frontier-v3-production-r15", "frontier-v3-natural-twelve-r43"));
        assertEquals(3, run("validate", "--scenario", input.toString()));
        assertEquals(2, run("validate", "--scenario", input.toString(), "--scenario", input.toString()));
    }

    @Test void aJournalAloneCannotSupplyOwnersOrAWorld(@TempDir Path root) throws Exception {
        var journal = Files.writeString(root.resolve("owner.sql"), "COPY public.snapshot (unknown) FROM stdin;");
        var hash = ScenarioRun.sha(Files.readAllBytes(journal));
        assertEquals(2, run("inspect", "--journal", journal.toString(), "--sha256", hash));
        assertEquals(2, run("inspect", "--journal", journal.toString(), "--sha256", hash, "--tick", "20"));
        assertEquals(3, run("validate", "--snapshot", root.toString()));
    }

    @Test void anOwnerJournalCannotMaskALostGeometryOrStopReceipt(@TempDir Path dir) throws Exception {
        var home = Files.createDirectory(dir.resolve("frozen"));
        var file = Files.writeString(home.resolve("manifest.json"), """
                {"schema":5,"kind":"frontier-v3-live-simulation-baseline","durableSave":true,
                "identity":{"world":"cold","mods":{"pale_mirror-hosted.jar":"offline"}}}
                """);
        var scenario = Files.writeString(dir.resolve("report.json"), """
                {"profile":"stopped-owner-review","schema":1,"snapshotSha256":"%s","world":"cold",
                 "worldInstance":"unverified","tick":20,"journal":"export.sql","journalSha256":"unverified","artifactSha256":"offline"}
                """.formatted(ScenarioRun.sha(Files.readAllBytes(file))));
        assertEquals(2, run("validate", "--scenario", scenario.toString(), "--snapshot", home.toString()));
        var output = dir.resolve("forbidden");
        assertEquals(3, run("run", "--scenario", scenario.toString(), "--snapshot", home.toString(),
                "--ticks", "100", "--out", output.toString()));
        assertFalse(Files.exists(output));
    }

    private static int run(String... args) {
        return SimulationMain.execute(args, System.out, System.err);
    }
}
