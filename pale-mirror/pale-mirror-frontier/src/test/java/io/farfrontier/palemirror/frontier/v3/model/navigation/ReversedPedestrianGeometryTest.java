package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReversedPedestrianGeometryTest {
    private static PedestrianRouteGeometry eastOnly() {
        var revision=PedestrianGeometryRevision.initial();
        return new PedestrianRouteGeometry() {
            public WorldBounds bounds() {return new WorldBounds(0,0,16,1);}
            public Object version() {return revision;}
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public SurfaceAnchor supportAt(int x,int z) {return SurfaceAnchor.at(x,63,0);}
            public boolean supportColumnKnown(int x,int z) {return true;}
            public boolean blocked(SurfaceAnchor point) {return point.x()==5;}
            public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {
                return !blocked(from)&&!blocked(to)&&to.x()==from.x()+1;
            }
        };
    }
    private static PedestrianRouteResult finish(PedestrianRouteGeometry geometry,SurfaceAnchor start,List<SurfaceAnchor> goals) {
        try(var planner=new CooperativePedestrianPlanner()) {
            for(int i=0;i<128;i++) {
                var result=planner.query(PedestrianRouteRequest.toAny(geometry,start,goals),PedestrianPlanningService.ORDINARY);
                if(!result.awaitable())return result;
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK*2);
            }
            throw new AssertionError("a finite directed corridor must finish");
        }
    }
    @Test void fourDisconnectedOriginsCannotHideTheFifthDirectedApproach() {
        var original=eastOnly();var reverse=new ReversedPedestrianGeometry(original);
        var origins=List.of(SurfaceAnchor.at(0,63,0),SurfaceAnchor.at(1,63,0),SurfaceAnchor.at(2,63,0),SurfaceAnchor.at(3,63,0),SurfaceAnchor.at(7,63,0));
        var entrance=SurfaceAnchor.at(8,63,0);var result=finish(reverse,entrance,origins);
        assertEquals(PedestrianRouteResult.Status.FOUND,result.status());
        var path=result.route().reversed();assertEquals(origins.getLast(),path.getFirst());assertEquals(entrance,path.getLast());
        for(int i=1;i<path.size();i++)assertTrue(original.canTraverse(path.get(i-1),path.get(i)));
        assertEquals(PedestrianRouteResult.Status.NO_PATH,finish(reverse,SurfaceAnchor.at(7,63,0),List.of(entrance)).status(),
                "transposition must not make the original westbound direction legal");
        assertNotEquals(original.regionalRevision().orElseThrow().scope(),reverse.regionalRevision().orElseThrow().scope());
        assertNotEquals(original.regionalRevision().orElseThrow().geometryScope(),reverse.regionalRevision().orElseThrow().geometryScope());
    }
}
