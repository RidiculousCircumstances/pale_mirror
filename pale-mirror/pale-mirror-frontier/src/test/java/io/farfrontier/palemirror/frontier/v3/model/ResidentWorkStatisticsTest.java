package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidentWorkStatisticsTest {
    @Test void sourceOrderAndIntegerRoundingSurviveModifierChanges() {
        var skills=new EnumMap<ResidentSkill,Integer>(ResidentSkill.class);
        for(var skill:ResidentSkill.values())skills.put(skill,0);
        var combat=new io.farfrontier.palemirror.frontier.v3.model.combat.CombatProfile(
                new io.farfrontier.palemirror.frontier.v3.model.combat.CombatAttributes(0,0,0,0,0),
                Map.of(io.farfrontier.palemirror.frontier.v3.model.combat.CombatSkillId.EVASION,0,
                        io.farfrontier.palemirror.frontier.v3.model.combat.CombatSkillId.WEAPON_DEFENCE,0));
        var resident=new ResidentProfile(new SubjectId("resident:stats"),new SubjectId("household:stats"),
                new SubjectId("settlement:stats"),ResidentRole.CRAFTER,"Worker",0,skills,
                new io.farfrontier.palemirror.frontier.v3.model.combat.CombatStyleId("frontier:pressing"),combat);
        var operation=new WorkCatalog.Definition("minecraft:bread",WorkOperation.PRODUCE,HumanCapability.INDUSTRY,1);
        var catalog=new WorkCatalog(List.of(operation),1001,0,1,10000);
        var a=new ResidentWorkModifiers.Modifier(new SubjectId("modifier:a"),HumanCapability.INDUSTRY,1234);
        var z=new ResidentWorkModifiers.Modifier(new SubjectId("modifier:z"),HumanCapability.INDUSTRY,567);
        var input=new LinkedHashMap<SubjectId,ResidentWorkModifiers.Modifier>();input.put(z.sourceId(),z);input.put(a.sourceId(),a);
        var modifiers=new ResidentWorkModifiers(input);input.clear();
        assertEquals(700,speed(resident,operation,catalog,modifiers));
        assertEquals(567,speed(resident,operation,catalog,modifiers.without(a.sourceId())));
        assertEquals(700,speed(resident,operation,catalog,modifiers.without(a.sourceId()).with(a)));
        assertEquals(700,speed(resident,operation,catalog,modifiers.with(new ResidentWorkModifiers.Modifier(
                new SubjectId("modifier:irrelevant"),HumanCapability.AGRICULTURE,4000))));
        assertThrows(UnsupportedOperationException.class,()->modifiers.modifiers().clear());
    }
    private static int speed(ResidentProfile resident,WorkCatalog.Definition operation,WorkCatalog catalog,ResidentWorkModifiers modifiers) {
        return ResidentWorkStatistics.speedPermille(resident.withCharacteristics(resident.characteristics().withWorkModifiers(modifiers)),operation,catalog);
    }
}
