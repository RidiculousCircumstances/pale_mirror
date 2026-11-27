package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ActivityContinuationsTest {
    @Test void arrivalWaitsWithoutLosingItsWakeWhenAnotherCourierHoldsStock() {
        var waiting = execution("first", 1);
        var holder = execution("second", 1);
        var current = Map.of(waiting.actorId(), waiting, holder.actorId(), holder);
        var ready = new FrontierV3ActivityContinuations();

        assertTrue(ready.signal(waiting));
        assertFalse(ready.signal(waiting), "another position notification coalesces");
        assertTrue(ready.eligible(current::get, Optional.of(holder)).isEmpty());
        assertTrue(ready.signal(holder));
        assertEquals(Optional.of(holder), ready.next(ready.eligible(current::get, Optional.of(holder))));
        assertTrue(ready.eligible(current::get, Optional.of(holder)).isEmpty());

        assertEquals(Optional.of(waiting), ready.next(ready.eligible(current::get, Optional.empty())));
        assertFalse(ready.hasReady());
    }

    @Test void lateWakeFromPreviousExecutionCannotDisplaceTheNewJob() {
        var interrupted = execution("first", 1);
        var replacement = execution("first", 2);
        var ready = new FrontierV3ActivityContinuations();
        assertTrue(ready.signal(interrupted));
        assertTrue(ready.signal(replacement));
        assertFalse(ready.signal(interrupted));
        assertFalse(ready.consume(interrupted), "ordinary polling of the old job must leave the replacement wake");
        assertEquals(Optional.of(replacement), ready.next(ready.eligible(actor -> replacement, Optional.empty())));

        assertTrue(ready.signal(interrupted));
        assertTrue(ready.eligible(actor -> replacement, Optional.empty()).isEmpty());
        assertFalse(ready.hasReady());
    }

    private static ActorExecutionId execution(String resident, long generation) {
        return new ActorExecutionId(new SubjectId("resident:" + resident), ActorActivityKind.COURIER,
                new SubjectId("work:courier-" + resident + "-" + generation), generation);
    }
}
