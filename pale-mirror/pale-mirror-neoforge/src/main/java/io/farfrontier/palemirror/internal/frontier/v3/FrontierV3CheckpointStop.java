package io.farfrontier.palemirror.internal.frontier.v3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** An orderly process-stop receipt for the pack's whole-world/database capture.
 * It is removed before admission and is never a per-effect recovery journal.
 */
final class FrontierV3CheckpointStop {
    private FrontierV3CheckpointStop() { }
    private static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("frontier-v3/checkpoint-stop.json");
    }
    static void begin(MinecraftServer server) {
        try { Files.deleteIfExists(path(server)); }
        catch (IOException error) { throw new UncheckedIOException("cannot clear preceding checkpoint stop", error); }
    }
    static void completed(MinecraftServer server, String database, java.util.UUID namespace) {
        var target = path(server);
        try {
            Files.createDirectories(target.getParent());
            var image = new com.google.gson.Gson().toJson(Map.of("format", 1, "database", database,
                    "namespace", namespace.toString(), "worldDirectory", server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString()));
            var staged = Files.createTempFile(target.getParent(), ".checkpoint-stop-", ".json");
            Files.writeString(staged, image + "\n");
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) { throw new UncheckedIOException("cannot publish completed checkpoint stop", error); }
    }
}
