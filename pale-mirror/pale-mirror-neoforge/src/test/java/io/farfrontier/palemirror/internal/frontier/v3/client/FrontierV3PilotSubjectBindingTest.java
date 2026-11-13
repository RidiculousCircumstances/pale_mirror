package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PilotSubjectBindingTest {
    private static JsonObject json(String text) { return JsonParser.parseString(text).getAsJsonObject(); }
    @Test void unreadOrAmbiguousCandidatesCannotProduceAConvenientWinner() {
        var roster = json("""
{"homeGuardRosterTruncated":false,"homeGuardRoster":[{"actor":"resident:1-1"},{"actor":"resident:1-2"}]}
""");
        var first = json("""
{"id":"resident:1-1","guardMethod":"CROSSBOW"}
""");
        var second = json("""
{"id":"resident:1-2","guardMethod":"CROSSBOW"}
""");
        var expected = json("""
{"guardMethod":"CROSSBOW"}
""");
        assertNull(FrontierV3PilotSubjectBinding.select(roster, Map.of("resident:1-1", first), expected));
        assertThrows(IllegalStateException.class, () -> FrontierV3PilotSubjectBinding.select(roster,
                Map.of("resident:1-1", first, "resident:1-2", second), expected));
        second.addProperty("guardMethod", "MELEE");
        assertEquals("resident:1-1", FrontierV3PilotSubjectBinding.select(roster, Map.of("resident:1-1", first, "resident:1-2", second), expected));
        roster.addProperty("homeGuardRosterTruncated", true);
        assertThrows(IllegalStateException.class, () -> FrontierV3PilotSubjectBinding.select(roster,
                Map.of("resident:1-1", first, "resident:1-2", second), expected));
    }
    @Test void bindingDoesNotRewritePeerIdentitiesOrEmbeddedText() {
        var script=json("""
{"id":"resident:1-1","peer":"resident:1-2","note":"target resident:1-1","values":["resident:1-1",1]}
""");
        FrontierV3PilotSubjectBinding.bind(script,"resident:1-1","resident:1-8");
        assertEquals("resident:1-8",script.get("id").getAsString());
        assertEquals("resident:1-2",script.get("peer").getAsString());
        assertEquals("target resident:1-1",script.get("note").getAsString());
        assertEquals("resident:1-8",script.getAsJsonArray("values").get(0).getAsString());
    }
    @Test void aReloadWithTheSameOrdinalButAResetClockIsNotTheSameOperation() {
        var current=json("""
                {"combatRangedNativePreparation":{"attempt":7,"startedAt":101}}
                """);
        assertTrue(FrontierV3PilotRangedCover.samePreparation(current,7,101));
        assertFalse(FrontierV3PilotRangedCover.samePreparation(current,7,100));
        assertFalse(FrontierV3PilotRangedCover.samePreparation(current,8,101));
        current.add("combatRangedNativePreparation",com.google.gson.JsonNull.INSTANCE);
        assertFalse(FrontierV3PilotRangedCover.samePreparation(current,7,101));
    }

}
