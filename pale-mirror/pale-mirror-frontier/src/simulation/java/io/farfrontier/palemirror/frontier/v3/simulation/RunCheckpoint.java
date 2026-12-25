package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.IOException;
import java.nio.file.*;

/** Genesis plus a verified deterministic prefix. No future decisions are read
 * from disk. Cost of reconstruction grows with the age of the settlement. */
record RunCheckpoint(int schema, String method, long tick, ScenarioRun.Scenario scenario, java.util.Map<String, String> miningOwners,
        String revision, String geometry, String policy, int openingVisits, String events, String decisions, String calendar,
        String flows, String receipts, long stockRevision, String stockDigest, long householdRevision, String householdDigest, String tools, java.util.List<WorkshopHousehold.Waiting> waitingForFood, TurnQueue.Frontier frontier) {
    static final String METHOD = "workshop-replay-tick-v8";

    private record Index(String directory, long tick, String sha256) { }

    static Path resolve(Path location) throws IOException {
        var marker = location.resolve("latest.json");
        if (!Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) return location;
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) || Files.size(marker) > 512)
            throw new IOException("invalid checkpoint index");
        var text = Files.readString(marker);
        var index = ScenarioRun.JSON.fromJson(text, Index.class);
        if (index == null || index.directory == null || !index.directory.matches("(day|tick)-[1-9][0-9]{0,8}")
                || !ScenarioRun.JSON.toJson(index).equals(text))
            throw new IllegalArgumentException("invalid checkpoint pointer");
        var directory = location.resolve(index.directory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("checkpoint directory missing");
        var state = read(directory);
        if (index.tick != state.tick || !state.digest().equals(index.sha256))
            throw new IllegalArgumentException("checkpoint pointer disagrees with committed state");
        return directory;
    }

    private String digest() {
        return ScenarioRun.sha(ScenarioRun.JSON.toJson(this).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static RunCheckpoint read(Path directory) throws IOException {
        var file = directory.resolve("checkpoint.json");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 65536)
            throw new IOException("expected a bounded workshop checkpoint");
        var raw = Files.readString(file);
        var state = ScenarioRun.JSON.fromJson(raw, RunCheckpoint.class);
        if (state == null || state.schema != 8 || state.miningOwners == null || !state.miningOwners.containsKey("extraction") || !java.util.Set.of(1, 8).contains(state.openingVisits) || !METHOD.equals(state.method)
                || state.tick < 1 || state.tick > 100_000_000L
                || !ScenarioRun.JSON.toJson(state).equals(raw))
            throw new IllegalArgumentException("incomplete or incompatible replay checkpoint");
        return state;
    }

    void publish(Path parent, long dayTicks, Path scenarioFile) throws IOException {
        var name = tick % dayTicks == 0 ? "day-" + tick / dayTicks : "tick-" + tick;
        var temporary = Files.createTempDirectory(parent, ".writing-");
        var input = temporary.resolve("scenario.json");
        var metadata = temporary.resolve("checkpoint.json");
        try {
            Files.copy(scenarioFile, input);
            Files.writeString(metadata, ScenarioRun.JSON.toJson(this), StandardOpenOption.CREATE_NEW);
            if (!ScenarioRun.Scenario.read(input).equals(scenario) || !read(temporary).equals(this))
                throw new IOException("checkpoint failed readback");
            Files.move(temporary, parent.resolve(name), StandardCopyOption.ATOMIC_MOVE);
            var marker = Files.createTempFile(parent, ".latest-", ".part");
            try {
                Files.writeString(marker, ScenarioRun.JSON.toJson(new Index(name, tick, digest())));
                Files.move(marker, parent.resolve("latest.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(marker);
            }
        } finally {
            Files.deleteIfExists(input);
            Files.deleteIfExists(metadata);
            Files.deleteIfExists(temporary);
        }
    }

    void verify(RunCheckpoint actual) {
        if (equals(actual)) return;
        var expected = ScenarioRun.JSON.toJsonTree(this).getAsJsonObject();
        var observed = ScenarioRun.JSON.toJsonTree(actual).getAsJsonObject();
        for (var field : expected.keySet())
            if (!expected.get(field).equals(observed.get(field)))
                throw new IllegalArgumentException("checkpoint prefix diverged before tick " + tick + " at " + field);
        throw new IllegalArgumentException("checkpoint prefix identity mismatch at " + tick);
    }
}
