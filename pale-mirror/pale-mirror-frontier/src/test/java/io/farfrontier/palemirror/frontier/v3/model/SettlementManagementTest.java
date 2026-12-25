package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

class SettlementManagementTest {

    @Test void plannerOrderDoesNotChangePriorityAndScopedHoldDoesNotStopIndependentWork() {
        FrontierWorldState state = initial(); Settlement settlement = state.bootstrap().settlements().getFirst();
        var food = new StrategicOperationProposal(StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD, Optional.empty(), 10);
        var field = new StrategicOperationProposal(StrategicObjectiveKind.SETTLEMENT_HARVEST_RESOURCE_SITE,
                Optional.empty(), Optional.of(new SubjectId("site:1-wheat-field")), 10);
        var first = planner("test:food", SettlementOperationPlanner.Assessment.offer(settlement.id(), food, SettlementOperationPlanner.Priority.CRITICAL));
        var second = planner("test:field", SettlementOperationPlanner.Assessment.offer(settlement.id(), field, SettlementOperationPlanner.Priority.BACKGROUND));
        assertEquals(food, new SettlementManagement(List.of(second, first), SettlementManagementPolicy.standard())
                .decide(state, settlement, 60L).selected().orElseThrow());
        assertEquals(food, new SettlementManagement(List.of(first, second), SettlementManagementPolicy.standard())
                .decide(state, settlement, 60L).selected().orElseThrow());
        var hold = planner("test:hold", SettlementOperationPlanner.Assessment.held(
                SettlementOperationPlanner.Reason.ROUTE_RECOVERY_ALREADY_OWNED));
        var decision = new SettlementManagement(List.of(first, hold, second), SettlementManagementPolicy.standard()).decide(state, settlement, 60L);
        assertEquals(field, decision.selected().orElseThrow());
        assertEquals(1, decision.holds().size());
    }

    @Test void foreignOfferCannotBorrowSettlementAuthority() {
        FrontierWorldState state = initial(); Settlement settlement = state.bootstrap().settlements().getFirst();
        var foreign = planner("test:foreign", SettlementOperationPlanner.Assessment.offer(new SubjectId("settlement:2"),
                new StrategicOperationProposal(StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD, Optional.empty(), 10),
                SettlementOperationPlanner.Priority.CRITICAL));
        assertThrows(IllegalArgumentException.class, () -> new SettlementManagement(List.of(foreign),
                SettlementManagementPolicy.standard()).decide(state, settlement, 60L));
    }


    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:management"), 407L));
    }
    private static SettlementOperationPlanner planner(String id, SettlementOperationPlanner.Assessment result) {
        return new SettlementOperationPlanner() {
            @Override public String id() { return id; }
            @Override public Assessment assess(FrontierWorldState state, Settlement settlement, long atTick) { return result; }
        };
    }
}
