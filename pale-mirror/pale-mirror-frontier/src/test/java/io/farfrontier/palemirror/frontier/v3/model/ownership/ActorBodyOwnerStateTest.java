package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorBodyOwnerStateTest {
    private static final SubjectId PERSON = new SubjectId("test:person");
    private static final CanonicalOwnerId OWNER = new CanonicalOwnerId(new WorldId("test:world"), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, PERSON);
    private static final WorldBounds BOUNDS = new WorldBounds(-20, -20, 40, 40);
    private static final ActorBodyId BODY = new ActorBodyId(PERSON, 1);
    private static ActorBodyOwnerState fresh() {
        return new ActorBodyOwnerState(new ActorBodyState(OWNER, ActorLocation.standingOn(SurfaceAnchor.at(0, 73, 0),
                ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
    }
    private static ActorBodyOwnerEvent event(ActorBodyOwnerState state, ActorBodyOwnerEvent.Change change) {
        return new ActorBodyOwnerEvent(OWNER, UUID.randomUUID(), state.sequence(), change);
    }
    private static ActorBodyOwnerState running() {
        var state = fresh(); state = state.apply(event(state, new ActorBodyOwnerEvent.Prepared(BODY)), BOUNDS);
        var at = state.body().location();
        return state.apply(event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(BODY, at.body(), at.condition().health(),
                at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), BOUNDS);
    }
    private static ActorBodyInspected inspection(ActorBodyOwnerState state, ActorBodyId body, BodyPosition to) {
        var at = state.body().location();
        return new ActorBodyInspected(body, ActorBodyInspected.Source.INDEXED_LIVING, at.body(), at.condition().health(), to,
                at.condition().health(), Optional.empty(), Optional.empty(), Optional.empty());
    }
    @Test void coldRecoveryRequiresItsLivingPreimageAndActualVacancyAndRetainsAnExactRetryReceipt() {
        var before = fresh(); var location = before.body().location();
        before = new ActorBodyOwnerState(new ActorBodyState(OWNER, location.withObserved(location.body(), new ActorCondition(ActorLifeStatus.ALIVE, FixedScalar.whole(8))), before.body().recovery()), Optional.empty());
        var clinic = new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.CLINICAL, new SubjectId("settlement:test"));
        var recovery = new VitalityRecovery(clinic, OWNER, new CommandId("test:recovery"), FixedScalar.whole(8), FixedScalar.whole(9), FixedScalar.whole(20), 200);
        var vacancy = new ActorBodyTravel.Vacancy(OWNER, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var change = event(before, new ActorBodyOwnerEvent.ColdRecovered(recovery, vacancy));
        var after = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(before.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(change)), BOUNDS)));
        assertEquals(FixedScalar.whole(9), after.body().location().condition().health()); assertSame(after, after.apply(change, BOUNDS));
        var stale = new ActorBodyOwnerEvent(OWNER, UUID.randomUUID(), after.sequence(), change.change());
        assertThrows(IllegalArgumentException.class, () -> after.apply(stale, BOUNDS));
        var live = running();
        assertThrows(IllegalArgumentException.class, () -> live.apply(event(live, new ActorBodyOwnerEvent.ColdRecovered(recovery, vacancy)), BOUNDS), "COLD recovery cannot mutate a current native incarnation");
        var dead = new ActorBodyOwnerState(new ActorBodyState(OWNER, location.deadAt(location.body()), FencedRecoveryState.empty()), Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> dead.apply(event(dead, new ActorBodyOwnerEvent.ColdRecovered(recovery, vacancy)), BOUNDS), "recovery cannot resurrect a dead body");
        assertThrows(IllegalArgumentException.class, () -> new VitalityRecovery(clinic, OWNER, new CommandId("test:overheal"), FixedScalar.whole(8), FixedScalar.whole(21), FixedScalar.whole(20), 200));
    }
    @Test void cancellingUnstartedBirthFencesLatePresenceWithoutInventingASavedDeparture() throws Exception {
        var before=fresh();before=before.apply(event(before,new ActorBodyOwnerEvent.Prepared(BODY)),BOUNDS);
        var cancelled=event(before,new ActorBodyOwnerEvent.PreparationCancelled(BODY));
        var after=ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(before.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(cancelled)),BOUNDS)));
        assertTrue(after.body().recovery().current().isEmpty());assertTrue(after.body().recovery().tombstones().isEmpty());
        assertEquals(2,after.body().recovery().nextEpoch(ActorBodyId.recoveryBindingId(PERSON)));
        new ActorBodyTravel.Vacancy(OWNER,ActorBodyTravel.Vacancy.Kind.NEVER_CREATED,0,0,0).require(after.body());
        var at=after.body().location();
        var late=event(after,new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(BODY,at.body(),at.condition().health(),at.body(),at.condition().health(),Optional.empty(),Optional.empty())));
        assertThrows(IllegalArgumentException.class,()->after.apply(late,BOUNDS));
        assertThrows(IllegalArgumentException.class,()->after.apply(event(after,new ActorBodyOwnerEvent.Prepared(BODY)),BOUNDS));
        var live=running();assertThrows(IllegalArgumentException.class,()->live.apply(event(live,new ActorBodyOwnerEvent.PreparationCancelled(BODY)),BOUNDS));
        var current=ActorBodyOwnerCodec.snapshot(after);
        var expanded=new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(current)).readAllBytes();expanded[0]=2;
        var bytes=new java.io.ByteArrayOutputStream();try(var compressed=new java.util.zip.DeflaterOutputStream(bytes)){compressed.write(expanded);}
        assertThrows(java.io.UncheckedIOException.class,()->ActorBodyOwnerCodec.snapshot(bytes.toByteArray()),"old schema requires a fresh world");
    }
    @Test void cancellingAReconstructionPreservesTheLastActualSavedBodyAndSkipsOnlyItsUnusedEpoch() {
        var state=running();var at=state.body().location();
        state=state.apply(event(state,new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(BODY,at.body(),at.condition().health(),
                at.body(),at.condition().health(),Optional.empty(),Optional.empty(),Optional.empty()))),BOUNDS);
        var saved=state.body().recovery().tombstones();var next=new ActorBodyId(PERSON,2);
        state=state.apply(event(state,new ActorBodyOwnerEvent.Prepared(next)),BOUNDS);
        var cancelled=event(state,new ActorBodyOwnerEvent.PreparationCancelled(next));
        var after=ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state.apply(cancelled,BOUNDS)));
        assertEquals(saved,after.body().recovery().tombstones());
        assertEquals(3,after.body().recovery().nextEpoch(ActorBodyId.recoveryBindingId(PERSON)));
        new ActorBodyTravel.Vacancy(OWNER,ActorBodyTravel.Vacancy.Kind.FENCED_SAVED,1,1,1).require(after.body());
    }
    @Test void exactRetrySurvivesSnapshotButCannotRebaseOrReuseItsIdentity() {
        var state = running(); var move = event(state, new ActorBodyOwnerEvent.Observed(inspection(state, BODY, new BodyPosition(1, 76, 1))));
        var after = state.apply(move, BOUNDS);
        var restored = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(after));
        assertEquals(after, restored);
        assertSame(restored, restored.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(move)), BOUNDS));
        var mutated = new ActorBodyOwnerEvent(OWNER, move.operation(), restored.sequence(),
                new ActorBodyOwnerEvent.Observed(inspection(restored, BODY, new BodyPosition(2, 76, 1))));
        assertThrows(IllegalArgumentException.class, () -> restored.apply(mutated, BOUNDS));
        var delayed = event(state, new ActorBodyOwnerEvent.Observed(inspection(state, BODY, new BodyPosition(0, 74, 2))));
        assertThrows(IllegalArgumentException.class, () -> restored.apply(delayed, BOUNDS));
    }
    @Test void foreignEpochAndOffWorldObservationsCannotGrantBodyAuthority() {
        var state = running();
        var stale = event(state, new ActorBodyOwnerEvent.Observed(inspection(state, new ActorBodyId(PERSON, 2), new BodyPosition(1, 74, 0))));
        assertThrows(IllegalArgumentException.class, () -> state.apply(stale, BOUNDS));
        var outside = event(state, new ActorBodyOwnerEvent.Observed(inspection(state, BODY, new BodyPosition(20, 74, 0))));
        assertThrows(IllegalArgumentException.class, () -> state.apply(outside, BOUNDS));
        var other = new CanonicalOwnerId(new WorldId("test:other-world"), OWNER.kind(), PERSON);
        var foreign = new ActorBodyOwnerEvent(other, UUID.randomUUID(), state.sequence(), new ActorBodyOwnerEvent.Prepared(BODY));
        assertThrows(IllegalArgumentException.class, () -> state.apply(foreign, BOUNDS));
        var prepared = fresh().apply(event(fresh(), new ActorBodyOwnerEvent.Prepared(BODY)), BOUNDS);
        var uncreatedInspection = event(prepared, new ActorBodyOwnerEvent.Observed(inspection(prepared, BODY, prepared.body().location().body())));
        assertThrows(IllegalArgumentException.class, () -> prepared.apply(uncreatedInspection, BOUNDS), "inspection cannot substitute for positive body admission");
        assertEquals(FencedRecoveryPhase.RUNNING, state.body().require(BODY).phase());
    }
    @Test void deathRetainsExactPublicationSourceAndLateLivingObservationCannotResurrectIt() {
        var state = running(); var at = state.body().location();
        for (var invalid : List.of(
                new ActorBodyDied(new ActorBodyId(PERSON, 2), at.body(), at.condition().health(), Optional.empty(), Optional.empty(), "test:foreign-epoch"),
                new ActorBodyDied(BODY, at.body().offset(1, 0, 0), at.condition().health(), Optional.empty(), Optional.empty(), "test:stale-position"),
                new ActorBodyDied(BODY, at.body(), FixedScalar.whole(7), Optional.empty(), Optional.empty(), "test:stale-health"))) {
            var rejected = event(state, new ActorBodyOwnerEvent.Observed(invalid));
            assertThrows(IllegalArgumentException.class, () -> state.apply(rejected, BOUNDS));
            assertEquals(FencedRecoveryPhase.RUNNING, state.body().require(BODY).phase());
            assertEquals(ActorLifeStatus.ALIVE, state.body().location().condition().status());
        }
        var prepared = fresh().apply(event(fresh(), new ActorBodyOwnerEvent.Prepared(BODY)), BOUNDS);
        var uncreatedDeath = event(prepared, new ActorBodyOwnerEvent.Observed(new ActorBodyDied(BODY, prepared.body().location().body(),
                prepared.body().location().condition().health(), Optional.empty(), Optional.empty(), "test:uncreated")));
        assertThrows(IllegalArgumentException.class, () -> prepared.apply(uncreatedDeath, BOUNDS));
        var death = event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyDied(BODY, at.body(), at.condition().health(),
                Optional.empty(), Optional.empty(), "test-fatality")));
        assertTrue(state.retainsSupport(at.contact().support().support(), 100));
        var dead = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state.apply(death, BOUNDS)));
        assertFalse(dead.retainsSupport(at.contact().support().support(), 100), "terminal virtual death must not pin a departed body's old support forever");
        assertEquals(death, dead.lastAccepted().orElseThrow());
        assertEquals(ActorLifeStatus.DEAD, dead.body().location().condition().status());
        assertTrue(dead.body().recovery().current().isEmpty());
        assertEquals(1L, dead.body().recovery().tombstones().get(ActorBodyId.recoveryBindingId(PERSON)).retiredEpoch());
        var late = event(dead, new ActorBodyOwnerEvent.Observed(inspection(state, BODY, at.body())));
        assertThrows(IllegalArgumentException.class, () -> dead.apply(late, BOUNDS));
        assertThrows(IllegalArgumentException.class, () -> dead.apply(event(dead, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(PERSON, 2))), BOUNDS));
        assertSame(dead, dead.apply(death, BOUNDS));
    }
    @Test void savedFractionalCheckpointKeepsAmbiguityUntilItsExactUnloadAndSurvivesRecovery() {
        var live = running(); var original = live.body();
        var uncertain = original.recovery().ambiguous(ActorBodyId.recoveryBindingId(PERSON), BODY.physicalEpoch(),
                "test:needs-saved-inspection", FencedRecoveryDisposition.INSPECT);
        var state = new ActorBodyOwnerState(new ActorBodyState(OWNER, original.location(), uncertain), live.lastAccepted());
        var at = state.body().location(); var actual = at.body().offset(1, 0, 0);
        var pose = Optional.of(new ActorDeparturePose(BODY, new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(
                actual.supportingSurface(), actual.x() + .925, actual.y(), actual.z() + .5)));
        var checkpoint = event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(BODY, ActorBodyInspected.Source.SAVED_DEPARTURE,
                at.body(), at.condition().health(), actual, FixedScalar.whole(7), Optional.empty(), Optional.empty(), pose)));
        var saved = state.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(checkpoint)), BOUNDS);
        saved = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(saved));
        assertEquals(FencedRecoveryPhase.AMBIGUOUS, saved.body().require(BODY).phase());
        assertEquals(actual, saved.body().location().body()); assertEquals(pose, saved.body().location().departurePose());
        assertEquals(FixedScalar.whole(7), saved.body().location().condition().health());
        var stale = event(saved, new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(BODY, actual, FixedScalar.whole(7), actual,
                FixedScalar.whole(7), Optional.empty(), Optional.empty(), pose)));
        var recovered = saved; assertThrows(IllegalArgumentException.class, () -> recovered.apply(stale, BOUNDS));
        var unload = event(saved, new ActorBodyOwnerEvent.Observed(new ActorBodyUnloaded(BODY, actual, FixedScalar.whole(7), actual,
                FixedScalar.whole(7), Optional.empty(), pose, pose)));
        var absent = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(saved.apply(ActorBodyOwnerCodec.event(ActorBodyOwnerCodec.event(unload)), BOUNDS)));
        assertTrue(absent.body().recovery().current().isEmpty()); assertEquals(saved.body().location(), absent.body().location());
        assertEquals(1, absent.body().recovery().tombstones().get(ActorBodyId.recoveryBindingId(PERSON)).retiredEpoch());
        assertSame(absent, absent.apply(unload, BOUNDS));
    }
    @Test void truncatedOversizedAndOldFormatStorageFailsBeforeRecovery() {
        var bytes = ActorBodyOwnerCodec.snapshot(running());
        assertThrows(java.io.UncheckedIOException.class, () -> ActorBodyOwnerCodec.snapshot(Arrays.copyOf(bytes, bytes.length - 1)));
        bytes[0] = 0;
        assertThrows(java.io.UncheckedIOException.class, () -> ActorBodyOwnerCodec.snapshot(bytes));
        assertThrows(IllegalArgumentException.class, () -> ActorBodyOwnerCodec.event(new byte[512 * 1024 + 1]));
        var event = ActorBodyOwnerCodec.event(event(fresh(), new ActorBodyOwnerEvent.Prepared(BODY)));
        assertThrows(java.io.UncheckedIOException.class, () -> ActorBodyOwnerCodec.event(Arrays.copyOf(event, event.length + 1)));
    }
}
