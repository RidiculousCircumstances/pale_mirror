package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.List;

/** Body producer's integration, not a second admission or physical-save owner. */
final class FrontierV3BodyOperationIntegration {
    private FrontierV3BodyOperationIntegration() { }
    static FrontierV3MinecraftOperation.Result insert(ServerLevel level, Mob body,
            FrontierV3AmbientCarrierLedger carriers, FrontierV3BodyInsertionPermit.Ticket ticket) {
        var link = carriers.bodyOperation(ticket.binding().declaration().actorId()).orElseThrow();
        if (!link.world().equals(ticket.world()) || !link.binding().equals(ticket.binding()) || link.residence() != ticket.residence() || link.rejected())
            throw new IllegalStateException("insertion lost exact operation binding");
        if (body.getPersistentData().getLong(FrontierV3NativeObjectIdentity.LIFETIME) != link.participant().incarnation())
            throw new IllegalStateException("body projection changed its native lifetime");
        var port = FrontierV3OperationEntityParticipant.birth(body);
        var result = FrontierV3MinecraftOperation.apply(level, new FrontierV3MinecraftOperation.Request(link.operation().declaration(),
                List.of(port),
                () -> ticket.current(carriers) && !body.isRemoved()
                        && level.getEntity(body.getUUID()) == null,
                FrontierV3NativeEffect.refusing(() -> {
                    if (!FrontierV3BodyInsertionPermit.consume(level, ticket)) throw new IllegalStateException("body insertion lost durable ticket");
                    return level.addFreshEntity(body);
                }, // Native addFreshEntity(false) is a positive refusal in this callback,
                // never a timeout, recovered UUID absence or inferred cancellation.
                () -> level.getEntity(body.getUUID()) == null && !body.isAddedToLevel()),
                () -> level.getEntity(body.getUUID()) == body && !body.isRemoved()));
        return result;
    }
    static void reject(ServerLevel level, WorldId world, FrontierV3AmbientCarrierLedger carriers,
            FrontierV3BodyAdmissionOperation link) {
        if (!link.world().equals(world)) throw new IllegalArgumentException("foreign body operation world");
        var operations = FrontierV3OperationLedger.get(level);
        var pending = operations.find(link.operation().ticket());
        if (pending.isPresent() && !pending.orElseThrow().cancelled()
                || pending.isEmpty() && !link.rejected())
            throw new IllegalStateException("body rollback lacks a sealed refusal");
        operations.setDirty(); // The refusal must survive before its owner regrants the unused permission.
        carriers.rejectBodyOperation(link);
        carriers.setDirty(); // Exact undo and rejected outbox share one actor row.
        if (pending.isPresent()) {
            operations.closeOwner(link.operation().ticket()); operations.retire(link.operation().ticket()); operations.setDirty();
        }
        carriers.forgetBodyOperation(link.rejection()); carriers.setDirty();
    }
    /** Reconcile only exact retained operations. Unknown prepare never regrants birth. */
    static void recover(ServerLevel level, FrontierWorldState state, FrontierV3AmbientCarrierLedger carriers,
            SubjectId actor) {
        recover(level, state.bootstrap().worldId(), java.util.Optional.ofNullable(state.actorLocations().get(actor)), carriers, actor);
    }
    static void recover(ServerLevel level, WorldId world, java.util.Optional<ActorLocation> location,
            FrontierV3AmbientCarrierLedger carriers, SubjectId actor) {
        var link = carriers.bodyOperation(actor).orElse(null);
        if (link == null) return;
        if (!link.world().equals(world)) throw new IllegalArgumentException("foreign recovered body world");
        var operations = FrontierV3OperationLedger.get(level); var pending = operations.find(link.operation().ticket());
        if (link.rejected() || pending.filter(FrontierV3OperationReceipt::cancelled).isPresent()) {
            reject(level, world, carriers, link); return;
        }
        if (pending.isEmpty()) throw new IllegalStateException("body link lost its native continuation");
        if (pending.orElseThrow().ownerClosed()) {
            completeAdmission(carriers, link, pending.orElseThrow());
            operations.forgetCheckpoint(link.operation().ticket()); return;
        }
        // Canonical fatality supersedes the birth presentation, but never its native
        // save obligation. This also covers a crash after ActorBodyDied was committed.
        if (location.filter(value -> value.condition().status() == ActorLifeStatus.DEAD).isPresent() && pending.isPresent()
                && FrontierV3MinecraftOperation.recoverOutcome(level, link.operation().ticket())) {
            operations.closeOwner(link.operation().ticket());
            completeAdmission(carriers, link, operations.require(link.operation().ticket()));
            if (operations.require(link.operation().ticket()).retirable()) operations.retire(link.operation().ticket());
            operations.setDirty();
        }
    }
    /** PG accepted this exact insertion (or its superseding death). Complete the
     * corresponding admission before releasing the link needed by HOT/COLD. */
    static void completeAdmission(FrontierV3AmbientCarrierLedger carriers,
            FrontierV3BodyAdmissionOperation link, FrontierV3OperationReceipt completed) {
        if (link.rejected() || completed.cancelled() || !completed.ownerClosed()
                || !completed.ticket().equals(link.operation().ticket())
                || completed.sequence() != link.operation().sequence()
                || !completed.declaration().equals(link.operation().declaration())
                || !completed.applied().equals(completed.declaration().participants())
                || carriers.bodyOperation(link.actor()).filter(link::equals).isEmpty()
                || !carriers.currentBodyResidence(link.actor(), link.residence()))
            throw new IllegalStateException("body admission closure lost its exact completed insertion");
        if (link.undo() instanceof FrontierV3BodyInsertionPermit.Adoption adoption
                && carriers.pendingAdoption(link.actor()).isPresent()
                && !carriers.acknowledgeAdoption(adoption.pending(), link.binding()))
            throw new IllegalStateException("body admission closure changed its reconstruction");
        var first = carriers.firstAdmission(link.actor()).orElseThrow();
        if (first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING
                && !carriers.acknowledgeFirstAdmission(first, link.binding()))
            throw new IllegalStateException("body admission closure changed its first incarnation");
        carriers.forgetBodyOperation(link);
    }
    static void recover(ServerLevel level, FrontierWorldState state, FrontierV3AmbientCarrierLedger carriers) {
        for (var link : carriers.bodyOperations()) recover(level, state, carriers, link.actor());
    }
    static boolean confirm(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierWorldState state, Mob body, SubjectId actor, FrontierPayload consequence) {
        var carriers = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var link = carriers.bodyOperation(actor).orElse(null);
        if (link == null) return false; // Returning saved bodies have their own residence observation, not another birth.
        if (!link.world().equals(state.bootstrap().worldId())) throw new IllegalArgumentException("foreign body confirmation world");
        if (link.rejected() || body.getPersistentData().getLong(FrontierV3NativeObjectIdentity.LIFETIME) != link.participant().incarnation()) return true;
        var operations = FrontierV3OperationLedger.get(level);
        if (operations.require(link.operation().ticket()).ownerClosed()) {
            completeAdmission(carriers, link, operations.require(link.operation().ticket()));
            operations.forgetCheckpoint(link.operation().ticket()); return false;
        }
        confirmConsequence(level, runtime, carriers, link, consequence);
        return true;
    }
    /** A native body can unload before its insertion acknowledgement. Confirm the
     * already saved insertion, then let the ordinary departure protocol close it.
     * This never inserts a body or treats UUID absence as evidence of admission. */
    static void confirmSavedDeparture(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierWorldState state, FrontierV3ActorBodyDeparture departure) {
        var carriers = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var link = carriers.bodyOperation(departure.identity().actorId()).orElse(null);
        if (link == null || !link.world().equals(state.bootstrap().worldId())) return;
        var operation = FrontierV3OperationLedger.get(level).find(link.operation().ticket()).orElse(null);
        if (operation == null || !savedAdmissionMatches(link, departure, operation)) return;
        var actor = link.actor(); var location = state.actorLocations().get(actor);
        var consequence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent(
                ActorBodyAuthority.current(state, actor), location.body(), location.condition().health(),
                departure.observed().body(), departure.observed().health(), location.departurePose(),departure.departurePose());
        confirmConsequence(level, runtime, carriers, link, consequence);
        FrontierV3ActorProbeSchedule.wake(runtime, runtime.decodedState().orElseThrow(), actor, level.getGameTime());
    }
    static boolean savedAdmissionMatches(FrontierV3BodyAdmissionOperation link,
            FrontierV3ActorBodyDeparture departure, FrontierV3OperationReceipt operation) {
        return !link.rejected() && !operation.cancelled() && !operation.ownerClosed()
                && link.binding().declaration().inactiveCarrier().equals(departure.identity())
                && link.residence() == departure.residenceGeneration()
                && operation.ticket().equals(link.operation().ticket())
                && operation.declaration().equals(link.operation().declaration())
                && operation.applied().contains(link.participant());
    }
    private static void confirmConsequence(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierV3AmbientCarrierLedger carriers, FrontierV3BodyAdmissionOperation link, FrontierPayload consequence) {
        var operations = FrontierV3OperationLedger.get(level);
        if (FrontierV3OperationConfirmation.submitRecovery(level, runtime, link.operation().ticket(), consequence, java.util.Optional.empty())) {
            closeAdmissionOwner(level, runtime, carriers, link);
        } else operations.ownerCommand(link.operation().ticket()).ifPresent(command ->
                runtime.afterCommandReceipt(command.id(), () -> closeAdmissionOwner(level, runtime, carriers, link)));
    }
    private static void closeAdmissionOwner(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            FrontierV3AmbientCarrierLedger carriers,
            FrontierV3BodyAdmissionOperation link) {
        // ActorBodyPresent may become durable between turns. Once RUNNING, ordinary
        // inspection no longer calls confirm, so exact owner cleanup must follow that receipt.
        if (carriers.bodyOperation(link.actor()).filter(link::equals).isEmpty()) return;
        var operations = FrontierV3OperationLedger.get(level);
        completeAdmission(carriers, link, operations.require(link.operation().ticket()));
        operations.forgetCheckpoint(link.operation().ticket());
        runtime.decodedState().ifPresent(current -> {
            if (current.actorLocations().containsKey(link.actor()))
                FrontierV3ActorProbeSchedule.wake(runtime, current, link.actor(), level.getGameTime());
        });
    }
}
