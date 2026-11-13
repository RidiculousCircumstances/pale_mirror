package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonParser;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3PilotNativeInputTest {
    @Test void actualPickupCarriersUsePlainPlayerInputsAndCannotSmuggleCanonicalCommands() throws java.io.IOException {
        var root=Path.of("..","tools","frontier-v3-test-pilot","scenarios");
        var source=Files.readString(root.resolve("live-owned-exact-creative-pickup.json"));
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(source));
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(Files.readString(root.resolve("live-owned-exact-creative-pickup-recovery.json"))));
        var declaration=JsonParser.parseString(source).getAsJsonObject();
        var input=declaration.getAsJsonArray("actions").asList().stream().map(value->value.getAsJsonObject())
                .filter(value->value.has("nativeInput")).findFirst().orElseThrow();
        for(var command:java.util.List.of("/kill @s","/give @p minecraft:cobblestone 64","/give @s minecraft:iron_sword[minecraft:custom_data={owner:1}] 1","/pale_mirror v3 building paste draft")) {
            input.addProperty("command",command);assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(declaration.toString()));
        }
        input.addProperty("command","/gamemode spectator");input.remove("nativeInput");
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(declaration.toString()));
        input.addProperty("command","/pale_mirror v3 building preview ordinary-draft");
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(declaration.toString()));
    }
}
