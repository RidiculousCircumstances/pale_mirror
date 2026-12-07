package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/** Real source selector with a controlled route-result port. These checks grant
 * no native movement, land, extracted stock or manufactured equipment. */
@Timeout(15)
class OwnedMiningSourceSelectionTest {
    private static final FrontierWorldState WORLD = NativeResourceParityTest.world();
    private static List<ExactItemStack> forecastTools() {
        var home = WORLD.bootstrap().settlements().getFirst().id();
        return List.of("minecraft:stone_pickaxe", "minecraft:stone_shovel").stream().map(kind -> {
            var definition = WORLD.bootstrap().ruleset().tools().require(kind);
            return new ExactItemStack(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("item:forecast-" + kind.substring(10)),
                    home, kind, 1, new InventoryCustody.ContainerSlot(new io.farfrontier.palemirror.frontier.v3.api.SubjectId("container:forecast-tools"), 0),
                    new ItemCondition(definition.durability(), 0));
        }).toList();
    }
    private static OwnedMiningSourceSelection selection() {
        var home = WORLD.bootstrap().settlements().getFirst().id();
        var owner = ExtractionOwnerState.fresh(new CanonicalOwnerId(WORLD.bootstrap().worldId(), CanonicalOwnerId.Kind.EXTRACTION, home));
        return new OwnedMiningSourceSelection(new OwnedMiningSourceSelection.Input(WORLD, owner, WORLD.siteUses(), Map.of(), Map.of("minecraft:cobblestone", 1L)));
    }
    private static PedestrianRouteResult waiting() { return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "test:pending"); }
    private static PedestrianRouteResult denied() { return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 1, "test:disconnected-origin"); }
    private static PedestrianRouteResult found(SurfaceAnchor from, SurfaceAnchor to) {
        var path = new ArrayList<SurfaceAnchor>(); var point = from; path.add(point);
        while (!point.equals(to)) {
            int x = Integer.compare(to.x(), point.x()), z = x == 0 ? Integer.compare(to.z(), point.z()) : 0;
            if (x == 0 && z == 0) x = 1; // Vertical contact changes still require a horizontal pedestrian edge.
            int y = Integer.compare(to.y(), point.y());
            point = new SurfaceAnchor(point.support().offset(x, y, z)); path.add(point);
        }
        return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, path, 1, 1, "test:route-port-result");
    }
    private static PedestrianRoutePlanning.Observation<Optional<Optional<ExtractionOwnerState.Pending>>> step(
            OwnedMiningSourceSelection selection, FrontierWorldState current, PedestrianRoutePlanner routes) {
        return PedestrianRoutePlanning.prepare(routes, () -> selection.advance(current)).observation();
    }
    private static void park(OwnedMiningSourceSelection selection, PedestrianRoutePlanner routes) {
        while (!Thread.currentThread().isInterrupted()) {
            var observed = step(selection, WORLD, routes);
            assertFalse(observed.result().isPresent(), "fixture must reach an actual pending route, not manufacture a selected source");
            if (!observed.requests().isEmpty()) return;
        }
        fail("selector did not reach an observable route wait");
    }
    private static MiningSourceOpportunity opportunity() {
        var selector = selection();
        for (int n = 0; n < 100_000; n++) {
            var result = step(selector, WORLD, (geometry, from, to) -> found(from, to)).result();
            if (result.isEmpty()) continue;
            var pending = result.orElseThrow().orElseThrow();
            return new MiningSourceOpportunity("minecraft:cobblestone", selector.selectedTarget(), selector.selectedOpening(),
                    pending, Map.of(), 10_000);
        }
        throw new AssertionError("fixture must expose a valid known source");
    }
    @Test void acceptedOpportunityPinsTheOpeningAndUnknownChangesRequireReconsideration() {
        var opportunity = opportunity(); var home = WORLD.bootstrap().settlements().getFirst().id();
        var owner = ExtractionOwnerState.fresh(new CanonicalOwnerId(WORLD.bootstrap().worldId(), CanonicalOwnerId.Kind.EXTRACTION, home));
        var input = new OwnedMiningSourceSelection.Input(WORLD, owner, WORLD.siteUses(), Map.of(), Map.of("minecraft:cobblestone", 1L));
        var selected = new OwnedMiningSourceSelection(input, Optional.of(opportunity));
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        for (int n = 0; n < 10_000 && result.isEmpty(); n++) result = step(selected, WORLD, (g, a, b) -> found(a, b)).result();
        assertEquals(opportunity.proposal().site().layout(), result.orElseThrow().orElseThrow().site().layout());
        assertTrue(owner.sources().isEmpty(), "planning cannot admit physical sources");
        var point = opportunity.target().source();
        var changed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(point, NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        var stale = new OwnedMiningSourceSelection(new OwnedMiningSourceSelection.Input(changed, owner, changed.siteUses(), Map.of(),
                Map.of("minecraft:cobblestone", 1L)), Optional.of(opportunity));
        result = Optional.empty();
        for (int n = 0; n < 10_000 && result.isEmpty(); n++) result = step(stale, changed, (g, a, b) -> found(a, b)).result();
        assertTrue(result.orElseThrow().isEmpty(), "a changed opening cannot silently switch to another investment");
        assertEquals("ACCEPTED_PROSPECT_CHANGED", stale.gate());
    }
    @Test void competingOpportunitiesShareOneAdmissionAndNeverCreateWarehouseStock() {
        var first = opportunity(); var home = WORLD.bootstrap().settlements().getFirst().id();
        var owner = ExtractionOwnerState.fresh(new CanonicalOwnerId(WORLD.bootstrap().worldId(), CanonicalOwnerId.Kind.EXTRACTION, home));
        var second = new MiningSourceOpportunity(first.product(), first.target(), first.opening(), first.proposal(), Map.of(), 10_001);
        var labour = Map.of("worker", 1_000_000L);
        var process = OwnedMiningWork.opportunityCapacity(WORLD.bootstrap().ruleset(), owner, first, labour, c -> 0, t -> 0, forecastTools())
                .processes().getFirst();
        // A second distinct quotation still represents the same limited admission.
        var alternative = new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Process("other:" + second.processId(),
                process.product(), process.outputPerBatch(), process.inputs(), process.burnTicksPerBatch(), process.fuels(),
                process.availableFuelTicks(), process.firstOutputDelayTicks(), process.operationTicks(), process.maximumBatches(),
                process.labourTicksPerOperation(), process.labourCapacity(), process.recipesPerOperation(), process.releases(),
                process.finite(), process.labourLimits());
        var allocation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation(List.of(process, alternative),
                Map.of(process.product(), 0L), Map.of(), labour, Map.of(), Map.of(process.product(), 1L));
        var chosen = allocation.allocateNewOutput(process.product(), 1, 1_000_000, Set.of(process.id()));
        assertEquals(1, chosen.quantity());
        assertEquals(0, chosen.next().allocateNewOutput(process.product(), 1, 1_000_000, Set.of(alternative.id())).quantity());
        assertTrue(first.current(owner, WORLD.siteUses(), List.of(), 1));
        assertFalse(first.current(owner, WORLD.siteUses(), List.of(), 10_000));
        var order = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess(
                first.processId(), first.product(), 1, Map.of(), Map.of());
        assertTrue(first.selectedBy(List.of(order), owner, WORLD.siteUses(), List.of(), 1));
        assertFalse(first.selectedBy(List.of(), owner, WORLD.siteUses(), List.of(), 1), "withdrawn economic branch cannot open a mine");
        assertFalse(first.selectedBy(List.of(order), owner, WORLD.siteUses(), List.of(), 10_000), "route readiness cannot revive an expired investment");
        assertTrue(owner.sources().isEmpty());
    }
    @Test void completedNegativeOriginDoesNotDelayAnotherAlreadyReadyOrigin() {
        var selection = selection(); park(selection, (geometry, from, to) -> waiting());
        var calls = new AtomicInteger();
        var observed = step(selection, WORLD, (geometry, from, to) -> calls.incrementAndGet() == 1 ? denied() : found(from, to));
        assertTrue(observed.result().orElseThrow().isPresent(), "ready access after a completed rejection must finish without another host pass");
        assertEquals(2, calls.get());
        assertTrue(observed.requests().isEmpty(), "a completed negative is not an external dependency");
    }
    @Test void remoteGeometryChangeKeepsTheOriginCursorAndChecksSelectedAccessAgainstCurrentFacts() {
        var preview = selection(); park(preview, (geometry, from, to) -> waiting());
        var layout = step(preview, WORLD, (geometry, from, to) -> found(from, to)).result().orElseThrow().orElseThrow().site().layout();
        var selection = selection(); var deniedOrigin = new AtomicReference<SurfaceAnchor>(); var retainedOrigin = new AtomicReference<SurfaceAnchor>();
        park(selection, (geometry, from, to) -> {
            if (deniedOrigin.compareAndSet(null, from)) return denied();
            retainedOrigin.compareAndSet(null, from); return waiting();
        });
        assertNotEquals(deniedOrigin.get(), retainedOrigin.get());
        var remote = WORLD.bootstrap().settlements().getLast().anchor().offset(0, 16, 0);
        var changed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(remote, NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        var checked = new ArrayList<SurfaceAnchor>();
        var currentKnowledge = KnownPedestrianRouteKnowledge.forSettlement(changed, changed.bootstrap().settlements().getFirst().id(), List.of())
                .withTaskExclusions(layout.cutSupports());
        var observed = step(selection, changed, (geometry, from, to) -> {
            assertEquals(currentKnowledge.routeRequest(from, to, PedestrianRouteExtent.COMPLETE).version(), geometry.version());
            checked.add(from); return found(from, to);
        });
        assertTrue(observed.result().orElseThrow().isPresent());
        assertEquals(List.of(retainedOrigin.get()), checked, "use the current route without rewinding a rejected unrelated origin");
    }
    @Test void onePendingOriginCannotHideAnotherReadyOriginOrBecomeItsDependency() {
        var selection = selection(); var first = new AtomicReference<SurfaceAnchor>();
        park(selection, (geometry, from, to) -> { first.compareAndSet(null, from); return waiting(); });
        var observed = step(selection, WORLD, (geometry, from, to) -> from.equals(first.get()) ? waiting() : found(from, to));
        assertTrue(observed.result().orElseThrow().isPresent(), "one pending alternative cannot block a ready supported alternative");
        assertTrue(observed.requests().isEmpty(), "unused speculative waits cannot suspend an accepted selection");
    }
    @Test void anExhaustedKnownComponentDoesNotStartTheSameSearchFromEveryEquivalentOrigin() {
        var selection = selection(); var firstTarget = new AtomicReference<SurfaceAnchor>(); var firstQueries = new HashMap<List<Object>, Integer>();
        PedestrianRoutePlanner routes = new PedestrianRoutePlanner() {
            public Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) { return Optional.of("test:proven-mutual-component"); }
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
                firstTarget.compareAndSet(null, to);
                if (to.equals(firstTarget.get())) {
                    var progress = selection.progress();
                    firstQueries.merge(List.of(progress.get("candidateCursor"), progress.get("directionCursor"), progress.get("distance")), 1, Math::addExact);
                    return new PedestrianRouteResult(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, List.of(), 1, 1, "NO_CONNECTED_KNOWN_REGION_PATH");
                }
                return found(from, to);
            }
        };
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        while (result.isEmpty() && !Thread.currentThread().isInterrupted()) result = step(selection, WORLD, routes).result();
        var source = result.orElseThrow().orElseThrow();
        assertNotEquals(firstTarget.get(), source.site().layout().entrance());
        assertTrue(firstQueries.values().stream().allMatch(count -> count <= 4), "a source opening only probes its bounded window; equivalent new origins need no new search: " + firstQueries);
        assertTrue((int) selection.progress().get("equivalentOriginsSkipped") > 0);
    }
    @Test void pendingEquivalentOriginsShareOneSearchAndRemainFallbacksAfterACalculationLimit() {
        var selection = selection(); var calls = new AtomicInteger(); var representative = new AtomicReference<SurfaceAnchor>();
        var failCalculation = new java.util.concurrent.atomic.AtomicBoolean();
        PedestrianRoutePlanner routes = new PedestrianRoutePlanner() {
            public Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) { return Optional.of("test:exact-component"); }
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
                calls.incrementAndGet(); representative.compareAndSet(null, from);
                if (!failCalculation.get()) return waiting();
                return from.equals(representative.get())
                        ? new PedestrianRouteResult(PedestrianRouteResult.Status.SAFETY_LIMIT, List.of(), 1, 1, "test:calculation-limit") : found(from, to);
            }
        };
        park(selection, routes);
        assertEquals(1, calls.get(), "mutually connected origins must not run duplicate pending searches to the same opening");
        assertTrue((int) selection.progress().get("equivalentOriginsSkipped") > 0);
        failCalculation.set(true);
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        for (int n = 0; n < 10_000 && result.isEmpty(); n++) result = step(selection, WORLD, routes).result();
        assertTrue(result.orElseThrow().isPresent(), "a calculation limit must restore equivalent fallback origins");
        assertEquals(3, calls.get());
    }
    @Test void originsCoalesceWhenTheirPreviouslyUnknownComponentBecomesKnown() {
        var selection = selection(); var known = new java.util.concurrent.atomic.AtomicBoolean(); var calls = new AtomicInteger();
        PedestrianRoutePlanner routes = new PedestrianRoutePlanner() {
            public Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) {
                return known.get() ? Optional.of("test:exact-component") : Optional.empty();
            }
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) { calls.incrementAndGet(); return waiting(); }
        };
        park(selection, routes);
        assertEquals(4, calls.get(), "unknown components cannot justify dropping alternative origins");
        calls.set(0); known.set(true);
        var observed = step(selection, WORLD, routes);
        assertTrue(observed.result().isEmpty()); assertEquals(1, calls.get()); assertEquals(1, observed.requests().size());
    }
    @Test void aGeometryRefreshRestoresOriginsWhoseOldEquivalenceIsNoLongerKnown() {
        var selection = selection();
        PedestrianRoutePlanner known = new PedestrianRoutePlanner() {
            public Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) { return Optional.of("test:old-component"); }
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) { return waiting(); }
        };
        park(selection, known);
        var remote = WORLD.bootstrap().settlements().getLast().anchor().offset(0, 16, 0);
        var changed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(remote, NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        var origins = new HashSet<SurfaceAnchor>();
        var observed = step(selection, changed, (geometry, from, to) -> { origins.add(from); return waiting(); });
        assertTrue(observed.result().isEmpty());
        assertEquals(4, origins.size(), "old equivalence cannot suppress alternatives after geometry refresh");
        assertEquals(4, observed.requests().size());
    }
    @Test void aSearchSafetyLimitIsNotANegativeConnectivityProofForOtherOrigins() {
        var selection = selection(); var calls = new AtomicInteger();
        PedestrianRoutePlanner routes = new PedestrianRoutePlanner() {
            public Optional<Object> knownComponent(PedestrianRouteGeometry geometry, SurfaceAnchor at) { return Optional.of("test:same-component"); }
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
                return calls.incrementAndGet() == 1
                        ? new PedestrianRouteResult(PedestrianRouteResult.Status.SAFETY_LIMIT, List.of(), 1, 1, "test:search-limit") : found(from, to);
            }
        };
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        while (result.isEmpty() && !Thread.currentThread().isInterrupted()) result = step(selection, WORLD, routes).result();
        assertTrue(result.orElseThrow().isPresent()); assertEquals(2, calls.get());
    }
    @Test void mineOpeningCannotUseItsPlannedCutAsTheReturnStep() {
        var preview = selection();
        park(preview, (geometry, from, to) -> waiting());
        var first = step(preview, WORLD, (geometry, from, to) -> found(from, to)).result().orElseThrow().orElseThrow();
        var unsafe = first.site().layout();
        var ledge = new SurfaceAnchor(unsafe.cells().getFirst().source());
        var selection = selection();
        park(selection, (geometry, from, to) -> waiting());
        var checked = new AtomicInteger();
        PedestrianRoutePlanner routes = (geometry, from, to) -> {
            if (!to.equals(unsafe.entrance())) return found(from, to);
            assertTrue(geometry.supportExcluded(ledge), "search must explore alternatives without mine supports");
            checked.incrementAndGet();
            var path = new ArrayList<>(found(from, ledge).route());
            var finalLeg = found(ledge, to).route();
            path.addAll(finalLeg.subList(1, finalLeg.size()));
            return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, path, 1, 1, "test:approach-uses-cut-ledge");
        };
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        while (result.isEmpty() && !Thread.currentThread().isInterrupted()) result = step(selection, WORLD, routes).result();
        assertTrue(checked.get() > 0);
        assertNotEquals(unsafe.entrance(), result.orElseThrow().orElseThrow().site().layout().entrance());
    }

    @Test void aChangedSelectedEntranceCannotBorrowTheOldPositivePlan() {
        var selection = selection(); var entrance = new AtomicReference<SurfaceAnchor>();
        park(selection, (geometry, from, to) -> { entrance.set(to); return waiting(); });
        var changed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1,
                Map.of(entrance.get().support(), NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)))));
        var observed = step(selection, changed, (geometry, from, to) -> found(from, to));
        assertTrue(observed.result().isEmpty(), "an old route cannot authorize a source whose current entrance is unknown");
        assertTrue(observed.requests().isEmpty(), "invalid advice is local reconsideration, not an invented route wait");
        assertEquals("SELECTED_BLUEPRINT_CHANGED", selection.gate());
    }
    @Test void aDisjointSurveyedOpeningRemainsAvailableAfterAllIndexedEntrancesFail() {
        var home = WORLD.bootstrap().settlements().getFirst().id();
        var primary = NativeMineralProspects.read(WORLD, home).stream()
                .map(NativeMineralProspects.Prospect::source).collect(java.util.stream.Collectors.toSet());
        var blockedEntrances = indexedStoneEntrances();
        var selection = selection();
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        while (result.isEmpty() && !Thread.currentThread().isInterrupted())
            result = step(selection, WORLD, (geometry, from, to) -> blockedEntrances.contains(to) ? denied() : found(from, to)).result();
        var origin = (io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionOrigin.Surveyed)
                result.orElseThrow().orElseThrow().site().origin();
        assertFalse(primary.contains(origin.target().source()));
        assertFalse(blockedEntrances.contains(origin.target().entrance()));
    }
    @Test void rejectedBlueprintDoesNotRequireAHostTurnBeforeTheNextCpuSlice() {
        var observations = new HashMap<BlockPosition, NavigationObservation>();
        indexedStoneEntrances().forEach(entrance -> observations.put(entrance.support(), NavigationObservation.unavailable(NavigationObservation.Kind.NOT_OBSERVED)));
        var obstructed = WORLD.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(new NavigationGeometryState(1, observations)));
        var selection = selection();
        while (!Thread.currentThread().isInterrupted()) {
            var prepared = PedestrianRoutePlanning.prepareCursor((geometry, from, to) -> {
                throw new AssertionError("invalid blueprints must never make a route request");
            }, PedestrianCalculationMemory.empty(), () -> selection.advance(obstructed));
            assertTrue(prepared.observation().result().isEmpty());
            if (!selection.gate().equals("BLUEPRINT_REJECTED")) continue;
            assertTrue(PedestrianRoutePlanning.completedStep(prepared).isEmpty(),
                    "a CPU-only yield must retain the cursor in the worker scheduler");
            return;
        }
        fail("expected a rejected blueprint");
    }
    private static Set<SurfaceAnchor> indexedStoneEntrances() {
        var home = WORLD.bootstrap().settlements().getFirst().id();
        var blockedEntrances = new HashSet<SurfaceAnchor>();
        int maximumDistance = WORLD.bootstrap().ruleset().extraction().nativeSources().orElseThrow().maximumInitialDepth() + 2;
        for (var prospect : NativeMineralProspects.read(WORLD, home)) {
            if (!prospect.material().before().kind().equals("minecraft:stone")) continue;
            var source = prospect.source();
            for (var direction : FacilityFacing.values()) for (int distance = 1; distance <= maximumDistance; distance++) {
                int x = source.x() + direction.x() * distance, z = source.z() + direction.z() * distance;
                if (WORLD.bootstrap().terrain().surveyedTerrain().orElseThrow().data().groundAt(x, z)
                        .orElse(Integer.MIN_VALUE) == source.y() + distance - 2)
                    blockedEntrances.add(SurfaceAnchor.at(x, source.y() + distance - 2, z));
            }
        }
        return blockedEntrances;
    }
}
