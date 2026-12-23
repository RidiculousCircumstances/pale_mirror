package io.farfrontier.palemirror.internal.frontier.v3;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

final class FrontierV3EconomicReviewTurnTest {
    @Test void splitResumesOnlyStaffingAndRecapturesChangedPublishedVersion() {
        var turn = new FrontierV3EconomicReviewTurn();
        var version = new AtomicReference<>(new FrontierV3EconomicReviewTurn.Version(1, 1, 1));
        var calls = new ArrayList<String>();
        assertFalse(turn.advance(() -> calls.add("allocation"), () -> false, version::get,
                changed -> fail("staffing must wait for parent budget")));
        version.set(new FrontierV3EconomicReviewTurn.Version(2, 1, 1));
        assertTrue(turn.advance(() -> fail("cannot repeat allocation before staffing"), () -> fail("parent already admitted visit"), version::get,
                changed -> calls.add("staffing:" + changed)));
        assertEquals(List.of("allocation", "staffing:true"), calls);
        assertTrue(turn.advance(() -> calls.add("allocation"), () -> true, version::get, changed -> calls.add("staffing:"+changed)));
        assertEquals(List.of("allocation", "staffing:true", "allocation", "staffing:false"), calls);
    }
    @Test void unchangedRetainedVersionPreservesNormalStaffing() {
        var turn = new FrontierV3EconomicReviewTurn();
        var version = new FrontierV3EconomicReviewTurn.Version(7, 6, 6);
        assertFalse(turn.advance(() -> {}, () -> false, () -> version, changed -> fail()));
        assertTrue(turn.advance(() -> fail(), () -> fail(), () -> version, changed -> assertFalse(changed)));
    }
}
