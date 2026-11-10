package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class FrontierV3ContainerServiceWindowTest {
    @Test
    void repeatedBlockedSourceDoesNotStarveAnotherStoreOrTheOrdinarySweep() {
        var window = new FrontierV3ContainerServiceWindow();
        var blocked = new SubjectId("container:blocked");
        var other = new SubjectId("container:other");
        window.request(blocked, 10);
        window.request(other, 10);
        assertEquals(blocked, window.next(10));
        window.request(blocked, 11);
        assertNull(window.next(11));
        assertEquals(other, window.next(12));
        assertNull(window.next(13));
        assertNull(window.next(60));
    }
}
