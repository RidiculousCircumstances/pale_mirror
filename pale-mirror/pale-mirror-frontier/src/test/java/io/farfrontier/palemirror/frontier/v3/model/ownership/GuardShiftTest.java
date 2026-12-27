package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Two shifts keep the settlement watched round the clock while every guard still sleeps. */
class GuardShiftTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:guard-shifts"), 139,
            FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
    private static final Settlement HOME = BOOT.settlements().getFirst();
    private static final RestRules REST = RestRules.initial();
    private static final FrontierRuleset.ResidentLife LIFE = BOOT.ruleset().residentLife().withRest(REST);
    private static final SecurityRules RULES = BOOT.ruleset().security();
    private static final CanonicalOwnerId SECURITY = owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME.id()), HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME.id());
    private static final int DAY = LIFE.dayTicks();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }
    private static SubjectId guard(int index) { return HOME.residents().get(index).id(); }

    /** The first guards of the settlement, appointed one after another as the state itself assigns them. */
    private static GuardRecruitmentState watch(int guards, boolean shifts) {
        var policy = shifts ? new GuardRecruitmentState.Policy(6, 0, REST.nightWatchPermille(), true) : new GuardRecruitmentState.Policy(6, 0);
        var appointments = new LinkedHashMap<SubjectId, GuardRecruitmentState.Appointment>();
        for (int index = 0; index < guards; index++) {
            var id = new SubjectId("test:guard-" + index); var weapon = new SubjectId("test:sword-" + index);
            var source = new ShipmentEndpoint.Storage(HOME.id(), new SubjectId("test:store"), SurfaceAnchor.at(0, 70, 0), Optional.empty(), SurfaceAnchor.at(0, 70, 0));
            var duty = new GuardDuty(id, HOME.id(), new ActorExecutionId(guard(index), ActorActivityKind.GUARD, id, 1), weapon, source, GuardDuty.Phase.ON_DUTY, 1,
                    CombatMethod.MELEE, Optional.empty(), policy.joining(appointments.values()));
            appointments.put(id, new GuardRecruitmentState.Appointment(duty, owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, weapon),
                    new OwnerOperationId(SECURITY, OwnerOperationId.Kind.EQUIPMENT_RESERVE, index + 1), source));
        }
        return new GuardRecruitmentState(SECURITY, policy, guards, guards, guards * 3L, appointments, Optional.empty(), Optional.empty());
    }
    private static GuardRecruitmentState alarmed(GuardRecruitmentState watch, long tick) {
        var target = new CombatTarget(CombatTarget.Kind.HOSTILE_MOB, new UUID(1, 2), "minecraft:overworld");
        return new GuardRecruitmentState(watch.owner(), watch.policy(), watch.revision(), watch.acceptedOfferSequence(), watch.lastOperationSequence(), watch.appointments(),
                Optional.empty(), Optional.empty(), SecurityState.empty().observed(new SecurityState.Contact(HOME.id(), target, new BlockPosition(1, 70, 0), tick, 1)), Optional.empty());
    }
    private static List<GuardDuty> duties(GuardRecruitmentState watch, GuardShift shift) {
        return watch.appointments().values().stream().map(GuardRecruitmentState.Appointment::duty).filter(duty -> duty.shift().equals(Optional.of(shift))).toList();
    }
    private static SubjectId one(GuardRecruitmentState watch, GuardShift shift) { return duties(watch, shift).getFirst().execution().actorId(); }
    private static SettlementActivityState household() { return SettlementActivityState.fresh(HOUSE, HOME.residents().stream().map(Resident::id).toList(), LIFE); }
    private static Optional<SettlementActivityState.Changed> toBed(SettlementActivityState house, GuardRecruitmentState watch, SubjectId actor, boolean serving, long tick) {
        var resident = HOME.residents().stream().filter(value -> value.id().equals(actor)).findFirst().orElseThrow();
        var authority = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor), Map.of(HOUSE, Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.REST),
                SECURITY, Set.of(ActorActivityKind.GUARD))).withInitialProfile(HumanPopulation.initialProfile(BOOT, resident, 0));
        if (serving) authority = authority.opened(new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(SECURITY, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), authority.generation(),
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.GUARD, new SubjectId("test:guard"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GUARD).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty())).completed();
        var body = new ActorBodyOwnerState(new ActorBodyState(owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(SurfaceAnchor.at(0, 70, 0), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        return SettlementRestReview.review(house, new SettlementRestReview.Input(house.revision(), house.people().get(actor), new ResidentBehaviourReview.Person(authority, body, Optional.empty(),
                Optional.of(new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0))), Optional.empty(), Optional.empty(), false, Optional.empty(),
                GuardRelief.needs(watch, house, actor, LIFE, RULES, tick), false, GuardRelief.shift(watch, actor), tick), LIFE, Set.of());
    }

    @Test void newGuardsFillTheShorterShiftAndSomeoneAlwaysServes() {
        var watch = watch(6, true); assertEquals(3, duties(watch, GuardShift.DAY).size()); assertEquals(3, duties(watch, GuardShift.NIGHT).size());
        for (long tick = DAY; tick < 2L * DAY; tick += 250) {
            long at = tick; assertEquals(3, watch.appointments().values().stream().filter(value -> GuardRelief.onWatch(value.duty(), LIFE, at)).count());
        }
        assertTrue(watch(6, false).appointments().values().stream().allMatch(value -> value.duty().shift().isEmpty() && GuardRelief.onWatch(value.duty(), LIFE, 5)));
    }
    @Test void aGuardServesTwelveHoursSleepsEightAndIsUpBeforeTheNextWatch() {
        for (var shift : GuardShift.values()) {
            var hours = RestTimetable.of(guard(0), Optional.of(shift), DAY, REST); var seen = new EnumMap<RestTimetable.Hours, Integer>(RestTimetable.Hours.class);
            for (int tick = 0; tick < DAY; tick++) seen.merge(hours.at(tick), 1, Integer::sum);
            assertEquals(Map.of(RestTimetable.Hours.DUTY, 12_000, RestTimetable.Hours.SLEEP, 8_000, RestTimetable.Hours.ANYTHING, 4_000), seen);
            assertEquals(RestTimetable.Hours.ANYTHING, hours.at(hours.dutyStart() + DAY - 1)); assertEquals(0, hours.sinceDuty(hours.dutyStart()));
            assertEquals(1, hours.sinceDuty(hours.dutyStart() + 12_001L));
            assertTrue(hours.nextChange(new ResidentFatigue(1_000, hours.dutyStart(), 0, ResidentFatigue.Mode.AWAKE), REST, hours.dutyStart()) <= hours.dutyStart() + 12_000L);
        }
    }
    @Test void aServingGuardLeavesForBedWithItsServicePausedAndOnlyInItsOwnHours() {
        var watch = watch(6, true); var day = one(watch, GuardShift.DAY); var night = one(watch, GuardShift.NIGHT); long evening = 17_000;
        var request = toBed(household(), watch, day, true, evening).orElseThrow().apply(household()).people().get(day).rest().orElseThrow().admission();
        assertEquals(ResidentAuthorityChange.Admission.SUSPEND, request.admission());
        assertTrue(toBed(household(), watch, night, true, evening).isEmpty(), "the night watch does not turn in with everybody else");
    }
    @Test void nobodyLeavesUntilTheReliefIsUpButTheWaitEnds() {
        var watch = watch(6, true); var day = one(watch, GuardShift.DAY); var night = one(watch, GuardShift.NIGHT);
        var house = toBed(household(), watch, day, true, 17_000).orElseThrow().apply(household());
        assertTrue(GuardRelief.needs(watch, house, night, LIFE, RULES, DAY + 10L)); assertFalse(GuardRelief.needs(watch, household(), night, LIFE, RULES, DAY + 10L));
        assertFalse(GuardRelief.needs(watch, house, night, LIFE, RULES, DAY + 1_500L), "a relief that never comes is not waited for all day");
        assertFalse(GuardRelief.needs(watch, house, day, LIFE, RULES, 17_010), "a guard in bed is left alone in quiet times");
    }
    @Test void anAlarmCallsEverybodyExceptTheExhausted() {
        var watch = watch(6, true); var day = one(watch, GuardShift.DAY); long evening = 17_000; var alarm = alarmed(watch, evening);
        var house = toBed(household(), watch, day, true, evening).orElseThrow().apply(household());
        assertTrue(GuardRelief.needs(alarm, house, day, LIFE, RULES, evening + 10)); assertTrue(toBed(household(), alarm, day, true, evening).isEmpty());
        assertFalse(GuardRelief.needs(alarm, house, day, LIFE, RULES, evening + RULES.investigationTicks() + 1));
        assertFalse(GuardRelief.needs(alarm, house, HOME.residents().get(10).id(), LIFE, RULES, evening + 10), "an alarm is the guards' business");
        long exhausted = 41_000; assertTrue(toBed(household(), alarmed(watch, exhausted), day, true, exhausted).isPresent());
    }
    @Test void shiftsSurviveASaveAndOlderSavesStillOpenWithoutThem() throws IOException {
        var watch = watch(6, true); assertEquals(watch, GuardRecruitmentCodec.snapshot(GuardRecruitmentCodec.snapshot(watch)));
        var plain = watch(2, false); var now = GuardRecruitmentCodec.snapshot(plain);
        var same = GuardRecruitmentCodec.snapshot(new GuardRecruitmentState(plain.owner(), new GuardRecruitmentState.Policy(6, 0, 1, true), plain.revision(), plain.acceptedOfferSequence(),
                plain.lastOperationSequence(), plain.appointments(), Optional.empty(), Optional.empty()));
        int added = Arrays.mismatch(now, same) - 3; var older = new byte[now.length - 5];
        System.arraycopy(now, 0, older, 0, added); System.arraycopy(now, added + 5, older, added, older.length - added); older[0] = 13;
        assertEquals(plain, GuardRecruitmentCodec.snapshot(older));
    }
}
