package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.AmbientActorLease;
import io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseStatus;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.AmbientBodyConfirmed;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/** Arms the normal physical provider only after the just-admitted lease is durably HOT. */
final class FrontierV3AmbientHotAdmission {
    private FrontierV3AmbientHotAdmission() { }

    /** Existing HOT bodies need the same passive execution as a freshly selected idle actor. */
    static boolean establishPresence(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                     FrontierWorldState state, Mob body, AmbientActorLease lease) {
        if (lease.status()!=AmbientLeaseStatus.HOT
                || !io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.retainsPhysicalCustody(state,lease.actorId())) return false;
        var retained=state.actorExecutions().actors().get(lease.actorId());
        if (retained!=null && retained.current().isPresent() || state.actorMovements().containsKey(lease.actorId())
                || io.farfrontier.palemirror.frontier.v3.model.ActorInventoryInteractionFences.pendingOwner(state,lease.actorId()).isPresent()) return false;
        try { io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition.PRESENCE_POLICIES.requireEligible(state,lease.actorId()); }
        catch (IllegalArgumentException denied) { return false; }
        var execution=state.actorExecutions().next(lease.actorId(),
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRESENCE,lease.actorId());
        var capability=io.farfrontier.palemirror.frontier.v3.model.ActorExecutionComposition.CAPABILITIES.require(execution.activityKind());
        if (!capability.permitsAmbientMotion(state,execution,lease)) return false;
        if (!FrontierV3ActorBodyController.recognizes(state,body) || !FrontierV3ActorBodyController.readyForExecution(level,state,java.util.List.of(
                io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(state,lease.actorId())))) return false;
        var result=FrontierV3CommandSubmission.submit(runtime,"ambient-passive-presence",lease.actorId().value(),
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorPresenceStarted(execution,
                        runtime.executionView().orElseThrow().instant().ticks()));
        return result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted;
    }
    static void confirmAndArm(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId actorId) {
        confirm(level, runtime, actorId, true);
    }
    static void confirmForHandoff(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId actorId) {
        confirm(level, runtime, actorId, false);
    }
    private static void confirm(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SubjectId actorId, boolean arm) {
        FrontierWorldState current = runtime.decodedState().orElse(null);
        if (current == null) return;
        AmbientActorLease lease = current.ambientLeases().get(actorId);
        if (lease == null || lease.status() != AmbientLeaseStatus.PREPARED) return;
        Entity admitted = level.getEntity(FrontierV3AmbientActorExecutor.entityId(current, actorId));
        if (!(admitted instanceof Mob admittedBody)
                || !FrontierV3AmbientActorExecutor.owned(admittedBody, actorId, current.actorLocations().get(actorId).kind())) return;
        var supported = FrontierV3BodyObservation.capture(admittedBody).supportedBody();
        if (supported.isEmpty()) {
            FrontierV3PhysicalWaitTrace.admission(level, actorId, "ambient-scope:unsupported-body"); return;
        }
        // Placement was authorized before insertion by the common body controller.
        // An indexed body may since have settled or been pushed; only that controller
        // can witness its current pose. Scope admission cannot demand a new spawn route.
        if (!FrontierV3ActorBodyController.inspectCurrent(level, runtime, admittedBody)) {
            FrontierV3PhysicalWaitTrace.admission(level, actorId, "ambient-scope:body-inspection"); return;
        }
        current = runtime.decodedState().orElseThrow();
        lease = current.ambientLeases().get(actorId);
        if (lease == null || lease.status() != AmbientLeaseStatus.PREPARED) return;
        var bodyId = io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(current, actorId);
        if (!FrontierV3ReferenceContainerCustodyExecutor.confirmAdmittedAttachment(level, runtime, actorId)) {
            FrontierV3PhysicalWaitTrace.admission(level, actorId, "ambient-scope:attachment-confirmation"); return;
        }
        var result = FrontierV3AmbientActorExecutor.submit(runtime, "ambient-hot-body-confirmed", actorId.value(),
                new AmbientBodyConfirmed(actorId, lease.revision(), AmbientBodyConfirmed.Boundary.INSPECTED_BODY_ADMISSION,
                        lease.handoffBody(), supported.orElseThrow(), bodyId, java.util.Optional.empty()));
        FrontierV3DiagnosticTrace.record(level.getServer(), "ambient-admission:" + actorId.value(),
                "ambient_body_admitted", actorId, result);
        if (result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Pending pending)
            FrontierV3PhysicalWaitTrace.admission(level, actorId, "ambient-scope:confirmation-pending:" + pending.reason());
        long revision = lease.revision();
        runtime.afterCommand(result, () -> armConfirmed(level, runtime, actorId, revision, bodyId, arm));
    }

    /** The exact receipt wakes its actuator; a completed WAL must not wait for a new roster scan. */
    private static void armConfirmed(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            SubjectId actorId, long revision, io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId bodyId, boolean arm) {
        var current = runtime.decodedState().orElse(null);
        if (current == null) return;
        var lease = current.ambientLeases().get(actorId);
        Entity entity = level.getEntity(FrontierV3AmbientActorExecutor.entityId(current, actorId));
        if (lease == null || lease.status() != AmbientLeaseStatus.HOT || lease.revision() != revision
                || !bodyId.equals(io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority.current(current, actorId))
                || !(entity instanceof Mob body)
                || !FrontierV3AmbientActorExecutor.owned(body, actorId, current.actorLocations().get(actorId).kind())) return;
        if (!arm) { FrontierV3AmbientActorExecutor.holdForPreLeaseHandoff(body); return; }
        FrontierV3AmbientActorCaches.rememberObserved(runtime, actorId, body, FrontierV3AmbientPendingAdmissions.MAX_ENTRIES);
        FrontierV3ScenePresentation.applyAmbientActorPresentation(body, current, actorId, FrontierV3AmbientActorExecutor.bioform(current, actorId));
        FrontierV3AmbientActorExecutor.pursueLocalGoal(level, runtime, current, actorId, body, lease);
    }
}
