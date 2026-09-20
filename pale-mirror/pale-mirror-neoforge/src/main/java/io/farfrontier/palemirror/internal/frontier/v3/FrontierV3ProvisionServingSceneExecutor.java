package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Bounded naturally demanded class-F meal: exactly one issued batch, station and recipient set. */
final class FrontierV3ProvisionServingSceneExecutor {
    private static final long OBSERVED_SERVING_TICKS = 40L;
    private static final int MAX_OBSERVED_SERVINGS = 4_096;
    /**
     * This is deliberately only a loaded-world dwell barrier.  The durable serving stage and
     * its exact allocation remain in HumanPopulation/SceneLease; a canonical instant is not a
     * Minecraft game-time origin and must never be used as a shortcut around visible work.
     */
    private static final Map<FrontierV3ServerRuntime<?, ?>, Map<SceneLeaseId, Long>> STATION_ARRIVED_SINCE = new IdentityHashMap<>();
    private FrontierV3ProvisionServingSceneExecutor() { }
    static boolean tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null); if (state == null) return false;
        forgetInactiveDwell(runtime, state);
        Optional<SceneLease> active = state.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isProvisionServing)
                .filter(lease -> lease.status() != SceneLeaseStatus.CLOSED && lease.status() != SceneLeaseStatus.CONFLICT).min(Comparator.comparing(SceneLease::id));
        if (active.isPresent()) { execute(level, runtime, state, active.orElseThrow()); return true; }
        Optional<FrontierProvisionServingSceneSupport.Candidate> candidate = FrontierV3SceneDemand.firstDemandedCandidate(level,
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
        FrontierV3SceneExecutor.BodyMaterialization bodies = FrontierV3ActorCarrierFactory.materializeSceneBodies(
                FrontierV3ActorCarrierComposition.InventoryEntry.PROVISION_SERVING, level, state, lease);
        if (bodies == FrontierV3SceneExecutor.BodyMaterialization.CONFLICT) { transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "body-conflict"); return; }
        if (bodies != FrontierV3SceneExecutor.BodyMaterialization.COMPLETE) return;
        FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "provision_serving_hot", lease, transition(runtime, lease.id(), SceneLeaseStatus.HOT, "hot"));
    }
    private static void serve(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        ProvisionServingSceneCause cause = FrontierSceneBehaviors.provisionServing(lease); SettlementProvision provision;
        try { provision = FrontierProvisionServingSceneSupport.require(state, cause); } catch (IllegalArgumentException terminal) { transition(runtime, lease.id(), SceneLeaseStatus.DRAINING, "draining"); return; }
        FrontierV3SceneDemand.Snapshot demand = FrontierV3SceneExecutor.demandSnapshot(level, lease.handoffPosition());
        if (FrontierV3SceneExecutor.drainAfterDemandHysteresis(runtime, lease.id(), level.getGameTime(), demand, FrontierV3SceneExecutor.playerWithinSafeRadius(level, lease))) { forgetDwell(runtime, lease.id()); transition(runtime, lease.id(), SceneLeaseStatus.DRAINING, "demand-loss"); return; }
        if (!demand.active()) return;
        BlockPos station = FrontierV3StandingPosition.aboveExactFloor(level, provision.servingStation().orElseThrow().position());
        if (station == null) { forgetDwell(runtime, lease.id()); transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "serving-station-unavailable"); return; }
        Vec3 stationPoint = new Vec3(station.getX() + 0.5D, station.getY(), station.getZ() + 0.5D);
        boolean allAtStation = true;
        for (SceneMember member : lease.members()) {
            Entity entity = level.getEntity(member.entityId());
            if (!(entity instanceof Mob body) || !body.isAlive() || !FrontierV3SceneExecutor.recognizes(runtime, body)) { forgetDwell(runtime, lease.id()); transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "recipient-conflict"); return; }
            if (body.distanceToSqr(stationPoint) > 2.25D) { FrontierV3ControlledMobMotion.moveToward(level, body, stationPoint); allAtStation = false; }
            if (level.getGameTime() % 20L == 0L) body.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (!allAtStation) { forgetDwell(runtime, lease.id()); FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease); return; }
        long since = dwellSince(runtime, lease.id(), level.getGameTime());
        if (level.getGameTime() - since >= OBSERVED_SERVING_TICKS) {
            forgetDwell(runtime, lease.id());
            SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
            FrontierV3DiagnosticTrace.recordScene(level.getServer(), "provision_serving_observed", lease,
                    submit(runtime, "observed", lease.id().value(), new SettlementProvisionConsumed(provision.settlementId(), allocation.issuedItemId(), allocation.count())));
        } else FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
    }
    private static long dwellSince(FrontierV3ServerRuntime<?, ?> runtime, SceneLeaseId leaseId, long gameTime) {
        Map<SceneLeaseId, Long> values = STATION_ARRIVED_SINCE.computeIfAbsent(runtime, ignored -> new LinkedHashMap<>());
        if (values.size() >= MAX_OBSERVED_SERVINGS && !values.containsKey(leaseId)) return gameTime;
        return values.computeIfAbsent(leaseId, ignored -> gameTime);
    }
    private static void forgetDwell(FrontierV3ServerRuntime<?, ?> runtime, SceneLeaseId leaseId) {
        Map<SceneLeaseId, Long> values = STATION_ARRIVED_SINCE.get(runtime); if (values == null) return;
        values.remove(leaseId); if (values.isEmpty()) STATION_ARRIVED_SINCE.remove(runtime);
    }
    private static void forgetInactiveDwell(FrontierV3ServerRuntime<?, ?> runtime, FrontierWorldState state) {
        Map<SceneLeaseId, Long> values = STATION_ARRIVED_SINCE.get(runtime); if (values == null) return;
        values.keySet().removeIf(id -> { SceneLease lease = state.sceneLeases().get(id); return lease == null || lease.status() != SceneLeaseStatus.HOT || !FrontierSceneBehaviors.isProvisionServing(lease); });
        if (values.isEmpty()) STATION_ARRIVED_SINCE.remove(runtime);
    }
    private static CommandResult transition(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SceneLeaseId id, SceneLeaseStatus status, String phase) { return submit(runtime, phase, id.value(), new SceneLeaseTransition(id, status)); }
    private static CommandResult submit(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, String phase, String id, FrontierPayload payload) {
        var checkpoint = runtime.canonicalState().orElseThrow(); CommandId command = new CommandId("executor:provision-serving-" + phase + "-" + id.replace(':', '-'));
        return runtime.submit(new FrontierCommand(1, command, checkpoint.worldId(), checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(command), payload)).orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
    }
}
