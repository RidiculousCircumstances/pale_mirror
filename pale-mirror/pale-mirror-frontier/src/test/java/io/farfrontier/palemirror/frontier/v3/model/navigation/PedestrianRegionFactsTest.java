package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianRegionFactsTest {
    @Test void compactFootprintPreservesHolesNegativeCoordinatesAndCollidingTokens() {
        var source = new HashMap<PedestrianRegion.Tile, Object>();
        for (int x = -24; x < 24; x++) for (int z = -24; z < 24; z++)
            if (x != 0 || z != 0) source.put(new PedestrianRegion.Tile(x, z), x < 0 ? "Aa" : "BB");
        assertEquals("Aa".hashCode(), "BB".hashCode());
        var exact = Map.copyOf(source); var packed = PedestrianRegionFacts.copyOf(source); source.clear();
        assertEquals(exact, packed); assertEquals(packed, exact); assertEquals(exact.hashCode(), packed.hashCode());
        assertNull(packed.get(new PedestrianRegion.Tile(0, 0)));
        assertNull(packed.get(new PedestrianRegion.Tile(25, 0)));
        assertTrue(packed.retainedUnits() < exact.size() / 4, "repeated tokens share exact spatial masks");
        assertThrows(UnsupportedOperationException.class, () -> packed.put(new PedestrianRegion.Tile(0, 0), "forged"));
    }
    @Test void collidingFactPayloadsCannotMakePackingAPageQuadratic() {
        record Facts(int id) { @Override public int hashCode() { return 17; } }
        var comparisons = new java.util.concurrent.atomic.AtomicInteger();
        class Version {
            final io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion value;
            Version(int id) { value = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalFactVersion.of(new Facts(id)); }
            @Override public int hashCode() { return value.hashCode(); }
            @Override public boolean equals(Object other) {
                comparisons.incrementAndGet(); return other instanceof Version version && value.equals(version.value);
            }
        }
        var source = new HashMap<PedestrianRegion.Tile, Object>();
        for (int i = 0; i < 128; i++) source.put(new PedestrianRegion.Tile(i / 16, i % 16), new Version(i));
        var packed = PedestrianRegionFacts.copyOf(source);
        source.forEach((tile, value) -> assertSame(value, packed.get(tile), "unequal payloads must remain separate exact facts"));
        assertTrue(comparisons.get() < source.size() * 8,
                "packing 128 canonical versions must not walk a collision tree for every fact; comparisons=" + comparisons.get());
    }
    @Test void heterogeneousPagesStayExactAndOnlyTheirActualFootprintInvalidates() {
        var revision = PedestrianGeometryRevision.initial();
        var source = new HashMap<PedestrianRegion.Tile, Object>();
        for (int x = 0; x < 16; x++) source.put(new PedestrianRegion.Tile(x, 0), new Object());
        var sparse = PedestrianRegionFacts.copyOf(source); assertEquals(source, sparse);
        var footprint = new HashMap<PedestrianRegion.Tile, Object>();
        for (int x = -16; x < 16; x++) for (int z = -16; z < 16; z++)
            if (x != 0 || z != 0) footprint.put(new PedestrianRegion.Tile(x, z), revision.at(x, z));
        var packed = PedestrianRegionFacts.copyOf(footprint);
        assertTrue(packed.matches(revision));
        assertTrue(packed.matches(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0, 0)))));
        assertFalse(packed.matches(revision.changed(Set.of(new PedestrianGeometryRevision.Region(-1, -1)))));
    }
    @Test void repeatedChecksReuseOnlyTheExactImmutableRevisionIncludingRejection() {
        var comparisons = new java.util.concurrent.atomic.AtomicInteger();
        class Token {
            final int value; Token(int value) { this.value = value; }
            public int hashCode() { return value; }
            public boolean equals(Object other) { comparisons.incrementAndGet(); return other instanceof Token t && value == t.value; }
        }
        var region = new PedestrianGeometryRevision.Region(0, 0);
        var revision = new PedestrianGeometryRevision("scope", "base", Map.of(region, new Token(1)));
        var proof = PedestrianRegionFacts.copyOf(Map.of(new PedestrianRegion.Tile(0, 0), new Token(1)));
        assertTrue(proof.matches(revision)); int checked = comparisons.get();
        for (int n = 0; n < 100; n++) assertTrue(proof.matches(revision));
        assertEquals(checked, comparisons.get(), "same immutable capture needs no second proof walk");
        var changed = revision.changed(Set.of(region));
        assertFalse(proof.matches(changed)); checked = comparisons.get();
        assertFalse(proof.matches(changed)); assertEquals(checked, comparisons.get());
        assertTrue(proof.matches(revision), "a different capture is checked again; failure never poisons the proof");
        assertTrue(comparisons.get() > checked);
    }
}
