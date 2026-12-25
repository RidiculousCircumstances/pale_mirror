package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PedestrianAlternativeRoutesTest {
    @Test void unresolvedEarlySourcesCannotHideAnUncomputedReachableLaterSource() throws Exception {
        var unknown = java.util.stream.IntStream.rangeClosed(2, 5)
                .mapToObj(x -> SurfaceAnchor.at(x, 63, 2)).toList();
        var contacts = new ArrayList<>(unknown); contacts.add(READY);
        PedestrianRouteGeometry terrain = new PedestrianRouteGeometry() {
            private final PedestrianGeometryRevision revision = PedestrianGeometryRevision.initial();
            public WorldBounds bounds() { return GROUND.bounds(); }
            public SurfaceAnchor supportAt(int x, int z) { return GROUND.supportAt(x, z); }
            public boolean blocked(SurfaceAnchor point) { return false; }
            public boolean clearanceKnown(SurfaceAnchor point) { return !unknown.contains(point); }
            public Optional<PedestrianGeometryRevision> regionalRevision() { return Optional.of(revision); }
        };
        var routes = PedestrianAlternativeRoutes.sharedSearch(contacts, List::of, 2);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            for (int turn = 0; turn < 100; turn++) {
                var step = PedestrianRoutePlanning.prepareCursor(planner.readView(), PedestrianCalculationMemory.empty(), () ->
                        routes.advance((from, targets) -> PedestrianRouteRequest.toAny(terrain, from, targets), START,
                                ignored -> true, PreparationSliceBudget.bounded(4)));
                var selected = step.observation().result().flatMap(value -> value);
                if (selected.isPresent()) {
                    assertEquals(READY, selected.orElseThrow().value());
                    KnownPedestrianNavigation.requireRoute(terrain, selected.orElseThrow().route().route());
                    return;
                }
                step.acquire(); planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 8);
            }
        }
        fail("unresolved source contacts occupied the window while the reachable source was never computed");
    }
    @Test void mixedQueryFamiliesKeepTheirWholeEligibleCohortWithinTheTargetLimit() {
        var all = java.util.stream.IntStream.range(0, 5_000).mapToObj(x -> SurfaceAnchor.at(100 + x, 63, 0)).toList();
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of(0, 1),
                part -> all.subList(part * 2_500, (part + 1) * 2_500), 2, contact -> contact.x() % 2);
        var queried = new HashSet<List<SurfaceAnchor>>();
        PedestrianRoutePlanning.prepareCursor(planner(queried), PedestrianCalculationMemory.empty(), () ->
                routes.advance((from, targets) -> PedestrianRouteRequest.toAny(GROUND, from, targets), START,
                        ignored -> true, PreparationSliceBudget.bounded(30_000)));
        assertEquals(2, queried.stream().filter(targets -> targets.size() == 2_500).count(),
                "each family's complete cohort fits one query instead of hiding its tail behind another family");
        assertTrue(queried.stream().allMatch(targets -> targets.size() <= PedestrianRouteRequest.MAX_TARGETS
                && targets.stream().map(contact -> contact.x() % 2).distinct().count() == 1));
    }

    @Test void aPrefixCompletedAsMetadataEndsStartsWithoutWaitingForAnotherSearch() {
        var ready = new java.util.concurrent.atomic.AtomicBoolean();
        var other = SurfaceAnchor.at(3, 63, 0);
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of(0, 1), index -> {
            if (index == 1) ready.set(true);
            return List.of(index == 0 ? READY : other);
        }, 1);
        var queried = new HashSet<List<SurfaceAnchor>>();
        var planner = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor target) {
                return result(other);
            }
            public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                queried.add(request.targets());
                return result(ready.get() && request.targets().equals(List.of(READY)) ? READY : other);
            }
        };
        var prepared = PedestrianRoutePlanning.prepareCursor(planner, PedestrianCalculationMemory.empty(), () ->
                routes.advance((from, targets) -> PedestrianRouteRequest.toAny(GROUND, from, targets), START,
                        ignored -> true, PreparationSliceBudget.bounded(64)));
        assertEquals(0, prepared.observation().result().orElseThrow().orElseThrow().value());
        assertFalse(queried.contains(List.of(READY, other)), "a completed prefix already proves the visit");
    }

    private static final SurfaceAnchor START = SurfaceAnchor.at(0, 63, 0), READY = SurfaceAnchor.at(10, 63, 0);
    private static final PedestrianRouteGeometry GROUND = new PedestrianRouteGeometry() {
        public WorldBounds bounds() { return new WorldBounds(-1, -1, 16, 16); }
        public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
        public boolean blocked(SurfaceAnchor point) { return false; }
    };

    private static PedestrianRouteResult result(SurfaceAnchor target) {
        return target.equals(READY) ? new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND,
                java.util.stream.IntStream.rangeClosed(0, 10).mapToObj(x -> GROUND.supportAt(x, 0)).toList(), 1, 1, "ready")
                : new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending");
    }

    private static PedestrianRoutePlanner planner(Set<List<SurfaceAnchor>> queried) {
        return new PedestrianRoutePlanner() {
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
                return result(target);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                queried.add(request.targets());
                return result(request.targets().contains(READY) ? READY : request.targets().getFirst());
            }
        };
    }

    private static <T> Optional<Optional<PedestrianRouteCandidates.Selected<T>>> advance(
            PedestrianAlternativeRoutes<T> routes, int budget) {
        return routes.advance((start, targets) -> PedestrianRouteRequest.toAny(GROUND, start, targets),
                START, ignored -> true, PreparationSliceBudget.bounded(budget));
    }

    @Test void farProposalCanWinWhileLocalContactWaitsWithoutPretendingToHaveACellRoute() {
        var local = SurfaceAnchor.at(2, 63, 0); var farA = SurfaceAnchor.at(12, 63, 0); var farB = SurfaceAnchor.at(14, 63, 0);
        var contacts = Map.of("local", local, "farA", farA, "farB", farB);
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of("local", "farA", "farB"),
                key -> List.of(contacts.get(key)), 8, contact -> contact.x() >= 12 ? 1 : 0);
        var queried = new HashSet<List<SurfaceAnchor>>();
        var prepared = PedestrianRoutePlanning.prepareCursor(planner(queried), PedestrianCalculationMemory.empty(), () ->
                routes.advance((start, targets) -> PedestrianRouteRequest.toAny(GROUND, start, targets), START, ignored -> true,
                        PreparationSliceBudget.bounded(64), (start, targets) -> targets.contains(farB) ? Optional.of(farB) : Optional.empty()));
        var selected = prepared.observation().result().orElseThrow().orElseThrow();
        assertEquals("farB", selected.value(), "the actual chosen contact must select its own receiver");
        assertEquals(Optional.of(farB), selected.proposedContact()); assertTrue(selected.proof().isEmpty());
        assertEquals(Set.of(List.of(local)), queried, "far contacts use their forecast backend, never the native cell solver");
    }
    @Test void exhaustedFarForecastDoesNotEraseAReadyLocalReceiverOrBecomeAnUnknownWait() {
        var far = SurfaceAnchor.at(14, 63, 0);
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of("far", "local"), key -> List.of(key.equals("far") ? far : READY),
                8, contact -> contact.equals(far) ? 1 : 0);
        var queried = new HashSet<List<SurfaceAnchor>>();
        var prepared = PedestrianRoutePlanning.prepareCursor(planner(queried), PedestrianCalculationMemory.empty(), () ->
                routes.advance((start, targets) -> PedestrianRouteRequest.toAny(GROUND, start, targets), START, ignored -> true,
                        PreparationSliceBudget.bounded(64), (start, targets) -> {
                            if (targets.contains(far)) throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, "no coarse route");
                            return Optional.empty();
                        }));
        var selected = prepared.observation().result().orElseThrow().orElseThrow();
        assertEquals("local", selected.value()); assertEquals(READY, selected.route().route().getLast());
        assertEquals(Set.of(List.of(READY)), queried);
    }
    @Test void aPendingWarehouseCannotHideAnotherReachableWarehouseBehindItsRemainingContacts() {
        var first = java.util.stream.IntStream.rangeClosed(1, 9).mapToObj(x -> GROUND.supportAt(x, 0)).toList();
        var routes = new PedestrianAlternativeRoutes<>(List.of("pending", "ready"), key -> key.equals("ready") ? List.of(READY) : first, 8);
        var queries = new HashSet<List<SurfaceAnchor>>();
        var planner = planner(queries);
        for (int turn = 0; turn < 8; turn++) {
            var prepared = PedestrianRoutePlanning.prepareCursor(planner, PedestrianCalculationMemory.empty(), () -> advance(routes, 4));
            var selected = prepared.observation().result().flatMap(value -> value);
            if (selected.isEmpty()) continue;
            assertEquals("ready", selected.orElseThrow().value());
            assertEquals(READY, selected.orElseThrow().route().route().getLast());
            assertEquals(Set.of(first, List.of(READY)), queries, "one route demand per warehouse");
            return;
        }
        fail("pending warehouse hid the reachable warehouse");
    }

    @Test void reachableNearbyReceiverStartsBeforeTheDistantCatalogueIsDescribed() {
        var described = new AtomicInteger();
        var routes = PedestrianAlternativeRoutes.sharedSearch(java.util.stream.IntStream.range(0, 213).boxed().toList(), index -> {
            described.incrementAndGet();
            return List.of(index == 0 ? READY : GROUND.supportAt(3, 0));
        }, 8);
        var queries = new HashSet<List<SurfaceAnchor>>();
        for (int turn = 0; turn < 100; turn++) {
            var prepared = PedestrianRoutePlanning.prepareCursor(planner(queries), PedestrianCalculationMemory.empty(), () ->
                    routes.advance((start, goals) -> PedestrianRouteRequest.toAny(GROUND, start, goals), START, ignored -> true, PreparationSliceBudget.bounded(4)));
            var selected = prepared.observation().result().flatMap(value -> value);
            if (selected.isEmpty()) continue;
            assertEquals(0, selected.orElseThrow().value());
            assertEquals(READY, selected.orElseThrow().route().destination().orElseThrow());
            assertTrue(described.get() < 213, "a nearby ready visit must not wait for every unrelated warehouse description");
            return;
        }
        fail("ready receiver never started");
    }
    @Test void aCompletePendingCatalogueIsObservableWithoutDeclaringItsChoicesExhausted() {
        var pending = GROUND.supportAt(3, 0);
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of("first", "second", "third"), ignored -> List.of(pending), 2);
        assertFalse(routes.contactsPrepared());
        for (int turn = 0; turn < 30 && !routes.contactsPrepared(); turn++) {
            var prepared = PedestrianRoutePlanning.prepareCursor(planner(new HashSet<>()), PedestrianCalculationMemory.empty(),
                    () -> advance(routes, 2));
            assertTrue(prepared.observation().result().isEmpty());
        }
        assertTrue(routes.contactsPrepared(), "discovery can proceed after finite metadata work while routes keep waiting");
        assertFalse(routes.exhausted(), "waiting is no proof that any source is unreachable");
    }

    @Test void equallyEligibleEndpointsShareOneSearchAndUseItsExactContact() {
        var farther = SurfaceAnchor.at(3, 63, 0);
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of("pending", "ready", "also-ready"),
                endpoint -> endpoint.equals("pending") ? List.of(farther) : List.of(READY), 2);
        var queries = new HashSet<List<SurfaceAnchor>>();
        for (int turn = 0; turn < 6; turn++) {
            var prepared = PedestrianRoutePlanning.prepareCursor(planner(queries),
                    PedestrianCalculationMemory.empty(), () -> advance(routes, 3));
            var selected = prepared.observation().result().flatMap(value -> value);
            if (selected.isEmpty()) continue;
            assertEquals("ready", selected.orElseThrow().value());
            assertEquals(READY, selected.orElseThrow().route().destination().orElseThrow());
            assertEquals(Set.of(List.of(farther, READY)), queries);
            return;
        }
        fail("no destination was selected from the shared contacts");
    }

    @Test void metadataYieldsAndEmptyAlternativeDoNotConsumeAnUnpreparedChoice() {
        var reads = new AtomicInteger();
        var routes = new PedestrianAlternativeRoutes<>(List.of("empty", "ready"), key -> {
            reads.incrementAndGet();
            return key.equals("empty") ? List.of() : List.of(READY);
        }, 8);
        var planner = planner(new HashSet<>());
        for (int turn = 0; turn < 2; turn++) {
            var pending = PedestrianRoutePlanning.prepareCursor(planner, PedestrianCalculationMemory.empty(), () -> advance(routes, 1));
            assertTrue(pending.observation().result().isEmpty());
            assertTrue(pending.observation().requests().isEmpty());
        }
        routes.refreshDescriptions();
        for (int turn = 0; turn < 5; turn++) {
            var completed = PedestrianRoutePlanning.prepareCursor(planner, PedestrianCalculationMemory.empty(), () -> advance(routes, 2));
            var selected = completed.observation().result().flatMap(value -> value);
            if (selected.isEmpty()) continue;
            assertEquals("ready", selected.orElseThrow().value());
            assertEquals(2, reads.get(), "raw contact declarations survive the geometry refresh");
            return;
        }
        fail("retained contact filtering did not advance");
    }

    @Test void noEndpointsExhaustsWithoutInventingAContactOrRequest() {
        var routes = new PedestrianAlternativeRoutes<String>(List.of(), key -> { fail("no endpoint"); return List.of(); }, 8);
        assertTrue(advance(routes, 1).orElseThrow().isEmpty());
        assertTrue(routes.exhausted());
    }

    @Test void publicationsBetweenEverySliceCannotStarveTheFirstContactQuery() {
        var contacts = java.util.stream.IntStream.rangeClosed(1, 10).mapToObj(x -> GROUND.supportAt(x, 0)).toList();
        var routes = new PedestrianAlternativeRoutes<>(List.of("store"), ignored -> contacts, 2);
        var queried = new HashSet<List<SurfaceAnchor>>();
        for (int turn = 0; turn < 32; turn++) {
            routes.refreshDescriptions();
            var prepared = PedestrianRoutePlanning.prepareCursor(planner(queried),
                    PedestrianCalculationMemory.empty(), () -> advance(routes, 2));
            var selected = prepared.observation().result().flatMap(value -> value);
            if (selected.isPresent()) {
                assertEquals(READY, selected.orElseThrow().route().destination().orElseThrow());
                return;
            }
        }
        fail("geometry publications kept restarting a finite contact scan");
    }

    @Test void publicationsCannotRestartACompletedCatalogWhileRouteSelectionStillYields() {
        var closed = List.of(GROUND.supportAt(2, 0), GROUND.supportAt(3, 0));
        var targets = List.of(closed.get(0), closed.get(1), READY);
        var routes = PedestrianAlternativeRoutes.sharedSearch(targets, List::of, 8, SurfaceAnchor::x);
        var planner = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor target) {
                return target.equals(READY) ? result(READY)
                        : new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "closed");
            }
        };
        for (int turn = 0; turn < 64; turn++) {
            routes.refreshDescriptions();
            var step = PedestrianRoutePlanning.prepareCursor(planner, PedestrianCalculationMemory.empty(), () -> advance(routes, 1));
            var selected = step.observation().result().flatMap(value -> value);
            if (selected.isPresent()) {
                assertEquals(READY, selected.orElseThrow().value());
                KnownPedestrianNavigation.requireRoute(GROUND, selected.orElseThrow().route().route());
                return;
            }
        }
        fail("publications discarded the unfinished selection before it reached the usable receiver");
    }

    @Test void refreshRechecksOldContactsAndEventuallyFindsOneThatOpened() {
        var blocked = SurfaceAnchor.at(3, 63, 0);
        var routes = PedestrianAlternativeRoutes.sharedSearch(List.of("opens", "closes"),
                key -> List.of(key.equals("opens") ? READY : blocked), 2);
        var queries = new HashSet<List<SurfaceAnchor>>();
        var current = new java.util.concurrent.atomic.AtomicReference<>(blocked);
        for (int turn = 0; turn < 4; turn++) {
            PedestrianRoutePlanning.prepareCursor(planner(queries), PedestrianCalculationMemory.empty(), () ->
                    routes.advance((start, targets) -> PedestrianRouteRequest.toAny(GROUND, start, targets),
                            START, point -> point.equals(current.get()), PreparationSliceBudget.bounded(8)));
        }
        assertEquals(Set.of(List.of(blocked)), queries);
        queries.clear(); current.set(READY); routes.refreshDescriptions();
        for (int turn = 0; turn < 8; turn++) {
            var prepared = PedestrianRoutePlanning.prepareCursor(planner(queries), PedestrianCalculationMemory.empty(), () ->
                    routes.advance((start, targets) -> PedestrianRouteRequest.toAny(GROUND, start, targets),
                            START, point -> point.equals(current.get()), PreparationSliceBudget.bounded(8)));
            var selected = prepared.observation().result().flatMap(value -> value);
            if (selected.isPresent()) {
                assertEquals("opens", selected.orElseThrow().value());
                assertEquals(Set.of(List.of(READY)), queries, "a formerly clear contact is not a current route target");
                return;
            }
        }
        fail("the refreshed scan lost the contact that opened");
    }

    @Test void unusableEndpointsDoNotEachRequireAnOwnerRoundTrip() {
        var alternatives = java.util.stream.IntStream.rangeClosed(0, 12)
                .mapToObj(i -> i == 12 ? "ready" : "empty-" + i).toList();
        var routes = new PedestrianAlternativeRoutes<>(alternatives,
                endpoint -> endpoint.equals("ready") ? List.of(READY) : List.of(), 2);
        var prepared = PedestrianRoutePlanning.prepareCursor(planner(new HashSet<>()),
                PedestrianCalculationMemory.empty(), () -> advance(routes, 16));

        assertEquals("ready", prepared.observation().result().orElseThrow().orElseThrow().value());
    }
}
