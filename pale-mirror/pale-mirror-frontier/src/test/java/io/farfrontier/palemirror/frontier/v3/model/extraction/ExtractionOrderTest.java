package io.farfrontier.palemirror.frontier.v3.model.extraction;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Order here reaches tool assignment and hashed request identities, so it must not depend on the JVM. */
class ExtractionOrderTest {
    @Test void prerequisiteCutsAreListedByDeclaredCell() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:cut-order"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r3"));
        int longest = 0;
        for (var deposit : FrontierWorldState.initial(bootstrap).extractionSites().deposits().values())
            for (var cell : deposit.site().layout().cells()) {
                var cuts = List.copyOf(deposit.remainingWork(cell.id()));
                assertEquals(cuts.stream().sorted().toList(), cuts);
                longest = Math.max(longest, cuts.size());
            }
        assertTrue(longest > 2, "fixture must contain a real chain of cuts");
    }

    @Test void blockTextListsPropertiesByName() {
        var properties = new HashMap<String, String>();
        for (char name = 'a'; name <= 'h'; name++) properties.put("" + name, "1");
        assertEquals("Block[kind=minecraft:stone, properties={a=1, b=1, c=1, d=1, e=1, f=1, g=1, h=1}]",
                new BlockExtraction.Block("minecraft:stone", properties).toString());
    }
}
