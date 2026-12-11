package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NavigationAdviceTest {
    private static final TravelCorridor.Point A=new TravelCorridor.Point(.5,64,.5),
            B=new TravelCorridor.Point(64.5,64,.5), C=new TravelCorridor.Point(128.5,64,.5),
            D=new TravelCorridor.Point(64.5,64,64.5);
    private static FrontierV3GeographicTravel.Read read() {
        return new FrontierV3GeographicTravel.Read(new ScheduledExecutionOwner(
                ScheduledExecutionOwner.Kind.TERRAIN,new SubjectId("test:advice")));
    }
    private static TravelCorridor route(List<TravelCorridor.Point> points) {
        var costs=new ArrayList<Double>();
        for(int i=1;i<points.size();i++) costs.add(points.get(i-1).distance(points.get(i)));
        return new TravelCorridor("world",points,costs);
    }
    private static FrontierV3GeographicTravel.Estimate proposal(FrontierV3GeographicTravel.Read read,
            List<TravelCorridor.Point> points) {
        var raw=route(points);var vertices=new ArrayList<GeographicTravelGraph.Vertex>();
        var arcs=new ArrayList<GeographicTravelGraph.Arc>();
        for(int i=0;i<points.size();i++) {
            vertices.add(new GeographicTravelGraph.Vertex(i,points.get(i)));
            if(i>0) arcs.add(new GeographicTravelGraph.Arc(i-1,i,raw.costs().get(i-1)));
        }
        var builder=new GeographicTravelGraph.Builder("world",vertices,arcs,true);
        while(!builder.finished())builder.advance(16,()->true);
        var atlas=new FrontierV3GeographicTravel.Image("world",new WorldBounds(0,0,256,256),64,0,0,4,4,builder.result());
        var end=points.getLast();
        return new FrontierV3GeographicTravel.Estimate(SurfaceAnchor.at((int)end.x(),63,(int)end.z()),raw,
                new FrontierV3GeographicTravel.ForecastLeg(atlas,raw,read,true,false));
    }
    @Test void downstreamWaitKeepsTheProposalAndDoesNotPublishItsUncheckedSuffix() {
        var read=read();var pending=new CompletableFuture<Void>();var calls=new AtomicInteger();
        var cursor=new FrontierV3GeographicTravel.NavigationAdvice(read,()->{calls.incrementAndGet();return proposal(read,List.of(A,B,C));},
                link->{if(link.to().equals(C)&&!pending.isDone())throw new FrontierV3GeographicTravel.Waiting(Optional.of(pending));
                    return Optional.of(route(List.of(link.from(),link.to())));},(p,link)->fail("dry passage"),p->true);
        assertTrue(cursor.advance().continuing());
        var wait=cursor.advance();assertSame(pending,wait.pending().orElseThrow());assertTrue(wait.corridor().isEmpty());
        pending.complete(null);
        assertTrue(cursor.advance().continuing());
        assertEquals(List.of(A,B,C),cursor.advance().corridor().orElseThrow().points());
        assertEquals(1,calls.get(),"waiting for a later link must not restart the proposal");
    }
    @Test void rejectedDownstreamLinkEndsOptionalAdviceWithoutPublishingItsPrefixOrEnumeratingAlternatives() {
        var read=read();var calls=new AtomicInteger();var rejected=new ArrayList<FrontierV3GeographicTravel.ForecastConnection>();
        var cursor=new FrontierV3GeographicTravel.NavigationAdvice(read,
                ()->proposal(read,calls.getAndIncrement()==0?List.of(A,B,C):List.of(A,D,C)),
                link->link.from().equals(B)?Optional.empty():Optional.of(route(List.of(link.from(),link.to()))),
                (p,link)->rejected.add(link),p->true);
        assertTrue(cursor.advance().continuing()); // A→B alone grants no ready corridor
        var refused=cursor.advance();
        assertTrue(refused.corridor().isEmpty());assertTrue(refused.pending().isEmpty());assertFalse(refused.continuing());
        assertEquals("REGIONAL_ADVICE_LINK_REFUSED",refused.stage());
        assertSame(refused,cursor.advance());
        assertEquals(1,calls.get(),"optional advice must not turn into exhaustive alternative discovery");
        assertEquals(1,rejected.size());assertFalse(rejected.getFirst().endpoint());
    }
}
