package io.farfrontier.palemirror.internal.client;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.internal.network.PlayerContextCardPayload;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PaleMirrorClientClockTest {
    /** Once the only caller was deleted with an unrelated screen, and every cue silently froze. */
    @Test void everyClientOwnerWithItsOwnTickIsDrivenByTheOneClock() throws Exception {
        var declared = new TreeSet<String>();
        var ticks = Pattern.compile("static void tick\\(\\)");
        try (var files = Files.list(Path.of("src/main/java/io/farfrontier/palemirror/internal/client"))) {
            for (var file : files.filter(value -> value.toString().endsWith(".java")).toList())
                if (ticks.matcher(Files.readString(file)).find()) declared.add(file.getFileName().toString().replace(".java", ""));
        }
        var driven = new TreeSet<String>();
        PaleMirrorClientClock.OWNERS.forEach(owner -> driven.add(owner.type().getSimpleName()));
        assertFalse(declared.isEmpty());
        assertEquals(declared, driven);
    }

    @Test void anInspectionCardClosesByItself() {
        PaleMirrorContextCardClient.clear();
        PaleMirrorContextCardClient.receive(new PlayerContextCardPayload("Resident", List.of("Task: rest"), 200, 0));
        var clock = PaleMirrorClientClock.OWNERS.getFirst();
        for (int tick = 0; tick < 199; tick++) clock.tick().run();
        assertTrue(PaleMirrorContextCardClient.hasActiveTitle("Resident"));
        clock.tick().run();
        assertFalse(PaleMirrorContextCardClient.hasActiveTitle("Resident"));
    }
}
