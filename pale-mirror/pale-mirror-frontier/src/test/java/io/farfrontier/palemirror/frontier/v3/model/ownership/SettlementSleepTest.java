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

class SettlementSleepTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:household-sleep"), 139,
            FrontierRulesets.installed("frontier-v3-furnished-restaurant-r38"));
    private static final Settlement HOME = BOOT.settlements().getFirst();
    private static final RestRules REST = RestRules.initial();
    private static final FrontierRuleset.ResidentLife LIFE = BOOT.ruleset().residentLife().withRest(REST);
    private static final List<SeatPlace> BEDS = BedPlaces.of(BOOT, HOME.id());
    private static final CanonicalOwnerId HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME.id());
    private static final SubjectId ACTOR = HOME.residents().getFirst().id();
    private static final long EVENING = 17_000;
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }

    private static final class Night {
        final SeatPlace bed = BedPlaces.assigned(BEDS, HOME.residents().stream().map(Resident::id).toList()).get(ACTOR);
        ResidentAuthorityState authority = ResidentAuthorityState.vacant(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR), Map.of(HOUSE, Set.of(ActorActivityKind.PRESENCE, ActorActivityKind.REST)))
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
        HouseholdSleep sleep() { return person().sleep().orElseThrow(); }
        ActorHotObservation proof() { return new ActorHotObservation(new ActorActuationId(new ActorBodyId(ACTOR, 1), sleep().admission().successor()), body.sequence()); }
        boolean step(long tick) { return step(tick, false, false, Optional.empty()); }
        boolean step(long tick, boolean refused, boolean called, Optional<ResidentSeatProgress> seat) {
            var vacancy = near ? Optional.<ActorBodyTravel.Vacancy>empty()
                    : Optional.of(new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var event = SettlementSleepReview.review(home, new SettlementSleepReview.Input(home.revision(), person(),
                    new ResidentBehaviourReview.Person(authority, body, Optional.empty(), vacancy), Optional.of(bed), refused, seat, called, Optional.empty(), tick), LIFE, Set.copyOf(BEDS));
            event.ifPresent(value -> home = SettlementActivityCodec.event(SettlementActivityCodec.event(value)).apply(home));
            assertEquals(home, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home)));
            return event.isPresent();
        }
        void goToBed(long tick) { assertTrue(step(tick)); admit(); assertTrue(step(tick + 1)); assertEquals(SettlementActivityState.Stage.ACTIVE, sleep().stage()); }
        void admit() { authority = settle(authority.opened(sleep().admission())); }
        void leave(long tick) { assertTrue(step(tick)); authority = settle(authority.opened(sleep().release().orElseThrow())); assertTrue(step(tick + 1)); assertTrue(person().sleep().isEmpty()); }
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
        assertEquals(List.of(night.bed.approach()), SettlementSleepReview.movement(night.sleep()).orElseThrow().legalStations());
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
        assertEquals(ResidentFatigue.Mode.IN_BED, night.sleep().mode()); assertFalse(night.sleep().bedSettled());
        assertTrue(night.step(EVENING + 500, false, true, Optional.empty())); assertEquals(ResidentFatigue.Mode.AWAKE, night.person().fatigue().orElseThrow().mode());
        assertFalse(night.step(EVENING + 501)); move(night, SeatUse.Action.EXIT, night.bed.egress(), EVENING + 502); assertTrue(night.sleep().bedSettled());
        night.leave(EVENING + 510);
    }
    @Test void aBedThatCannotBeUsedMeansTheFloorAndSlowerRest() {
        var night = new Night(BEDS.getFirst().approach()); night.goToBed(EVENING);
        assertTrue(night.step(EVENING + 5, true, false, Optional.empty())); assertTrue(night.sleep().bed().isEmpty());
        assertTrue(night.step(EVENING + 6)); assertEquals(ResidentFatigue.Mode.ON_FLOOR, night.person().fatigue().orElseThrow().mode());
    }
    private static void move(Night night, SeatUse.Action action, SurfaceAnchor to, long tick) {
        var use = night.sleep().bed().orElseThrow(); var before = action == SeatUse.Action.ENTER ? ResidentSeatProgress.Pose.STANDING : ResidentSeatProgress.Pose.SEATED;
        var pending = use.prepared(night.proof().actuation(), action, SeatUse.ExecutionMode.LOCAL);
        assertTrue(night.step(tick, false, false, Optional.of(new ResidentSeatProgress(use, pending, Optional.of(night.proof()), before)))); night.observe(to);
        assertTrue(night.step(tick + 1, false, false, Optional.of(new ResidentSeatProgress(pending, pending.changed(action, true, tick + 1), Optional.of(night.proof()),
                action == SeatUse.Action.ENTER ? ResidentSeatProgress.Pose.SEATED : ResidentSeatProgress.Pose.STANDING))));
    }
}
