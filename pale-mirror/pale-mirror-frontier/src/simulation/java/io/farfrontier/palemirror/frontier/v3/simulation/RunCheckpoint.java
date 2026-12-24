package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.IOException;
import java.nio.file.*;

/** Genesis plus a verified deterministic prefix. No future decisions are read
 * from disk. Cost of reconstruction grows with the age of the settlement. */
record RunCheckpoint(int schema, String method, long tick, ScenarioRun.Scenario scenario,
        String revision, String geometry, String policy, int openingVisits, String events, String decisions, String calendar,
        String flows, String receipts, long stockRevision, String stockDigest, long householdRevision, String householdDigest, String tools, java.util.List<WorkshopHousehold.Waiting> waitingForFood, TurnQueue.Frontier frontier) {
    static final String METHOD = "workshop-replay-tick-v7";

    static RunCheckpoint read(Path directory) throws IOException {
        var file = directory.resolve("checkpoint.json");
        if (!Files.isRegularFile(file) || Files.size(file) > 65536)
            throw new IOException("expected a bounded workshop checkpoint");
        var raw = Files.readString(file);
        var state = ScenarioRun.JSON.fromJson(raw, RunCheckpoint.class);
        if (state == null || state.schema != 7 || !java.util.Set.of(1, 8).contains(state.openingVisits) || !METHOD.equals(state.method)
                || state.tick < 1 || state.tick > 100_000_000L
                || !ScenarioRun.JSON.toJson(state).equals(raw))
            throw new IllegalArgumentException("incomplete or incompatible replay checkpoint");
        return state;
    }

    void publish(Path target, long dayTicks, Path scenarioFile) throws IOException {
        var name = tick % dayTicks == 0 ? "day-" + tick / dayTicks : "tick-" + tick;
        var parent = Files.createDirectory(target.resolve("checkpoints"));
        var temporary = Files.createTempDirectory(parent, ".writing-");
        var input = temporary.resolve("scenario.json");
        var metadata = temporary.resolve("checkpoint.json");
        try {
            Files.copy(scenarioFile, input);
            Files.writeString(metadata, ScenarioRun.JSON.toJson(this), StandardOpenOption.CREATE_NEW);
            if (!ScenarioRun.Scenario.read(input).equals(scenario) || !read(temporary).equals(this))
                throw new IOException("checkpoint failed readback");
            Files.move(temporary, parent.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(input);
            Files.deleteIfExists(metadata);
            Files.deleteIfExists(temporary);
        }
    }

    void verify(RunCheckpoint actual) {
        if (!equals(actual)) throw new IllegalArgumentException("checkpoint prefix diverged before tick " + tick);
    }
}
