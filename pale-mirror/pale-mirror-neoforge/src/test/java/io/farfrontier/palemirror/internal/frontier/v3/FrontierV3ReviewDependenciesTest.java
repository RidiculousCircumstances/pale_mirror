package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReviewDependenciesTest {
    @Test void twoConsumersOfTheLastSharedInputBelongToSameAffectedArea() {
        var events = List.of(event("bread", "minecraft:bread"), event("other", "minecraft:cake"), event("tools", "minecraft:stick"));
        var supplies = List.of(stock("minecraft:wheat",2), stock("minecraft:oak_planks",1));
        var requirements = List.of(need("bread","minecraft:wheat"), need("other","minecraft:wheat"), need("tools","minecraft:oak_planks"));
        var witness = new ProductionMaterialWitness("trial",events,supplies,requirements,
                List.of(new ProductionMaterialWitness.Transfer(0,0,1),new ProductionMaterialWitness.Transfer(0,1,1),new ProductionMaterialWitness.Transfer(1,2,1)),List.of());
        var owner = new CanonicalOwnerId(new WorldId("test:review"), CanonicalOwnerId.Kind.RESOURCE_CUSTODY,new SubjectId("settlement:one"));
        var programme = new ProductionMaterialProgramme(owner,1000,Optional.empty(),witness,
                Map.of("bread",new ProductionMaterialProgramme.Unbound("fixture"),"other",new ProductionMaterialProgramme.Unbound("fixture"),"tools",new ProductionMaterialProgramme.Unbound("fixture")));
        var affected = FrontierV3ReviewDependencies.affected(programme,Set.of("minecraft:wheat"),Set.of());
        assertEquals(Set.of("bread","other"),affected.events());
        assertEquals(1010,affected.earliestDatedNeed().orElseThrow());
        assertTrue(affected.unresolved().contains("UNBOUND_PRODUCER:bread"));
        assertFalse(affected.events().contains("tools"));
    }
    private static ProductionMaterialWitness.Event event(String id,String item) {
        return new ProductionMaterialWitness.Event(id,id,Optional.empty(),Optional.empty(),item,1,1,0,10,20);
    }
    private static ProductionMaterialWitness.Supply stock(String item,long count) {
        return new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.STOCK,item,count,0,Optional.empty(),Optional.empty());
    }
    private static ProductionMaterialWitness.Requirement need(String event,String item) {
        return new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.INPUT,item,1,10,Optional.of(event),Optional.empty());
    }
}
