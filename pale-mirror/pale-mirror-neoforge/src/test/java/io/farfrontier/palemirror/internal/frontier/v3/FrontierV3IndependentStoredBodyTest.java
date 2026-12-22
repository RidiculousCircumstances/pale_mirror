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
    @Test void contradictoryBodyDepartureSurvivesRecoveryAndBlocksCustodyWithoutOverwritingTheFirstReceipt() {
        var actor = new SubjectId("resident:departure-conflict"); var world = new WorldId("test:departure-conflict");
        var live = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(world, actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1);
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        FrontierV3ActorAdoptionFixture.establishPhysicalHistory(ledger, live);
        long residence = ledger.beginBodyResidence(live); var position = BodyPosition.above(SurfaceAnchor.at(2, 63, 4));
        var first = new FrontierV3ActorBodyDeparture(live.inactiveCarrier(), residence,
                new SceneMemberPosition(actor, position, FixedScalar.whole(20)), position, FixedScalar.whole(20), Optional.empty(), Optional.empty(), Optional.empty());
        assertTrue(ledger.recordBodyDeparture(first));
        assertTrue(ledger.fence(first.identity(), 1, 0));
        var failure = new IllegalStateException("saved marker publication failed");
        assertSame(failure, assertThrows(IllegalStateException.class, () -> ledger.publishSavedDepartures(List.of(first), () -> { throw failure; })));
        assertFalse(ledger.savedBodyDeparture(first), "failed publication must roll back the new in-memory saved permission");
        var writes = new java.util.concurrent.atomic.AtomicInteger();
        ledger.publishSavedDepartures(List.of(first), writes::incrementAndGet);
        ledger.publishSavedDepartures(List.of(first), writes::incrementAndGet);
        assertEquals(1, writes.get(), "the same saved receipt does not write another publication");
        assertTrue(ledger.retainedSavedBodyCustody(first));
        assertTrue(ledger.recordBodyDeparture(first));
        var changed = new FrontierV3ActorBodyDeparture(first.identity(), residence,
                new SceneMemberPosition(actor, position, FixedScalar.whole(19)), position, first.canonicalHealth(), Optional.empty(), Optional.empty(), Optional.empty());
        assertFalse(ledger.recordBodyDeparture(changed));
        var encoded = ledger.save(new net.minecraft.nbt.CompoundTag(), null);
        var recovered = FrontierV3AmbientCarrierLedger.load(encoded, null);
        assertEquals(first, recovered.bodyDeparture(actor).orElseThrow());
        assertTrue(recovered.hasDepartureConflict(actor));
        assertFalse(recovered.savedBodyDeparture(first));
        assertFalse(recovered.retainedSavedBodyCustody(first));
        assertFalse(recovered.resumeBodyDeparture(first));
        assertFalse(recovered.adopt(FrontierV3ActorOwnerBinding.body(live.liveBody(live.owner(), 0, 2))));
        var duplicate = encoded.copy(); var conflicts = duplicate.getList("bodyDepartureConflicts", net.minecraft.nbt.Tag.TAG_COMPOUND);
        conflicts.add(conflicts.getCompound(0).copy());
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(duplicate, null));
        var orphan = encoded.copy(); orphan.getList("bodyDepartures", net.minecraft.nbt.Tag.TAG_COMPOUND).clear();
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(orphan, null));
        var oldFormat = encoded.copy(); oldFormat.putInt("format", 12);
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(oldFormat, null));
        for (var field : List.of("observedY", "canonicalHealth")) {
            var incomplete = first.save(); incomplete.remove(field);
            assertThrows(IllegalStateException.class, () -> FrontierV3ActorBodyDeparture.load(incomplete));
        }
    }

    @Test void refusedReconstructionRestoresSavedColdCustodyWithoutReusingItsResidence() {
        var actor = new SubjectId("resident:cancelled-reconstruction"); var world = new WorldId("test:reconstruction");
        var live = new FrontierV3ActorCarrierComposition.Declaration(actor, ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(world, actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0, 1);
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        FrontierV3ActorAdoptionFixture.establishPhysicalHistory(ledger, live);
        long firstResidence = ledger.beginBodyResidence(live);
        var position = BodyPosition.above(SurfaceAnchor.at(2, 63, 4));
        var receipt = new FrontierV3ActorBodyDeparture(live.inactiveCarrier(), firstResidence,
                new SceneMemberPosition(actor, position, FixedScalar.whole(20)), position,
                FixedScalar.whole(20), Optional.empty(), Optional.empty(), Optional.empty());
        assertTrue(ledger.recordBodyDeparture(receipt));
        assertTrue(ledger.fence(receipt.identity(), 1, 0));
        var next = FrontierV3ActorOwnerBinding.body(live.liveBody(live.owner(), 0, 2));
        assertFalse(ledger.adopt(next), "an unsaved predecessor cannot authorize reconstruction");
        assertTrue(ledger.confirmSavedBodyDeparture(receipt));
        assertTrue(ledger.adopt(next));
        long refusedResidence = ledger.beginBodyResidence(next.declaration());
        var restored = FrontierV3AmbientCarrierLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        var unused = restored.pendingAdoption(actor).orElseThrow();
        assertFalse(restored.retainedSavedBodyCustody(receipt), "pending insertion owns the handoff");
        assertTrue(restored.rejectUncreatedAdoption(unused));
        var cold = FrontierV3AmbientCarrierLedger.load(restored.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertTrue(cold.retainedSavedBodyCustody(receipt), "positive refusal must return complete COLD custody");
        assertFalse(cold.currentBodyResidence(actor, firstResidence), "old native callbacks stay fenced");
        assertEquals(refusedResidence, cold.bodyResidence(actor), "allocation must never roll back");
        assertFalse(cold.rejectUncreatedAdoption(unused), "a duplicate refusal cannot regrant custody");
        assertTrue(cold.markBodyReturnRead(receipt));
        assertFalse(cold.retainedSavedBodyCustody(receipt), "returning native bytes revoke COLD until actually discarded");
        cold = FrontierV3AmbientCarrierLedger.load(cold.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertTrue(cold.confirmFencedReturnDiscarded(receipt));
        assertTrue(cold.retainedSavedBodyCustody(receipt));
        var later = FrontierV3ActorOwnerBinding.body(live.liveBody(live.owner(), 0, 3));
        assertTrue(cold.adopt(later));
        assertTrue(cold.beginBodyResidence(later.declaration()) > refusedResidence);
        assertFalse(cold.retainedSavedBodyCustody(receipt), "a later attempt consumes restored custody once");
        assertFalse(cold.rejectUncreatedAdoption(unused), "old undo cannot cancel the later attempt");
    }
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
        var physical = new ActorBodyState(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor),
                ActorLocation.standingOn(position.supportingSurface(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty()).prepare(new ActorBodyId(actor, 1)).running(new ActorBodyId(actor, 1));
        var retired = physical.unloaded(receipt.unload(new ActorBodyOwnerState(physical, Optional.empty())),
                new WorldBounds(-10, -10, 30, 30));
        var prepared = retired.prepare(new ActorBodyId(actor, 2));
        var next = FrontierV3ActorOwnerBinding.body(live.liveBody(live.owner(), 0, 2));
        assertFalse(ledger.adopt(next), "the newly prepared body must wait for the returning replica");
        assertTrue(FrontierV3StoredBodyDeparture.permitsRetiredReturnRenewal(prepared, 1),
                "the canonical preparation cannot prevent the exact returning replica from renewing its receipt");
        assertTrue(ledger.confirmFencedReturnDiscarded(receipt));
        assertTrue(ledger.savedBodyDeparture(receipt));
        assertFalse(ledger.returnRead(actor));
        assertFalse(ledger.confirmFencedReturnDiscarded(receipt), "a duplicate callback cannot renew a later read");
        assertTrue(ledger.adopt(next), "the prepared body may now consume the restored custody exactly once");
        assertFalse(ledger.retainedSavedBodyCustody(receipt));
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
        assertTrue(FrontierV3StoredBodyDeparture.permitsRetiredReturnRenewal(retired, 1));
        assertTrue(FrontierV3StoredBodyDeparture.permitsRetiredReturnRenewal(prepared, 1),
                "an exactly fenced retired replica must renew its receipt even after the next body is prepared");
        assertFalse(FrontierV3StoredBodyDeparture.permitsRetiredReturnRenewal(prepared, 2),
                "the new prepared incarnation is not the retired predecessor");
        assertFalse(FrontierV3StoredBodyDeparture.permitsRetiredReturnRenewal(prepared.running(new ActorBodyId(actor, 2)), 1),
                "a running successor cannot reuse predecessor custody");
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
