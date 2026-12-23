package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class FrontierV3PerformanceDiagnosticBudgetTest {
    @Test void largeRegionalDetailsCannotReplaceEssentialHostAndReadyCounters() {
        var value = new JsonObject(); value.addProperty("status", "ok");
        var ready = new JsonObject(); ready.addProperty("queued", 700); ready.addProperty("currentQueued", 20);
        var areas = new JsonObject();
        var stages = new JsonArray();
        var world = new JsonObject(); world.addProperty("owner", "world"); world.addProperty("stage", "HOST_TICK");
        world.addProperty("kind", "minecraft-complete-tick"); world.addProperty("samples", 300);
        stages.add(world);
        for (int i=1; i<=100; i++) {
            var local = new JsonObject(); local.addProperty("depth", i); local.addProperty("detail", "ж".repeat(600));
            areas.add("settlement:"+i, local);
            var row = new JsonObject(); row.addProperty("owner", "settlement:"+i); row.addProperty("stage", "PHYSICAL");
            row.addProperty("kind", "economy-exclusive/allocation"); row.addProperty("detail", "ж".repeat(600)); stages.add(row);
        }
        ready.add("ordinaryByHome", areas); value.add("economicReady", ready);
        var metrics = new JsonObject(); metrics.add("stages", stages); value.add("metrics", metrics);
        var inputs = new JsonObject(); inputs.add("marketByHome", areas.deepCopy()); value.add("economicInputs", inputs);
        assertFalse(FrontierV3PerformanceDiagnostic.fits(value.toString(), 65536));
        assertEquals(1, FrontierV3PerformanceDiagnostic.area(ready,"settlement:1",true).getAsJsonObject("ordinaryByHome").get("depth").getAsInt());
        var bounded = JsonParser.parseString(FrontierV3PerformanceDiagnostic.bounded(value.deepCopy(),65536)).getAsJsonObject();
        assertTrue(FrontierV3PerformanceDiagnostic.fits(bounded.toString(),65536));
        assertEquals("ok", bounded.get("status").getAsString());
        assertEquals(700, bounded.getAsJsonObject("economicReady").get("queued").getAsInt());
        assertEquals(20, bounded.getAsJsonObject("economicReady").get("currentQueued").getAsInt());
        assertEquals(world, bounded.getAsJsonObject("metrics").getAsJsonArray("stages").get(0));
        assertEquals("economic_area", bounded.get("areaDetailView").getAsString());
        assertTrue(bounded.getAsJsonArray("omittedDetails").size() >= 3);
    }
    @Test void smallHostResponseRetainsItsExactExistingSchema() {
        var value = JsonParser.parseString("{\"status\":\"ok\",\"economicReady\":{\"queued\":2}}").getAsJsonObject();
        assertEquals(value.toString(), FrontierV3PerformanceDiagnostic.bounded(value,65536));
        assertFalse(value.has("omittedDetails"));
    }
    @Test void completeTickHistogramRetainsOnlyIndependentCumulativeCounts() {
        var metrics = new FrontierV3PerformanceMetrics();
        var host = io.farfrontier.palemirror.frontier.v3.kernel.FrontierExecutionMetrics.Stage.HOST_TICK;
        var before = metrics.completeTickHistogram();
        assertEquals(64, before.length);
        assertEquals(0, java.util.Arrays.stream(before).sum());
        metrics.begin(host, "minecraft-complete-tick", "world").close();
        metrics.begin(host, "minecraft-complete-tick", "world").close();
        var after = metrics.completeTickHistogram();
        assertEquals(2, java.util.Arrays.stream(after).sum());
        java.util.Arrays.fill(after, 0L);
        assertEquals(2, java.util.Arrays.stream(metrics.completeTickHistogram()).sum());
    }
}
