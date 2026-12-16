package io.farfrontier.palemirror.frontier.v3.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Closed current meal wire values, including refusal of the retired RETURN phase. */
class ResidentLifeStateCodecTest {
    @Test void residentLifeEnumsHaveStableClosedWireTags() {
        assertEquals(0, FrontierWireTags.tag(SettlementDailySchedule.Window.WORK));
        assertEquals(1, FrontierWireTags.tag(SettlementDailySchedule.Window.FREE));
        assertEquals(2, FrontierWireTags.tag(ResidentMeal.Phase.CONSUME));
        assertEquals(3, FrontierWireTags.tag(ResidentActivityChoice.Wait.HAND_OCCUPIED));
        assertEquals(4, FrontierWireTags.tag(ResidentMeal.Phase.CLEAR_ACCESS));
        assertEquals(10, FrontierWireTags.tag(ResidentMealResourceObligation.CustodyState.SOURCE_TAKE_PENDING));
        assertEquals(11, FrontierWireTags.tag(ResidentMealResourceObligation.CustodyState.ACTOR_PORTION));
        assertEquals(12, FrontierWireTags.tag(ResidentMealResourceObligation.CustodyState.ACTOR_CONSUMPTION_PENDING));
        assertThrows(IllegalArgumentException.class,
                () -> FrontierWireTags.require(ResidentMealResourceObligation.CustodyState.class, 0));
        assertEquals(5, FrontierWireTags.tag(ResidentMeal.Phase.MOVE_TO_DINING));
        assertEquals(ResidentMeal.Phase.MOVE_TO_DINING, FrontierWireTags.require(ResidentMeal.Phase.class, 5));
        assertThrows(IllegalArgumentException.class,
                () -> FrontierWireTags.require(ResidentMeal.Phase.class, 3), "retired RETURN tag must not become another meal phase");
    }

}
