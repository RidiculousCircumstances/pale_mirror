package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StoredSourcePresentationTest {
    @Test void acceptedPostimageSurvivesDiscardBeforeFullAndCannotEscapeBeforeStorageAcceptsIt() {
        var predecessor = image("wheat_age_0");
        var postimage = image("wheat_age_1");
        var disk = new AtomicReference<>(predecessor.copy());
        var submitted = new AtomicReference<CompoundTag>();
        var stored = new CompletableFuture<Void>();
        var exposed = FrontierV3StoredSourcePresentation.persistBeforeExposure(Optional.of(predecessor), postimage,
                raw -> { submitted.set(raw.copy()); return stored.thenRun(() -> disk.set(raw.copy())); });
        assertFalse(exposed.isDone(), "a loader must not receive the acknowledged postimage while native storage still has its predecessor");
        assertEquals(predecessor, disk.get());
        assertEquals(postimage, submitted.get());
        stored.complete(null);
        assertEquals(Optional.of(postimage), exposed.join());
        // C2ME may now discard this transient LevelChunk without native save.
        // A second construction must read the postimage already adopted by its owner.
        assertEquals(postimage, disk.get());
        assertEquals("wheat_age_1", disk.get().getString("cell"));
        assertEquals("wheat_age_0", predecessor.getString("cell"), "the input storage snapshot remains immutable");
    }
    @Test void rejectedNativeWriteFailsTheLoadInsteadOfExposingAnUnsavedSource() {
        var failure = new IllegalStateException("native storage unavailable");
        var exposed = FrontierV3StoredSourcePresentation.persistBeforeExposure(Optional.of(image("tree_log")), image("air"),
                raw -> CompletableFuture.failedFuture(failure));
        var thrown = assertThrows(java.util.concurrent.CompletionException.class, exposed::join);
        assertSame(failure, thrown.getCause());
    }
    @Test void unchangedAndAbsentImagesNeedNoWrite() {
        var before = image("farmland");
        assertEquals(Optional.of(before), FrontierV3StoredSourcePresentation.persistBeforeExposure(Optional.of(before), before.copy(),
                raw -> { fail("an unchanged read must not become a storage write"); return null; }).join());
        assertEquals(Optional.empty(), FrontierV3StoredSourcePresentation.persistBeforeExposure(Optional.empty(), null,
                raw -> { fail("an absent chunk must not be created by source presentation"); return null; }).join());
    }
    private static CompoundTag image(String cell) {
        var raw = new CompoundTag(); raw.putInt("xPos", -130); raw.putInt("zPos", 174); raw.putString("cell", cell); return raw;
    }
}
