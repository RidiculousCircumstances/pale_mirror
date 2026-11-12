package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ActorCarrierComposition.*;

/** Replaces owner-transfer chain tests: activities cannot transfer the body in the first place. */
class FrontierV3ActorBodyLifetimeTest {
    @Test void independentBirthFactsRecognizeOnlyTheirOwnLiveIncarnationBeforeNativeAccess() {
        var state = running(); var original = receipt(state).identity();
        var live = original.liveBody(Owner.ACTOR_BODY, 0L, original.epoch());
        var owned = ActorBodyAuthority.ownedState(state, live.actorId());
        assertTrue(FrontierV3ActorBodyController.recognizesDeclaration(owned, live));
        assertFalse(FrontierV3ActorBodyController.recognizesDeclaration(owned, original));
        var next = live.liveBody(Owner.ACTOR_BODY, 0L, live.epoch() + 1);
        assertFalse(FrontierV3ActorBodyController.recognizesDeclaration(owned, next));
        var foreign = new Declaration(new SubjectId("resident:foreign"), live.kind(), live.owner(),
                live.entityId(), live.representation(), live.authorityRevision(), live.epoch());
        var request = new FrontierV3ActorBodyController.BirthRequest(InventoryEntry.AMBIENT_BODY,
                FrontierV3ActorOwnerBinding.body(foreign), java.util.List.of(owned.location().body().supportingSurface()),
                new FrontierV3NavigationScope.ObservedWorld(state.bootstrap().bounds()),
                (level, support) -> fail("foreign request reached placement"), surface -> fail("foreign request reached permission"),
                body -> fail("foreign request reached presentation"));
        var facts = new FrontierV3ActorBirthFacts(owned, Optional.empty(),
                () -> fail("foreign request evaluated geometry"), body -> fail("foreign request reached resources"));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorBodyController.materialize(null, facts, request));
        var retired = ActorBodyAuthority.released(state, ActorBodyAuthority.current(state, live.actorId()));
        assertFalse(FrontierV3ActorBodyController.recognizesDeclaration(ActorBodyAuthority.ownedState(retired, live.actorId()), live));
        var death = new ActorBodyDied(ActorBodyAuthority.current(state, live.actorId()), owned.location().body(),
                owned.location().condition().health(), Optional.empty(), state.actorExecutions().actors().get(live.actorId()).current(), "test");
        var dead = ActorBodyAuthority.died(state, death, FrontierActorDeathConsequences.INSTANCE, 1L);
        assertFalse(FrontierV3ActorBodyController.recognizesDeclaration(dead, live),
                "a corpse must be rejected without asking a living-only extraction port for authority");
    }
    @Test void observedUnsavedBodyCanBeIndependentlyReprovedWithoutReplacingItsCapturedExecution() {
        var state = running(); var receipt = receipt(state); var actor = receipt.identity().actorId();
        var body = ActorBodyAuthority.current(state, actor); var ledger = ledger(receipt);
        assertTrue(ledger.recordBodyDeparture(receipt));
        assertTrue(FrontierV3BodyStoredRecovery.permitsStoredProof(state, ledger, actor), "a lost save callback must not suppress positive disk inspection forever");
        ledger = FrontierV3AmbientCarrierLedger.load(ledger.save(new CompoundTag(), null), null);
        assertTrue(FrontierV3BodyStoredRecovery.permitsStoredProof(state, ledger, actor));
        var declared = receipt.identity();
        var saved = new FrontierV3SceneDeparturePersistence.SavedBody(declared.entityId(), "minecraft:villager", actor.value(),
                declared.kind().name(), declared.owner().name(), "LIVE_BODY", 0L, declared.epoch(), receipt.residenceGeneration(),
                receipt.observed().body(), receipt.observed().health(), receipt.offhand(), receipt.mainhand());
        var successor = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        var changed = ActorExecutionComposition.LIFECYCLE.prepareBegin(state, successor, 50).commit(state, FrontierWorldStateUpdate.begin());
        assertEquals(receipt, FrontierV3ActorBodyController.storedDepartureForConfirmation(changed, body, saved, Optional.of(receipt)).orElseThrow(),
                "independent storage proof confirms the original physical receipt, never restamps it with the successor activity");
        var wrong = new FrontierV3SceneDeparturePersistence.SavedBody(declared.entityId(), "minecraft:villager", actor.value(),
                declared.kind().name(), declared.owner().name(), "LIVE_BODY", 0L, declared.epoch(), receipt.residenceGeneration(),
                receipt.observed().body().offset(1, 0, 0), receipt.observed().health(), receipt.offhand(), receipt.mainhand());
        assertTrue(FrontierV3ActorBodyController.storedDepartureForConfirmation(changed, body, wrong, Optional.of(receipt)).isEmpty());
        assertTrue(FrontierV3ActorBodyController.storedDepartureForConfirmation(changed,
                new ActorBodyId(actor, body.physicalEpoch() + 1), saved, Optional.of(receipt)).isEmpty());
        ledger.publishSavedDepartures(java.util.List.of(receipt), java.util.List.of(), java.util.List.of(), () -> {});
        assertFalse(FrontierV3BodyStoredRecovery.permitsStoredProof(changed, ledger, actor), "an already saved incarnation needs no duplicate scan");
        assertTrue(ledger.markBodyReturnRead(receipt));
        assertFalse(FrontierV3BodyStoredRecovery.permitsStoredProof(changed, ledger, actor), "native return reads still fence independent absence proof");
    }
    @Test void survivorObservationCannotTurnNonFiniteHealthIntoAZeroHealthSurvivor() {
        assertTrue(FrontierV3HealthObservation.survivor(Float.NaN).isEmpty());
        assertTrue(FrontierV3HealthObservation.survivor(Float.POSITIVE_INFINITY).isEmpty());
        assertTrue(FrontierV3HealthObservation.survivor(0.0F).isEmpty());
        assertTrue(FrontierV3HealthObservation.survivor(-1.0F).isEmpty());
        assertEquals(new FixedScalar(1), FrontierV3HealthObservation.survivor(Float.MIN_VALUE).orElseThrow());
        assertEquals(FixedScalar.whole(15), FrontierV3HealthObservation.survivor(15.0F).orElseThrow());
    }

    @Test void savedDependentInventoryCheckpointSurvivesBodyRetirementButNotSuccessor() {
        var state = running(); var receipt = receipt(state); var actor = receipt.identity().actorId();
        var ledger = ledger(receipt);
        assertTrue(ledger.recordBodyDeparture(receipt));
        assertFalse(ledger.savedBodyDeparture(receipt), "a retained identity is not native save evidence");
        assertTrue(ledger.confirmSavedBodyDeparture(receipt));
        var retired = ActorBodyAuthority.unloaded(state, new ActorBodyUnloaded(
                ActorBodyAuthority.current(state, actor), receipt.canonicalBody(), receipt.canonicalHealth(),
                receipt.observed().body(), receipt.observed().health(), receipt.executionAtCapture(), java.util.Optional.empty(), java.util.Optional.empty()));
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(retired));
        assertFalse(receipt.current(restored), "retired evidence cannot actuate or retire a body again");
        assertTrue(receipt.retainedForDependentCheckpoint(restored));
        assertTrue(ledger.savedBodyDeparture(receipt));
        var successor = ActorBodyAuthority.demand(restored, actor);
        assertFalse(receipt.retainedForDependentCheckpoint(successor), "a prepared successor also fences old cargo evidence");
        assertFalse(receipt.retainedForDependentCheckpoint(ActorBodyAuthority.running(successor,
                ActorBodyAuthority.current(successor, actor))));
        var foreign = new Declaration(actor, receipt.identity().kind(), receipt.identity().owner(),
                java.util.UUID.randomUUID(), receipt.identity().representation(), 0L, receipt.identity().epoch());
        var wrong = new FrontierV3ActorBodyDeparture(foreign, receipt.residenceGeneration(), receipt.observed(),
                receipt.canonicalBody(), receipt.canonicalHealth(), receipt.executionAtCapture(), Optional.empty(), Optional.empty());
        assertFalse(wrong.retainedForDependentCheckpoint(restored));
        assertTrue(ledger.markBodyReturnRead(receipt));
        assertFalse(ledger.savedBodyDeparture(receipt), "native return reads revoke save eligibility independently");
    }
    @Test void commonBodyDepartureRetainsTheExactEquipmentIdentity() {
        var original = receipt(running());
        var held = new FrontierV3ActorBodyDeparture.HandStack("minecraft:stone_pickaxe", 1, Optional.of(new SubjectId("item:body-tool")), java.util.Map.of("minecraft:damage", 6));
        var equipped = new FrontierV3ActorBodyDeparture(original.identity(), original.residenceGeneration(), original.observed(),
                original.canonicalBody(), original.canonicalHealth(), original.executionAtCapture(), original.offhand(), Optional.of(held));
        assertEquals(equipped, FrontierV3ActorBodyDeparture.load(equipped.save()));
        var malformed = equipped.save(); malformed.getCompound("mainhand").putInt("exactItemId", 2);
        assertThrows(IllegalStateException.class, () -> FrontierV3ActorBodyDeparture.load(malformed));
    }
    @Test void resourceDeathCompositionRejectsMissingOrCompetingOwners() {
        var equipment = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.EXACT_EQUIPMENT);
        var meal = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.RESIDENT_MEAL);
        var service = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.SETTLEMENT_SERVICE);
        var expedition = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.EXPEDITION_TRANSFER);
        var shipment = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.SHIPMENT);
        var personal = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.UNIT_INVENTORY);
        var attached = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.ATTACHED_STORAGE);
        var extraction = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.EXTRACTION);
        var bakery = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.BAKERY);
        var harvest = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.HARVEST);
        var forestry = deathHandler(FrontierV3ActorDeathResourceComposition.Owner.FORESTRY);
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorDeathResourceComposition.closed(java.util.List.of(equipment)));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorDeathResourceComposition.closed(java.util.List.of(equipment, meal, meal)));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorDeathResourceComposition.closed(java.util.List.of(equipment, meal)));
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorDeathResourceComposition.closed(java.util.List.of(equipment, meal, service)));
        var complete = java.util.List.of(equipment, meal, service, expedition, shipment, personal, attached, extraction, bakery, harvest, forestry);
        assertEquals(complete, FrontierV3ActorDeathResourceComposition.closed(complete));
        for (var absent : complete) {
            assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorDeathResourceComposition.closed(
                    complete.stream().filter(handler -> handler != absent).toList()));
        }
    }
    private static FrontierV3ActorDeathResourceComposition.Handler deathHandler(FrontierV3ActorDeathResourceComposition.Owner owner) {
        return new FrontierV3ActorDeathResourceComposition.Handler(owner, (level, runtime, body, id) -> () -> { },
                (level, runtime, state) -> false, (level, runtime, body, id, snapshot) -> { }, (state, id) -> true);
    }
    private static FrontierWorldState running() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:body-lifetime"), 91L));
        var actor = state.humanPopulation().residents().keySet().stream().sorted().findFirst().orElseThrow();
        var execution = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        state = ActorExecutionComposition.LIFECYCLE.prepareVacant(state, execution).commit(state, FrontierWorldStateUpdate.begin());
        state = ActorBodyAuthority.demand(state, actor);
        return ActorBodyAuthority.running(state, ActorBodyAuthority.current(state, actor));
    }
    private static FrontierV3ActorBodyDeparture receipt(FrontierWorldState state) {
        var actor = state.actorExecutions().current(ActorActivityKind.PRESENCE).keySet().iterator().next();
        var location = state.actorLocations().get(actor);
        var body = ActorBodyAuthority.current(state, actor);
        var identity = new Declaration(actor, ActorKind.RESIDENT, Owner.ACTOR_BODY,
                ActorBodyId.entityId(state.bootstrap().worldId(), actor), Representation.INACTIVE_CARRIER, 0L, body.physicalEpoch());
        return new FrontierV3ActorBodyDeparture(identity, 1L,
                new SceneMemberPosition(actor, location.body(), FixedScalar.whole(19)), location.body(), location.condition().health(),
                FrontierV3ActorBodyDeparture.execution(state, actor), Optional.empty(), Optional.empty());
    }
    private static FrontierV3AmbientCarrierLedger ledger(FrontierV3ActorBodyDeparture receipt) {
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest(); var declaration = receipt.identity();
        var first = FrontierV3ActorFirstAdmission.neverCreated(new FrontierV3ActorFirstAdmission.Identity(
                declaration.actorId(), declaration.kind(), declaration.entityId()));
        assertTrue(ledger.registerFirstAdmission(first));
        var live = FrontierV3ActorOwnerBinding.body(declaration.liveBody(Owner.ACTOR_BODY, 0L, 1L));
        assertTrue(ledger.beginFirstAdmission(live));
        assertTrue(ledger.acknowledgeFirstAdmission(ledger.firstAdmission(declaration.actorId()).orElseThrow(), live));
        assertEquals(receipt.residenceGeneration(), ledger.beginBodyResidence(live.declaration()));
        return ledger;
    }

    @Test void departureBudgetRejectsRetiredReceiptBeforeRequiringAnIncarnation() {
        var state = running(); var receipt = receipt(state);
        assertTrue(FrontierV3ActorBodyController.departurePending(state, receipt));
        var retired = ActorBodyAuthority.released(state, ActorBodyAuthority.current(state, receipt.identity().actorId()));
        var restored = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec()
                .decode(new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec().encode(retired));
        assertFalse(FrontierV3ActorBodyController.departurePending(restored, receipt));
        var successor = ActorBodyAuthority.demand(restored, receipt.identity().actorId());
        assertFalse(FrontierV3ActorBodyController.departurePending(successor, receipt));
        successor = ActorBodyAuthority.running(successor, ActorBodyAuthority.current(successor, receipt.identity().actorId()));
        assertFalse(FrontierV3ActorBodyController.departurePending(successor, receipt));
    }

    @Test void rejectedJoinDistinguishesPositiveRetirementFromCurrentMissingAndForeignBodies() {
        var state = running(); var receipt = receipt(state); var ledger = ledger(receipt);
        var live = receipt.identity().liveBody(Owner.ACTOR_BODY, 0L, receipt.identity().epoch());
        var current = FrontierV3BodyJoinRejection.inspect(state, ledger, live, 1L, false);
        assertEquals(FrontierV3BodyJoinRejection.Reason.CURRENT_BODY_CANCELED, current.reason());
        assertFalse(current.expectedRetirement());
        assertFalse(FrontierV3ActorBodyController.retiredJoin(state, ledger, live, 1L));
        assertEquals(FrontierV3BodyJoinRejection.Reason.DUPLICATE_UUID,
                FrontierV3BodyJoinRejection.inspect(state, ledger, live, 1L, true).reason());
        var retired = ActorBodyAuthority.released(state, ActorBodyAuthority.current(state, live.actorId()));
        var next = ActorBodyAuthority.demand(retired, live.actorId());
        for (var image : java.util.List.of(retired, next)) {
            var stale = FrontierV3BodyJoinRejection.inspect(image, ledger, live, 1L, false);
            assertEquals(FrontierV3BodyJoinRejection.Reason.RETIRED_INCARNATION, stale.reason());
            assertTrue(stale.expectedRetirement());
            assertTrue(FrontierV3ActorBodyController.retiredJoin(image, ledger, live, 1L));
            assertFalse(FrontierV3ActorBodyController.retiredJoin(image, ledger, live, 999L));
            assertFalse(FrontierV3ActorBodyController.recognizesDeclaration(image, live));
            assertEquals(FrontierV3BodyJoinRejection.Reason.UNKNOWN_RESIDENCE,
                    FrontierV3BodyJoinRejection.inspect(image, ledger, live, 999L, false).reason());
            var foreign = new Declaration(live.actorId(), live.kind(), live.owner(), java.util.UUID.randomUUID(),
                    live.representation(), 0L, live.epoch());
            assertEquals(FrontierV3BodyJoinRejection.Reason.FOREIGN_IDENTITY,
                    FrontierV3BodyJoinRejection.inspect(image, ledger, foreign, 1L, false).reason());
            assertFalse(FrontierV3ActorBodyController.retiredJoin(image, ledger, foreign, 1L));
        }
        assertEquals(FrontierV3BodyJoinRejection.Reason.INVALID_DECLARATION,
                FrontierV3BodyJoinRejection.inspect(next, ledger, null, 1L, false).reason());
        var future = live.liveBody(Owner.ACTOR_BODY, 0L, live.epoch() + 2L);
        assertEquals(FrontierV3BodyJoinRejection.Reason.EPOCH_MISMATCH,
                FrontierV3BodyJoinRejection.inspect(next, ledger, future, 1L, false).reason());
        assertFalse(FrontierV3ActorBodyController.retiredJoin(next, ledger, future, 1L));
        assertTrue(ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(live)),
                "explanation cannot consume residence, admission or custody evidence");
    }

    @Test void duplicateSeatedBodyFencesColdCustodyWithoutPreventingNativeReturnAndCleanup() {
        var receipt = receipt(running()); var ledger = ledger(receipt);
        assertTrue(ledger.recordBodyDeparture(receipt));
        var chunk = new net.minecraft.world.level.ChunkPos(Math.floorDiv(receipt.observed().body().x(), 16),
                Math.floorDiv(receipt.observed().body().z(), 16));
        var stored = storedBody(receipt, chunk);
        var roots = stored.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND);
        var seat = new CompoundTag(); seat.putUUID("UUID", java.util.UUID.randomUUID());
        var passengers = new net.minecraft.nbt.ListTag(); passengers.add(roots.getCompound(0).copy());
        seat.put("Passengers", passengers); roots.add(seat);
        var before = stored.copy();
        assertTrue(FrontierV3StoredEntityInventory.serializedEntities(stored).isEmpty(), "duplicate bodies never supply unique saved proof");
        assertThrows(IllegalStateException.class, () -> FrontierV3StoredEntityCensus.select(
                Optional.of(stored), chunk, java.util.Set.of(receipt.identity().entityId())));
        assertTrue(FrontierV3DepartureReturnReadFence.fenceStoredInventory(chunk, stored, ledger),
                "positive UUID presence must fence COLD custody and allow ordinary native loading to reject the retired passenger");
        assertTrue(ledger.returnRead(receipt.identity().actorId()));
        assertEquals(before, stored, "presence inspection cannot deduplicate or repair saved rows");
        var malformed = stored.copy(); malformed.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("UUID");
        assertTrue(FrontierV3StoredEntityInventory.serializedEntityIds(malformed).isEmpty());
    }

    @Test void changingActivityPreservesPhysicalProofButDoesNotBlessItsOldActuator() {
        var state = running(); var receipt = receipt(state); var actor = receipt.identity().actorId();
        var predecessor = receipt.executionAtCapture().orElseThrow();
        var live = receipt.identity().liveBody(Owner.ACTOR_BODY, 0L, receipt.identity().epoch());
        var body = ActorBodyAuthority.current(state, actor);
        var source = new java.util.concurrent.atomic.AtomicReference<>(Optional.of(state));
        var permit = new FrontierV3ActorActuation(new ActorActuationId(body, predecessor), FrontierV3ActorActuation.fromWorld(predecessor, source::get));
        assertTrue(permit.current(live));
        var successor = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        var changed = ActorExecutionComposition.LIFECYCLE.prepareBegin(state, successor, predecessor.generation())
                .commit(state, FrontierWorldStateUpdate.begin());
        source.set(Optional.of(changed));
        assertTrue(receipt.current(changed), "physical unload is not owned by yesterday's activity");
        assertFalse(permit.current(live), "physical provenance never grants a stale movement command");
        assertEquals(FrontierV3ActorOwnerBinding.body(live), FrontierV3ActorOwnerBinding.load(
                FrontierV3ActorOwnerBinding.body(live).save()));
        var released = ActorBodyAuthority.released(changed, body);
        assertFalse(receipt.current(released));
        var next = ActorBodyAuthority.demand(released, actor);
        assertFalse(receipt.current(ActorBodyAuthority.running(next, ActorBodyAuthority.current(next, actor))),
                "same UUID at a newer incarnation cannot inherit the unload proof");
    }

    @Test void diskBodyConversionRequiresCompleteExactAdmittedIncarnationWithoutSceneOwnership() {
        var state = running(); var receipt = receipt(state); var declared = receipt.identity();
        var body = ActorBodyAuthority.current(state, declared.actorId());
        var saved = new FrontierV3SceneDeparturePersistence.SavedBody(declared.entityId(), "minecraft:villager",
                declared.actorId().value(), declared.kind().name(), declared.owner().name(), "LIVE_BODY", 0L,
                declared.epoch(), receipt.residenceGeneration(), receipt.observed().body(), receipt.observed().health(),
                receipt.offhand(), receipt.mainhand());
        assertEquals(receipt, FrontierV3ActorBodyController.storedDeparture(state, body, saved).orElseThrow());
        assertTrue(state.sceneLeases().isEmpty());
        assertTrue(FrontierV3ActorBodyController.storedDeparture(state, new ActorBodyId(declared.actorId(), body.physicalEpoch() + 1L), saved).isEmpty());
        var foreign = new FrontierV3SceneDeparturePersistence.SavedBody(declared.entityId(), "minecraft:villager",
                declared.actorId().value(), ActorKind.BIOFORM.name(), declared.owner().name(), "LIVE_BODY", 0L,
                declared.epoch(), receipt.residenceGeneration(), receipt.observed().body(), receipt.observed().health());
        assertTrue(FrontierV3ActorBodyController.storedDeparture(state, body, foreign).isEmpty());
        var retired = ActorBodyAuthority.released(state, body);
        assertTrue(FrontierV3ActorBodyController.storedDeparture(retired, body, saved).isEmpty());
        var unstarted = ActorBodyAuthority.demand(retired, body.actorId());
        assertTrue(FrontierV3ActorBodyController.storedDeparture(unstarted, ActorBodyAuthority.current(unstarted, body.actorId()), saved).isEmpty());
    }

    @Test void commonSavedCheckpointKeepsDepartureAndFamilyReadViewsCurrentWithoutGrantingMovement() {
        var state = running();
        var actor = state.actorExecutions().current(ActorActivityKind.PRESENCE).keySet().iterator().next();
        var lease = io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess.nextLease(state, actor, SimInstant.ZERO);
        state = io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.prepare(state, lease);
        state = io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.transition(state, actor, AmbientLeaseStatus.HOT);
        var physical = receipt(state); var ledger = ledger(physical);
        assertTrue(ledger.recordBodyDeparture(physical));
        var projected = FrontierV3AmbientDepartureObserver.recordedDeparture(state, actor, ledger).orElseThrow();
        assertFalse(ledger.savedAmbientDeparture(projected));
        assertTrue(ledger.confirmSavedBodyDeparture(physical));
        state = ActorBodyAuthority.isolate(state, ActorBodyAuthority.current(state, actor), "restart body inspection");
        var observed = ActorBodyAuthority.inspected(state, new ActorBodyInspected(ActorBodyAuthority.current(state, actor),
                ActorBodyInspected.Source.SAVED_DEPARTURE, physical.canonicalBody(), physical.canonicalHealth(),
                physical.observed().body(), physical.observed().health(), physical.executionAtCapture(), java.util.Optional.empty(), java.util.Optional.empty()));
        assertTrue(physical.current(observed));
        assertTrue(projected.current(observed), "publishing exact common health must not invalidate the saved family read view");
        assertEquals(projected, FrontierV3AmbientDepartureObserver.recordedDeparture(observed, actor, ledger).orElseThrow());
        assertTrue(ledger.savedAmbientDeparture(projected));
        assertTrue(ledger.fence(physical.identity(), physical.identity().epoch(), 0L));
        assertTrue(ledger.matchesCarrier(physical.identity(), physical.identity().epoch(), 0L));
        assertThrows(IllegalArgumentException.class, () -> ActorBodyAuthority.requireActuation(observed,
                new ActorActuationId(ActorBodyAuthority.current(observed, actor), physical.executionAtCapture().orElseThrow())));
        var recovered = FrontierV3AmbientCarrierLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(physical, recovered.bodyDeparture(actor).orElseThrow());
        assertTrue(recovered.savedBodyDeparture(physical));
        assertTrue(recovered.markBodyReturnRead(physical));
        assertFalse(recovered.savedBodyDeparture(physical), "a saved checkpoint cannot survive a newly begun vanilla return read");
    }

    @Test void exactSavedProofAndConflictingSnapshotSurviveRecoveryWithoutRestamping() {
        var receipt = receipt(running()); var ledger = ledger(receipt); var actor = receipt.identity().actorId();
        assertTrue(ledger.recordBodyDeparture(receipt)); assertFalse(ledger.savedBodyDeparture(receipt));
        assertTrue(ledger.confirmSavedBodyDeparture(receipt));
        var forgedMarker = ledger.save(new CompoundTag(), null);
        forgedMarker.getList("savedBodyDepartures", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0)
                .putLong("residenceGeneration", receipt.residenceGeneration() + 1L);
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(forgedMarker, null));
        var restored = FrontierV3AmbientCarrierLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(receipt, restored.bodyDeparture(actor).orElseThrow()); assertTrue(restored.savedBodyDeparture(receipt));
        var conflicting = new FrontierV3ActorBodyDeparture(receipt.identity(), receipt.residenceGeneration(),
                new SceneMemberPosition(actor, receipt.observed().body(), FixedScalar.whole(18)),
                receipt.canonicalBody(), receipt.canonicalHealth(), receipt.executionAtCapture(), receipt.offhand(), receipt.mainhand());
        assertFalse(restored.recordBodyDeparture(conflicting)); assertTrue(restored.hasDepartureConflict(actor));
        assertFalse(restored.savedBodyDeparture(receipt)); assertFalse(restored.resumeBodyDeparture(receipt));
        var conflicted = FrontierV3AmbientCarrierLedger.load(restored.save(new CompoundTag(), null), null);
        assertTrue(conflicted.hasDepartureConflict(actor)); assertEquals(receipt, conflicted.bodyDeparture(actor).orElseThrow());
        assertFalse(conflicted.resumeBodyDeparture(receipt));
    }

    @Test void bodyCodecRejectsTruncatedHistoryAndHistoricalOwnerTransferSchemas() {
        var receipt = receipt(running()); var value = receipt.save(); value.remove("hasExecution");
        assertThrows(IllegalStateException.class, () -> FrontierV3ActorBodyDeparture.load(value));
        var malformed = receipt.save(); malformed.getCompound("identity").remove("epoch");
        assertThrows(IllegalStateException.class, () -> FrontierV3ActorBodyDeparture.load(malformed));
        var missingResidence = receipt.save(); missingResidence.remove("residenceGeneration");
        assertThrows(IllegalStateException.class, () -> FrontierV3ActorBodyDeparture.load(missingResidence));
        var missingCounter = ledger(receipt).save(new CompoundTag(), null); missingCounter.remove("bodyResidences");
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(missingCounter, null));
        var body = FrontierV3ActorOwnerBinding.body(receipt.identity().liveBody(Owner.ACTOR_BODY, 0L, 1L));
        var oldOwner = body.save(); oldOwner.putString("sceneLease", "lease:historical");
        assertThrows(IllegalArgumentException.class, () -> FrontierV3ActorOwnerBinding.load(oldOwner));
        var oldLedger = ledger(receipt).save(new CompoundTag(), null); oldLedger.put("pendingHandoffs", new net.minecraft.nbt.ListTag());
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(oldLedger, null));
        assertThrows(IllegalArgumentException.class, () -> new Declaration(receipt.identity().actorId(), ActorKind.RESIDENT,
                Owner.ACTOR_BODY, receipt.identity().entityId(), Representation.LIVE_BODY, 1L, 1L),
                "an activity revision cannot be stamped as physical authority");
        assertThrows(IllegalArgumentException.class, () -> Owner.valueOf("SCENE_LEASE"));
        assertThrows(IllegalArgumentException.class, () -> Owner.valueOf("AMBIENT_LEASE"));
    }

    @Test void identicalUnloadAfterReturnCannotReuseOldWriteOrSavedCallbackEvenAfterRecovery() {
        var first = receipt(running()); var ledger = ledger(first); var actor = first.identity().actorId();
        assertTrue(ledger.recordBodyDeparture(first));
        var chunk = new net.minecraft.world.level.ChunkPos(Math.floorDiv(first.observed().body().x(), 16),
                Math.floorDiv(first.observed().body().z(), 16));
        var stored = storedBody(first, chunk);
        var batch = new FrontierV3SceneDeparturePersistence.Batch();
        var write = new java.util.concurrent.CompletableFuture<Void>();
        batch.observe(chunk, stored, write);
        var ticket = batch.complete(true, () -> java.util.concurrent.CompletableFuture.completedFuture(null), ledger).orElseThrow();
        assertEquals(java.util.List.of(first), ticket.bodies());
        assertTrue(FrontierV3DepartureReturnReadFence.fenceStoredInventory(
                chunk, stored, ledger));
        assertTrue(ledger.returnRead(actor));
        assertTrue(ledger.recordBodyDeparture(first), "duplicate callback remains idempotent, not a new unload");
        assertFalse(ledger.confirmSavedBodyDeparture(first), "duplicate callback cannot withdraw the load fence");
        assertTrue(ledger.resumeBodyDeparture(first));
        var live = first.identity().liveBody(Owner.ACTOR_BODY, 0L, first.identity().epoch());
        long next = ledger.beginBodyResidence(live);
        assertEquals(first.residenceGeneration() + 1L, next);
        var second = new FrontierV3ActorBodyDeparture(first.identity(), next, first.observed(), first.canonicalBody(),
                first.canonicalHealth(), first.executionAtCapture(), first.offhand(), first.mainhand());
        assertTrue(ledger.recordBodyDeparture(second));
        assertNotEquals(first, second, "same person/epoch/pose/hands is not the same unload attempt");
        assertFalse(FrontierV3SceneDeparturePersistence.SavedBody.from(stored.getList("Entities", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(0)).orElseThrow().matches(second));
        write.complete(null);
        assertTrue(batch.acknowledgeBodies(ticket, ledger, ignored -> true, () -> { }));
        assertFalse(ledger.savedBodyDeparture(second), "late first write cannot certify second unload");
        var restored = FrontierV3AmbientCarrierLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(second, restored.bodyDeparture(actor).orElseThrow());
        assertFalse(restored.confirmSavedBodyDeparture(first));
        assertFalse(restored.recordBodyDeparture(first));
        assertFalse(restored.hasDepartureConflict(actor), "stale attempt is rejected, not a new physical contradiction");
        var fresh = new FrontierV3SceneDeparturePersistence.Batch();
        fresh.observe(chunk, storedBody(second, chunk), java.util.concurrent.CompletableFuture.completedFuture(null));
        var freshTicket = fresh.complete(true, () -> java.util.concurrent.CompletableFuture.completedFuture(null), restored).orElseThrow();
        assertTrue(fresh.acknowledgeBodies(freshTicket, restored, ignored -> true, () -> { }));
        assertTrue(restored.savedBodyDeparture(second));
        assertTrue(restored.resumeBodyDeparture(second));
        var afterReturn = FrontierV3AmbientCarrierLedger.load(restored.save(new CompoundTag(), null), null);
        assertEquals(next + 1L, afterReturn.beginBodyResidence(live), "withdrawal never resets the high-water mark");
    }

    private static CompoundTag storedBody(FrontierV3ActorBodyDeparture receipt, net.minecraft.world.level.ChunkPos chunk) {
        var declaration = receipt.identity(); var position = receipt.observed().body();
        var body = new CompoundTag(); body.putUUID("UUID", declaration.entityId()); body.putString("id", "minecraft:villager");
        body.putFloat("Health", (float) (receipt.observed().health().raw() / (double) FixedScalar.SCALE));
        var coordinates = new net.minecraft.nbt.ListTag();
        coordinates.add(net.minecraft.nbt.DoubleTag.valueOf(position.x() + 0.5D));
        coordinates.add(net.minecraft.nbt.DoubleTag.valueOf(position.y()));
        coordinates.add(net.minecraft.nbt.DoubleTag.valueOf(position.z() + 0.5D)); body.put("Pos", coordinates);
        body.put(FrontierV3BodyObservationSave.KEY, FrontierV3BodyObservationSave.encode(
                new FrontierV3BodyObservation.Observation(position, Optional.of(SurfaceAnchor.at(position.x(), position.y() - 1, position.z()))),
                position.x() + 0.5D, position.y(), position.z() + 0.5D));
        var metadata = new CompoundTag();
        metadata.putString(ACTOR_KEY, declaration.actorId().value()); metadata.putString(KIND_KEY, declaration.kind().name());
        metadata.putString(OWNER_KEY, declaration.owner().name()); metadata.putString(REPRESENTATION_KEY, "LIVE_BODY");
        metadata.putLong(REVISION_KEY, 0L); metadata.putLong(EPOCH_KEY, declaration.epoch());
        metadata.putLong(FrontierV3ActorBodyController.RESIDENCE_KEY, receipt.residenceGeneration()); body.put("NeoForgeData", metadata);
        var entities = new net.minecraft.nbt.ListTag(); entities.add(body);
        var saved = new CompoundTag(); saved.putIntArray("Position", new int[] {chunk.x, chunk.z}); saved.put("Entities", entities);
        return saved;
    }
}
