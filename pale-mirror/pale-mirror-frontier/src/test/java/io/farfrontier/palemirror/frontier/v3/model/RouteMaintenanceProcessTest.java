package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.process.RouteMaintenanceProcess;
import io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess;
import io.farfrontier.palemirror.frontier.v3.process.EngineeringEquipmentProcess;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure admission regressions for the distinct in-place route-maintenance owner. */
class RouteMaintenanceProcessTest {
    @Test void routeLossClassificationRequiresTheNetworkAndItsPhysicalLayers() {
        var position = new BlockPosition(-4, 63, 9);
        for (var part : List.of(GrayboxSemanticPart.ROUTE_SURFACE, GrayboxSemanticPart.ROUTE_FOUNDATION)) {
            var target = new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER);
            assertTrue(new PhysicalDelta(position, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                    Optional.of(target), Optional.of(part), "fixture").isKnownRouteLoss());
            var foreign = new PhysicalDeltaSemanticTarget(target.kind(), new SubjectId("route:foreign"));
            assertFalse(new PhysicalDelta(position, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                    Optional.of(foreign), Optional.of(part), "fixture").isKnownRouteLoss());
            var differentKind = new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_CONSTRUCTION, target.subjectId());
            assertFalse(new PhysicalDelta(position, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                    Optional.of(differentKind), Optional.of(part), "fixture").isKnownRouteLoss());
        }
        var target = new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER);
        assertFalse(new PhysicalDelta(position, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(target), Optional.of(GrayboxSemanticPart.WORKSITE_STAGING), "fixture").isKnownRouteLoss());
        assertFalse(new PhysicalDelta(position, PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "fixture").isKnownRouteLoss());
        assertThrows(IllegalArgumentException.class, () -> new PhysicalDelta(position, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.empty(), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "fixture"));
    }

    @Test void routeMaterialSourceRequiresTheExactStackCountAndActiveSharedContainer() {
        var id = new SubjectId("item:route-source");
        var other = new SubjectId("container:other");
        var shared = FrontierRouteNetwork.MAINTENANCE_CONTAINER;
        var owner = FrontierRouteNetwork.OWNER;
        var containers = Map.of(shared, new ContainerRecord(shared, owner, 4), other, new ContainerRecord(other, owner, 4));
        var surfaces = Map.of(shared, new ContainerSurface(shared, new BlockPosition(0, 64, 0), ContainerSurfaceStatus.ACTIVE),
                other, new ContainerSurface(other, new BlockPosition(1, 64, 0), ContainerSurfaceStatus.ACTIVE));
        var empty = new ExactInventory(containers, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), surfaces);
        assertTrue(RouteMaterialSource.matches(empty, id, 0));
        assertFalse(RouteMaterialSource.matches(empty, id, 1));
        for (int slot : List.of(0, 2)) {
            var stock = empty.store(new ExactItemStack(id, owner, "minecraft:gray_concrete", 3,
                    new InventoryCustody.ContainerSlot(shared, slot)));
            assertTrue(RouteMaterialSource.matches(stock, id, 3));
            assertFalse(RouteMaterialSource.matches(stock, id, 2));
            assertFalse(RouteMaterialSource.matches(stock, id, 4));
            assertFalse(RouteMaterialSource.matches(stock, id, 0));
            assertFalse(RouteMaterialSource.matches(stock, new SubjectId("item:other"), 3));
            assertFalse(RouteMaterialSource.matches(stock.withSurfaceStatus(shared, ContainerSurfaceStatus.CONFLICT), id, 3));
        }
        var foreign = empty.store(new ExactItemStack(id, owner, "minecraft:gray_concrete", 3,
                new InventoryCustody.ContainerSlot(other, 0)));
        assertFalse(RouteMaterialSource.matches(foreign, id, 3));
    }

    @Test
    void runningMaterialPickupRecoversOnlyFromItsExactObservedSourcePostcondition() {
        FrontierWorldState initial = FrontierV3FixtureCatalog.routeMaintenanceColdSourceFairnessConfiguration(
                new WorldId("frontier:route-maintenance-running-material"), 41L).initialState();
        RouteMaintenance maintenance = initial.routeMaintenances().values().stream().filter(work -> work.cargoId().isEmpty()).findFirst().orElseThrow();
        PhysicalIntent prepared = initial.physicalIntents().values().stream().filter(intent -> intent.causeSubjectId().equals(maintenance.id()))
                .filter(intent -> intent.kind() == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.ROUTE_MAINTENANCE_MATERIAL_LOADING)
                .findFirst().orElseThrow();
        FrontierWorldState running = initial.transitionPhysicalIntent(prepared.id(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.RUNNING, Optional.empty());
        FrontierWorldState recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(running));
        PhysicalIntent recoveredIntent = recovered.physicalIntents().get(prepared.id());
        RouteMaintenanceMaterialLoadObservation observation = new RouteMaintenanceMaterialLoadObservation(
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId("observation:running-maintenance-material"), recoveredIntent.id(), maintenance.id(),
                maintenance.plannedCargoId(), prepared.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.SOURCE_ITEM), maintenance.plannedCargoItemId(), 0);

        RouteMaintenanceMaterialLoadObservation forgedSource = new RouteMaintenanceMaterialLoadObservation(
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId("observation:running-maintenance-forged-source"), recoveredIntent.id(), maintenance.id(),
                maintenance.plannedCargoId(), new SubjectId("item:foreign-source"), maintenance.plannedCargoItemId(), 0);
        assertThrows(IllegalArgumentException.class, () -> RouteMaintenanceStateSupport.confirm(recovered, recoveredIntent, forgedSource,
                new java.util.LinkedHashMap<>(recovered.physicalIntents())), "a recovered source receipt cannot adopt another chest stack");

        FrontierWorldState confirmed = RouteMaintenanceStateSupport.confirm(recovered, recoveredIntent, observation,
                new java.util.LinkedHashMap<>(recovered.physicalIntents()));
        FrontierWorldState loaded = RouteMaintenanceStateSupport.reduceMaterialLoaded(confirmed, FrontierRouteNetwork.OWNER,
                new RouteMaintenanceMaterialLoaded(maintenance.id(), new CargoBatch(maintenance.plannedCargoId(), FrontierRouteNetwork.OWNER,
                        List.of(maintenance.plannedCargoItemId()))));
        assertEquals(maintenance.plannedCargoId(), loaded.routeMaintenances().get(maintenance.id()).cargoId().orElseThrow());
        assertFalse(loaded.inventory().items().containsKey(prepared.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.SOURCE_ITEM)),
                "a recovered confirmed pickup consumes only the observed one-unit source");
        assertEquals(new InventoryCustody.Cargo(maintenance.plannedCargoId()), loaded.inventory().items().get(maintenance.plannedCargoItemId()).custody());

        FrontierWorldState conflicted = RouteMaintenanceStateSupport.conflict(recovered, recoveredIntent,
                new java.util.LinkedHashMap<>(recovered.physicalIntents()));
        assertEquals(RouteMaintenanceStatus.CONFLICT, conflicted.routeMaintenances().get(maintenance.id()).status());
        assertEquals(1, conflicted.inventory().items().get(prepared.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.SOURCE_ITEM)).count(),
                "a missing or altered recovered source never fabricates the cargo transfer");
        assertTrue(conflicted.routeMaintenances().get(maintenance.id()).cargoId().isEmpty());
    }

    @Test
    void runningRepairRecoversOnlyFromItsExactObservedTargetPostcondition() {
        FrontierWorldState initial = FrontierV3FixtureCatalog.routeMaintenanceColdSourceFairnessConfiguration(
                new WorldId("frontier:route-maintenance-running-repair"), 41L).initialState();
        RouteMaintenance maintenance = initial.routeMaintenances().values().stream().filter(work -> work.cargoId().isPresent()).findFirst().orElseThrow();
        PhysicalIntent prepared = RouteMaintenanceProcess.workIntent(maintenance, maintenance.plannedCargoId(), maintenance.plannedCargoItemId());
        FrontierWorldState running = RouteMaintenanceProcess.reducePrepared(initial, FrontierRouteNetwork.OWNER, prepared)
                .transitionPhysicalIntent(prepared.id(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus.RUNNING, Optional.empty());
        FrontierWorldState recovered = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(running));
        PhysicalIntent recoveredIntent = recovered.physicalIntents().get(prepared.id());
        RouteMaintenanceObservation observation = new RouteMaintenanceObservation(
                new io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId("observation:running-maintenance-repair"), recoveredIntent.id(), maintenance.id(),
                maintenance.plannedCargoItemId(), maintenance.repairCell());

        FrontierWorldState confirmed = RouteMaintenanceStateSupport.complete(recovered, recoveredIntent, observation,
                new java.util.LinkedHashMap<>(recovered.physicalIntents()));
        assertEquals(RouteMaintenanceStatus.READY, confirmed.routeMaintenances().get(maintenance.id()).status());
        assertFalse(confirmed.physicalDeltas().containsKey(maintenance.repairCell()),
                "only the matching recovered receipt may clear its exact route loss");
        assertTrue(initial.physicalDeltas().keySet().stream().filter(cell -> !cell.equals(maintenance.repairCell()))
                        .allMatch(confirmed.physicalDeltas()::containsKey),
                "one repair receipt never clears a different retained route loss");
        assertFalse(confirmed.inventory().cargo().containsKey(maintenance.plannedCargoId()),
                "the confirmed repair consumes its one exact cargo unit once");
        var nextCrew = EngineeringExecutionAuthority.assemblyCurrent(confirmed, confirmed.routeMaintenances().get(maintenance.id()));
        assertTrue(nextCrew.members().stream().allMatch(id -> id.generation() == EngineeringExecutionAuthority.current(recovered, maintenance)
                .members().stream().filter(previous -> previous.actorId().equals(id.actorId())).findFirst().orElseThrow().generation() + 1),
                "the same receipt atomically replaces work authority with the exact return preparation");
        assertEquals(recovered.actorLocations(), confirmed.actorLocations(), "cell completion cannot recreate or teleport the crew");
        SubjectId victim = maintenance.team().memberIds().getFirst();
        var casualtyLocations = new java.util.LinkedHashMap<>(recovered.actorLocations());
        var victimLocation = casualtyLocations.get(victim);
        casualtyLocations.put(victim, victimLocation.deadAt(victimLocation.body()));
        var casualty = recovered.withChanges(FrontierWorldStateUpdate.begin().actorLocations(casualtyLocations));
        var casualtySettled = RouteMaintenanceStateSupport.complete(casualty, recoveredIntent, observation,
                new java.util.LinkedHashMap<>(casualty.physicalIntents()));
        assertFalse(casualtySettled.inventory().cargo().containsKey(maintenance.plannedCargoId()),
                "an already-observed work effect still consumes its exact material after a crew casualty");
        assertEquals(casualty.actorExecutions(), casualtySettled.actorExecutions(),
                "settlement preserves the owner's death obligation instead of admitting a dead actor to a new journey");
        assertTrue(RouteMaintenanceProcess.planProgress(casualtySettled, RouteMaintenanceProcess.progress(
                casualtySettled.routeMaintenances().get(maintenance.id()), 500L)).isEmpty());

        FrontierWorldState conflicted = RouteMaintenanceStateSupport.conflict(recovered, recoveredIntent,
                new java.util.LinkedHashMap<>(recovered.physicalIntents()));
        assertEquals(RouteMaintenanceStatus.CONFLICT, conflicted.routeMaintenances().get(maintenance.id()).status());
        assertTrue(conflicted.physicalDeltas().containsKey(maintenance.repairCell()),
                "a missing or altered recovered target keeps the original route loss visible");
        assertTrue(conflicted.inventory().cargo().containsKey(maintenance.plannedCargoId()),
                "a missing or altered recovered target does not consume its cargo");
    }

    @Test
    void independentRouteLossesRetainDistinctTeamsAndAdvanceInDeterministicRotation() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-parallel"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId firstSettlement = bootstrap.settlements().get(0).id();
        SubjectId secondSettlement = bootstrap.settlements().get(1).id();
        List<BlockPosition> firstRoute = initial.routeTopology().settlementWaypoints(bootstrap, firstSettlement);
        List<BlockPosition> secondRoute = initial.routeTopology().settlementWaypoints(bootstrap, secondSettlement);
        BlockPosition firstLoss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), firstSettlement);
        BlockPosition secondLoss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), secondSettlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(firstLoss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:first"))
                .recordPhysicalDelta(new PhysicalDelta(secondLoss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                        Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:second"));

        RouteMaintenanceStarted first = started(RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)));
        FrontierWorldState oneRetained = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER, first);
        RouteMaintenanceStarted second = started(RouteMaintenanceProcess.plan(oneRetained, RouteMaintenanceProcess.scan(2, 200L)));
        assertFalse(first.maintenance().id().equals(second.maintenance().id()), "one retained COLD repair must not suppress a distinct observed loss");
        assertTrue(Set.copyOf(first.maintenance().team().memberIds()).stream().noneMatch(second.maintenance().team().memberIds()::contains),
                "parallel repairs retain disjoint exact people rather than cloning a crew");

        FrontierWorldState retained = RouteMaintenanceStateSupport.reduceStarted(oneRetained, FrontierRouteNetwork.OWNER, second);
        ExactInventory activeStores = retained.inventory();
        for (SubjectId home : retained.routeMaintenances().values().stream().map(RouteMaintenance::settlementId).distinct().toList()) {
            SubjectId depot = FrontierWorldState.depotId(home);
            activeStores = activeStores.withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED).withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE);
        }
        retained = retained.withInventory(activeStores);
        List<SubjectId> ordered = retained.routeMaintenances().keySet().stream().sorted().toList();
        RouteMaintenanceAssemblyStarted firstTurn = RouteMaintenanceProcess.plan(retained, RouteMaintenanceProcess.scan(3, 300L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceAssemblyStarted.class::isInstance).map(RouteMaintenanceAssemblyStarted.class::cast)
                .findFirst().orElseThrow();
        RouteMaintenanceAssemblyStarted secondTurn = RouteMaintenanceProcess.plan(retained, RouteMaintenanceProcess.scan(4, 400L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceAssemblyStarted.class::isInstance).map(RouteMaintenanceAssemblyStarted.class::cast)
                .findFirst().orElseThrow();
        assertEquals(ordered.get(0), firstTurn.maintenanceId());
        assertEquals(ordered.get(1), secondTurn.maintenanceId(), "a blocked earlier owner cannot monopolize every strategic scan");

        SubjectId sourceId = new SubjectId("item:parallel-maintenance-source");
        SubjectId maintenanceContainer = FrontierRouteNetwork.MAINTENANCE_CONTAINER;
        int sourceSlot = retained.inventory().firstFreeSlot(maintenanceContainer).orElseThrow();
        ExactInventory suppliedInventory = retained.inventory().withSurfaceStatus(maintenanceContainer, ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(maintenanceContainer, ContainerSurfaceStatus.ACTIVE).store(new ExactItemStack(sourceId, FrontierRouteNetwork.OWNER,
                        GrayboxMaterial.ROUTE.repairItemKind(), 2, new InventoryCustody.ContainerSlot(maintenanceContainer, sourceSlot)));
        FrontierWorldState supplied = retained.withInventory(suppliedInventory);
        RouteMaintenance firstMaintenance = supplied.routeMaintenances().get(ordered.get(0));
        RouteMaintenance secondMaintenance = supplied.routeMaintenances().get(ordered.get(1));
        PhysicalIntent firstPickup = RouteMaintenanceProcess.materialLoadingIntent(supplied, firstMaintenance, suppliedInventory.items().get(sourceId));
        FrontierWorldState reserved = RouteMaintenanceProcess.reducePrepared(supplied, FrontierRouteNetwork.OWNER, firstPickup);
        PhysicalIntent duplicateSourcePickup = RouteMaintenanceProcess.materialLoadingIntent(reserved, secondMaintenance, reserved.inventory().items().get(sourceId));
        assertThrows(IllegalArgumentException.class, () -> RouteMaintenanceProcess.reducePrepared(reserved, FrontierRouteNetwork.OWNER, duplicateSourcePickup),
                "a shared physical chest may serialize exact source stacks, but a second repair may not reserve the same stack optimistically");
    }

    @Test
    void knownRouteLossAdmitsOneExactLocalMaintenanceOwnerWithoutCreatingABypass() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-admission"), 41L);
        FrontierWorldState state = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, state.routeTopology(), settlement);
        state = state.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));

        RouteMaintenanceStarted started = RouteMaintenanceProcess.plan(state, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow();
        assertEquals(loss, started.maintenance().repairCell());
        assertEquals(settlement, started.maintenance().settlementId());
        assertEquals(GrayboxSemanticPart.ROUTE_SURFACE, started.maintenance().semanticPart());
        assertFalse(started.maintenance().team().memberIds().isEmpty());

        FrontierWorldState admitted = RouteMaintenanceStateSupport.reduceStarted(state, FrontierRouteNetwork.OWNER, started);
        assertEquals(1, admitted.routeMaintenances().size());
        assertTrue(admitted.routeConstructions().isEmpty(), "one lost cell is in-place maintenance, never a hidden bypass project");
        assertTrue(admitted.physicalDeltas().containsKey(loss), "admission retains the original loss until an observed repair receipt");
        assertEquals(state.routeTopology().settlementWaypoints(bootstrap, settlement), admitted.routeTopology().settlementWaypoints(bootstrap, settlement));
    }

    @Test
    void nonRouteOrUnknownLossCannotBecomeAControlledRouteRepair() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-foreign"), 41L);
        FrontierWorldState state = equippedFixture(bootstrap);
        GrayboxCell nonRouteCell = FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> !cell.ownerId().equals(FrontierRouteNetwork.OWNER))
                .filter(cell -> cell.semanticPart() == GrayboxSemanticPart.FOUNDATION).findFirst().orElseThrow();
        BlockPosition ordinaryRouteCell = DeclaredRouteFixtures.networkSurface(bootstrap, state.routeTopology(), bootstrap.settlements().getFirst().id());
        FrontierWorldState foreign = state.recordPhysicalDelta(new PhysicalDelta(nonRouteCell.position(), PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(nonRouteCell.semanticTarget()), Optional.of(nonRouteCell.semanticPart()), "player:test"));
        FrontierWorldState unknown = state.recordPhysicalDelta(new PhysicalDelta(ordinaryRouteCell, PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(), Optional.empty(), "player:test"));

        assertTrue(RouteMaintenanceProcess.plan(foreign, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .noneMatch(event -> event.payload() instanceof RouteMaintenanceStarted));
        assertTrue(RouteMaintenanceProcess.plan(unknown, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .noneMatch(event -> event.payload() instanceof RouteMaintenanceStarted));
    }

    @Test
    void terminalReadyMaintenanceCompactsItsBoundedOwnerInsteadOfRetainingItForever() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-close"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenanceStarted started = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow();
        FrontierWorldState admitted = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER, started);
        RouteMaintenance completed = started.maintenance().ready();
        FrontierWorldState ready = admitted.withChanges(FrontierWorldStateUpdate.begin()
                .routeMaintenances(Map.of(completed.id(), completed)).physicalDeltas(Map.of()));

        RouteMaintenanceClosed closed = RouteMaintenanceProcess.plan(ready, RouteMaintenanceProcess.scan(2, 200L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceClosed.class::isInstance).map(RouteMaintenanceClosed.class::cast)
                .findFirst().orElseThrow();
        ProposedEvent closedEvent = new ProposedEvent(FrontierRouteNetwork.OWNER, closed);
        assertEquals(List.of(closedEvent), FrontierWorldRuntimeDefinition.processRegistry().validateEmissions("infrastructure", List.of(closedEvent)),
                "the infrastructure contract must admit the terminal maintenance compaction it plans");
        FrontierWorldState compacted = RouteMaintenanceStateSupport.reduceClosed(ready, FrontierRouteNetwork.OWNER, closed);

        assertTrue(compacted.routeMaintenances().isEmpty());
        assertTrue(compacted.physicalIntents().isEmpty());
        assertTrue(compacted.physicalObservations().isEmpty());
        assertTrue(completed.team().memberIds().stream().allMatch(actor ->
                compacted.actorExecutions().actors().get(actor).current().isEmpty()),
                "terminal owner removal must retire its exact crew in the same transition");
    }

    @Test
    void terminalToolReturnUsesOneSharedExactReadinessBoundary() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-return-readiness"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenance maintenance = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow().maintenance();
        FrontierWorldState admitted = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceStarted(damaged, maintenance));
        RouteMaintenance ready = maintenance.ready();
        FrontierWorldState terminalWithoutTool = admitted.withChanges(FrontierWorldStateUpdate.begin()
                .routeMaintenances(Map.of(ready.id(), ready)).physicalDeltas(Map.of()));

        assertEquals("NO_EXACT_TEAM_TOOL", EngineeringEquipmentProcess.returnReadiness(terminalWithoutTool, ready).reason());
        assertTrue(EngineeringEquipmentProcess.returnOne(terminalWithoutTool, ready).isEmpty(),
                "a terminal maintenance must not fabricate a return intent before its exact depot surface is observed");

        SubjectId engineer = ready.team().memberIds().getFirst();
        SubjectId depot = FrontierWorldState.depotId(settlement);
        FrontierWorldState activeDepot = terminalWithoutTool.withInventory(terminalWithoutTool.inventory()
                .withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED).withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE));
        assertEquals("NO_EXACT_TEAM_TOOL", EngineeringEquipmentProcess.returnReadiness(activeDepot, ready).reason());
        ExactItemStack tool = activeDepot.inventory().items().values().stream()
                .filter(item -> item.economicOwnerId().equals(settlement) && EngineeringToolCustody.isTool(item.itemKind())).findFirst().orElseThrow();
        FrontierWorldState terminalWithTool = activeDepot.withInventory(activeDepot.inventory()
                .moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)));
        assertEquals("NO_SELECTED_RETURN_VISIT", EngineeringEquipmentProcess.returnReadiness(terminalWithTool, ready).reason());
        var selected = EngineeringDepotService.compile(terminalWithTool, ready, EngineeringJourneyPurpose.RETURN_DEPOT,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.EQUIPMENT_RETURN, 200L);
        FrontierWorldState atServicePort = RouteMaintenanceStateSupport.reduceAssemblyStarted(terminalWithTool, FrontierRouteNetwork.OWNER,
                EngineeringExecutionEvents.maintenanceAssemblyStarted(terminalWithTool, ready.id(), selected));
        while (!atServicePort.routeMaintenances().get(ready.id()).assembly().orElseThrow().complete()) {
            var journey = atServicePort.routeMaintenances().get(ready.id()).assembly().orElseThrow();
            atServicePort = RouteMaintenanceStateSupport.reduceAssemblyAdvanced(atServicePort, FrontierRouteNetwork.OWNER,
                    EngineeringExecutionEvents.maintenanceAssemblyAdvanced(atServicePort, ready.id(), journey.advance(journey.nextSafeAdvance().orElseThrow())));
        }
        RouteMaintenance returned = atServicePort.routeMaintenances().get(ready.id());
        var readiness = EngineeringEquipmentProcess.returnReadiness(atServicePort, returned);

        assertEquals("READY", readiness.reason());
        PhysicalIntent intent = EngineeringEquipmentProcess.returnOne(atServicePort, returned).orElseThrow();
        assertEquals(returned.id(), intent.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.ENGINEERING_WORK_ORDER));
        assertEquals(engineer, intent.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.ENGINEERING_WORKER));
        assertEquals(tool.id(), intent.roles().require(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentSubjectRole.EQUIPMENT));
        assertEquals(readiness.targetSlot().orElseThrow(), intent.targetSlot().orElseThrow(),
                "planner and diagnostic readiness must retain the same exact return destination");
    }

    @Test
    void readyToolHolderImmediatelyStartsOneDurableReturnJourneyRatherThanAwaitingTheNextGlobalScan() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-reactive-return"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenance maintenance = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow().maintenance().ready();
        SubjectId engineer = maintenance.team().memberIds().getFirst();
        SubjectId depot = FrontierWorldState.depotId(settlement);
        ExactItemStack tool = damaged.inventory().items().values().stream().filter(item -> item.economicOwnerId().equals(settlement))
                .filter(item -> EngineeringToolCustody.isTool(item.itemKind())).findFirst().orElseThrow();
        FrontierWorldState ready = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER,
                        io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceStarted(damaged, maintenance))
                .withInventory(damaged.inventory().withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED)
                        .withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE).moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)))
                .withChanges(FrontierWorldStateUpdate.begin().routeMaintenances(Map.of(maintenance.id(), maintenance)).physicalDeltas(Map.of()));

        var events = RouteMaintenanceProcess.planReturnProgress(ready, RouteMaintenanceProcess.returnProgress(maintenance, 201L));

        RouteMaintenanceAssemblyStarted started = events.stream().map(ProposedEvent::payload)
                .filter(RouteMaintenanceAssemblyStarted.class::isInstance).map(RouteMaintenanceAssemblyStarted.class::cast).findFirst().orElseThrow();
        assertEquals(EngineeringJourneyPurpose.RETURN_DEPOT, started.assembly().purpose());
        assertTrue(events.stream().map(ProposedEvent::payload).filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                        .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast)
                        .anyMatch(effect -> effect.action().equals(RouteMaintenanceProcess.assemblyProgress(maintenance.id(), 221L))),
                "the retained return journey, not a duplicate owner retry, must own its next step");
        assertTrue(events.stream().map(ProposedEvent::payload).filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                        .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast)
                        .noneMatch(effect -> effect.action().kind().equals("frontier.route_maintenance.return_progress")),
                "a retained assembly must not leave a parallel periodic continuation behind");
    }

    @Test
    void completedDepotMusterSchedulesImmediateToolIssueWithoutAwaitingTheGlobalMaintenanceScan() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-reactive-muster"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenanceStarted started = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow();
        RouteMaintenance maintenance = started.maintenance();
        SubjectId depot = FrontierWorldState.depotId(settlement);
        FrontierWorldState admitted = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER, started)
                .withInventory(damaged.inventory().withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED)
                        .withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE));
        RouteMaintenanceAssemblyStarted musterStarted = RouteMaintenanceProcess.plan(admitted, RouteMaintenanceProcess.scan(2, 200L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceAssemblyStarted.class::isInstance).map(RouteMaintenanceAssemblyStarted.class::cast)
                .findFirst().orElseThrow();
        assertEquals(EngineeringJourneyPurpose.MUSTER_DEPOT, musterStarted.assembly().purpose());
        FrontierWorldState travelling = RouteMaintenanceStateSupport.reduceAssemblyStarted(admitted, FrontierRouteNetwork.OWNER, musterStarted);
        RouteMaintenance current = travelling.routeMaintenances().get(maintenance.id());
        while (true) {
            EngineeringWorkAssembly assembly = current.assembly().orElseThrow();
            SubjectId advancing = assembly.nextSafeAdvance().orElseThrow();
            EngineeringWorkAssembly advanced = assembly.advance(advancing);
            if (advanced.complete()) break;
            travelling = RouteMaintenanceStateSupport.reduceAssemblyAdvanced(travelling, FrontierRouteNetwork.OWNER,
                    io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyAdvanced(travelling, current.id(), advanced));
            current = travelling.routeMaintenances().get(maintenance.id());
        }
        var completion = RouteMaintenanceProcess.planAssemblyProgress(travelling,
                RouteMaintenanceProcess.assemblyProgress(maintenance.id(), 300L));
        RouteMaintenanceAssemblyAdvanced advanced = completion.stream().map(ProposedEvent::payload)
                .filter(RouteMaintenanceAssemblyAdvanced.class::isInstance).map(RouteMaintenanceAssemblyAdvanced.class::cast).findFirst().orElseThrow();
        assertTrue(completion.stream().map(ProposedEvent::payload).filter(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::isInstance)
                .map(io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect.Created.class::cast)
                .anyMatch(effect -> effect.action().equals(RouteMaintenanceProcess.progress(maintenance, 301L))),
                "the final local depot arrival must retain a direct continuation instead of waiting for the strategic scan");
        FrontierWorldState mustered = RouteMaintenanceStateSupport.reduceAssemblyAdvanced(travelling, FrontierRouteNetwork.OWNER, advanced);
        var continuation = RouteMaintenanceProcess.planProgress(mustered, RouteMaintenanceProcess.progress(maintenance, 301L));
        assertTrue(continuation.stream().map(ProposedEvent::payload).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).anyMatch(intent -> intent.intent().kind() == io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind.EQUIPMENT_ISSUE),
                "the exact engineer and exact depot tool must become actionable on the local cadence");
    }

    @Test
    void equippedExactCrewAdmitsOneBoundedAssemblyBeforeAnyRouteMaterialIsTaken() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-assembly"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenanceStarted started = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow();
        SubjectId engineer = started.maintenance().team().memberIds().getFirst();
        ExactItemStack tool = damaged.inventory().items().values().stream()
                .filter(item -> EngineeringToolCustody.isTool(item.itemKind()))
                .filter(item -> item.economicOwnerId().equals(settlement)).findFirst().orElseThrow();
        FrontierWorldState equipped = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER, started)
                .withInventory(damaged.inventory().moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)));

        var readiness = EngineeringWorksite.admission(equipped, started.maintenance());
        assertEquals("READY", readiness.reason(), readiness.detail());
        EngineeringWorkAssembly assembly = EngineeringWorksite.compile(equipped, started.maintenance());
        FrontierWorldState assembled = RouteMaintenanceStateSupport.reduceAssemblyStarted(equipped, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyStarted(equipped, started.maintenance().id(), assembly));
        assertEquals(AmbientGoalKind.ENGINEERING_ASSEMBLY, AmbientActorProcess.goalFor(assembled, engineer, 100L).kind(),
                "a restart/re-entry must recover the retained maintenance assembly rather than inventing ordinary work");
        assertTrue(RouteMaintenanceProcess.plan(equipped, RouteMaintenanceProcess.scan(2, 200L)).stream()
                .map(ProposedEvent::payload).anyMatch(RouteMaintenanceAssemblyStarted.class::isInstance),
                "an equipped local engineer must retain one bounded COLD approach before drawing route material");
    }

    @Test
    void drainedAmbientEngineerRetainsADeclaredApproachToTheSameRouteRepair() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-drained-engineer"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenanceStarted started = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow();
        SubjectId engineer = started.maintenance().team().memberIds().getFirst();
        ExactItemStack tool = damaged.inventory().items().values().stream()
                .filter(item -> EngineeringToolCustody.isTool(item.itemKind()))
                .filter(item -> item.economicOwnerId().equals(settlement)).findFirst().orElseThrow();
        FrontierWorldState equipped = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER, started)
                .withInventory(damaged.inventory().moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)))
                .withActorBody(engineer, new BodyPosition(-365, 64, -347));

        var readiness = EngineeringWorksite.admission(equipped, started.maintenance());
        assertEquals("READY", readiness.reason(), readiness.detail() + "; " +
                "a resident drained at a declared settlement surface must remain able to approach the retained repair");
    }

    @Test
    void engineeringAssemblyAllowsOneSurveyedGradeStepButRejectsACliff() {
        SubjectId engineer = new SubjectId("resident:grade-engineer");
        assertDoesNotThrow(() -> new EngineeringWorkAssembly(EngineeringJourneyPurpose.WORKSITE, Map.of(engineer, new EngineeringWorkAssembly.Member(List.of(
                new BlockPosition(0, 63, 0), new BlockPosition(1, 64, 0)), 0))));
        assertThrows(IllegalArgumentException.class, () -> new EngineeringWorkAssembly(EngineeringJourneyPurpose.WORKSITE, Map.of(engineer, new EngineeringWorkAssembly.Member(List.of(
                new BlockPosition(0, 63, 0), new BlockPosition(1, 65, 0)), 0))));
    }

    @Test
    void physicalReceiptMayEmitTheDeclaredMaintenanceCargoBinding() {
        SubjectId maintenance = new SubjectId("maintenance:route-test");
        RouteMaintenanceMaterialLoaded loaded = new RouteMaintenanceMaterialLoaded(maintenance,
                new CargoBatch(new SubjectId("cargo:route-test"), FrontierRouteNetwork.OWNER, List.of(new SubjectId("item:route-test"))));
        ProposedEvent event = new ProposedEvent(FrontierRouteNetwork.OWNER, loaded);
        assertEquals(List.of(event), FrontierWorldRuntimeDefinition.processRegistry().validateEmissions("physical-observation", List.of(event)),
                "the closed process contract must admit the physical source decrement's infrastructure cargo binding");
    }

    @Test
    void workIntentResolvesItsOperationFromExactSubjectsWhileTheRouteNetworkRemainsItsCause() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-intent-owner"), 41L);
        FrontierWorldState state = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, state.routeTopology(), settlement);
        state = state.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenance maintenance = RouteMaintenanceProcess.plan(state, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow().maintenance();
        FrontierWorldState admitted = RouteMaintenanceStateSupport.reduceStarted(state, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceStarted(state, maintenance));
        PhysicalIntent intent = RouteMaintenanceProcess.workIntent(maintenance, maintenance.plannedCargoId(), maintenance.plannedCargoItemId());

        assertEquals(FrontierRouteNetwork.OWNER, intent.causeSubjectId());
        assertEquals(maintenance.id(), RouteMaintenanceStateSupport.workOperation(admitted, intent).id(),
                "the physical executor must resolve an in-place repair from its bound maintenance subject, never the route-network cause ID");
    }

    @Test
    void completedMaintenanceAssemblyMayEnterItsCurrentHotWorksite() {
        WorldId world = new WorldId("frontier:route-maintenance-hot-worksite");
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(world, 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenance maintenance = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow().maintenance();
        SubjectId engineer = maintenance.team().memberIds().getFirst();
        ExactItemStack tool = damaged.inventory().items().values().stream().filter(item -> EngineeringToolCustody.isTool(item.itemKind()))
                .filter(item -> item.economicOwnerId().equals(settlement)).findFirst().orElseThrow();
        FrontierWorldState equipped = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceStarted(damaged, maintenance)).withInventory(damaged.inventory().moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)));
        EngineeringWorkAssembly assembly = EngineeringWorksite.compile(equipped, maintenance);
        FrontierWorldState assembled = RouteMaintenanceStateSupport.reduceAssemblyStarted(equipped, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyStarted(equipped, maintenance.id(), assembly));
        while (!assembled.routeMaintenances().get(maintenance.id()).assembly().orElseThrow().complete()) {
            EngineeringWorkAssembly current = assembled.routeMaintenances().get(maintenance.id()).assembly().orElseThrow();
            SubjectId advancing = current.nextSafeAdvance().orElseThrow();
            assembled = RouteMaintenanceStateSupport.reduceAssemblyAdvanced(assembled, FrontierRouteNetwork.OWNER,
                    io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyAdvanced(assembled, maintenance.id(), current.advance(advancing)));
        }
        EngineeringWorkSceneCandidate candidate = FrontierEngineeringWorkSceneSupport.candidates(assembled).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:maintenance-hot-worksite");
        SceneLease lease = SceneLease.forCause(leaseId, world, new EngineeringWorkSceneCause(candidate.projectId(), candidate.workCellIndex()),
                candidate.workCell(), io.farfrontier.palemirror.frontier.v3.api.SimInstant.ZERO, 0L, SceneLeaseStatus.PREPARED,
                candidate.memberPositions().keySet().stream().sorted().map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(world, leaseId, actor))).toList(), java.util.Set.of(), Optional.empty());

        FrontierWorldState prepared = assembled.prepareSceneLease(lease);
        assertFalse(FrontierEngineeringWorkSceneSupport.crewReadyForPhysicalWork(prepared,
                prepared.routeMaintenances().get(maintenance.id())), "prepared representation is not observed work presence");
        for (SubjectId actor : candidate.memberPositions().keySet()) prepared = ModeledActorBodyFacts.present(prepared, actor);
        var hot = prepared.transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        assertEquals(SceneLeaseStatus.HOT, hot.sceneLeases().get(leaseId).status(),
                "a current BUILDING maintenance owner and its exact completed COLD crew must admit the matching HOT lease");
        var assigned = FrontierEngineeringWorkSceneSupport.workStation(hot.routeMaintenances().get(maintenance.id()), engineer);
        assertTrue(FrontierEngineeringWorkSceneSupport.crewReadyForPhysicalWork(hot, hot.routeMaintenances().get(maintenance.id())));
        var displaced = ModeledActorBodyFacts.inspected(hot, engineer,
                new SurfaceAnchor(assigned.support().offset(1, 0, 0)).standingBody());
        assertFalse(FrontierEngineeringWorkSceneSupport.crewReadyForPhysicalWork(displaced, displaced.routeMaintenances().get(maintenance.id())));
        assertEquals(assigned, FrontierEngineeringWorkSceneSupport.workStation(displaced.routeMaintenances().get(maintenance.id()), engineer),
                "physical drift cannot redefine the owner's work station");
    }

    @Test
    void physicalMaintenanceConflictDrainsItsExactHotWorksiteInsteadOfRetainingStaleBodies() {
        WorldId world = new WorldId("frontier:route-maintenance-conflict-drain");
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(world, 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenance maintenance = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow().maintenance();
        SubjectId engineer = maintenance.team().memberIds().getFirst();
        ExactItemStack tool = damaged.inventory().items().values().stream().filter(item -> EngineeringToolCustody.isTool(item.itemKind()))
                .filter(item -> item.economicOwnerId().equals(settlement)).findFirst().orElseThrow();
        FrontierWorldState assembled = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceStarted(damaged, maintenance)).withInventory(damaged.inventory().moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)));
        EngineeringWorkAssembly assembly = EngineeringWorksite.compile(assembled, maintenance);
        assembled = RouteMaintenanceStateSupport.reduceAssemblyStarted(assembled, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyStarted(assembled, maintenance.id(), assembly));
        while (!assembled.routeMaintenances().get(maintenance.id()).assembly().orElseThrow().complete()) {
            EngineeringWorkAssembly current = assembled.routeMaintenances().get(maintenance.id()).assembly().orElseThrow();
            assembled = RouteMaintenanceStateSupport.reduceAssemblyAdvanced(assembled, FrontierRouteNetwork.OWNER,
                    io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyAdvanced(assembled, maintenance.id(), current.advance(current.nextSafeAdvance().orElseThrow())));
        }
        EngineeringWorkSceneCandidate candidate = FrontierEngineeringWorkSceneSupport.candidates(assembled).stream().findFirst().orElseThrow();
        SceneLeaseId leaseId = new SceneLeaseId("lease:maintenance-conflict-drain");
        SceneLease lease = SceneLease.forCause(leaseId, world, new EngineeringWorkSceneCause(candidate.projectId(), candidate.workCellIndex()),
                candidate.workCell(), io.farfrontier.palemirror.frontier.v3.api.SimInstant.ZERO, 0L, SceneLeaseStatus.PREPARED,
                candidate.memberPositions().keySet().stream().sorted().map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(world, leaseId, actor))).toList(), java.util.Set.of(), Optional.empty());
        FrontierWorldState hot = assembled.prepareSceneLease(lease);
        for (SubjectId actor : candidate.memberPositions().keySet()) hot = ModeledActorBodyFacts.present(hot, actor);
        hot = hot.transitionSceneLease(leaseId, SceneLeaseStatus.HOT);
        // Completed-cell input isolates recovery policy; this does not claim a physical repair receipt.
        var completedInput = hot.withChanges(FrontierWorldStateUpdate.begin()
                .routeMaintenances(Map.of(maintenance.id(), hot.routeMaintenances().get(maintenance.id()).ready()))
                .sceneLeases(Map.of(leaseId, hot.sceneLeases().get(leaseId).withStatus(SceneLeaseStatus.DRAINING))));
        var completedUnknown = completedInput.transitionSceneLease(leaseId, SceneLeaseStatus.UNKNOWN_AFTER_RESTART);
        completedUnknown = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(completedUnknown));
        assertEquals(SceneLeaseStatus.DRAINING,
                FrontierSceneBehaviors.recoveredStatus(completedUnknown, completedUnknown.sceneLeases().get(leaseId)));
        var completedDrain = completedUnknown.transitionSceneLease(leaseId, SceneLeaseStatus.DRAINING);
        var completedClosed = completedDrain.releaseSceneLease(leaseId, lease.members().stream().map(member ->
                new SceneMemberPosition(member.actorId(), completedDrain.actorLocations().get(member.actorId()).body(),
                        completedDrain.actorLocations().get(member.actorId()).condition().health())).toList());
        assertEquals(completedInput.routeMaintenances(), completedClosed.routeMaintenances());
        assertEquals(SceneLeaseStatus.CLOSED, completedClosed.sceneLeases().get(leaseId).status());
        PhysicalIntent intent = RouteMaintenanceProcess.workIntent(maintenance, maintenance.plannedCargoId(), maintenance.plannedCargoItemId());
        FrontierWorldState conflicted = RouteMaintenanceStateSupport.conflict(hot, intent, new java.util.LinkedHashMap<>(hot.physicalIntents()));

        assertEquals(RouteMaintenanceStatus.CONFLICT, conflicted.routeMaintenances().get(maintenance.id()).status());
        assertEquals(SceneLeaseStatus.DRAINING, conflicted.sceneLeases().get(leaseId).status(),
                "a terminal physical conflict must atomically revoke HOT authority before the bodies are released");
        var unknown = conflicted.transitionSceneLease(leaseId, SceneLeaseStatus.UNKNOWN_AFTER_RESTART);
        unknown = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(unknown));
        assertEquals(SceneLeaseStatus.DRAINING, FrontierSceneBehaviors.recoveredStatus(unknown, unknown.sceneLeases().get(leaseId)));
        var recoveredDrain = unknown.transitionSceneLease(leaseId, SceneLeaseStatus.DRAINING);
        var closed = recoveredDrain.releaseSceneLease(leaseId, lease.members().stream().map(member ->
                new SceneMemberPosition(member.actorId(), recoveredDrain.actorLocations().get(member.actorId()).body(),
                        recoveredDrain.actorLocations().get(member.actorId()).condition().health())).toList());
        assertEquals(SceneLeaseStatus.CLOSED, closed.sceneLeases().get(leaseId).status());
        assertEquals(conflicted.routeMaintenances(), closed.routeMaintenances());
        assertDoesNotThrow(() -> conflicted.releaseSceneLease(leaseId, lease.members().stream().map(member ->
                new SceneMemberPosition(member.actorId(), conflicted.actorLocations().get(member.actorId()).body(),
                        conflicted.actorLocations().get(member.actorId()).condition().health())).toList()));
    }

    @Test
    void terminalMaintenanceMayRetainItsHistoricalAssemblyWithoutBecomingAnActiveWorksite() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-maintenance-terminal-assembly"), 41L);
        FrontierWorldState initial = equippedFixture(bootstrap);
        SubjectId settlement = bootstrap.settlements().getFirst().id();
        BlockPosition loss = DeclaredRouteFixtures.networkSurface(bootstrap, initial.routeTopology(), settlement);
        FrontierWorldState damaged = initial.recordPhysicalDelta(new PhysicalDelta(loss, PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS,
                Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "player:test"));
        RouteMaintenance maintenance = RouteMaintenanceProcess.plan(damaged, RouteMaintenanceProcess.scan(1, 100L)).stream()
                .map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance).map(RouteMaintenanceStarted.class::cast)
                .findFirst().orElseThrow().maintenance();
        SubjectId engineer = maintenance.team().memberIds().getFirst();
        ExactItemStack tool = damaged.inventory().items().values().stream().filter(item -> EngineeringToolCustody.isTool(item.itemKind()))
                .filter(item -> item.economicOwnerId().equals(settlement)).findFirst().orElseThrow();
        FrontierWorldState equipped = RouteMaintenanceStateSupport.reduceStarted(damaged, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceStarted(damaged, maintenance)).withInventory(damaged.inventory().moveObservedItem(tool.id(), tool.custody(), new InventoryCustody.Actor(engineer)));
        EngineeringWorkAssembly assembly = EngineeringWorksite.compile(equipped, maintenance);
        FrontierWorldState assembled = RouteMaintenanceStateSupport.reduceAssemblyStarted(equipped, FrontierRouteNetwork.OWNER,
                io.farfrontier.palemirror.frontier.v3.model.EngineeringExecutionEvents.maintenanceAssemblyStarted(equipped, maintenance.id(), assembly));
        RouteMaintenance conflicted = assembled.routeMaintenances().get(maintenance.id()).conflict();

        assertDoesNotThrow(() -> assembled.withChanges(FrontierWorldStateUpdate.begin().routeMaintenances(Map.of(conflicted.id(), conflicted))),
                "a retained terminal assembly is history, not permission to validate or materialize a new active worksite");
    }

    /** These cases start after ordinary equipment procurement, not an undeclared genesis grant. */
    private static FrontierWorldState equippedFixture(FrontierBootstrap bootstrap) {
        var state = FrontierWorldState.initial(bootstrap); var inventory = state.inventory();
        for (var home : bootstrap.settlements()) for (int ordinal = 0; ordinal < EngineeringRecoveryTeam.MAX_MEMBERS; ordinal++) {
            var depot = FrontierWorldState.depotId(home.id());
            int slot = inventory.availableSlots(depot).getFirst();
            var id = new SubjectId("item:fixture-engineer-" + home.id().value().replace(':', '-') + "-" + ordinal);
            var definition = bootstrap.ruleset().tools().require("minecraft:iron_pickaxe");
            inventory = inventory.store(new ExactItemStack(id, home.id(), definition.itemKind(), 1,
                    new InventoryCustody.ContainerSlot(depot, slot), definition.pristine()));
        }
        return state.withInventory(inventory);
    }
    private static RouteMaintenanceStarted started(List<ProposedEvent> events) {
        return events.stream().map(ProposedEvent::payload).filter(RouteMaintenanceStarted.class::isInstance)
                .map(RouteMaintenanceStarted.class::cast).findFirst().orElseThrow();
    }
}
