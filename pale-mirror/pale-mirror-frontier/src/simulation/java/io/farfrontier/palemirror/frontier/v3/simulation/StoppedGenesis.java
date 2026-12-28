package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Read the initial world image embedded in the version-3 physical receipt.
 * The following preimages belong to the server's one-time terrain installation. */
final class StoppedGenesis {
    private static final int MAX_BYTES = 192 * 1024 * 1024;

    private StoppedGenesis() { }

    static FrontierGenesisCodec.Image read(Path source) throws IOException {
        if (!Files.isRegularFile(source) || Files.size(source) < 40 || Files.size(source) > MAX_BYTES)
            throw new IOException("missing or oversized terrain manifest");
        var raw = Files.readAllBytes(source);
        var receipt = Files.readString(source.resolveSibling("applied.sha256"));
        if (!ScenarioRun.sha(raw).equals(receipt) || !ScenarioRun.sha(Arrays.copyOf(raw, raw.length - 32))
                .equals(HexFormat.of().formatHex(raw, raw.length - 32, raw.length)))
            throw new IllegalArgumentException("unverified terrain receipt");
        try (var input = new DataInputStream(new ByteArrayInputStream(raw, 0, raw.length - 32))) {
            int format = input.readInt();
            if (format != 3 && format != 4) throw new IllegalArgumentException("unsupported natural genesis manifest");
            int size = input.readInt();
            if (size < 1 || size > input.available()) throw new IOException("invalid genesis payload");
            var initial = FrontierGenesisCodec.decode(input.readNBytes(size));
            if (input.readInt() < 1) throw new IllegalArgumentException("missing preimages");
            return initial;
        }
    }
}
