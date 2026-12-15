package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.SourceProductionView;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3TradeDiagnosticBudgetTest {
    @Test void producerOutputDoesNotSpendTheAcceptedProgrammeAndUnknownIsNotZero() {
        var world = new WorldId("test:remaining"); var home = new SubjectId("settlement:test");
        var producer = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, home);
        var economy = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home);
        var limit = List.of(new FiniteProductionCapacity.Limit(3, 3));
        var witness = new CultivationProductionWitness(producer, ResourceSiteKind.WHEAT_FIELD, 0, 0, 0,
                Map.of(new SubjectId("field:test"), 1L), 1000, Map.of("resident:test", 1000L),
                List.of(new SupplyPlanner.OutputRelease(10, 3)), limit,
                new FiniteProductionCapacity(Map.of("tool:test", 3L), limit), limit, List.of());
        var request = SourceProductionRequest.selected(witness, 3);
        var plan = new SettlementProductionPlan(economy, 7, Set.of(), Set.of(), List.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(), List.of(request));
        var stock = new ResourceStockGenesis(home, FungibleResourceLedger.empty(), List.of()).initial(world);
        var admitted = stock.apply(new ResourceAllocationChanged(stock.owner(),
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 7), plan));
        var programme = new ProductionExecutionProgramme(economy, 1, 100, Map.of(witness.process(), 3L), Map.of());
        var rules = FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        for (long produced : List.of(0L, 1L, 3L)) {
            var fields = new CultivationOwnerState(producer, produced, 0, new ResourceSiteState(Map.of(), Map.of(), Map.of()),
                    Map.of(), Optional.empty(), 0, 0, Map.of(), Map.of(), 0,
                    Map.of(ResourceSiteKind.WHEAT_FIELD, produced), Map.of(ResourceSiteKind.WHEAT_FIELD, produced == 0 ? 0L : 1L));
            for (var publication : List.of(stock, admitted)) {
                var view = SourceProductionView.describe(request, Optional.of(publication), Optional.of(fields),
                        Optional.empty(), Optional.empty(), rules, List.of());
                var json = JsonParser.parseString(FrontierV3ServerDiagnostic.jsonTree(view.facts()).toString()).getAsJsonObject();
                assertTrue(json.get("remainingOutputItemsKnown").getAsBoolean());
                assertEquals(3 - produced, json.get("remainingOutputItems").getAsLong());
                assertEquals("PRODUCER_PROGRESS_AGAINST_SELECTED_REQUEST", json.get("remainingOutputItemsOrigin").getAsString());
                assertEquals(publication.allocations().sequence(), json.get("stockPlanSequence").getAsLong());
                assertEquals(produced, json.get("producerRevision").getAsLong());
                assertEquals(3L, programme.remaining().get(witness.process()), "a diagnostic cannot charge producer progress against programme admission");
            }
        }
    }

    @Test void sourceRequestHeaderPreservesOrderBoundsAndUnknownValuesThroughRealJson() {
        var world = new io.farfrontier.palemirror.frontier.v3.api.WorldId("test:diagnostic");
        var home = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("settlement:test");
        var bindings = new FrontierV3SecurityOwners.Bindings(world);
        var rules = io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets.installed("frontier-v3-clinical-care-r35");
        var producer = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(world,
                io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.CULTIVATION, home);
        var limit = java.util.List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity.Limit(3, 3));
        var witness = new io.farfrontier.palemirror.frontier.v3.model.ownership.CultivationProductionWitness(producer,
                io.farfrontier.palemirror.frontier.v3.model.ResourceSiteKind.WHEAT_FIELD, 0, 0, 0,
                java.util.Map.of(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("field:test"), 1L), 1000,
                java.util.Map.of("resident:test", 1000L),
                java.util.List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.OutputRelease(10, 3)),
                limit, new io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity(java.util.Map.of("tool:test", 3L), limit), limit, java.util.List.of());
        for (int count : java.util.List.of(0, 32, 33)) {
            var requests = java.util.stream.IntStream.range(0, count).mapToObj(index ->
                    new io.farfrontier.palemirror.frontier.v3.model.ownership.SourceProductionRequest(
                            new io.farfrontier.palemirror.frontier.v3.api.SubjectId("request:" + index), witness, 3)).toList();
            var owner = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(world,
                    io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home);
            var plan = new io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementProductionPlan(owner, 7,
                    java.util.Set.of(), java.util.Set.of(), java.util.List.of(), java.util.Map.of(), java.util.List.of(),
                    new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(java.util.Map.of()),
                    java.util.Map.of(), java.util.List.of(), java.util.List.of(), java.util.List.of(), requests);
            var header = new JsonObject();
            FrontierV3TradeDiagnostic.sourceHeader(header, bindings, home, java.util.Optional.of(plan), rules, java.util.List.of());
            var decoded = JsonParser.parseString(FrontierV3ServerDiagnostic.encodeTrade(header)).getAsJsonObject();
            assertEquals(7, decoded.get("productionPlanSequence").getAsLong());
            assertTrue(decoded.get("productionPlanKnown").getAsBoolean());
            assertEquals(count, decoded.get("sourceRequestCount").getAsInt());
            assertEquals(count > 32, decoded.get("sourceRequestsTruncated").getAsBoolean());
            var rows = decoded.getAsJsonArray("sourceRequests");
            assertEquals(Math.min(32, count), rows.size());
            for (int index = 0; index < rows.size(); index++) {
                var row = rows.get(index).getAsJsonObject();
                assertEquals("request:" + index, row.get("id").getAsString());
                assertEquals("OWNER_PUBLICATION_PENDING", row.get("status").getAsString());
                assertFalse(row.get("remainingOutputItemsKnown").getAsBoolean());
                assertFalse(row.has("remainingOutputItems"), "unknown producer output is not zero");
            }
        }
        var absent = new JsonObject();
        FrontierV3TradeDiagnostic.sourceHeader(absent, bindings, home, java.util.Optional.empty(), rules, java.util.List.of());
        assertFalse(JsonParser.parseString(absent.toString()).getAsJsonObject().get("productionPlanKnown").getAsBoolean());
        assertEquals("unknown_settlement", FrontierV3TradeDiagnostic.diagnostic(bindings, home, 0, rules).get("status").getAsString());
        assertEquals("unknown_settlement", FrontierV3TradeDiagnostic.productionModel(bindings, home, rules, java.util.List.of()).get("status").getAsString());
    }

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
