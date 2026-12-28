package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Raw work is dated by the stock that is left, for every material in the same way. */
class RawSupplyDatesTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-solo-30-r19");
    private static final long NOW = 50_000;
    private static final long HORIZON = RULES.residentLife().dayTicks() * RULES.goodsTrade().supplyPlanning().economics().orElseThrow().horizonDays();

    private static OptionalLong due(Map<String, Long> missing, Map<String, Integer> stored, String item) {
        return new RawSupplyDates(RULES, missing, stored, NOW).due(item);
    }

    @Test void anEmptyStoreIsDueNowAndAFullerOneLater() {
        assertEquals(OptionalLong.of(NOW), due(Map.of("minecraft:raw_iron", 5L), Map.of(), "minecraft:raw_iron"));
        assertEquals(OptionalLong.of(NOW + HORIZON / 2 - RULES.goodsTrade().supplyPlanning().commodities().get("minecraft:raw_iron").leadTicks()), due(Map.of("minecraft:raw_iron", 5L), Map.of("minecraft:raw_iron", 5), "minecraft:raw_iron"));
        assertEquals(OptionalLong.empty(), due(Map.of(), Map.of(), "minecraft:raw_iron"));
    }

    @Test void charcoalInStoreCoversMissingCoal() {
        assertEquals(OptionalLong.of(NOW), due(Map.of("minecraft:coal", 9L), Map.of("minecraft:oak_log", 40), "minecraft:coal"), "timber is not yet fuel");
        assertTrue(due(Map.of("minecraft:coal", 9L), Map.of("minecraft:charcoal", 40), "minecraft:coal").getAsLong() > NOW + HORIZON / 3);
    }
}
