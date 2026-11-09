package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3GoodsParticipantDiagnosticJsonTest {
    @Test void numerousDeclaredStoresCannotHideCurrentEconomyOrCompletedSaleScope() {
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:large-storage-diagnostic"),41));
        var home=state.bootstrap().settlements().getFirst().id();
        var bounds=state.bootstrap().bounds();
        for(int index=0;index<120;index++) {
            var id=new SubjectId("container:diagnostic-budget-"+index+"-"+"x".repeat(80));
            var station=SurfaceAnchor.at(bounds.minX()+16+index*2,63,bounds.minZ()+32);
            var endpoint=new ShipmentEndpoint.Storage(home,id,station,java.util.Optional.empty(),station);
            var record=ContainerRecord.storage(id,home,27,StorageBlockKind.CHEST,
                    new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),0,ResourceStorageRole.WAREHOUSE));
            state=new ResourceStorageDeclared(record,station.support().offset(1,1,0)).apply(state,home);
        }
        var participant=state.companies().goodsTrade().participants().participants().get(home);
        var checkpoint=new CheckpointImage(state.bootstrap().worldId(),new Revision(0),SimInstant.ZERO,new byte[]{1},List.of(),List.of());
        var before=state;
        var rendered=FrontierV3GoodsParticipantDiagnosticJson.render(checkpoint,state,participant);
        var parsed=JsonParser.parseString(rendered).getAsJsonObject();
        assertEquals("ok",parsed.get("status").getAsString());
        assertTrue(parsed.get("declaredStorageCount").getAsInt()>=120);
        assertTrue(parsed.has("stocks")&&parsed.has("availableMoneyRaw")&&parsed.has("economicPublication"));
        assertEquals("RETAINED_PRICE_HISTORY_NOT_LIFETIME",parsed.get("completedSalesScope").getAsString());
        assertTrue(parsed.has("completedCommodities"));
        assertFalse(parsed.has("declaredStorages"));
        assertTrue(parsed.getAsJsonArray("omittedSections").asList().stream()
                .anyMatch(value->value.getAsString().equals("declaredStorages")));
        assertTrue(rendered.getBytes(StandardCharsets.UTF_8).length<=FrontierV3DiagnosticJson.MAX_BYTES);
        assertEquals(before,state,"formatting cannot adopt or materialize any store");
    }

    @Test void reserveReportSurvivesLargeOptionalTradeDetailWithoutClaimingItIsEmpty() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reserve-diagnostic"),
                20260918065L, FrontierRulesets.marketQuarryGraybox()));
        var checkpoint = new CheckpointImage(state.bootstrap().worldId(), new Revision(0), new SimInstant(0), new byte[]{1}, List.of(), List.of());
        var participant = state.companies().goodsTrade().participants().participants().get(new SubjectId("settlement:6"));
        var awaiting = JsonParser.parseString(FrontierV3GoodsParticipantDiagnosticJson.render(checkpoint, state, participant)).getAsJsonObject();
        assertEquals("AWAITING_PLAN", awaiting.getAsJsonObject("economicPublication").get("status").getAsString());
        assertTrue(awaiting.getAsJsonArray("reserves").isEmpty(), "diagnostics cannot manufacture an unpublished plan");
        state = io.farfrontier.palemirror.frontier.v3.process.AcceptedEconomyFixture.publish(state, participant.party().id(), 0);
        String rendered = FrontierV3GoodsParticipantDiagnosticJson.render(checkpoint, state, participant);
        var parsed = JsonParser.parseString(rendered).getAsJsonObject();
        assertEquals("ok", parsed.get("status").getAsString());
        assertEquals(4, parsed.getAsJsonArray("reserves").size());
        assertEquals(0, parsed.get("assessedAtTick").getAsLong());
        var financial = parsed.getAsJsonObject("financialReport");
        assertEquals("SINCE_ACCOUNT_REGISTRATION", financial.get("scope").getAsString());
        assertEquals(financial.get("openingBalanceRaw"), financial.get("balanceRaw"));
        assertEquals(0, financial.get("receivedRaw").getAsLong());
        assertEquals(0, financial.get("paidRaw").getAsLong());
        assertEquals("RETAINED_PRICE_HISTORY_NOT_LIFETIME", parsed.get("completedSalesScope").getAsString());
        assertTrue(parsed.has("sourcingInputs") || parsed.getAsJsonArray("omittedSections").asList().stream()
                .anyMatch(value -> value.getAsString().equals("sourcingInputs")),
                "bounded reports must explicitly identify omitted decision inputs");
        assertTrue(rendered.getBytes(StandardCharsets.UTF_8).length <= FrontierV3DiagnosticJson.MAX_BYTES);
        var bounded = FrontierV3DiagnosticDetailBudget.finish("{\"status\":\"ok\",\"reserves\":" + parsed.get("reserves"),
                List.of(new FrontierV3DiagnosticDetailBudget.Section("orders", "[\"" + "x".repeat(9000) + "\"]")));
        var result = JsonParser.parseString(bounded).getAsJsonObject();
        assertFalse(result.has("orders")); assertEquals("orders", result.getAsJsonArray("omittedSections").get(0).getAsString());
        assertEquals(parsed.get("reserves"), result.get("reserves"));
    }
}
