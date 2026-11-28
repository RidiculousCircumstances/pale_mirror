package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3IndependentStoredBodyTest {
    @Test void returningBytesCannotRenewAbsenceUntilTheirExactIncarnationIsFenced() {
        var actor = new SubjectId("resident:return"); var world = new WorldId("test:stored-return");
        var live = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(world, actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1);
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        assertTrue(ledger.registerFirstAdmission(FrontierV3ActorFirstAdmission.neverCreated(
                new FrontierV3ActorFirstAdmission.Identity(actor, live.kind(), live.entityId()))));
        var binding = FrontierV3ActorOwnerBinding.body(live);
        assertTrue(ledger.beginFirstAdmission(binding));
        assertTrue(ledger.acknowledgeFirstAdmission(ledger.firstAdmission(actor).orElseThrow(), binding));
        long residence = ledger.beginBodyResidence(live);
        var position = BodyPosition.above(SurfaceAnchor.at(2, 63, 4));
        var receipt = new FrontierV3ActorBodyDeparture(live.inactiveCarrier(), residence,
                new SceneMemberPosition(actor, position, FixedScalar.whole(20)), position, FixedScalar.whole(20), Optional.empty(), Optional.empty(), Optional.empty());
        assertTrue(ledger.recordBodyDeparture(receipt));
        assertTrue(ledger.confirmSavedBodyDeparture(receipt));
        assertTrue(ledger.markBodyReturnRead(receipt));
        assertFalse(ledger.savedBodyDeparture(receipt));
        assertFalse(ledger.confirmFencedReturnDiscarded(receipt), "returning data alone is not fenced absence");
        assertTrue(ledger.returnRead(actor), "failed proof cannot consume the return fence");
        assertTrue(ledger.fence(receipt.identity(), 1, 0));
        assertTrue(ledger.confirmFencedReturnDiscarded(receipt));
        assertTrue(ledger.savedBodyDeparture(receipt));
        assertFalse(ledger.returnRead(actor));
        assertFalse(ledger.confirmFencedReturnDiscarded(receipt), "a duplicate callback cannot renew a later read");
    }
    @Test void ownedPublicationNeedsItsExactSavedIncarnationAndCannotRestampAnExistingDeparture() {
        var actor = new SubjectId("resident:independent"); var world = new WorldId("test:stored-body");
        var id = new ActorBodyId(actor, 1);
        var state = new ActorBodyState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(SurfaceAnchor.at(2, 63, 4), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()).prepare(id).running(id);
        var first = new ActorExecutionId(actor, ActorActivityKind.GUARD, new SubjectId("guard:test"), 1);
        var access = new FrontierV3StoredBodyDeparture.Access(new ActorBodyOwnerState(state, Optional.empty()), Optional.of(first));
        var hand = new FrontierV3ActorBodyDeparture.HandStack("minecraft:iron_sword", 1, Optional.of(new SubjectId("item:test")));
        var saved = new FrontierV3StoredBodyImage(ActorBodyId.entityId(world, actor), "minecraft:villager", actor.value(),
                "RESIDENT", "ACTOR_BODY", "LIVE_BODY", 0, 1, 3, state.location().body(), state.location().condition().health(), Optional.empty(), Optional.of(hand));
        var receipt = FrontierV3StoredBodyDeparture.from(access, id, saved).orElseThrow();
        assertEquals(Optional.of(hand), receipt.mainhand());
        assertEquals(Optional.of(first), receipt.executionAtCapture());
        assertTrue(FrontierV3StoredBodyDeparture.from(access, new ActorBodyId(actor, 2), saved).isEmpty(), "old disk bytes cannot prove a successor body");
        assertTrue(FrontierV3StoredBodyDeparture.from(access, new ActorBodyId(new SubjectId("resident:foreign"), 1), saved).isEmpty());
        var successor = new ActorExecutionId(actor, ActorActivityKind.PRESENCE, actor, 2);
        var next = new FrontierV3StoredBodyDeparture.Access(new ActorBodyOwnerState(state, Optional.empty()), Optional.of(successor));
        assertEquals(receipt, FrontierV3StoredBodyDeparture.forConfirmation(next, id, saved, Optional.of(receipt)).orElseThrow(),
                "positive disk proof confirms the captured departure, not a later activity");
        var unloaded=receipt.unload(next.owner());
        assertEquals(Optional.of(first),unloaded.expectedExecution(),"a new activity cannot restamp the captured physical departure");
        var retired = state.unloaded(unloaded,new WorldBounds(-10,-10,30,30));
        assertTrue(retired.recovery().current().isEmpty(),"a later task cannot pin an already saved body");
        assertTrue(FrontierV3BodyVacancy.retiredForHandoff(new ActorBodyOwnerState(retired, Optional.empty())),
                "canonical retirement closes the previous physical execution even if the next activity cannot yet travel COLD");
        assertFalse(FrontierV3BodyVacancy.retiredForHandoff(access.owner()));
        var prepared = retired.prepare(new ActorBodyId(actor, 2));
        assertFalse(FrontierV3BodyVacancy.retiredForHandoff(new ActorBodyOwnerState(prepared, Optional.empty())),
                "a superseding prepared incarnation still has its own physical effect fence");
        var wrong=state.inspected(new ActorBodyInspected(id,ActorBodyInspected.Source.INDEXED_LIVING,state.location().body(),state.location().condition().health(),
                new BodyPosition(3,64,4),state.location().condition().health(),Optional.of(successor),Optional.empty(),Optional.empty()),new WorldBounds(-10,-10,30,30));
        assertThrows(IllegalArgumentException.class,()->receipt.unload(new ActorBodyOwnerState(wrong,Optional.empty())),"changed task does not excuse a changed physical body");

        assertFalse(FrontierV3StoredBodyDeparture.retired(state, 3, saved), "an older-looking row without retirement remains a live duplicate");
        var successorBody = state.unloaded(receipt.unload(access.owner()), new WorldBounds(-10,-10,30,30))
                .prepare(new ActorBodyId(actor, 2)).running(new ActorBodyId(actor, 2));
        assertTrue(FrontierV3StoredBodyDeparture.retired(successorBody, 3, saved), "a saved predecessor cannot pin a later physical lifetime");
        assertFalse(FrontierV3StoredBodyDeparture.retired(successorBody, 2, saved), "an unknown native residence is not obsolete evidence");
        for (long epoch : List.of(2L, 3L)) {
            var currentOrFuture = new FrontierV3StoredBodyImage(saved.id(), saved.type(), saved.actor(), saved.kind(), saved.owner(), saved.representation(),
                    saved.revision(), epoch, saved.residenceGeneration(), saved.body(), saved.health(), saved.offhand(), saved.mainhand());
            assertFalse(FrontierV3StoredBodyDeparture.retired(successorBody, 3, currentOrFuture), "duplicate current or future bodies remain conflicts");
        }
        var foreign = new FrontierV3StoredBodyImage(saved.id(), saved.type(), "resident:foreign", saved.kind(), saved.owner(), saved.representation(),
                saved.revision(), saved.epoch(), saved.residenceGeneration(), saved.body(), saved.health(), saved.offhand(), saved.mainhand());
        assertFalse(FrontierV3StoredBodyDeparture.retired(successorBody, 3, foreign), "UUID reuse cannot borrow another actor's retirement");
    }
}
