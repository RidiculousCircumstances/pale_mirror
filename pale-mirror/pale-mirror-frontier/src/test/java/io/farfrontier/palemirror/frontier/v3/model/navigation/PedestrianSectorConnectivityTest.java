package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class PedestrianSectorConnectivityTest {
    @Test void aBusyOptionalUpperFieldCannotParkThePrimaryRoute() {
        var geometry=floor(PedestrianGeometryRevision.initial(),false);var cache=new PedestrianRegionCache();
        image(geometry,cache,0,0);var tail=image(geometry,cache,1,0);
        var goal=SurfaceAnchor.at(100,63,1);
        var root=new PedestrianSectorSearch.Vertex(tail.key,tail.area(new PedestrianItineraryCache.Node(PedestrianRegion.Tile.at(goal),0)));
        var field=cache.sectors.goals.acquire(geometry,Map.of(root,List.of(goal)),Map.of(tail.key.sector(),tail));
        assertTrue(field.lease.tryAcquire());
        try {
            var search=PedestrianSectorSearch.prepared(geometry,SurfaceAnchor.at(1,63,1),List.of(goal),cache);
            for(int turn=0;turn<1000&&!search.needsTopology()&&search.result()==null;turn++)
                assertDoesNotThrow(()->search.advance(257,()->true),"an optional busy proof must not register a blocking dependency");
            assertTrue(search.needsTopology());
            assertNull(search.result(),"a busy accelerator is neither a path nor a no-path proof");
        } finally {field.lease.release();}
    }

    @Test void aCapacityStoppedReverseFieldCannotVetoACheaperUnknownConnection() throws Exception {
        var revision = PedestrianGeometryRevision.initial(); var cache = new PedestrianRegionCache();
        java.util.function.BiFunction<PedestrianGeometryRevision, Boolean, PedestrianRouteGeometry> terrain = (image, known) -> new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(image); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 256, 2048); }
            public boolean supportColumnKnown(int x, int z) { return known || x / 16 != 4; }
            public SurfaceAnchor supportAt(int x, int z) {
                if (z >= 256) throw new AssertionError("a cheaper nearby unknown connection must precede distant terrain");
                return supportColumnKnown(x, z) ? SurfaceAnchor.at(x, 63, z) : null;
            }
            public boolean blocked(SurfaceAnchor at) { return at.x() == 32 && at.z() < 96; }
            public OptionalInt uniformSupport(WorldBounds area) {
                if (area.minZ() >= 256) throw new AssertionError("search flooded a costlier known area behind its knowledge gap");
                return (!known && area.minX() < 80 && area.maxXExclusive() > 64)
                        || (area.minX() <= 32 && area.maxXExclusive() > 32 && area.minZ() < 96)
                        ? OptionalInt.empty() : OptionalInt.of(63);
            }
        };
        var before = terrain.apply(revision, false); var from = SurfaceAnchor.at(1, 63, 1); var goal = SurfaceAnchor.at(200, 63, 1);
        var tail = image(before, cache, 3, 0);
        var root = new PedestrianSectorSearch.Vertex(tail.key, tail.area(new PedestrianItineraryCache.Node(PedestrianRegion.Tile.at(goal), 0)));
        var field = cache.sectors.goals.acquire(before, Map.of(root, List.of(goal)), Map.of(tail.key.sector(), tail));
        // Exercise exhaustion of the real shared field's retention budget;
        // its unexpanded root keeps a bound below the known detour's gap.
        field.capacityLimited = true;
        var search = new PedestrianSectorSearch(before, from, List.of(goal), cache);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, finish(search).status());
        assertTrue(search.queued() > 0, "the cheaper gap is reported before exhausting the unrelated known component");
        assertTrue(field.lowerBound() < ((Number) search.inspectConnectivity().get("bestUnknownCost")).longValue(),
                "the fixture must expose a frozen reverse bound below the actual reachable gap");
        var changes = new HashSet<PedestrianGeometryRevision.Region>();
        for (int z = 0; z < 128; z++) changes.add(new PedestrianGeometryRevision.Region(4, z));
        var current = terrain.apply(revision.changed(changes), true);
        assertEquals(PedestrianRouteResult.Status.FOUND, finish(search.refresh(current)).status());
        validate(current, from, goal, cache);
    }
    private static PedestrianRouteGeometry floor(PedestrianGeometryRevision revision, boolean wall) {
        return new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,256,128);}
            public SurfaceAnchor supportAt(int x,int z) {return SurfaceAnchor.at(x,63,z);}
            public OptionalInt uniformSupport(WorldBounds area) {return wall && area.minX()<=64 && area.maxXExclusive()>64 ? OptionalInt.empty():OptionalInt.of(63);}
            public boolean blocked(SurfaceAnchor at) {return wall && at.x()==64;}
        };
    }
    private static PedestrianSectorSearch.Result finish(PedestrianSectorSearch search) throws Exception {
        for(int n=0;n<200_000;n++) {
            try {assertTrue(search.advance(257,()->true)<=257,"shared preparation and witness work must fit the same grant");}
            catch(io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease.Pending pending) {pending.readiness().get(5,TimeUnit.SECONDS);}
            if(search.result()!=null)return search.result();
        }
        fail("eligible upper search must finish");return null;
    }
    private static void validate(PedestrianRouteGeometry geometry,SurfaceAnchor from,SurfaceAnchor to,PedestrianRegionCache cache) {
        var search=new HierarchicalPedestrianSearch(geometry,from,to,cache);
        PedestrianRouteResult result=null;
        for(int n=0;n<100_000;n++) {result=search.advance(1024);if(result.status()!=PedestrianRouteResult.Status.PLANNING)break;}
        assertEquals(PedestrianRouteResult.Status.FOUND,result.status(),result::reason);
        assertEquals(from,result.route().getFirst());assertEquals(to,result.route().getLast());
        for(int n=1;n<result.route().size();n++)assertTrue(geometry.canTraverse(result.route().get(n-1),result.route().get(n)));
    }
    @Test void observingAGapReusesHeldUnchangedImagesEvenAfterTheSharedCacheWasEvicted() throws Exception {
        refreshGap(false);
    }
    @Test void observingAGapAndClosingAKnownPassageCannotReuseItsOldSectorWitness() throws Exception {
        refreshGap(true);
    }
    @Test void anUpperCacheMissPreservesTheRegionalKnowledgeContinuation() {
        var revision = PedestrianGeometryRevision.initial(); var before = gap(revision, false, false);
        var cache = new PedestrianRegionCache();
        image(before, cache, 0, 0); image(before, cache, 3, 0);
        var from = SurfaceAnchor.at(1, 63, 1);
        var targets = List.of(SurfaceAnchor.at(200, 63, 1), SurfaceAnchor.at(200, 63, 2));
        var task = new PedestrianSearchTask(PedestrianRouteRequest.toAny(before, from, targets, PedestrianRouteExtent.ESTIMATE),
                request -> new HierarchicalPedestrianSearch(request, cache, new PedestrianCorridorCache(), new PedestrianItineraryCache()));
        try {
            PedestrianRouteResult result = null;
            for (int turn = 0; turn < 10000; turn++) {
                result = task.advance(1024, () -> true).result();
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, result.status());
            assertTrue(result.missingGeometry().stream().allMatch(point -> point.x() >= 64 && point.x() < 80),
                    "only the actual unknown strip may request geometry, not an absent upper image");
            long retainedWork = task.progress().workSinceReset();
            var changed = new HashSet<PedestrianGeometryRevision.Region>();
            for (int z = 0; z < 8; z++) changed.add(new PedestrianGeometryRevision.Region(4, z));
            var current = gap(revision.changed(changed), true, false);
            cache.sectors.clear();
            assertTrue(task.rebase(PedestrianRouteRequest.toAny(current, from, targets, PedestrianRouteExtent.ESTIMATE)));
            for (int turn = 0; turn < 10000; turn++) {
                result = task.advance(1024, () -> true).result();
                assertTrue(task.progress().workSinceReset() >= retainedWork);
                if (result.status() != PedestrianRouteResult.Status.PLANNING) break;
            }
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, result.status(), result.reason());
            assertEquals(0, task.restarts());
            assertTrue(targets.contains(result.estimate().orElseThrow().destination()));
            assertTrue(task.dependencies().matches(current));
        } finally { task.cancel(); }
    }

    private static PedestrianRouteGeometry gap(PedestrianGeometryRevision revision, boolean known, boolean wall) {
        return new PedestrianRouteGeometry() {
            public Object version() { return revision; }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 256, 128); }
            public boolean supportColumnKnown(int x, int z) { return known || x / 16 != 4; }
            public SurfaceAnchor supportAt(int x, int z) { return supportColumnKnown(x, z) ? SurfaceAnchor.at(x, 63, z) : null; }
            public boolean blocked(SurfaceAnchor at) { return wall && at.x() == 32; }
            public OptionalInt uniformSupport(WorldBounds area) {
                return (!known && area.minX() < 80 && area.maxXExclusive() > 64)
                        || (wall && area.minX() <= 32 && area.maxXExclusive() > 32) ? OptionalInt.empty() : OptionalInt.of(63);
            }
        };
    }
    private void refreshGap(boolean wall) throws Exception {
        var revision = PedestrianGeometryRevision.initial(); var before = gap(revision, false, false);
        var cache = new PedestrianRegionCache();
        var from = SurfaceAnchor.at(1, 63, 1); var to = SurfaceAnchor.at(200, 63, 1);
        var search = new PedestrianSectorSearch(before, from, List.of(to, SurfaceAnchor.at(200, 63, 2)), cache);
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, finish(search).status());
        var changed = new HashSet<PedestrianGeometryRevision.Region>();
        for (int z = 0; z < 8; z++) {
            changed.add(new PedestrianGeometryRevision.Region(4, z));
            if (wall) changed.add(new PedestrianGeometryRevision.Region(2, z));
        }
        var current = gap(revision.changed(changed), true, wall);
        // Active search ownership, rather than cache residency, must retain
        // valid compiled images. Changed images still require recompilation.
        cache.sectors.clear();
        var resumed = search.refresh(current); var result = finish(resumed);
        assertEquals(wall ? PedestrianRouteResult.Status.NO_PATH : PedestrianRouteResult.Status.FOUND, result.status());
        assertTrue(cache.sectors.diagnostic().get("sectorBuilds") < resumed.sectors(),
                "unchanged held images must survive without rebuilding after eviction");
        assertTrue(resumed.dependencies().entrySet().stream().allMatch(e ->
                e.getValue().equals(current.regionalRevision().orElseThrow().at(e.getKey().x(), e.getKey().z()))));
        if (!wall) validate(current, from, result.target(), cache);
    }

    @Test void refocusingTheSharedGoalFieldCannotOverrunATinyGrant() {
        var geometry=floor(PedestrianGeometryRevision.initial(),false);var cache=new PedestrianRegionCache();
        // The boundary under test is focusing an acquired field, with its
        // terrain dependencies ready rather than cold image construction.
        for(int x=0;x<4;x++)for(int z=0;z<2;z++) {
            PedestrianSectorCache.Image ready=null;
            for(int turn=0;turn<10000&&ready==null;turn++)ready=cache.sectors.lookup(geometry,new PedestrianSectorCache.Sector(x,z),257,()->true).image();
            assertNotNull(ready);
        }
        var search=new PedestrianSectorSearch(geometry,
                SurfaceAnchor.at(1,63,1),List.of(SurfaceAnchor.at(200,63,1)),cache);
        for(int turn=0;turn<10000&&search.result()==null;turn++)
            assertTrue(search.advance(2,()->true)<=2,"refocusing and generation scan share this same two-unit grant");
        assertNotNull(search.result());assertEquals(PedestrianRouteResult.Status.FOUND,search.result().status());
        assertEquals(true,search.inspectConnectivity().get("knownGraphHasPath"));
    }
    @Test void aLiveImageSurvivesStrongEvictionButCannotSurviveScopeRetirement() {
        var revision=PedestrianGeometryRevision.initial();var geometry=floor(revision,false);
        var cache=new PedestrianSectorCache(new PedestrianRegionCache(),8192);
        PedestrianSectorCache.Image held=null;
        for(int turn=0;turn<10_000&&held==null;turn++)held=cache.lookup(geometry,new PedestrianSectorCache.Sector(0,0),257,()->true).image();
        assertNotNull(held);assertTrue(cache.diagnostic().get("sectorEvictions")>0,"fixture must exceed the strong image allowance");
        long builds=cache.diagnostic().get("sectorBuilds");
        var reused=cache.lookup(geometry,new PedestrianSectorCache.Sector(0,0),1,()->true);
        assertSame(held,reused.image(),"an active search's immutable image must not be built again after eviction");
        assertEquals(builds,cache.diagnostic().get("sectorBuilds"));
        var changed=floor(revision.changed(Set.of(new PedestrianGeometryRevision.Region(4,0))),true);
        assertNotSame(held,cache.lookup(changed,new PedestrianSectorCache.Sector(0,0),1,()->true).image(),"changed halo cannot reuse the old live image");
        cache.forget(revision.geometryScope());
        assertNull(cache.lookup(geometry,new PedestrianSectorCache.Sector(0,0),1,()->true).image(),"a retired scope cannot resurrect even a still-live image");
    }
    @Test void aMemoizedValidationMustObserveBothChangedFactsAndAGrowingSharedProof() {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();var geometry=floor(revision,false);
        var original=image(geometry,cache,0,0);var node=original.area(new PedestrianItineraryCache.Node(new PedestrianRegion.Tile(0,0),0));
        var root=new PedestrianSectorSearch.Vertex(original.key,node);
        var field=cache.sectors.goals.acquire(geometry,Map.of(root,List.of(SurfaceAnchor.at(3,63,3))),Map.of(original.key.sector(),original));
        assertTrue(field.matches(geometry));assertTrue(field.matches(geometry));
        // Far changes are compatible before the shared calculation reads them.
        var changed=floor(revision.changed(Set.of(new PedestrianGeometryRevision.Region(12,0))),false);
        assertTrue(field.matches(changed));assertTrue(field.matches(changed));
        assertTrue(field.lease.tryAcquire());
        try {
            for(int turn=0;turn<10_000&&!field.images.containsKey(new PedestrianSectorCache.Sector(3,0));turn++)
                field.advance(257,()->true,(sector,budget,go,spent)-> {
                    var next=cache.sectors.lookup(geometry,sector,budget,go);spent[0]+=next.work();return next.image();
                });
            assertTrue(field.images.containsKey(new PedestrianSectorCache.Sector(3,0)),"the ordinary shared producer must extend its observed footprint");
        }finally {field.lease.release();}
        assertFalse(field.matches(changed),"growing the proof must revoke the cached positive validation of this same revision");
        assertTrue(field.matches(geometry),"the original exact snapshot still validates");
        var local=floor(revision.changed(Set.of(new PedestrianGeometryRevision.Region(0,0))),false);
        assertFalse(field.matches(local),"a new local fact cannot borrow the unchanged-snapshot shortcut");
    }
    @Test void concurrentOriginsShareGoalWorkAndAChangedPassageCannotBorrowItsOldWitness() throws Exception {
        var revision=PedestrianGeometryRevision.initial();var geometry=floor(revision,false);var cache=new PedestrianRegionCache();
        var goal=SurfaceAnchor.at(190,63,90);var first=SurfaceAnchor.at(3,63,3);var second=SurfaceAnchor.at(4,63,4);
        var start=new CountDownLatch(1);
        try(var workers=Executors.newFixedThreadPool(2)) {
            var a=workers.submit(()-> {start.await();return finish(new PedestrianSectorSearch(geometry,first,List.of(goal),cache));});
            var b=workers.submit(()-> {start.await();return finish(new PedestrianSectorSearch(geometry,second,List.of(goal),cache));});
            start.countDown();assertEquals(PedestrianRouteResult.Status.FOUND,a.get(20,TimeUnit.SECONDS).status());
            assertEquals(PedestrianRouteResult.Status.FOUND,b.get(20,TimeUnit.SECONDS).status());
        }
        assertEquals(1L,cache.sectors.goals.diagnostic().get("sectorGoalBuilds"));
        assertTrue(cache.sectors.goals.diagnostic().get("sectorGoalHits")>0);
        validate(geometry,first,goal,cache);validate(geometry,second,goal,cache);
        var changed=new HashSet<PedestrianGeometryRevision.Region>();for(int z=0;z<8;z++)changed.add(new PedestrianGeometryRevision.Region(4,z));
        var closed=floor(revision.changed(changed),true);
        assertEquals(PedestrianRouteResult.Status.NO_PATH,finish(new PedestrianSectorSearch(closed,first,List.of(goal),cache)).status(),
                "a shared goal suffix cannot cross the passage after its local facts changed");
    }
    @Test void anIndividualOriginCannotReconnectTheTwoSidesOfItsBaseComponent() throws Exception {
        var origin=SurfaceAnchor.at(8,63,8);var east=origin.offset(1,0,0);var west=origin.offset(-1,0,0);
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var base=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,32,16);}
            public SurfaceAnchor supportAt(int x,int z) {var at=SurfaceAnchor.at(x,63,z);return Set.of(origin,east,west).contains(at)?at:null;}
            public boolean supportColumnKnown(int x,int z) {return true;}
            public boolean blocked(SurfaceAnchor at) {return false;}
        };
        assertEquals(PedestrianRouteResult.Status.FOUND,finish(new PedestrianSectorSearch(base,east,List.of(west),cache)).status());
        var personal=revision.changed(Set.of(PedestrianGeometryRevision.Region.at(origin.support())));
        var departure=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(personal);}
            public PedestrianRouteGeometry sharedGeometry() {return base;}
            public Optional<SurfaceAnchor> departureSupport() {return Optional.of(origin);}
            public WorldBounds bounds() {return base.bounds();}
            public SurfaceAnchor supportAt(int x,int z) {return base.supportAt(x,z);}
            public boolean supportColumnKnown(int x,int z) {return true;}
            public boolean blocked(SurfaceAnchor at) {return false;}
            public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {return !to.equals(origin) && (from.equals(origin)?to.equals(east):base.canTraverse(from,to));}
        };
        assertEquals(PedestrianRouteResult.Status.NO_PATH,finish(new PedestrianSectorSearch(departure,origin,List.of(west),cache)).status());
        assertEquals(PedestrianRouteResult.Status.FOUND,finish(new PedestrianSectorSearch(departure,origin,List.of(east),cache)).status());
    }
    @Test void aReadyAlternativeDoesNotObserveOrPrepareTheEarlierRemoteTarget() throws Exception {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,256,128);}
            public OptionalInt uniformSupport(WorldBounds area) {if(area.minX()>=128)throw new AssertionError("unused target was prepared");return OptionalInt.of(63);}
            public SurfaceAnchor supportAt(int x,int z) {if(x>=128)throw new AssertionError("unused target was observed");return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor point) {return false;}
        };
        var near=SurfaceAnchor.at(4,63,4);
        var result=finish(new PedestrianSectorSearch(geometry,SurfaceAnchor.at(3,63,3),List.of(SurfaceAnchor.at(190,63,90),near),cache));
        assertEquals(PedestrianRouteResult.Status.FOUND,result.status());assertEquals(near,result.target());
    }
    @Test void aDirectedCrossSectorGateCanBeUsedOnlyInItsOriginalDirection() throws Exception {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,128,64);}
            public SurfaceAnchor supportAt(int x,int z) {return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor point) {return false;}
            public boolean canTraverse(SurfaceAnchor from,SurfaceAnchor to) {
                return !(from.x()<64&&to.x()>=64)&&PedestrianRouteGeometry.super.canTraverse(from,to);
            }
        };
        var left=SurfaceAnchor.at(3,63,32);var right=SurfaceAnchor.at(100,63,32);
        assertEquals(PedestrianRouteResult.Status.NO_PATH,finish(new PedestrianSectorSearch(geometry,left,List.of(right),cache)).status());
        assertEquals(PedestrianRouteResult.Status.FOUND,finish(new PedestrianSectorSearch(geometry,right,List.of(left),cache)).status());
        validate(geometry,right,left,cache);
    }
    @Test void upperConnectivityDoesNotTradePhysicalDistanceForFewerAreaHops() {
        var revision=PedestrianGeometryRevision.initial();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,1024,1024);}
            public SurfaceAnchor supportAt(int x,int z) {return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor point) {return point.x()>=480&&point.x()<512&&point.z()!=900;}
        };
        var from=SurfaceAnchor.at(450,63,200);var to=SurfaceAnchor.at(540,63,200);
        try(var planner=new CooperativePedestrianPlanner()) {
            PedestrianRouteResult result=null;
            for(var extent:List.of(PedestrianRouteExtent.ESTIMATE,PedestrianRouteExtent.COMPLETE)) {
                var request=PedestrianRouteRequest.of(geometry,from,to,extent);
                planner.retainDemandKeys(Set.of(PedestrianDemandKey.of(request)));
                for(int turn=0;turn<10_000;turn++) {
                    result=planner.query(request,PedestrianPlanningService.ORDINARY);
                    if(result.status()!=PedestrianRouteResult.Status.PLANNING)break;
                    planner.advance(24576);
                }
                assertEquals(extent.estimateOnly()?PedestrianRouteResult.Status.ESTIMATED:PedestrianRouteResult.Status.FOUND,result.status(),result::reason);
                // The only crossing is at z=900: analytic minimum is 90+2*700.
                // Allow two chunk widths for representative portal placement,
                // but not the former 196-edge zigzag caused by unit area hops.
                long edges=extent.estimateOnly()?result.estimate().orElseThrow().estimatedEdges():result.route().size()-1;
                assertTrue(edges<=1490+32,"upper graph must account for travel inside areas: "+edges);
            }
            assertEquals(from,result.route().getFirst());assertEquals(to,result.route().getLast());
            for(int n=1;n<result.route().size();n++)assertTrue(geometry.canTraverse(result.route().get(n-1),result.route().get(n)));
        }
    }
    private static PedestrianSectorCache.Image image(PedestrianRouteGeometry geometry,PedestrianRegionCache cache,int x,int z) {
        for(int n=0;n<100_000;n++) {
            var next=cache.sectors.lookup(geometry,new PedestrianSectorCache.Sector(x,z),257,()->true);
            assertTrue(next.work()<=257);if(next.image()!=null)return next.image();
        }
        throw new AssertionError("sector preparation stalled");
    }
    @Test void theLastUnitOfAGrantCanFinishAnEmptyReverseExpansionWithoutOverflow() {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,64,64);}
            public OptionalInt uniformSupport(WorldBounds area) {return OptionalInt.of(63);}
            public SurfaceAnchor supportAt(int x,int z) {return SurfaceAnchor.at(x,63,z);}
            public boolean blocked(SurfaceAnchor point) {return false;}
        };
        var prepared=image(geometry,cache,0,0);
        var root=new PedestrianSectorSearch.Vertex(prepared.key,prepared.area(new PedestrianItineraryCache.Node(new PedestrianRegion.Tile(0,0),0)));
        var field=cache.sectors.goals.acquire(geometry,Map.of(root,List.of(SurfaceAnchor.at(prepared.key.sector().x()*64+3,63,3))),Map.of(prepared.key.sector(),prepared));
        assertTrue(field.lease.tryAcquire());
        try {
            assertEquals(1,field.advance(1,()->true,(sector,budget,go,spent)->{throw new AssertionError("closed area has no incoming sector");}));
            assertFalse(field.complete());
            assertEquals(1,field.advance(1,()->true,(sector,budget,go,spent)->{throw new AssertionError("closed area has no incoming sector");}));
            assertTrue(field.complete());
        } finally {field.lease.release();}
    }
    @Test void nestedContentionReportsTheWorkOfBothProducersAndTheirSavedProgressResumes() throws Exception {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var block=new java.util.concurrent.atomic.AtomicBoolean();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,128,64);}
            public OptionalInt uniformSupport(WorldBounds area) {return area.minX()==0&&area.minZ()==16?OptionalInt.empty():OptionalInt.of(63);}
            public SurfaceAnchor supportAt(int x,int z) {
                if(block.get()&&x==0&&z==16) {entered.countDown();try {assertTrue(release.await(5,TimeUnit.SECONDS));}catch(InterruptedException e) {Thread.currentThread().interrupt();throw new AssertionError(e);}}
                return SurfaceAnchor.at(x,63,z);
            }
            public boolean blocked(SurfaceAnchor point) {return false;}
        };
        var prepared=image(geometry,cache,1,0);
        var root=new PedestrianSectorSearch.Vertex(prepared.key,prepared.area(new PedestrianItineraryCache.Node(new PedestrianRegion.Tile(4,0),0)));
        var field=cache.sectors.goals.acquire(geometry,Map.of(root,List.of(SurfaceAnchor.at(prepared.key.sector().x()*64+3,63,3))),Map.of(prepared.key.sector(),prepared));
        try(var producer=Executors.newSingleThreadExecutor()) {
            block.set(true);
            var pendingBuild=producer.submit(()->cache.topology(geometry,new PedestrianRegion.Tile(0,1),257,()->true));
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            long beforeSector=cache.sectors.diagnostic().get("sectorPreparationWork");
            long beforeGoal=cache.sectors.goals.diagnostic().get("sectorGoalWork");
            assertTrue(field.lease.tryAcquire());
            try {
                var pending=assertThrows(io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease.Pending.class,
                    ()->field.advance(257,()->true,(sector,budget,go,spent)-> {
                        var next=cache.sectors.lookup(geometry,sector,budget,go);spent[0]+=next.work();return next.image();
                    }));
                long sectorWork=cache.sectors.diagnostic().get("sectorPreparationWork")-beforeSector;
                long goalWork=cache.sectors.goals.diagnostic().get("sectorGoalWork")-beforeGoal;
                assertTrue(sectorWork>0);assertTrue(pending.reportedWork()>sectorWork,"both the sector and goal-side prefix belong to this grant");
                assertEquals(goalWork,pending.reportedWork());assertFalse(pending.readiness().isDone());
                assertTrue(pending.takeWork()>0);assertEquals(0,pending.takeWork(),"a receipt is charged once while unwinding");
            } finally {field.lease.release();release.countDown();}
            pendingBuild.get(5,TimeUnit.SECONDS);
        } finally {release.countDown();}
        var result=finish(new PedestrianSectorSearch(geometry,SurfaceAnchor.at(3,63,3),List.of(SurfaceAnchor.at(100,63,32)),cache));
        assertEquals(PedestrianRouteResult.Status.FOUND,result.status(),result::reason);
    }
    @Test void buriedUncertaintyCannotInvalidateAClosedUpperGoal() throws Exception {
        var revision=PedestrianGeometryRevision.initial();var cache=new PedestrianRegionCache();
        var geometry=new PedestrianRouteGeometry() {
            public Optional<PedestrianGeometryRevision> regionalRevision() {return Optional.of(revision);}
            public WorldBounds bounds() {return new WorldBounds(0,0,400,400);}
            public SurfaceAnchor supportAt(int x,int z) {return SurfaceAnchor.at(x,63,z);}
            public List<SurfaceAnchor> surfacesAt(int x,int z) {return List.of(SurfaceAnchor.at(x,-20,z),supportAt(x,z));}
            public boolean clearanceKnown(SurfaceAnchor point) {return point.y()>=0;}
            public boolean blocked(SurfaceAnchor at) {return at.y()<0 || ((at.x()==90||at.x()==140)&&at.z()>=170&&at.z()<=230)
                    ||((at.z()==170||at.z()==230)&&at.x()>=90&&at.x()<=140);}
        };
        var result=finish(new PedestrianSectorSearch(geometry,SurfaceAnchor.at(193,63,200),List.of(SurfaceAnchor.at(114,63,200)),cache));
        assertEquals(PedestrianRouteResult.Status.NO_PATH,result.status(),result::reason);
        assertTrue(result.missing().isEmpty());
    }
}
