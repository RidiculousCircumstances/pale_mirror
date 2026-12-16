package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.*;
import static io.farfrontier.palemirror.frontier.v3.process.AcceptedEconomyFixture.publish;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SettlementReservePlanningTest {
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:reserve-test"), 20260918065L, FrontierRulesets.marketQuarryGraybox()));
    }
}
