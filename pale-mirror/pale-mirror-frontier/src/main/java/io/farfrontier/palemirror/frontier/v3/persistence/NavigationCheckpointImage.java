package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration;
import java.io.*;
import java.nio.file.*;
import java.util.zip.GZIPInputStream;

/** Physical receipt shared by a native world and its stopped copy. */
public final class NavigationCheckpointImage {
    private NavigationCheckpointImage() { }

    private static final int FORMAT = 0x504d4e31;
    private static final int MAX_IMAGE_BYTES = 128 * 1024 * 1024;

    public static NavigationGeometryState readImage(Path source, WorldRegistration registration, long tick, WorldBounds bounds) throws IOException {
        if (!Files.isRegularFile(source)) return NavigationGeometryState.empty();
        if (Files.size(source) > MAX_IMAGE_BYTES) throw new IllegalArgumentException("navigation checkpoint byte limit exceeded");
        try (var input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(source))))) {
            if (input.readInt() != FORMAT) throw new IllegalArgumentException("unsupported navigation checkpoint format");
            if (!input.readUTF().equals(registration.incarnation().toString())
                    || !input.readUTF().equals(registration.bootstrapSha256())
                    || input.readLong() != tick) return NavigationGeometryState.empty();
            // Read the same compressed image the writer can publish. The codec
            // decodes bounded entries directly, without a second uncompressed copy.
            var image = NavigationGeometryCodec.readCheckpoint(input, bounds);
            if (input.read() != -1) throw new IllegalArgumentException("trailing navigation checkpoint data");
            image.requireWithin(bounds);
            return image;
        }
    }
}
