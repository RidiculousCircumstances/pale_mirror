package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.io.IOException;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Set;

/** Immutable observations in one registered world's joint save. Only the land actor writes this archive. */
public final class LandSurveyArchive {
    private final Path directory;
    private final Set<String> stored = new HashSet<>();

    public LandSurveyArchive(Path directory) {
        this.directory = directory;
    }

    void store(SurveyedTerrain terrain) throws IOException {
        String hash = terrain.sha256();
        if (stored.contains(hash)) return;
        Path file = directory.resolve(hash);
        if (Files.exists(file)) {
            load(hash);
            return;
        }
        byte[] bytes = SurveyedTerrainCodec.encode(terrain);
        if (bytes.length > LandUseOwnerCodec.MAX_TERRAIN_TILE_BYTES) throw new IOException("economic survey exceeds tile bound");
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, ".survey-", ".tmp");
        try {
            Files.write(temporary, bytes, StandardOpenOption.WRITE, StandardOpenOption.SYNC);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
            stored.add(hash);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    SurveyedTerrain load(String hash) throws IOException {
        Path file = directory.resolve(hash);
        if (Files.size(file) > LandUseOwnerCodec.MAX_TERRAIN_TILE_BYTES) throw new IOException("oversized archived survey");
        var terrain = SurveyedTerrainCodec.decode(Files.readAllBytes(file));
        if (terrain.tiles().size() != 1 || !terrain.sha256().equals(hash)) throw new IOException("archived survey identity mismatch");
        stored.add(hash);
        return terrain;
    }
}
