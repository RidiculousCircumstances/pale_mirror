package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierGrayboxPlanTest {

    @Test void toolProfileKeepsEveryForgeOffTheSharedRoadAndOtherBuildings() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:tool-graybox-layout"), 41L, FrontierRulesets.toolGraybox());
        var state = FrontierWorldState.initial(bootstrap);
        var plan = FrontierGrayboxPlan.compileStableStructuralBaseline(state);
        for (var settlement : bootstrap.settlements()) {
            var forge = settlement.structures().stream().filter(s -> s.kind() == StructureKind.FORGE).findFirst().orElseThrow();
            for (var support : SettlementStructureFootprint.supportSurfaces(forge))
                assertEquals(forge.id(), plan.cells().get(support.support()).semanticTarget().subjectId());
        }
    }
    @Test void generationUsesTheSameInitialSettlementCellsButNoRuntimeWorkOrHiveOverlay() {
        var state = initial();
        var generated = FrontierGrayboxPlan.compileInitialSettlementFabric(state.bootstrap()).cells();
        var runtime = FrontierGrayboxPlan.compileStableStructuralBaseline(state).cells();
        assertTrue(generated.size() > 1000);
        var structural = new java.util.LinkedHashMap<>(generated);
        var declaredMachines = new java.util.HashSet<BlockPosition>();
        for (var container : state.inventory().containers().values()) {
            if (container.productionStation().isEmpty()) continue;
            var station = container.productionStation().orElseThrow();
            var position = state.inventory().surfaces().get(container.id()).position();
            assertTrue(declaredMachines.add(position), "initial machine positions must be exclusive");
            var equipment = state.bootstrap().ruleset().production().requireEquipment(station.equipmentType());
            assertEquals(new GrayboxCell(position,
                    new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, station.facilityId()),
                    new StructureMaterial.Authored(ProductionEquipment.installation(station.equipmentType(), station.facing()),
                            equipment.portableItemKind()), GrayboxSemanticPart.INSTALLED_EQUIPMENT), generated.get(position));
            var prior = runtime.get(position);
            assertTrue(prior == null || (prior.ownerId().equals(station.facilityId()) && prior.material().emptySpace()),
                    "equipment can only replace its own structural clearance");
            if (prior == null) structural.remove(position); else structural.put(position, prior);
        }
        assertFalse(declaredMachines.isEmpty());
        var targets = java.util.Set.of(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE,
                PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK);
        generated.values().forEach(cell -> assertTrue(targets.contains(cell.semanticTarget().kind())));
        var runtimeStructures = new java.util.LinkedHashMap<BlockPosition, GrayboxCell>();
        runtime.forEach((position, cell) -> {
            if (targets.contains(cell.semanticTarget().kind())) runtimeStructures.put(position, cell);
        });
        assertEquals(runtimeStructures, structural, "all non-machine fabric must exactly match the structural baseline");
    }

    @Test
    void fullBootstrapCompilesAStableAttributablePlan() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan first = FrontierGrayboxPlan.compile(state);
        FrontierGrayboxPlan second = FrontierGrayboxPlan.compile(state);

        assertEquals(first.cells(), second.cells());
        assertTrue(first.cells().size() > 10_000);
        assertTrue(first.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("structure:1-depot")
                && cell.material() instanceof StructureMaterial.Authored));
        assertTrue(first.cells().values().stream().anyMatch(cell -> cell.material() == GrayboxMaterial.ROUTE));
        assertEquals(state.infection(), first.infection());
    }



    @Test
    void physicalLossIsAnExactDynamicMaskOverTheRetainedStructuralBaseline() {
        FrontierWorldState state = initial();
        GrayboxCell lost = FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.semanticTarget().kind() == PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE
                        && !cell.material().emptySpace()).findFirst().orElseThrow();
        BlockPosition broken = lost.position();
        FrontierWorldState afterLoss = state.recordPhysicalDelta(new PhysicalDelta(broken, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(lost.semanticTarget()), java.util.Optional.of(lost.semanticPart()), "player:test"));

        assertEquals(FrontierGrayboxPlan.compileStructuralBaseline(state).cells(), FrontierGrayboxPlan.compileStructuralBaseline(afterLoss).cells(),
                "the cached baseline retains only geometry; the canonical loss is applied as a per-cell projection mask");
        assertEquals(null, FrontierGrayboxPlan.compile(afterLoss).cells().get(broken),
                "the player-facing desired projection still excludes the exact lost cell");
    }


    @Test
    void aggregateConditionDoesNotEraseSurvivingFabricOrOtherOwners() {
        FrontierWorldState state = initial().withStructureCondition(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:1-workshop"), StructureCondition.DESTROYED);
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        assertTrue(plan.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("structure:1-workshop")),
                "only exact confirmed losses remove cells; an aggregate label does not demolish the fabric");
        assertTrue(plan.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("structure:1-hall")));
    }

    @Test
    void cargoOperationUsesTheSameRouteNetworkAsTheVisibleCorridor() {
        FrontierWorldState state = initial();
        var waypoints = FrontierRouteNetwork.settlementWaypoints(state.bootstrap(), state.bootstrap().settlements().getFirst().id());
        var plan = FrontierGrayboxPlan.compile(state);

        assertTrue(waypoints.stream().skip(1).allMatch(position -> plan.cells().containsKey(position)));
        assertTrue(waypoints.stream().skip(1).allMatch(position -> java.util.Set.of(
                PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE,
                PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE).contains(plan.cells().get(position).semanticTarget().kind())));
        assertTrue(waypoints.stream().anyMatch(p -> FrontierRouteNetwork.isSurfaceCell(state.bootstrap(), state.routeTopology(), p)));
    }

    @Test
    void everyHallCompilesOneAuditablePublicAccessPortWithARealTwoBodyThroat() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure hall = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow();
            SettlementAccessPort port = SettlementAccessPort.forHall(hall);
            assertAuthoredContact(state, plan, hall, port.assemblySurface());
            assertTrue(settlement.layout().paving().contains(port.routeFloor()));
            assertNotNull(plan.cells().get(port.routeFloor()), "Hall frontage joins the retained street graph");
            assertAuthoredContact(state, plan, hall, port.topologyPort().thresholdSurface());
            assertEquals(FrontierGrayboxPlan.intactStructureCell(state.bootstrap().terrain(), hall, port.assemblyFloor()), plan.cells().get(port.assemblyFloor()));
        });
    }


    @Test
    void everyInfirmaryCompilesAnOpenTreatmentPortAndReachableBoundedCareFormation() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure infirmary = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.INFIRMARY).findFirst().orElseThrow();
            SettlementInfirmaryTreatmentPort port = SettlementInfirmaryTreatmentPort.forInfirmary(infirmary);
            var authored = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(infirmary).primaryEntrance();
            assertEquals(authored.exteriorApproach(), port.topologyPort().exteriorApproach(),
                    "the adapter must preserve every authored grade, including intermediate steps");
            assertEquals(authored.ingressSurfaces(), port.arrivalSurfaces());
            port.ownedAccessSurfaces().forEach(surface -> assertAuthoredContact(state, plan, infirmary, surface, false));
            assertAuthoredContact(state, plan, infirmary, port.throatSurface(), false);
            assertEquals(2, port.ingressSurfaces().size() - 1, "treatment ingress must retain two adjacent portal transitions");
            for (int index = 1; index < port.arrivalSurfaces().size(); index++) {
                SurfaceAnchor previous = port.arrivalSurfaces().get(index - 1), current = port.arrivalSurfaces().get(index);
                assertEquals(1, Math.abs(previous.x() - current.x()) + Math.abs(previous.z() - current.z()),
                        "treatment arrival must remain a contiguous semantic path: " + infirmary.id());
                assertTrue(Math.abs(previous.y() - current.y()) <= 1,
                        "treatment arrival may use only declared walkable grades: " + infirmary.id());
            }
            for (int ordinal = 0; ordinal < 3; ordinal++) {
                SurfaceAnchor floor = port.treatmentSurface(ordinal);
                assertAuthoredContact(state, plan, infirmary, floor);
            }
        });
    }


    @Test
    void everyDepotHasAVisibleWalkableServicePortRatherThanAnInteriorRemoteChestSocket() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure depot = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
            SettlementDepotServicePort port = SettlementDepotServicePort.forDepot(depot);
            var inventory = io.farfrontier.palemirror.frontier.v3.model.buildings.AuthoredStoragePlan.compile(state.bootstrap())
                    .stream().filter(entry -> entry.container().id().equals(FrontierWorldState.depotId(settlement.id())))
                    .findFirst().orElseThrow();
            assertEquals(inventory.surface(), state.inventory().surfaces().get(inventory.container().id()));
            var storage = (ShipmentEndpoint.Storage) inventory.container().storage().orElseThrow().endpoint();
            assertEquals(java.util.Optional.of(depot.id()), storage.facilityId());
            assertEquals(port.loadingSurface(), GoodsParticipantDeclarations.endpoint(settlement).station());
            port.ownedAccessSurfaces().forEach(surface -> assertAuthoredContact(state, plan, depot, surface, false));
            assertAuthoredContact(state, plan, depot, port.thresholdSurface(), false);
            port.stations().forEach(station -> {
                assertAuthoredContact(state, plan, depot, station);
                // A non-colliding torch may occupy a body cell. Clearance comes
                // from the common native-shape provider, not map-key absence.
            });
        });
    }


    @Test
    void everyBootstrapResidentUsesOneClearDeterministicStreetOrPerimeterSlot() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        var declarations = OwnedActorDeclaration.of(state.bootstrap());
        state.bootstrap().settlements().forEach(settlement -> {
            java.util.Set<BlockPosition> positions = new java.util.HashSet<>();
            settlement.residents().forEach(resident -> {
                var declaration = declarations.get(resident.id());
                BodyPosition body = declaration.initialLocation().body();
                BlockPosition position = new BlockPosition(body.x(), body.y(), body.z());
                assertTrue(positions.add(position), "resident slots must not overlap: " + resident.id());
                var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state)
                        .forProfile(declaration.initialLocation().navigationProfile());
                assertFalse(knowledge.geometry().blocked(SurfaceAnchor.at(body.x(), body.y() - 1, body.z())),
                        "declared resident body must fit its initial support: " + resident.id());
            });
        });
    }


    private static void assertAuthoredContact(FrontierWorldState state, FrontierGrayboxPlan plan,
            SettlementStructure structure, SurfaceAnchor surface) {
        assertAuthoredContact(state, plan, structure, surface, true);
    }

    private static void assertAuthoredContact(FrontierWorldState state, FrontierGrayboxPlan plan,
            SettlementStructure structure, SurfaceAnchor surface, boolean station) {
        var expected = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).blocks().get(surface.support());
        assertNotNull(expected, "a declared facility contact needs its exact authored support");
        assertEquals(expected, plan.cells().get(surface.support()));
        assertEquals(structure.id(), expected.ownerId());
        var knowledge = KnownPedestrianRouteKnowledge.forSettlement(state, structure.settlementId(), java.util.List.of(
                new KnownPedestrianRouteKnowledge.Passage(structure, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS)))
                .forProfile(io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        assertTrue(station ? knowledge.clearStation(surface) : !knowledge.geometry().blocked(surface),
                "native geometry must admit the declared station or transit contact: " + structure.id() + " " + surface);
    }

    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:graybox-plan"), 1234L));
    }
}
