package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorKind;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.process.AmbientActorProcess;
import io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3AmbientDepartureTest {
    private static final SubjectId ACTOR = new SubjectId("resident:1-1");

    @Test void loadedCourierRetainsHotProjectionUntilItsOwnerSettlesTheSavedHand() {
        var state = FrontierV3FixtureCatalog.goodsShipmentConfiguration(
                new WorldId("frontier:loaded-courier-release"), 41L).initialState();
        var shipment = state.shipments().shipments().values().iterator().next();
        var actor = shipment.execution().actorId();
        state = state.withActorBody(actor, shipment.sender().station().standingBody());
        state = ShipmentStateSupport.transferCold(state, shipment.id(), shipment.id(),
                shipment.revision(), Shipment.Status.AWAITING_LOAD);
        state = AmbientLeaseStateProcess.prepare(state, AmbientActorProcess.nextLease(state, actor, SimInstant.ZERO));
        state = ModeledActorBodyFacts.present(state, actor);
        state = AmbientLeaseStateProcess.transition(state, actor, AmbientLeaseStatus.HOT);
        var identity = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                ActorBodyAuthority.current(state, actor), shipment.execution());
        var hand = new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ActorHand(actor,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(state.bootstrap().worldId(), actor),
                ActorContainerItemOrder.Hand.MAIN), shipment.itemKind(), shipment.quantity());
        state = ShipmentPhysicalStateSupport.handCustody(state, shipment.id(), new ShipmentHandCustodyObserved(
                shipment.id(), identity, ShipmentHandCustodyObserved.Boundary.MATERIALIZED, hand));
        var location = state.actorLocations().get(actor);
        var release = new AmbientLeaseReleased(actor, location.body(), location.condition().health());
        assertFalse(FrontierV3AmbientActorExecutor.releaseEligible(state, release));
        assertEquals(AmbientLeaseStatus.HOT, state.ambientLeases().get(actor).status());
        var cargo = state.inventory().fungibleResources().accounts().get(shipment.carriedAccountId());
        state = ShipmentPhysicalStateSupport.handCustody(state, shipment.id(), new ShipmentHandCustodyObserved(
                shipment.id(), identity, ShipmentHandCustodyObserved.Boundary.SAVED_DEPARTURE, hand));
        assertTrue(FrontierV3AmbientActorExecutor.releaseEligible(state, release));
        state = AmbientLeaseStateProcess.release(AmbientLeaseStateProcess.transition(state, actor, AmbientLeaseStatus.DRAINING), release);
        state = ModeledActorBodyFacts.unloaded(state, actor);
        assertEquals(cargo, state.inventory().fungibleResources().accounts().get(shipment.carriedAccountId()));
        assertEquals(shipment.execution(), state.actorExecutions().actors().get(actor).current().orElseThrow());
    }

    @Test void semanticGoalDepartureReleasesFromActualBodyNotOldAdmissionAnchor() {
        var state = hot();
        var lease = state.ambientLeases().get(ACTOR);
        var start = state.actorLocations().get(ACTOR).body();
        var moved = new BodyPosition(start.x() + 1, start.y(), start.z());
        state = io.farfrontier.palemirror.frontier.v3.process.AmbientLeaseStateProcess.retarget(
                state, ACTOR, AmbientGoalKind.WORK, moved);
        var original = receipt(state);
        var departure = new FrontierV3AmbientDeparture(original.carrier(), original.residenceGeneration(),
                new SceneMemberPosition(ACTOR, moved, original.observed().health()),
                original.canonicalBodyAtCapture(), original.canonicalHealthAtCapture());
        assertTrue(departure.current(state));
        assertNotEquals(lease.handoffBody(), moved);
        assertFalse(FrontierV3AmbientActorExecutor.releaseEligible(state,
                new AmbientLeaseReleased(ACTOR, moved, departure.observed().health())),
                "a presentation release cannot install a pose or injury that the body owner has not recorded");
        state = inspectDeparture(state, departure);
        assertTrue(FrontierV3AmbientActorExecutor.releaseEligible(state,
                new AmbientLeaseReleased(ACTOR, moved, departure.observed().health())));
        var released = AmbientLeaseStateProcess.release(AmbientLeaseStateProcess.transition(
                state, ACTOR, AmbientLeaseStatus.DRAINING),
                new AmbientLeaseReleased(ACTOR, moved, departure.observed().health()));
        assertEquals(moved, released.actorLocations().get(ACTOR).body());
        assertFalse(departure.current(released));
        // The persisted unload witness survives release until exact successor
        // adoption, then retires without leaving a stale admission blocker.
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        assertTrue(ledger.recordAmbientDeparture(departure));
        var carrier = departure.carrier();
        assertTrue(ledger.fence(carrier.identity(), carrier.physicalRevision(), carrier.ambientRevision()));
        ledger = FrontierV3AmbientCarrierLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        var successor = carrier.identity().liveBody(carrier.identity().owner(),
                0L, ledger.reconstructionEpoch(ACTOR));
        assertTrue(ledger.adopt(FrontierV3ActorAdoptionFixture.binding(successor)));
        assertTrue(ledger.ambientDeparture(ACTOR).isEmpty());
        assertFalse(ledger.hasCarrier(ACTOR));
        assertTrue(ledger.pendingAdoption(ACTOR).isPresent());
    }

    private static FrontierWorldState hot() {
        return AmbientLeaseStateProcess.transition(attempted(), ACTOR, AmbientLeaseStatus.HOT);
    }

    private static FrontierWorldState attempted() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:ambient-departure"), 91L));
        state = AmbientLeaseStateProcess.prepare(state, AmbientActorProcess.nextLease(state, ACTOR, SimInstant.ZERO));
        var location = state.actorLocations().get(ACTOR);
        state = ActorBodyAuthority.present(state, new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent(
                ActorBodyAuthority.current(state, ACTOR), location.body(), location.condition().health(),
                location.body(), location.condition().health(), java.util.Optional.empty(), java.util.Optional.empty()));
        return state;
    }

    @Test void savedDepartureBeforeHotAcknowledgementClosesProjectionWithoutDiscardingBodyAuthority() {
        var state = attempted();
        var receipt = receipt(state);
        assertEquals(AmbientLeaseStatus.PREPARED, state.ambientLeases().get(ACTOR).status());
        assertTrue(FrontierV3AmbientDeparture.acceptsSavedDeparture(AmbientLeaseStatus.PREPARED));
        assertTrue(receipt.current(state));
        assertFalse(ActorExecutionCoordinator.coldAvailable(state, ACTOR));
        state = inspectDeparture(state, receipt);
        var release = new AmbientLeaseReleased(ACTOR, receipt.observed().body(), receipt.observed().health());
        assertTrue(FrontierV3AmbientActorExecutor.releaseEligible(state, release));
        state = AmbientLeaseStateProcess.release(AmbientLeaseStateProcess.transition(state, ACTOR, AmbientLeaseStatus.DRAINING), release);
        assertFalse(receipt.current(state));
        assertFalse(ActorExecutionCoordinator.coldAvailable(state, ACTOR), "projection closure alone must not release body custody");
        state = ModeledActorBodyFacts.unloaded(state, ACTOR);
        assertTrue(ActorExecutionCoordinator.coldAvailable(state, ACTOR));
    }

    private static FrontierV3AmbientDeparture receipt(FrontierWorldState state) {
        var location = state.actorLocations().get(ACTOR);
        long revision = state.ambientLeases().get(ACTOR).revision();
        var declaration = FrontierV3ActorCarrierComposition.fromCanonical(state, ACTOR,
                ActorKind.RESIDENT, FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY,
                SceneLease.deterministicEntityId(state.bootstrap().worldId(), ACTOR),
                FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, 1L);
        return new FrontierV3AmbientDeparture(new FrontierV3AmbientCarrierLedger.Carrier(declaration, revision, revision), 1L,
                new SceneMemberPosition(ACTOR, location.body(), FixedScalar.whole(7L)), location.body(), location.condition().health());
    }

    private static FrontierWorldState inspectDeparture(FrontierWorldState state, FrontierV3AmbientDeparture departure) {
        var location = state.actorLocations().get(ACTOR);
        var execution = state.actorExecutions().actors().get(ACTOR);
        return ActorBodyAuthority.inspected(state, new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(
                ActorBodyAuthority.current(state, ACTOR),
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.SAVED_DEPARTURE,
                location.body(), location.condition().health(), departure.observed().body(), departure.observed().health(),
                execution == null ? java.util.Optional.empty() : execution.current(), java.util.Optional.empty(), java.util.Optional.empty()));
    }

    @Test void finalDamageSurvivesEncodingAndRequiresUnchangedCanonicalBaseline() {
        var state = hot(); var receipt = receipt(state);
        assertTrue(receipt.current(state));
        assertEquals(receipt, FrontierV3AmbientDeparture.load(receipt.save()));
        assertEquals(FixedScalar.whole(7L), receipt.observed().health());
        var body = state.actorLocations().get(ACTOR).body();
        assertFalse(receipt.current(state.withActorBody(ACTOR, new BodyPosition(body.x() + 1, body.y(), body.z()))));
        assertTrue(receipt.current(AmbientLeaseStateProcess.transition(state, ACTOR, AmbientLeaseStatus.UNKNOWN_AFTER_RESTART)));
    }

    @Test void closedAndNewAuthorityCannotConsumeAnOlderDeparture() {
        var state = hot(); var receipt = receipt(state);
        state = AmbientLeaseStateProcess.transition(state, ACTOR, AmbientLeaseStatus.DRAINING);
        assertTrue(receipt.current(state));
        state = inspectDeparture(state, receipt);
        state = AmbientLeaseStateProcess.release(state, new AmbientLeaseReleased(ACTOR, receipt.observed().body(), receipt.observed().health()));
        assertFalse(receipt.current(state));
        state = AmbientLeaseStateProcess.prepare(state, AmbientActorProcess.nextLease(state, ACTOR, new SimInstant(20L)));
        state = AmbientLeaseStateProcess.transition(state, ACTOR, AmbientLeaseStatus.HOT);
        assertFalse(receipt.current(state));
    }

    @Test void missingPositionOrHealthIsNotZeroFilledRecoveryEvidence() {
        var saved = receipt(hot()).save(); saved.remove("observedY");
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientDeparture.load(saved));
        var missingHealth = receipt(hot()).save(); missingHealth.remove("canonicalHealth");
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientDeparture.load(missingHealth));
    }

    @Test void persistedEvidenceAndConflictDoNotGrantCustodyOrOverwriteTheFirstObservation() {
        var receipt = receipt(hot()); var ledger = FrontierV3AmbientCarrierLedger.emptyForTest();
        assertTrue(ledger.recordAmbientDeparture(receipt));
        assertFalse(ledger.hasCarrier(ACTOR));
        var changed = new FrontierV3AmbientDeparture(receipt.carrier(), receipt.residenceGeneration(),
                new SceneMemberPosition(ACTOR, receipt.observed().body(), FixedScalar.whole(8L)),
                receipt.canonicalBodyAtCapture(), receipt.canonicalHealthAtCapture());
        assertFalse(ledger.recordAmbientDeparture(changed));
        var recovered = FrontierV3AmbientCarrierLedger.load(ledger.save(new net.minecraft.nbt.CompoundTag(), null), null);
        assertEquals(receipt, recovered.ambientDeparture(ACTOR).orElseThrow());
        assertTrue(recovered.hasDepartureConflict(ACTOR));
        assertFalse(recovered.resumeAmbientDeparture(receipt));
        assertFalse(recovered.hasCarrier(ACTOR));
    }

    @Test void duplicateSavedWitnessIsRejectedAndLegacyAbsenceRemainsAbsence() {
        var ledger = FrontierV3AmbientCarrierLedger.emptyForTest(); ledger.recordAmbientDeparture(receipt(hot()));
        var saved = ledger.save(new net.minecraft.nbt.CompoundTag(), null);
        var rows = saved.getList("ambientDepartures", net.minecraft.nbt.Tag.TAG_COMPOUND);
        rows.add(rows.getCompound(0).copy());
        assertThrows(IllegalStateException.class, () -> FrontierV3AmbientCarrierLedger.load(saved, null));
        saved.remove("ambientDepartures"); saved.remove("ambientDepartureConflicts");
        assertTrue(FrontierV3AmbientCarrierLedger.load(saved, null).ambientDeparture(ACTOR).isEmpty());
    }
}
