package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReadySignalQueueTest {
    @Test void routingRetainsOneTicketAndItsFirstSignalUntilServiceBegins() throws Exception {
        var clock = new AtomicLong(10);
        var queue = new FrontierV3ReadySignalQueue<String>(clock::get);
        assertTrue(queue.offer("home"));
        var routed = queue.route();
        assertEquals(1, queue.pending()); assertEquals(10, routed.enqueuedNanos());
        clock.set(20);
        try (var publisher = Executors.newSingleThreadExecutor()) {
            assertFalse(publisher.submit(() -> queue.offer("home")).get(2, TimeUnit.SECONDS));
            assertEquals(10, queue.oldest(20)); assertNull(queue.route());
            assertEquals("home", queue.begin(routed));
            assertTrue(publisher.submit(() -> queue.offer("home")).get(2, TimeUnit.SECONDS));
        }
        var next = queue.route(); assertEquals(20, next.enqueuedNanos());
        assertEquals("home", queue.begin(next)); assertEquals(0, queue.pending());
    }
    @Test void staleTicketCannotAcknowledgeANewWakeEvenAtTheSameClockValue() {
        var queue = new FrontierV3ReadySignalQueue<String>(() -> 0);
        queue.offer("home"); var prior = queue.route(); queue.begin(prior);
        queue.offer("home"); var current = queue.route();
        assertThrows(IllegalStateException.class, () -> queue.begin(prior));
        assertEquals(1, queue.pending()); assertEquals("home", queue.begin(current));
    }
}
