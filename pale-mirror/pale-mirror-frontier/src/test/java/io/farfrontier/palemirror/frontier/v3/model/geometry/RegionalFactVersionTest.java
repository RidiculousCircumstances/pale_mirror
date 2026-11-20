package io.farfrontier.palemirror.frontier.v3.model.geometry;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RegionalFactVersionTest {
    private record CountedFacts(String value, AtomicInteger reads) {
        @Override public int hashCode() { reads.incrementAndGet(); return 17; }
        @Override public boolean equals(Object other) {
            reads.incrementAndGet();
            return other instanceof CountedFacts facts && value.equals(facts.value);
        }
    }

    @Test void reconstructedVersionsAcrossThreadsStayEqualWithoutReadingFactsAgain() {
        var reads = new AtomicInteger();
        var retained = RegionalFactVersion.of(new CountedFacts("retained", reads));
        var reconstructed = CompletableFuture.supplyAsync(() -> {
            for (int i = 0; i < 512; i++) RegionalFactVersion.of(new CountedFacts("churn-" + i, reads));
            return RegionalFactVersion.of(new CountedFacts("retained", reads));
        }).join();
        int publicationReads = reads.get();
        assertEquals(retained, reconstructed);
        assertEquals(retained.hashCode(), reconstructed.hashCode());
        for (int i = 0; i < 10_000; i++) {
            assertEquals(retained, reconstructed);
            retained.hashCode(); reconstructed.hashCode();
        }
        assertEquals(publicationReads, reads.get(), "route validation must not revisit the fact graph");
    }

    @Test void equalHashesNeverMergeDifferentFactsOrAcceptAnOrdinaryFactAsItsVersion() {
        var reads = new AtomicInteger();
        var firstFacts = new CountedFacts("first", reads);
        var first = RegionalFactVersion.of(firstFacts);
        var changed = RegionalFactVersion.of(new CountedFacts("changed", reads));
        assertNotEquals(first, changed);
        assertNotEquals(first, firstFacts);
        assertEquals(first, RegionalFactVersion.of(new CountedFacts("first", reads)));
        assertThrows(NullPointerException.class, () -> RegionalFactVersion.of(null));
    }
}
