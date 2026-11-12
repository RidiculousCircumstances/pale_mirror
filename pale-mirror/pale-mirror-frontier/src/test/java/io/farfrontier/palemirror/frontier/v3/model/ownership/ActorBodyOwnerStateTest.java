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
        assertEquals(FencedRecoveryPhase.RUNNING, state.body().require(BODY).phase());
    }
    @Test void deathRetainsExactPublicationSourceAndLateLivingObservationCannotResurrectIt() {
        var state = running(); var at = state.body().location();
        var death = event(state, new ActorBodyOwnerEvent.Observed(new ActorBodyDied(BODY, at.body(), at.condition().health(),
                Optional.empty(), Optional.empty(), "test-fatality")));
        var dead = ActorBodyOwnerCodec.snapshot(ActorBodyOwnerCodec.snapshot(state.apply(death, BOUNDS)));
        assertEquals(death, dead.lastAccepted().orElseThrow());
        assertEquals(ActorLifeStatus.DEAD, dead.body().location().condition().status());
        assertTrue(dead.body().recovery().current().isEmpty());
        assertEquals(1L, dead.body().recovery().tombstones().get(ActorBodyId.recoveryBindingId(PERSON)).retiredEpoch());
        var late = event(dead, new ActorBodyOwnerEvent.Observed(inspection(state, BODY, at.body())));
        assertThrows(IllegalArgumentException.class, () -> dead.apply(late, BOUNDS));
        assertThrows(IllegalArgumentException.class, () -> dead.apply(event(dead, new ActorBodyOwnerEvent.Prepared(new ActorBodyId(PERSON, 2))), BOUNDS));
        assertSame(dead, dead.apply(death, BOUNDS));
    }
    @Test void truncatedOversizedAndOldFormatStorageFailsBeforeRecovery() {
        var bytes = ActorBodyOwnerCodec.snapshot(running());
        assertThrows(java.io.UncheckedIOException.class, () -> ActorBodyOwnerCodec.snapshot(Arrays.copyOf(bytes, bytes.length - 1)));
        bytes[0] = 0;
        assertThrows(java.io.UncheckedIOException.class, () -> ActorBodyOwnerCodec.snapshot(bytes));
        assertThrows(IllegalArgumentException.class, () -> ActorBodyOwnerCodec.event(new byte[32 * 1024 + 1]));
        var event = ActorBodyOwnerCodec.event(event(fresh(), new ActorBodyOwnerEvent.Prepared(BODY)));
        assertThrows(java.io.UncheckedIOException.class, () -> ActorBodyOwnerCodec.event(Arrays.copyOf(event, event.length + 1)));
    }
}
