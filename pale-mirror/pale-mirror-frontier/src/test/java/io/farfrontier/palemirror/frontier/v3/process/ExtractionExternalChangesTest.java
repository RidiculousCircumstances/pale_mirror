package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExtractionExternalChangesTest {
    record Admission(FrontierWorldState state, long tick) { }
    static Admission admitted() {
        var configuration = FrontierWorldRuntimeDefinition.configuration(new WorldId("frontier:source-retarget"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r13"));
        var engine = FrontierEngines.createCanonicalStateAccess(configuration);
        for (int turn = 0; turn < 500 && engine.canonicalState().state().extractionSites().work().isEmpty(); turn++) {
            var current = engine.canonicalState().state();
            var due = engine.checkpoint().schedules().stream().filter(action -> !FrontierWorldRuntimeDefinition.scheduledHeld(current, action))
                    .sorted().findFirst().orElseThrow();
            var advanced = engine.advanceTo(new SimInstant(Math.max(due.dueAt().ticks(), engine.checkpoint().instant().ticks())), new WorkBudget(128, 1024));
            assertEquals(EngineStatus.Kind.ACTIVE, advanced.status().kind(), advanced.status().failureDetail().orElse("active"));
            if (turn % 100 == 0) engine.compact(engine.checkpoint().revision());
        }
        return new Admission(engine.canonicalState().state(), engine.checkpoint().instant().ticks());
    }
}
