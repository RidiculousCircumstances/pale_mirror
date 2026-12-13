package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3EconomyGraphTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:economy-graph"), 140);
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    private static final UUID INCARNATION = UUID.randomUUID();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) { return new CanonicalOwnerId(BOOTSTRAP.worldId(), kind, id); }
    private static final CanonicalOwnerId HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final CanonicalOwnerId ECONOMY = owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
    private static ResidentProfile resident() { return HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0); }
    private static ProductionStationOwnerState station(String name, ProductionStationSpec.Capability capability) {
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name),
                ProductionEquipment.BENCH, capability, new ProductionStationSpec.WorkplaceId(name), new SurfaceAnchor(new BlockPosition(0, 64, 0)), new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, 0, 1, 2);
        var registration = new WorldRegistration(owner(CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:graph")), INCARNATION, 140, "a".repeat(64));
        return ProductionStationOwnerState.fresh(registration, HOME, spec);
    }
    private static FrontierV3EconomyGraphSnapshot snapshot(boolean published, ResourceCustody custody, List<ContainerRecord> stores) {
        var person = resident(); var wheat = new SubjectId("lot:grain"); var coal = new SubjectId("lot:coal"); var account = new SubjectId("custody:inputs");
        var resources = new FungibleResourceLedger(Map.of(wheat, new ResourceLot(wheat, HOME, "minecraft:wheat", 3, "finite-input", List.of()),
                coal, new ResourceLot(coal, HOME, "minecraft:coal", 64, "finite-input", List.of())), Map.of(),
                Map.of(account, new CustodyAccount(account, custody, Map.of(wheat, 3, coal, 64), Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, resources, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var bakery = station("bakery", ProductionStationSpec.Capability.BAKING);
        var smelter = station("smelter", ProductionStationSpec.Capability.SMELTING);
        return new FrontierV3EconomyGraphSnapshot(INCARNATION, BOOTSTRAP.worldId(), HOME, 0, RULES,
                List.of(new FrontierV3ResidentEconomy.Binding(HOUSE, Set.of(BakeryRecipes.BREAD)), new FrontierV3ResidentEconomy.Binding(bakery.owner(), Set.of()),
                        new FrontierV3ResidentEconomy.Binding(smelter.owner(), Set.of())),
                List.of(new FrontierV3EconomyGraphSnapshot.Publication(STOCK, published ? 0 : -1, published ? "PUBLISHED" : "PENDING")),
                published ? Optional.of(stock) : Optional.empty(), stores,
                published ? Optional.of(SettlementActivityState.fresh(HOUSE, List.of(person.id()), RULES.residentLife())) : Optional.empty(), List.of(person),
                published ? Optional.of(new SettlementEconomyState(ECONOMY, 0, new ResidentWorkPermissions(
                    Map.of(ResidentWorkKind.PRODUCTION, Set.of(person.id()), ResidentWorkKind.GUARD, Set.of(person.id()))),
                    1, 0, Optional.empty(), Optional.empty())) : Optional.empty(),
                List.of(bakery, smelter), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                published ? Optional.of(GuardRecruitmentState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), RULES)) : Optional.empty(), List.of());
    }
    private static FrontierV3EconomyGraph.Node node(FrontierV3EconomyGraph.Graph graph, String id) {
        return graph.nodes().stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
    }
    private static ContainerRecord store(SubjectId id) {
        var at = new SurfaceAnchor(new BlockPosition(0, 64, 0));
        return ContainerRecord.storage(id, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, id, at, Optional.empty(), at), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
    }
    @Test void admittedPreparationIsJoinedWithoutInventingStationProgressOrCallingAQueuedHandoffBroken() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var bakery = input.stations().getFirst();
        var order = new StationSupplyOrder(bakery.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:graph-bread"));
        var step = new SettlementProductionPlan.Step(order.output(), bakery.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                bakery.station().custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(bakery.station().custody(ActorContainerItemOrder.StationPort.FUEL)),
                order.materials(), Optional.of(order), Map.of("minecraft:coal", 1L), Optional.of("minecraft:coal"), 1, 0, Map.of());
        var plan = new SettlementProductionPlan(ECONOMY, 1, Set.of(), Set.of("minecraft:wheat", "minecraft:coal", FoodCatalog.BREAD), List.of(step), Map.of(),
                List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(FoodCatalog.BREAD, 1L),
                List.of(new SettlementProductionPlan.Allocation(order.output(), true, Map.of(), Map.of())));
        var stock = input.stock().orElseThrow().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(ECONOMY, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        String commitment = "production-plan:1/" + bakery.owner().subject().value() + "/" + order.output().value();
        for (int publication = 0; publication < 3; publication++) {
            var stations = publication == 2 ? List.<ProductionStationOwnerState>of()
                    : List.of(publication == 1 ? bakery.prepared(order).apply(bakery) : bakery);
            var captured = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(),
                    input.bindings(), input.publications(), Optional.of(stock), input.stores(), input.household(), input.living(), input.staffing(), stations,
                    input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), input.equipment());
            var graph = FrontierV3EconomyGraph.build(captured); var observed = node(graph, commitment);
            assertEquals(publication == 2 ? "UNKNOWN" : publication == 1 ? "PREPARATION_PUBLISHED" : "PREPARATION_AUTHORIZED_AWAITING_PUBLICATION", observed.observation());
            assertEquals(false, observed.facts().get("historicalProgressProven"));
            assertEquals(true, observed.facts().get("admittedPreparation"));
            assertTrue(graph.edges().stream().anyMatch(edge -> edge.from().equals("item:minecraft:wheat") && edge.to().equals(commitment) && edge.quantity() == 3));
            assertEquals(stock, captured.stock().orElseThrow(), "inspection cannot change the accepted resource state");
        }
    }

    @Test void exhaustedDisplayedToolsDoNotHideServiceableItemsOutsideTheSample() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var items = new ArrayList<ExactEquipmentState>();
        for (int i = 0; i < 33; i++) {
            var id = new SubjectId(i == 32 ? "item:zz-healthy" : "item:old-" + String.format("%02d", i));
            var tool = new ExactItemStack(id, HOME, "minecraft:wooden_hoe", 1,
                    new InventoryCustody.Actor(resident().id()), new ItemCondition(59, i == 32 ? 0 : 58));
            items.add(ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, id), tool,
                    Map.of(owner(CanonicalOwnerId.Kind.CULTIVATION, HOME), Set.of(ActorActivityKind.FIELD_HARVEST))));
        }
        var complete = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(),
                input.bindings(), input.publications(), input.stock(), input.stores(), input.household(), input.living(), input.staffing(),
                input.stations(), input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), items);
        var facts = node(FrontierV3EconomyGraph.build(complete), "source:field:WHEAT_FIELD/tool").facts();
        assertEquals(true, facts.get("observedToolsTruncated"));
        assertEquals(33, facts.get("observedToolCount"));
        assertEquals(1L, facts.get("serviceableObservedToolCount"));
        assertEquals(58L, facts.get("observedUsableWear"));
        assertFalse(facts.get("observedTools").toString().contains("zz-healthy"), "the complete count must not depend on the displayed prefix");
    }
    @Test void installedMachineDoesNotInventRecipePlannerAndMissingPublicationsStayUnknown() {
        var graph = FrontierV3EconomyGraph.build(snapshot(false, new ResourceCustody.Actor(resident().id()), List.of()));
        var smelting = RULES.production().recipes().stream().filter(recipe -> recipe.capability() == ProductionStationSpec.Capability.SMELTING).findFirst().orElseThrow();
        var recipe = node(graph, "recipe:" + smelting.id().value());
        assertEquals("NOT_CONNECTED", recipe.connection());
        assertTrue(recipe.reasons().contains("NO_REGISTERED_RECIPE_PLANNER"));
        assertEquals("UNKNOWN", node(graph, "need:ammunition").observation());
        assertFalse(node(graph, "need:ammunition").facts().containsKey("target"), "missing security publication is not a zero military need");
        assertEquals("UNKNOWN", recipe.observation());
        assertEquals("UNKNOWN", node(graph, "need:nutrition").observation());
        assertFalse((boolean) node(graph, "need:nutrition").facts().get("demandKnown"));
    }
    @Test void carriedInputsDoNotPretendToBeStoredAndOneFuelAlternativeIsEnough() {
        var carried = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var graph = FrontierV3EconomyGraph.build(carried);
        var bread = node(graph, "recipe:" + BakeryRecipes.BREAD.value());
        assertEquals("CONNECTED", bread.connection());
        assertEquals("WAITING", bread.observation());
        assertTrue(bread.reasons().contains("INSUFFICIENT_UNCLAIMED_STORED_INPUTS"));
        assertEquals(3, node(graph, "item:minecraft:wheat").facts().get("totalOwned"));
        assertEquals(0, node(graph, "item:minecraft:wheat").facts().get("storedUnclaimed"));
        var depot = new SubjectId("container:depot");
        var stored = FrontierV3EconomyGraph.build(snapshot(true, new ResourceCustody.Container(depot), List.of(store(depot))));
        var supplied = node(stored, bread.id());
        assertFalse(supplied.reasons().contains("INSUFFICIENT_UNCLAIMED_STORED_INPUTS"));
        assertFalse(supplied.reasons().contains("NO_STORED_FUEL_OR_REMAINING_BURN"), "Coal alone must suffice even though logs are also admitted fuels");
        var fuelEdges = stored.edges().stream().filter(edge -> edge.to().equals(bread.id() + "/fuel")).toList();
        assertTrue(fuelEdges.size() > 1);
        assertTrue(fuelEdges.stream().allMatch(edge -> edge.relation().equals("FUEL_ALTERNATIVE")));
        assertEquals(3L, carried.stock().orElseThrow().resources().totalQuantity(HOME, "minecraft:wheat"), "Projection must not consume or relocate inputs");
        assertEquals(0, node(FrontierV3EconomyGraph.build(carried), "item:minecraft:wheat").facts().get("storedUnclaimed"), "An older snapshot remains stable after a newer export");
    }
    @Test void noLivingConsumersDoNotAppearBlockedByMissingProductionInputs() {
        var input = snapshot(true, new ResourceCustody.Actor(resident().id()), List.of());
        var emptyHome = new FrontierV3EconomyGraphSnapshot(input.incarnation(), input.world(), input.home(), input.tick(), input.rules(), input.bindings(), input.publications(),
                input.stock(), input.stores(), input.household(), List.of(), input.staffing(), input.stations(), input.fields(), input.forest(), input.mining(), input.clinical(), input.security(), input.equipment());
        var bread = node(FrontierV3EconomyGraph.build(emptyHome), "recipe:" + BakeryRecipes.BREAD.value());
        assertEquals("SATISFIED", bread.observation());
        assertFalse(bread.reasons().contains("INSUFFICIENT_UNCLAIMED_STORED_INPUTS"));
    }
    @Test void cyclicWearDependenciesExportWithoutRecursionAndReportsRetireTogether(@TempDir Path directory) throws Exception {
        var graph = FrontierV3EconomyGraph.build(snapshot(true, new ResourceCustody.Actor(resident().id()), List.of()));
        assertFalse(((List<?>) node(graph, "need:guard-weapons").facts().get("demands")).isEmpty(),
                "the actual JSON writer must handle a published funded weapon need, not only empty or missing publications");
        assertTrue(graph.edges().stream().anyMatch(edge -> edge.relation().equals("WEAR_REQUIRES_RENEWAL")));
        for (var edge : graph.edges()) { assertNotNull(node(graph, edge.from())); assertNotNull(node(graph, edge.to())); }
        var files = new ArrayList<Path>();
        for (int i = 0; i < 10; i++) {
            var file = FrontierV3EconomyGraphCommands.write(directory, graph); files.add(file);
            Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(100 + i));
        }
        try (var stream = Files.list(directory)) { assertEquals(24, stream.count()); }
        for (var retired : files.subList(0, 2)) for (var suffix : List.of("", ".mmd", ".txt")) assertFalse(Files.exists(Path.of(retired + suffix)));
        var file = files.getLast();
        assertTrue(Files.readString(Path.of(file + ".mmd")).startsWith("flowchart LR\n"));
        assertEquals(1, JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("metadata").get("schema").getAsInt());
    }
}
