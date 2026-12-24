package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3DueQueueTest {
    @Test void repeatedReadyNotificationsCannotStarveAnOlderResidentBehindFreshWork() {
        var queue = new FrontierV3DueQueue<SubjectId>(java.util.Comparator.naturalOrder()); var waiting = new SubjectId("resident:z"); var busy = new SubjectId("resident:a");
        queue.schedule(waiting, 0); queue.schedule(busy, 1);
        // A completed route announces readiness on successive native turns.
        for (long tick = 2; tick < 20; tick++) queue.schedule(waiting, tick);
        assertEquals(waiting, queue.poll(20).orElseThrow(), "fresh wake must not erase the resident's earlier ready age");
        assertEquals(busy, queue.poll(20).orElseThrow());
        assertTrue(queue.poll(20).isEmpty(), "duplicate notifications do not leave duplicate work");
    }
    @Test void earlyWakeAndUrgentSelectionPreserveOtherDeadlinesAndFutureReadiness() {
        var queue = new FrontierV3DueQueue<SubjectId>(java.util.Comparator.naturalOrder()); var ordinary = new SubjectId("resident:a"); var urgent = new SubjectId("resident:z");
        queue.schedule(ordinary, 100); queue.schedule(ordinary, 5); queue.schedule(urgent, 8);
        assertTrue(queue.poll(4, urgent::equals).isEmpty());
        assertEquals(ordinary, queue.poll(5, urgent::equals).orElseThrow(), "urgency cannot make a future operation ready");
        queue.schedule(ordinary, 6);
        assertEquals(urgent, queue.poll(8, urgent::equals).orElseThrow());
        assertEquals(6, queue.deadline(ordinary).orElseThrow(), "priority does not reset the other resident's age");
        assertEquals(ordinary, queue.poll(8).orElseThrow());
        queue.schedule(ordinary, 200);
        assertFalse(queue.ready(199)); assertEquals(ordinary, queue.poll(200).orElseThrow());
    }
    @Test void routedDeadlineRetainsEarliestGameDateAndDoesNotConsumeFutureKey() {
        var due = new FrontierV3DueQueue<String>(String::compareTo);
        due.schedule("first", 10); due.schedule("first", 20); due.schedule("second", 11);
        assertEquals(new FrontierV3DueQueue.ReadyDeadline<>("first", 10), due.pollDeadline(10).orElseThrow());
        assertTrue(due.pollDeadline(10).isEmpty());
        assertEquals(11, due.deadline("second").orElseThrow());
        assertEquals(new FrontierV3DueQueue.ReadyDeadline<>("second", 11), due.pollDeadline(40).orElseThrow());
        assertTrue(due.pollDeadline(40).isEmpty());
    }
}
