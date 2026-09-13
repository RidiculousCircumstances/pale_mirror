package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import java.util.*;

/** Bounded naturally demanded class-F meal: exactly one issued batch, station and recipient set. */
final class FrontierV3ProvisionServingSceneExecutor {
    private static final long OBSERVED_SERVING_TICKS = 40L;
    private FrontierV3ProvisionServingSceneExecutor() { }
    static boolean tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null); if (state == null) return false;
        Optional<SceneLease> active = state.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isProvisionServing)
                .filter(lease -> lease.status() != SceneLeaseStatus.CLOSED && lease.status() != SceneLeaseStatus.CONFLICT).min(Comparator.comparing(SceneLease::id));
        if (active.isPresent()) { execute(level, runtime, state, active.orElseThrow()); return true; }
        Optional<FrontierProvisionServingSceneSupport.Candidate> candidate = FrontierV3SceneExecutor.firstDemandedCandidate(level,
                FrontierProvisionServingSceneSupport.candidates(state), value -> value.provision().servingStation().orElseThrow().position());
        if (candidate.isEmpty()) return false;
        FrontierProvisionServingSceneSupport.Candidate value = candidate.orElseThrow();
        if (!FrontierSceneAdmission.available(state, value.allocation().recipientIds())) return false;
        var checkpoint = runtime.canonicalState().orElseThrow();
        SceneLeaseId id = new SceneLeaseId("lease:provision-serving-" + value.allocation().allocationId().value().substring("allocation:".length()) + "-r" + checkpoint.revision().value());
        List<SceneMember> members = value.allocation().recipientIds().stream().map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(checkpoint.worldId(), actor))).toList();
        SceneLease lease = SceneLease.forCause(id, checkpoint.worldId(), new ProvisionServingSceneCause(value.provision().settlementId(), value.allocation().allocationId()),
                value.provision().servingStation().orElseThrow().position(), checkpoint.instant(), checkpoint.revision().value(), SceneLeaseStatus.PREPARED,
                members, SceneLease.bodiesAboveSupportCells(value.memberPositions()), Set.of(), Optional.empty());
        submit(runtime, "prepare", lease.id().value(), new ProvisionServingSceneLeasePrepared(lease)); return true;
    }
    private static void execute(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        FrontierV3SceneExecutor.requireRegisteredSceneTurn(lease);
        switch (lease.status()) {
            case PREPARED -> assemble(level, runtime, state, lease);
            case HOT -> serve(level, runtime, state, lease);
            case DRAINING -> FrontierV3SceneExecutor.release(level, runtime, lease);
            case UNKNOWN_AFTER_RESTART -> FrontierV3SceneExecutor.reclaim(level, runtime, state, lease);
            case CONFLICT, CLOSED -> { }
        }
    }
    private static void assemble(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        if (!FrontierV3SceneExecutor.demandExists(level, lease.handoffPosition())) return;
        FrontierV3SceneExecutor.BodyMaterialization bodies = FrontierV3SceneExecutor.materializeBodies(level, state, lease);
        if (bodies == FrontierV3SceneExecutor.BodyMaterialization.CONFLICT) { transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "body-conflict"); return; }
        if (bodies != FrontierV3SceneExecutor.BodyMaterialization.COMPLETE) return;
        FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "provision_serving_hot", lease, transition(runtime, lease.id(), SceneLeaseStatus.HOT, "hot"));
    }
    private static void serve(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        ProvisionServingSceneCause cause = FrontierSceneBehaviors.provisionServing(lease); SettlementProvision provision;
        try { provision = FrontierProvisionServingSceneSupport.require(state, cause); } catch (IllegalArgumentException terminal) { transition(runtime, lease.id(), SceneLeaseStatus.DRAINING, "draining"); return; }
        FrontierV3SceneDemand.Snapshot demand = FrontierV3SceneExecutor.demandSnapshot(level, lease.handoffPosition());
        if (FrontierV3SceneExecutor.drainAfterDemandHysteresis(runtime, lease.id(), level.getGameTime(), demand, FrontierV3SceneExecutor.playerWithinSafeRadius(level, lease))) { transition(runtime, lease.id(), SceneLeaseStatus.DRAINING, "demand-loss"); return; }
        if (!demand.active()) return;
        for (SceneMember member : lease.members()) {
            Entity entity = level.getEntity(member.entityId());
            if (!(entity instanceof Mob body) || !body.isAlive() || !FrontierV3SceneExecutor.recognizes(runtime, body)) { transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "recipient-conflict"); return; }
            if (level.getGameTime() % 20L == 0L) body.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (level.getGameTime() >= lease.handoffInstant().ticks() + OBSERVED_SERVING_TICKS) {
            SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
            FrontierV3DiagnosticTrace.recordScene(level.getServer(), "provision_serving_observed", lease,
                    submit(runtime, "observed", lease.id().value(), new SettlementProvisionConsumed(provision.settlementId(), allocation.issuedItemId(), allocation.count())));
        } else FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
    }
    private static CommandResult transition(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SceneLeaseId id, SceneLeaseStatus status, String phase) { return submit(runtime, phase, id.value(), new SceneLeaseTransition(id, status)); }
    private static CommandResult submit(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, String phase, String id, FrontierPayload payload) {
        var checkpoint = runtime.canonicalState().orElseThrow(); CommandId command = new CommandId("executor:provision-serving-" + phase + "-" + id.replace(':', '-'));
        return runtime.submit(new FrontierCommand(1, command, checkpoint.worldId(), checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(command), payload)).orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
    }
}
