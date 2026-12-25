package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AcknowledgedPublicationQueueTest {
    @Test void catalogueLargerThanTheRecoveryStashArrivesOnceWithoutFurtherPeerChanges() {
        var queue = new AcknowledgedPublicationQueue<Integer, Integer>(Math::max);
        for (int i = 0; i < 257; i++) queue.offer(i, 1);
        var received = new HashMap<Integer, Integer>();
        while (true) {
            var batch = queue.begin(16); if (batch.isEmpty()) break;
            assertTrue(queue.begin(16).isEmpty(), "no second batch can overrun a recovering receiver");
            batch.orElseThrow().values().forEach((key, value) -> assertNull(received.put(key, value)));
            assertTrue(queue.complete(batch.orElseThrow().token(), true));
        }
        assertEquals(257, received.size());
        for (int i = 0; i < 257; i++) queue.offer(i, 1);
        assertTrue(queue.begin(16).isEmpty(), "duplicate controller replays must not flood the recipient");
    }
    @Test void timeoutRetainsBothTheInflightNotificationAndAnUpdateThatArrivedDuringIt() {
        var queue = new AcknowledgedPublicationQueue<String, Set<String>>((before, after) -> {
            var union = new HashSet<>(before); union.addAll(after); return Set.copyOf(union);
        });
        queue.offer("stock", Set.of("miner")); var first = queue.begin(1).orElseThrow();
        queue.offer("stock", Set.of("baker"));
        assertTrue(queue.complete(first.token(), false));
        var retry = queue.begin(1).orElseThrow();
        assertEquals(Set.of("miner", "baker"), retry.values().get("stock"));
        assertFalse(queue.complete(first.token(), true), "a late acknowledgement cannot settle the retry");
        assertTrue(queue.complete(retry.token(), true));
        assertTrue(queue.begin(1).isEmpty());
    }
    @Test void receiverRecoveryReplaysItsCatalogueEvenWhenItWasPreviouslyAcknowledged() {
        var queue = new AcknowledgedPublicationQueue<String, Integer>(Math::max);
        queue.offer("peer", 1); var beforeRestart = queue.begin(1).orElseThrow();
        assertTrue(queue.begin(1, true).isEmpty(), "recovery during a flight must retain its probe request");
        queue.complete(beforeRestart.token(), true);
        var probe = queue.begin(1).orElseThrow(); assertTrue(probe.values().isEmpty());
        queue.complete(probe.token(), true); queue.replay();
        assertEquals(Map.of("peer", 1), queue.begin(1).orElseThrow().values());
    }
    @Test void acknowledgementDoesNotEraseANewerValueWaitingBehindIt() {
        var queue = new AcknowledgedPublicationQueue<String, Integer>(Math::max);
        queue.offer("peer", 1); var first = queue.begin(1).orElseThrow();
        queue.offer("peer", 2); queue.complete(first.token(), true);
        assertEquals(2, queue.begin(1).orElseThrow().values().get("peer"));
    }
}
