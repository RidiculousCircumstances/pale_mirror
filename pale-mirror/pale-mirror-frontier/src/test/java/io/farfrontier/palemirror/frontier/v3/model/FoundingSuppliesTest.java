package io.farfrontier.palemirror.frontier.v3.model;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import org.junit.jupiter.api.Test;

class FoundingSuppliesTest {
    private static final SubjectId HOME = new SubjectId("settlement:1");

    @Test void foodAndFieldToolsFollowThePartySize() {
        var base = FrontierRulesets.installed("frontier-v3-natural-solo-30-r2");
        var thirty = FrontierRulesets.installed("frontier-v3-natural-solo-30-r3");
        assertEquals(60, bread(base)); assertEquals(300, bread(thirty), "two loaves a day for five days");
        assertEquals(8, hoes(thirty));
        var six = FoundingSupplies.forParty(base, "six", HOME, 6);
        assertEquals(60, bread(six)); assertEquals(2, hoes(six));
        assertThrows(IllegalArgumentException.class, () -> FoundingSupplies.forParty(base, "none", HOME, 0));
    }

    @Test void onlySuppliesDifferFromTheEarlierRules() {
        var base = FrontierRulesets.installed("frontier-v3-natural-solo-30-r2");
        var next = FrontierRulesets.installed("frontier-v3-natural-solo-30-r3");
        assertNotEquals(base.contentSha256(), next.contentSha256());
        assertEquals(base.tools(), next.tools()); assertEquals(base.fields(), next.fields());
        assertEquals(base.workCatalog(), next.workCatalog()); assertEquals(base.residentLife(), next.residentLife());
        assertEquals(base.production(), next.production()); assertEquals(base.labour(), next.labour());
    }

    private static int bread(FrontierRuleset rules) {
        return rules.initialSettlementStocks().stream().filter(stock -> stock.itemKind().equals(FoodCatalog.BREAD)).mapToInt(InitialSettlementStock::quantity).sum();
    }

    private static int hoes(FrontierRuleset rules) {
        return rules.extraction().nativeSources().orElseThrow().starterTools().stream()
                .filter(tool -> tool.itemKind().equals("minecraft:stone_hoe")).mapToInt(tool -> tool.quantity()).sum();
    }
}
