package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierGrayboxPlanTest {
    @Test
    void activeEngineeringWorksiteHasExactTemporaryFloorsAndTheirLossConflictsOnlyThatProject() {
        FrontierWorldState state = FrontierV3FixtureCatalog.engineeringWorksiteConfiguration(
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:graybox-worksite-staging"), 41L).initialState();
        RouteConstruction project = state.routeConstructions().values().stream().findFirst().orElseThrow();
        java.util.List<BlockPosition> staging = EngineeringWorksite.activeStagingCells(state.bootstrap(), state.routeTopology(), project);
        assertEquals(project.team().orElseThrow().memberIds().size(), staging.size(),
                "the complete exact crew must receive one canonical temporary floor each");
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);
        staging.forEach(position -> assertEquals(new GrayboxCell(position, project.id(), GrayboxMaterial.WORKSITE,
                GrayboxSemanticPart.WORKSITE_STAGING), plan.cells().get(position),
                "temporary support must remain distinct from both a route and a completed building"));

        BlockPosition broken = staging.getFirst();
        FrontierWorldState conflicted = state.recordPhysicalDelta(new PhysicalDelta(broken, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(project.id()), java.util.Optional.of(GrayboxSemanticPart.WORKSITE_STAGING), "player:test"));
        assertEquals(RouteConstructionStatus.CONFLICT, conflicted.routeConstructions().get(project.id()).status(),
                "breaking the project-owned floor must be an immediate canonical construction conflict, never a silent rebuild");
        assertEquals(null, FrontierGrayboxPlan.compile(conflicted).cells().get(broken),
                "a broken temporary floor must not remain in desired-state materialization after that conflict");
        assertEquals(conflicted, new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec().decode(
                new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec().encode(conflicted)),
                "the exact staging loss and its project conflict must survive recovery");
    }

    @Test
    void fullBootstrapCompilesAStableAttributablePlan() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan first = FrontierGrayboxPlan.compile(state);
        FrontierGrayboxPlan second = FrontierGrayboxPlan.compile(state);

        assertEquals(first.cells(), second.cells());
        assertTrue(first.cells().size() > 10_000);
        assertTrue(first.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("structure:1-depot")
                && cell.material() == GrayboxMaterial.DEPOT));
        assertTrue(first.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("organ:west-ganglion")
                && cell.semanticPart() == GrayboxSemanticPart.HIVE_TISSUE));
        assertTrue(first.cells().values().stream().anyMatch(cell -> cell.material() == GrayboxMaterial.ROUTE));
        state.bootstrap().hive().organs().stream().filter(organ -> organ.kind() == HiveOrganKind.GANGLION).forEach(ganglion -> {
            for (int y = 1; y <= 2; y++) {
                assertEquals(null, first.cells().get(ganglion.anchor().offset(2, y, 0)), "Ganglion east throat is a real semantic opening");
                assertEquals(null, first.cells().get(ganglion.anchor().offset(-2, y, 0)), "Ganglion west throat is a real semantic opening");
                assertEquals(null, first.cells().get(ganglion.anchor().offset(0, y, 2)), "Ganglion south throat is a real semantic opening");
                assertEquals(null, first.cells().get(ganglion.anchor().offset(0, y, -2)), "Ganglion north throat is a real semantic opening");
            }
        });
        assertEquals(state.infection(), first.infection());
    }

    @Test
    void structuralInputIgnoresActorMotionButInvalidatesOnSilhouetteChange() {
        FrontierWorldState state = initial();
        var actor = state.humanPopulation().residentIds().stream().sorted().findFirst().orElseThrow();
        FrontierWorldState moved = state.withActorBody(actor, state.actorLocations().get(actor).body().offset(1, 0, 0));
        FrontierWorldState damaged = state.withStructureCondition(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:1-workshop"),
                StructureCondition.DAMAGED);

        assertEquals(FrontierGrayboxPlan.structuralInput(state), FrontierGrayboxPlan.structuralInput(moved),
                "actor-only canonical revisions must retain the same structural projection");
        assertFalse(FrontierGrayboxPlan.structuralInput(state).equals(FrontierGrayboxPlan.structuralInput(damaged)),
                "a visible structural condition change must rebuild the projection");
    }

    @Test
    void physicalLossIsAnExactDynamicMaskOverTheRetainedStructuralBaseline() {
        FrontierWorldState state = initial();
        GrayboxCell lost = FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.ownerId().value().equals("organ:west-ganglion")).findFirst().orElseThrow();
        BlockPosition broken = lost.position();
        FrontierWorldState afterLoss = state.recordPhysicalDelta(new PhysicalDelta(broken, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(lost.ownerId()), java.util.Optional.of(lost.semanticPart()), "player:test"));

        assertEquals(FrontierGrayboxPlan.structuralInput(state), FrontierGrayboxPlan.structuralInput(afterLoss),
                "one exact observed loss must not invalidate the immutable world-wide structural baseline");
        assertEquals(FrontierGrayboxPlan.compileStructuralBaseline(state).cells(), FrontierGrayboxPlan.compileStructuralBaseline(afterLoss).cells(),
                "the cached baseline retains only geometry; the canonical loss is applied as a per-cell projection mask");
        assertEquals(null, FrontierGrayboxPlan.compile(afterLoss).cells().get(broken),
                "the player-facing desired projection still excludes the exact lost cell");
    }

    @Test
    void settlementProviderQueryMatchesTheCanonicalPlanAcrossLossAndStructureChanges() {
        FrontierWorldState state = initial();
        Settlement settlement = state.bootstrap().settlements().getFirst();
        SettlementResidentIngressPlan.Plan ingress = SettlementResidentIngressPlan.compile(state.bootstrap().bounds(),
                state.bootstrap().terrain(), settlement, state.bootstrap().ruleset().facilityCapacity().intactHousingBeds());
        java.util.Set<BlockPosition> requested = new java.util.LinkedHashSet<>();
        ingress.perimeterSurfaces().forEach(surface -> {
            requested.add(surface.support()); requested.add(surface.support().offset(0, 1, 0)); requested.add(surface.support().offset(0, 2, 0));
        });
        SettlementStructure hall = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow();
        BlockPosition hallRoof = hall.anchor().offset(0, 5, 0);
        requested.add(hallRoof); requested.add(hall.anchor().offset(0, 2, 0));

        assertEquals(canonicalCells(state, requested), FrontierGrayboxPlan.localSettlementCells(state, settlement, requested),
                "the bounded support/headroom query must preserve the canonical plan's cells and air openings");

        BlockPosition lostPosition = ingress.perimeterSurfaces().iterator().next().support();
        GrayboxCell lost = FrontierGrayboxPlan.compile(state).cells().get(lostPosition);
        FrontierWorldState afterLoss = state.recordPhysicalDelta(new PhysicalDelta(lostPosition, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(lost.ownerId()), java.util.Optional.of(lost.semanticPart()), "test:local-provider-loss"));
        assertEquals(canonicalCells(afterLoss, requested), FrontierGrayboxPlan.localSettlementCells(afterLoss, settlement, requested),
                "one current local loss removes exactly its support and cannot leave stale provider authority");

        FrontierWorldState damaged = state.withStructureCondition(hall.id(), StructureCondition.DAMAGED);
        assertEquals(canonicalCells(damaged, requested), FrontierGrayboxPlan.localSettlementCells(damaged, settlement, requested),
                "a relevant structure condition replacement must use the same current local geometry as the full plan");

        io.farfrontier.palemirror.frontier.v3.api.SubjectId unrelatedActor = state.humanPopulation().residentIds().stream().sorted().findFirst().orElseThrow();
        FrontierWorldState moved = state.withActorBody(unrelatedActor, state.actorLocations().get(unrelatedActor).body().offset(1, 0, 0));
        assertEquals(FrontierGrayboxPlan.localSettlementCells(state, settlement, requested),
                FrontierGrayboxPlan.localSettlementCells(moved, settlement, requested),
                "an unrelated immutable-state replacement cannot change local provider authority");
    }

    @Test
    void settlementProviderRetainsRouteDeckPrecedenceAtAGradedOverlap() {
        FrontierWorldState initial = initial();
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        java.util.List<BlockPosition> baseline = FrontierRouteNetwork.supplyWaypoints(initial.bootstrap(), settlement.id());
        java.util.List<BlockPosition> raised = new java.util.ArrayList<>();
        raised.add(baseline.getFirst()); raised.add(baseline.getFirst().offset(0, 2, 8)); raised.addAll(baseline.subList(1, baseline.size()));
        FrontierWorldState state = initial.withRouteTopology(RouteTopology.initial().replaceSupplyRoute(initial.bootstrap(), settlement.id(), raised));
        java.util.Map<BlockPosition, GrayboxCell> full = FrontierGrayboxPlan.compile(state).cells();
        java.util.Map<String, java.util.List<BlockPosition>> byColumn = full.values().stream()
                .filter(cell -> cell.semanticPart() == GrayboxSemanticPart.ROUTE_SURFACE)
                .map(GrayboxCell::position).collect(java.util.stream.Collectors.groupingBy(position -> position.x() + ":" + position.z()));
        java.util.List<BlockPosition> decks = byColumn.values().stream().filter(positions -> positions.size() > 1).findFirst().orElseThrow();
        BlockPosition lower = decks.stream().min(java.util.Comparator.comparingInt(BlockPosition::y)).orElseThrow();
        java.util.Set<BlockPosition> requested = java.util.Set.of(lower, lower.offset(0, 1, 0), lower.offset(0, 2, 0));

        java.util.Map<BlockPosition, GrayboxCell> local = FrontierGrayboxPlan.localSettlementCells(state, settlement, requested);
        assertEquals(canonicalCells(state, requested), local,
                "a lower route deck remains a route surface while an overlapping upper deck still occupies its headroom");
        assertTrue(local.containsKey(lower.offset(0, 1, 0)) || local.containsKey(lower.offset(0, 2, 0)),
                "the lower support cannot bypass the upper route deck by being mistaken for foundation or clear headroom");
    }

    private static java.util.Map<BlockPosition, GrayboxCell> canonicalCells(FrontierWorldState state, java.util.Set<BlockPosition> requested) {
        java.util.Map<BlockPosition, GrayboxCell> canonical = new java.util.LinkedHashMap<>();
        java.util.Map<BlockPosition, GrayboxCell> fullPlan = FrontierGrayboxPlan.compile(state).cells();
        requested.forEach(position -> {
            GrayboxCell cell = fullPlan.get(position);
            if (cell != null) canonical.put(position, cell);
        });
        return java.util.Map.copyOf(canonical);
    }

    @Test
    void localObjectCellIndexMatchesTheFullPlanForEveryBuildingAndHiveOrgan() {
        FrontierWorldState state = initial();
        GrayboxCell lost = FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.ownerId().value().startsWith("organ:")).findFirst().orElseThrow();
        state = state.recordPhysicalDelta(new PhysicalDelta(lost.position(), PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                java.util.Optional.of(lost.ownerId()), java.util.Optional.of(lost.semanticPart()), "test:object-index-loss"));

        java.util.Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, java.util.Set<BlockPosition>> expected = new java.util.LinkedHashMap<>();
        FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.ownerId().value().startsWith("structure:") || cell.ownerId().value().startsWith("organ:"))
                .forEach(cell -> expected.computeIfAbsent(cell.ownerId(), ignored -> new java.util.LinkedHashSet<>()).add(cell.position()));
        java.util.Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, java.util.Set<BlockPosition>> immutable = new java.util.LinkedHashMap<>();
        expected.forEach((owner, positions) -> immutable.put(owner, java.util.Set.copyOf(positions)));

        assertEquals(java.util.Map.copyOf(immutable), FrontierGrayboxPlan.currentObjectCellsByOwner(state),
                "local board contamination must retain exact object geometry and aftermath without rebuilding the route network");
    }

    @Test
    void destroyedStructureHasNoDesiredCellsButOtherOwnersRemain() {
        FrontierWorldState state = initial().withStructureCondition(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("structure:1-workshop"), StructureCondition.DESTROYED);
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        assertFalse(plan.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("structure:1-workshop")));
        assertTrue(plan.cells().values().stream().anyMatch(cell -> cell.ownerId().value().equals("structure:1-hall")));
    }

    @Test
    void cargoOperationUsesTheSameRouteNetworkAsTheVisibleCorridor() {
        FrontierWorldState state = initial();
        var waypoints = FrontierRouteNetwork.supplyWaypoints(state.bootstrap(), state.bootstrap().settlements().getFirst().id());
        var plan = FrontierGrayboxPlan.compile(state);

        assertTrue(waypoints.stream().skip(1).allMatch(position -> plan.cells().containsKey(position)));
        assertTrue(waypoints.stream().skip(1).allMatch(position -> plan.cells().get(position).ownerId().equals(FrontierRouteNetwork.OWNER)));
    }

    @Test
    void everyHallCompilesOneAuditablePublicAccessPortWithARealTwoBodyThroat() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure hall = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow();
            SettlementAccessPort port = SettlementAccessPort.forHall(hall);
            assertEquals(new GrayboxCell(port.assemblyFloor(), hall.id(), GrayboxMaterial.HALL, GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE),
                    plan.cells().get(port.assemblyFloor()), "public assembly sill must retain exact Hall provenance");
            assertEquals(new GrayboxCell(port.routeFloor(), FrontierRouteNetwork.OWNER, GrayboxMaterial.ROUTE, GrayboxSemanticPart.ROUTE_SURFACE),
                    plan.cells().get(port.routeFloor()), "public assembly sill must join the route graph at its exact route cell");
            assertEquals(new GrayboxCell(port.assemblyFloor(), hall.id(), GrayboxMaterial.HALL, GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE),
                    plan.cells().get(port.assemblyFloor()), "Hall-owned sill must win the declared public-route seam");
            port.throatAirCells().forEach(position -> assertEquals(null, plan.cells().get(position),
                    "Hall throat must retain two body-clear cells: " + hall.id()));
            assertEquals(FrontierGrayboxPlan.intactStructureCell(state.bootstrap().terrain(), hall, port.assemblyFloor()), plan.cells().get(port.assemblyFloor()));
        });
    }

    @Test
    void activeConvoyFormationAndCargoHaveExactPlannedSupportAcrossTheWholeCarriageway() {
        FrontierWorldState state = FrontierDevelopmentScenarios.routeSceneReturnFixture(
                new io.farfrontier.palemirror.frontier.v3.api.WorldId("frontier:carriageway-support"), 91L).state();
        RouteOperation operation = state.operations().get(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("operation:supply-1-2"));
        OperationTravel travel = operation.activeTravel().orElseThrow();
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        travel.formation().forEach((actor, body) -> org.junit.jupiter.api.Assertions.assertNotNull(
                plan.cells().get(body.supportingSurface().support()),
                () -> "active convoy body must have a compiled exact support: " + actor));
        org.junit.jupiter.api.Assertions.assertNotNull(plan.cells().get(travel.cargoAnchor().surface().support()),
                "active convoy cargo must have a compiled exact support");
    }

    @Test
    void everyInfirmaryCompilesAnOpenTreatmentPortAndReachableBoundedCareFormation() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure infirmary = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.INFIRMARY).findFirst().orElseThrow();
            SettlementInfirmaryTreatmentPort port = SettlementInfirmaryTreatmentPort.forInfirmary(infirmary);
            port.ownedAccessSurfaces().forEach(surface -> assertEquals(new GrayboxCell(surface.support(), infirmary.id(), GrayboxMaterial.INFIRMARY, GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE),
                    plan.cells().get(surface.support()), "treatment access walk must retain exact infirmary provenance"));
            port.throatAirCells().forEach(position -> assertEquals(null, plan.cells().get(position),
                    "infirmary throat must retain two body-clear cells: " + infirmary.id()));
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
                assertEquals(new GrayboxCell(floor.support(), infirmary.id(), GrayboxMaterial.INFIRMARY, GrayboxSemanticPart.FOUNDATION), plan.cells().get(floor.support()),
                        "treatment position must be a retained infirmary floor: " + infirmary.id());
                assertEquals(null, plan.cells().get(floor.support().offset(0, 1, 0)), "treatment body clearance must stay open: " + infirmary.id());
                assertEquals(null, plan.cells().get(floor.support().offset(0, 2, 0)), "treatment head clearance must stay open: " + infirmary.id());
            }
        });
    }

    @Test
    void everyBootstrapContainerHasOnePlannedProvenanceSupportSocket() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.inventory().surfaces().values().forEach(surface -> {
            GrayboxCell support = FrontierContainerSocketPlan.support(state, surface).orElseThrow();
            assertEquals(support, plan.cells().get(support.position()), "socket must be part of the immutable graybox plan: " + surface.containerId());
            assertEquals(null, plan.cells().get(surface.position()),
                    "the exact chest body cell must remain clear of the structural plan: " + surface.containerId());
        });
    }

    @Test
    void everyDepotHasAVisibleWalkableServicePortRatherThanAnInteriorRemoteChestSocket() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure depot = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.DEPOT).findFirst().orElseThrow();
            SettlementDepotServicePort port = SettlementDepotServicePort.forDepot(depot);
            assertEquals(port.containerPosition(), state.inventory().surfaces().get(FrontierWorldState.depotId(settlement.id())).position(),
                    "the exact depot chest must use its semantic service socket");
            port.ownedAccessSurfaces().forEach(surface -> assertEquals(new GrayboxCell(surface.support(), depot.id(), GrayboxMaterial.DEPOT,
                    GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE), plan.cells().get(surface.support()),
                    "the depot service floor must retain depot provenance"));
            port.throatAirCells().forEach(cell -> assertEquals(null, plan.cells().get(cell),
                    "the depot service doorway must retain two-body headroom"));
            port.stations().forEach(station -> {
                assertEquals(null, plan.cells().get(station.support().offset(0, 1, 0)), "service station feet cell must stay clear");
                assertEquals(null, plan.cells().get(station.support().offset(0, 2, 0)), "service station head cell must stay clear");
            });
        });
    }

    @Test
    void everyWorkshopHasAVisibleWalkableTwoStationWorkPort() {
        FrontierWorldState state = initial(); FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            SettlementStructure workshop = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.WORKSHOP).findFirst().orElseThrow();
            SettlementWorkshopServicePort port = SettlementWorkshopServicePort.forWorkshop(workshop);
            port.ownedAccessSurfaces().forEach(surface -> assertEquals(new GrayboxCell(surface.support(), workshop.id(), GrayboxMaterial.WORKSHOP,
                    GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE), plan.cells().get(surface.support()),
                    "the workshop approach must retain exact workshop provenance"));
            assertEquals(6, port.throatAirCells().size(),
                    "a graybox workshop needs a three-wide, two-high loading portal so the active worker is readable from its public approach");
            port.throatAirCells().forEach(position -> assertEquals(null, plan.cells().get(position),
                    "the workshop loading portal must retain body-clear cells: " + workshop.id()));
            assertEquals(2, port.topologyPort().stations().size(), "work must retain separate input and processing stations");
            assertEquals(new GrayboxCell(port.inputStation().support(), workshop.id(), GrayboxMaterial.WORKSHOP_INPUT,
                            GrayboxSemanticPart.WORKSHOP_INPUT_STATION), plan.cells().get(port.inputStation().support()),
                    "the material hand-off surface must be a color-distinct, workshop-owned graybox tile");
            assertEquals(new GrayboxCell(port.workStation().support(), workshop.id(), GrayboxMaterial.WORKSHOP_PROCESS,
                            GrayboxSemanticPart.WORKSHOP_PROCESS_STATION), plan.cells().get(port.workStation().support()),
                    "the active processing surface must be a color-distinct, workshop-owned graybox tile");
            port.topologyPort().stations().forEach(station -> {
                assertEquals(null, plan.cells().get(station.support().offset(0, 1, 0)), "work station feet cell must stay clear");
                assertEquals(null, plan.cells().get(station.support().offset(0, 2, 0)), "work station head cell must stay clear");
            });
        });
    }

    @Test
    void exactOrganCellCountMatchesTheMaterializedSemanticGeometry() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().hive().organs().forEach(organ -> assertEquals(
                plan.cells().values().stream().filter(cell -> cell.ownerId().equals(organ.id())).count(),
                FrontierGrayboxPlan.intactOrganCellCount(organ),
                "operational damage threshold must count the exact compiled organ geometry: " + organ.id()));
    }

    @Test
    void everyBootstrapResidentUsesOneClearDeterministicStreetOrPerimeterSlot() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().settlements().forEach(settlement -> {
            java.util.Set<BlockPosition> positions = new java.util.HashSet<>();
            settlement.residents().forEach(resident -> {
                BodyPosition body = state.actorLocations().get(resident.id()).body();
                BlockPosition position = new BlockPosition(body.x(), body.y(), body.z());
                assertTrue(positions.add(position), "resident slots must not overlap: " + resident.id());
                GrayboxCell foot = plan.cells().get(position);
                assertTrue(foot == null || foot.semanticPart() == GrayboxSemanticPart.ROUTE_SURFACE,
                        "resident foot cell may use a route surface but must stay outside structure geometry: " + resident.id());
                assertEquals(null, plan.cells().get(position.offset(0, 1, 0)), "resident body clearance must stay outside graybox geometry: " + resident.id());
                assertEquals(null, plan.cells().get(position.offset(0, 2, 0)), "resident head clearance must stay outside graybox geometry: " + resident.id());
            });
        });
    }

    @Test
    void everyBootstrapBioformUsesOneClearDeterministicHivePerimeterSlot() {
        FrontierWorldState state = initial();
        FrontierGrayboxPlan plan = FrontierGrayboxPlan.compile(state);

        state.bootstrap().hive().bioforms().forEach(bioform -> {
            BodyPosition body = state.actorLocations().get(bioform.id()).body();
            BlockPosition position = new BlockPosition(body.x(), body.y(), body.z());
            BioformLifecycle lifecycle = state.hiveColony().bioformLifecycles().get(bioform.id());
            if (lifecycle.phase().occupiesCocoon()) {
                HiveCocoonSlot slot = lifecycle.homeSlot().orElseThrow();
                HiveOrgan hibernaculum = state.bootstrap().hive().organs().stream().filter(organ -> organ.id().equals(slot.hibernaculumId())).findFirst().orElseThrow();
                BlockPosition cocoon = HiveCocoonPlan.cocoonCell(hibernaculum, slot);
                assertEquals(new SurfaceAnchor(cocoon), body.supportingSurface(), "dormant bioform remains at its exact owned cocoon");
                assertEquals(bioform.id(), plan.cells().get(cocoon).ownerId(), "cocoon block is owned by its exact occupant");
                assertEquals(GrayboxSemanticPart.COCOON, plan.cells().get(cocoon).semanticPart());
                assertEquals(GrayboxMaterial.HIVE_COCOON, plan.cells().get(cocoon).material(), "living cocoon must contrast with its cyan hibernaculum tray");
                assertEquals(GrayboxMaterial.HIVE_COCOON,
                        FrontierGrayboxPlan.intactSemanticCell(state.bootstrap(), state.hiveColony(), bioform.id(), cocoon).material(),
                        "physical-loss baseline must use the same exact cocoon palette as projection");
                assertEquals(null, plan.cells().get(cocoon.offset(0, 1, 0)), "an individual cocoon must stay open to normal player interaction");
                return;
            }
            GrayboxCell foot = plan.cells().get(position);
            assertTrue(foot == null || foot.semanticPart() == GrayboxSemanticPart.ROUTE_SURFACE,
                    "bioform foot cell must stay outside hive organ geometry: " + bioform.id());
            assertEquals(null, plan.cells().get(position.offset(0, 1, 0)),
                    "bioform body clearance must stay outside hive organ geometry: " + bioform.id());
            assertEquals(null, plan.cells().get(position.offset(0, 2, 0)),
                    "active bioform head clearance must stay outside hive organ geometry: " + bioform.id());
        });
    }

    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:graybox-plan"), 1234L));
    }
}
