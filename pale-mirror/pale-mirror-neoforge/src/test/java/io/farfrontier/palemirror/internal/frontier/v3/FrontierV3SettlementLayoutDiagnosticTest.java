package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import com.google.gson.JsonParser;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FrontierV3SettlementLayoutDiagnosticTest {
    @Test void layoutAnchorsHaveTheirOwnBoundedViewIndependentOfEconomicDetail() {
        var world=new WorldId("frontier:compact-layout");
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(world,139,
                io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38")));
        var checkpoint=new CheckpointImage(world,new io.farfrontier.palemirror.frontier.v3.api.Revision(0),new SimInstant(0),new byte[]{1},List.of(),List.of());
        var rendered=FrontierV3DiagnosticJson.render("settlement_layout","settlement:1",checkpoint,state,Optional.empty());
        var json=JsonParser.parseString(rendered.substring(FrontierV3DiagnosticJson.PREFIX.length())).getAsJsonObject();
        assertEquals("ok",json.get("status").getAsString());
        assertTrue(rendered.length()<8192);
        assertTrue(json.getAsJsonObject("layout").getAsJsonObject("facilities").getAsJsonObject("HALL").getAsJsonObject("facadeView").has("x"));
        assertFalse(json.has("resourceSites"));
        var absent=JsonParser.parseString(FrontierV3DiagnosticJson.render("settlement_layout","settlement:999",checkpoint,state,Optional.empty())
                .substring(FrontierV3DiagnosticJson.PREFIX.length())).getAsJsonObject();
        assertEquals("not_found",absent.get("status").getAsString());
        assertTrue(FrontierV3DiagnosticView.accepts("settlement_layout","settlement:1"));
        assertFalse(FrontierV3DiagnosticView.accepts("settlement_layout",""));
    }

}
