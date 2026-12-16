package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class StrategicPlanGraphValidationTest {
    private static final SubjectId OWNER = new SubjectId("settlement:graph-owner");






    private static StrategicObjective objective(String id, Optional<SubjectId> field) {
        return new StrategicObjective(new SubjectId(id), OWNER, field.isPresent()
                ? StrategicObjectiveKind.SETTLEMENT_HARVEST_RESOURCE_SITE : StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD,
                Optional.empty(), field, 1, StrategicObjectiveStatus.ACTIVE);
    }
    private static StrategicTask task(String id, StrategicObjective objective, List<SubjectId> dependencies) {
        return new StrategicTask(new SubjectId(id), objective.id(), objective.ownerId(), StrategicTaskKind.PRODUCE_AT_STATION,
                Optional.empty(), List.of(StrategicTaskRequirement.ACTIVE_PRODUCTION_FACILITY,
                StrategicTaskRequirement.AVAILABLE_PRODUCTION_INPUT), dependencies, StrategicTaskStatus.PENDING);
    }
}
