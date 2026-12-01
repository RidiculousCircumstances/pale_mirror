package io.farfrontier.palemirror.frontier.v3.model.geometry;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Map;
import java.util.Optional;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RegionalFactVersionTest {
    @Test void clippedRegionalProofReusesFactsAndKeepsExactNegativeBoundaryAndUnknownCells() {
        var reads = new AtomicInteger();
        var border = new BlockPosition(-1, 64, -1);
        var interior = new BlockPosition(-8, 64, -8);
        var unknown = new BlockPosition(-2, 64, -2);
        var facts = RegionalBlockMap.copyOf(Map.of(border, Optional.of(new CountedFacts("border", reads)),
                interior, Optional.of(new CountedFacts("interior", reads)), unknown, Optional.<CountedFacts>empty()));
        var region = new Region(-1, -1); var area = new WorldBounds(-3, -3, 22, 22);
        var proof = RegionalFactVersion.of(facts.token(region, area).orElseThrow());
        int publicationReads = reads.get();
        for (int i = 0; i < 1000; i++) assertEquals(proof, RegionalFactVersion.of(facts.token(region, area).orElseThrow()));
        assertEquals(publicationReads, reads.get(), "unchanged collision halos must not revisit every block value");
        var outside = facts.with(Map.of(interior, Optional.of(new CountedFacts("outside changed", reads))));
        assertEquals(proof, RegionalFactVersion.of(outside.token(region, area).orElseThrow()));
        var changed = facts.with(Map.of(border, Optional.of(new CountedFacts("border changed", reads))));
        assertNotEquals(proof, RegionalFactVersion.of(changed.token(region, area).orElseThrow()));
        var removedUnknown = facts.replace(Map.of(region, Map.of(border, facts.get(border), interior, facts.get(interior))));
        assertNotEquals(proof, RegionalFactVersion.of(removedUnknown.token(region, area).orElseThrow()),
                "unknown collision evidence differs from an absent block fact");
        assertEquals(proof, RegionalFactVersion.of(facts.token(region, area).orElseThrow()), "old immutable reads remain valid");
        assertTrue(facts.token(region, new WorldBounds(0, 0, 16, 16)).isEmpty());
        assertTrue(facts.token(new Region(1, 1), area).isEmpty());
    }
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
