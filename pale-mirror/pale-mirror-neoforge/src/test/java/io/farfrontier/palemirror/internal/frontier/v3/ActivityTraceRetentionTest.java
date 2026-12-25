package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTraceReport;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ActivityTraceRetentionTest {
    @Test void repeatedLiveDumpsKeepActiveDestinationAndFinishComplete(@TempDir Path directory) throws Exception {
        var scope = new ActivityTrace.Scope(UUID.randomUUID(), new WorldId("world:retention"), new SubjectId("settlement:1"));
        var destination = directory.resolve("activity-" + UUID.randomUUID() + ".jfr");
        var dumps = new ArrayList<Path>();
        try (var session = ActivityTrace.start(scope, destination, Duration.ofMinutes(1), 64L * 1024 * 1024, Map.of())) {
            assertTrue(Files.isRegularFile(destination), "JFR creates its destination before finishing");
            Files.setLastModifiedTime(destination, FileTime.fromMillis(1));
            for (int i = 0; i < 10; i++) {
                ActivityTrace.record(scope, null, "capture", ActivityTrace.Kind.CAPTURE, "SNAPSHOT", "", "", -1, -1, "", Map.of());
                var dump = directory.resolve("activity-" + UUID.randomUUID() + ".jfr");
                dumps.add(dump);
                ActivityTraceReport.write(session.dump(dump));
                Files.setLastModifiedTime(dump, FileTime.fromMillis(100 + i));
                FrontierV3ActivityTrace.rotate(directory, Optional.of(destination));
                assertTrue(Files.exists(destination), "Live rotation must preserve JFR's destination");
                assertEquals(Math.min(i + 1, 8) + 1, countRecordings(directory));
            }
            // An event after eviction must still reach the final recording, alongside START and END.
            ActivityTrace.record(scope, null, "work", ActivityTrace.Kind.EVENT, "APPLIED", "", "after-rotation", 1, 1, "COLD", Map.of());
            session.finish();
        }
        var report = ActivityTraceReport.write(destination);
        FrontierV3ActivityTrace.rotate(directory, Optional.empty());
        assertTrue(report.get("completeCapture").getAsBoolean(), report.toString());
        assertTrue(report.get("containsStart").getAsBoolean());
        assertTrue(report.get("containsEnd").getAsBoolean());
        assertEquals(1, report.getAsJsonObject("confirmedEvents").get("work:APPLIED:").getAsInt());
        assertEquals(8, countRecordings(directory));
        assertTrue(Files.exists(destination));
        assertTrue(Files.exists(Path.of(destination + ".summary.json")));
        for (var evicted : dumps.subList(0, 3)) {
            assertFalse(Files.exists(evicted));
            for (var suffix : List.of(".summary.json", ".txt", ".events.jsonl"))
                assertFalse(Files.exists(Path.of(evicted + suffix)), "Evicted reports must not accumulate");
        }
    }

    @Test void choiceSidecarsFollowTheirOwnRecordingRetention(@TempDir Path directory) throws Exception {
        Path evictedChoice = null;
        for (int index = 0; index < 9; index++) {
            String id = UUID.randomUUID().toString();
            var recording = directory.resolve("activity-" + id + ".jfr");
            Files.writeString(recording, "retention fixture");
            Files.setLastModifiedTime(recording, FileTime.fromMillis(100 + index));
            var choice = Files.createDirectory(directory.resolve("choice-" + id));
            Files.writeString(choice.resolve("manifest.json"), "{}");
            Files.writeString(choice.resolve("input-1.json.partial"), "partial");
            if (index == 0) evictedChoice = choice;
        }
        var unrelated = Files.createDirectory(directory.resolve("unrelated"));
        Files.writeString(unrelated.resolve("keep"), "foreign evidence");
        FrontierV3ActivityTrace.rotate(directory, Optional.empty());
        assertFalse(Files.exists(evictedChoice));
        assertTrue(Files.exists(unrelated.resolve("keep")));
        assertEquals(8, countRecordings(directory));
    }

    private static long countRecordings(Path directory) throws java.io.IOException {
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.toString().endsWith(".jfr")).count();
        }
    }
}
