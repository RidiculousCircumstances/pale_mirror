package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OwnedProductionDemandTest {
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:tool-demand"), 140);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id(), STORE = new SubjectId("container:materials");
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static ProductionStationOwnerState station(String name, ProductionEquipment.Id equipment, ProductionStationSpec.Capability capability) {
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name), equipment, capability,
                new ProductionStationSpec.WorkplaceId(name), FLOOR, new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.empty());
        var registration = new WorldRegistration(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:test")), UUID.randomUUID(), 140, "a".repeat(64));
        return ProductionStationOwnerState.fresh(registration, HOME, spec);
    }
    private static OwnedProductionDemand.Result demand(Map<String, Integer> materials, ResourceCustody custody) {
        return demand(materials, custody, new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 1, 10), false);
    }
    private static OwnedProductionDemand.Result demand(Map<String, Integer> materials, ResourceCustody custody, EquipmentDemand need, boolean futureCoal) {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var lots = new TreeMap<SubjectId, ResourceLot>(); var quantities = new TreeMap<SubjectId, Integer>();
        materials.forEach((kind, count) -> {
            var id = new SubjectId("lot:material-" + lots.size()); lots.put(id, new ResourceLot(id, HOME, kind, count, "finite-test-material", List.of())); quantities.put(id, count);
        });
        var account = new SubjectId("custody:materials");
        var ledger = new FungibleResourceLedger(lots, Map.of(), Map.of(account, new CustodyAccount(account, custody, quantities, Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var store = ContainerRecord.storage(STORE, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, STORE, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var sources = futureCoal ? List.of(new SupplyPlanner.Process("test:coal-prospect", "minecraft:coal", 1, Map.of(), 0, Map.of(), 0,
                200, 200, 32, 200, Map.of(worker.id().value(), (long) RULES.residentLife().workTicks()))) : List.<SupplyPlanner.Process>of();
        return OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, stock, List.of(store), List.of(need), List.of(), household,
                List.of(station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION),
                        station("wood", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING),
                        station("smelt", ProductionEquipment.SMELTER, ProductionStationSpec.Capability.SMELTING)), List.of(worker), Map.of(), sources, 0));
    }
    private static String diagnostic(OwnedProductionDemand.Result result) {
        return result.requests().stream().map(value -> value.recipe().id().value() + "=" + value.batches() + "/ready:" + value.inputsReady()).toList()
                + "; raw=" + result.rawShortfalls() + "; blocked=" + result.blocked() + "; deficits=" + result.toolDeficits();
    }
    @Test void realSpruceAndOreSelectTheirUpstreamRecipesWithoutInventingOakOrReadyTools() {
        var result = demand(Map.of("minecraft:spruce_log", 1, "minecraft:raw_iron", 2, "minecraft:coal", 4), new ResourceCustody.Container(STORE));
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:spruce_planks") && request.inputsReady()), () -> diagnostic(result));
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:iron_ingot") && request.inputsReady()));
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:iron_hoe") && !request.inputsReady()));
        assertFalse(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:oak_planks")));
        assertTrue(result.rawShortfalls().isEmpty());
    }
    @Test void carriedIntermediatesCoverDemandButCannotBackAReadyRecipe() {
        var result = demand(Map.of("minecraft:spruce_planks", 4, "minecraft:iron_ingot", 2, "minecraft:coal", 4), new ResourceCustody.Actor(new SubjectId("resident:carrier")));
        assertFalse(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().endsWith("_planks")), () -> diagnostic(result));
        assertTrue(result.requests().stream().noneMatch(OwnedProductionDemand.Request::inputsReady), "a carrier is not a withdrawable warehouse");
        assertTrue(result.rawShortfalls().isEmpty());
    }
    @Test void lostWorkingEquipmentCanUseAPresentNoncombustionAlternativeInsteadOfWaitingForItsOwnFuel() {
        var need = new EquipmentDemand("mining:dig", List.of(new ToolRequirement(ToolAbilities.DIG, 0, 1)), 1, 4, 200);
        var result = demand(Map.of("minecraft:cobblestone", 4, "minecraft:iron_ingot", 12, "minecraft:stick", 16),
                new ResourceCustody.Container(STORE), need, true);
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:stone_shovel") && request.inputsReady()),
                () -> "restore a missing working unit with actual present materials; a coal prospect cannot fuel its own supplier: " + diagnostic(result));
        assertFalse(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:iron_shovel")));
    }
}
