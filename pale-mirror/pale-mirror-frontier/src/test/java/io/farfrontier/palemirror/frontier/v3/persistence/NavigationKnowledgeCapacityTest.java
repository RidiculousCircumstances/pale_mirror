package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationKnowledgeCapacityTest {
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
