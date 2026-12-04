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
    @Test void sharedColumnsPreserveCompleteMapAndWindowFactsAcrossSparseEditsAndRemoval() {
        var original = new java.util.HashMap<BlockPosition, Optional<String>>();
        for (int x = -16; x < 0; x++) for (int z = -16; z < 0; z++) for (int y : new int[]{-80, 64, 320})
            original.put(new BlockPosition(x, y, z), y == 64 ? Optional.empty() : Optional.of("value:" + x + ":" + y + ":" + z));
        var state = RegionalBlockMap.copyOf(original); var region = new Region(-1, -1);
        assertEquals(original, state); assertEquals(state, original); assertEquals(original.hashCode(), state.hashCode());
        assertNull(state.in(region).get(new BlockPosition(0, 320, 0)), "a matching nibble must not alias a foreign column");
        var edit = new BlockPosition(-15, 64, -15);
        var area = new WorldBounds(-3, -3, 3, 3);
        var window = state.token(region, area).orElseThrow();
        var changed = state.with(Map.of(edit, Optional.of("changed")));
        var expected = new java.util.HashMap<>(original); expected.put(edit, Optional.of("changed"));
        assertEquals(expected, changed); assertEquals(expected.hashCode(), changed.hashCode());
        assertEquals(original, state, "sparse edits cannot mutate a prior view");
        assertEquals(window, changed.token(region, area).orElseThrow(), "a remote column edit leaves the clipped proof exact");
        var clipped = new java.util.HashMap<BlockPosition, Optional<String>>();
        expected.forEach((position, value) -> { if (area.contains(position)) clipped.put(position, value); });
        assertEquals(window, RegionalBlockMap.copyOf(clipped).token(region, area).orElseThrow());
        expected.remove(new BlockPosition(-1, 64, -1));
        var removed = changed.replace(Map.of(region, expected));
        assertEquals(expected, removed); assertEquals(expected.hashCode(), removed.hashCode());
        assertNotEquals(window, removed.token(region, area).orElseThrow(), "absence differs from explicit unknown evidence");
        assertThrows(UnsupportedOperationException.class, () -> changed.in(region).put(edit, Optional.empty()));
        assertThrows(UnsupportedOperationException.class, () -> changed.in(region).entrySet().iterator().next().setValue(Optional.empty()));
        assertEquals(java.util.Set.of(region), changed.changesFrom(state));
        assertTrue(removed.replace(Map.of(region, Map.of())).isEmpty());
    }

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
        assertSame(retained.cacheIdentity(), reconstructed.cacheIdentity(), "equal proofs share a payload-free cache address");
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
