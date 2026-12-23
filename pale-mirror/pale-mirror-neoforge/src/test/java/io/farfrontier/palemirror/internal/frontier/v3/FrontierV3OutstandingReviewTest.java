package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ReplanEvidence.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OutstandingReviewTest {
    @Test void failedAdmissionNeverDropsPendingAlternativesOrMovesTheReviewBoundary() {
        var request = FrontierV3OutstandingReview.Request.open(FullReviewOrigin.LOCAL_PREFIX_ACCEPTED, 3, "prefix", 900, 980,
                Map.of("bread", 10L), List.of("FOREIGN_DELIVERY"), Set.of("stock-effect"));
        var failed = request.signal(3, Set.of(Cause.OPTIONAL_REFINEMENT, Cause.BASIS_CHANGED, Cause.FORECAST_DUE), 950, Optional.empty());
        assertEquals(900, failed.firstTick()); assertEquals(950, failed.checkByTick());
        assertEquals(Set.of(Cause.OPTIONAL_REFINEMENT, Cause.BASIS_CHANGED), failed.causes());
        var admitted = failed.signal(3, Set.of(Cause.OPTIONAL_REFINEMENT), 1000, Optional.of("full"));
        assertEquals(950, admitted.checkByTick()); assertEquals("full", admitted.attemptedResult());
        assertEquals(admitted, admitted.receipt("another", true, true, false, List.of(), true));
        assertEquals("OWNER_REFUSAL_RETAINED", admitted.receipt("full", false, true, false, List.of(), true).status());
        var accepted = admitted.receipt("full", true, true, false, List.of(), true);
        assertEquals("FULL_RESULT_ACCEPTED_OTHER_DEPENDENCIES_UNRESOLVED", accepted.status());
        assertEquals(Set.of("FOREIGN_DELIVERY"), accepted.unanswered());
    }
    @Test void changedGenerationKeepsEarliestBoundaryButRejectsOldAttemptIdentity() {
        var initial = FrontierV3OutstandingReview.Request.open(FullReviewOrigin.LOCAL_PREFIX_ACCEPTED, 3, "first", 900, 980,
                Map.of("bread", 10L), List.of("OLD"), Set.of("delivery"));
        var admitted = initial.signal(3, Set.of(), 980, Optional.of("stale"));
        var next = FrontierV3OutstandingReview.Request.open(FullReviewOrigin.LOCAL_PREFIX_ACCEPTED, 4, "second", 920, 990,
                Map.of("bread", 9L), List.of("NEW"), Set.of("fuel"));
        var merged = admitted.reopen(next);
        assertEquals(4, merged.generation()); assertEquals(900, merged.firstTick()); assertEquals(980, merged.checkByTick());
        assertEquals(Set.of("NEW"), merged.unanswered());
        assertEquals(Set.of("fuel"), merged.expected());
        assertTrue(merged.incompleteDetail(), "older unresolved generation requires recapture rather than an obligation union");
        assertEquals(merged, merged.receipt("stale", true, true, false, List.of(), true));
        assertEquals("GENERATION_RECHECK_REQUIRED", merged.status());
    }
}
