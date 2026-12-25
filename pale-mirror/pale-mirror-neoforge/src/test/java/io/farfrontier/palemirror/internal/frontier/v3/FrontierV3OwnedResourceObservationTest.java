package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3OwnedResourceObservation.Problem.*;

class FrontierV3OwnedResourceObservationTest {
    private static final SubjectId OWNER = new SubjectId("settlement:test");
    private static final SubjectId A = new SubjectId("account:a"), B = new SubjectId("account:b"), C = new SubjectId("account:c");

    @Test void unchangedWaitIsDeduplicatedButColdToHotAndSlotFailuresRemainDistinct() {
        var waits = new FrontierV3OwnedResourceObservation.Waits(2);
        assertTrue(waits.problem(A, COLD_AUTHORITY).changed());
        assertFalse(waits.problem(A, COLD_AUTHORITY).changed());
        assertTrue(waits.problem(A, SLOT_UNSUPPORTED).changed());
        assertTrue(waits.diagnostic().toString().contains("BODY_UNAVAILABLE"));
        assertTrue(waits.diagnostic().toString().contains("SLOT_UNSUPPORTED"));
        assertTrue(waits.healthy(A));
        assertFalse(waits.healthy(A));
        assertEquals(1L, waits.diagnostic().get("recovered"));
        assertEquals(0, waits.diagnostic().get("active"));
        assertTrue(waits.problem(A, ACTOR_PRESENTATION_MISSING).changed());
    }

    @Test void removedAccountsAreRetiredWithoutClaimingRecoveryEvenWhenStockBecomesEmpty() {
        var waits = new FrontierV3OwnedResourceObservation.Waits(2);
        waits.problem(A, OBSERVATION_REFUSED); waits.problem(B, BODY_ENTITY_UNAVAILABLE);
        assertTrue(waits.retireOne(Set.of(A), OWNER).isEmpty());
        assertEquals(B, waits.retireOne(Set.of(A), OWNER).orElseThrow());
        assertFalse(waits.healthy(B));
        assertEquals(A, waits.retireOne(Set.of(), OWNER).orElseThrow());
        assertEquals(2L, waits.diagnostic().get("retired"));
        assertEquals(0L, waits.diagnostic().get("recovered"));
    }

    @Test void capacityEvictionHasUnknownOutcomeAndCannotBecomeARecovery() {
        var waits = new FrontierV3OwnedResourceObservation.Waits(2);
        waits.problem(A, SOURCE_NOT_READY); waits.problem(B, BODY_NOT_RUNNING);
        assertEquals(A, waits.problem(C, FOREIGN_STACK).evicted().orElseThrow());
        assertFalse(waits.healthy(A));
        assertEquals(2, waits.diagnostic().get("active"));
        assertEquals(1L, waits.diagnostic().get("evictedOutcomeUnknown"));
        assertEquals(0L, waits.diagnostic().get("recovered"));
        assertTrue(waits.problem(C, COLD_AUTHORITY).changed());
        assertEquals(1L, waits.diagnostic().get("evictedOutcomeUnknown"));
    }
}
