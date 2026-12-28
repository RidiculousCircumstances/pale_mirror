package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;

/** All trades compete for the same free residents; a job that somebody already owns is not up for choice. */
class SettlementWorkChoiceTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
    private static final long NOW = 1_000;
    private final FrontierBootstrap world = FrontierBootstrapper.create(new WorldId("test:work-choice"), 139);
    private final Settlement home = world.settlements().getFirst();
    private final List<ResidentProfile> people = IntStream.range(0, home.residents().size())
            .mapToObj(index -> HumanPopulation.initialProfile(world, home.residents().get(index), index)).toList();

    private static SurfaceAnchor at(int x) { return new SurfaceAnchor(new BlockPosition(x, 64, 0)); }
    private ResidentProfile able(HumanCapability first, HumanCapability second, int skip) {
        return people.stream().filter(person -> person.capability(first) > 0 && person.capability(second) > 0).skip(skip).findFirst().orElseThrow();
    }
    private static SettlementStaffingPolicy.Worker worker(ResidentProfile person, boolean idle) {
        return new SettlementStaffingPolicy.Worker(person, true, true, idle, false);
    }
    private static SettlementStaffingPort.Demand farm(int target, Set<SubjectId> retained, Set<SubjectId> yieldable) {
        return new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, target, 0, 1, retained, yieldable);
    }
    private static SettlementStaffingPort.Demand haul(int target) {
        return new SettlementStaffingPort.Demand(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, target, 0, 2, Set.of());
    }
    private static SettlementWorkChoice work() { return new SettlementWorkChoice(RULES, at(0), NOW); }
    private static void field(SettlementWorkChoice work, int x) {
        work.open("field-" + x, ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, at(x), 16, 16, OptionalLong.empty());
    }
    private static void load(SettlementWorkChoice work, int x, OptionalLong date) {
        work.open("load-" + x, ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, at(x), 1, 1, date);
    }

    @Test void urgentHaulageIsServedBeforeFieldWorkThatHasNoDate() {
        var person = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 0);
        var work = work();
        field(work, 5);
        load(work, 90, work.now());
        var next = work.assign(ResidentWorkPermissions.none(), List.of(worker(person, true)), List.of(farm(1, Set.of(), Set.of()), haul(1)),
                Map.of(person.id(), at(0)));
        assertEquals(Set.of(person.id()), next.workers(ResidentWorkKind.LOGISTICS));
        assertEquals(Set.of(), next.workers(ResidentWorkKind.AGRICULTURE));
    }

    @Test void aTradeNeverGetsMoreHandsThanItAskedForAndNobodyGetsTwoJobs() {
        var all = people.stream().map(person -> worker(person, true)).toList();
        var places = people.stream().collect(Collectors.toMap(ResidentProfile::id, person -> at(0)));
        var work = work();
        for (int x = 1; x <= people.size(); x++) field(work, x);
        load(work, 3, OptionalLong.empty());
        var next = work.assign(ResidentWorkPermissions.none(), all, List.of(farm(2, Set.of(), Set.of()), haul(1)), places);
        assertEquals(2, next.workers(ResidentWorkKind.AGRICULTURE).size());
        assertEquals(1, next.workers(ResidentWorkKind.LOGISTICS).size());
        assertTrue(Collections.disjoint(next.workers(ResidentWorkKind.AGRICULTURE), next.workers(ResidentWorkKind.LOGISTICS)));
    }

    @Test void aStartedJobKeepsItsOwnerEvenWhenTheDemandIsGone() {
        var person = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 0);
        var work = work();
        load(work, 1, work.now());
        var next = work.assign(ResidentWorkPermissions.none(), List.of(worker(person, false)),
                List.of(farm(0, Set.of(person.id()), Set.of()), haul(1)), Map.of(person.id(), at(0)));
        assertEquals(Set.of(person.id()), next.workers(ResidentWorkKind.AGRICULTURE));
        assertEquals(Set.of(), next.workers(ResidentWorkKind.LOGISTICS));
    }

    @Test void aSleeperHoldsNoPlaceButKeepsAJobAlreadyBegun() {
        var sleeper = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 0); var awake = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 1);
        var before = new ResidentWorkPermissions(Map.of(ResidentWorkKind.LOGISTICS, Set.of(sleeper.id())));
        var where = Map.of(sleeper.id(), at(0), awake.id(), at(50));
        var busy = worker(sleeper, false); var work = work();
        load(work, 1, work.now());
        assertEquals(Set.of(sleeper.id()), work.assign(before, List.of(busy, worker(awake, true)), List.of(haul(1)), where).workers(ResidentWorkKind.LOGISTICS), "at a meal the place waits");
        work = work(); load(work, 1, work.now());
        assertEquals(Set.of(awake.id()), work.assign(before, List.of(busy.atRest(), worker(awake, true)), List.of(haul(1)), where).workers(ResidentWorkKind.LOGISTICS));
        work = work(); field(work, 1);
        assertEquals(Set.of(sleeper.id()), work.assign(before, List.of(busy.atRest(), worker(awake, true)), List.of(farm(1, Set.of(sleeper.id()), Set.of())), where)
                .workers(ResidentWorkKind.AGRICULTURE), "a begun job stays with its owner");
    }

    @Test void aReviewThatWouldCallOffSomeoneWhoJustStartedIsReadAgain() {
        var first = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 0).id(); var second = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 1).id();
        var before = new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(first)));
        var other = new SettlementEconomyEvent.Staffed(before, 0, 0, new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(second))), 0);
        java.util.function.Function<ResidentWorkKind, Set<SubjectId>> started = kind -> kind == ResidentWorkKind.AGRICULTURE ? Set.of(first) : Set.of();
        assertTrue(SettlementStaffingReview.callsOff(List.of(farm(1, Set.of(), Set.of()), haul(1)), other, started));
        assertFalse(SettlementStaffingReview.callsOff(List.of(farm(1, Set.of(), Set.of()), haul(1)), other, kind -> Set.of()), "nobody started");
        assertFalse(SettlementStaffingReview.callsOff(List.of(farm(1, Set.of(first), Set.of(first)), haul(1)), other, started), "the review knew the job and moved its owner");
        var same = new SettlementEconomyEvent.Staffed(before, 0, 0, before, 0);
        assertFalse(SettlementStaffingReview.callsOff(List.of(farm(1, Set.of(), Set.of())), same, started));
    }

    @Test void someoneOnTheWayLeavesOnlyForUrgentWork() {
        var person = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 0);
        var walking = farm(1, Set.of(person.id()), Set.of(person.id()));
        var where = Map.of(person.id(), at(0));
        var calm = work();
        load(calm, 1, calm.planned());
        assertEquals(Set.of(person.id()), calm.assign(ResidentWorkPermissions.none(), List.of(worker(person, false)), List.of(walking, haul(1)), where)
                .workers(ResidentWorkKind.AGRICULTURE));
        var pressing = work();
        load(pressing, 1, pressing.now());
        var next = pressing.assign(ResidentWorkPermissions.none(), List.of(worker(person, false)), List.of(walking, haul(1)), where);
        assertEquals(Set.of(person.id()), next.workers(ResidentWorkKind.LOGISTICS));
        assertEquals(Set.of(), next.workers(ResidentWorkKind.AGRICULTURE));
    }

    @Test void theNearerOfTwoEqualHandsIsSentAndInputOrderDoesNotMatter() {
        var first = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 0);
        var second = able(HumanCapability.AGRICULTURE, HumanCapability.LOGISTICS, 1);
        var where = Map.of(first.id(), at(200), second.id(), at(10));
        for (var workers : List.of(List.of(worker(first, true), worker(second, true)), List.of(worker(second, true), worker(first, true)))) {
            var work = work();
            load(work, 0, OptionalLong.empty());
            assertEquals(Set.of(second.id()), work.assign(ResidentWorkPermissions.none(), workers, List.of(haul(1)), where)
                    .workers(ResidentWorkKind.LOGISTICS));
        }
    }

    @Test void aSettlementWithoutTheCommonRuleCannotUseIt() {
        var old = FrontierRulesets.installed("frontier-v3-natural-solo-30-r14");
        assertThrows(NoSuchElementException.class, () -> new SettlementWorkChoice(old, at(0), NOW));
    }
}
