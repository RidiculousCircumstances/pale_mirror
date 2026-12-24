package io.farfrontier.palemirror.frontier.v3.simulation;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Schema 5 is a paired server backup, not a worker-mailbox barrier. Verify the
 * offline copy before independently decoding owner facts. No process is launched. */
final class StoppedPackage {
    private StoppedPackage() { }

    private static Path child(Path root, String relative) {
        var part = Path.of(relative);
        if (part.isAbsolute() || !part.normalize().equals(part) || part.startsWith("..") || relative.isBlank())
            throw new IllegalArgumentException("invalid stopped-world member");
        var resolved = root.resolve(part);
        for (var node = resolved; !node.equals(root); node = node.getParent())
            if (Files.isSymbolicLink(node)) throw new IllegalArgumentException("link in stopped-world member");
        return resolved;
    }

    private static void check(Path file, long bytes, String sum) throws IOException {
        if (bytes < 1 || !Files.isRegularFile(file) || Files.size(file) != bytes)
            throw new IllegalArgumentException("missing package member or length mismatch " + file.getFileName());
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            try (var source = new DigestInputStream(Files.newInputStream(file), sha)) {
                source.transferTo(OutputStream.nullOutputStream());
            }
            if (!HexFormat.of().formatHex(sha.digest()).equals(sum))
                throw new IllegalArgumentException("snapshot content mismatch " + file.getFileName());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static JsonObject manifest(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) > 4_194_304L)
            throw new IllegalArgumentException("missing or oversized archive header");
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    static int validate(Map<String, String> options, PrintStream out) throws IOException {
        try {
            return checkPackage(options, out);
        } catch (NullPointerException | IllegalStateException | ClassCastException malformed) {
            throw new IllegalArgumentException("unexpected stopped-world metadata type or missing field", malformed);
        }
    }

    private static int checkPackage(Map<String, String> options, PrintStream out) throws IOException {
        if (!options.keySet().equals(Set.of("snapshot", "scenario")))
            throw new IllegalArgumentException("expected --snapshot STOPPED_COPY --scenario OBSERVATION");
        var root = Path.of(options.get("snapshot")).toRealPath();
        var input = Path.of(options.get("scenario")).toAbsolutePath();
        var spec = manifest(input);
        if (!spec.keySet().equals(Set.of("schema", "profile", "tick", "snapshotSha256", "journal", "journalSha256",
                "worldInstance", "artifactSha256", "world")) || spec.get("schema").getAsInt() != 1)
            throw new IllegalArgumentException("incomplete or unknown stopped scenario schema");
        if (!spec.get("profile").getAsString().equals("stopped-owner-review"))
            throw new UnsupportedOperationException("unsupported stopped-world boundary");
        var source = child(root, "manifest.json");
        if (Files.size(source) > 4_194_304L) throw new IllegalArgumentException("oversized stopped-world metadata");
        check(source, Files.size(source), spec.get("snapshotSha256").getAsString());
        var packageInfo = manifest(source);
        if (packageInfo.get("schema").getAsInt() != 5 || !packageInfo.get("durableSave").getAsBoolean()
                || !packageInfo.get("kind").getAsString().equals("frontier-v3-live-simulation-baseline"))
            throw new IllegalArgumentException("expected durable schema-5 save");
        var identity = packageInfo.getAsJsonObject("identity");
        if (!identity.getAsJsonObject("mods").get("pale_mirror-hosted.jar").equals(spec.get("artifactSha256"))
                || !identity.get("world").equals(spec.get("world")))
            throw new IllegalArgumentException("stopped world or mod build differs from the reference");
        var stop = packageInfo.getAsJsonObject("ownerStop");
        var dump = packageInfo.getAsJsonObject("postgres");
        var world = child(root, "world");
        var checkpoint = manifest(child(world, "frontier-v3/checkpoint-stop.json"));
        if (!stop.equals(checkpoint) || stop.get("format").getAsInt() != 1
                || !stop.get("namespace").equals(spec.get("worldInstance"))
                || !stop.get("database").equals(dump.getAsJsonObject("identity").get("database"))
                || !stop.get("worldDirectory").equals(packageInfo.getAsJsonObject("identity").get("world")))
            throw new IllegalArgumentException("world and stopped database identities differ");
        check(child(root, "postgres.dump"), dump.get("bytes").getAsLong(), dump.get("sha256").getAsString());
        var files = new HashSet<Path>();
        var tree = packageInfo.getAsJsonObject("worldTree");
        long total = 0;
        for (var partial : tree.getAsJsonArray("files")) {
            var record = partial.getAsJsonObject();
            var file = child(world, record.get("path").getAsString());
            if (!files.add(file)) throw new IllegalArgumentException("duplicate world member");
            long bytes = record.get("bytes").getAsLong();
            if (bytes == 0) {
                if (!Files.isRegularFile(file) || Files.size(file) != 0
                        || !ScenarioRun.sha(new byte[0]).equals(record.get("sha256").getAsString()))
                    throw new IllegalArgumentException("changed empty world region");
            } else check(file, bytes, record.get("sha256").getAsString());
            total = Math.addExact(total, bytes);
        }
        try (var contents = Files.walk(world)) {
            if (contents.anyMatch(p -> !Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS) && !files.contains(p))
                    || total != tree.get("bytes").getAsLong()) throw new IllegalArgumentException("world census differs from manifest");
        }
        var journal = child(input.getParent(), spec.get("journal").getAsString());
        var payload = new ByteArrayOutputStream();
        int status = OwnerArchive.inspect(Map.of("journal", journal.toString(), "sha256", spec.get("journalSha256").getAsString(),
                "genesis", child(world, "frontier-natural-genesis/manifest.bin").toString(),
                "navigation", child(world, "frontier-v3/navigation-knowledge.bin.gz").toString(),
                "tick", spec.get("tick").getAsString()), new PrintStream(payload, true, java.nio.charset.StandardCharsets.UTF_8));
        var evidence = JsonParser.parseString(payload.toString(java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        if (!evidence.get("incarnation").equals(spec.get("worldInstance")))
            throw new IllegalArgumentException("owner incarnation differs from package");
        evidence.addProperty("worldBytes", total);
        evidence.addProperty("worldFiles", files.size());
        evidence.add("snapshotSha256", spec.get("snapshotSha256"));
        evidence.add("artifactSha256", spec.get("artifactSha256"));
        out.println(ScenarioRun.JSON.toJson(evidence));
        return status;
    }
}
