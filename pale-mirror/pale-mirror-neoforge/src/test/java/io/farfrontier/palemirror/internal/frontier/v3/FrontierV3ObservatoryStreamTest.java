package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ObservatoryStreamTest {
    @TempDir Path directory;
    @Test void burstLargerThanOldQueueSurvivesUnavailableSnapshotsAndByteBoundedPublication() throws Exception {
        var sequence = new AtomicLong(); var world = UUID.randomUUID(); var session = UUID.randomUUID();
        var flow = new FrontierV3ObservatoryStream(directory, world, "Économie", session, sequence, 4096, 4096);
        var snapshot = new FrontierV3ObservatoryStream(directory, world, "Économie", session, sequence, 1, 4096,
                (target, bytes) -> { throw new IOException("snapshot worker unavailable"); });
        assertTrue(snapshot.offer(Map.of("id", "snapshot:unavailable", "kind", "snapshot")));
        assertThrows(IOException.class, () -> snapshot.drain(1));
        for (int i = 0; i < 700; i++) flow.event(Map.of("id", "flow:" + i, "kind", "flow", "quantity", 3, "item", "minecraft:wheat", "town", "settlement:1"));
        flow.drain(2);
        var ids = new HashSet<String>(); int quantity = 0, files = 0;
        try (var paths = Files.list(directory)) {
            for (var path : paths.filter(p -> p.toString().endsWith(".json")).toList()) {
                files++; assertTrue(Files.size(path) <= 4096);
                for (var record : JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray("records")) {
                    var row = record.getAsJsonObject(); assertEquals("flow", row.get("kind").getAsString());
                    assertTrue(ids.add(row.get("id").getAsString())); quantity += row.get("quantity").getAsInt();
                }
            }
        }
        assertTrue(files > 1); assertEquals(700, ids.size()); assertEquals(2100, quantity);
    }
    @Test void failedPublicationRetainsTheSameBatchAndNewEventsWithoutDuplicateEffects() throws Exception {
        var failures = new AtomicInteger(); var attempted = new ArrayList<Path>();
        var stream = new FrontierV3ObservatoryStream(directory, UUID.randomUUID(), "retry", UUID.randomUUID(), new AtomicLong(), 10, 4096,
                (target, bytes) -> {
                    attempted.add(target);
                    if (failures.getAndIncrement() == 0) throw new IOException("temporary disk failure");
                    FrontierV3ObservatoryStream.publish(target, bytes);
                });
        stream.event(Map.of("id", "committed:1", "kind", "flow", "quantity", 7));
        assertThrows(IOException.class, () -> stream.drain(10));
        stream.event(Map.of("id", "committed:2", "kind", "flow", "quantity", 11));
        stream.drain(11);
        assertEquals(attempted.get(0), attempted.get(1), "retry publishes the retained identity");
        var ids = new HashSet<String>(); int total = 0;
        try (var files = Files.list(directory)) {
            for (var path : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                for (var value : JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray("records")) {
                    var record = value.getAsJsonObject(); assertEquals("flow", record.get("kind").getAsString());
                    assertTrue(ids.add(record.get("id").getAsString())); total += record.get("quantity").getAsInt();
                }
            }
        }
        assertEquals(Set.of("committed:1", "committed:2"), ids); assertEquals(18, total);
    }
}
