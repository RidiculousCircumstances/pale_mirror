package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentState;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ForecastEvidenceTest {
    @Test void forecastPublicationRetainsActualWorkerIdsAndExactToolCustodyInJson() {
        var first = new SubjectId("resident:town-1");
        var second = new SubjectId("resident:town-2");
        var permissions = new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(second, first),
                ResidentWorkKind.PRODUCTION, Set.of(second)));
        var roster = JsonParser.parseString(new Gson().toJson(FrontierV3ForecastEvidence.permissionFacts(permissions))).getAsJsonObject();
        assertEquals("[\"resident:town-1\",\"resident:town-2\"]", roster.get("AGRICULTURE").toString());
        assertEquals("[\"resident:town-2\"]", roster.get("PRODUCTION").toString());

        var home = new SubjectId("settlement:town");
        var id = new SubjectId("item:hoe");
        var owner = new CanonicalOwnerId(new WorldId("test:forecast"), CanonicalOwnerId.Kind.EXACT_CUSTODY, id);
        var tool = new ExactItemStack(id, home, "minecraft:stone_hoe", 1, new InventoryCustody.Actor(first), new ItemCondition(131, 27));
        var activity = new CanonicalOwnerId(owner.world(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home);
        var equipment = ExactEquipmentState.fresh(owner, tool, Map.of(activity, Set.of(ActorActivityKind.FIELD_HARVEST)));
        var fact = JsonParser.parseString(new Gson().toJson(FrontierV3ForecastEvidence.equipmentFact(equipment))).getAsJsonObject();
        assertEquals(id.value(), fact.get("id").getAsString());
        assertEquals("minecraft:stone_hoe", fact.get("item").getAsString());
        assertEquals(104, fact.get("remaining").getAsInt());
        assertTrue(fact.get("usable").getAsBoolean());
        assertEquals("Actor", fact.get("custody").getAsString());
        assertEquals(first.value(), fact.get("holder").getAsString());
    }

    @Test void publicationSeparatesActualAdvisedInputsAndServiceFromGoodsOutput() {
        var wheat = new SupplyPlanner.Process("field", "minecraft:wheat", 1, Map.of(), 0, Map.of(), 0, 1, 1, 10, 1, Map.of("worker", 50L));
        var bread = new SupplyPlanner.Process("bake", "minecraft:bread", 2, Map.of("minecraft:wheat", 3), 1,
                Map.of("minecraft:oak_planks", 10L), 0, 1, 1, 10, 1, Map.of("worker", 50L));
        var repair = new SupplyPlanner.Process("repair", "service:repair:hoe", 1, Map.of("minecraft:iron_ingot", 1),
                0, Map.of(), 0, 1, 1, 1, 1, Map.of("worker", 50L));
        var chain = List.of(new ProductionChainAllocation.PlannedProcess("field", wheat.product(), 2, Map.of(), Map.of()),
                new ProductionChainAllocation.PlannedProcess("bake", bread.product(), 2,
                        Map.of("minecraft:wheat", 6L), Map.of("minecraft:oak_planks", 1L)),
                new ProductionChainAllocation.PlannedProcess("repair", repair.product(), 1, Map.of("minecraft:iron_ingot", 1L), Map.of()));
        var missing = new TreeSet<String>();
        var rows = FrontierV3ForecastEvidence.plannedFlows(chain, Map.of("field", wheat, "bake", bread, "repair", repair), Set.of("field"), missing);
        assertEquals(2L, rows.get(new FrontierV3ForecastEvidence.Output("minecraft:wheat", "EXTRACTION")));
        assertEquals(4L, rows.get(new FrontierV3ForecastEvidence.Output("minecraft:bread", "PRODUCTION_OUTPUT")));
        assertEquals(6L, rows.get(new FrontierV3ForecastEvidence.Output("minecraft:wheat", "PRODUCTION_INPUT")));
        assertEquals(1L, rows.get(new FrontierV3ForecastEvidence.Output("minecraft:oak_planks", "FUEL")));
        assertEquals(1L, rows.get(new FrontierV3ForecastEvidence.Output("minecraft:iron_ingot", "PRODUCTION_INPUT")));
        assertFalse(rows.containsKey(new FrontierV3ForecastEvidence.Output(repair.product(), "PRODUCTION_OUTPUT")));
        assertTrue(missing.isEmpty());
        var additional = FrontierV3ForecastEvidence.exportableOutput("minecraft:bread", 7);
        assertEquals("CARGO_EXPORT", additional.get("category"));
        assertEquals("EXPORTABLE_NEW_OUTPUT_CAPACITY", additional.get("type"));
        assertEquals(7, additional.get("quantity"));
    }

    @Test void materialWitnessDoesNotCountExistingLocalInputOrUnboundArrivalAsNewDelivery() {
        var station = Optional.of("station");
        var event = new ProductionMaterialWitness.Event("work", "bake", station, Optional.empty(), "minecraft:bread", 1, 1, 0, 10, 20);
        var supplies = List.of(
                new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.STOCK, "minecraft:wheat", 3, 0, Optional.empty(), Optional.empty()),
                new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.LOCAL_INPUT, "minecraft:wheat", 2, 0, Optional.empty(), station),
                new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.ARRIVAL, "minecraft:wheat", 1, 5, Optional.empty(), Optional.empty()),
                new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.STOCK, "minecraft:bread", 1, 0, Optional.empty(), Optional.empty()));
        var requirements = List.of(
                new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.INPUT, "minecraft:wheat", 6, 10, Optional.of("work"), station),
                new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.CONSUMER, "minecraft:bread", 1, 10, Optional.empty(), Optional.empty()));
        var witness = new ProductionMaterialWitness("test", List.of(event), supplies, requirements,
                List.of(new ProductionMaterialWitness.Transfer(0, 0, 3), new ProductionMaterialWitness.Transfer(1, 0, 2),
                        new ProductionMaterialWitness.Transfer(2, 0, 1), new ProductionMaterialWitness.Transfer(3, 1, 1)), List.of());
        assertEquals(Map.of("minecraft:wheat", 3L), FrontierV3ForecastEvidence.sharedMaterialDeliveries(witness));
    }
}
