package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyReleased;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativePhysicalPayloadCodecsTest {
    @Test void nativeBodyFactRemainsDecodableWhileAnAggregateEventCannotUseItsValidBytes() {
        var codecs = NativePhysicalPayloadCodecs.create();
        var fact = new ActorBodyReleased(new ActorBodyId(new SubjectId("resident:physical-codec"), 7));
        var bytes = codecs.encode(fact);
        assertEquals(fact, codecs.decode(fact.type(), bytes));
        assertArrayEquals(bytes, codecs.encode(codecs.decode(fact.type(), bytes)));
        assertThrows(IllegalArgumentException.class, () -> codecs.decode("frontier.company_registered", bytes));
        assertThrows(IllegalArgumentException.class, () -> codecs.decode("frontier.resident_meal_started", bytes));
        assertThrows(IllegalArgumentException.class, () -> codecs.decode(fact.type(), Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(IllegalArgumentException.class, () -> codecs.decode(fact.type(), Arrays.copyOf(bytes, bytes.length + 1)));
    }
}
