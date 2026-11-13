package io.farfrontier.palemirror.internal.frontier.v3.client;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3StockDeathScenarioTest {
    @Test void realDeathCarrierAcceptsItsPublishedGroundAnchorAndNamedPlayerButRejectsUnknownAnchor() throws java.io.IOException {
        var source=Files.readString(Path.of("..","tools","frontier-v3-test-pilot","scenarios","live-owned-guard-ranged-stock-death-pickup.json"));
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(source));
        var recovery=Files.readString(Path.of("..","tools","frontier-v3-test-pilot","scenarios","live-owned-guard-stock-death-recovery.json"));
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(recovery));
        var effectRecovery=Files.readString(Path.of("..","tools","frontier-v3-test-pilot","scenarios","live-owned-guard-stock-death-effect-recovery.json"));
        assertDoesNotThrow(()->FrontierV3TestPilotScenario.parse(effectRecovery));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("homeGroundPosition","unknownGroundPosition")));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("equipmentCustodyPosition","unknownEquipmentPosition")));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("player_inventory","unknown_player_inventory")));
        assertThrows(IllegalArgumentException.class,()->FrontierV3TestPilotScenario.parse(source.replace("\"mode\": \"cursor\"","\"mode\": \"unknown-source\"")));
    }
}
