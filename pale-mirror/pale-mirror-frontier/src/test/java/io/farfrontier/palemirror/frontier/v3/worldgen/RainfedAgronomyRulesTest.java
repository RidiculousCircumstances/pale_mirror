package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RainfedAgronomyRulesTest {
    private static final RainfedAgronomyRules RULES=new RainfedAgronomyRules(200,650,1800,150,600,3,Map.of(ResourceSiteKind.WHEAT_FIELD,1));
    @Test void climateControlsFeasibilityAndTimeWithoutInterpretingBiomeNames() {
        assertEquals(1,RULES.growthPeriods(new SurfaceClimate("test:desert",700,700,true,false)));
        assertEquals(2,RULES.growthPeriods(new SurfaceClimate("test:unknown",450,600,true,false)));
        assertEquals(3,RULES.growthPeriods(new SurfaceClimate("test:unknown",200,150,true,false)));
        for(var climate:List.of(new SurfaceClimate("minecraft:plains",700,0,false,false),
                new SurfaceClimate("terralith:steppe",400,-500,true,false),
                new SurfaceClimate("test:fertile",700,700,true,true),new SurfaceClimate("test:fertile",1900,700,true,false))) {
            assertFalse(RULES.suitable(climate));assertThrows(IllegalArgumentException.class,()->RULES.growthPeriods(climate));
        }
    }
    @Test void missingOrMismatchedOwnerAndPolicyNeverBecomeAUniformEnvironment() {
        var base=FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38").fields();
        assertThrows(IllegalArgumentException.class,()->new FieldBalance(base.crops(),Optional.empty(),base.cultivation(),FieldBalance.AgronomySource.SURVEYED_RAINFED,Optional.empty()));
        assertThrows(IllegalArgumentException.class,()->new FieldBalance(base.crops(),base.agriculture(),base.cultivation(),FieldBalance.AgronomySource.SURVEYED_RAINFED,Optional.of(RULES)));
        assertThrows(IllegalArgumentException.class,()->new FieldBalance(base.crops(),Optional.empty(),base.cultivation(),FieldBalance.AgronomySource.LEGACY_TERRITORY,Optional.of(RULES)));
        assertThrows(NullPointerException.class,()->new FieldBalance(base.crops(),Optional.empty(),base.cultivation(),null,Optional.empty()));
    }
}
