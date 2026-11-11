package io.farfrontier.palemirror.frontier.v3.kernel;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PreparationSliceBudgetTest {
    @Test void exhaustedGrantStillMakesOneCheckpointAndNestedFailureRestoresTheOuterGrant() {
        try(var outer=PreparationSliceBudget.bind(()->false)) {
            var slice=PreparationSliceBudget.bounded(100);
            assertTrue(slice.tryAcquire());assertFalse(slice.tryAcquire());
            assertThrows(IllegalStateException.class,()->{
                try(var inner=PreparationSliceBudget.bind(()->true)) {
                    var nested=PreparationSliceBudget.bounded(2);
                    assertTrue(nested.tryAcquire());assertTrue(nested.tryAcquire());assertFalse(nested.tryAcquire());
                    throw new IllegalStateException("test exceptional return");
                }
            });
            var resumed=PreparationSliceBudget.bounded(100);
            assertTrue(resumed.tryAcquire());assertFalse(resumed.tryAcquire());
            var inline=PreparationSliceBudget.inline();assertTrue(inline.tryAcquire());assertTrue(inline.tryAcquire());
        }
        var after=PreparationSliceBudget.bounded(2);
        assertTrue(after.tryAcquire());assertTrue(after.tryAcquire());assertFalse(after.tryAcquire());
    }
}
