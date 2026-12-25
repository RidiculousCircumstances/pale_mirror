package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierGenesisCodecTest {
    @Test void exactSavedLayoutsAndFieldDeclarationsRoundtripWithoutMutableWorldState() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:immutable-genesis"), 139,
                FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
        var image = new FrontierGenesisCodec.Image(bootstrap, ForestState.empty());
        var bytes = FrontierGenesisCodec.encode(image);
        var recovered = FrontierGenesisCodec.decode(bytes);
        assertEquals(image, recovered);
        assertEquals(bootstrap.canonicalSha256(), recovered.bootstrap().canonicalSha256());
        assertArrayEquals(bytes, FrontierGenesisCodec.encode(recovered));
        var foreignRules = bytes.clone();
        int fingerprint = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf(bootstrap.ruleset().contentSha256());
        assertTrue(fingerprint >= 0);
        foreignRules[fingerprint] = (byte) (foreignRules[fingerprint] == 'a' ? 'b' : 'a');
        assertThrows(IllegalArgumentException.class, () -> FrontierGenesisCodec.decode(foreignRules));
        assertThrows(IllegalArgumentException.class, () -> FrontierGenesisCodec.decode(new byte[] {0}));
        assertThrows(java.io.UncheckedIOException.class, () -> FrontierGenesisCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(IllegalArgumentException.class, () -> FrontierGenesisCodec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
        assertThrows(IllegalArgumentException.class, () -> new FrontierGenesisCodec.Image(bootstrap, new ForestState(Map.of(), Map.of(), 2)));
    }
}
