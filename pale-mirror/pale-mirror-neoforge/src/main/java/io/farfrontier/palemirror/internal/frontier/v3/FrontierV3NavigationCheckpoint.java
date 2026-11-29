package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration;
import io.farfrontier.palemirror.frontier.v3.persistence.NavigationGeometryCodec;
import java.io.*;
import java.nio.file.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/** Derived geometry for the same stopped native world. A missing image only
 * makes navigation request the underlying facts from Minecraft again. */
final class FrontierV3NavigationCheckpoint {
    private static final int FORMAT = 0x504d4e31;
    private static final int MAX_IMAGE_BYTES = 128 * 1024 * 1024;

    private static Path path(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("frontier-v3/navigation-knowledge.bin.gz");
    }
    static NavigationGeometryState load(ServerLevel level, WorldRegistration registration, WorldBounds bounds) {
        try {
            var image = readImage(path(level), registration, level.getGameTime(), bounds);
            if (image.revision() > 0)
                PaleMirrorMod.LOGGER.info("PMV3_NAVIGATION_CHECKPOINT restored tick={} surveys={} overlays={}",
                        level.getGameTime(), image.surveys().size(), image.cells().size());
            return image;
        } catch (IOException | IllegalArgumentException invalid) {
            PaleMirrorMod.LOGGER.warn("PMV3_NAVIGATION_CHECKPOINT discarded: {}", invalid.toString());
            return NavigationGeometryState.empty();
        }
    }
    static void save(ServerLevel level, WorldRegistration registration, NavigationGeometryState image) {
        try {
            writeImage(path(level), registration, level.getGameTime(), image);
            PaleMirrorMod.LOGGER.info("PMV3_NAVIGATION_CHECKPOINT saved tick={} surveys={} overlays={}",
                    level.getGameTime(), image.surveys().size(), image.cells().size());
        } catch (IOException | IllegalArgumentException invalid) {
            PaleMirrorMod.LOGGER.warn("PMV3_NAVIGATION_CHECKPOINT save skipped: {}", invalid.toString());
        }
    }
    static NavigationGeometryState readImage(Path source, WorldRegistration registration, long tick, WorldBounds bounds) throws IOException {
        if (!Files.isRegularFile(source)) return NavigationGeometryState.empty();
        if (Files.size(source) > MAX_IMAGE_BYTES) throw new IllegalArgumentException("navigation checkpoint byte limit exceeded");
        try (var input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(source))))) {
            if (input.readInt() != FORMAT) throw new IllegalArgumentException("unsupported navigation checkpoint format");
            if (!input.readUTF().equals(registration.incarnation().toString())
                    || !input.readUTF().equals(registration.bootstrapSha256())
                    || input.readLong() != tick) return NavigationGeometryState.empty();
            // The binary codecs use the exact remaining byte count for their
            // allocation checks. A decompression stream reports only its buffer.
            byte[] payload = input.readNBytes(MAX_IMAGE_BYTES + 1);
            if (payload.length > MAX_IMAGE_BYTES) throw new IllegalArgumentException("navigation checkpoint expands past its byte limit");
            try (var verified = new DataInputStream(new ByteArrayInputStream(payload))) {
                var image = NavigationGeometryCodec.readCheckpoint(verified);
                if (verified.read() != -1) throw new IllegalArgumentException("trailing navigation checkpoint data");
                image.requireWithin(bounds);
                return image;
            }
        }
    }
    static void writeImage(Path target, WorldRegistration registration, long tick, NavigationGeometryState image) throws IOException {
        Files.createDirectories(target.getParent());
        Path staged = Files.createTempFile(target.getParent(), ".navigation-knowledge-", ".tmp");
        try {
            try (var output = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(staged))))) {
                output.writeInt(FORMAT);
                output.writeUTF(registration.incarnation().toString());
                output.writeUTF(registration.bootstrapSha256());
                output.writeLong(tick);
                NavigationGeometryCodec.writeCheckpoint(output, image);
            }
            if (Files.size(staged) > MAX_IMAGE_BYTES) throw new IllegalArgumentException("navigation checkpoint byte limit exceeded");
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }
    private FrontierV3NavigationCheckpoint() { }
}
