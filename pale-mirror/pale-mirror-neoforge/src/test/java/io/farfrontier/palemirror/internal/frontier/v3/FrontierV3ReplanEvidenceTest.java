package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReplanEvidenceTest {
    @Test void optionalReasonDoesNotHideSimultaneousInvalidationAndDueReasons() {
        var reasons = new FrontierV3ReplanEvidence.Reasons(true, true, true, true, true, true, true,
                false, false, false, false, false, false);
        assertEquals("OPTIONAL_REFINEMENT", reasons.preferredDomestic());
        assertEquals(EnumSet.of(FrontierV3ReplanEvidence.Cause.CURRENT_SUPPLY_CHANGED, FrontierV3ReplanEvidence.Cause.OPTIONAL_REFINEMENT,
                FrontierV3ReplanEvidence.Cause.RECONSIDER, FrontierV3ReplanEvidence.Cause.BASIS_CHANGED,
                FrontierV3ReplanEvidence.Cause.AUDIT_DUE, FrontierV3ReplanEvidence.Cause.NO_ASSESSMENT,
                FrontierV3ReplanEvidence.Cause.FORECAST_DUE), reasons.all());
        var unresolved = reasons.withNotEvaluated(Set.of(FrontierV3ReplanEvidence.Cause.SOURCE_LOST));
        assertEquals("OPTIONAL_REFINEMENT", unresolved.preferredDomestic());
        assertEquals(reasons.all(), unresolved.all());
        assertEquals(Set.of(FrontierV3ReplanEvidence.Cause.SOURCE_LOST), unresolved.notEvaluated());
    }
    @Test void onlySmallChangesUnderAnAcceptedPlanMayWaitForTheirTurn() {
        assertTrue(reasons(true, false, false, false, false).routine(), "somebody took a tool");
        assertTrue(reasons(false, true, false, false, false).routine(), "the regular audit");
        assertFalse(reasons(false, false, false, false, false).routine(), "nothing to review");
        assertFalse(reasons(true, false, true, false, false).routine(), "no assessment yet");
        assertFalse(reasons(true, false, false, true, false).routine(), "a source was lost");
        assertFalse(reasons(true, true, false, false, true).routine(), "the plan has run out");
    }
    private static FrontierV3ReplanEvidence.Reasons reasons(boolean basis, boolean audit, boolean noAssessment, boolean sourceLost, boolean expired) {
        return new FrontierV3ReplanEvidence.Reasons(false, false, false, basis, audit, noAssessment, false, false, false, false, sourceLost, expired, true);
    }
    @Test void changedSequenceAndStepIdentifierAloneAreNotChangedTerms() {
        var old = plan(1, "lot:first", "station:a", 3);
        var next = plan(2, "lot:next", "station:a", 3);
        var same = FrontierV3ReplanEvidence.compare(Optional.of(old), next);
        assertEquals("SAME_OBSERVED_TERMS", same.quality()); assertTrue(same.stepIdentitiesChanged());
        var quantity = FrontierV3ReplanEvidence.compare(Optional.of(old), plan(2, "lot:next", "station:a", 2));
        assertEquals("CHANGED_OBSERVED_TERMS", quantity.quality());
        assertTrue(quantity.fields().contains(FrontierV3ReplanEvidence.PlanField.STEPS));
        assertTrue(quantity.fields().contains(FrontierV3ReplanEvidence.PlanField.ALLOCATIONS));
        var station = FrontierV3ReplanEvidence.compare(Optional.of(old), plan(2, "lot:next", "station:b", 3));
        assertTrue(station.fields().contains(FrontierV3ReplanEvidence.PlanField.STEPS));
        assertEquals("NO_PRIOR_PLAN", FrontierV3ReplanEvidence.compare(Optional.empty(), next).quality());
    }
    private static SettlementProductionPlan plan(long sequence, String output, String station, int quantity) {
        var world = new WorldId("test:review");
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, new SubjectId("settlement:1"));
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PRODUCTION_STATION, new SubjectId(station));
        var id = new SubjectId(output);
        var step = new SettlementProductionPlan.Step(id, producer, new ProductionRecipe.Id("pale_mirror:bread"),
                SettlementProductionPlan.Phase.SUPPLY, new ResourceCustody.Container(new SubjectId("container:input"), ContainerSectionId.INPUT),
                Optional.empty(), Map.of("minecraft:wheat", quantity), Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of());
        var allocation = new SettlementProductionPlan.Allocation(id, true, Map.of("minecraft:wheat", (long) quantity), Map.of());
        return new SettlementProductionPlan(owner, sequence, Set.of(), Set.of("minecraft:wheat"), List.of(step), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(allocation));
    }
}
