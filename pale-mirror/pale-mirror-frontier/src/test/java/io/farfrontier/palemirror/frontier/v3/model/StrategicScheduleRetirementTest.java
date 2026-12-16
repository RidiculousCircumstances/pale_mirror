package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StrategicScheduleRetirementTest {
    @Test
    void unchangedOwnerDoesNotScanQueueAndMissingUnrelatedSubjectsAreNotRepaired() {
        var state = FrontierWorldRuntimeDefinition.configuration(new WorldId("frontier:retirement-negative"), 41L).initialState();
        assertTrue(StrategicScheduleRetirement.retiredBy(state, state, () -> { throw new AssertionError("queue scanned"); }).isEmpty());
        var absent = new ScheduledAction(new ScheduleId("schedule:unrelated-missing"), new SimInstant(1L), 0,
                new SubjectId("task:missing"), "frontier.hive.infection.task", 1);
        assertThrows(IllegalArgumentException.class, () -> FrontierWorldStateTransitionValidator.INSTANCE.validateRecoveryInitial(state, List.of(absent)));
    }

}
