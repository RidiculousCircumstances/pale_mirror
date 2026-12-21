package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SettlementStaffingPolicyTest {
    @Test void exactSkillsAndRetrainedCapabilitiesWinBeforeIdentityWithoutReplacingThePerson() {
        var declarations = authorities().stream().filter(person -> person.profile().orElseThrow().role() != ResidentRole.GUARD).limit(2).toList();
        assertEquals(2, declarations.size(), "selection must compare two real declared non-guard residents");
        var profiles = new ArrayList<ResidentProfile>();
        for (int index = 0; index < declarations.size(); index++) {
            var person = declarations.get(index).profile().orElseThrow();
            var skills = new EnumMap<ResidentSkill, Integer>(ResidentSkill.class); skills.putAll(person.skills());
            skills.put(ResidentSkill.SECURITY, index == 0 ? 50 : 90);
            var profile = new ResidentProfile(person.id(), person.householdId(), person.settlementId(), person.role(), person.name(), person.birthTick(),
                    skills, person.combatStyle(), person.combatProfile()).withCharacteristics(person.characteristics());
            assertEquals(profile.skill(ResidentSkill.CRAFTING), profile.capability(HumanCapability.INDUSTRY));
            profiles.add(profile);
        }
        var lower = profiles.getFirst(); var higher = profiles.getLast();
        assertTrue(lower.id().compareTo(higher.id()) < 0, "the lower-ranked identity must not win over a higher capability");
        var demand = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.GUARD, HumanCapability.SECURITY, 1, 1, 1, Set.of()));
        var workers = profiles.stream().map(person -> new SettlementStaffingPolicy.Worker(person, true, true, true, false)).toList();
        var chosen = SettlementStaffingPolicy.allocate(lower.settlementId(), ResidentWorkPermissions.none(), workers, demand);
        assertEquals(Set.of(higher.id()), chosen.workers(ResidentWorkKind.GUARD));
        var capabilities = new EnumMap<HumanCapability, Integer>(HumanCapability.class); capabilities.putAll(lower.capabilities());
        capabilities.put(HumanCapability.SECURITY, 100);
        var retrained = new ResidentProfile(lower.id(), lower.householdId(), lower.settlementId(), lower.role(), lower.name(), lower.birthTick(),
                lower.skills(), capabilities, lower.characteristics(), lower.combatStyle(), lower.combatProfile());
        var declaration = declarations.getFirst();
        var owner = ResidentAuthorityState.vacant(declaration.owner(), declaration.permittedActivities()).withInitialProfile(retrained);
        var recovered = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(owner));
        assertEquals(retrained, recovered.profile().orElseThrow());
        assertEquals(lower.name(), recovered.profile().orElseThrow().name());
        assertEquals(lower.skills(), recovered.profile().orElseThrow().skills());
        var retrainedWorkers = List.of(new SettlementStaffingPolicy.Worker(recovered.profile().orElseThrow(), true, true, true, false), workers.getLast());
        assertEquals(Set.of(lower.id()), SettlementStaffingPolicy.allocate(lower.settlementId(), ResidentWorkPermissions.none(), retrainedWorkers, demand)
                .workers(ResidentWorkKind.GUARD));
    }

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


    @Test void demandBuildsDisjointEssentialRostersAndRetainsOptionalOffers() {
        var old = ResidentWorkPermissions.none();
        var workers = workers(Set.of());
        var policy = allocate(old, workers, 3, 2);
        assertEquals(3, policy.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(2, policy.workers(ResidentWorkKind.PRODUCTION).size());
        assertTrue(Collections.disjoint(policy.workers(ResidentWorkKind.AGRICULTURE), policy.workers(ResidentWorkKind.PRODUCTION)));
        assertTrue(policy.workers(ResidentWorkKind.LOGISTICS).containsAll(policy.workers(ResidentWorkKind.AGRICULTURE)));
        assertTrue(policy.workers(ResidentWorkKind.LOGISTICS).containsAll(policy.workers(ResidentWorkKind.PRODUCTION)));
        assertEquals(policy, allocate(policy, workers, 3, 2));
    }

    @Test void replacingMissingPermissionsUsesCapabilitiesNotPermanentRoleAssignments() {
        var workers = workers(Set.of());
        var policy = allocate(ResidentWorkPermissions.none(), workers, 3, 2);
        assertEquals(3, policy.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(2, policy.workers(ResidentWorkKind.PRODUCTION).size());
        for (var worker : workers) {
            if (policy.permits(ResidentWorkKind.AGRICULTURE, worker.resident().id()))
                assertTrue(worker.resident().capability(HumanCapability.AGRICULTURE) > 0);
            if (policy.permits(ResidentWorkKind.PRODUCTION, worker.resident().id()))
                assertTrue(worker.resident().capability(HumanCapability.INDUSTRY) > 0);
        }
    }

    @Test void demandReductionReleasesPermissionsWithoutCreatingAnAssignment() {
        var workers = workers(Set.of());
        var old = allocate(ResidentWorkPermissions.none(), workers, 3, 2);
        var next = allocate(old, workers, 1, 1);
        assertEquals(1, next.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(1, next.workers(ResidentWorkKind.PRODUCTION).size());
        assertEquals(1, next.localReserve(ResidentWorkKind.AGRICULTURE));
    }

    @Test void currentEconomicStaffingEventRoundTripsAndRejectsStalePredecessors() {
        var bootstrap = initial().bootstrap();
        var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY,
                bootstrap.settlements().getFirst().id());
        var state = SettlementEconomyState.fresh(owner, ResidentWorkPermissions.none());
        var policy = allocate(state.permissions(), workers(Set.of()), 3, 2);
        var event = new SettlementEconomyEvent.Staffed(state.permissions(), 0, 0, policy, 0);
        assertEquals(event, SettlementEconomyCodec.event(SettlementEconomyCodec.event(event)));
        var changed = event.apply(state);
        assertEquals(policy, changed.permissions());
        var recovered = SettlementEconomyCodec.snapshot(SettlementEconomyCodec.snapshot(changed));
        assertEquals(changed, recovered);
        var household = authorities().stream().map(person -> person.owner().subject()).collect(java.util.stream.Collectors.toSet());
        assertDoesNotThrow(() -> changed.requireResidents(household));
        assertDoesNotThrow(() -> recovered.requireResidents(household));
        var foreignPolicy = new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS, Set.of(new SubjectId("resident:foreign"))));
        var foreign = new SettlementEconomyEvent.Staffed(state.permissions(), 0, 0, foreignPolicy, 0).apply(state);
        assertThrows(IllegalArgumentException.class, () -> foreign.requireResidents(household));
        assertThrows(IllegalArgumentException.class, () -> SettlementEconomyCodec.snapshot(
                SettlementEconomyCodec.snapshot(foreign)).requireResidents(household));
        assertEquals(ResidentWorkPermissions.none(), state.permissions());
        var otherHome = bootstrap.settlements().getLast().residents().stream().map(Resident::id)
                .collect(java.util.stream.Collectors.toSet());
        assertThrows(IllegalArgumentException.class, () -> recovered.requireResidents(otherHome));
        assertThrows(IllegalArgumentException.class, () -> event.apply(recovered));
        var wrongOffer = new SettlementEconomyEvent.Staffed(state.permissions(), 0, 1, policy, 0);
        var wrongGuard = new SettlementEconomyEvent.Staffed(state.permissions(), 1, 0, policy, 0);
        assertThrows(IllegalArgumentException.class, () -> wrongOffer.apply(state));
        assertThrows(IllegalArgumentException.class, () -> wrongGuard.apply(state));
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
        var old = allocate(ResidentWorkPermissions.none(), workers(Set.of()), 3, 2);
        var farmers = old.workers(ResidentWorkKind.AGRICULTURE);
        var next = allocate(old, workers(farmers), 3, 2);
        assertEquals(3, next.workers(ResidentWorkKind.AGRICULTURE).size());
        assertTrue(Collections.disjoint(farmers, next.workers(ResidentWorkKind.AGRICULTURE)));
        assertEquals(1, next.localReserve(ResidentWorkKind.AGRICULTURE));
    }

    private static List<ResidentAuthorityState> authorities() {
        var bootstrap = initial().bootstrap();
        var home = bootstrap.settlements().getFirst();
        var people = new ArrayList<ResidentAuthorityState>();
        for (int ordinal = 0; ordinal < home.residents().size(); ordinal++) {
            var profile = HumanPopulation.initialProfile(bootstrap, home.residents().get(ordinal), ordinal);
            var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, profile.id());
            people.add(ResidentAuthorityState.vacant(owner, Map.of(
                    new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id()),
                    Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION))).withInitialProfile(profile));
        }
        return List.copyOf(people);
    }
    private static List<SettlementStaffingPolicy.Worker> workers(Set<SubjectId> dead) {
        return authorities().stream().map(person -> {
            var actor = person.owner().subject();
            var state = dead.contains(actor) ? person.died(new ResidentDeathNotice(person.owner(),
                    new CanonicalOwnerId(person.owner().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                    1, new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(actor, 1))) : person;
            return new SettlementStaffingPolicy.Worker(state.profile().orElseThrow(), state.alive(), true, state.current().isEmpty(), false);
        }).toList();
    }
    private static ResidentWorkPermissions allocate(ResidentWorkPermissions old, List<SettlementStaffingPolicy.Worker> workers,
            int farmers, int bakers) {
        var home = workers.getFirst().resident().settlementId();
        return SettlementStaffingPolicy.allocate(home, old, workers, List.of(
                new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, farmers, 1, 1, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, bakers, 1, 2, Set.of()),
                new SettlementStaffingPort.Demand(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, 64, 0, 4, Set.of())));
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

    @Test void anOccupiedResidentCannotCoverASecondVacancy() {
        var resident = authorities().stream().map(value -> value.profile().orElseThrow())
                .filter(value -> value.capability(HumanCapability.INDUSTRY) > 0).findFirst().orElseThrow();
        var demand = List.of(new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, 1, 1, 1, Set.of()));
        for (boolean idle : List.of(false, true)) {
            var people = List.of(new SettlementStaffingPolicy.Worker(resident, true, true, idle, false));
            var chosen = SettlementStaffingPolicy.allocate(resident.settlementId(), ResidentWorkPermissions.none(), people, demand);
            assertEquals(idle, chosen.permits(ResidentWorkKind.PRODUCTION, resident.id()));
        }
    }
}
