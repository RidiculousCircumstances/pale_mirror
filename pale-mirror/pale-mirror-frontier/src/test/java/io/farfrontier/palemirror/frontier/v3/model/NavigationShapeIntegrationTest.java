package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NavigationShapeIntegrationTest {
    @Test void volumeReuseKeepsDoorOperationSeparateFromRawClearanceForBothProfiles() {
        var from = SurfaceAnchor.at(20, 63, 20); var to = SurfaceAnchor.at(21, 63, 20);
        var closedDoor = new NavigationCell(NavigationShape.FULL, true, Optional.empty(), Optional.of(NavigationShape.EMPTY));
        NavigationCollisionView cells = position -> Optional.of(position.equals(to.support().offset(0, 1, 0))
                ? closedDoor : position.y() <= 63 ? NavigationCell.SOLID : NavigationCell.AIR);
        for (var profile : List.of(UnitNavigationProfile.VILLAGER, UnitNavigationProfile.DONKEY))
            for (boolean transitFirst : List.of(false, true)) {
                PedestrianRouteGeometry raw = new PedestrianRouteGeometry() {
                    public WorldBounds bounds() { return new WorldBounds(18, 18, 8, 8); }
                    public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
                    public boolean blocked(SurfaceAnchor at) { return false; }
                    public Optional<NavigationCollisionView> collisions() { return Optional.of(cells); }
                };
                var geometry = new ProfiledPedestrianGeometry(raw, profile, ignored -> false);
                if (!transitFirst) assertTrue(geometry.clearanceKnown(to));
                assertEquals(profile == UnitNavigationProfile.VILLAGER, geometry.canTraverse(from, to));
                assertTrue(geometry.clearanceKnown(to));
                assertFalse(geometry.clearStation(to), "an operable closed door does not grant a stationary body pose");
                assertEquals(profile == UnitNavigationProfile.VILLAGER, geometry.canTraverse(from, to));
            }
    }

    @Test void unprofiledLayeredEdgesRejectImpossibleHeightsBeforeBodySurvey() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:layer-height-pruning"), 41);
        var low = SurfaceAnchor.at(20, 63, 20); var high = SurfaceAnchor.at(21, 83, 20);
        var surveyed = new BoundedPedestrianApproach.SurveyedSurface() {
            public SurfaceAnchor at(int x, int z) { return low; }
            public boolean detailedCollisionAt(int x, int z) { return true; }
            public Optional<NavigationCell> collisionAt(BlockPosition position) {
                assertTrue(position.equals(low.support()) || position.equals(high.support()),
                        "impossible layers must not survey body volumes or their neighbours");
                return Optional.of(NavigationCell.SOLID);
            }
        };
        var geometry = KnownPedestrianNavigation.geometry(bootstrap, Set.of(), surveyed);
        assertFalse(geometry.canTraverse(low, high));
        assertFalse(geometry.canTraverse(high, low));
    }

    @Test void columnFactsAreReusedWithinOneImmutableViewAndRefreshedInItsSuccessor() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:column-reuse"), 41);
        var low = SurfaceAnchor.at(-17, 63, -1); var high = SurfaceAnchor.at(-17, 70, -1);
        var surfacesRead = new java.util.concurrent.atomic.AtomicInteger();
        var detailRead = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Function<Boolean, BoundedPedestrianApproach.SurveyedSurface> source = detailed ->
                new BoundedPedestrianApproach.SurveyedSurface() {
                    public SurfaceAnchor at(int x, int z) { return low; }
                    public List<SurfaceAnchor> surfacesAt(int x, int z) {
                        surfacesRead.incrementAndGet(); return detailed ? List.of(low, high) : List.of(low);
                    }
                    public boolean detailedCollisionAt(int x, int z) { detailRead.incrementAndGet(); return detailed; }
                };
        var original = KnownPedestrianNavigation.geometry(bootstrap, Set.of(), source.apply(false));
        for (int i = 0; i < 3; i++) {
            assertEquals(List.of(low), original.surfacesAt(-17, -1));
            assertFalse(original.collisions().orElseThrow().detailedAt(-17, -1));
        }
        assertEquals(1, surfacesRead.get()); assertEquals(1, detailRead.get());
        var successor = KnownPedestrianNavigation.geometry(bootstrap, Set.of(), source.apply(true));
        assertEquals(List.of(low, high), successor.surfacesAt(-17, -1));
        assertTrue(successor.collisions().orElseThrow().detailedAt(-17, -1));
        assertEquals(List.of(low), original.surfacesAt(-17, -1));
        assertFalse(original.collisions().orElseThrow().detailedAt(-17, -1));
        assertEquals(2, surfacesRead.get()); assertEquals(2, detailRead.get());
    }

    @Test void mutualContactConnectivityKeepsAsymmetricAscentAndDescent() {
        var low = SurfaceAnchor.at(0, 63, 0); var high = SurfaceAnchor.at(1, 64, 0);
        NavigationCollisionView view = position -> Optional.of(position.y() <= 63 || position.equals(high.support())
                ? NavigationCell.SOLID : NavigationCell.AIR);
        var descending = new UnitNavigationProfile(600_000, 1_950_000, 0, 1, Set.of(TraversalCapability.PEDESTRIAN));
        var bottom = new NavigationContact(low, .5, 64, .5);
        var top = new NavigationContact(high, 1.5, 65, .5);
        assertTrue(NavigationBodyGeometry.traversable(view, descending, top, bottom));
        assertFalse(NavigationBodyGeometry.traversable(view, descending, bottom, top));
        assertFalse(NavigationBodyGeometry.mutuallyTraversable(view, descending, top, bottom));
        var level = new NavigationContact(low, .7, 64, .5);
        assertTrue(NavigationBodyGeometry.mutuallyTraversable(view, descending, bottom, level));
    }

    @Test void aBuriedContactIsKnownBlockedWithoutSurveyingTheUnrelatedHalo() {
        var support = SurfaceAnchor.at(-17, 63, -1);
        NavigationCollisionView view = position -> {
            assertEquals(support.x(), position.x(), "a known local overlap needs no neighbouring survey");
            assertEquals(support.z(), position.z(), "a known local overlap needs no neighbouring survey");
            return Optional.of(NavigationCell.SOLID);
        };
        for (var profile : List.of(UnitNavigationProfile.VILLAGER, UnitNavigationProfile.DONKEY)) {
            assertTrue(NavigationBodyGeometry.known(view, support, profile));
            assertTrue(NavigationBodyGeometry.contacts(view, support, profile, .5, .5).isEmpty());
        }
    }

    @Test void aClearFirstBodyCellDoesNotCertifyUnknownOrProtrudingNeighbours() {
        var support = SurfaceAnchor.at(0, 63, 0);
        var body = support.support().offset(0, 1, 0);
        NavigationCollisionView unknown = position -> position.equals(body)
                ? Optional.of(NavigationCell.AIR) : Optional.empty();
        assertEquals(NavigationBodyGeometry.Clearance.UNKNOWN,
                NavigationBodyGeometry.clearance(unknown, UnitNavigationProfile.VILLAGER, .5, 64, .5));
        var protrusion = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(-1, 0, 0, 1, 1, 1))), true);
        NavigationCollisionView blocked = position -> Optional.of(position.equals(body.offset(1, 0, 0))
                ? protrusion : NavigationCell.AIR);
        assertEquals(NavigationBodyGeometry.Clearance.BLOCKED,
                NavigationBodyGeometry.clearance(blocked, UnitNavigationProfile.VILLAGER, .5, 64, .5));
    }

    @Test void geographicLandingUsesSupportUnderTheWholeFootprintWithoutMovingItsCentre() {
        var lower = SurfaceAnchor.at(0, 63, 0); var edge = SurfaceAnchor.at(1, 64, 0);
        NavigationCollisionView view = position -> Optional.of(position.equals(edge.support()) || position.y() <= 63
                ? NavigationCell.SOLID : NavigationCell.AIR);
        java.util.function.BiFunction<Integer, Integer, List<SurfaceAnchor>> surfaces =
                (x, z) -> List.of(x == 1 && z == 0 ? edge : SurfaceAnchor.at(x, 63, z));
        assertTrue(NavigationBodyGeometry.contacts(view, lower, UnitNavigationProfile.DONKEY, .95, .5).isEmpty(),
                "the higher neighbour blocks landing on the centre column's lower floor");
        var contacts = NavigationBodyGeometry.contactsAt(view, surfaces, UnitNavigationProfile.DONKEY, .95, .5);
        var contact = contacts.stream().filter(value -> value.support().equals(edge)).findFirst().orElseThrow();
        assertEquals(.95, contact.x()); assertEquals(.5, contact.z()); assertEquals(65, contact.feetY());
        assertTrue(NavigationBodyGeometry.supports(view, UnitNavigationProfile.DONKEY, contact));
        var located = ActorLocation.standingOn(lower, ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY).withColdContact(contact);
        assertEquals(edge.standingBody(), located.body()); assertEquals(edge, located.supportingSurface()); assertEquals(contact, located.contact());
        NavigationCollisionView unknown = position -> position.equals(edge.support()) ? Optional.empty() : view.cell(position);
        assertTrue(NavigationBodyGeometry.contactsAt(unknown, surfaces, UnitNavigationProfile.DONKEY, .95, .5).isEmpty(),
                "an unknown neighbouring block cannot supply a landing or known body clearance");
        NavigationCollisionView ceiling = position -> position.equals(new BlockPosition(0, 66, 0)) ? Optional.of(NavigationCell.SOLID) : view.cell(position);
        assertTrue(NavigationBodyGeometry.contactsAt(ceiling, surfaces, UnitNavigationProfile.DONKEY, .95, .5).isEmpty(),
                "a neighbouring support does not waive the full body's overhead clearance");
    }

    @Test void outdoorForecastCannotLandOnACaveFloorBelowAnUnwalkableSurface() {
        var wet = new NavigationCell(NavigationShape.EMPTY, false);
        NavigationCollisionView view = position -> Optional.of(position.y() <= 20 || position.y() >= 24 && position.y() <= 50
                ? NavigationCell.SOLID : position.y() >= 51 && position.y() <= 62 ? wet : NavigationCell.AIR);
        java.util.function.BiFunction<Integer, Integer, List<SurfaceAnchor>> surfaces =
                (x, z) -> List.of(SurfaceAnchor.at(x, 20, z), SurfaceAnchor.at(x, 50, z));
        assertFalse(NavigationBodyGeometry.contactsAt(view, surfaces, UnitNavigationProfile.DONKEY, .5, .5).isEmpty(),
                "the cave really has supported physical space");
        assertTrue(NavigationBodyGeometry.surfaceContactsAt(view, surfaces, UnitNavigationProfile.DONKEY, .5, .5, 64).isEmpty(),
                "that cave is not an outdoor approach through the water above it");
    }

    @Test void forecastUnderACanopyKeepsTheNearbyGroundInsteadOfJumpingToTheRoof() {
        NavigationCollisionView view=position -> Optional.of(position.y()<=67 || position.y()==77 ? NavigationCell.SOLID : NavigationCell.AIR);
        java.util.function.BiFunction<Integer,Integer,List<SurfaceAnchor>> surfaces=(x,z)->List.of(SurfaceAnchor.at(x,67,z),SurfaceAnchor.at(x,77,z));
        var contacts=NavigationBodyGeometry.surfaceContactsAt(view,surfaces,UnitNavigationProfile.VILLAGER,-489.5,5133.5,68);
        assertEquals(68,contacts.getFirst().feetY());assertEquals(67,contacts.getFirst().support().y());
        var above=NavigationBodyGeometry.surfaceContactsAt(view,surfaces,UnitNavigationProfile.VILLAGER,-489.5,5133.5,81);
        assertFalse(above.stream().anyMatch(c -> c.support().y()==67),"a downward projection cannot pass through a real roof");
    }

    @Test void anOpenVerticalTrapdoorBesideTheFootprintIsNotABlockedApproach() {
        var support = SurfaceAnchor.at(3478, 66, 2829);
        var open = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, .1875, 1, 1))), true);
        NavigationCollisionView view = position -> Optional.of(position.equals(support.support()) ? NavigationCell.SOLID
                : position.equals(support.support().offset(0, 1, 0)) ? open : NavigationCell.AIR);
        assertFalse(NavigationBodyGeometry.contacts(view, support, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
        var closed = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .1875, 1))), true);
        NavigationCollisionView blocked = position -> Optional.of(position.equals(support.support()) ? NavigationCell.SOLID
                : position.equals(support.support().offset(0, 1, 0)) ? closed : NavigationCell.AIR);
        assertTrue(NavigationBodyGeometry.contacts(blocked, support, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
        NavigationCollisionView missing = position -> position.equals(support.support().offset(0, 1, 0)) ? Optional.empty() : view.cell(position);
        assertFalse(NavigationBodyGeometry.known(missing, support, UnitNavigationProfile.VILLAGER));
    }
    @Test void aCornerStairSupportsTheWholeFootprintEvenWhenTheCentreRayMissesItsUpperQuarter() {
        var support = SurfaceAnchor.at(20, 66, 20);
        var corner = new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .5, 1),
                new NavigationShape.Box(0, .5, .5, .5, 1, 1)));
        NavigationCollisionView view = p -> Optional.of(p.equals(support.support()) ? new NavigationCell(corner, true)
                : p.y() < 66 ? NavigationCell.SOLID : NavigationCell.AIR);
        var contacts = NavigationBodyGeometry.contacts(view, support, UnitNavigationProfile.VILLAGER, .5, .5);
        assertEquals(List.of(new NavigationContact(support, 20.5, 67, 20.5)), contacts);
        assertTrue(NavigationBodyGeometry.supports(view, UnitNavigationProfile.VILLAGER, contacts.getFirst()));
        assertFalse(NavigationBodyGeometry.supports(view, UnitNavigationProfile.VILLAGER, new NavigationContact(support, 20.5, 66.5, 20.5)),
                "the lower centre-ray height intersects the stair quarter touched by the body");
        assertEquals(1, NavigationBodyGeometry.supportTop(corner, .5, .5, UnitNavigationProfile.VILLAGER.width()).orElseThrow());
        NavigationCollisionView blocked = p -> p.equals(support.support().offset(0, 1, 0)) ? Optional.of(NavigationCell.SOLID) : view.cell(p);
        assertTrue(NavigationBodyGeometry.contacts(blocked, support, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
        var seat = new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .5, 1),
                new NavigationShape.Box(0, .5, .9, 1, 1.5, 1)));
        assertEquals(.5, NavigationBodyGeometry.supportTop(seat, .5, .5, UnitNavigationProfile.VILLAGER.width()).orElseThrow(),
                "a backrest outside the footprint cannot lift the seated or standing point");
    }
    @Test void wetCellAllowsOnlyRealDryTopContactAndRetainsSurfaceHazardsThroughRecovery() {
        var from=SurfaceAnchor.at(20,63,20);var to=SurfaceAnchor.at(21,63,20);
        var top=new NavigationShape(List.of(new NavigationShape.Box(0,.8125,0,1,1,1)));
        var wetTop=new NavigationCell(top,false,Optional.of(new NavigationBlockState("minecraft:iron_trapdoor",Map.of(
                "waterlogged","true","half","top","open","false","powered","false","facing","east"))),Optional.empty(),true);
        var bottom=new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0,0,0,1,.5,1))),false,Optional.empty(),Optional.empty(),true);
        var damaging=new NavigationCell(NavigationShape.FULL,false,Optional.empty(),Optional.empty(),false);
        for(var cell:List.of(wetTop,bottom,damaging,new NavigationCell(NavigationShape.EMPTY,false))) {
            PedestrianRouteGeometry raw=new PedestrianRouteGeometry() {
                public WorldBounds bounds(){return new WorldBounds(18,18,8,8);}
                public SurfaceAnchor supportAt(int x,int z){return SurfaceAnchor.at(x,63,z);}
                public boolean blocked(SurfaceAnchor surface){return false;}
                public Optional<NavigationCollisionView> collisions(){return Optional.of(p->Optional.of(p.equals(to.support())?cell:p.y()<=63?NavigationCell.SOLID:NavigationCell.AIR));}
            };
            var geometry=new ProfiledPedestrianGeometry(raw,UnitNavigationProfile.VILLAGER,ignored->false);
            assertEquals(cell==wetTop,geometry.canTraverse(from,to),"only the real top above the excluded medium permits arrival");
            assertEquals(cell==wetTop,geometry.canTraverse(to,from),"the recorded guard must be able to leave the waterlogged top");
        }
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:wet-support"),41));
        state=new NavigationGeometryObserved(0,Map.of(to.support(),NavigationObservation.known(wetTop))).apply(state,NavigationGeometryObserved.OWNER);
        var codec=new FrontierWorldStateCodec();var after=codec.decode(codec.encode(state));
        assertEquals(wetTop,after.navigationGeometry().cells().get(to.support()).cell().orElseThrow());
        var material=new StructureMaterial.Authored(wetTop.observedState().orElseThrow(),"minecraft:iron_trapdoor",Optional.empty());
        var row=io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingCollisionCatalog.row(material,NavigationObservation.known(wetTop));
        assertEquals(wetTop,io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingCollisionCatalog.decode(row.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .get(material.block()).cell().orElseThrow());
        assertThrows(IllegalArgumentException.class,()->io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingCollisionCatalog.decode(
                row.replace("false,true","false").getBytes(java.nio.charset.StandardCharsets.UTF_8)),"missing contact safety is not an old-world default");
    }
    @Test void recessedFieldCanJumpOntoItsOneBlockHigherBankWithoutGrantingAOneAndAHalfBlockJump() {
        var from = SurfaceAnchor.at(0, 63, 0); var to = SurfaceAnchor.at(1, 64, 0);
        for (double soilTop : List.of(.9375, .5)) {
            var soil = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, soilTop, 1))), true);
            PedestrianRouteGeometry raw = new PedestrianRouteGeometry() {
                public WorldBounds bounds() { return new WorldBounds(-2, -2, 5, 5); }
                public SurfaceAnchor supportAt(int x, int z) { return x == 0 && z == 0 ? from : SurfaceAnchor.at(x, 64, z); }
                public boolean blocked(SurfaceAnchor at) { return false; }
                public Optional<NavigationCollisionView> collisions() { return Optional.of(p -> Optional.of(
                        p.equals(from.support()) ? soil : p.y() <= (p.x() == 0 && p.z() == 0 ? 62 : 64) ? NavigationCell.SOLID : NavigationCell.AIR)); }
            };
            var walker = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, ignored -> false);
            assertEquals(soilTop == .9375, walker.canTraverse(from, to), "native jump ceiling is1.125 actual feet, including recessed soil");
            assertEquals(soilTop == .9375, walker.canProjectPlacement(from, to));
            var flat = new UnitNavigationProfile(600_000, 1_950_000, 0, 1, Set.of(TraversalCapability.PEDESTRIAN));
            assertFalse(new ProfiledPedestrianGeometry(raw, flat, ignored -> false).canTraverse(from, to));
        }
    }
    @Test void recessedPathEntersTheLowEdgeOfAStairWithoutCrossingAHeadObstacle() {
        var stair=new NavigationCell(new NavigationShape(List.of(
                new NavigationShape.Box(0,0,0,1,.5,1),new NavigationShape.Box(.5,.5,0,1,1,1))),true);
        var path=new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0,0,0,1,.9375,1))),true);
        var from=SurfaceAnchor.at(20,63,20);var to=SurfaceAnchor.at(21,64,20);
        for(boolean blocked:List.of(false,true)) {
            PedestrianRouteGeometry raw=new PedestrianRouteGeometry() {
                public WorldBounds bounds(){return new WorldBounds(18,18,8,8);}
                public SurfaceAnchor supportAt(int x,int z){return x==21&&z==20?to:SurfaceAnchor.at(x,63,z);}
                public boolean blocked(SurfaceAnchor surface){return false;}
                public Optional<NavigationCollisionView> collisions(){return Optional.of(p -> Optional.of(
                        p.equals(to.support())?stair:p.equals(from.support())?path:
                        blocked&&p.equals(to.support().offset(0,1,0))?NavigationCell.SOLID:
                        p.y()<=63?NavigationCell.SOLID:NavigationCell.AIR));}
            };
            var geometry=new ProfiledPedestrianGeometry(raw,UnitNavigationProfile.VILLAGER,ignored -> false);
            assertEquals(!blocked,geometry.canTraverse(from,to));
            assertEquals(!blocked,geometry.canTraverse(to,from));
        }
    }
    @Test void manualPassageRetainsActualCollisionAndExplicitTraversalCapabilityThroughRecovery() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:manual-passage"), 41));
        var position = new BlockPosition(20, 64, 20);
        var closed = new NavigationCell(NavigationShape.FULL, true,
                Optional.of(new NavigationBlockState("fixture:manual-passage", Map.of())), Optional.of(NavigationShape.EMPTY));
        state = new NavigationGeometryObserved(0, Map.of(position, NavigationObservation.known(closed)))
                .apply(state, NavigationGeometryObserved.OWNER);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(state));
        assertEquals(closed, recovered.navigationGeometry().cells().get(position).cell().orElseThrow());
        assertEquals(NavigationShape.FULL, closed.shape(), "planning cannot rewrite the observed physical shape");
        assertEquals(NavigationShape.EMPTY, closed.passageTransit().shape());
        assertTrue(recovered.actorLocations().values().stream().filter(a -> a.kind() == ActorKind.RESIDENT)
                .allMatch(a -> a.navigationProfile().operatesPassages()));
        assertFalse(UnitNavigationProfile.DONKEY.operatesPassages());
        assertFalse(UnitNavigationProfile.ZOMBIE.operatesPassages());
        PedestrianRouteGeometry raw = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(18,18,5,5); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x,63,z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
            public Optional<NavigationCollisionView> collisions() { return Optional.of(p -> Optional.of(p.y()==63
                    ? NavigationCell.SOLID : p.x()==20 && p.z()==20 && (p.y()==64 || p.y()==65) ? closed : NavigationCell.AIR)); }
        };
        var station = SurfaceAnchor.at(20,63,20);
        var operatorGeometry = new ProfiledPedestrianGeometry(raw, UnitNavigationProfile.VILLAGER, ignored -> false);
        assertTrue(operatorGeometry.clearanceKnown(station), "the closed passage is known before its operated transit is considered");
        assertTrue(operatorGeometry.clearBody(station), "a capable traveller can plan through a manual passage");
        assertFalse(operatorGeometry.clearStation(station), "conditional transit never grants exact physical placement");
        var nonOperator = new UnitNavigationProfile(600_000,1_950_000,1,1,Set.of(TraversalCapability.PEDESTRIAN));
        assertFalse(new ProfiledPedestrianGeometry(raw, nonOperator, ignored -> false).clearStation(station),
                "body size alone must not grant interaction capability");
        byte[] unsupported = codec.encode(recovered); unsupported[4] = 1; unsupported[5] = 80; // schema336 lacks these declarations
        assertThrows(IllegalArgumentException.class, () -> codec.decode(unsupported));
    }
    @Test void warmedBoundsCheckRejectsChangedGeometryAndDoesNotPoisonItsPredecessor() {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:geometry-bounds"), 41));
        var bounds = initial.bootstrap().bounds(); var inside = new BlockPosition(bounds.minX(), 60, bounds.minZ());
        var state = initial.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(inside, NavigationObservation.known(NavigationCell.SOLID)))));
        var outside = new BlockPosition(bounds.maxXExclusive(), 60, bounds.minZ());
        var invalid = new NavigationGeometryState(2, Map.of(outside, NavigationObservation.known(NavigationCell.SOLID)));
        assertThrows(IllegalArgumentException.class, () -> state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(invalid)));
        assertEquals(state, state.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(state.navigationGeometry())));
        var codec = new FrontierWorldStateCodec(); assertEquals(state, codec.decode(codec.encode(state)));
    }
    @Test void backgroundShapeSnapshotCannotEvictUnchangedOwnerProjection() throws Exception {
        var point = new BlockPosition(20, 64, 20);
        var partial = new NavigationGeometryState(0, Map.of(point, NavigationObservation.known(SLAB)), Map.of());
        var full = new NavigationGeometryState(1, Map.of(point, NavigationObservation.known(NavigationCell.SOLID)), Map.of());
        var owner = RetainedNavigationGeometry.facts(partial, Map.of());
        var worker = new java.util.concurrent.FutureTask<Void>(() -> {
            assertEquals(owner, RetainedNavigationGeometry.facts(partial, Map.of()));
            assertEquals(Optional.of(NavigationCell.SOLID), RetainedNavigationGeometry.facts(full, Map.of()).get(point));
            return null;
        });
        var thread = new Thread(worker); thread.start(); worker.get(); thread.join();
        assertSame(owner, RetainedNavigationGeometry.facts(partial, Map.of()), "background input cannot force the owner to rebuild unchanged facts");
        assertEquals(Optional.of(SLAB), owner.get(point));
        assertEquals(Optional.of(NavigationCell.SOLID), RetainedNavigationGeometry.facts(full, Map.of()).get(point));
    }
    @Test void retainedDefinitionChangesTrackExactStatesAndForgetRemovedSources() {
        var left = new BlockPosition(-1, 64, -1); var right = new BlockPosition(32, 64, 0);
        var lower = new NavigationBlockState("minecraft:oak_slab", Map.of("type", "bottom"));
        var upper = new NavigationBlockState("minecraft:oak_slab", Map.of("type", "top"));
        var unknown = NavigationObservation.unavailable(NavigationObservation.Kind.POSITION_REQUIRED);
        var lowerCell = new NavigationCell(SLAB.shape(), true, Optional.of(lower));
        var upperCell = new NavigationCell(SLAB.shape(), true, Optional.of(upper));
        var lowerDefinition = NavigationObservation.known(lowerCell);
        var upperDefinition = NavigationObservation.known(upperCell);
        var sources = RegionalBlockMap.copyOf(Map.of(left, lower, right, upper));
        var before = new NavigationGeometryState(0, Map.of(), Map.of(lower, lowerDefinition, upper, upperDefinition));
        var original = RetainedNavigationGeometry.facts(before, sources);
        var changed = new NavigationGeometryState(1, Map.of(), Map.of(lower, unknown, upper, upperDefinition));
        var result = RetainedNavigationGeometry.facts(changed, sources);
        assertEquals(Optional.empty(), result.get(left));
        assertEquals(Optional.of(upperCell), result.get(right));
        assertSame(original.in(Region.at(right)), result.in(Region.at(right)));
        assertEquals(Optional.of(lowerCell), original.get(left), "published facts remain immutable");
        var removed = sources.replace(Map.of(Region.at(left), Map.of()));
        var withoutLeft = RetainedNavigationGeometry.facts(changed, removed);
        assertNull(withoutLeft.get(left));
        assertSame(withoutLeft, RetainedNavigationGeometry.facts(before, removed), "a removed source no longer depends on its old definition");
        var restored = RetainedNavigationGeometry.facts(before, sources);
        assertEquals(Optional.of(lowerCell), restored.get(left), "an out-of-order snapshot must rebuild the right dependencies");
        var absent = new NavigationGeometryState(2, Map.of(), Map.of(upper, upperDefinition));
        assertNull(RetainedNavigationGeometry.facts(absent, sources).get(left), "an absent definition differs from explicit unknown");
    }
    @Test void typedUnknownAndNeighbourDependenciesSurviveCodecAndColdChangesInvalidateCapturedShapes() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:context-shape"), 41));
        var origin = new BlockPosition(20, 64, 20); var neighbour = origin.offset(1, 0, 0);
        var stone = new NavigationBlockState("minecraft:stone", Map.of());
        var air = new NavigationBlockState("minecraft:air", Map.of());
        var evidence = NavigationObservation.known(new NavigationCell(NavigationShape.FULL, true, Optional.of(stone)),
                Map.of(neighbour, Optional.of(stone)));
        var update = new NavigationGeometryObserved(0, Map.of(origin, evidence));
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(update, codecs.decode(update.type(), codecs.encode(update)));
        state = update.apply(state, NavigationGeometryObserved.OWNER);
        var codec = new FrontierWorldStateCodec(); state = codec.decode(codec.encode(state));
        assertEquals(evidence, state.navigationGeometry().cells().get(origin));
        var base = (BoundedPedestrianApproach.SurveyedSurface) (x, z) -> SurfaceAnchor.at(x, 63, z);
        var before = RetainedNavigationGeometry.overlay(base, state.navigationGeometry(), Map.of(origin, stone, neighbour, stone));
        assertTrue(before.collisionAt(origin).isPresent());
        assertTrue(before.surfacesAt(origin.x(), origin.z()).contains(new SurfaceAnchor(origin)));
        var after = RetainedNavigationGeometry.overlay(base, state.navigationGeometry(), Map.of(origin, stone, neighbour, air));
        assertFalse(after.blockKnown(origin), "COLD neighbour change must not reuse the previous physical shape");
        assertFalse(after.surfacesAt(origin.x(), origin.z()).contains(new SurfaceAnchor(origin)));
        assertTrue(after.detailedCollisionAt(origin.x() + 3, origin.z() + 3), "the same footprint still needs its contextual halo");
        var replaced = RetainedNavigationGeometry.overlay(base, state.navigationGeometry(), Map.of(origin, air, neighbour, air));
        assertTrue(replaced.blockKnown(origin), "a replaced source cannot inherit its old contextual shape's unknown fence");
        for (var kind : NavigationObservation.Kind.values()) if (kind != NavigationObservation.Kind.KNOWN) {
            var change = new NavigationGeometryObserved(1, Map.of(origin, NavigationObservation.unavailable(kind)));
            assertEquals(change, codecs.decode(change.type(), codecs.encode(change)));
        }
        assertThrows(IllegalArgumentException.class, () -> NavigationObservation.known(NavigationCell.AIR,
                Map.of(neighbour, Optional.empty())));
    }
    @Test void knownFluidBesideFarmlandDoesNotInvalidateDryContactButCannotBeCrossed() {
        var support = SurfaceAnchor.at(0, 63, 0);
        var farmland = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(0, 0, 0, 1, .9375, 1))), true);
        var water = new NavigationCell(NavigationShape.FULL, false);
        NavigationCollisionView view = p -> Optional.of(p.equals(new BlockPosition(1, 63, 0)) ? water
                : p.y() == 63 ? farmland : NavigationCell.AIR);
        assertTrue(NavigationBodyGeometry.known(view, support, UnitNavigationProfile.VILLAGER));
        assertFalse(NavigationBodyGeometry.contacts(view, support, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
        assertTrue(NavigationBodyGeometry.contacts(view, SurfaceAnchor.at(1, 63, 0), UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
    }
    private static final NavigationCell SLAB = new NavigationCell(new NavigationShape(List.of(
            new NavigationShape.Box(0, 0, 0, 1, .5, 1))), true);
    @Test void declaredColdShapesUseTheRegisteredProcessAndStableCodecWithoutLoadedCells() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:shape-catalog"), 41));
        var block = new NavigationBlockState("minecraft:stone_slab", Map.of("type", "bottom", "waterlogged", "false"));
        var shape = new NavigationCell(SLAB.shape(), true, Optional.of(block));
        var update = new NavigationGeometryObserved(0, Map.of(), Map.of(block, NavigationObservation.known(shape)));
        var registry = FrontierWorldRuntimeDefinition.processRegistry();
        var owner = registry.requireCommandOwner(update.type());
        assertEquals("navigation-geometry", owner);
        assertEquals(owner, registry.requireReducedEventOwner(update.type()));
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        var decoded = codecs.decode(update.type(), codecs.encode(update)); assertEquals(update, decoded);
        var commandId = new CommandId("command:shape-catalog");
        var command = new FrontierCommand(FrontierCommand.SCHEMA_VERSION, commandId, state.bootstrap().worldId(),
                new Revision(0), new SimInstant(0), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(commandId), decoded);
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.CommandPlan.Accepted.class,
                io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog.planCommand(owner, state, command));
        var event = new FrontierEvent(FrontierEvent.SCHEMA_VERSION, new EventId("event:shape-catalog"),
                new TransactionId("transaction:shape-catalog"), state.bootstrap().worldId(), new Revision(1), new SimInstant(0),
                NavigationGeometryObserved.OWNER, CauseChain.root(commandId), decoded);
        var changed = io.farfrontier.palemirror.frontier.v3.process.FrontierWorldProcessCatalog.reduce(owner, state, event);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(changed));
        assertEquals(changed.navigationGeometry(), recovered.navigationGeometry());
        var source = new BlockPosition(20, 64, 20);
        var base = (BoundedPedestrianApproach.SurveyedSurface) (x, z) -> SurfaceAnchor.at(x, 64, z);
        var overlay = RetainedNavigationGeometry.overlay(base, recovered.navigationGeometry(), Map.of(source, block));
        assertEquals(Optional.of(shape), overlay.collisionAt(source));
        assertTrue(recovered.navigationGeometry().cells().isEmpty(), "COLD catalog needs no physical visit");
        assertThrows(IllegalArgumentException.class, () -> new NavigationGeometryState(0, Map.of(), Map.of(block, NavigationObservation.known(NavigationCell.SOLID))));
        var old = codec.encode(changed); old[4] = 1; old[5] = 31; // old schema287
        assertThrows(IllegalArgumentException.class, () -> codec.decode(old));
    }
    @Test void widthAndOverheadGeometryAreIndependentOfSupportAndShapeDefinitions() {
        var support = SurfaceAnchor.at(0, 64, 0);
        NavigationCollisionView passage = p -> Optional.of(p.y() == 64 || Math.abs(p.z()) == 1 && p.y() >= 65 && p.y() <= 66
                ? NavigationCell.SOLID : NavigationCell.AIR);
        assertFalse(NavigationBodyGeometry.contacts(passage, support, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
        assertTrue(NavigationBodyGeometry.contacts(passage, support, UnitNavigationProfile.DONKEY, .5, .5).isEmpty());
        NavigationCollisionView ceiling = p -> p.equals(new BlockPosition(0, 66, 0)) ? Optional.of(SLAB) : passage.cell(p);
        assertTrue(NavigationBodyGeometry.contacts(ceiling, support, UnitNavigationProfile.VILLAGER, .5, .5).isEmpty());
    }
    @Test void fractionalContactAndSweptVolumeUseRealShapeNotWholeOccupiedVoxel() {
        var from = SurfaceAnchor.at(0, 64, 0); var to = SurfaceAnchor.at(1, 64, 0);
        NavigationCollisionView view = p -> Optional.of(p.equals(from.support()) ? SLAB
                : p.y() == 64 ? NavigationCell.SOLID : NavigationCell.AIR);
        var start = NavigationBodyGeometry.contacts(view, from, UnitNavigationProfile.VILLAGER, .5, .5).getFirst();
        var end = NavigationBodyGeometry.contacts(view, to, UnitNavigationProfile.VILLAGER, .5, .5).getFirst();
        assertEquals(64.5, start.feetY()); assertEquals(65, end.feetY());
        assertTrue(NavigationBodyGeometry.traversable(view, UnitNavigationProfile.VILLAGER, start, end));
        var thinWall = new NavigationCell(new NavigationShape(List.of(new NavigationShape.Box(.05, 0, 0, .07, 1, 1))), true);
        NavigationCollisionView blocked = p -> p.equals(new BlockPosition(1, 65, 0)) ? Optional.of(thinWall) : view.cell(p);
        assertFalse(NavigationBodyGeometry.traversable(blocked, UnitNavigationProfile.VILLAGER, start, end), "continuous sweep must see a thin wall");
    }
    @Test void shapeObservationSurvivesOrdinaryStateUpdatesAndRecoveryAndInvalidatesOnlyLocalGraphs() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:shapes"), 41));
        var position = new BlockPosition(20, 64, 20);
        var observed = new NavigationGeometryObserved(0, Map.of(position, NavigationObservation.known(SLAB)));
        state = observed.apply(state, NavigationGeometryObserved.OWNER);
        var unchanged = state.withChanges(FrontierWorldStateUpdate.begin().inventory(state.inventory()));
        assertSame(state.navigationGeometry(), unchanged.navigationGeometry());
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(unchanged));
        assertEquals(state.navigationGeometry(), recovered.navigationGeometry());
        var previous = recovered;
        assertThrows(IllegalArgumentException.class, () -> observed.apply(previous, NavigationGeometryObserved.OWNER));
        assertThrows(IllegalArgumentException.class, () -> observed.apply(previous, new SubjectId("foreign:geometry")));
        var before = KnownPedestrianRouteKnowledge.forFrontier(recovered).geometry().regionalRevision().orElseThrow();
        var next = new NavigationGeometryObserved(1, Map.of(position, NavigationObservation.known(NavigationCell.AIR))).apply(recovered, NavigationGeometryObserved.OWNER);
        var after = KnownPedestrianRouteKnowledge.forFrontier(next).geometry().regionalRevision().orElseThrow();
        assertTrue(after.changesSince(before).contains(new PedestrianGeometryRevision.Region(1, 1)));
        assertFalse(after.changesSince(before).contains(new PedestrianGeometryRevision.Region(20, 20)));
    }
    @Test void deepObservedRockKeepsOneWalkableTopInsteadOfExhaustingTheLayeredRegionLimit() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:deep-observed-column"), 41);
        var facts = new HashMap<BlockPosition, NavigationObservation>();
        for (int y = -64; y <= 79; y++) facts.put(new BlockPosition(20, y, 20), NavigationObservation.known(NavigationCell.SOLID));
        var observed = NavigationGeometryState.empty().observe(0, facts);
        var base = (BoundedPedestrianApproach.SurveyedSurface) (x, z) -> SurfaceAnchor.at(x, 79, z);
        var overlay = RetainedNavigationGeometry.overlay(base, observed, Map.of());
        var revision = PedestrianGeometryRevision.initial();
        var full = new ProfiledPedestrianGeometry(KnownPedestrianNavigation.geometry(bootstrap, Set.of(), overlay, revision, Optional.of(revision)),
                UnitNavigationProfile.VILLAGER, ignored -> false);
        var geometry = new BoundedPedestrianGeometry(full, new WorldBounds(16, 16, 48, 16));
        var start = SurfaceAnchor.at(20, 79, 20); var target = SurfaceAnchor.at(50, 79, 20);
        assertTrue(geometry.surfacesAt(20, 20).size() > 64, "retained support candidates include buried blocks");
        assertFalse(geometry.blocked(start)); assertTrue(geometry.blocked(SurfaceAnchor.at(20, 78, 20)));
        try (var planner = new CooperativePedestrianPlanner()) {
            var result = planner.query(geometry, start, target, PedestrianRouteExtent.ESTIMATE);
            for (int turn = 0; result.awaitable() && turn < 200; turn++) {
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
                result = planner.query(geometry, start, target, PedestrianRouteExtent.ESTIMATE);
            }
            assertEquals(PedestrianRouteResult.Status.ESTIMATED, result.status());
            assertEquals(target, result.estimate().orElseThrow().destination());
        }
    }
    @Test void retainedOverlayDrivesTheActualProfiledPlannerAndUnknownNeverMeansAir() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:shape-route"), 41);
        var from = SurfaceAnchor.at(20, 64, 20); var to = SurfaceAnchor.at(21, 64, 20);
        var observations = NavigationGeometryState.empty().observe(0, Map.of(from.support(), NavigationObservation.known(SLAB)));
        var base = (BoundedPedestrianApproach.SurveyedSurface) (x, z) -> SurfaceAnchor.at(x, 64, z);
        var overlay = RetainedNavigationGeometry.overlay(base, observations, Map.of());
        var revision = PedestrianGeometryRevision.initial();
        var geometry = new ProfiledPedestrianGeometry(KnownPedestrianNavigation.geometry(bootstrap, Set.of(), overlay, revision, Optional.of(revision)),
                UnitNavigationProfile.VILLAGER, ignored -> false);
        assertTrue(geometry.canTraverse(from, to));
        var missing = observations.observe(1, Map.of(from.support().offset(0, 1, 0), NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING)));
        var changed = revision.changed(Set.of(new PedestrianGeometryRevision.Region(1, 1)));
        var unknown = new ProfiledPedestrianGeometry(KnownPedestrianNavigation.geometry(bootstrap, Set.of(),
                RetainedNavigationGeometry.overlay(base, missing, Map.of()), changed, Optional.of(changed)), UnitNavigationProfile.VILLAGER, ignored -> false);
        assertFalse(unknown.clearanceKnown(from));
        assertTrue(geometry.canTraverse(from, to), "reading a newer unknown revision cannot poison the captured predecessor's facts");
        var failure = assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> KnownPedestrianNavigation.plannedBetween(unknown, from, to));
        assertEquals(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, failure.status());
    }
    @Test void coldSourceTransitionCannotBeOverwrittenByOldPhysicalShape() {
        var p = new BlockPosition(20, 64, 20);
        var stone = new NavigationBlockState("minecraft:stone", Map.of());
        var air = new NavigationBlockState("minecraft:air", Map.of());
        var samples = NavigationGeometryState.empty().observe(0, Map.of(p, NavigationObservation.known(new NavigationCell(NavigationShape.FULL, true, Optional.of(stone)))));
        var base = (BoundedPedestrianApproach.SurveyedSurface) (x, z) -> SurfaceAnchor.at(x, 63, z);
        var overlay = RetainedNavigationGeometry.overlay(base, samples, Map.of(p, air));
        assertEquals(Optional.of(air), overlay.collisionAt(p).orElseThrow().observedState());
        assertEquals(NavigationShape.EMPTY, overlay.collisionAt(p).orElseThrow().shape());
        assertFalse(overlay.surfacesAt(20, 20).contains(new SurfaceAnchor(p)));
    }
}
