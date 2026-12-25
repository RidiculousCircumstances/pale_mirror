package io.farfrontier.palemirror.frontier.v3.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FrontierSceneBehaviorsTest {
    private static java.util.Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> members(FrontierWorldState state, SceneLease lease) {
        return FrontierSceneBehaviors.expectedMembers(state.bootstrap(), state.humanPopulation(), state.actorLocations(),
                state.structureConditions(), state.routeConstructions(), state.routeMaintenances(), state.strategicPlans(),
                state.resourceSites(), state.productionJobs(), state.serviceWorks(), lease);
    }

    @Test
    void registryRefusesMissingAndDuplicateSceneFamiliesBeforeEngineStart() {
        assertDoesNotThrow(() -> FrontierSceneBehaviors.requireCompleteKindsForTest(List.of(
                SceneCauseKind.SETTLEMENT_ASSAULT, SceneCauseKind.ENGINEERING_WORKSITE,
                SceneCauseKind.MEDICAL_TREATMENT, SceneCauseKind.RESOURCE_SITE_HARVEST, SceneCauseKind.PRODUCTION_WORK,
                SceneCauseKind.SERVICE_WORK, SceneCauseKind.ROUTE_PATROL)));
        assertThrows(IllegalArgumentException.class, () -> FrontierSceneBehaviors.requireCompleteKindsForTest(List.of(SceneCauseKind.SETTLEMENT_ASSAULT)));
        assertThrows(IllegalArgumentException.class, () -> FrontierSceneBehaviors.requireCompleteKindsForTest(List.of(
                SceneCauseKind.SETTLEMENT_ASSAULT, SceneCauseKind.SETTLEMENT_ASSAULT,
                SceneCauseKind.ENGINEERING_WORKSITE, SceneCauseKind.MEDICAL_TREATMENT,
                SceneCauseKind.RESOURCE_SITE_HARVEST, SceneCauseKind.PRODUCTION_WORK, SceneCauseKind.SERVICE_WORK,
                SceneCauseKind.ROUTE_PATROL)));
    }
}
