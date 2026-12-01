package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeographicRiverScreenTest {
    private static GeographicRiverScreen screen() {
        return new GeographicRiverScreen(new TravelCorridor.Point(-63.5, 90, .5), new TravelCorridor.Point(64.5, 64, .5));
    }
    @Test void broadRiverBiomeCannotRejectADryBankAndYieldDoesNotReplayExactChecks() {
        var screen = screen(); var checked = new HashSet<GeographicSurfacePassage.Column>();
        var allowance = new AtomicInteger(); Optional<Boolean> result;
        do {
            allowance.set(1);
            result = screen.advance(column -> true, column -> {
                assertTrue(checked.add(column), "yield retains progress instead of repeating the column"); return true;
            }, () -> allowance.getAndDecrement() > 0);
        } while (result.isEmpty());
        assertTrue(result.orElseThrow());
        assertTrue(checked.stream().anyMatch(column -> column.x() < 0), "negative coordinates use the correct columns");
    }
    @Test void aRiverBetweenDryCoarseEndpointsIsRejectedOnlyAfterItsExactWetColumn() {
        var exact = new AtomicInteger();
        assertFalse(screen().advance(column -> column.x() == 0, column -> { exact.incrementAndGet(); return false; }, () -> true).orElseThrow());
        assertEquals(1, exact.get());
        // This screen is intentionally incomplete: untagged water must still
        // be checked by the actual swept-footprint producer before departure.
        assertTrue(screen().advance(column -> false, column -> { fail("untagged columns need no expensive screen query"); return false; }, () -> true).orElseThrow());
    }
}
