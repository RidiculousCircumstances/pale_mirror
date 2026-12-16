package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.RouteTopologyStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteTopologyTest {
    @Test void immutableRoadCompilationIsSharedButCannotHideReplacementDamageOrRecovery() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:shared-road-projection"), 96L);
        var topology = RouteTopology.initial();
        var footprint = FrontierRouteNetwork.footprint(bootstrap, topology);
        org.junit.jupiter.api.Assertions.assertSame(footprint, FrontierRouteNetwork.footprint(bootstrap, RouteTopology.initial()));
        org.junit.jupiter.api.Assertions.assertSame(footprint.surfaceCells(), FrontierRouteNetwork.surfaceCells(bootstrap, topology));
        var home = bootstrap.settlements().getFirst().id();
        var baseline = topology.settlementWaypoints(bootstrap, home);
        var damaged = topology.blockAffectedRouteEdges(bootstrap, baseline.getFirst());
        assertFalse(damaged.routePassable(bootstrap, home));
        org.junit.jupiter.api.Assertions.assertSame(footprint, FrontierRouteNetwork.footprint(bootstrap, damaged),
                "availability is not a new authored road declaration and is still enforced by the topology owner");
        var replacement = DeclaredRouteFixtures.bypass(bootstrap, topology, home);
        var changed = topology.replaceSettlementRoute(bootstrap, home, replacement);
        var newFootprint = FrontierRouteNetwork.footprint(bootstrap, changed);
        org.junit.jupiter.api.Assertions.assertNotSame(footprint, newFootprint);
        var newSurface = newFootprint.surfaceCells().stream().filter(p -> !footprint.surfaceCells().contains(p)).findFirst().orElseThrow();
        assertTrue(newFootprint.surfaceCells().contains(newSurface));
        assertFalse(footprint.surfaceCells().contains(newSurface), "the old view remains immutable");
        var state = FrontierWorldState.initial(bootstrap).withRouteTopology(changed);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(state));
        assertEquals(newFootprint, FrontierRouteNetwork.footprint(recovered.bootstrap(), recovered.routeTopology()));
        org.junit.jupiter.api.Assertions.assertNotSame(newFootprint,
                FrontierRouteNetwork.footprint(recovered.bootstrap(), recovered.routeTopology()));
    }

    @Test
    void directRouteSemanticLookupMatchesCompiledProjectionWithoutCompilingTheWorldPerLookup() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-direct-semantic"), 96L);
        RouteTopology topology = RouteTopology.initial();
        FrontierWorldState state = FrontierWorldState.initial(bootstrap);
        Set<GrayboxCell> expected = Set.copyOf(FrontierGrayboxPlan.compile(state).cells().values().stream()
                .filter(cell -> cell.ownerId().equals(FrontierRouteNetwork.OWNER)).toList());

        for (GrayboxCell cell : expected) {
            GrayboxCell resolved = FrontierGrayboxPlan.intactSemanticCell(bootstrap, state.hiveColony(), topology,
                    FrontierRouteNetwork.OWNER, cell.position());
            assertEquals(cell, resolved, "direct route lookup must retain the compiler's exact semantic geometry");
        }
        BlockPosition outside = new BlockPosition(bootstrap.bounds().minX(), 120, bootstrap.bounds().minZ());
        assertEquals(null, FrontierGrayboxPlan.intactSemanticCell(bootstrap, state.hiveColony(), topology,
                FrontierRouteNetwork.OWNER, outside));
    }


    @Test
    void acceptedReplacementIsBoundedCanonicalAndCannotBeAnArbitraryPlayerPath() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-topology"), 91L);
        SubjectId settlement = bootstrap.settlements().getFirst().id(); List<BlockPosition> baseline = FrontierRouteNetwork.settlementWaypoints(bootstrap, settlement);
        List<BlockPosition> replacement = DeclaredRouteFixtures.bypass(bootstrap, RouteTopology.initial(), settlement);
        RouteTopology topology = RouteTopology.initial().replaceSettlementRoute(bootstrap, settlement, replacement);
        assertEquals(replacement, topology.settlementWaypoints(bootstrap, settlement));
        assertEquals(0, RouteTopology.initial().replacementRoutes().size());
        FrontierWorldState state = FrontierWorldState.initial(bootstrap).withRouteTopology(topology);
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
        assertEquals(topology, state.withInventory(state.inventory()).routeTopology());
        var newSurface = FrontierRouteNetwork.surfaceCells(bootstrap, topology).stream()
                .filter(p -> !FrontierRouteNetwork.surfaceCells(bootstrap).contains(p)).findFirst().orElseThrow();
        assertEquals(GrayboxMaterial.ROUTE, FrontierGrayboxPlan.compile(state).cells().get(newSurface).material());
        assertEquals(GrayboxSemanticPart.ROUTE_SURFACE,
                FrontierGrayboxPlan.intactSemanticCell(bootstrap, state.hiveColony(), topology, FrontierRouteNetwork.OWNER, newSurface).semanticPart());
        BlockPosition retiredCell = DeclaredRouteFixtures.networkSurface(bootstrap, RouteTopology.initial(), settlement);
        FrontierWorldState retainedLoss = FrontierWorldState.initial(bootstrap).recordPhysicalDelta(new PhysicalDelta(retiredCell,
                PhysicalDeltaKind.KNOWN_SEMANTIC_LOSS, Optional.of(new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER)), Optional.of(GrayboxSemanticPart.ROUTE_SURFACE), "explosion:test"))
                .withRouteTopology(topology);
        assertEquals(1, retainedLoss.physicalDeltas().size());
        assertEquals(null, FrontierGrayboxPlan.compile(retainedLoss).cells().get(retiredCell));
        List<BlockPosition> diagonal = new ArrayList<>(replacement); diagonal.set(2, diagonal.get(1).offset(1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> topology.replaceSettlementRoute(bootstrap, settlement, diagonal));
        assertThrows(IllegalArgumentException.class, () -> topology.replaceSettlementRoute(bootstrap, new SubjectId("settlement:foreign"), replacement));
    }

    @Test
    void codecRejectsOutOfBoundsRouteCountBeforeReadingUnboundedInput() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-topology-codec"), 92L);
        assertThrows(IllegalArgumentException.class, () -> RouteTopologyStateCodec.read(
                new DataInputStream(new ByteArrayInputStream(new byte[] {(byte) (RouteTopology.MAX_REPLACEMENTS + 1)})), bootstrap));
    }

    @Test
    void topologyProjectsEverySettlementSupplyCorridor() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-topology-network"), 93L);
        FrontierWorldState state = FrontierWorldState.initial(bootstrap);
        for (var settlement : bootstrap.settlements()) {
            BlockPosition corridor = DeclaredRouteFixtures.networkSurface(bootstrap, state.routeTopology(), settlement.id());
            assertEquals(GrayboxMaterial.ROUTE, FrontierGrayboxPlan.compile(state).cells().get(corridor).material());
        }
    }

    @Test
    void inactiveConstructionIsBoundedPersistedAndCannotBecomeTopologyByAccident() {
        FrontierBootstrap bootstrap = FrontierBootstrapper.create(new WorldId("frontier:route-construction"), 94L);
        SubjectId settlement = bootstrap.settlements().getFirst().id(); List<BlockPosition> baseline = FrontierRouteNetwork.settlementWaypoints(bootstrap, settlement);
        List<BlockPosition> replacement = DeclaredRouteFixtures.bypass(bootstrap, RouteTopology.initial(), settlement);
        RouteConstruction project = new RouteConstruction(new SubjectId("construction:route-1"), settlement, replacement, 0, RouteConstructionStatus.BUILDING);
        FrontierWorldState state = RouteConstructionStateSupport.begin(FrontierWorldState.initial(bootstrap), project, java.util.Optional.empty());
        assertEquals(FrontierRouteNetwork.constructionCells(bootstrap, state.routeTopology(), settlement, replacement),
                state.routeConstructions().get(project.id()).workCells());
        assertEquals(FrontierRouteNetwork.settlementWaypoints(bootstrap, settlement), state.routeTopology().settlementWaypoints(bootstrap, settlement));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
        assertThrows(IllegalArgumentException.class, () -> RouteConstructionStateSupport.begin(state, project, java.util.Optional.empty()));
    }






}
