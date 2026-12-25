package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3SeatAttemptTest {
    private static SeatUse reservation() {
        var actor = new SubjectId("resident:seat-attempt"); var origin = SurfaceAnchor.at(0, 70, 0);
        var place = new SeatPlace(new SeatPlace.Id(new SubjectId("building:seat-attempt"), "chair"), new SubjectId("settlement:seat-attempt"),
                BuildingSeat.Kind.HANDCRAFTED_CHAIR, "handcrafted:spruce_chair", new BlockPosition(0, 71, 1), Optional.empty(), origin, origin, FacilityFacing.NORTH);
        return SeatUse.reserve(new ActorExecutionId(actor, ActorActivityKind.LEISURE, new SubjectId("activity:seat-attempt"), 1), place, 1000);
    }
    private static SeatUse prepared(SeatUse before) {
        return before.prepared(new ActorActuationId(new ActorBodyId(before.execution().actorId(), 1), before.execution()), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
    }
    @Test void pendingPublicationAndRejectedOrForeignReceiptCannotGrantAnotherNativeInvocation() {
        var before = reservation(); var prepared = prepared(before);
        assertTrue(FrontierV3SeatAttempt.accepted(prepared, prepared, true, Optional.of(prepared)).isEmpty(),
                "a persisted pending intent is not a new preparation acknowledgement");
        assertTrue(FrontierV3SeatAttempt.accepted(before, prepared, false, Optional.of(prepared)).isEmpty());
        assertTrue(FrontierV3SeatAttempt.accepted(before, prepared, true, Optional.empty()).isEmpty());
        var otherBody = before.prepared(new ActorActuationId(new ActorBodyId(before.execution().actorId(), 2), before.execution()), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
        assertTrue(FrontierV3SeatAttempt.accepted(before, prepared, true, Optional.of(otherBody)).isEmpty());
    }
    @Test void eachNativeOutcomeConsumesItsLivePermissionBeforeAnotherInvocation() {
        for (var outcome : FrontierV3NativeEffect.Outcome.values()) {
            var before = reservation(); var prepared = prepared(before); var calls = new AtomicInteger();
            var attempt = FrontierV3SeatAttempt.accepted(before, prepared, true, Optional.of(prepared)).orElseThrow();
            assertTrue(attempt.awaitingPublication(before)); assertTrue(attempt.addresses(prepared));
            assertTrue(attempt.invoke(before, () -> { fail("foreign use cannot invoke the native callback"); return outcome; }).isEmpty());
            assertEquals(Optional.of(outcome), attempt.invoke(prepared, () -> { calls.incrementAndGet(); return outcome; }));
            assertTrue(attempt.invoke(prepared, () -> { calls.incrementAndGet(); return outcome; }).isEmpty());
            assertEquals(1, calls.get()); assertEquals(Optional.of(outcome), attempt.outcome());
        }
    }
    @Test void throwingNativeCallbackCannotRecreateItsAttemptPermission() {
        var before = reservation(); var prepared = prepared(before);
        var attempt = FrontierV3SeatAttempt.accepted(before, prepared, true, Optional.of(prepared)).orElseThrow();
        var failure = new IllegalStateException("partial native contact");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> attempt.invoke(prepared, () -> { throw failure; })));
        assertEquals(Optional.of(FrontierV3NativeEffect.Outcome.UNKNOWN), attempt.outcome());
        assertTrue(attempt.invoke(prepared, () -> { fail("unknown partial effect may not be repeated"); return FrontierV3NativeEffect.Outcome.APPLIED; }).isEmpty());
    }
}
