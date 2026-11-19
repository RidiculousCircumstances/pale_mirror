package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3NativePathSearchTest {
    @Test void aDetourAndRiseSurviveFreshNeighbourObjectsBetweenEveryExpansion() {
        var route = List.of(new BlockPos(0,0,0),new BlockPos(0,0,1),new BlockPos(1,1,1),new BlockPos(2,1,1),new BlockPos(2,1,0));
        var starts = new AtomicInteger(); var expansions = new AtomicInteger();
        var graph = new FrontierV3NativePathSearch.Graph() {
            public Node start() { starts.incrementAndGet(); return node(route.getFirst()); }
            public List<Node> neighbours(Node from) {
                expansions.incrementAndGet(); int i = route.indexOf(from.asBlockPos()); var values = new ArrayList<Node>();
                if (i > 0) values.add(node(route.get(i-1)));
                if (i+1 < route.size()) values.add(node(route.get(i+1)));
                return values;
            }
        };
        var search = new FrontierV3NativePathSearch(route.getLast(),100,20);
        search.advance(graph,1); assertFalse(search.finished());
        assertThrows(IllegalStateException.class,search::result);
        for (int n=0; n<10 && !search.finished(); n++) { int before=expansions.get(); search.advance(graph,1); assertTrue(expansions.get()-before<=1); }
        assertTrue(search.finished()); assertTrue(search.result().canReach()); assertEquals(1,starts.get());
        assertEquals(route,java.util.stream.IntStream.range(0,search.result().getNodeCount()).mapToObj(i->search.result().getNode(i).asBlockPos()).toList());
    }
    @Test void aClosedLoopWithoutTheTargetTerminatesInsteadOfRestartingOrClaimingArrival() {
        var graph = new FrontierV3NativePathSearch.Graph() {
            public Node start(){return new Node(0,0,0);}
            public List<Node> neighbours(Node from){return List.of(new Node(from.x==0?1:0,0,0));}
        };
        var search=new FrontierV3NativePathSearch(new BlockPos(3,0,0),30,20);
        for(int n=0;n<10 && !search.finished();n++)search.advance(graph,1);
        assertTrue(search.finished());assertFalse(search.result().canReach());assertEquals(2,search.visited());
        assertFalse(FrontierV3NativePathSearch.boundedPartial(search.result()));
        assertEquals(FrontierV3NativePathSearch.Termination.CLOSED, ((FrontierV3NativePathSearch.EvidencePath)search.result()).termination);
    }
    @Test void exhaustionAndRadiusAreTerminalPartialEvidenceNotAnUnfinishedPromise() {
        var graph = new FrontierV3NativePathSearch.Graph() {
            public Node start(){return new Node(0,0,0);}
            public List<Node> neighbours(Node from){return List.of(new Node(from.x+1,0,0));}
        };
        var exhausted=new FrontierV3NativePathSearch(new BlockPos(20,0,0),3,50);
        exhausted.advance(graph,100);assertTrue(exhausted.finished());assertFalse(exhausted.result().canReach());assertEquals(3,exhausted.visited());
        var bounded=new FrontierV3NativePathSearch(new BlockPos(20,0,0),100,3);
        bounded.advance(graph,100);assertTrue(bounded.finished());assertFalse(bounded.result().canReach());
        assertTrue(bounded.result().getNodeCount()<=3);
        assertTrue(FrontierV3NativePathSearch.boundedPartial(exhausted.result()));
        assertTrue(FrontierV3NativePathSearch.boundedPartial(bounded.result()));
        assertEquals(FrontierV3NativePathSearch.Termination.VISIT_LIMIT, ((FrontierV3NativePathSearch.EvidencePath)exhausted.result()).termination);
        assertEquals(FrontierV3NativePathSearch.Termination.RADIUS_LIMIT, ((FrontierV3NativePathSearch.EvidencePath)bounded.result()).termination);
    }
    @Test void aMoreExpensiveDiscoveredNodeCanBeImprovedWithoutLosingItsQueuedIdentity() {
        var graph = new FrontierV3NativePathSearch.Graph() {
            public Node start(){return new Node(0,0,0);}
            public List<Node> neighbours(Node from){
                if(from.x==0 && from.z==0){var costly=new Node(1,0,0);costly.costMalus=40;return List.of(costly,new Node(0,0,1));}
                if(from.x==0 && from.z==1)return List.of(new Node(1,0,1));
                if(from.x==1 && from.z==1)return List.of(new Node(1,0,0));
                if(from.x==1 && from.z==0)return List.of(new Node(2,0,0));
                return List.of();
            }
        };
        var search=new FrontierV3NativePathSearch(new BlockPos(2,0,0),30,20);
        for(int n=0;n<20 && !search.finished();n++)search.advance(graph,1);
        assertTrue(search.result().canReach());assertEquals(new BlockPos(1,0,1),search.result().getNode(2).asBlockPos());
    }
    @Test void absenceAndInvalidBoundsDoNotLeaveAnUnwakeableSearch() {
        assertThrows(IllegalArgumentException.class,()->new FrontierV3NativePathSearch(BlockPos.ZERO,0,20));
        var search=new FrontierV3NativePathSearch(BlockPos.ZERO,10,20);
        assertThrows(IllegalArgumentException.class,()->search.advance(null,0));
        search.advance(new FrontierV3NativePathSearch.Graph(){public Node start(){return null;}public List<Node> neighbours(Node n){fail();return List.of();}},1);
        assertTrue(search.finished());assertNull(search.result());
    }
    private static Node node(BlockPos p){return new Node(p.getX(),p.getY(),p.getZ());}
}
