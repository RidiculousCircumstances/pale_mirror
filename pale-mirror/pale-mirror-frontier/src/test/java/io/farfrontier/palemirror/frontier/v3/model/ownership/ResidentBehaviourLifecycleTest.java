package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.routine.*;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ResidentBehaviourState.*;

/** Interruptions, delayed evidence and unload races across the real reducers and storage formats. */
class ResidentBehaviourLifecycleTest {
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:behaviour"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final ResidentProfile PROFILE = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
    private static final SubjectId PERSON = PROFILE.id();
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(BOOT.worldId(), kind, subject); }
    private static final CanonicalOwnerId BEHAVIOUR = owner(CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, HOME),
            HOUSE = owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME), AUTHORITY = owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, PERSON),
            BODY_OWNER = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
    private static final SurfaceAnchor ORIGIN = SurfaceAnchor.at(0, 70, 0);
    private static final WorldBounds BOUNDS = new WorldBounds(-50, -50, 100, 100);
    private static final SeatPlace PLACE = new SeatPlace(new SeatPlace.Id(new SubjectId("building:rest"), "bench-1"), HOME,
            BuildingSeat.Kind.HANDCRAFTED_CHAIR, "handcrafted:spruce_chair", new BlockPosition(0, 71, 1), Optional.empty(), ORIGIN, ORIGIN, FacilityFacing.NORTH);
    private static final ResidentRoutineRules ROUTINES = ResidentRoutineRules.initial().withSeatedRest();
    private static ResidentAuthorityState authority() {
        return ResidentAuthorityState.vacant(AUTHORITY, Map.of(BEHAVIOUR, Set.of(ActorActivityKind.LEISURE, ActorActivityKind.SAFETY),
                HOUSE, Set.of(ActorActivityKind.PRODUCTION, ActorActivityKind.MEAL))).withInitialProfile(PROFILE);
    }
    private static ResidentAuthorityChange.Acquire request(ResidentAuthorityState authority, CanonicalOwnerId source, ActorActivityKind kind,
            long sequence, ResidentAuthorityChange.Admission admission) {
        return new ResidentAuthorityChange.Acquire(AUTHORITY, new OwnerOperationId(source, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, sequence), authority.generation(),
                authority.current().map(ResidentAuthorityState.Grant::execution), new ResidentAuthorityChange.Activity(kind, new SubjectId("activity:" + kind.name().toLowerCase() + "-" + sequence),
                    ActorExecutionComposition.CAPABILITIES.require(kind).interruption()), admission, Optional.empty());
    }
    private static ResidentAuthorityState complete(ResidentAuthorityState state, ResidentAuthorityChange change) {
        state = state.opened(change);
        for (var party : ResidentAuthorityChange.Party.values()) state = state.checkpointed(new ResidentAuthorityChange.Checkpoint(change, party,
                party == ResidentAuthorityChange.Party.PHYSICAL ? BODY_OWNER : state.current().map(ResidentAuthorityState.Grant::controller).orElse(change.operation().producer())));
        return state.completed();
    }
    private static Job job(ResidentAuthorityChange.Acquire request, Purpose purpose, Phase phase) {
        return new Job(purpose, purpose == Purpose.SAFETY ? Optional.empty() : Optional.of(ResidentRoutine.Kind.SIT), request, ORIGIN, ORIGIN,
                phase, 1000, 1000, 1, purpose == Purpose.SAFETY ? Optional.empty() : Optional.of(SeatUse.reserve(request.successor(), PLACE, 1000)), Optional.empty());
    }
    private static ResidentBehaviourState state(Job job) { return new ResidentBehaviourState(BEHAVIOUR, 1, Set.of(PERSON), Map.of(PERSON, job), Map.of(), Map.of(), 1); }
    private static ActorBodyOwnerState body() {
        return new ActorBodyOwnerState(new ActorBodyState(BODY_OWNER, ActorLocation.standingOn(ORIGIN, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
    }
    private static ActorBodyOwnerState change(ActorBodyOwnerState state, ActorBodyOwnerEvent.Change change) {
        var event = new ActorBodyOwnerEvent(BODY_OWNER, UUID.randomUUID(), state.sequence(), change);
        return ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(event)), BOUNDS)));
    }
    private static ActorBodyOwnerState live() {
        var state = change(body(), new ActorBodyOwnerEvent.Prepared(new ActorBodyId(PERSON, 1))); var at = state.body().location();
        return change(state, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(new ActorBodyId(PERSON, 1), at.body(), at.condition().health(), at.body(), at.condition().health(), Optional.empty(), Optional.empty())));
    }
    private static ActorBodyOwnerState inspect(ActorBodyOwnerState state, ResidentAuthorityState authority, SurfaceAnchor at) {
        var old = state.body().location();
        return change(state, new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(new ActorBodyId(PERSON, 1), ActorBodyInspected.Source.INDEXED_LIVING,
                old.body(), old.condition().health(), at.standingBody(), old.condition().health(), authority.current().map(ResidentAuthorityState.Grant::execution), Optional.empty(), Optional.empty())));
    }
    private static ResidentBehaviourReview.Person person(ResidentAuthorityState authority, ActorBodyOwnerState body, Optional<ActorBodyTravel.Vacancy> vacancy) {
        return new ResidentBehaviourReview.Person(authority, body, Optional.empty(), vacancy);
    }
    private static ResidentBehaviourState review(ResidentBehaviourState state, ResidentBehaviourReview.Person person, Optional<SurfaceAnchor> target,
            Optional<ResidentSeatProgress> seat, boolean need, long tick) {
        return ResidentBehaviourReview.review(state, ROUTINES, EvasionRules.initial(), new ResidentBehaviourReview.Input(person, Optional.empty(), target, need, seat, Optional.empty(), Set.of(), tick))
                .map(event -> ResidentBehaviourCodec.event(ResidentBehaviourCodec.event(event)).apply(state)).orElse(state);
    }
    private static ActorHotObservation proof(ActorBodyOwnerState body, Job job) { return new ActorHotObservation(new ActorActuationId(new ActorBodyId(PERSON, 1), job.admission().successor()), body.sequence()); }
    @Test void grantReplacedBeforeFirstActivationStillClearsItsOwnActivityAfterRecovery() {
        var authority = authority(); var leisure = request(authority, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        var state = state(job(leisure, Purpose.LEISURE, Phase.ADMITTING));
        authority = authority.opened(leisure);
        assertEquals(state, review(state, person(authority, body(), Optional.empty()), Optional.empty(), Optional.empty(), false, 1001),
                "an acquire still awaiting its predecessor cannot clear somebody else's activity");
        authority = complete(authority(), leisure);
        var replacement = request(authority, HOUSE, ActorActivityKind.MEAL, 1, ResidentAuthorityChange.Admission.REPLACE);
        authority = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(authority.opened(replacement)));
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        assertFalse(authority.permitsActuation(leisure.successor()));
        state = review(state, person(authority, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 1002);
        assertEquals(Phase.CLEARING, state.jobs().get(PERSON).phase());
        assertEquals(leisure.successor(), state.jobs().get(PERSON).grant().execution());
        assertTrue(state.jobs().get(PERSON).release().isEmpty(), "the replacement owns the pending operation");
        var activity = new ResidentAuthorityChange.Checkpoint(replacement, ResidentAuthorityChange.Party.ACTIVITY, BEHAVIOUR);
        authority = authority.checkpointed(activity);
        assertTrue(authority.pending().orElseThrow().activityReady());
        assertFalse(authority.pending().orElseThrow().physicalReady());
        authority = authority.checkpointed(new ResidentAuthorityChange.Checkpoint(replacement, ResidentAuthorityChange.Party.PHYSICAL, BODY_OWNER)).completed();
        state = review(state, person(authority, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 1003);
        assertTrue(state.jobs().isEmpty());

        var work = request(authority(), HOUSE, ActorActivityKind.PRODUCTION, 2, ResidentAuthorityChange.Admission.VACANT);
        var predecessor = complete(authority(), work);
        var safety = request(predecessor, BEHAVIOUR, ActorActivityKind.SAFETY, 1, ResidentAuthorityChange.Admission.SUSPEND);
        var waiting = state(job(safety, Purpose.SAFETY, Phase.ADMITTING));
        var acquiring = predecessor.opened(safety);
        assertEquals(waiting, review(waiting, person(acquiring, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 1004),
                "pending personal admission must not acknowledge the foreign predecessor's handoff");
    }
    @Test void workArrivingDuringLeisureAdmissionClearsWithoutStartingItsWalk() {
        var vacant = authority(); var acquire = request(vacant, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        var state = state(job(acquire, Purpose.LEISURE, Phase.ADMITTING));
        var admitted = complete(vacant, acquire);
        state = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 1001);
        assertEquals(Phase.CLEARING, state.jobs().get(PERSON).phase(), "an already known work need cannot activate optional movement");
        state = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 1002);
        var release = state.jobs().get(PERSON).release().orElseThrow();
        admitted = complete(admitted, release);
        state = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 1003);
        assertTrue(state.jobs().isEmpty()); assertTrue(admitted.current().isEmpty());
    }

    @Test void preparedWalkRetainsItsGoalAcrossRecoveryBeyondTheLeisureWindowButStillYieldsToNeedOrExpiry() {
        var vacant = authority();
        var acquire = request(vacant, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        var destination = SurfaceAnchor.at(30, 70, 0);
        var prepared = new Job(Purpose.OPERATOR_WALK, Optional.of(ResidentRoutine.Kind.STROLL), acquire, destination, ORIGIN,
                Phase.ADMITTING, 1000, 1000, 1, Optional.empty(), Optional.empty());
        var input = new ResidentBehaviourReview.Input(person(vacant, body(), Optional.empty()), Optional.of(prepared), Optional.empty(),
                false, Optional.empty(), Optional.empty(), Set.of(), 1000);
        var initial = ResidentBehaviourState.fresh(BEHAVIOUR, Set.of(PERSON));
        var state = ResidentBehaviourReview.review(initial, ROUTINES, EvasionRules.initial(), input).orElseThrow().apply(initial);
        var admitted = complete(vacant, acquire);
        state = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), false, 1001);
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        state = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), false, 2000);
        assertEquals(Phase.WALKING, state.jobs().get(PERSON).phase());
        assertEquals(destination, state.jobs().get(PERSON).target());
        assertEquals(acquire.successor(), state.jobs().get(PERSON).grant().execution());
        var hungry = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), true, 2001);
        assertEquals(Phase.RELEASING, hungry.jobs().get(PERSON).phase());
        var expired = review(state, person(admitted, body(), Optional.empty()), Optional.empty(), Optional.empty(), false,
                1001 + Purpose.OPERATOR_WALK_BUDGET_TICKS);
        assertEquals(Phase.RELEASING, expired.jobs().get(PERSON).phase());
    }

    @Test void preparedWalkCannotReplaceAnActualProductionGrant() {
        var active = complete(authority(), request(authority(), HOUSE, ActorActivityKind.PRODUCTION, 1, ResidentAuthorityChange.Admission.VACANT));
        var acquire = request(active, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.REPLACE);
        var prepared = new Job(Purpose.OPERATOR_WALK, Optional.of(ResidentRoutine.Kind.STROLL), acquire, SurfaceAnchor.at(10, 70, 0), ORIGIN,
                Phase.ADMITTING, 1000, 1000, 1, Optional.empty(), Optional.empty());
        var initial = ResidentBehaviourState.fresh(BEHAVIOUR, Set.of(PERSON));
        assertTrue(ResidentBehaviourReview.review(initial, ROUTINES, EvasionRules.initial(),
                new ResidentBehaviourReview.Input(person(active, body(), Optional.empty()), Optional.of(prepared), Optional.empty(), false,
                        Optional.empty(), Optional.empty(), Set.of(), 1000)).isEmpty());
    }

    @Test void pendingHandoffCanExitItsRetainedSeatButCannotEnterANewOneOrAcceptAnOldBodyResult() {
        var authority = authority(); var request = request(authority, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        authority = complete(authority, request); var job = job(request, Purpose.LEISURE, Phase.SEATING); var body = live(); var state = state(job);
        var prepared = job.seat().orElseThrow().prepared(proof(body, job).actuation(), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.of(new ResidentSeatProgress(job.seat().orElseThrow(), prepared, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.STANDING)), false, 1001);
        assertEquals(prepared, state.jobs().get(PERSON).seat().orElseThrow(), "preparation must be retained before the native effect");
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state)); body = inspect(body, authority, PLACE.contact());
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.of(new ResidentSeatProgress(prepared, prepared.changed(SeatUse.Action.ENTER, true, 1002), Optional.of(proof(body, job)),
            ResidentSeatProgress.Pose.SEATED)), false, 1002);
        assertEquals(Phase.PAUSING, state.jobs().get(PERSON).phase());
        var meal = request(authority, HOUSE, ActorActivityKind.MEAL, 1, ResidentAuthorityChange.Admission.REPLACE); authority = authority.opened(meal);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.empty(), true, 1003);
        assertEquals(Phase.EXITING, state.jobs().get(PERSON).phase()); assertFalse(authority.permitsActuation(request.successor()));
        job = state.jobs().get(PERSON); var seated = job.seat().orElseThrow(); var exit = seated.prepared(proof(body, job).actuation(), SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL);
        var wrong = new ActorHotObservation(new ActorActuationId(new ActorBodyId(PERSON, 2), job.admission().successor()), body.sequence());
        assertFalse(new ResidentSeatProgress(seated, seated.prepared(wrong.actuation(), SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL), Optional.of(wrong), ResidentSeatProgress.Pose.SEATED).accepted(authority, body,
                Optional.empty(), job.grant(), seated, Optional.of(SeatUse.Action.EXIT), 1004));
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.of(new ResidentSeatProgress(seated, exit, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.SEATED)), true, 1004);
        assertEquals(exit, state.jobs().get(PERSON).seat().orElseThrow());
        // Native dismount can choose a different adjacent supported exit.
        body = inspect(body, authority, SurfaceAnchor.at(1, 70, 1)); job = state.jobs().get(PERSON);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.of(new ResidentSeatProgress(exit, exit.changed(SeatUse.Action.EXIT, true, 1005), Optional.of(proof(body, job)),
            ResidentSeatProgress.Pose.STANDING)), true, 1005);
        assertEquals(Phase.CLEARING, state.jobs().get(PERSON).phase()); assertTrue(state.jobs().get(PERSON).seat().orElseThrow().pendingBody().isEmpty());
    }
    @Test void seatedRestWaitsItsFullPauseAcrossRecoveryThenExitsAndReleasesExactlyOnce() {
        var request = request(authority(), BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        var authority = complete(authority(), request); var job = job(request, Purpose.LEISURE, Phase.SEATING);
        var body = inspect(live(), authority, PLACE.approach()); var state = state(job);
        var reserved = job.seat().orElseThrow();
        var prepared = reserved.prepared(proof(body, job).actuation(), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(),
                Optional.of(new ResidentSeatProgress(reserved, prepared, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.STANDING)), false, 1001);
        body = inspect(body, authority, PLACE.contact()); var seated = prepared.changed(SeatUse.Action.ENTER, true, 1002);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(),
                Optional.of(new ResidentSeatProgress(prepared, seated, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.SEATED)), false, 1002);
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        assertEquals(Phase.PAUSING, state.jobs().get(PERSON).phase());
        long due = 1002 + ROUTINES.pauseTicks();
        var waiting = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.empty(), false, due - 1);
        assertEquals(state, waiting); assertEquals(seated, waiting.jobs().get(PERSON).seat().orElseThrow());
        state = review(waiting, person(authority, body, Optional.empty()), Optional.empty(), Optional.empty(), false, due);
        job = state.jobs().get(PERSON); assertEquals(Phase.EXITING, job.phase()); assertTrue(job.release().isEmpty());
        assertEquals(request.successor(), authority.current().orElseThrow().execution());
        var exit = seated.prepared(proof(body, job).actuation(), SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(),
                Optional.of(new ResidentSeatProgress(seated, exit, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.SEATED)), false, due + 1);
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        assertEquals(Phase.EXITING, state.jobs().get(PERSON).phase());
        body = inspect(body, authority, PLACE.egress()); job = state.jobs().get(PERSON);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(),
                Optional.of(new ResidentSeatProgress(exit, exit.changed(SeatUse.Action.EXIT, true, due + 2), Optional.of(proof(body, job)), ResidentSeatProgress.Pose.STANDING)), false, due + 2);
        job = state.jobs().get(PERSON); assertEquals(Phase.RELEASING, job.phase()); assertTrue(job.seat().orElseThrow().pendingBody().isEmpty());
        authority = complete(authority, job.release().orElseThrow());
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.empty(), false, due + 3);
        assertTrue(state.jobs().isEmpty()); assertTrue(authority.current().isEmpty()); assertEquals(1, state.cooldowns().get(PERSON).completedSequence());
        assertEquals(state, review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.empty(), false, due + 4));
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        long eligible = state.cooldowns().get(PERSON).eligibleAt();
        assertEquals(due + 3 + ROUTINES.cooldownTicks(), eligible);
        var next = request(authority, BEHAVIOUR, ActorActivityKind.LEISURE, state.sequence() + 1, ResidentAuthorityChange.Admission.VACANT);
        var offered = new Job(Purpose.LEISURE, Optional.of(ResidentRoutine.Kind.SIT), next, ORIGIN, ORIGIN, Phase.ADMITTING,
                eligible - 1, eligible - 1, 1, Optional.of(SeatUse.reserve(next.successor(), PLACE, eligible - 1)), Optional.empty());
        var free = person(authority, body, Optional.empty());
        assertTrue(ResidentBehaviourReview.review(state, ROUTINES, EvasionRules.initial(), new ResidentBehaviourReview.Input(free, Optional.of(offered),
                Optional.empty(), false, Optional.empty(), Optional.empty(), Set.of(), eligible - 1)).isEmpty(), "recovery cannot shorten the actual cooldown");
        var admitted = ResidentBehaviourReview.review(state, ROUTINES, EvasionRules.initial(), new ResidentBehaviourReview.Input(free, Optional.of(offered),
                Optional.empty(), false, Optional.empty(), Optional.empty(), Set.of(), eligible)).orElseThrow();
        state = ResidentBehaviourCodec.event(ResidentBehaviourCodec.event(admitted)).apply(state);
        assertEquals(next, state.jobs().get(PERSON).admission());
        assertEquals(1, state.cooldowns().get(PERSON).completedSequence());
    }
    @Test void deathRetiresItsSeatIntentWithoutReplayingOrRevivingTheOldBody() {
        for (int stage = 0; stage < 4; stage++) {
            var vacant = authority(); var request = request(vacant, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
            var authority = complete(vacant, request); var job = job(request, Purpose.LEISURE, Phase.SEATING);
            var body = inspect(live(), authority, stage < 2 ? PLACE.approach() : PLACE.contact());
            var use = job.seat().orElseThrow();
            if (stage >= 2) use = use.changed(SeatUse.Action.ENTER, true, 1000);
            if (stage == 1 || stage == 3) use = use.prepared(proof(body, job).actuation(),
                    stage == 1 ? SeatUse.Action.ENTER : SeatUse.Action.EXIT, SeatUse.ExecutionMode.LOCAL);
            var waiting = state(job.seat(use, stage == 3 ? Phase.EXITING : Phase.SEATING, 1001));
            var bodyId = new ActorBodyId(PERSON, 1); var at = body.body().location();
            var dead = change(body, new ActorBodyOwnerEvent.Observed(new ActorBodyDied(bodyId, at.body(), at.condition().health(),
                    Optional.empty(), Optional.of(request.successor()), "test:seated-death")));
            var retired = ResidentAuthorityCodec.snapshot(ResidentAuthorityCodec.snapshot(
                    authority.died(new ResidentDeathNotice(AUTHORITY, BODY_OWNER, dead.sequence(), bodyId))));
            assertFalse(retired.permitsActuation(request.successor()));
            waiting = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(waiting));
            var after = review(waiting, person(retired, dead, Optional.empty()), Optional.empty(), Optional.empty(), false, 1002);
            assertTrue(after.jobs().isEmpty(), "dead activity has no remaining right to enter or reserve a chair");
            after = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(after));
            assertEquals(after, review(after, person(retired, dead, Optional.empty()), Optional.empty(), Optional.empty(), false, 1003));
            assertEquals(ActorLifeStatus.DEAD, dead.body().location().condition().status());
            assertTrue(dead.body().recovery().current().isEmpty());
        }
    }

    @Test void recoveredEntryCanBeAbandonedByAnExactStandingObservationWithoutRemountingOrTrustingAForeignCarrier() {
        var vacant = authority(); var request = request(vacant, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        var authority = complete(vacant, request); var job = job(request, Purpose.LEISURE, Phase.SEATING); var body = live();
        var use = job.seat().orElseThrow(); var pending = use.prepared(proof(body, job).actuation(), SeatUse.Action.ENTER, SeatUse.ExecutionMode.LOCAL);
        var prepared = job.seat(pending, Phase.SEATING, 1001);
        var recovered = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state(prepared)));
        // The native body may already have left a historical ENTER, even at the same declared contact.
        body = inspect(body, authority, PLACE.contact()); var person = person(authority, body, Optional.empty());
        var next = pending.changed(SeatUse.Action.ENTER, false, 1002);
        var observation = Optional.of(proof(body, job));
        assertFalse(new ResidentSeatProgress(pending, next, observation, ResidentSeatProgress.Pose.UNKNOWN).accepted(authority, body, Optional.empty(), prepared.grant(), pending, Optional.of(SeatUse.Action.ENTER), 1002),
                "another carrier or unresolved pose is not positive standing evidence");
        var standing = new ResidentSeatProgress(pending, next, observation, ResidentSeatProgress.Pose.STANDING);
        var after = review(recovered, person, Optional.empty(), Optional.of(standing), false, 1002);
        assertEquals(Phase.RELEASING, after.jobs().get(PERSON).phase());
        assertEquals(SeatUse.Phase.RESERVED, after.jobs().get(PERSON).seat().orElseThrow().phase());
        assertTrue(after.jobs().get(PERSON).seat().orElseThrow().pendingBody().isEmpty());
        assertEquals(body, person.body(), "retiring an obsolete intent does not restore its old native pose");
        assertEquals(after, ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(after)));
    }

    @Test void displacementOfASettledSeatEndsRestWithoutWaitingForOrRestartingItsPause() {
        var vacant = authority(); var request = request(vacant, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        var authority = complete(vacant, request); var job = job(request, Purpose.LEISURE, Phase.PAUSING);
        var seated = job.seat().orElseThrow().changed(SeatUse.Action.ENTER, true, 1000); job = job.seat(seated, Phase.PAUSING, 1000);
        var state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state(job)));
        var body = inspect(live(), authority, SurfaceAnchor.at(2, 70, 1));
        var exited = seated.changed(SeatUse.Action.EXIT, true, 1001);
        var unknown = new ResidentSeatProgress(seated, exited, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.UNKNOWN);
        assertEquals(state, review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.of(unknown), false, 1001));
        var standing = new ResidentSeatProgress(seated, exited, Optional.of(proof(body, job)), ResidentSeatProgress.Pose.STANDING);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.of(standing), false, 1001);
        assertEquals(Phase.RELEASING, state.jobs().get(PERSON).phase());
        assertEquals(SeatUse.Phase.RESERVED, state.jobs().get(PERSON).seat().orElseThrow().phase());
        var release = state.jobs().get(PERSON).release().orElseThrow(); authority = complete(authority, release);
        state = review(state, person(authority, body, Optional.empty()), Optional.empty(), Optional.empty(), false, 1002);
        assertTrue(state.jobs().isEmpty()); assertEquals(1, state.cooldowns().get(PERSON).completedSequence());
        assertEquals(SurfaceAnchor.at(2, 70, 1), body.body().location().supportingSurface());
    }

    @Test void savedSeatedBodyExitsLocallyOnceAndTheReservationSurvivesTheSplitBetweenOwners() {
        var authority = authority(); var request = request(authority, BEHAVIOUR, ActorActivityKind.LEISURE, 1, ResidentAuthorityChange.Admission.VACANT);
        authority = complete(authority, request); var job = job(request, Purpose.LEISURE, Phase.PAUSING);
        var seated = job.seat().orElseThrow().changed(SeatUse.Action.ENTER, true, 1000); job = job.seat(seated, Phase.PAUSING, 1000); var state = state(job);
        var body = inspect(live(), authority, PLACE.contact()); var vacancy = new ActorBodyTravel.Vacancy(BODY_OWNER, ActorBodyTravel.Vacancy.Kind.FENCED_SAVED, 1, 1, 1);
        var contact = new ActorSeatExit(job.grant(), seated, vacancy, PLACE.contact(), PLACE.egress()); var running = body;
        assertThrows(IllegalArgumentException.class, () -> change(running, new ActorBodyOwnerEvent.SeatExited(contact)), "live custody cannot be replaced by COLD seat motion");
        var at = body.body().location(); body = change(body, new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(new ActorBodyId(PERSON, 1), at.body(), at.condition().health(), at.body(), at.condition().health(),
            Optional.of(request.successor()), Optional.empty(), Optional.empty())));
        body = change(body, new ActorBodyOwnerEvent.SeatExited(contact));
        assertEquals(SeatUse.Phase.SEATED, state.jobs().get(PERSON).seat().orElseThrow().phase(), "body receipt alone must not free the reservation");
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        state = review(state, person(authority, body, Optional.of(vacancy)), Optional.empty(), Optional.of(new ResidentSeatProgress(seated, seated.changed(SeatUse.Action.EXIT, true, 1001), Optional.empty(),
            ResidentSeatProgress.Pose.UNKNOWN)), false, 1001);
        assertEquals(Phase.RELEASING, state.jobs().get(PERSON).phase());
        var release = state.jobs().get(PERSON).release().orElseThrow(); authority = complete(authority, release);
        state = review(state, person(authority, body, Optional.of(vacancy)), Optional.empty(), Optional.empty(), false, 1002);
        assertTrue(state.jobs().isEmpty()); assertEquals(1, state.cooldowns().get(PERSON).completedSequence());
    }
    @Test void safetyKeepsItsAdmittedContinuationWhileRoutesWaitAndRevalidatesTheThreatBeforeRetargeting() {
        var authority = authority(); var work = request(authority, HOUSE, ActorActivityKind.PRODUCTION, 1, ResidentAuthorityChange.Admission.VACANT); authority = complete(authority, work);
        var acquire = request(authority, BEHAVIOUR, ActorActivityKind.SAFETY, 1, ResidentAuthorityChange.Admission.SUSPEND);
        var job = job(acquire, Purpose.SAFETY, Phase.ADMITTING); var state = state(job);
        var threat = new Threat(new CommandId("harm:1"), owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), 1, new ActorBodyId(PERSON, 1),
                new CombatTarget(CombatTarget.Kind.PLAYER, UUID.randomUUID(), "minecraft:overworld"), ORIGIN, Optional.of(SurfaceAnchor.at(2, 70, 0)), 1000, 1100);
        for (var source : List.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, new SubjectId("settlement:foreign-threat")),
                new CanonicalOwnerId(new WorldId("test:foreign-threat-world"), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME))) {
            var foreign = new Threat(threat.observation(), source, threat.sourceRevision(), threat.victim(), threat.target(),
                    threat.incident(), threat.visibleTarget(), threat.atTick(), threat.quietUntil());
            var before = state;
            assertThrows(IllegalArgumentException.class, () -> ResidentBehaviourReview.threat(before, foreign));
        }
        assertThrows(IllegalArgumentException.class, () -> new Threat(threat.observation(), BEHAVIOUR, 1, threat.victim(), threat.target(),
                threat.incident(), threat.visibleTarget(), threat.atTick(), threat.quietUntil()));
        state = ResidentBehaviourReview.threat(state, threat).orElseThrow().apply(state);
        state = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state));
        assertEquals(threat.source(), state.threats().get(PERSON).source());
        authority = complete(authority, acquire);
        var person = person(authority, body(), Optional.of(new ActorBodyTravel.Vacancy(BODY_OWNER, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0)));
        state = review(state, person, Optional.empty(), Optional.empty(), false, 1001);
        assertEquals(Phase.SELECTING, state.jobs().get(PERSON).phase()); assertEquals(work.successor(), authority.continuations().getFirst().execution());
        assertEquals(state, review(state, person, Optional.empty(), Optional.empty(), false, 1050), "route wait retains the same grant and origin rather than rejecting/reacquiring");
        assertEquals(state, review(state, person, Optional.of(SurfaceAnchor.at(4, 70, 0)), Optional.empty(), false, 1051), "an old prepared destination towards the threat is not adopted");
        state = review(state, person, Optional.of(SurfaceAnchor.at(-16, 70, 0)), Optional.empty(), false, 1052);
        assertEquals(Phase.WALKING, state.jobs().get(PERSON).phase());
        assertTrue(ResidentBehaviourReview.threat(state, threat).isEmpty(), "republication of the same harm cannot extend quiet time forever");
        assertEquals(1, authority.generation() - work.successor().generation());
        state = review(state, person, Optional.empty(), Optional.empty(), false, 1101);
        assertEquals(Phase.RELEASING, state.jobs().get(PERSON).phase(), "last known threat position cannot keep a blocked civilian in safety forever after quiet");
        var vacant = authority();
        var offered = job(request(vacant, BEHAVIOUR, ActorActivityKind.SAFETY, 1, ResidentAuthorityChange.Admission.VACANT), Purpose.SAFETY, Phase.ADMITTING);
        var idle = new ResidentBehaviourState(BEHAVIOUR, 0, Set.of(PERSON), Map.of(), Map.of(PERSON, threat), Map.of(), 0);
        var available = person(vacant, body(), Optional.empty());
        var timely = new ResidentBehaviourReview.Input(available, Optional.of(offered), Optional.empty(), false, Optional.empty(), Optional.empty(), Set.of(), 1099);
        assertTrue(ResidentBehaviourReview.review(idle, ROUTINES, EvasionRules.initial(), timely).orElseThrow().apply(idle).jobs().containsKey(PERSON));
        var late = new ResidentBehaviourReview.Input(available, Optional.of(offered), Optional.empty(), false, Optional.empty(), Optional.empty(), Set.of(), 1101);
        assertTrue(ResidentBehaviourReview.review(idle, ROUTINES, EvasionRules.initial(), late).map(change -> change.apply(idle)).orElse(idle).jobs().isEmpty(),
                "a late prepared offer cannot acquire safety after its exact threat expires");
    }
    @Test void civilianCanCommitAnAwayStepBeforeTheShelterRouteAndResumesSelectingAfterItEnds() {
        var authority = authority();
        var acquire = request(authority, BEHAVIOUR, ActorActivityKind.SAFETY, 1, ResidentAuthorityChange.Admission.VACANT);
        authority = complete(authority, acquire);
        var person = person(authority, body(), Optional.empty());
        var rules = EvasionRules.initial();
        var state = state(job(acquire, Purpose.SAFETY, Phase.SELECTING));
        var east = SurfaceAnchor.at(ORIGIN.x() + 1, ORIGIN.y(), ORIGIN.z());
        var west = SurfaceAnchor.at(ORIGIN.x() - 1, ORIGIN.y() - 1, ORIGIN.z());
        var threat = new Threat(new CommandId("harm:local-step"), owner(CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME),
                1, new ActorBodyId(PERSON, 1), new CombatTarget(CombatTarget.Kind.PLAYER, UUID.randomUUID(), "minecraft:overworld"),
                ORIGIN, Optional.of(east), 1000, 1100);
        state = ResidentBehaviourReview.threat(state, threat).orElseThrow().apply(state);
        var towards = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof.from(List.of(ORIGIN, east));
        var away = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPathProof.from(List.of(ORIGIN, west));
        var reject = new ResidentBehaviourReview.Input(person, Optional.empty(), Optional.empty(), false, Optional.empty(),
                Optional.empty(), Set.of(), 1001, Optional.empty(), Optional.of(towards));
        assertTrue(ResidentBehaviourReview.review(state, ROUTINES, rules, reject).isEmpty());
        var move = new ResidentBehaviourReview.Input(person, Optional.empty(), Optional.empty(), false, Optional.empty(),
                Optional.empty(), Set.of(), 1001, Optional.empty(), Optional.of(away));
        var movedThreat = new Threat(new CommandId("harm:updated-target"), threat.source(), 2, threat.victim(), threat.target(), ORIGIN,
                Optional.of(west), 1001, 1101);
        var changedThreat = ResidentBehaviourReview.threat(state, movedThreat).orElseThrow().apply(state);
        changedThreat = ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(changedThreat));
        assertTrue(ResidentBehaviourReview.review(changedThreat, ROUTINES, rules, move).isEmpty(),
                "a previously safe prepared route must not advance into the newly observed attacker");
        state = ResidentBehaviourReview.review(state, ROUTINES, rules, move).orElseThrow().apply(state);
        assertEquals(Phase.ESCAPING, state.jobs().get(PERSON).phase());
        assertEquals(west, state.jobs().get(PERSON).target());
        assertEquals(acquire.successor(), state.jobs().get(PERSON).admission().successor());
        assertEquals(state, ResidentBehaviourCodec.snapshot(ResidentBehaviourCodec.snapshot(state)));
        state = review(state, person, Optional.empty(), Optional.empty(), false, 1001 + 3L * rules.reviewTicks());
        assertEquals(Phase.SELECTING, state.jobs().get(PERSON).phase());
        assertTrue(ResidentBehaviourReview.review(state, ROUTINES, rules, move).isEmpty(),
                "an expired local leg must not be reissued while selecting shelter");
    }

}
