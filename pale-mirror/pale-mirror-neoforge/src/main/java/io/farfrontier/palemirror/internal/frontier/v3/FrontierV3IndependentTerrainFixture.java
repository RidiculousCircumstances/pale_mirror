package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Explicit, terrain-only diagnostic input for the independent scaling fixtures. */
final class FrontierV3IndependentTerrainFixture {
    private static final String EXPORT = "pale_mirror.independentTerrainExport";
    private static final String IMPORT = "pale_mirror.independentTerrainImport";
    private static final String SOURCE = "frontier-v3-independent-scaling-r1-10";
    private static final String RECEIPT = "independent-terrain-source.txt";
    private static final String FORMAT = "pm-independent-terrain-v1";

    private FrontierV3IndependentTerrainFixture() { }

    static boolean importRequested(FrontierRuleset rules) {
        if (!Boolean.getBoolean(IMPORT)) return false;
        if (!rules.id().matches("frontier-v3-independent-scaling-r1-(?:isolated-)?(1|3|5|10|control-([2-9]|10))"))
            throw new IllegalStateException("terrain fixture import requires an independent scaling profile");
        return true;
    }

    static void verifyImport(ServerLevel level, FrontierRuleset rules, Path root, Path dimension) throws IOException {
        if (Files.exists(root.resolve("manifest.bin")) || Files.exists(root.resolve("applied.sha256"))
                || Files.exists(root.getParent().resolve("frontier-v3").resolve(FrontierV3PhysicalWorld.WORLD_ID.value().replace(':', '_'))))
            throw new IllegalStateException("terrain fixture import requires a fresh world without canonical state");
        verifyReceipt(dimension, root.resolve(RECEIPT), level.getSeed());
        PaleMirrorMod.LOGGER.info("PMV3_INDEPENDENT_TERRAIN verified import for {}", rules.id());
    }

    static void export(ServerLevel level, FrontierRuleset rules, String provenance) {
        if (!Boolean.getBoolean(EXPORT)) return;
        if (!rules.id().equals(SOURCE) || Boolean.getBoolean(IMPORT))
            throw new IllegalStateException("terrain fixture export requires the fresh ten-home source profile");
        FrontierV3GenesisChunkWindow.onServer(level, () -> {
            if (!level.getServer().getPlayerList().getPlayers().isEmpty()
                    || !level.getServer().saveAllChunks(false, true, true))
                throw new IllegalStateException("terrain fixture requires a flushed pre-fabric native world");
            Path world = level.getServer().getWorldPath(LevelResource.ROOT);
            Path dimension = DimensionType.getStorageFolder(level.dimension(), world);
            Path archive = archivePath(world);
            try {
                Files.createDirectory(archive);
                Path copy = archive.resolve("dimension");
                Files.createDirectory(copy);
                for (Path file : files(dimension)) {
                    Path target = copy.resolve(dimension.relativize(file));
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target);
                }
                String digest = treeDigest(copy);
                if (!digest.equals(treeDigest(dimension)))
                    throw new IllegalStateException("native terrain changed while exporting the fixture");
                Files.writeString(archive.resolve(RECEIPT), receipt(level.getSeed(), provenance, digest), StandardOpenOption.CREATE_NEW);
                PaleMirrorMod.LOGGER.info("PMV3_INDEPENDENT_TERRAIN exported {}", digest);
            } catch (IOException failure) {
                throw new UncheckedIOException("cannot export independent terrain fixture", failure);
            }
            return null;
        });
    }

    static Path archivePath(Path world) {
        var normalized = world.toAbsolutePath().normalize();
        return normalized.resolveSibling(normalized.getFileName() + "-independent-terrain");
    }

    static String receipt(long seed, String provenance, String digest) {
        return String.join("\n", FORMAT, Long.toString(seed), SOURCE, provenance, digest) + "\n";
    }

    static void verifyReceipt(Path dimension, Path receipt, long seed) throws IOException {
        if (!Files.isRegularFile(receipt) || Files.size(receipt) > 1024)
            throw new IllegalStateException("independent terrain receipt is missing or exceeds its bound");
        var lines = Files.readAllLines(receipt, StandardCharsets.UTF_8);
        if (lines.size() != 5 || !lines.get(0).equals(FORMAT) || !lines.get(1).equals(Long.toString(seed))
                || !lines.get(2).equals(SOURCE) || !lines.get(3).matches("[0-9a-f]{64}")
                || !lines.get(4).equals(treeDigest(dimension)))
            throw new IllegalStateException("independent terrain receipt does not match the native input");
    }

    private static List<Path> files(Path dimension) throws IOException {
        var result = new ArrayList<Path>();
        for (String kind : List.of("region", "entities", "poi")) {
            Path directory = dimension.resolve(kind);
            if (!Files.exists(directory)) continue;
            try (var walk = Files.walk(directory)) {
                result.addAll(walk.filter(Files::isRegularFile).sorted().toList());
            }
        }
        if (result.isEmpty() || result.size() > 1024)
            throw new IllegalStateException("independent terrain requires a bounded nonempty native archive");
        return result;
    }

    static String treeDigest(Path dimension) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var rows = new StringBuilder();
            long bytes = 0;
            for (Path file : files(dimension)) {
                if ((bytes += Files.size(file)) > 2L * 1024 * 1024 * 1024)
                    throw new IllegalStateException("independent terrain archive exceeds the diagnostic bound");
                try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
                    input.transferTo(OutputStream.nullOutputStream());
                }
                rows.append(dimension.relativize(file)).append('\t').append(HexFormat.of().formatHex(digest.digest())).append('\n');
            }
            return HexFormat.of().formatHex(digest.digest(rows.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
