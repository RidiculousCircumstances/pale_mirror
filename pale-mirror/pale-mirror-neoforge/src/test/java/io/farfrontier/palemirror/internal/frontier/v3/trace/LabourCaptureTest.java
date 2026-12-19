package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.api.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LabourCaptureTest {
    @Test void lifetimeStopsWithoutOperatorPollingAndFirstReasonIsStable() {
        var time = new ActivityCaptureBudget(100, 20, 3, 10, 1024*1024);
        assertTrue(time.observe(200, 21, 1, 0).isEmpty());
        assertEquals("DURATION", time.observe(3_000_000_100L, 23, 4, 0).orElseThrow());
        time.stop("OPERATOR_STOP");
        assertEquals("DURATION", time.observe(3_000_000_101L, 1, 12, 0).orElseThrow());
        assertEquals("CLOCK_REWIND", new ActivityCaptureBudget(0, 20, 3, 10, 1024*1024).observe(1, 19, 0, 0).orElseThrow());
        assertEquals("EVENT_LIMIT", new ActivityCaptureBudget(0, 20, 3, 10, 1024*1024).observe(1, 20, 10, 0).orElseThrow());
        assertEquals("BYTE_LIMIT", new ActivityCaptureBudget(0, 20, 3, 10, 1024*1024).observe(1, 20, 0, 1024*1024).orElseThrow());
    }
    @Test void selectedHomesShareCaptureButRetainTheirOwnersAndForeignHomeIsExcluded(@TempDir Path dir) throws Exception {
        var home = new SubjectId("settlement:a"); var other = new SubjectId("settlement:b");
        var scope = new ActivityTrace.Scope(UUID.randomUUID(), new WorldId("world:fixture"), home);
        var second = new ActivityTrace.Scope(scope.incarnation(), scope.world(), other);
        var foreign = new ActivityTrace.Scope(scope.incarnation(), scope.world(), new SubjectId("settlement:foreign"));
        var file = dir.resolve("selected.jfr");
        try (var capture = ActivityTrace.start(scope, Set.of(home,other), file, Duration.ofMinutes(1), 1024*1024, 20, Map.of())) {
            for (var selected : List.of(scope, second, foreign)) ActivityTrace.record(selected, null, "test", ActivityTrace.Kind.EVENT,
                    "CONFIRMED", "", "one", 4, 1, "", Map.of());
        }
        var summary = LabourTraceExport.write(file);
        assertTrue(summary.get("completeCapture").getAsBoolean(), summary.toString());
        assertEquals(4, summary.get("events").getAsInt());
        var rows = Files.readAllLines(Path.of(file+".events.jsonl"));
        assertTrue(rows.stream().anyMatch(line -> line.contains("settlement:b")));
        assertFalse(rows.stream().anyMatch(line -> line.contains("settlement:foreign")));
        assertFalse(Files.exists(Path.of(file+".causal.json")), "bounded Labour export must not accumulate generic causal histories");
        assertTrue(ActivityTraceReport.write(file).get("completeCapture").getAsBoolean(), "existing report also accepts selected-home scope");
    }
    @Test void nativeEventCapPreservesSealAndExplicitIncompleteEvidence(@TempDir Path dir) throws Exception {
        var scope = new ActivityTrace.Scope(UUID.randomUUID(), new WorldId("world:fixture"), new SubjectId("settlement:a"));
        var file = dir.resolve("limited.jfr");
        try (var capture = ActivityTrace.start(scope, Set.of(scope.settlement()), file, Duration.ofMinutes(1), 1024*1024, 3, Map.of())) {
            for (int i = 0; i < 20; i++) ActivityTrace.record(scope, null, "test", ActivityTrace.Kind.EVENT, "CONFIRMED", "", ""+i, i, i, "", Map.of());
            assertTrue(capture.eventLimitReached());
            assertTrue(((Number)capture.status().get("droppedEvents")).longValue() > 0);
        }
        var summary = LabourTraceExport.write(file);
        assertTrue(summary.get("containsEnd").getAsBoolean());
        assertTrue(summary.get("limitReached").getAsBoolean());
        assertFalse(summary.get("completeCapture").getAsBoolean());
        assertEquals(4, summary.get("events").getAsInt(), "start +2ordinary +terminalseal");
    }
    @Test void rejectedSelectionDoesNotLeaveARecordingOrLock(@TempDir Path dir) throws Exception {
        var scope = new ActivityTrace.Scope(UUID.randomUUID(), new WorldId("world:fixture"), new SubjectId("settlement:a"));
        assertThrows(IllegalArgumentException.class, () -> ActivityTrace.start(scope, Set.of(), dir.resolve("bad.jfr"), Duration.ofMinutes(1), 1024*1024, 3, Map.of()));
        try (var capture = ActivityTrace.start(scope, dir.resolve("good.jfr"), Duration.ofMinutes(1), 1024*1024, Map.of())) {
            assertTrue(ActivityTrace.enabled(scope));
        }
        assertFalse(ActivityTrace.enabled(scope));
    }
}
