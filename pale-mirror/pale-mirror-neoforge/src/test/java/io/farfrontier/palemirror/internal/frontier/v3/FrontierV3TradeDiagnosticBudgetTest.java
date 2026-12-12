package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3TradeDiagnosticBudgetTest {
    @Test void deliveryDemandWithFuelAndMaintenanceSlotsDoesNotReflectIntoJdkPrimitiveOptionals() {
        var home = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:test");
        var at = new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(
                new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(0, 64, 0));
        var station = new io.farfrontier.palemirror.frontier.v3.model.ProductionStationSpec(
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("station:test"),
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("building:test"),
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:test"),
                io.farfrontier.palemirror.frontier.v3.model.ProductionEquipment.BENCH,
                io.farfrontier.palemirror.frontier.v3.model.ProductionStationSpec.Capability.BAKING,
                new io.farfrontier.palemirror.frontier.v3.model.ProductionStationSpec.WorkplaceId("work"), at,
                new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(new io.farfrontier.palemirror.frontier.v3.model.BlockPosition(0, 64, 1)),
                io.farfrontier.palemirror.frontier.v3.model.FacilityFacing.NORTH, java.util.List.of(0), 1,
                java.util.OptionalInt.of(2), java.util.OptionalInt.empty());
        var route = new io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpoint.ProductionPort(home, station,
                io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder.StationPort.FUEL, at);
        var encoded = FrontierV3ServerDiagnostic.jsonTree(java.util.Map.of("route", route,
                "tick", java.util.OptionalLong.of(42), "rate", java.util.OptionalDouble.of(0.5))).getAsJsonObject();
        assertEquals(2, encoded.getAsJsonObject("route").getAsJsonObject("spec").get("fuelSlot").getAsInt());
        assertEquals(42, encoded.get("tick").getAsLong());
        assertEquals(0.5, encoded.get("rate").getAsDouble());
        assertFalse(encoded.getAsJsonObject("route").getAsJsonObject("spec").has("maintenanceSlot"));
    }

    @Test void allocationWitnessSerializesWithoutReflectingIntoJdkOptional() {
        var witness = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Footprint(
                java.util.Map.of("minecraft:wheat", 3L), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of());
        var present = FrontierV3ServerDiagnostic.jsonTree(java.util.Map.of("footprint", java.util.Optional.of(witness))).getAsJsonObject();
        assertEquals(3, present.getAsJsonObject("footprint").getAsJsonObject("stockDraw").get("minecraft:wheat").getAsLong());
        var absent = FrontierV3ServerDiagnostic.jsonTree(java.util.Map.of("footprint", java.util.Optional.empty())).getAsJsonObject();
        assertFalse(absent.has("footprint") && absent.get("footprint").isJsonObject());
    }

    @Test void oversizedOptionalMarketHistoryDoesNotHideAcceptedOrderOrCurrentStatus() {
        var value = new JsonObject();
        value.addProperty("status", "ok"); value.addProperty("active", true);
        value.addProperty("productionPlanSequence", 42); value.addProperty("quantity", 21);
        var preparation = new JsonObject(); value.add("productionPreparation", preparation);
        for (String key : java.util.List.of("completedMarketAssessments", "marketAssessments")) {
            var assessments = new JsonObject();
            assessments.addProperty("candidateDetails", "ж".repeat(FrontierV3ServerDiagnostic.MAX_BYTES));
            preparation.add(key, assessments);
        }
        var encoded = FrontierV3ServerDiagnostic.encodeTrade(value);
        assertTrue(encoded.getBytes(StandardCharsets.UTF_8).length <= FrontierV3ServerDiagnostic.MAX_BYTES);
        var result = JsonParser.parseString(encoded).getAsJsonObject();
        assertEquals("ok", result.get("status").getAsString());
        assertTrue(result.get("active").getAsBoolean());
        assertEquals(42, result.get("productionPlanSequence").getAsLong());
        assertEquals(21, result.get("quantity").getAsInt());
        assertEquals(2, result.getAsJsonArray("omittedDetails").size());
        assertTrue(result.getAsJsonObject("productionPreparation").getAsJsonObject("marketAssessments").isEmpty());
        assertTrue(result.getAsJsonObject("productionPreparation").getAsJsonObject("completedMarketAssessments").isEmpty());
    }
}
