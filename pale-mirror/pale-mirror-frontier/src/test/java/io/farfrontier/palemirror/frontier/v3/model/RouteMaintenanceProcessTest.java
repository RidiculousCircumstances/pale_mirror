package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Route evidence, material custody, bounded grade and retained emission contracts. */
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

    /** These cases start after ordinary equipment procurement, not an undeclared genesis grant. */
}
