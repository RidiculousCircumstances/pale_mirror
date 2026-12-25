package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3DelayTraceTest {
    @Test void ownerServiceOutsideAnActionRetainsAttributionAndClosesOnFailure() throws Exception {
        var path = Files.createTempFile("pm-owner-service-", ".jfr");
        var owner = new CanonicalOwnerId(new WorldId("frontier:service"), CanonicalOwnerId.Kind.PRODUCTION_STATION,
                new SubjectId("station:bakery"));
        try (var recording = new Recording()) {
            recording.enable("pale_mirror.ExecutionStage"); recording.start();
            assertThrows(IllegalStateException.class, () -> {
                try (var ignored = FrontierV3DelayTrace.ownerService("current", owner, 81)) {
                    throw new IllegalStateException("handler failed");
                }
            });
            recording.stop(); recording.dump(path);
            var event = RecordingFile.readAllEvents(path).stream()
                    .filter(e -> "owner-service/current".equals(e.getString("kind"))).findFirst().orElseThrow();
            assertEquals("frontier:service", event.getString("world"));
            assertEquals("PRODUCTION_STATION/station:bakery", event.getString("subject"));
            assertEquals(81, event.getLong("tick"));
            assertTrue(event.getLong("endedNanos") >= event.getLong("startedNanos"));
            assertTrue(event.getLong("endedCpuNanos") >= event.getLong("startedCpuNanos"));
        } finally { Files.deleteIfExists(path); }
    }
    @Test void lateRecordingSeesAnExistingCalculationWithoutAnotherConsumerQuery() throws Exception {
        var path = Files.createTempFile("pm-existing-route-", ".jfr");
        var ground = new PedestrianRouteGeometry() {
            public Object version() { return this; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 32); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        try (var planner = new CooperativePedestrianPlanner(Runnable::run, FrontierV3ResidentNavigation.routeObserver("frontier:late-trace"));
             var recording = new Recording()) {
            planner.query(ground, SurfaceAnchor.at(1, 63, 1), SurfaceAnchor.at(5, 63, 1));
            recording.enable("pale_mirror.DeliveryDelayPoint"); recording.start();
            for (int n = 0; n < 12 && planner.completedCount() == 0; n++) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
            assertEquals(1, planner.completedCount());
            recording.stop(); recording.dump(path);
            var events = RecordingFile.readAllEvents(path);
            var observed = events.stream().filter(e -> "OBSERVED_PENDING".equals(e.getString("phase"))).findFirst().orElseThrow();
            assertTrue(events.stream().anyMatch(e -> "RESULT_PUBLISHED".equals(e.getString("phase")) && e.getLong("id") == observed.getLong("id")));
            assertTrue(events.stream().noneMatch(e -> "REQUESTED".equals(e.getString("phase"))), "observation is not a new consumer request");
        } finally { Files.deleteIfExists(path); }
    }

    @Test void activityCaptureDoesNotImplicitlyEnableHighVolumeProfiling() throws Exception {
        var path = Files.createTempFile("pm-activity-isolation-", ".jfr");
        var scope = new io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Scope(
                UUID.randomUUID(), new WorldId("frontier:activity"), new SubjectId("settlement:1"));
        try {
            try (var trace = io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.start(
                    scope, path, java.time.Duration.ofMinutes(1), 1024 * 1024, Map.of())) {
                assertFalse(new FrontierV3DelayTrace.Point().isEnabled());
                assertFalse(new FrontierV3DelayTrace.Stage().isEnabled());
                var task = FrontierV3DelayTrace.task("MUST_REMAIN_DISABLED", scope.world().value());
                for (int i = 0; i < 1000; i++) task.mark("READY");
                trace.dump(path.resolveSibling(path.getFileName() + ".live"));
            }
            var events = RecordingFile.readAllEvents(path);
            assertEquals(2, events.stream().filter(e -> e.getEventType().getName().equals("pale_mirror.ResidentActivity")).count());
            assertTrue(events.stream().noneMatch(e -> e.getEventType().getName().equals("pale_mirror.DelayPoint")
                    || e.getEventType().getName().equals("pale_mirror.ExecutionStage")));
        } finally {
            Files.deleteIfExists(path); Files.deleteIfExists(path.resolveSibling(path.getFileName() + ".live"));
        }
    }
    @Test void twoDeliveryWaitsShareCalculationAndItsWorkerSlicesInJfr() throws Exception {
        var path = Files.createTempFile("pm-delivery-route-", ".jfr");
        var world = new WorldId("frontier:delivery-trace");
        var requester = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId("station:bakery"));
        var ground = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
        };
        var start = SurfaceAnchor.at(1, 63, 1);
        var end = SurfaceAnchor.at(7, 63, 1);
        var queue = new ArrayDeque<Runnable>();
        var executor = FrontierV3DelayTrace.executor(queue::add, "NAVIGATION_SLICE", world.value());
        try (var recording = new Recording(); var planner = new CooperativePedestrianPlanner(executor, FrontierV3ResidentNavigation.routeObserver(world.value()))) {
            recording.enable("pale_mirror.DeliveryDelayPoint");
            recording.start();
            FrontierV3DelayTrace.task("UNRELATED_WORK", world.value()).mark("QUEUED");
            for (String name : List.of("fuel", "bread")) {
                try (var scope = FrontierV3DelayTrace.operation(requester, new SubjectId("delivery:" + name), 100, 9)) {
                    var wait = FrontierV3DelayTrace.task("ROUTE_WAIT", world.value());
                    wait.mark("DEPENDENCIES_DECLARED");
                    wait.run(() -> planner.query(ground, start, end));
                }
            }
            for (int turn = 0; turn < 12 && planner.completedCount() == 0; turn++) {
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
                while (!queue.isEmpty()) queue.remove().run();
            }
            assertEquals(1, planner.completedCount());
            recording.stop();
            recording.dump(path);
            var points = RecordingFile.readAllEvents(path);
            assertTrue(points.stream().noneMatch(e -> "UNRELATED_WORK".equals(e.getString("type"))));
            assertTrue(points.stream().allMatch(e -> e.getEventType().getName().equals("pale_mirror.DeliveryDelayPoint")));
            var route = points.stream().filter(e -> "REQUESTED".equals(e.getString("phase"))).findFirst().orElseThrow();
            var routeId = route.getLong("id");
            var links = points.stream().filter(e -> "DEPENDS_ON_ROUTE".equals(e.getString("phase"))).toList();
            assertEquals(Set.of("delivery:fuel", "delivery:bread"), links.stream()
                    .map(e -> e.getString("operation")).collect(java.util.stream.Collectors.toSet()));
            assertTrue(links.stream().allMatch(e -> e.getLong("dependency") == routeId));
            assertTrue(points.stream().anyMatch(e -> "NAVIGATION_SLICE".equals(e.getString("type")) && e.getLong("parent") == routeId));
            assertTrue(points.stream().anyMatch(e -> "RESULT_PUBLISHED".equals(e.getString("phase")) && e.getLong("id") == routeId));
        } finally { Files.deleteIfExists(path); }
    }
    @Test void notificationCoalescingAndNestedAdvanceRetainExplicitParentsAndRestoreOnFailure() throws Exception {
        var path = Files.createTempFile("pm-causal-trace-", ".jfr");
        var queue = new ArrayDeque<Runnable>(); var resumed = new java.util.concurrent.atomic.AtomicInteger();
        var world = new WorldId("frontier:causal-test");
        var budget = new WorkBudget(8, 8, 8, 8, 8);
        var action = new ScheduledAction(new ScheduleId("schedule:causal"), new SimInstant(1), 0, new SubjectId("subject:test"), "test", 1);
        try (var recording = new Recording()) {
            recording.enable("pale_mirror.DelayPoint"); recording.enable("pale_mirror.ClockTurn");
            recording.enable("pale_mirror.ClockAttempt"); recording.start();
            var ready = new FrontierV3ReadyTurn(world.value(), queue::add, () -> {
                var turn = FrontierV3DelayTrace.turn(world.value(), 1);
                var attempt = FrontierV3DelayTrace.attempt(world.value(), 1, 2, budget);
                try (var pass = FrontierV3DelayTrace.action(world, action, new Revision(1), new SimInstant(1))) { resumed.incrementAndGet(); }
                finally {
                    FrontierV3DelayTrace.close(attempt, 2, 0, null);
                    FrontierV3DelayTrace.close(turn, 2, 0, 1, "NO_DEBT", 0, null, budget, "");
                }
            });
            var origin = FrontierV3DelayTrace.task("EXACT", world.value());
            origin.mark("QUEUED"); origin.mark("RUNNING"); origin.mark("COMPUTED"); origin.mark("READY");
            origin.notifyReady(ready::signal); origin.notifyReady(ready::signal);
            assertEquals(1, queue.size()); assertEquals(0, resumed.get());
            queue.remove().run(); assertEquals(1, resumed.get());
            assertThrows(IllegalArgumentException.class, () -> origin.run(() -> { throw new IllegalArgumentException("nested failure"); }));
            FrontierV3DelayTrace.task("AFTER_FAILURE", world.value()).mark("QUEUED");
            recording.stop(); recording.dump(path);
            var events = RecordingFile.readAllEvents(path);
            var points = events.stream().filter(e -> e.getEventType().getName().equals("pale_mirror.DelayPoint")).toList();
            var notification = points.stream().filter(e -> "READY_TURN".equals(e.getString("type")) && "QUEUED".equals(e.getString("phase"))).findFirst().orElseThrow();
            assertEquals(origin.id, notification.getLong("parent"));
            assertTrue(points.stream().anyMatch(e -> "COALESCED".equals(e.getString("phase"))
                    && e.getLong("id") == notification.getLong("id") && e.getLong("causedBy") == origin.id));
            var turn = events.stream().filter(e -> e.getEventType().getName().equals("pale_mirror.ClockTurn")).findFirst().orElseThrow();
            assertEquals(notification.getLong("id"), turn.getLong("parent"));
            var attempt = events.stream().filter(e -> e.getEventType().getName().equals("pale_mirror.ClockAttempt")).findFirst().orElseThrow();
            assertEquals(turn.getLong("id"), attempt.getLong("parent"));
            var pass = points.stream().filter(e -> "ACTION".equals(e.getString("type")) && "BEGIN".equals(e.getString("phase"))).findFirst().orElseThrow();
            assertEquals(attempt.getLong("id"), pass.getLong("parent"));
            var after = points.stream().filter(e -> "AFTER_FAILURE".equals(e.getString("type"))).findFirst().orElseThrow();
            assertEquals(0, after.getLong("parent")); assertEquals(0, after.getLong("turn")); assertEquals(0, after.getLong("advance"));
        } finally { Files.deleteIfExists(path); }
    }
}
