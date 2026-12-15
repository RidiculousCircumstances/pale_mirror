package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3InspectionCardsTest {

    @Test
    void residentCardShowsNamedPersonAllSkillsAndActualCharacteristicWithoutGrantingRole() {
        var state = initial();
        var person = state.humanPopulation().residents().values().iterator().next();
        var card = FrontierV3ResidentCard.from(state, person.id(), 0L, FrontierV3MinecraftGoalNavigation.Observation.idle());
        var waiting = FrontierV3ResidentCard.from(state,person.id(),0L,
                new FrontierV3MinecraftGoalNavigation.Observation("WAITING","route-PLANNING",java.util.List.of(),java.util.List.of()));
        assertEquals("Role: Unassigned · Waiting for route",waiting.lines().get(2));
        assertEquals(person.name(), card.title());
        assertEquals(10, card.lines().size());
        assertEquals("Role: Unassigned · Idle", card.lines().get(2));
        assertEquals("Combat style: "+state.bootstrap().ruleset().melee().styles().require(person.combatStyle()).name(),card.lines().get(3));
        assertTrue(card.lines().get(6).contains("Agr " + person.skill(ResidentSkill.AGRICULTURE)));
        assertTrue(card.lines().get(6).contains("Med " + person.skill(ResidentSkill.MEDICINE)));
        assertTrue(card.lines().get(8).contains("Hunger ×"));
        assertTrue(card.lines().stream().allMatch(line -> line.length() <= 112));
    }

    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:inspection-cards"), 91L));
    }
}
