package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianInteriorKnowledgeTest {
    @Test void compiledOpenAndClosedInteriorIsNotInspectedAgain() {
        var revision=PedestrianGeometryRevision.initial();var prohibit=new AtomicBoolean();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,16,16);}
            public SurfaceAnchor supportAt(int x,int z) {
                if(prohibit.get())throw new AssertionError("compiled interior reopened terrain");
                return SurfaceAnchor.at(x,63,z);
            }
            public boolean blocked(SurfaceAnchor at) {return at.x()==8 && at.z()<12;}
            public Set<BlockPosition> missingColumnGeometry(SurfaceAnchor at,int x,int z,boolean reverse) {
                if(prohibit.get())throw new AssertionError("known interior reopened column knowledge");
                return Set.of();
            }
        };
        var cache=new PedestrianRegionCache();var region=compile(cache,geometry);
        prohibit.set(true);
        for(boolean reverse:List.of(false,true))
            assertTrue(frontier(geometry,region,region.component(SurfaceAnchor.at(1,63,1)),reverse).gaps().isEmpty());
    }

    @Test void knownEndpointsCannotHideUnknownSweptVolumeAndItsNewRevisionResolvesIt() {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var before=swept(revision,true);var old=compile(cache,before);
        var left=SurfaceAnchor.at(7,63,8);var right=SurfaceAnchor.at(8,63,8);
        assertFalse(frontier(before,old,old.component(left),false).gaps().isEmpty());
        assertFalse(frontier(before,old,old.component(right),true).gaps().isEmpty(),"reverse discovery must retain incoming uncertainty");
        var after=swept(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0,0))),false);
        var current=compile(cache,after);assertNotSame(old,current);
        assertTrue(frontier(after,current,current.component(left),false).gaps().isEmpty());
        assertEquals(current.component(left),current.component(right),"the newly known physical passage joins its endpoints");
    }

    @Test void aNonemptyColumnCanStillLackAReachableSecondLevel() {
        var revision=PedestrianGeometryRevision.initial();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,16,16);}
            public SurfaceAnchor supportAt(int x,int z) {return z==8 && (x==7 || x==8)?SurfaceAnchor.at(x,63,z):null;}
            public boolean supportColumnKnown(int x,int z) {return x!=8 || z!=8;}
            public boolean blocked(SurfaceAnchor at) {return false;}
            public Set<BlockPosition> missingColumnGeometry(SurfaceAnchor at,int x,int z,boolean reverse) {
                return x==8 && z==8?Set.of(new BlockPosition(8,64,8)):Set.of();
            }
        };
        var region=compile(new PedestrianRegionCache(),geometry);var at=SurfaceAnchor.at(7,63,8);
        for(boolean reverse:List.of(false,true))
            assertTrue(frontier(geometry,region,region.component(at),reverse).gaps().stream()
                    .anyMatch(gap->gap.column() && gap.candidate().x()==8 && gap.candidate().z()==8));
    }

    @Test void completeKnowledgeIsNotPermissionToReverseADrop() {
        var revision=PedestrianGeometryRevision.initial();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,16,16);}
            public SurfaceAnchor supportAt(int x,int z) {return z==8 && (x==7 || x==8)?SurfaceAnchor.at(x,x==7?67:63,z):null;}
            public boolean supportColumnKnown(int x,int z) {return true;}
            public boolean blocked(SurfaceAnchor at) {return false;}
            public SupportRange potentialSupportRange(SurfaceAnchor at,boolean reverse) {
                return new SupportRange(at.y()-(reverse?1:4),at.y()+(reverse?4:1));
            }
            public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {return potentialTransition(from,to);}
        };
        var region=compile(new PedestrianRegionCache(),geometry);
        int left=region.topologyIndex(SurfaceAnchor.at(7,67,8)),right=region.topologyIndex(SurfaceAnchor.at(8,63,8));
        assertTrue(region.outgoing(left).contains(right));assertFalse(region.outgoing(right).contains(left));
        for(int index:List.of(left,right))for(boolean reverse:List.of(false,true))
            assertTrue(frontier(geometry,region,region.componentAt(index),reverse).gaps().isEmpty());
    }

    private static PedestrianRouteGeometry swept(PedestrianGeometryRevision revision,boolean unknown) {
        return new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,16,16);}
            public SurfaceAnchor supportAt(int x,int z) {return z==8 && (x==7 || x==8)?SurfaceAnchor.at(x,63,z):null;}
            public boolean supportColumnKnown(int x,int z) {return true;}
            public boolean blocked(SurfaceAnchor at) {return false;}
            public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {return !unknown || from.x()!=7 || to.x()!=8;}
            public Set<BlockPosition> missingTransitionGeometry(SurfaceAnchor from,SurfaceAnchor to) {
                return unknown && from.x()==7 && to.x()==8?Set.of(new BlockPosition(8,64,8)):Set.of();
            }
        };
    }
    private static PedestrianRegion compile(PedestrianRegionCache cache,PedestrianRouteGeometry geometry) {
        for(int n=0;n<2000;n++) {
            var next=cache.topology(geometry,new PedestrianRegion.Tile(0,0),128,()->true);
            if(next.region()!=null)return next.region();
        }
        throw new AssertionError("regional preparation did not finish");
    }
    private static PedestrianRegionFrontiers.Result frontier(PedestrianRouteGeometry geometry,PedestrianRegion region,int component,boolean reverse) {
        var cursor=new PedestrianRegionFrontiers().cursor(geometry,region,component,reverse);
        for(int n=0;n<2000;n++) {
            var next=cursor.advance(128,()->true);
            if(next.result()!=null)return next.result();
        }
        throw new AssertionError("frontier preparation did not finish");
    }
}
