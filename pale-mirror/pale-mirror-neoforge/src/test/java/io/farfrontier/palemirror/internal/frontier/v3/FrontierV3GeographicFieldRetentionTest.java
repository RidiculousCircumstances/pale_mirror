package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3GeographicFieldRetentionTest {
    @Test void unrelatedRemovalPreservesPendingProducerButAffectedPathReplacesItAndFindsDetour() {
        var points=List.of(new TravelCorridor.Point(.5,70,.5),new TravelCorridor.Point(32.5,70,.5),
                new TravelCorridor.Point(.5,70,32.5),new TravelCorridor.Point(32.5,70,32.5));
        var vertices=new ArrayList<GeographicTravelGraph.Vertex>();
        for(int i=0;i<points.size();i++) vertices.add(new GeographicTravelGraph.Vertex(i,points.get(i)));
        var builder=new GeographicTravelGraph.Builder("world",vertices,List.of(
                new GeographicTravelGraph.Arc(0,1,1),new GeographicTravelGraph.Arc(1,3,1),
                new GeographicTravelGraph.Arc(0,2,5),new GeographicTravelGraph.Arc(2,3,5)),true);
        while(!builder.finished()) builder.advance(4,()->true);
        var graph=builder.result();
        var atlas=new FrontierV3GeographicTravel.Image("world",new WorldBounds(0,0,64,64),32,0,0,2,2,graph);
        var read=new FrontierV3GeographicTravel.Read(new ScheduledExecutionOwner(
                ScheduledExecutionOwner.Kind.TERRAIN,new SubjectId("test:journey")));
        var slot=read.field(new FrontierV3GeographicTravel.FieldKey(List.of(3),Set.of(),Set.of()),false);
        var pending=new CompletableFuture<GeographicTravelGraph.GoalField>();slot.future=pending;
        var unrelated=Set.of(GeographicTravelGraph.arcKey(0,2));
        assertSame(pending,read.field(new FrontierV3GeographicTravel.FieldKey(List.of(3),Set.of(),unrelated),false).future);
        var preparation=graph.prepareGoals(List.of(3),Set.of(),Set.of());
        while(!preparation.finished()) preparation.advance(4,()->true);
        pending.complete(preparation.result());
        var route=pending.join().from(0).corridor().orElseThrow();
        assertEquals(2,route.totalCost());assertFalse(atlas.affected(route,unrelated));
        var removed=Set.of(GeographicTravelGraph.arcKey(1,3));
        assertTrue(atlas.affected(route,removed),"a removed downstream arc invalidates even a still-clear first prefix");
        var key=new FrontierV3GeographicTravel.FieldKey(List.of(3),Set.of(),removed);
        var replacement=read.field(key,true);assertNull(replacement.future);assertEquals(key,replacement.key);
        var fresh=graph.prepareGoals(key.goals(),key.avoided(),key.excluded());
        while(!fresh.finished()) fresh.advance(4,()->true);
        replacement.future=CompletableFuture.completedFuture(fresh.result());
        assertSame(replacement.future,read.field(key,true).future,"reconsideration must retain its fresh producer");
        var detour=replacement.future.join().from(0).corridor().orElseThrow();
        assertEquals(10,detour.totalCost());assertFalse(atlas.affected(detour,removed));
        var both=Set.of(GeographicTravelGraph.arcKey(1,3),GeographicTravelGraph.arcKey(2,3));
        var closed=graph.prepareGoals(List.of(3),Set.of(),both);
        while(!closed.finished()) closed.advance(4,()->true);
        assertEquals(GeographicTravelGraph.Status.NO_FORECAST_ROUTE,closed.result().from(0).status());
    }
    @Test void newReadersShareTheProducerAcrossUnrelatedDiscoveriesAndRefreshWaitsForItsPendingPredecessor() {
        var a=new TravelCorridor.Point(.5,70,.5);var b=new TravelCorridor.Point(32.5,70,.5);
        var builder=new GeographicTravelGraph.Builder("world",List.of(new GeographicTravelGraph.Vertex(0,a),
                new GeographicTravelGraph.Vertex(1,b)),List.of(new GeographicTravelGraph.Arc(0,1,32)),true);
        while(!builder.finished()) builder.advance(4,()->true);
        var graph=builder.result();var owner=new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.TERRAIN,new SubjectId("test:journey"));
        var cache=new FrontierV3GeographicTravel.FieldCache(1);
        var original=new FrontierV3GeographicTravel.FieldKey(List.of(1),Set.of(),Set.of());
        java.util.function.Function<FrontierV3GeographicTravel.FieldKey,FrontierV3GeographicTravel.Field> create=key ->
                new FrontierV3GeographicTravel.Field(key,graph.prepareGoals(key.goals(),key.avoided(),key.excluded()),owner);
        var first=cache.acquire(original,false,()->create.apply(original)).orElseThrow();first.future=new CompletableFuture<>();
        var removed=new FrontierV3GeographicTravel.FieldKey(List.of(1),Set.of(),Set.of(GeographicTravelGraph.arcKey(0,1)));
        assertSame(first,cache.acquire(removed,false,()->fail("new query must inherit the existing producer")).orElseThrow());
        assertSame(first,cache.acquire(removed,true,()->fail("at most one active producer per domain")).orElseThrow());
        while(!first.cursor.finished()) first.cursor.advance(4,()->true);
        first.future.complete(first.cursor.result());
        var replacement=cache.acquire(removed,true,()->create.apply(removed)).orElseThrow();
        assertNotSame(first,replacement);assertEquals(removed,replacement.key);replacement.future=new CompletableFuture<>();
        while(!replacement.cursor.finished()) replacement.cursor.advance(4,()->true);
        replacement.future.complete(replacement.cursor.result());
        assertEquals(GeographicTravelGraph.Status.NO_FORECAST_ROUTE,replacement.future.join().from(0).status());
        assertEquals(GeographicTravelGraph.Status.READY,first.future.join().from(0).status(),"replacing the cache entry cannot erase a retained reader's result");
        assertTrue(cache.retains(removed,replacement.future));assertFalse(cache.retains(original,first.future));
    }

}
