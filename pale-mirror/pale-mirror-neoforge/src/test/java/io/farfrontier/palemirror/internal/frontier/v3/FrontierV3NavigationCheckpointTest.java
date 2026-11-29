package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.WorldRegistration;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NavigationCheckpointTest {
    @Test void theStoppedWorldRetainsBothAColumnAndTheLaterEditThatFencesIt(@TempDir Path directory) throws Exception {
        var owner = new CanonicalOwnerId(new WorldId("test:world"), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:test"));
        var registration = new WorldRegistration(owner, UUID.randomUUID(), 140, "a".repeat(64));
        var region = new Region(0, 0);
        var bounds = new WorldBounds(0, 0, 64, 64);
        var source = NavigationGeometryState.empty().surveyed(survey(region));
        var state = source;
        for (int y = 0; y < 4; y++) {
            var edits = new HashMap<BlockPosition, NavigationObservation>();
            for (int x = 0; x < 32; x++) {
                for (int z = 0; z < 16; z++)
                    edits.put(new BlockPosition(x, y, z), NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING));
            }
            state = state.observe(state.revision(), edits);
        }
        var file = directory.resolve("navigation.bin.gz");
        FrontierV3NavigationCheckpoint.writeImage(file, registration, 100, state);
        var restored = FrontierV3NavigationCheckpoint.readImage(file, registration, 100, bounds);
        assertEquals(source.surveys().get(region), restored.surveys().get(region));
        assertEquals(state.cells(), restored.cells());
        assertEquals(state.revision(), restored.revision());
        assertEquals(NavigationGeometryState.empty(), FrontierV3NavigationCheckpoint.readImage(file, registration, 101, bounds));
        var otherWorld = new WorldRegistration(owner, UUID.randomUUID(), 140, registration.bootstrapSha256());
        assertEquals(NavigationGeometryState.empty(), FrontierV3NavigationCheckpoint.readImage(file, otherWorld, 100, bounds));
    }

    private static SurveyedTerrain survey(Region region) {
        int[] starts = new int[257];
        short[] ends = new short[512], cells = new short[512], ground = new short[256];
        for (int column = 0; column < 256; column++) {
            starts[column] = column * 2;
            ends[column * 2] = 1;
            ends[column * 2 + 1] = 4;
            cells[column * 2 + 1] = 1;
        }
        starts[256] = ends.length;
        var tile = new SurveyedTerrain.Tile(0, 4, starts, ends, cells, ground);
        var stone = new NavigationCell(NavigationShape.FULL, true,
                Optional.of(new NavigationBlockState("minecraft:stone", Map.of())));
        var air = new NavigationCell(NavigationShape.EMPTY, true,
                Optional.of(new NavigationBlockState("minecraft:air", Map.of())));
        return new SurveyedTerrain(0, 4, List.of(stone, air), Map.of(region, tile));
    }
}
