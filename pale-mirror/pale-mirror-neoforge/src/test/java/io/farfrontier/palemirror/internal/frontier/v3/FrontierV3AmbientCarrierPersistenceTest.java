package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3AmbientCarrierPersistenceTest {
    @TempDir Path directory;
    @org.junit.jupiter.api.BeforeAll static void installMinecraftVersion() {
        net.minecraft.SharedConstants.tryDetectVersion();
    }

    @Test void completeImageIncludesEveryChangedActor() throws Exception {
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        Path file = directory.resolve("carriers.dat");
        ledger.setDirty(); FrontierV3CheckpointData.writeImage(ledger, null, file);
        assertFalse(ledger.isDirty());
        var before = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        assertTrue(before.contains("DataVersion", Tag.TAG_INT));
        assertEquals(0, read(file).inactiveCount());
        var actor = new SubjectId("resident:1-1");
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, new java.util.UUID(0, 1),
                FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 1L);
        assertTrue(ledger.fence(declaration, 2L, 2L));
        FrontierV3CheckpointData.writeImage(ledger, null, file);
        assertFalse(ledger.isDirty());
        var restored = read(file);
        assertTrue(restored.matchesCarrier(declaration, 2L, 2L));
        try (var paths = Files.list(directory)) { assertEquals(1L, paths.count()); }
        assertNotEquals(before, NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()), "the full image includes the changed actor");
        byte[] saved = Files.readAllBytes(file);
        FrontierV3CheckpointData.writeImage(ledger, null, file);
        assertArrayEquals(saved, Files.readAllBytes(file));
    }

    @Test void failedPublicationDoesNotClearDirtyFlagOrOverwriteExistingDirectory() throws Exception {
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest(); ledger.setDirty();
        Path blocked = Files.createDirectory(directory.resolve("carriers.dat"));
        Path sentinel = Files.writeString(blocked.resolve("preserved"), "untouched");
        assertThrows(java.io.UncheckedIOException.class, () -> FrontierV3CheckpointData.writeImage(ledger, null, blocked));
        assertTrue(ledger.isDirty());
        assertEquals("untouched", Files.readString(sentinel));
        try (var paths = Files.list(directory)) { assertEquals(1L, paths.count()); }
    }

    @Test void savingAnotherActorsReleaseKeepsUnacknowledgedAdoptionOnDisk() throws Exception {
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        var old = new FrontierV3ActorCarrierComposition.Declaration(new SubjectId("resident:1-1"),
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                new java.util.UUID(0, 1), FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 1L);
        var live = old.liveBody(FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, 0L, 2L);
        assertTrue(ledger.fence(old, 2L, 2L)); assertTrue(ledger.adopt(FrontierV3ActorAdoptionFixture.binding(live)));
        var other = new FrontierV3ActorCarrierComposition.Declaration(new SubjectId("resident:1-2"), old.kind(), old.owner(),
                new java.util.UUID(0, 2), old.representation(), 0L, 4L);
        assertTrue(ledger.fence(other, 7L, 7L));
        Path file = directory.resolve("mixed.dat"); FrontierV3CheckpointData.writeImage(ledger, null, file);
        var restored = read(file);
        assertEquals(1, restored.inactiveCount());
        assertTrue(restored.matchesCarrier(other, 7L, 7L));
        var pending = restored.pendingAdoption(old.actorId()).orElseThrow();
        assertEquals(old, pending.predecessor().identity()); assertEquals(live, pending.admitted());
    }
    @Test void nativeReadFencingAndServerPublicationKeepEveryActorRow() throws Exception {
        Path file = directory.resolve("concurrent.dat");
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        var start = new java.util.concurrent.CountDownLatch(1);
        var workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var changes = workers.submit(() -> {
                start.await();
                for (int index = 1; index <= 256; index++) {
                    var declaration = new FrontierV3ActorCarrierComposition.Declaration(new SubjectId("resident:concurrent-" + index),
                            ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                            new java.util.UUID(0, index), FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 1L);
                    assertTrue(ledger.fence(declaration, 2L, 2L));
                }
                return null;
            });
            var publication = workers.submit(() -> {
                start.await();
                for (int index = 0; index < 32; index++)
                    ledger.publishStoredReturnFence(new net.minecraft.world.level.ChunkPos(0, 0), null);
                return null;
            });
            start.countDown();
            changes.get(10, java.util.concurrent.TimeUnit.SECONDS);
            publication.get(10, java.util.concurrent.TimeUnit.SECONDS);
            FrontierV3CheckpointData.writeImage(ledger, null, file);
            var restored = read(file);
            assertEquals(256, restored.inactiveCount(), "concurrent native callbacks must neither lose dirty rows nor corrupt iteration");
            for (int index = 1; index <= 256; index++) assertTrue(restored.hasCarrier(new SubjectId("resident:concurrent-" + index)));
        } finally { workers.shutdownNow(); }
    }

    private static FrontierV3AmbientCarrierLedger read(Path path) {
        try { return FrontierV3AmbientCarrierLedger.load(NbtIo.readCompressed(path, NbtAccounter.create(64L * 1024 * 1024)).getCompound("data"), null); }
        catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
