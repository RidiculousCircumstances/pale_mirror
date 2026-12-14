package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StationPartialSupplyTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final ProductionRecipe RECIPE = RULES.production().require(new ProductionRecipe.Id("pale_mirror:sticks_birch"));
    private static final WorldId WORLD = new WorldId("test:partial-supply");
    private static final SubjectId HOME = new SubjectId("settlement:1"), LOT = new SubjectId("lot:input");
    private static final ProductionStationSpec STATION = new ProductionStationSpec(new SubjectId("station:woodshop"), new SubjectId("facility:woodshop"),
            new SubjectId("container:woodshop"), ProductionEquipment.WOODWORKING, RECIPE.capability(), new ProductionStationSpec.WorkplaceId("bench"),
            SurfaceAnchor.at(0, 70, 0), SurfaceAnchor.at(0, 70, 1), FacilityFacing.NORTH, List.of(0), 1, OptionalInt.empty(), OptionalInt.empty());
    private static final CanonicalOwnerId OWNER = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, STATION.id());
    private static StationSupplyOrder order() {
        return new StationSupplyOrder(OWNER, 1, RECIPE.id(), 12, Map.of("minecraft:birch_planks", 24), Optional.empty(), new SubjectId("lot:output"));
    }
    private static ResourceStockState stock(int quantity) {
        var custody = STATION.custody(ActorContainerItemOrder.StationPort.INPUT);
        var account = new CustodyAccount(ContainerResourceAccounts.id(custody), custody, Map.of(LOT, quantity), Map.of());
        var ledger = new FungibleResourceLedger(Map.of(LOT, new ResourceLot(LOT, HOME, "minecraft:birch_planks", quantity, "test:delivered", List.of())),
                Map.of(), Map.of(account.id(), account), Map.of());
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        return ResourceStockState.fresh(owner, ledger, Map.of(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LOGISTICS, HOME),
                Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.COURIER)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(owner, STATION.containerId()))));
    }
    private static ProductionOperation operation(int batches, SubjectId output) {
        int units = batches * RECIPE.inputUnitsPerBatch();
        return new ProductionOperation(new ProductionOperation.Id(new SubjectId("operation:one")), STATION.id(), new SubjectId("claim:one"), RECIPE.id(),
                new ProductionOperation.FungibleInput(ContainerResourceAccounts.id(STATION.custody(ActorContainerItemOrder.StationPort.INPUT)), Map.of(LOT, units), Map.of()),
                output, units, batches * RECIPE.product().quantity(), Optional.empty(), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
    }
    @Test void lastMissingDeliveryCannotBlockAlreadySuppliedCompleteBatches() {
        var order = order(); var batch = order.readyBatch(RECIPE, stock(22), STATION, HOME).orElseThrow();
        assertEquals(11, batch.batches()); assertEquals(Map.of("minecraft:birch_planks", 22), batch.materials());
        assertTrue(order.permits(RECIPE, operation(batch.batches(), order.output()), batch.materials()));
        assertFalse(order.permits(RECIPE, operation(13, order.output()), Map.of("minecraft:birch_planks", 26)), "partial start cannot enlarge the promise");
        assertFalse(order.permits(RECIPE, operation(11, new SubjectId("lot:foreign")), batch.materials()), "partial start cannot replace the output identity");
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:partial-supply")), UUID.randomUUID(), 1, "a".repeat(64));
        var station = ProductionStationOwnerState.fresh(registration, HOME, STATION);
        station = station.prepared(order).apply(station);
        var bound = StationSupplyPlanning.bind(RULES, station, stock(22), new SubjectId("work:actual-partial"));
        assertEquals(Optional.of(order.intent()), bound.intent());
        var completed = bound.withProgress(new WorkProgress(1, 1, 0, 0, 0)).confirmTransformation();
        var persisted = new ProductionStationOwnerState(OWNER, HOME, STATION, station.revision() + 1,
                station.machine().start(completed), Optional.empty(), Optional.empty(), 0);
        var restored = io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec.snapshot(persisted));
        assertEquals(Optional.of(order.intent()), restored.machine().operation().orElseThrow().intent(),
                "partial binding, work, transformation and recovery cannot change the accepted order identity");
    }
    @Test void incompleteRecipeIsNotACompleteBatchAndLeftoversAreNotConsumed() {
        assertTrue(order().readyBatch(RECIPE, stock(1), STATION, HOME).isEmpty());
        var batch = order().readyBatch(RECIPE, stock(3), STATION, HOME).orElseThrow();
        assertEquals(1, batch.batches()); assertEquals(Map.of("minecraft:birch_planks", 2), batch.materials());
        assertFalse(order().permits(RECIPE, operation(1, order().output()), Map.of("minecraft:birch_planks", 3)));
    }
}
