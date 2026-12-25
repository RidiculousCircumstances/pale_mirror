package io.farfrontier.palemirror.internal.frontier.v3;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierV3RetiredSaveTest {
    @TempDir Path root;

    @ParameterizedTest
    @ValueSource(strings = {
            "data/pale_mirror.dat",
            "data/pale_mirror_frontier.dat",
            "data/pale_mirror_source_graybox_presentation.dat",
            "data/pale_mirror_visual_genesis.dat",
            "data/pale_mirror_frontier_graybox.dat",
            "dimensions/pale_mirror/frontier_graybox/data/pale_mirror.dat",
            "dimensions/pale_mirror/frontier_graybox/data/pale_mirror_frontier.dat",
            "dimensions/pale_mirror/frontier_graybox/data/pale_mirror_source_graybox_presentation.dat",
            "dimensions/pale_mirror/frontier_graybox/data/pale_mirror_visual_genesis.dat",
            "dimensions/pale_mirror/frontier_graybox/data/pale_mirror_frontier_graybox.dat"
    })
    void retiredStateIsRejectedWithoutReadingOrReplacingIt(String relative) throws Exception {
        Path marker = root.resolve(relative);
        Files.createDirectories(marker.getParent());
        byte[] original = {3, 1, 4};
        Files.write(marker, original);
        var refusal = assertThrows(IllegalStateException.class, () -> FrontierV3ServerLifecycle.assertSupportedSave(root));
        assertTrue(refusal.getMessage().contains(marker.toString()));
        assertArrayEquals(original, Files.readAllBytes(marker));
    }

    @Test
    void currentDimensionAndV3OwnerDataDoNotIdentifyAHistoricalSimulator() throws Exception {
        Path marker = root.resolve("dimensions/pale_mirror/frontier_graybox/frontier-v3/namespace.json");
        Files.createDirectories(marker.getParent());
        Files.writeString(marker, "current V3 owner data");
        assertDoesNotThrow(() -> FrontierV3ServerLifecycle.assertSupportedSave(root));
    }
}
