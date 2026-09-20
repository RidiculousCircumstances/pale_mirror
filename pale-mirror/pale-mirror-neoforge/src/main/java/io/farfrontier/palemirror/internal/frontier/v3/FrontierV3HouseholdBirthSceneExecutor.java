package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Naturally loaded class-F care scene for one retained household birth permit.
 * The scene owns only exact parent bodies and the physical-food admission boundary; canonical
 * resident creation remains the PopulationBirthProcess reducer after its observed receipt.
 */
final class FrontierV3HouseholdBirthSceneExecutor {
    private static final long MINIMUM_OBSERVED_CARE_TICKS = 40L;
    private static final int MAX_OBSERVED_CARE = 4_096;
    /** Volatile dwell timing only; the retained birth permit/lease is canonical authority. */
    private static final Map<FrontierV3ServerRuntime<?, ?>, Map<SceneLeaseId, Long>> CARE_ARRIVED_SINCE = new IdentityHashMap<>();
    private FrontierV3HouseholdBirthSceneExecutor() { }

    static boolean tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null);
        if (state == null) return false;
        forgetInactiveCare(runtime, state);
        Optional<SceneLease> active = state.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isHouseholdBirth)
                .filter(lease -> lease.status() != SceneLeaseStatus.CLOSED && lease.status() != SceneLeaseStatus.CONFLICT)
                .min(Comparator.comparing(SceneLease::id));
        if (active.isPresent()) { execute(level, runtime, state, active.orElseThrow()); return true; }
        Optional<FrontierHouseholdBirthSceneSupport.Candidate> candidate = FrontierV3SceneDemand.firstDemandedCandidate(level,
                FrontierHouseholdBirthSceneSupport.candidates(state), FrontierHouseholdBirthSceneSupport.Candidate::birthPosition);
        if (candidate.isEmpty()) return false;
        FrontierHouseholdBirthSceneSupport.Candidate birth = candidate.orElseThrow(); SceneLease lease = lease(runtime, birth);
        if (FrontierSceneAdmission.available(state, birth.memberPositions().keySet())) {
            submit(runtime, "household-birth-prepare", lease.id().value(), new HouseholdBirthSceneLeasePrepared(lease));
        } else handoff(level, runtime, state, lease);
        return true;
    }

    private static SceneLease lease(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierHouseholdBirthSceneSupport.Candidate candidate) {
        var checkpoint = runtime.canonicalState().orElseThrow(() -> new IllegalStateException("v3 runtime is inactive"));
        String suffix = candidate.jobId().value().substring("job:resident-birth-".length());
        SceneLeaseId id = new SceneLeaseId("lease:household-birth-" + suffix + "-r" + checkpoint.revision().value());
        List<SceneMember> members = candidate.memberPositions().keySet().stream().sorted()
                .map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(checkpoint.worldId(), id, actor))).toList();
        return SceneLease.forCause(id, checkpoint.worldId(), new HouseholdBirthSceneCause(candidate.jobId()), candidate.birthPosition(), checkpoint.instant(),
                checkpoint.revision().value(), SceneLeaseStatus.PREPARED, members, SceneLease.bodiesAboveSupportCells(candidate.memberPositions()), Set.of(), Optional.empty());
    }

    private static void execute(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        FrontierV3SceneExecutor.requireRegisteredSceneTurn(lease);
        switch (lease.status()) {
            case PREPARED -> assemble(level, runtime, state, lease);
            case HOT -> care(level, runtime, state, lease);
            case DRAINING -> FrontierV3SceneExecutor.release(level, runtime, lease);
            case UNKNOWN_AFTER_RESTART -> FrontierV3SceneExecutor.reclaim(level, runtime, state, lease);
            case CONFLICT, CLOSED -> { }
        }
    }

    private static void assemble(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        if (!FrontierV3SceneExecutor.demandExists(level, lease.handoffPosition())) return;
        FrontierV3SceneExecutor.BodyMaterialization bodies = FrontierV3ActorCarrierFactory.materializeSceneBodies(
                FrontierV3ActorCarrierComposition.InventoryEntry.HOUSEHOLD_BIRTH, level, state, lease);
        if (bodies == FrontierV3SceneExecutor.BodyMaterialization.CONFLICT) { conflict(level, runtime, lease, "prepared-body-conflict"); return; }
        if (bodies != FrontierV3SceneExecutor.BodyMaterialization.COMPLETE) return;
        FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "household_birth_hot", lease,
                submit(runtime, "household-birth-hot", lease.id().value(), new SceneLeaseTransition(lease.id(), SceneLeaseStatus.HOT)));
    }

    private static void care(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        ResidentBirthJob job = state.humanPopulation().birthJobs().get(FrontierSceneBehaviors.householdBirth(lease).jobId());
        // A death/interruption is canonically atomic with its ActorCondition.  The retained
        // scene then gets exactly one ordinary drain path; it must not attempt to re-admit a
        // terminal permit or throw from the server tick before that release can occur.
        if (job == null || HumanPopulation.terminalBirth(job)
                || (job.stage() != HouseholdBirthStage.CARE && job.stage() != HouseholdBirthStage.DUE)) {
            submit(runtime, "household-birth-draining", lease.id().value(), new SceneLeaseTransition(lease.id(), SceneLeaseStatus.DRAINING)); return;
        }
        FrontierV3SceneDemand.Snapshot demand = FrontierV3SceneExecutor.demandSnapshot(level, lease.handoffPosition());
        if (FrontierV3SceneExecutor.drainAfterDemandHysteresis(runtime, lease.id(), level.getGameTime(), demand,
                FrontierV3SceneExecutor.playerWithinSafeRadius(level, lease))) {
            forgetCare(runtime, lease.id());
            submit(runtime, "household-birth-draining", lease.id().value(), new SceneLeaseTransition(lease.id(), SceneLeaseStatus.DRAINING)); return;
        }
        if (!demand.active()) return;
        BlockPos careStation = FrontierV3StandingPosition.aboveExactFloor(level, job.position());
        if (careStation == null) { forgetCare(runtime, lease.id()); conflict(level, runtime, lease, "care-station-unavailable"); return; }
        net.minecraft.world.phys.Vec3 carePoint = new net.minecraft.world.phys.Vec3(careStation.getX() + 0.5D, careStation.getY(), careStation.getZ() + 0.5D);
        boolean allAtCareStation = true;
        for (SceneMember member : lease.members()) {
            Entity entity = level.getEntity(member.entityId());
            if (!(entity instanceof Mob body) || !FrontierV3SceneExecutor.recognizes(runtime, body) || !body.isAlive()) { forgetCare(runtime, lease.id()); conflict(level, runtime, lease, "hot-body-unavailable"); return; }
            if (body.distanceToSqr(carePoint) > 2.25D) { FrontierV3ControlledMobMotion.moveToward(level, body, carePoint); allAtCareStation = false; }
            if (level.getGameTime() % 20L == 0L) body.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        // The durable food receipt makes this permit DUE.  The final population transition is
        // intentionally not timed: retain the exact parents at the named household care site,
        // create one deterministic newborn body, then submit the observation that names it.
        // A restart before the command is accepted sees the same UUID and cannot create a
        // second child; a restart with an UNKNOWN lease is handled by ordinary scene recovery.
        if (!allAtCareStation) { forgetCare(runtime, lease.id()); FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease); return; }
        if (job.stage() == HouseholdBirthStage.DUE && level.getGameTime() - careSince(runtime, lease.id(), level.getGameTime()) >= MINIMUM_OBSERVED_CARE_TICKS) {
            forgetCare(runtime, lease.id());
            observeBirth(level, runtime, state, lease, job);
            return;
        }
        FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
    }

    private static long careSince(FrontierV3ServerRuntime<?, ?> runtime, SceneLeaseId leaseId, long gameTime) {
        Map<SceneLeaseId, Long> values = CARE_ARRIVED_SINCE.computeIfAbsent(runtime, ignored -> new LinkedHashMap<>());
        if (values.size() >= MAX_OBSERVED_CARE && !values.containsKey(leaseId)) return gameTime;
        return values.computeIfAbsent(leaseId, ignored -> gameTime);
    }
    private static void forgetCare(FrontierV3ServerRuntime<?, ?> runtime, SceneLeaseId leaseId) {
        Map<SceneLeaseId, Long> values = CARE_ARRIVED_SINCE.get(runtime); if (values == null) return;
        values.remove(leaseId); if (values.isEmpty()) CARE_ARRIVED_SINCE.remove(runtime);
    }
    private static void forgetInactiveCare(FrontierV3ServerRuntime<?, ?> runtime, FrontierWorldState state) {
        Map<SceneLeaseId, Long> values = CARE_ARRIVED_SINCE.get(runtime); if (values == null) return;
        values.keySet().removeIf(id -> { SceneLease lease = state.sceneLeases().get(id); return lease == null || lease.status() != SceneLeaseStatus.HOT || !FrontierSceneBehaviors.isHouseholdBirth(lease); });
        if (values.isEmpty()) CARE_ARRIVED_SINCE.remove(runtime);
    }

    private static void observeBirth(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                     FrontierWorldState state, SceneLease lease, ResidentBirthJob job) {
        java.util.UUID newbornId = SceneLease.deterministicEntityId(lease.worldId(), job.resident().id());
        net.minecraft.world.entity.Entity existing = level.getEntity(newbornId);
        if (existing == null) {
            BlockPos position = new BlockPos(job.position().x(), job.position().y() + 1, job.position().z());
            if (!level.hasChunkAt(position) || !level.noCollision(new net.minecraft.world.phys.AABB(position))) return;
            Villager newborn = EntityType.VILLAGER.create(level);
            if (newborn == null) return;
            newborn.setUUID(newbornId); newborn.setPos(job.position().x() + 0.5D, job.position().y() + 1.0D, job.position().z() + 0.5D);
            newborn.setPersistenceRequired(); newborn.setNoAi(true);
            newborn.getPersistentData().putString(FrontierV3AmbientActorExecutor.ACTOR_KEY, job.resident().id().value());
            newborn.getPersistentData().putString(FrontierV3AmbientActorExecutor.KIND_KEY, "RESIDENT");
            if (!level.addFreshEntity(newborn)) { conflict(level, runtime, lease, "newborn-body-conflict"); return; }
        } else if (!(existing instanceof Villager newborn) || newborn.isRemoved()
                || !FrontierV3AmbientActorExecutor.owned(newborn, job.resident().id(), false)) {
            conflict(level, runtime, lease, "newborn-body-conflict"); return;
        }
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "household_birth_observed", lease,
                submit(runtime, "household-birth-observed", lease.id().value(), new HouseholdBirthObserved(job.id(), lease.id(), newbornId)));
    }

    private static void handoff(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, FrontierWorldState state, SceneLease lease) {
        List<SceneMemberPosition> captures = new ArrayList<>();
        for (SceneMember member : lease.members()) {
            AmbientActorLease ambient = state.ambientLeases().get(member.actorId());
            if (ambient == null || ambient.status() == AmbientLeaseStatus.CLOSED) continue;
            if (ambient.status() != AmbientLeaseStatus.HOT) return;
            Entity entity = level.getEntity(member.entityId());
            if (!(entity instanceof Mob body) || !body.isAlive() || !FrontierV3AmbientActorExecutor.owned(body, member.actorId(), false)) return;
            captures.add(new SceneMemberPosition(member.actorId(), new BodyPosition(body.getBlockX(), body.getBlockY(), body.getBlockZ()),
                    new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(Math.round(body.getHealth() * io.farfrontier.palemirror.frontier.v3.api.FixedScalar.SCALE))));
        }
        if (!captures.isEmpty()) {
            SceneLease captured = lease.withAmbientHandoff(captures.stream().map(SceneMemberPosition::actorId).collect(java.util.stream.Collectors.toSet()));
            FrontierV3DiagnosticTrace.recordScene(level.getServer(), "household_birth_handoff", lease,
                    submit(runtime, "household-birth-handoff", lease.id().value(), new HouseholdBirthSceneLeaseHandoff(captured, captures)));
        }
    }

    private static void conflict(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SceneLease lease, String reason) {
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "household_birth_conflict:" + reason, lease,
                submit(runtime, "household-birth-conflict", lease.id().value(), new SceneLeaseTransition(lease.id(), SceneLeaseStatus.CONFLICT)));
    }

    private static io.farfrontier.palemirror.frontier.v3.api.CommandResult submit(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                                                                    String phase, String id, io.farfrontier.palemirror.frontier.v3.api.FrontierPayload payload) {
        return FrontierV3CommandSubmission.submit(runtime, phase, id, payload);
    }
}
