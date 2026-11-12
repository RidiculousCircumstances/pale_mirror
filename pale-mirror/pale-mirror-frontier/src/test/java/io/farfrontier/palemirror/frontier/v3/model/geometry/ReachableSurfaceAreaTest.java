package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReachableSurfaceAreaTest {
    private static final SurfaceAnchor A=SurfaceAnchor.at(0,63,0), B=SurfaceAnchor.at(1,64,0),
            C=SurfaceAnchor.at(2,64,0), UNKNOWN=SurfaceAnchor.at(0,63,1),
            ABOVE=SurfaceAnchor.at(1,68,0), BLOCKED=SurfaceAnchor.at(-1,63,0);
    private static class Geometry implements PedestrianRouteGeometry {
        int reads;
        final List<SurfaceAnchor> nodes=List.of(A,B,C,UNKNOWN,ABOVE,BLOCKED);
        public WorldBounds bounds() { reads++;return new WorldBounds(-4,-4,9,9); }
        public SurfaceAnchor supportAt(int x,int z) { return surfacesAt(x,z).stream().findFirst().orElse(null); }
        public List<SurfaceAnchor> surfacesAt(int x,int z) { reads++;return nodes.stream().filter(s->s.x()==x&&s.z()==z).toList(); }
        public boolean blocked(SurfaceAnchor s) { reads++;return s.equals(BLOCKED); }
        public boolean clearanceKnown(SurfaceAnchor s) { reads++;return !s.equals(UNKNOWN); }
        public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {
            reads++;return from.equals(A)&&to.equals(B) || from.equals(B)&&to.equals(C);
        }
    }
    private static ReachableSurfaceArea.Result finish(ReachableSurfaceArea.Search search,int quantum) {
        for(int turn=0;turn<10000;turn++) {
            var result=search.advance(quantum);if(result.isPresent())return result.orElseThrow();
        }
        throw new AssertionError("finite search did not finish");
    }
    @Test void yieldsInsideSeedsAndMultilevelColumnsWithoutAdmittingUnknownOrInventingReverseEdges() {
        for(int quantum:List.of(1,2,7,512)) {
            var geometry=new Geometry();
            var search=new ReachableSurfaceArea.Search(geometry,List.of(A,A,UNKNOWN,BLOCKED),A,3,20,100,s->true);
            assertEquals(0,geometry.reads,"constructing the cursor must not scan its geometry");
            assertTrue(search.advance(1).isEmpty(),"one seed inspection cannot finish the flood");
            var result=finish(search,quantum);
            assertEquals(List.of(A,B,C),result.selected());assertEquals(3,result.examined());assertFalse(result.exhausted());
            assertSame(result,search.advance(1).orElseThrow());
            assertEquals(List.of(C),finish(new ReachableSurfaceArea.Search(geometry,List.of(C),C,3,20,100,s->true),quantum).selected(),
                    "a one-way approach does not imply a reverse route");
        }
    }
    @Test void selectionAndSearchLimitsRemainDistinctAndNoPartialFrontierBecomesANegativeResult() {
        var geometry=new Geometry();
        var search=new ReachableSurfaceArea.Search(geometry,List.of(A),A,3,20,1,s->false);
        assertTrue(search.advance(1).isEmpty());
        var exhausted=finish(search,1);
        assertTrue(exhausted.selected().isEmpty());assertEquals(1,exhausted.examined());assertTrue(exhausted.exhausted());
        var selected=finish(new ReachableSurfaceArea.Search(geometry,List.of(A),A,3,1,1,s->true),1);
        assertEquals(List.of(A),selected.selected());assertTrue(selected.exhausted(),"the retained neighbour still exceeds the search budget");
        var disconnected=finish(new ReachableSurfaceArea.Search(geometry,List.of(UNKNOWN,BLOCKED),A,3,20,100,s->true),1);
        assertEquals(0,disconnected.examined());assertFalse(disconnected.exhausted());
        assertThrows(IllegalArgumentException.class,()->search.advance(0));
    }
    @Test void aLargeSeedSetCannotConsumeOneOwnerTurnAndEachSliceBoundsGeometryCalls() {
        var geometry=new Geometry();var seeds=new ArrayList<SurfaceAnchor>();
        for(int i=0;i<2000;i++)seeds.add(A);
        var search=new ReachableSurfaceArea.Search(geometry,seeds,A,3,20,100,s->true);
        for(int turn=0;turn<100;turn++) {
            int before=geometry.reads;assertTrue(search.advance(4).isEmpty());
            assertTrue(geometry.reads-before<=16,"seed validation must share the per-turn allowance");
        }
        assertEquals(List.of(A,B,C),finish(search,4).selected());
    }
    @Test void aRevokedCpuGrantResumesTheSameFloodWithoutReplayingItsPrefix() {
        var geometry=new Geometry();var seeds=List.of(A,UNKNOWN,BLOCKED);
        var search=new ReachableSurfaceArea.Search(geometry,seeds,A,3,20,100,s->true);
        try(var revoked=io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(()->false)) {
            for(int turn=0;turn<8;turn++) {
                int before=geometry.reads;assertTrue(search.advance(10000).isEmpty());
                assertTrue(geometry.reads-before<=4,"CPU revocation must apply inside the area walk");
            }
        }
        assertEquals(List.of(A,B,C),finish(search,1).selected());
        var uninterrupted=new Geometry();finish(new ReachableSurfaceArea.Search(uninterrupted,seeds,A,3,20,100,s->true),10000);
        assertEquals(uninterrupted.reads,geometry.reads,"renewing CPU capacity cannot restart completed geometry reads");
    }
}
