package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SettlementRestTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:household-sleep"), 139,
            FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
    private static final Settlement HOME = BOOT.settlements().getFirst();
    private static final RestRules REST = RestRules.initial();
    private static final FrontierRuleset.ResidentLife LIFE = BOOT.ruleset().residentLife().withRest(REST);
    private static final List<SeatPlace> BEDS = BedPlaces.of(BOOT, HOME.id());
    private static final FrontierBootstrap RESTING = resting();
    private static final FrontierWorldState GEOMETRY = FrontierWorldState.initial(RESTING);
    private static final CanonicalOwnerId HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME.id());
    private static final SubjectId ACTOR = HOME.residents().getFirst().id();
    private static final long EVENING = 17_000;
    private static final long LEISURE_HOUR = RestTimetable.of(ACTOR, LIFE.dayTicks(), REST).sleepStart() - REST.leisure().eveningTicks();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }

    private static final class Night {
        final SeatPlace bed = BedPlaces.assigned(BEDS, HOME.residents().stream().map(Resident::id).toList()).get(ACTOR);
        ResidentAuthorityState authority = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR), Map.of(HOUSE, Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.REST, ActorActivityKind.LEISURE)))
                .withInitialProfile(HumanPopulation.initialProfile(BOOT, HOME.residents().getFirst(), 0));
        SettlementActivityState home = SettlementActivityState.fresh(HOUSE, HOME.residents().stream().map(Resident::id).toList(), LIFE);
        ActorBodyOwnerState body; boolean near;
        Night(SurfaceAnchor at) { body = standing(at); }
        ActorBodyOwnerState standing(SurfaceAnchor at) {
            return new ActorBodyOwnerState(new ActorBodyState(owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR),
                    ActorLocation.standingOn(at, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        }
        void appear() {
            near = true; body = change(new ActorBodyOwnerEvent.Prepared(new ActorBodyId(ACTOR, 1))); var at = body.body().location();
            body = change(new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(new ActorBodyId(ACTOR, 1), at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty())));
        }
        void observe(SurfaceAnchor point) {
            var at = body.body().location();
            body = change(new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(new ActorBodyId(ACTOR, 1), ActorBodyInspected.Source.INDEXED_LIVING, at.body(), at.condition().health(),
                    point.standingBody(), at.condition().health(), authority.current().map(ResidentAuthorityState.Grant::execution), Optional.empty(), Optional.empty())));
        }
        ActorBodyOwnerState change(ActorBodyOwnerEvent.Change change) { return body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(), change), BOOT.bounds()); }
        SettlementActivityState.Person person() { return home.people().get(ACTOR); }
        HouseholdRest sleep() { return person().rest().orElseThrow(); }
        ActorHotObservation proof() { return new ActorHotObservation(new ActorActuationId(new ActorBodyId(ACTOR, 1), sleep().admission().successor()), body.sequence()); }
        boolean step(long tick) { return step(tick, false, false, Optional.empty()); }
        Optional<LeisurePlaces.Choice> leisure = Optional.empty(); boolean idle;
        boolean step(long tick, boolean refused, boolean called, Optional<ResidentSeatProgress> seat) {
            var vacancy = near ? Optional.<ActorBodyTravel.Vacancy>empty()
                    : Optional.of(new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var event = SettlementRestReview.review(home, new SettlementRestReview.Input(home.revision(), person(),
                    new ResidentBehaviourReview.Person(authority, body, Optional.empty(), vacancy), Optional.of(bed), leisure, refused, seat, called, idle, Optional.empty(), tick), LIFE, LeisurePlaces.resting(RESTING, HOME.id()));
            event.ifPresent(value -> home = SettlementActivityCodec.event(SettlementActivityCodec.event(value)).apply(home));
            assertEquals(home, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home)));
            return event.isPresent();
        }
        void goToBed(long tick) { assertTrue(step(tick)); admit(); assertTrue(step(tick + 1)); assertEquals(SettlementActivityState.Stage.ACTIVE, sleep().stage()); }
        void admit() { authority = settle(authority.opened(sleep().admission())); }
        void leave(long tick) { assertTrue(step(tick)); authority = settle(authority.opened(sleep().release().orElseThrow())); assertTrue(step(tick + 1)); assertTrue(person().rest().isEmpty()); }
        ResidentAuthorityState settle(ResidentAuthorityState opened) {
            var request = opened.pending().orElseThrow().change(); var next = opened;
            for (var party : List.of(ResidentAuthorityChange.Party.ACTIVITY, ResidentAuthorityChange.Party.PHYSICAL)) {
                if (request.predecessor().isPresent()) next = next.checkpointed(new ResidentAuthorityChange.Checkpoint(request, party,
                        party == ResidentAuthorityChange.Party.ACTIVITY ? HOUSE : owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR)));
            }
            return next.completed();
        }
    }
    @Test void everySettlementOffersEachResidentTheirOwnReachableBed() {
        for (var home : BOOT.settlements()) {
            var beds = BedPlaces.of(BOOT, home.id()); var people = home.residents().stream().map(Resident::id).toList(); var own = BedPlaces.assigned(beds, people);
            // One room of the oldest small house has no way in; nobody is sent there.
            long reachable = home.structures().stream().flatMap(building -> building.definition().beds().values().stream()
                    .filter(bed -> !building.definition().id().value().endsWith("house_2") || !bed.id().equals("bed_1"))).count();
            assertEquals(reachable, beds.size(), "unreachable beds in " + home.id());
            assertEquals(people.size(), own.size()); assertEquals(people.size(), own.values().stream().map(SeatPlace::id).distinct().count());
            for (var place : beds) {
                assertTrue(place.approach().y() == place.chair().y() - 1 || place.approach().y() == place.chair().y());
            }
        }
    }
    @Test void aNightFarFromPlayersIsWalkedSleptAndLeftWithoutAPose() {
        var night = new Night(HOME.structures().getFirst().placement().support(HOME.structures().getFirst().definition().primaryEntranceDefinition().supports().getFirst()));
        assertFalse(night.step(9_000)); night.goToBed(EVENING);
        assertEquals(List.of(night.bed.approach()), SettlementRestReview.movement(night.sleep()).orElseThrow().legalStations());
        assertFalse(night.step(EVENING + 50)); night.body = night.standing(night.bed.approach());
        assertTrue(night.step(EVENING + 100)); assertEquals(ResidentFatigue.Mode.IN_BED, night.sleep().mode());
        long wake = night.person().fatigue().orElseThrow().boundTick(REST);
        assertFalse(night.step(wake - 1)); assertTrue(night.step(wake)); assertEquals(SettlementActivityState.Stage.CLEARING, night.sleep().stage());
        night.leave(wake + 1); assertTrue(night.person().fatigue().orElseThrow().full(REST)); assertFalse(night.step(wake + 10));
    }
    @Test void aNightInSightLiesDownAndGetsUpThroughTheBed() {
        var night = new Night(BEDS.getFirst().approach()); night.body = night.standing(night.bed.approach()); night.appear(); night.goToBed(EVENING);
        assertFalse(night.step(EVENING + 2)); assertEquals(ResidentFatigue.Mode.AWAKE, night.sleep().mode());
        move(night, SeatUse.Action.ENTER, night.bed.contact(), EVENING + 3);
        assertEquals(ResidentFatigue.Mode.IN_BED, night.sleep().mode()); assertFalse(night.sleep().seatSettled());
        assertTrue(night.step(EVENING + 500, false, true, Optional.empty())); assertEquals(ResidentFatigue.Mode.AWAKE, night.person().fatigue().orElseThrow().mode());
        assertFalse(night.step(EVENING + 501)); move(night, SeatUse.Action.EXIT, night.bed.egress(), EVENING + 502); assertTrue(night.sleep().seatSettled());
        night.leave(EVENING + 510);
    }
    @Test void aBedThatCannotBeUsedMeansTheFloorAndSlowerRest() {
        var night = new Night(BEDS.getFirst().approach()); night.goToBed(EVENING);
        assertTrue(night.step(EVENING + 5, true, false, Optional.empty())); assertTrue(night.sleep().seat().isEmpty());
        assertTrue(night.step(EVENING + 6)); assertEquals(ResidentFatigue.Mode.ON_FLOOR, night.person().fatigue().orElseThrow().mode());
    }
    private static void move(Night night, SeatUse.Action action, SurfaceAnchor to, long tick) {
        var use = night.sleep().seat().orElseThrow(); var before = action == SeatUse.Action.ENTER ? ResidentSeatProgress.Pose.STANDING : ResidentSeatProgress.Pose.SEATED;
        var pending = use.prepared(night.proof().actuation(), action, SeatUse.ExecutionMode.LOCAL);
        assertTrue(night.step(tick, false, false, Optional.of(new ResidentSeatProgress(use, pending, Optional.of(night.proof()), before)))); night.observe(to);
        assertTrue(night.step(tick + 1, false, false, Optional.of(new ResidentSeatProgress(pending, pending.changed(action, true, tick + 1), Optional.of(night.proof()),
                action == SeatUse.Action.ENTER ? ResidentSeatProgress.Pose.SEATED : ResidentSeatProgress.Pose.STANDING))));
    }
    /** The same furnished settlement under rules where people rest. */
    private static FrontierBootstrap resting() {
        return new FrontierBootstrap(BOOT.worldId(), BOOT.seed(), BOOT.bounds(), BOOT.settlements(), BOOT.hive(), FrontierRulesets.withRest(BOOT.ruleset(), "test-resting-r1"), BOOT.terrain(), BOOT.initialFieldLayouts());
    }
    @Test void anHourOffIsSpentSomewhereAndEndsWhenThereWasEnoughOfIt() {
        var free = new Night(BEDS.getFirst().approach()); long due = LEISURE_HOUR; free.body = free.standing(BEDS.getFirst().approach());
        free.leisure = Optional.of(LeisurePlaces.choose(GEOMETRY, free.home, ACTOR, BEDS.getFirst().approach(), Set.of(), due)); var place = free.leisure.orElseThrow().station();
        assertFalse(free.step(due - 1)); assertFalse(free.step(due, false, true, Optional.empty()), "a meal comes first");
        free.goToBed(due); assertEquals(ActorActivityKind.LEISURE, free.sleep().admission().activity().kind());
        assertEquals(List.of(place), SettlementRestReview.movement(free.sleep()).orElseThrow().legalStations()); assertFalse(free.step(due + 40));
        free.body = free.standing(place); assertTrue(free.step(due + 100)); assertTrue(free.sleep().atLeisure()); assertEquals(ResidentFatigue.Mode.AWAKE, free.sleep().mode());
        long enough = free.person().recreation().orElseThrow().fullTick(REST.leisure()); assertFalse(free.step(enough - 1)); assertTrue(free.step(enough)); free.leave(enough + 1);
        assertEquals(REST.leisure().capacityUnits(), free.person().recreation().orElseThrow().units()); assertTrue(enough > LEISURE_HOUR + REST.leisure().eveningTicks(), "the evening ran past bedtime");
        assertTrue(free.step(enough + 10)); assertEquals(ActorActivityKind.REST, free.sleep().admission().activity().kind(), "and then to bed");
        assertTrue(free.person().fatigue().orElseThrow().through(enough + 10, REST).restUnits() < 750, "time off is not sleep");
    }
    @Test void whoeverHasNothingToDoTakesTimeOffSooner() {
        var free = new Night(BEDS.getFirst().approach()); long early = 9_030; free.leisure = Optional.of(new LeisurePlaces.Choice(Optional.empty(), BEDS.getFirst().approach()));
        assertFalse(free.step(early)); free.idle = true; assertFalse(free.step(early - 1)); assertTrue(free.step(early));
    }
    @Test void peopleGatherButNeverShareASpot() {
        var home = SettlementActivityState.fresh(HOUSE, HOME.residents().stream().map(Resident::id).toList(), LIFE); var here = BEDS.getFirst().approach(); long tick = 10_100;
        var taken = new LinkedHashMap<SubjectId, LeisurePlaces.Choice>(); int beside = 0;
        for (var person : HOME.residents().subList(0, 8)) {
            var choice = LeisurePlaces.choose(GEOMETRY, home, person.id(), here, Set.of(), tick); assertEquals(choice, LeisurePlaces.choose(GEOMETRY, home, person.id(), here, Set.of(), tick));
            assertFalse(taken.values().stream().anyMatch(other -> other.station().equals(choice.station())));
            if (taken.values().stream().anyMatch(other -> Math.max(Math.abs(other.station().x() - choice.station().x()), Math.abs(other.station().z() - choice.station().z())) <= 4)) beside++;
            taken.put(person.id(), choice);
            var admission = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id()), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.LEISURE, person.id(), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.LEISURE).interruption()),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            home = new SettlementActivityState.Changed(home.revision(), person.id(), home.people().get(person.id()).withRest(Optional.of(HouseholdRest.admitting(admission, choice.seat(), choice.station(), tick)),
                    tick, REST), Optional.empty()).apply(home);
        }
        assertTrue(beside >= 3, "only " + beside + " of eight found company: " + taken.values());
        assertTrue(taken.values().stream().anyMatch(choice -> choice.seat().isPresent())); assertTrue(taken.values().stream().noneMatch(choice -> choice.station().equals(here)));
    }
    @Test void onlyRealTirednessSlowsWorkAndForecastsIgnoreIt() {
        var rules = RESTING.ruleset(); var home = SettlementActivityState.fresh(HOUSE, HOME.residents().stream().map(Resident::id).toList(), rules.residentLife());
        assertEquals(1_000, OrdinaryWorkReadiness.fitnessPermille(rules, home, ACTOR, 16_000), "an ordinary day ends at full speed");
        assertEquals(REST.tiredWorkPermille(), OrdinaryWorkReadiness.fitnessPermille(rules, home, ACTOR, 30_000)); assertEquals(REST.veryTiredWorkPermille(), OrdinaryWorkReadiness.fitnessPermille(rules, home, ACTOR, 36_000));
        assertEquals(REST.veryTiredWorkPermille(), OrdinaryWorkReadiness.fitnessPermille(rules, home, ACTOR, 90_000)); assertEquals(1_000, OrdinaryWorkReadiness.fitnessPermille(BOOT.ruleset(), home, ACTOR, 90_000));
        assertEquals(616, ResidentWorkStatistics.slowed(880, 700)); assertEquals(1, ResidentWorkStatistics.slowed(1, 700));
    }
    @Test void wantingRestStopsNewWorkButNotWorkInHand() {
        var rules = RESTING.ruleset(); var home = SettlementActivityState.fresh(HOUSE, HOME.residents().stream().map(Resident::id).toList(), rules.residentLife());
        var profile = HumanPopulation.initialProfile(RESTING, HOME.residents().stream().filter(value -> value.id().equals(ACTOR)).findFirst().orElseThrow(), 0);
        var fresh = OrdinaryWorkReadiness.admission(rules, home, profile, 5_000); assertTrue(fresh.permits(false)); assertTrue(fresh.permits(true));
        for (long tick : new long[] {LEISURE_HOUR, 40_000}) {
            var weary = OrdinaryWorkReadiness.admission(rules, home, profile, tick); assertEquals(OrdinaryWorkReadiness.Reason.NEEDS_REST, weary.reason());
            assertFalse(weary.permits(false)); assertTrue(weary.permits(true));
        }
    }
    @Test void bedWaitsForTheEndOfAnEveningButNotForExhaustion() {
        var hours = RestTimetable.of(ACTOR, LIFE.dayTicks(), REST); var evening = ResidentRecreation.full(0, REST.leisure()).changed(ResidentRecreation.Mode.AT_LEISURE, LEISURE_HOUR, REST.leisure());
        var awake = ResidentFatigue.rested(0, REST); long night = hours.sleepStart() + 10; assertTrue(hours.sleepy(awake, REST, night));
        assertFalse(hours.leisureOver(evening, awake, REST, LEISURE_HOUR + 100)); assertTrue(evening.fullTick(REST.leisure()) > LEISURE_HOUR);
        assertTrue(hours.leisureOver(evening, awake, REST, evening.fullTick(REST.leisure())));
        var late = ResidentRecreation.full(0, REST.leisure()).changed(ResidentRecreation.Mode.AT_LEISURE, 36_000, REST.leisure()); assertTrue(hours.leisureOver(late, awake, REST, 36_010));
    }
    @Test void aLongDayAwayFromHomeIsNotBrokenUpForTimeOff() {
        var hours = RestTimetable.of(ACTOR, LIFE.dayTicks(), REST); var busy = ResidentRecreation.full(0, REST.leisure());
        for (long tick = 0; tick < LEISURE_HOUR; tick += 500) assertFalse(hours.wantsLeisure(busy, false, REST, tick), "at " + tick);
        assertTrue(hours.wantsLeisure(busy, false, REST, LEISURE_HOUR)); assertTrue(hours.wantsLeisure(busy, true, REST, 9_100));
        long missed = 24_000; assertTrue(hours.wantsLeisure(busy, false, REST, missed), "somebody who missed the evening stops work for it");
        for (long tick = 0; tick < missed; tick = hours.nextChange(busy, REST, tick)) {
            boolean now = hours.wantsLeisure(busy, false, REST, tick), idle = hours.wantsLeisure(busy, true, REST, tick); long next = hours.nextChange(busy, REST, tick);
            for (long at = tick; at < Math.min(next, missed); at++) { assertEquals(now, hours.wantsLeisure(busy, false, REST, at), "changed unannounced at " + at); assertEquals(idle, hours.wantsLeisure(busy, true, REST, at)); }
        }
    }
}
