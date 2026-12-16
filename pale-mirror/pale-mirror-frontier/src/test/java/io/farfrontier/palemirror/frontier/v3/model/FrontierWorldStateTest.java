package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierWorldStateTest {
    private static final FixedRatio HALF = new FixedRatio(new FixedScalar(500_000L));

    @Test
    void preBioformProfileSnapshotSchemaFailsBeforeStateHydration() {
        byte[] encoded = new FrontierWorldStateCodec().encode(initial());
        encoded[4] = 103;

        assertThrows(IllegalArgumentException.class, () -> new FrontierWorldStateCodec().decode(encoded));
    }



    private static Map<InfectionCell, FixedRatio> withInfection(Map<InfectionCell, FixedRatio> current, InfectionCell cell) {
        Map<InfectionCell, FixedRatio> values = new LinkedHashMap<>(current); values.put(cell, HALF); return Map.copyOf(values);
    }



    @Test
    void codecRoundTripsCanonicalMutableStateAndRejectsInvalidState() {
        FrontierWorldState baseline = initial();
        SubjectId container = new SubjectId("container:1-depot");
        SubjectId item = new SubjectId("item:codec");
        SubjectId wheat = new SubjectId("item:bootstrap-1-wheat");
        ExactItemStack heldWheat = new ExactItemStack(wheat, new SubjectId("settlement:1"), "minecraft:wheat", 64,
                new InventoryCustody.ContainerSlot(container, 1));
        ExactInventory inventory = new ExactInventory(baseline.inventory().containers(), Map.of(item,
                new ExactItemStack(item, new SubjectId("settlement:1"), "minecraft:iron_ingot", 64, new InventoryCustody.ContainerSlot(container, 0)),
                wheat, heldWheat), Map.of(), Map.of(), Map.of(), Map.of(), baseline.inventory().surfaces());
        inventory = inventory.recordConflict(InventoryDiagnosticProducer.PLAYER_EXPECTED_SLOT_MISSING.create(new SubjectId("conflict:codec-item"), item, container, 0));
        FrontierWorldState source = baseline.withInventory(inventory)
                .withInfection(new InfectionCell(-100, 100), HALF);
        FrontierWorldStateCodec codec = new FrontierWorldStateCodec();
        byte[] encoded = codec.encode(source);
        assertEquals(source, codec.decode(encoded));
        assertEquals(1, codec.decode(encoded).inventory().conflicts().size());
        byte[] legacy = encoded.clone();
        legacy[4] = 46;
        assertThrows(IllegalArgumentException.class, () -> codec.decode(legacy), "schema 46 has no resident-health tail and cannot be reinterpreted as v47");
        encoded[4] = 17;
        assertThrows(IllegalArgumentException.class, () -> codec.decode(encoded));

        Map<SubjectId, ActorLocation> missingActor = new LinkedHashMap<>(source.actorLocations());
        missingActor.remove(source.transportFleet().assets().keySet().iterator().next());
        assertThrows(IllegalArgumentException.class, () -> new FrontierWorldState(source.bootstrap(),
                missingActor, source.structureConditions(), source.infection(), source.inventory(), source.productionJobs(),
                source.physicalIntents(), source.physicalObservations(), source.sceneLeases(), source.hiveColony(),
                source.structureDamage(), source.physicalDeltas(), source.ambientLeases(), source.routeConstructions(),
                source.routeTopology(), source.strategicPlans(), source.humanPopulation(), source.companies(),
                source.resourceSites()));
    }


    @Test
    void pinnedCodecReusesOnlyItsVerifiedImmutableBootstrap() {
        FrontierBootstrap pinned = FrontierBootstrapper.create(new WorldId("frontier:pinned"), 1234L);
        FrontierWorldState ownState = FrontierWorldState.initial(pinned);
        FrontierWorldStateCodec codec = new FrontierWorldStateCodec(pinned);

        assertSame(pinned, codec.decode(codec.encode(ownState)).bootstrap());

        FrontierWorldState foreignState = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:foreign"), 1234L));
        byte[] foreignBytes = new FrontierWorldStateCodec().encode(foreignState);
        assertThrows(IllegalArgumentException.class, () -> codec.decode(foreignBytes));
        assertThrows(IllegalArgumentException.class, () -> codec.encode(foreignState));
    }

    @Test
    void genericCodecCachesOnlyTheExactImmutableBootstrapHeader() {
        FrontierWorldState own = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:generic-codec-cache"), 1234L));
        byte[] ownBytes = new FrontierWorldStateCodec().encode(own);
        FrontierWorldState first = new FrontierWorldStateCodec().decode(ownBytes);
        FrontierWorldState second = new FrontierWorldStateCodec().decode(ownBytes);
        assertSame(first.bootstrap(), second.bootstrap(), "repeated generic checkpoint reads reuse only immutable genesis");

        FrontierWorldState foreign = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:generic-codec-cache-foreign"), 1234L));
        FrontierWorldState restoredForeign = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(foreign));
        assertTrue(!first.bootstrap().equals(restoredForeign.bootstrap()), "a different world header cannot reuse another world's genesis");
    }


    @Test
    void dependentPhysicalLossesCommitAtomicallyOrLeaveTheWholeTopologyUntouched() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:atomic-dependent-loss"), 91L));
        SubjectId home = initial.bootstrap().settlements().getFirst().id();
        var raised = DeclaredRouteFixtures.raised(initial.bootstrap(), initial.routeTopology(), home);
        FrontierWorldState baseline = initial.withRouteTopology(initial.routeTopology()
                .replaceSettlementRoute(initial.bootstrap(), home, raised));
        var plan = FrontierGrayboxPlan.compile(baseline);
        GrayboxCell foundation = plan.cells().values().stream()
                .filter(cell -> cell.semanticPart() == GrayboxSemanticPart.ROUTE_FOUNDATION)
                .filter(cell -> Optional.ofNullable(plan.cells().get(cell.position().offset(0, 1, 0)))
                        .filter(above -> above.semanticPart() == GrayboxSemanticPart.ROUTE_SURFACE).isPresent())
                .findFirst().orElseThrow();
        BlockPosition deckPosition = new BlockPosition(foundation.position().x(), foundation.position().y() + 1, foundation.position().z());
        GrayboxCell deck = plan.cells().get(deckPosition);
        assertEquals(GrayboxSemanticPart.ROUTE_SURFACE, deck.semanticPart());
        PhysicalDelta foundationLoss = new PhysicalDelta(foundation.position(), PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), java.util.Optional.of(GrayboxSemanticPart.ROUTE_FOUNDATION), "player:test");
        PhysicalDelta deckLoss = new PhysicalDelta(deckPosition, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), java.util.Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test:survival-after");

        assertThrows(IllegalArgumentException.class, () -> FrontierWorldPhysicalDeltaSupport.recordAll(baseline, List.of(foundationLoss,
                new PhysicalDelta(new BlockPosition(0, 64, 0), PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                        java.util.Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), java.util.Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "forged"))));
        assertTrue(baseline.physicalDeltas().isEmpty(), "the first member cannot escape from a rejected atomic observation");

        FrontierWorldState changed = FrontierWorldPhysicalDeltaSupport.recordAll(baseline, List.of(foundationLoss, deckLoss));
        assertEquals(2, changed.physicalDeltas().size());
        assertTrue(!FrontierGrayboxPlan.compile(changed).cells().containsKey(foundation.position()));
        assertTrue(!FrontierGrayboxPlan.compile(changed).cells().containsKey(deckPosition));
        PhysicalDeltasObserved observed = new PhysicalDeltasObserved(List.of(foundationLoss, deckLoss));
        assertEquals(observed, FrontierWorldRuntimeDefinition.payloadCodecs().decode(observed.type(),
                FrontierWorldRuntimeDefinition.payloadCodecs().encode(observed)));
    }

    @Test
    void destroyedPublicAccessSillBecomesExactHallDamageRatherThanAnUnownedPathHole() {
        FrontierWorldState baseline = initial(); Settlement settlement = baseline.bootstrap().settlements().getFirst();
        SettlementStructure hall = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow();
        SettlementAccessPort port = SettlementAccessPort.forHall(hall);
        PhysicalDelta loss = new PhysicalDelta(port.assemblyFloor(), PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, hall.id())), java.util.Optional.of(GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE), "player:test");

        FrontierWorldState changed = baseline.recordPhysicalDelta(loss);

        assertEquals(StructureCondition.DAMAGED, changed.structureConditions().get(hall.id()));
        assertEquals(GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE, changed.structureDamage().get(hall.id()).cells().get(port.assemblyFloor()).semanticPart());
        assertEquals(null, FrontierGrayboxPlan.compile(changed).cells().get(port.assemblyFloor()));
        assertEquals(loss, changed.physicalDeltas().get(port.assemblyFloor()));
    }


    @Test
    void physicalIntentCannotReferenceAForeignCauseSubject() {
        FrontierWorldState state = initial();
        PhysicalIntent intent = new PhysicalIntent(new PhysicalIntentId("intent:production-foreign"), PhysicalIntentKind.PRODUCTION_TRANSFORMATION,
                PhysicalIntentStatus.PREPARED, new SubjectId("job:foreign"), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.production(new SubjectId("job:foreign"),
                        new SubjectId("item:foreign-input"), new SubjectId("item:foreign-output")),
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO), 0, PhysicalPostcondition.PRODUCTION_TRANSFORMED_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.PRODUCTION_WORK);

        assertThrows(IllegalArgumentException.class, () -> new FrontierWorldState(state.bootstrap(),
                state.actorLocations(), state.structureConditions(), state.infection(), state.inventory(), state.productionJobs(),
                Map.of(intent.id(), intent), state.physicalObservations(), state.sceneLeases(), state.hiveColony(),
                state.structureDamage(), state.physicalDeltas(), state.ambientLeases(), state.routeConstructions(),
                state.routeTopology(), state.strategicPlans(), state.humanPopulation(), state.companies(), state.resourceSites()));
    }




    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:state"), 1234L));
    }

    private static FrontierWorldState withActiveJobTask(FrontierWorldState state, SubjectId taskId, StrategicTaskKind kind) {
        boolean hiveGrowth = kind == StrategicTaskKind.GROW_HIVE_ORGANISM;
        SubjectId owner = hiveGrowth ? state.bootstrap().hive().id() : new SubjectId("settlement:1");
        SubjectId objectiveId = new SubjectId("objective:" + taskId.value().substring("task:".length()));
        StrategicObjective objective = new StrategicObjective(objectiveId, owner,
                hiveGrowth ? StrategicObjectiveKind.HIVE_GROW_ORGANISM : StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD,
                Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(taskId, objectiveId, owner, kind, Optional.empty(),
                hiveGrowth ? List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS)
                        : List.of(StrategicTaskRequirement.ACTIVE_PRODUCTION_FACILITY, StrategicTaskRequirement.AVAILABLE_PRODUCTION_INPUT),
                List.of(), StrategicTaskStatus.ACTIVE);
        return state.withStrategicPlans(state.strategicPlans().addObjective(objective).addTask(task));
    }

    /** Retained exact-consumption recovery coverage uses a local synthetic stack, never bootstrap biomass. */
    private static FrontierWorldState withLegacyExactBiomass(FrontierWorldState state) {
        SubjectId hive = state.bootstrap().hive().id(), store = new SubjectId("container:hive-east-store");
        FungibleResourceLedger resources = state.inventory().fungibleResources().destroy(new SubjectId("custody:container-hive-east-store"),
                Map.of(new SubjectId("lot:bootstrap-hive-biomass"), 64), Map.of());
        SubjectId item = new SubjectId("item:bootstrap-hive-biomass");
        ExactItemStack biomass = new ExactItemStack(item, hive, "minecraft:rotten_flesh", 64,
                new InventoryCustody.ContainerSlot(store, 0));
        return state.withInventory(state.inventory().withFungibleResources(resources).store(biomass));
    }

    private static List<BlockPosition> adjacentSegment(BlockPosition from, BlockPosition to) {
        java.util.ArrayList<BlockPosition> cells = new java.util.ArrayList<>();
        int stepX = Integer.compare(to.x(), from.x()), stepZ = Integer.compare(to.z(), from.z());
        for (int x = from.x(), z = from.z();; x += stepX, z += stepZ) {
            cells.add(new BlockPosition(x, from.y(), z));
            if (x == to.x() && z == to.z()) return List.copyOf(cells);
        }
    }

    private static TraversalTopology topology(List<BlockPosition> corridor) {
        return TraversalTopology.corridor(new TraversalTopologyId("topology:world-state-test:" + corridor.hashCode()), 1L,
                FrontierRouteNetwork.OWNER, TraversalKind.PEDESTRIAN, java.util.Set.of(TraversalCapability.PEDESTRIAN),
                corridor.stream().map(SurfaceAnchor::new).toList());
    }
    private static void physicalReferences(FrontierWorldState state, ExactInventory inventory) {
        PhysicalIntentReferenceValidation.validate(state.bootstrap(), state.actorLocations(), state.actorLocations().keySet(),
                FrontierWorldStateSupport.structureIds(state.bootstrap()), FrontierWorldStateSupport.settlementIds(state.bootstrap()),
                state.physicalIntents(), inventory, state.hiveColony(), state.humanPopulation(), state.productionJobs(),
                state.serviceWorks(), state.strategicPlans(), state.routeConstructions(), state.routeMaintenances(), state.resourceSites());
    }

}
