package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.process.SettlementServiceWorkProcess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reachable legacy-scan refusal and the retained treatment-station geometry contract. */
class SettlementServiceWorkProcessTest {
    @Test
    void canonicalServiceScanCannotInventALegacyMedicOrAskForARoute() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:service-warehouse-admission"), 211L);
        var home = settlement(bootstrap, "settlement:9");
        var state = taskState(bootstrap, home, treatmentCell(bootstrap, home));
        var source = new SubjectId("container:service-warehouse");
        var port = ResourceStorageAccess.at(state, FrontierWorldState.depotId(home.id()));
        var station = ShipmentEndpointComposition.exteriorApproach(state, port.endpoint());
        var endpoint = new ShipmentEndpoint.Storage(home.id(), source, station, Optional.empty(), station);
        var record = ContainerRecord.storage(source, home.id(), 27, io.farfrontier.palemirror.frontier.v3.model.StorageBlockKind.CHEST, new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), -10, ResourceStorageRole.WAREHOUSE));
        state = new ResourceStorageDeclared(record, station.support().offset(1, 1, 0)).apply(state, home.id());
        state = state.withInventory(state.inventory().withSurfaceStatus(source, ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(source, ContainerSurfaceStatus.ACTIVE)
                .store(new ExactItemStack(new SubjectId("item:service-selected"), home.id(), DecontaminationPolicy.REAGENT, 1,
                        new InventoryCustody.ContainerSlot(source, 3))));
        var action = SettlementServiceWorkProcess.scan(1, 1_000L);
        assertTrue(state.humanPopulation().residents().isEmpty(), "people belong to independent owners");
        try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, from, to) -> {
            throw new AssertionError("an unstaffed service cannot start route preparation");
        })) {
            var events = SettlementServiceWorkProcess.planDecontamination(state, action);
            assertTrue(events.stream().noneMatch(event -> event.payload() instanceof SettlementServiceWorkStarted));
            var blocked = events.stream().map(ProposedEvent::payload).filter(StrategicTaskTransition.class::isInstance)
                    .map(StrategicTaskTransition.class::cast).findFirst().orElseThrow();
            assertEquals(state.strategicPlans().tasks().values().iterator().next().id(), blocked.taskId());
            assertEquals(StrategicTaskStatus.BLOCKED, blocked.status());
            var scheduled = events.stream().map(ProposedEvent::payload)
                    .filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                    .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast).findFirst().orElseThrow();
            assertEquals(SettlementServiceWorkProcess.scan(2, 1_000L + bootstrap.ruleset().cadence().decontaminationScanInterval()), scheduled.action());
            assertTrue(state.serviceWorks().isEmpty());
        }
    }

    @Test
    void treatmentStationsUseActualKnownSupportNotFeetAir() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:service-support"), 218L);
        var settlement = settlement(bootstrap, "settlement:9");
        var cell = treatmentCell(bootstrap, settlement);
        var known = KnownPedestrianGround.forBootstrap(bootstrap);
        for (var station : InfectionTreatmentWorksite.candidates(bootstrap, cell))
            assertEquals(known.at(station.x(), station.z()), station);
    }

    private static FrontierWorldState taskState(FrontierBootstrap bootstrap, Settlement settlement, InfectionCell cell) {
        FrontierWorldState initial = FrontierWorldState.initial(bootstrap).withInfection(cell, new FixedRatio(new FixedScalar(750_000L)));
        String suffix = settlement.id().value().replace(':', '-');
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:" + suffix), settlement.id(),
                StrategicObjectiveKind.SETTLEMENT_CONTAIN_LOCAL_INFECTION, Optional.of(cell), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:" + suffix), objective.id(), settlement.id(),
                StrategicTaskKind.DECONTAMINATE_INFECTION_CELL, Optional.of(cell), List.of(StrategicTaskRequirement.ACTIVE_INFIRMARY,
                StrategicTaskRequirement.EXACT_DECONTAMINATION_REAGENT), List.of(), StrategicTaskStatus.PENDING);
        return initial.withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task));
    }

    private static Settlement settlement(FrontierBootstrap bootstrap, String id) {
        return bootstrap.settlements().stream().filter(value -> value.id().value().equals(id)).findFirst().orElseThrow();
    }

    private static SettlementStructure infirmary(Settlement settlement) {
        return settlement.structures().stream().filter(value -> value.kind() == StructureKind.INFIRMARY).findFirst().orElseThrow();
    }

    private static InfectionCell treatmentCell(FrontierBootstrap bootstrap, Settlement settlement) {
        SettlementStructure infirmary = infirmary(settlement);
        for (int radius = 4; radius <= 32; radius += 4) for (int dx = -radius; dx <= radius; dx += 4) {
            for (int dz = -radius; dz <= radius; dz += 4) {
                if (Math.abs(dx) != radius && Math.abs(dz) != radius) continue;
                InfectionCell cell = InfectionCell.at(infirmary.anchor().offset(dx, 0, dz));
                try {
                    if (!InfectionTreatmentWorksite.candidates(bootstrap, cell).isEmpty()) return cell;
                } catch (IllegalArgumentException ignored) {
                    // The planner, not the fixture, decides which immutable worksite is usable.
                }
            }
        }
        throw new IllegalStateException("fixture has no treatment cell near its infirmary");
    }
}
