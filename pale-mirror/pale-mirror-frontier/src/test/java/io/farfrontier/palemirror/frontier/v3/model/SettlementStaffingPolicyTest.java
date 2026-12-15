package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementStaffingPolicyTest {
    @Test void expandedWorkloadCannotTakeTheCoreWorkersOfSuppliedStationsAndDelivery() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var people = state.bootstrap().settlements().getFirst().residents().stream().limit(12)
                .map(declaration -> HumanPopulation.initialProfile(state.bootstrap(), declaration, 0)).toList();
        assertTrue(people.size() >= 4);
        var workers = people.stream().map(person -> new SettlementStaffingPolicy.Worker(person, true, true, true, false)).toList();
        var demands = List.of(
                new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, people.size(), 1, 1, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 2, 2, 1, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, 1, 1, 4, Set.of()));
        var result = SettlementStaffingPolicy.allocate(home, ResidentWorkPermissions.none(), workers, demands);
        assertEquals(2, result.workers(ResidentWorkKind.PRODUCTION).size(), "ready stations need their workers before another family expands");
        assertEquals(1, result.workers(ResidentWorkKind.LOGISTICS).size(), "a large field backlog must leave its delivery worker");
        assertTrue(Collections.disjoint(result.workers(ResidentWorkKind.AGRICULTURE), result.workers(ResidentWorkKind.PRODUCTION)));
        assertTrue(Collections.disjoint(result.workers(ResidentWorkKind.AGRICULTURE), result.workers(ResidentWorkKind.LOGISTICS)));
        assertEquals(people.size() - 3, result.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(result, SettlementStaffingPolicy.allocate(home, result, workers, demands), "stable demand must not reshuffle appointments");
        var onlyFields = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE,
                HumanCapability.AGRICULTURE, people.size(), 1, 1, Set.of()));
        var fullFieldRoster = SettlementStaffingPolicy.allocate(home, ResidentWorkPermissions.none(), workers, onlyFields);
        var busy = people.stream().map(person -> new SettlementStaffingPolicy.Worker(person, true, true, false, false)).toList();
        var all = people.stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet());
        var later = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE,
                HumanCapability.AGRICULTURE, people.size(), 1, 1, all, all), demands.get(1), demands.get(2));
        var yielding = SettlementStaffingPolicy.allocate(home, fullFieldRoster, busy, later);
        assertEquals(people.size() - 3, yielding.workers(ResidentWorkKind.AGRICULTURE).size(),
                "when downstream appears later, surplus offers must be withdrawn while the jobs still own those workers");
        assertTrue(yielding.workers(ResidentWorkKind.PRODUCTION).isEmpty(), "a withdrawn offer is not proof of released ownership");
        var activeFarmers = new HashSet<>(all);
        for (int releasedCount = 1; releasedCount <= 3; releasedCount++) {
            var current = yielding;
            var freed = activeFarmers.stream().filter(id -> !current.permits(ResidentWorkKind.AGRICULTURE, id)).sorted().findFirst().orElseThrow();
            activeFarmers.remove(freed);
            var available = people.stream().map(person -> new SettlementStaffingPolicy.Worker(person, true, true,
                    !activeFarmers.contains(person.id()), false)).toList();
            var afterRelease = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE,
                    HumanCapability.AGRICULTURE, people.size(), 1, 1, activeFarmers, activeFarmers), demands.get(1), demands.get(2));
            yielding = SettlementStaffingPolicy.allocate(home, yielding, available, afterRelease);
            assertEquals(people.size() - 3, yielding.workers(ResidentWorkKind.AGRICULTURE).size(),
                    "partial release must not reapprove another returning worker before the last core receives its slot");
        }
        assertEquals(2, yielding.workers(ResidentWorkKind.PRODUCTION).size());
        assertEquals(1, yielding.workers(ResidentWorkKind.LOGISTICS).size());
    }
    @Test void aVacancyReleasesOnlyAWorkerWhoCanReachThatJob() {
        var state = initial();
        var town = state.bootstrap().settlements().getFirst();
        var workers = town.residents().stream().map(declaration -> HumanPopulation.initialProfile(state.bootstrap(), declaration, 0))
                .filter(person -> person.capability(HumanCapability.AGRICULTURE) > 0 && person.capability(HumanCapability.INDUSTRY) > 0)
                .limit(4).map(person -> new SettlementStaffingPolicy.Worker(person, true, true, false, false)).toList();
        assertEquals(4, workers.size());
        var ids = workers.stream().map(worker -> worker.resident().id()).collect(java.util.stream.Collectors.toSet());
        var fields = new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, 4, 0, 1, ids, ids);
        var current = SettlementStaffingPolicy.allocate(town.id(), ResidentWorkPermissions.none(), workers, List.of(fields));
        var eligible = workers.getFirst().resident().id();
        var oven = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY,
                2, 2, 2, Set.of(), Set.of(), Optional.of(Map.of(eligible, 100L)));
        var result = SettlementStaffingPolicy.allocate(town.id(), current, workers, List.of(fields, oven));
        var remaining = new HashSet<>(ids);
        remaining.remove(eligible);
        assertEquals(remaining, result.workers(ResidentWorkKind.AGRICULTURE));
        assertTrue(result.workers(ResidentWorkKind.PRODUCTION).isEmpty());
        assertEquals(result, SettlementStaffingPolicy.allocate(town.id(), result, workers, List.of(fields, oven)));
    }

    @Test void workerPreparedPolicyStillChecksChangedLivingWorkersOnCommit() throws Exception {
        var initial = initial(); var home = initial.bootstrap().settlements().getFirst().id();
        var state = initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(home, ResidentWorkPermissions.none()));
        var prepared = new java.util.concurrent.FutureTask<SettlementWorkPolicyChanged>(() ->
                SettlementStaffingComposition.change(state, home, 200).orElseThrow());
        new Thread(prepared).start();
        var event = prepared.get();
        var accepted = SettlementStaffingComposition.reduce(state, home, event);
        assertEquals(event.next(), SettlementWorkPolicy.permissions(accepted, home));
        var locations = new LinkedHashMap<>(state.actorLocations());
        for (var actor : event.next().workers(ResidentWorkKind.AGRICULTURE))
            locations.put(actor, locations.get(actor).deadAt(locations.get(actor).body()));
        var changed = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(locations));
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingComposition.reduce(changed, home, event));
    }

    @Test void reusedInitialAuthorityImageDoesNotShareCurrentDecisionsOrWeakenValidation() {
        var state = initial();
        var bootstrap = state.bootstrap();
        var declared = DecisionAuthorityState.initial(bootstrap);
        assertSame(declared, DecisionAuthorityState.initial(bootstrap));
        var other = FrontierBootstrapper.create(new WorldId("frontier:other-staffing-policy"), 72);
        assertNotSame(declared, DecisionAuthorityState.initial(other));
        assertEquals(declared, DecisionAuthorityState.initial(bootstrap));
        var home = bootstrap.settlements().getFirst().id();
        var permissions = declared.require(home).workPermissions();
        state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, ResidentWorkPermissions.none()));
        assertEquals(permissions, DecisionAuthorityState.initial(bootstrap).require(home).workPermissions());
        var authority = declared.require(home);
        var forged = declared.replace(new DecisionAuthority(home, authority.kind(),
                new DecisionPolicyDescriptor("frontier:unregistered", 1), authority.reconsiderationEpoch(),
                authority.commitmentIds(), authority.provenanceIds(), authority.workPermissions()));
        var plans = state.strategicPlans();
        var invalid = new StrategicPlanState(plans.objectives(), plans.tasks(), plans.routePatrols(),
                plans.infectionKnowledge(), plans.hiveTerritoryKnowledge(), plans.hiveSettlementKnowledge(),
                plans.hiveDoctrine(), plans.settlementAssaults(), forged, plans.frontEffects(), plans.scoutPatrols());
        assertThrows(IllegalArgumentException.class, () -> state.withStrategicPlans(invalid));
    }

    @Test void isolatedFieldConflictRetainsItsWorkerAndDoesNotQuarantineStaffingReview() {
        var fixture = ResourceSiteHarvestProcessTest.coldHarvestAfterSteps(125L, 0);
        var state = fixture.state();
        var job = fixture.job();
        var home = state.resourceSite(fixture.site()).settlementId();
        var position = state.resourceSite(fixture.site()).cropSlots().getFirst();
        state = ResourceSiteProcess.reduceConflict(state, fixture.site(), new ResourceSiteConflictObserved(
                fixture.site(), position, ResourceSiteDiagnosticProducer.SCENE_CARRIER_FENCE), 0L);
        assertEquals(ResourceSitePhase.CONFLICT, state.resourceSites().site(fixture.site()).phase());
        assertEquals(job, state.resourceSites().site(fixture.site()).harvestJob(job.id()).orElseThrow());
        var assignment = HumanAssignmentProjection.compile(state).assignment(job.workerId());
        assertEquals(HumanAssignmentKind.FIELD_HARVEST, assignment.kind());
        assertEquals(Optional.of(job.id()), assignment.ownerId());
        var proposal = SettlementStaffingComposition.POLICY.propose(state, home, 200L);
        assertTrue(proposal.permits(ResidentWorkKind.AGRICULTURE, job.workerId()));
        var retained = state;
        assertThrows(IllegalArgumentException.class, () -> SettlementWorkforce.requireAvailable(retained, home,
                List.of(job.workerId())));
        var codec = new FrontierWorldStateCodec(state.bootstrap());
        var recovered = codec.decode(codec.encode(state));
        assertEquals(assignment, HumanAssignmentProjection.compile(recovered).assignment(job.workerId()));
        assertEquals(proposal, SettlementStaffingComposition.POLICY.propose(recovered, home, 200L));
    }

    @Test void demandBuildsDisjointEssentialRostersAndRetainsOptionalOffers() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var policy = fixedPolicy(3, 2).propose(state, home, 200L);
        assertEquals(3, policy.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(2, policy.workers(ResidentWorkKind.PRODUCTION).size());
        assertTrue(Collections.disjoint(policy.workers(ResidentWorkKind.AGRICULTURE), policy.workers(ResidentWorkKind.PRODUCTION)));
        assertTrue(policy.workers(ResidentWorkKind.LOGISTICS).containsAll(policy.workers(ResidentWorkKind.AGRICULTURE)));
        assertTrue(policy.workers(ResidentWorkKind.LOGISTICS).containsAll(policy.workers(ResidentWorkKind.PRODUCTION)));
        var changed = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, policy));
        assertEquals(policy, fixedPolicy(3, 2).propose(changed, home, 200L), "reassessment does not reshuffle a sufficient roster");
    }
    @Test void replacingMissingPermissionsUsesCapabilitiesNotPermanentRoleAssignments() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        state = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, ResidentWorkPermissions.none()));
        var policy = fixedPolicy(3, 2).propose(state, home, 200L);
        assertEquals(3, policy.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(2, policy.workers(ResidentWorkKind.PRODUCTION).size());
        for (var actor : policy.workers(ResidentWorkKind.AGRICULTURE))
            assertTrue(state.humanPopulation().resident(actor).capability(HumanCapability.AGRICULTURE) > 0);
        for (var actor : policy.workers(ResidentWorkKind.PRODUCTION))
            assertTrue(state.humanPopulation().resident(actor).capability(HumanCapability.INDUSTRY) > 0);
    }
    @Test void demandReductionReleasesPermissionsWithoutCreatingAnAssignment() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var old = fixedPolicy(3, 2).propose(state, home, 200L);
        var projected = state.withStrategicPlans(state.strategicPlans().withWorkPermissions(home, old));
        var next = fixedPolicy(1, 1).propose(projected, home, 200L);
        assertEquals(1, next.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(1, next.workers(ResidentWorkKind.PRODUCTION).size());
        assertEquals(1, next.localReserve(ResidentWorkKind.AGRICULTURE));
        assertTrue(HumanAssignmentProjection.compile(projected).assignments().values().stream().noneMatch(HumanAssignment::active));
    }
    @Test void actualRegisteredPolicyEventRoundTripsAndRejectsStaleOrForgedDecisions() {
        var initial = initial(); var home = initial.bootstrap().settlements().getFirst().id();
        var state = initial.withStrategicPlans(initial.strategicPlans().withWorkPermissions(home, ResidentWorkPermissions.none()));
        var event = SettlementStaffingComposition.change(state, home, 200).orElseThrow();
        var codecs = FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(event, codecs.decode(event.type(), codecs.encode(event)));
        var changed = SettlementStaffingComposition.reduce(state, home, event);
        assertEquals(state.strategicPlans().requireDecisionAuthority(home).reconsiderationEpoch(),
                changed.strategicPlans().requireDecisionAuthority(home).reconsiderationEpoch());
        assertEquals(changed, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(changed)));
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingComposition.reduce(changed, home, event));
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingComposition.reduce(state, initial.bootstrap().settlements().getLast().id(), event));
        var forged = new SettlementWorkPolicyChanged(home, event.authorityEpoch() + 1, 200, event.expected(), event.next());
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingComposition.reduce(state, home, forged));
        var forgedRoster = new SettlementWorkPolicyChanged(home, event.authorityEpoch(), 200,
                event.expected(), new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS,
                        Map.of(initial.bootstrap().settlements().getFirst().residents().getFirst().id(), 1)), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> SettlementStaffingComposition.reduce(state, home, forgedRoster));
    }
    @Test void missingDuplicateOrMismatchedFamilyDeclarationsFailClosed() {
        assertThrows(IllegalArgumentException.class, () -> new SettlementStaffingPolicy(List.of()));
        var port = port(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, 3, 1);
        assertThrows(IllegalArgumentException.class, () -> new SettlementStaffingPolicy(List.of(port, port, port)));
        var forged = new SettlementStaffingPort() {
            public ResidentWorkKind kind() { return ResidentWorkKind.AGRICULTURE; }
            public HumanCapability capability() { return HumanCapability.AGRICULTURE; }
            public Demand assess(FrontierWorldState state, SubjectId home, SettlementLabourRules.Entry rules, long atTick) {
                return new Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.LOGISTICS, 3, 1, 1, Set.of());
            }
        };
        var policy = new SettlementStaffingPolicy(List.of(forged,
                port(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 2, 1),
                port(ResidentWorkKind.EXTRACTION, HumanCapability.EXTRACTION, 0, 0),
                port(ResidentWorkKind.FORESTRY, HumanCapability.EXTRACTION, 0, 0),
                port(ResidentWorkKind.GUARD, HumanCapability.SECURITY, 0, 0),
                port(ResidentWorkKind.MEDICAL, HumanCapability.MEDICINE, 0, 0),
                port(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, 64, 0)));
        var state = initial();
        assertThrows(IllegalArgumentException.class, () -> policy.propose(state, state.bootstrap().settlements().getFirst().id(), 200L));
    }
    @Test void deadLocalWorkersAreReplacedByLivingCapableResidents() {
        var state = initial(); var home = state.bootstrap().settlements().getFirst().id();
        var farmers = SettlementWorkPolicy.permissions(state, home).workers(ResidentWorkKind.AGRICULTURE);
        var locations = new LinkedHashMap<>(state.actorLocations());
        for (var id : farmers) locations.put(id, locations.get(id).deadAt(locations.get(id).body()));
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(locations));
        var next = fixedPolicy(3, 2).propose(state, home, 200L);
        assertEquals(3, next.workers(ResidentWorkKind.AGRICULTURE).size());
        assertTrue(Collections.disjoint(farmers, next.workers(ResidentWorkKind.AGRICULTURE)));
        assertEquals(1, next.localReserve(ResidentWorkKind.AGRICULTURE));
    }
    private static SettlementStaffingPolicy fixedPolicy(int farmers, int bakers) {
        return new SettlementStaffingPolicy(List.of(
                port(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, farmers, 1),
                port(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, bakers, 1),
                port(ResidentWorkKind.EXTRACTION, HumanCapability.EXTRACTION, 0, 0),
                port(ResidentWorkKind.FORESTRY, HumanCapability.EXTRACTION, 0, 0),
                port(ResidentWorkKind.GUARD, HumanCapability.SECURITY, 0, 0),
                port(ResidentWorkKind.MEDICAL, HumanCapability.MEDICINE, 0, 0),
                port(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, 64, 0)));
    }
    private static SettlementStaffingPort port(ResidentWorkKind kind, HumanCapability capability, int target, int reserve) {
        return new SettlementStaffingPort() {
            public ResidentWorkKind kind() { return kind; }
            public HumanCapability capability() { return capability; }
            public Demand assess(FrontierWorldState state, SubjectId home, SettlementLabourRules.Entry rules, long atTick) {
                return new Demand(kind, capability, target, reserve, rules.priority(), Set.of());
            }
        };
    }
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:staffing-policy"), 71));
    }
}
