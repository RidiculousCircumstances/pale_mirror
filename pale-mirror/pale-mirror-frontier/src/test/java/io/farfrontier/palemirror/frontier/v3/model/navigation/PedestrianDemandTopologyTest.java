package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PedestrianDemandTopologyTest {
    @Test void unavailableOptionalImagesDoNotExhaustTheSharedBuilderWindow() {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,2048,128);}
            public SurfaceAnchor supportAt(int x,int z) {throw new AssertionError("a cache-only miss cannot inspect terrain");}
            public boolean blocked(SurfaceAnchor at) {return false;}
        };
        for(int i=0;i<32;i++) {
            var absent=cache.sectors.prepared(geometry,new PedestrianSectorCache.Sector(i,0),8,()->true);
            assertTrue(absent.needsTopology());assertNull(absent.image());
        }
        assertEquals(0L,cache.sectors.diagnostic().get("sectorBuilders"),"there is no producer for these missing prerequisites");
        // Real eager producers may occupy the window; an optional consumer must
        // not spend its own route's grants helping an unrelated unfinished one.
        for(int i=0;i<8;i++)cache.sectors.lookup(geometry,new PedestrianSectorCache.Sector(i,0),1,()->false);
        long before=cache.sectors.diagnostic().get("sectorPreparationWork");
        var absent=cache.sectors.prepared(geometry,new PedestrianSectorCache.Sector(10,0),100,()->true);
        assertTrue(absent.needsTopology());assertNull(absent.image());
        assertEquals(before,cache.sectors.diagnostic().get("sectorPreparationWork"),"optional lookup cannot advance a foreign producer");
    }

    @Test void warmEndpointsCannotRequireColdOffCorridorSectorGeometry() {
        var cache = new PedestrianRegionCache();
        var revision = PedestrianGeometryRevision.initial();
        var observing = new AtomicBoolean(); var reads = new AtomicLong();
        var geometry = new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 1344, 128); }
            public SurfaceAnchor supportAt(int x, int z) {
                if (observing.get()) {
                    reads.incrementAndGet();
                    if (x >= 64 && x < 1280 && z >= 32)
                        throw new AssertionError("a ready corridor must not require unrelated middle-sector terrain: " + x + "," + z);
                }
                return SurfaceAnchor.at(x, 63, z);
            }
            public boolean blocked(SurfaceAnchor at) { return false; }
        };
        for (int x : List.of(0, 20)) {
            PedestrianSectorCache.Image ready = null;
            for (int turn = 0; turn < 100_000 && ready == null; turn++)
                ready = cache.sectors.lookup(geometry, new PedestrianSectorCache.Sector(x, 0), 1024, () -> true).image();
            assertNotNull(ready);
        }
        observing.set(true);
        var from = SurfaceAnchor.at(1, 63, 1); var to = SurfaceAnchor.at(1281, 63, 1);
        var first = finish(geometry, from, to, cache);
        assertEquals(PedestrianRouteResult.Status.FOUND, first.status(), first::reason);
        assertEquals(from, first.route().getFirst()); assertEquals(to, first.route().getLast());
        long firstReads = reads.get();
        for (int i = 1; i < first.route().size(); i++)
            assertTrue(geometry.canTraverse(first.route().get(i - 1), first.route().get(i)), "the reduced preparation must retain physical passage");
        long repeatStartReads = reads.get();
        var again = finish(geometry, SurfaceAnchor.at(2, 63, 1), to, cache);
        assertEquals(PedestrianRouteResult.Status.FOUND, again.status(), again::reason);
        assertEquals(to, again.route().getLast());
        assertTrue(reads.get() - repeatStartReads < firstReads,
                "another origin must reuse the physical connectivity rather than re-survey its corridor");
        System.out.println("DEMAND_TOPOLOGY firstWork=" + first.workUnits() + " firstRegions=" + first.regions()
                + " firstTerrainReads=" + firstReads + " repeatWork=" + again.workUnits() + " repeatTerrainReads=" + (reads.get() - repeatStartReads));
    }

    private static PedestrianRouteResult finish(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to, PedestrianRegionCache cache) {
        var search = new HierarchicalPedestrianSearch(geometry, from, to, cache);
        PedestrianRouteResult result = null;
        for (int turn = 0; turn < 100_000; turn++) {
            result = search.advance(1024);
            if (result.status() != PedestrianRouteResult.Status.PLANNING) return result;
        }
        fail("eligible regional discovery failed to finish: " + result); return null;
    }
}
