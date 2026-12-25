package io.farfrontier.palemirror.frontier.v3.model.clinical;

import io.farfrontier.palemirror.frontier.v3.api.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClinicalWoundTest {
    @Test void recoveryIsPartitionIndependentAndDressingCannotRenewItsBudget(){
        var rules=ClinicalRules.initial();var actor=new SubjectId("resident:wound");
        var wound=ClinicalWound.observed(actor,FixedScalar.whole(9),FixedScalar.whole(20),0).dressed(700,rules.coverageUnits(),1,0);
        long whole=wound.recoveryUnits(12345,1000,rules);var split=wound;
        for(int tick=1;tick<=12345;tick++){long amount=split.recoveryUnits(tick,1000,rules);split=split.observe(new FixedScalar(split.observedHealth()+amount),tick);}
        assertEquals(wound.observedHealth()+whole,split.observedHealth());
        var tiny=new ClinicalWound(actor,19*FixedScalar.SCALE,20*FixedScalar.SCALE,FixedScalar.SCALE-1,1,700,1,0);
        assertTrue(tiny.recoveryUnits(1,1000,rules)>=1000,"a tiny dressing remainder cannot suppress ordinary healing");
        var fresh=wound.observe(FixedScalar.whole(8),1);assertEquals(wound.untreated()+FixedScalar.SCALE,fresh.untreated());assertEquals(wound.dressed(),fresh.dressed());
        assertThrows(IllegalArgumentException.class,()->fresh.dressed(700,rules.coverageUnits(),wound.harmRevision(),2));
        assertTrue(rules.quality(100,true)>rules.quality(0,false));assertTrue(rules.procedureTicks(100)<rules.procedureTicks(0));
    }
}
