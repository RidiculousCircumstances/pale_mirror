package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class SettlementLabourAllocationTest {
    @Test void workPreferenceResumesItsFamilyCursorWithoutRepeatingEarlierWorkOrPublishingAPartialAnswer() throws Exception {
        var initial = initial(); var home = initial.bootstrap().settlements().getFirst().id();
        var actor = SettlementWorkPolicy.permissions(initial, home).workers(ResidentWorkKind.PRODUCTION).stream().sorted().findFirst().orElseThrow();
        var state = initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(home, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.GUARD, Map.of(actor, 3), ResidentWorkKind.PRODUCTION, Map.of(actor, 1), ResidentWorkKind.LOGISTICS, Map.of(actor, 2)), Map.of())));
        var resident = state.humanPopulation().resident(actor);
        assertTrue(resident.capability(HumanCapability.INDUSTRY) > 0 && resident.capability(HumanCapability.LOGISTICS) > 0);
        var preparations = new java.util.concurrent.atomic.AtomicInteger(); var phases = new java.util.concurrent.atomic.AtomicInteger();
        var later = new java.util.concurrent.atomic.AtomicInteger();
        var selector = new ResidentWorkSelection(List.of(new ResidentWorkAvailabilityPort() {
            public ResidentWorkKind kind() { return ResidentWorkKind.PRODUCTION; }
            public HumanCapability capability() { return HumanCapability.INDUSTRY; }
            public boolean available(FrontierWorldState s, ResidentProfile person, long tick) { throw new AssertionError("entered legacy inquiry"); }
            public ReadCalculation prepareRead(FrontierWorldState s, ResidentProfile person, long tick) {
                preparations.incrementAndGet();
                return new ReadCalculation() {
                    int phase;
                    public boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
                        if (phase == 2) return true;
                        if (!budget.tryAcquire()) return false;
                        phases.incrementAndGet(); return ++phase == 2;
                    }
                    public java.util.Optional<Read> result() {
                        if (phase != 2) throw new IllegalStateException("family read is not complete");
                        return java.util.Optional.of(new Read(s.bootstrap(), person, kind(), tick, false, java.util.Optional.empty(), (current, now) -> true));
                    }
                };
            }
        }, new ResidentWorkAvailabilityPort() {
            public ResidentWorkKind kind() { return ResidentWorkKind.LOGISTICS; }
            public HumanCapability capability() { return HumanCapability.LOGISTICS; }
            public boolean available(FrontierWorldState s, ResidentProfile person, long tick) { throw new AssertionError("entered legacy inquiry"); }
            public java.util.Optional<Read> read(FrontierWorldState s, ResidentProfile person, long tick) {
                later.incrementAndGet();
                return java.util.Optional.of(new Read(s.bootstrap(), person, kind(), tick, false, java.util.Optional.empty(), (current, now) -> true));
            }
        }));
        var calculation = selector.preparePreference(state, resident, ResidentWorkKind.GUARD, 200);
        boolean done = false;
        try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> false)) {
            for (int turn = 0; turn < 8 && !done; turn++) {
                int before = phases.get() + later.get();
                done = calculation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bounded(1));
                assertTrue(phases.get() + later.get() - before <= 1, "a revoked grant cannot run the following family in the same portion");
                if (!done) assertThrows(IllegalStateException.class, calculation::result, "CPU yield is not an unsupported or negative answer");
            }
        }
        assertTrue(done, "retained family work must eventually finish even with one work step per portion");
        assertEquals(1, preparations.get()); assertEquals(2, phases.get()); assertEquals(1, later.get());
        assertTrue(calculation.result().orElseThrow().preferred()); assertTrue(calculation.result().orElseThrow().current(state, 200));
    }
    @Test void preparedPreferenceRejectsAnotherFamilyResidentRuntimeOrClockBeforeSelection() {
        var initial = initial(); var home = initial.bootstrap().settlements().getFirst().id();
        var actor = SettlementWorkPolicy.permissions(initial, home).workers(ResidentWorkKind.PRODUCTION).stream().sorted().findFirst().orElseThrow();
        var state = initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(home, new ResidentWorkPermissions(Map.of(
                ResidentWorkKind.PRODUCTION, Map.of(actor, 2), ResidentWorkKind.LOGISTICS, Map.of(actor, 1)), Map.of())));
        var resident = state.humanPopulation().resident(actor);
        var foreign = state.humanPopulation().residentsIn(home).stream().filter(value -> !value.id().equals(actor)).findFirst().orElseThrow();
        var otherRuntime = FrontierBootstrapper.create(new WorldId("frontier:foreign-work-proof"), 72);
        for (var declared : List.of(
                new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.GUARD, 200, false, java.util.Optional.empty(), (current, now) -> true),
                new ResidentWorkAvailabilityPort.Read(state.bootstrap(), foreign, ResidentWorkKind.LOGISTICS, 200, false, java.util.Optional.empty(), (current, now) -> true),
                new ResidentWorkAvailabilityPort.Read(otherRuntime, resident, ResidentWorkKind.LOGISTICS, 200, false, java.util.Optional.empty(), (current, now) -> true),
                new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.LOGISTICS, 201, false, java.util.Optional.empty(), (current, now) -> true))) {
            var selector = new ResidentWorkSelection(List.of(new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.LOGISTICS; }
                public HumanCapability capability() { return HumanCapability.LOGISTICS; }
                public boolean available(FrontierWorldState current, ResidentProfile person, long now) { throw new AssertionError("foreign proof entered legacy selection"); }
                public java.util.Optional<Read> read(FrontierWorldState current, ResidentProfile person, long now) { return java.util.Optional.of(declared); }
            }));
            assertThrows(IllegalArgumentException.class, () -> selector.readPreference(state, resident, ResidentWorkKind.PRODUCTION, 200));
        }
    }
    @Test void preparedPreferenceRejectsANewlyExecutableHigherPriorityRouteWithoutWorldMutation() throws Exception {
        var initial = initial(); var home = initial.bootstrap().settlements().getFirst().id();
        var actor = SettlementWorkPolicy.permissions(initial, home).workers(ResidentWorkKind.PRODUCTION).stream().sorted().findFirst().orElseThrow();
        var state = initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(home,new ResidentWorkPermissions(
                Map.of(ResidentWorkKind.PRODUCTION,Map.of(actor,2),ResidentWorkKind.LOGISTICS,Map.of(actor,1)),Map.of())));
        var origin = SurfaceAnchor.at(1,63,1); var target = SurfaceAnchor.at(3,63,1);
        var geometry = new PedestrianRouteGeometry() {
            public WorldBounds bounds() { return new WorldBounds(0,0,16,16); }
            public SurfaceAnchor supportAt(int x,int z) { return SurfaceAnchor.at(x,63,z); }
            public boolean blocked(SurfaceAnchor surface) { return false; }
        };
        var selector = new ResidentWorkSelection(List.of(new ResidentWorkAvailabilityPort() {
            public ResidentWorkKind kind() { return ResidentWorkKind.LOGISTICS; }
            public HumanCapability capability() { return HumanCapability.LOGISTICS; }
            public boolean available(FrontierWorldState s,ResidentProfile resident,long tick) {
                return PedestrianRoutePlanning.query(geometry,origin,target).status()==PedestrianRouteResult.Status.FOUND;
            }
        }));
        try (var planner=new CooperativePedestrianPlanner(); var binding=PedestrianRoutePlanning.bind(planner)) {
            var prepared=PedestrianRoutePlanning.prepare(planner.readView(),()->selector.eligible(state,home,ResidentWorkKind.PRODUCTION,HumanCapability.INDUSTRY,200));
            assertEquals(List.of(actor),prepared.observation().result().stream().map(ResidentProfile::id).toList());
            assertEquals(0,(planner.pendingCount() + planner.deferredCount()));
            planner.query(geometry,origin,target);
            while ((planner.pendingCount() + planner.deferredCount())>0) planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK*2);
            assertFalse(prepared.inspectionsCurrent());
            assertTrue(selector.eligible(state,home,ResidentWorkKind.PRODUCTION,HumanCapability.INDUSTRY,200).isEmpty());
            assertTrue(HumanAssignmentProjection.compile(state).idle(actor));
        }
    }
    @Test void missionCannotTakeEveryAuthorizedLocalWorkerRegardlessOfProfession() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var policy = SettlementWorkPolicy.permissions(state, home);
        var bakers = policy.workers(ResidentWorkKind.PRODUCTION).stream().sorted().toList();
        assertTrue(SettlementLabourAllocation.canCommitToMission(state, home, ResidentWorkKind.LOGISTICS, List.of(bakers.getFirst())));
        assertFalse(SettlementLabourAllocation.canCommitToMission(state, home, ResidentWorkKind.LOGISTICS, bakers));
        assertThrows(IllegalArgumentException.class, () -> SettlementLabourAllocation.requireMissionCommitment(
                state, home, ResidentWorkKind.LOGISTICS, bakers));
        assertFalse(SettlementLabourAllocation.canCommitToMission(state, home, ResidentWorkKind.LOGISTICS, List.of(bakers.getFirst(), bakers.getFirst())));
        assertFalse(SettlementLabourAllocation.canCommitToMission(state, home, ResidentWorkKind.PRODUCTION,
                policy.workers(ResidentWorkKind.AGRICULTURE).stream().sorted().limit(1).toList()));
    }
    @Test void explicitPriorityPrecedesSkillAndSurvivesSnapshot() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var candidates = SettlementWorkforce.candidates(state, home, ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS);
        var preferred = candidates.getLast().id(); var skilled = candidates.getFirst().id();
        var old = SettlementWorkPolicy.permissions(state, home);
        var priorities = new java.util.EnumMap<ResidentWorkKind, Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, Integer>>(ResidentWorkKind.class);
        priorities.putAll(old.priorities()); priorities.put(ResidentWorkKind.LOGISTICS, Map.of(preferred, 1, skilled, 2));
        var changed = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home,
                new ResidentWorkPermissions(priorities, old.minimumLocalStaff())));
        assertEquals(preferred, SettlementWorkforce.candidates(changed, home, ResidentWorkKind.LOGISTICS,
                HumanCapability.LOGISTICS).getFirst().id());
        var decoded = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(changed));
        assertEquals(changed, decoded);
        assertEquals(1, SettlementWorkPolicy.permissions(decoded, home).priority(ResidentWorkKind.LOGISTICS, preferred));
        assertEquals(1, SettlementWorkPolicy.permissions(decoded, home).localReserve(ResidentWorkKind.PRODUCTION));
    }
    @Test void malformedPolicyCannotCreateAnUnboundedOrUnfulfillableReserve() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        assertThrows(IllegalArgumentException.class, () -> new ResidentWorkPermissions(
                Map.of(ResidentWorkKind.LOGISTICS, Map.of(actor, 0)), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new ResidentWorkPermissions(
                Map.of(ResidentWorkKind.LOGISTICS, Map.of(actor, 1)), Map.of(ResidentWorkKind.LOGISTICS, 2)));
    }
    @Test void unavailableHigherPriorityWorkDoesNotPreventAnExecutableAlternative() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var actor = SettlementWorkPolicy.permissions(state, home).workers(ResidentWorkKind.PRODUCTION)
                .stream().sorted().findFirst().orElseThrow();
        var policy = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Map.of(actor, 2),
                ResidentWorkKind.LOGISTICS, Map.of(actor, 1)), Map.of());
        var changed = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, policy));
        var ready = new java.util.concurrent.atomic.AtomicBoolean(false);
        var selector = new ResidentWorkSelection(List.of(new ResidentWorkAvailabilityPort() {
            public ResidentWorkKind kind() { return ResidentWorkKind.LOGISTICS; }
            public HumanCapability capability() { return HumanCapability.LOGISTICS; }
            public boolean available(FrontierWorldState current, ResidentProfile resident, long tick) { return ready.get(); }
        }));
        assertEquals(List.of(actor), selector.eligible(changed, home, ResidentWorkKind.PRODUCTION,
                HumanCapability.INDUSTRY, 200).stream().map(ResidentProfile::id).toList());
        ready.set(true);
        assertTrue(selector.eligible(changed, home, ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 200).isEmpty());
        assertTrue(HumanAssignmentProjection.compile(changed).idle(actor), "a preference probe never acquires an assignment");
    }
    @Test void pendingDiscoveryWaitsForItsCandidateButKnownUnavailablePathsCanTryOtherWorkers() throws Exception {
        var initial = initial(); var home = initial.bootstrap().settlements().getFirst().id();
        var workers = SettlementWorkPolicy.permissions(initial, home).workers(ResidentWorkKind.PRODUCTION).stream()
                .filter(id -> initial.humanPopulation().resident(id).capability(HumanCapability.LOGISTICS) > 0).toList();
        var production = workers.stream().collect(java.util.stream.Collectors.toMap(id -> id, id -> 2));
        var logistics = workers.stream().collect(java.util.stream.Collectors.toMap(id -> id, id -> 1));
        var state = initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(home,
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, production, ResidentWorkKind.LOGISTICS, logistics), Map.of())));
        var preferences = new java.util.concurrent.atomic.AtomicInteger();
        var selector = new ResidentWorkSelection(List.of(new ResidentWorkAvailabilityPort() {
            public ResidentWorkKind kind() { return ResidentWorkKind.LOGISTICS; }
            public HumanCapability capability() { return HumanCapability.LOGISTICS; }
            public boolean available(FrontierWorldState current, ResidentProfile resident, long tick) {
                preferences.incrementAndGet(); return false;
            }
        }));
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var origin = SurfaceAnchor.at(1, 63, 1); var target = SurfaceAnchor.at(2, 63, 1);
        var geometry = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry() {
            public Object version() { return this; }
            public WorldBounds bounds() { return new WorldBounds(0, 0, 16, 16); }
            public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            public boolean blocked(SurfaceAnchor position) { return false; }
        };
        var request = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteRequest.of(geometry, origin, target);
        var provider = new ResidentWorkProvider<String>() {
            public ResidentWorkKind kind() { return ResidentWorkKind.PRODUCTION; }
            public HumanCapability capability() { return HumanCapability.INDUSTRY; }
            public java.util.Optional<ResidentWorkOffer<String>> discover(FrontierWorldState current, ResidentProfile resident, long tick) {
                calls.incrementAndGet();
                var result = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.query(geometry, origin, target);
                if (result.awaitable()) io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.await(request);
                return java.util.Optional.empty();
            }
        };
        int candidates = selector.eligible(state, home, provider.kind(), provider.capability(), 200).size();
        assertTrue(candidates >= 2);
        for (var status : List.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH)) {
            calls.set(0); preferences.set(0);
            try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((g, a, b) ->
                    new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult(status, List.of(), 0, 0, "discovery-boundary"))) {
                assertTrue(selector.offers(state, home, 200, provider).isEmpty());
                assertEquals(status == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.PLANNING ? 1 : candidates,
                        calls.get(), "pending is not a refusal; a proved unavailable candidate does not reserve later workers");
                assertEquals(calls.get(), preferences.get(), "a suspended selection must not probe jobs for later workers");
            }
        }
    }
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:labour-policy"), 71));
    }
}
