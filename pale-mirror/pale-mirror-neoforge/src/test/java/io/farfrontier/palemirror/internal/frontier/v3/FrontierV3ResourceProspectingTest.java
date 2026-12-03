package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ResourceProspectingTest {
    @Test void worldSaveResumesTheLastConfirmedRingWithoutSkippingAnUnansweredSurvey() {
        var bounds = new WorldBounds(-65, -65, 133, 133);
        var start = new BlockPosition(0, 64, 0);
        var home = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:1");
        var kind = io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.EXTRACTION;
        var cursor = new FrontierV3ResourceProspecting.Columns(bounds, start, 0, 32, List.of(new Region(0, 0)));
        var save = new FrontierV3ProspectingProgress(new net.minecraft.nbt.CompoundTag());
        do {
            cursor.observed(cursor.current().orElseThrow());
        } while (cursor.progress().radius() < 64);
        save.record(home, kind, "minecraft:coal", cursor.progress());
        var restored = new FrontierV3ProspectingProgress(save.save(new net.minecraft.nbt.CompoundTag(), null).getCompound("owners"));
        assertTrue(restored.read(home, kind, "minecraft:raw_iron").isEmpty());
        var fresh = new FrontierV3ResourceProspecting.Columns(bounds, start, 0, 32, List.of(new Region(0, 0)));
        fresh.resume(restored.read(home, kind, "minecraft:coal").orElseThrow());
        do {
            assertEquals(cursor.current(), fresh.current());
            cursor.observed(cursor.current().orElseThrow());
            fresh.observed(fresh.current().orElseThrow());
        } while (cursor.current().isPresent());
        assertTrue(fresh.current().isEmpty());
    }

    @Test void resumedSurveyCrossesRecordedColumnsInSlicesAndRetriesTheFirstUnconfirmedOne() {
        var previous = List.of(new Region(0, 0), new Region(1, 0), new Region(2, 0));
        var unknown = new Region(3, 0);
        var cursor = new FrontierV3ResourceProspecting.Columns(new WorldBounds(0, 0, 64, 64),
                new BlockPosition(0, 64, 0), 64, 16, List.of(previous.get(0), previous.get(1), previous.get(2), unknown));
        assertTrue(cursor.nextUnknown(previous::contains, 2).isEmpty());
        assertEquals(Optional.of(unknown), cursor.nextUnknown(previous::contains, 2));
        assertEquals(Optional.of(unknown), cursor.nextUnknown(previous::contains, 2));
    }

    @Test void sourceDiscoveryExpandsAfterItsInitialSurveyAndRetiresAtTheWorldBoundary() {
        var bounds = new WorldBounds(-35, -35, 90, 90);
        var original = new Region(0, 0);
        var cursor = new FrontierV3ResourceProspecting.Columns(bounds, new BlockPosition(0, 63, 0), 0, 16, List.of(original));
        assertEquals(Optional.of(original), cursor.current());
        assertEquals(Optional.of(original), cursor.current(), "failed admission cannot spend an unobserved column");
        cursor.observed(original);
        var next = cursor.current().orElseThrow();
        assertNotEquals(original, next, "a completed local sweep must not repeat the same interior forever");
        assertThrows(IllegalArgumentException.class, () -> cursor.observed(original));
        var observed = new HashSet<Region>();
        observed.add(original);
        for (int requests = 0; requests < 100 && cursor.current().isPresent(); requests++) {
            var column = cursor.current().orElseThrow();
            assertTrue(observed.add(column), "successive annuli may not resurvey their interiors");
            assertTrue(bounds.contains(new BlockPosition(column.x() * 16, 0, column.z() * 16)));
            assertTrue(bounds.contains(new BlockPosition(column.x() * 16 + 15, 0, column.z() * 16 + 15)));
            cursor.observed(column);
        }
        assertTrue(observed.contains(new Region(2, 2)), "the far accepted corner must remain discoverable");
        assertTrue(cursor.current().isEmpty());
        assertTrue(cursor.current().isEmpty(), "exhaustion must not restart at the first column");
    }
}
