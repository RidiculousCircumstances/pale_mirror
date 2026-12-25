package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RoutePatrolTest {

    @Test
    void newRouteOwnersCannotCreateAnUnderstrengthPatrol() {
        SubjectId task = new SubjectId("task:understrength");
        assertThrows(IllegalArgumentException.class, () -> new RouteUnitManifest(RouteUnitManifest.idFor(RouteUnitKind.PATROL, task), task,
                RouteUnitKind.PATROL, List.of(new RouteUnitMember(new SubjectId("resident:guard"), RouteUnitDuty.PATROL_LEADER)),
                new SubjectId("resident:guard"), false));

    }
}
