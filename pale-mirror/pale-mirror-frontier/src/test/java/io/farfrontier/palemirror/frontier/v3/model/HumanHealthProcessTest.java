package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HumanHealthProcessTest {
    @Test void localExposureMatchesTheCurrentGrayboxStructureProjectionAcrossConditions() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:health-geometry"), 101L));
        for (Settlement settlement : state.bootstrap().settlements()) {
            InfectionCell contact = contactCell(state, settlement);
            FrontierWorldState infected = state.withInfection(contact, new FixedRatio(new FixedScalar(FixedScalar.SCALE)));
            assertEquals(referenceExposure(infected, settlement), HumanHealthProcess.localExposure(infected, settlement));

            FrontierWorldState destroyed = infected;
            for (SettlementStructure structure : settlement.structures()) destroyed = destroyed.withStructureCondition(structure.id(), StructureCondition.DESTROYED);
            assertEquals(referenceExposure(destroyed, settlement), HumanHealthProcess.localExposure(destroyed, settlement));
        }
    }

    private static InfectionCell contactCell(FrontierWorldState state, Settlement settlement) {
        return FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.ownerId().value().startsWith("structure:"))
                .filter(cell -> FrontierWorldStateSupport.structureSettlement(state.bootstrap(), cell.ownerId()).equals(settlement.id()))
                .map(cell -> InfectionCell.at(cell.position())).findFirst().orElseThrow();
    }

    private static boolean referenceExposure(FrontierWorldState state, Settlement settlement) {
        return FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.ownerId().value().startsWith("structure:"))
                .filter(cell -> FrontierWorldStateSupport.structureSettlement(state.bootstrap(), cell.ownerId()).equals(settlement.id()))
                .map(cell -> InfectionCell.at(cell.position())).distinct().anyMatch(state.infection()::containsKey);
    }
}
