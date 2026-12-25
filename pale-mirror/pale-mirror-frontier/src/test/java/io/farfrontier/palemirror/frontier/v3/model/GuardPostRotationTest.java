package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardPostRotationTest {
    @Test void rejectedPrefixCannotMakeTheNextVisitRepeatTheActualPost() {
        var home = new SubjectId("test:home");
        var targets = List.of("depot", "farm", "forge", "hall").stream().map(name ->
                new ProtectedTarget(ProtectedTarget.Kind.SETTLEMENT, new SubjectId("test:" + name), home, SurfaceAnchor.at(0, 63, 0), 1)).toList();
        // Depot and farm had no admissible idle contact. Visit zero actually
        // selected forge; its retained bookmark, not the attempted start, wins.
        var actual = targets.get(2);
        var watch = new GuardMission(actual.kind(), actual.id(), actual.observationAnchor(), 0, 160, GuardMission.Stage.WATCH);
        assertEquals(targets.get(3), targets.get(SecurityCoverage.nextPostStart(targets, Optional.of(watch.post()), 1, 0)));
        assertEquals(targets.getFirst(), targets.get(SecurityCoverage.nextPostStart(targets, Optional.empty(), 0, 0)));
        var reordered = List.of(targets.get(2), targets.get(0), targets.get(1), targets.get(3));
        assertEquals(targets.get(0), reordered.get(SecurityCoverage.nextPostStart(reordered, Optional.of(watch.post()), 1, 0)),
                "a changed obligation order resolves the retained target by identity");
    }
}
