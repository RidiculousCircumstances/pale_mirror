package io.farfrontier.palemirror.frontier.v3.simulation;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

final class SettlementWaitsTest {
    @Test
    void aPublicationReviewsEveryWaitingWorkerOnceAndAnUnchangedJobKeepsItsAge() {
        var queue = new TurnQueue(0, 16);
        var waits = new SettlementWaits();
        var reviewed = new ArrayList<String>();
        queue.post(0, TurnQueue.Lane.REVIEW, "wait", () -> {
            waits.await("first", "harvest", 0, () -> {
                reviewed.add("first");
                waits.await("first", "harvest", 5, () -> { });
            });
            waits.await("second", "deposit", 0, () -> reviewed.add("second"));
        });
        queue.closeTurn(0, 16);
        for (long tick = 1; tick < 5; tick++) queue.closeTurn(tick, 16);
        assertTrue(reviewed.isEmpty());

        queue.post(5, TurnQueue.Lane.REVIEW, "publication", () -> waits.published(queue));
        queue.closeTurn(5, 16);

        assertEquals(java.util.List.of("first", "second"), reviewed);
        assertEquals(1, waits.size());
        waits.requireProgress(10, 10);
        assertThrows(IllegalStateException.class, () -> waits.requireProgress(11, 10));
    }
}
