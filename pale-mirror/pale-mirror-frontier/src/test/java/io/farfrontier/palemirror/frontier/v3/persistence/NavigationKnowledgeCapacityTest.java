package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationKnowledgeCapacityTest {
    private static SurveyedTerrain column(int x) {
        int[] starts = new int[257]; short[] ends = new short[512], ids = new short[512], ground = new short[256];
        for (int i = 0; i < 256; i++) { starts[i] = i * 2; ends[i * 2] = 64; ends[i * 2 + 1] = 65; ids[i * 2 + 1] = 1; ground[i] = 63; }
        starts[256] = 512;
        return new SurveyedTerrain(63, 65, List.of(new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:stone", Map.of()))),
                        new NavigationCell(NavigationShape.EMPTY, true, Optional.of(new NavigationBlockState("minecraft:air", Map.of())))),
                Map.of(new Region(x, 0), new SurveyedTerrain.Tile(63, 65, starts, ends, ids, ground)));
    }

    @Test void independentSurveysCanCrossPayloadCapacityAndRecoverWithoutLosingWriteFences() throws IOException {
        int count = SurveyedTerrain.MAX_TILES + 1;
        var fence = NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING);
        var at = new BlockPosition(0, 64, 0);
        var geometry = new NavigationGeometryState(0, Map.of(at, fence));
        var tile = column(0);
        for (int x = 0; x < count; x++) geometry = geometry.surveyed(new SurveyedTerrain(tile.minY(), tile.maxY(), tile.palette(),
                Map.of(new Region(x, 0), tile.tiles().values().iterator().next())));
        var bounds = new WorldBounds(0, 0, count * 16, 16);
        geometry.requireWithin(bounds);
        var bytes = new ByteArrayOutputStream(); NavigationGeometryCodec.writeCheckpoint(new DataOutputStream(bytes), geometry);
        var restored = NavigationGeometryCodec.readCheckpoint(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), bounds);
        assertEquals(count, restored.surveys().size());
        assertEquals(tile.tiles().values().iterator().next(), restored.surveys().get(new Region(count - 1, 0)).tiles().get(new Region(count - 1, 0)));
        assertEquals(fence, restored.cells().get(at), "new native surveys must not erase the existing unavailable overlay");
        assertThrows(IllegalArgumentException.class, () -> restored.requireWithin(new WorldBounds(0, 0, (count - 1) * 16, 16)));
    }

    @Test void checkpointUsesFullyContainedWorldColumnsAndStillRejectsDuplicates() throws IOException {
        var bounds = new WorldBounds(-1, 0, 32, 16); // Only column0 is completely contained.
        for (int x : List.of(-1, 1)) {
            var bytes = new ByteArrayOutputStream(); NavigationGeometryCodec.writeCheckpoint(new DataOutputStream(bytes), NavigationGeometryState.empty().surveyed(column(x)));
            assertThrows(IllegalArgumentException.class, () -> NavigationGeometryCodec.readCheckpoint(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), bounds));
        }
        var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
        NavigationGeometryCodec.write(out, NavigationGeometryState.empty()); out.writeInt(2);
        SurveyedTerrainCodec.write(out, column(0)); SurveyedTerrainCodec.write(out, column(0));
        assertThrows(IllegalArgumentException.class, () -> NavigationGeometryCodec.readCheckpoint(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), new WorldBounds(0, 0, 32, 16)));
        var forged = new ByteArrayOutputStream(); var header = new DataOutputStream(forged);
        NavigationGeometryCodec.write(header, NavigationGeometryState.empty()); header.writeInt(2);
        assertThrows(IllegalArgumentException.class, () -> NavigationGeometryCodec.readCheckpoint(new DataInputStream(new ByteArrayInputStream(forged.toByteArray())), bounds),
                "count exceeding the physical columns is rejected before decoding absent tile bodies");
    }

    @Test void restoredEqualDescriptorsShareStorageWithoutMergingDifferentSafetyOrPassageFacts() throws IOException {
        var block = Optional.of(new NavigationBlockState("minecraft:oak_door", Map.of("open", "false")));
        var passage = Optional.of(NavigationShape.EMPTY);
        var variants = List.of(
                new NavigationCell(NavigationShape.FULL, true, block, passage, true),
                new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .5, 1))), true, block, passage, true),
                new NavigationCell(NavigationShape.FULL, false, block, passage, true),
                new NavigationCell(NavigationShape.FULL, true,
                        Optional.of(new NavigationBlockState("minecraft:oak_door", Map.of("open", "true"))), passage, true),
                new NavigationCell(NavigationShape.FULL, true, block, Optional.empty(), true),
                new NavigationCell(NavigationShape.FULL, true, block, passage, false));
        var cells = new HashMap<BlockPosition, NavigationObservation>();
        for (int i = 0; i < variants.size(); i++) {
            cells.put(new BlockPosition(i, 64, 0), NavigationObservation.known(variants.get(i)));
            cells.put(new BlockPosition(i, 64, 1), NavigationObservation.known(variants.get(i)));
        }
        var bytes = new ByteArrayOutputStream();
        NavigationGeometryCodec.writeCheckpoint(new DataOutputStream(bytes), new NavigationGeometryState(1, cells));
        var restored = NavigationGeometryCodec.readCheckpoint(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), new WorldBounds(0, 0, 16, 16));
        for (int i = 0; i < variants.size(); i++) {
            var first = restored.cells().get(new BlockPosition(i, 64, 0)).cell();
            var second = restored.cells().get(new BlockPosition(i, 64, 1)).cell();
            assertEquals(Optional.of(variants.get(i)), first);
            assertSame(first, second, "equal restored blocks must not retain duplicate descriptor graphs");
            if (i > 0) assertNotSame(restored.cells().get(new BlockPosition(0, 64, 0)).cell(), first);
        }
    }
    @Test void crossingFormerLifetimeLimitRetainsUnknownFencesThroughSnapshot() throws IOException {
        var unknown = NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING);
        var cells = new HashMap<BlockPosition, NavigationObservation>();
        for (int i = 0; i < 262_144; i++) cells.put(new BlockPosition(i % 512, 64, i / 512), unknown);
        var before = new NavigationGeometryState(0, cells);
        var extra = new BlockPosition(0, 64, 512);
        var after = before.observe(0, Map.of(extra, unknown));
        after.requireWithin(new WorldBounds(0, 0, 512, 513));
        var bytes = new ByteArrayOutputStream(); NavigationGeometryCodec.write(new DataOutputStream(bytes), after);
        var restored = NavigationGeometryCodec.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(after, restored);
        assertEquals(unknown, restored.cells().get(extra));
        assertEquals(unknown, restored.cells().get(new BlockPosition(0, 64, 0)), "old fences must not disappear to permit pristine baseline fallback");
        assertThrows(IllegalArgumentException.class, () -> restored.requireWithin(new WorldBounds(0, 0, 512, 512)));
        assertThrows(IllegalArgumentException.class, () -> after.observe(1, new HashMap<>(cells.entrySet().stream().limit(513)
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)))));
    }
    @Test void forgedCountCannotRequestMoreCellsThanTheSnapshotCanContain() throws IOException {
        var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
        out.writeLong(0); out.writeInt(Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> NavigationGeometryCodec.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
    }
}
