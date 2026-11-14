package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.nbt.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.Optional;

/** One stopped continuation image, restored only as part of the matching world/database point. */
final class FrontierV3OperationCheckpoint {
    private FrontierV3OperationCheckpoint() { }
    private static Path file(Path journal) { return journal.resolveSibling(journal.getFileName() + ".continuations"); }
    static Optional<CompoundTag> read(Path journal) throws IOException {
        var target = file(journal);
        return Files.exists(target) ? Optional.of(NbtIo.readCompressed(target,NbtAccounter.create(64L * 1024 * 1024))) : Optional.empty();
    }
    static void write(Path journal, CompoundTag image) {
        var target = file(journal); var staged = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.createDirectories(target.getParent());
            NbtIo.writeCompressed(image,staged);
            try (var channel = FileChannel.open(staged,StandardOpenOption.WRITE)) { channel.force(true); }
            Files.move(staged,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            try (var channel = FileChannel.open(target.getParent(),StandardOpenOption.READ)) { channel.force(true); }
        } catch (IOException failure) { throw new UncheckedIOException("unable to save stopped operation continuations",failure); }
    }
}
