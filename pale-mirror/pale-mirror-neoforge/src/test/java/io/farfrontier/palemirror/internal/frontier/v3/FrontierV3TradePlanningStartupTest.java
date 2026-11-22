package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** No selected option exists before the first worker slice or after market withdrawal. */
class FrontierV3TradePlanningStartupTest {
    @Test void anEmptyMarketCanBeReconciledBeforeAnyCursorHasRun() {
        var boot = FrontierBootstrapper.create(new WorldId("test:trade-startup"), 140);
        var home = boot.settlements().getFirst().id();
        var participant = GoodsParticipantDeclarations.initial(boot).participants().get(home);
        var buyer = TradeOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.TRADE, home), Set.of(boot.settlements().getFirst().residents().getFirst().id()), participant);
        var single = new FrontierV3OwnedTradePlanning(() -> {});
        var singleInput = new FrontierV3OwnedTradePlanning.Input(null, buyer, null, null, null, Map.of(), null, null, List.of(), 0);
        assertDoesNotThrow(() -> { single.reconcile(singleInput); });
        assertEquals(0, single.observation().get("candidates"));
        var group = new FrontierV3OwnedGroupTradePlanning(() -> {});
        var groupInput = new FrontierV3OwnedGroupTradePlanning.Input(null, buyer, null, Map.of(), null, null, List.of(), 0, List.of());
        assertDoesNotThrow(() -> { group.reconcile(groupInput); });
        assertTrue(group.complete());
    }
}
