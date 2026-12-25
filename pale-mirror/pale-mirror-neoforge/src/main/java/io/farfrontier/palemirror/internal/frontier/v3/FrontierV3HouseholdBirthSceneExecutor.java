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
    /** A bed-side interaction includes the two bed voxels and its physically clear approach cells. */
    private static final int CARE_INTERACTION_RADIUS_BLOCKS = 4;
    /** A real DUE receipt must remain observable before the next physical admission, including after restart. */
    private static final Map<FrontierV3ServerRuntime<?, ?>, Map<SubjectId, Long>> DUE_OBSERVED_SINCE = new IdentityHashMap<>();
    private FrontierV3HouseholdBirthSceneExecutor() { }

    /**
     * The exact-food receipt is an EFFECT boundary, so its matching one-time child observation
     * is composed in that same ordered physical stage. Scene turns retain/recover the parents;
     * they must not become a second pacing authority for an already-due permit.
     */
    static void observeDueBirths(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null);
        if (state == null) return;
        state.humanPopulation().birthJobs().values().stream().filter(job -> job.stage() == HouseholdBirthStage.DUE)
                .sorted(java.util.Comparator.comparing(ResidentBirthJob::id)).forEach(job -> state.sceneLeases().values().stream()
                        .filter(lease -> lease.status() == SceneLeaseStatus.HOT && FrontierSceneBehaviors.isHouseholdBirth(lease))
                        .filter(lease -> FrontierSceneBehaviors.householdBirth(lease).jobId().equals(job.id()))
                        .filter(lease -> dueObservationMatured(level, runtime, job))
                        .filter(lease -> exactLiveHousehold(level, runtime, lease))
                        .filter(lease -> householdAtCareStation(level, lease, job)).findFirst()
                        .ifPresent(lease -> observeBirth(level, runtime, state, lease, job)));
    }

    private static boolean dueObservationMatured(ServerLevel level, FrontierV3ServerRuntime<?, ?> runtime, ResidentBirthJob job) {
        long first = DUE_OBSERVED_SINCE.computeIfAbsent(runtime, ignored -> new java.util.HashMap<>())
                .computeIfAbsent(job.id(), ignored -> level.getGameTime());
        return level.getGameTime() - first >= 40L;
    }

    static boolean tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        FrontierWorldState state = runtime.decodedState().orElse(null);
        if (state == null) return false;
        Optional<SceneLease> active = state.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isHouseholdBirth)
                .filter(lease -> lease.status() != SceneLeaseStatus.CLOSED && lease.status() != SceneLeaseStatus.CONFLICT)
                .min(Comparator.comparing(SceneLease::id));
        if (active.isPresent()) {
            SceneLease lease = active.orElseThrow();
            execute(level, runtime, state, lease); return true;
        }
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

    private static boolean exactLiveHousehold(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, SceneLease lease) {
        return lease.members().stream().allMatch(member -> {
            Entity entity = level.getEntity(member.entityId());
            // Recovery has already admitted the exact persisted lease/body pair before it
            // restores HOT. The UUID is the non-forgeable member identity here; do not reject
            // that same recovered body merely because an old presentation declaration has not
            // yet been re-observed on the first post-restart executor turn.
            return entity instanceof Mob body && body.isAlive() && member.entityId().equals(body.getUUID());
        });
    }

    /** The receipt is durable, but the child is admitted only at the retained home's declared bedside. */
    private static boolean householdAtCareStation(ServerLevel level, SceneLease lease, ResidentBirthJob job) {
        BlockPos station = FrontierV3StandingPosition.aboveExactFloor(level, job.position());
        return station != null && lease.members().stream().allMatch(member -> {
            Entity entity = level.getEntity(member.entityId());
            return entity instanceof Mob body && body.isAlive() && member.entityId().equals(body.getUUID())
                    && body.blockPosition().closerThan(station, CARE_INTERACTION_RADIUS_BLOCKS);
        });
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
            submit(runtime, "household-birth-draining", lease.id().value(), new SceneLeaseTransition(lease.id(), SceneLeaseStatus.DRAINING)); return;
        }
        // Demand admits and may later release the HOT scene, but it cannot strand an exact
        // household after its durable food receipt has made birth due. The same retained bodies
        // finish that already-admitted bedside observation through a restart; a not-yet-due
        // care scene still waits for ordinary player demand.
        if (!demand.active() && job.stage() != HouseholdBirthStage.DUE) return;
        BlockPos careStation = FrontierV3StandingPosition.aboveExactFloor(level, job.position());
        if (careStation == null) { conflict(level, runtime, lease, "care-station-unavailable"); return; }
        net.minecraft.world.phys.Vec3 carePoint = new net.minecraft.world.phys.Vec3(careStation.getX() + 0.5D, careStation.getY(), careStation.getZ() + 0.5D);
        boolean allAtCareStation = true;
        for (int index = 0; index < lease.members().size(); index++) {
            SceneMember member = lease.members().get(index);
            Entity entity = level.getEntity(member.entityId());
            // A post-restart DUE permit remains owned by this exact persisted body while the
            // shared carrier recognizer re-establishes its presentation stamp.  UUID/aliveness
            // is sufficient only for that already-durable hand-off; ordinary CARE remains strict.
            boolean retainedDueBody = job.stage() == HouseholdBirthStage.DUE && bodyIdentity(entity, member);
            if (!(entity instanceof Mob body) || !body.isAlive() || (!retainedDueBody && !FrontierV3SceneExecutor.recognizes(runtime, body))) { conflict(level, runtime, lease, "hot-body-unavailable"); return; }
            net.minecraft.world.phys.Vec3 memberCarePoint = carePoint(lease, index, carePoint);
            // Care is retained at the one declared home/bed station, but it is a household
            // interaction rather than a single-block collision contest. A bed's head/foot and
            // clear approach cells span its local bedside envelope. The block-position check is
            // intentional: it observes the ordinary collision-resolved body rather than an
            // entity-height-dependent centre point, while still refusing a body elsewhere in
            // the household scene.
            if (!body.blockPosition().closerThan(careStation, CARE_INTERACTION_RADIUS_BLOCKS)) {
                FrontierV3ControlledMobMotion.moveToward(level, body, memberCarePoint); allAtCareStation = false;
            }
            if (level.getGameTime() % 20L == 0L) body.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        // The durable food receipt makes this permit DUE. Its serving scene already observed
        // the exact food hand-off; once the same retained household is physically bedside, the
        // population observation is immediate rather than paced by a second volatile clock.
        // A restart before command acceptance sees the same UUID and cannot create a second
        // child; UNKNOWN leases use the ordinary recovery path before reaching this point.
        if (!allAtCareStation) { FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease); return; }
        FrontierV3SceneExecutor.rememberObserved(level, runtime, state, lease);
    }

    /** Distinct walk-up positions keep the same household bodies from collision-blocking one shared care station. */
    private static net.minecraft.world.phys.Vec3 carePoint(SceneLease lease, int index, net.minecraft.world.phys.Vec3 center) {
        int count = lease.members().size();
        if (count == 1) return center;
        double angle = (Math.PI * 2.0D * index) / count;
        return center.add(Math.cos(angle) * 0.65D, 0.0D, Math.sin(angle) * 0.65D);
    }

    private static boolean bodyIdentity(Entity entity, SceneMember member) {
        return entity instanceof Mob body && body.isAlive() && member.entityId().equals(body.getUUID());
    }

    private static void observeBirth(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                     FrontierWorldState state, SceneLease lease, ResidentBirthJob job) {
        java.util.UUID newbornId = SceneLease.deterministicEntityId(lease.worldId(), job.resident().id());
        net.minecraft.world.entity.Entity existing = level.getEntity(newbornId);
        if (existing == null) {
            BlockPos position = new BlockPos(job.position().x(), job.position().y() + 1, job.position().z());
            if (!level.hasChunkAt(position)) return;
            Villager newborn = EntityType.VILLAGER.create(level);
            if (newborn == null) return;
            newborn.setUUID(newbornId); newborn.setPos(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D);
            newborn.setPersistenceRequired(); newborn.setNoAi(true);
            newborn.getPersistentData().putString(FrontierV3AmbientActorExecutor.ACTOR_KEY, job.resident().id().value());
            newborn.getPersistentData().putString(FrontierV3AmbientActorExecutor.KIND_KEY, "RESIDENT");
            FrontierV3ActorCarrierComposition.stamp(newborn, newbornDeclaration(lease, job, newbornId));
            // Entity admission can legitimately defer for one server turn while a naturally
            // loaded chunk finishes its entity-manager registration.  Keep the same retained
            // UUID and care lease, then retry; only a present foreign body is a conflict.
            if (!level.addFreshEntity(newborn)) return;
        } else if (!newbornOwnedByPermit(existing, lease, job, newbornId)) {
            conflict(level, runtime, lease, "newborn-body-conflict"); return;
        }
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "household_birth_observed", lease,
                submit(runtime, "household-birth-observed", lease.id().value(), new HouseholdBirthObserved(job.id(), lease.id(), newbornId)));
    }

    /** The pre-canonical body has one explicit scene-owned epoch; it is never guessed from its entity class. */
    private static FrontierV3ActorCarrierComposition.Declaration newbornDeclaration(SceneLease lease, ResidentBirthJob job, java.util.UUID newbornId) {
        return new FrontierV3ActorCarrierComposition.Declaration(job.resident().id(), FrontierV3ActorCarrierComposition.ActorKind.RESIDENT,
                FrontierV3ActorCarrierComposition.Owner.SCENE_LEASE, newbornId,
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, lease.revision(), 1L);
    }

    private static boolean newbornOwnedByPermit(Entity entity, SceneLease lease, ResidentBirthJob job, java.util.UUID newbornId) {
        return entity instanceof Villager && !entity.isRemoved()
                && FrontierV3ActorCarrierComposition.owns(entity, newbornDeclaration(lease, job, newbornId));
    }

    /**
     * Source-world admission fires before {@link ServerLevel#getEntity(java.util.UUID)} exposes
     * a fresh child.  The firewall may retain this one body only when its durable DUE permit,
     * HOT household lease, deterministic UUID and stamped carrier declaration agree exactly.
     */
    static boolean recognizesDueNewborn(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, Entity entity) {
        FrontierWorldState state = runtime.decodedState().orElse(null);
        if (state == null) return false;
        return state.humanPopulation().birthJobs().values().stream().filter(job -> job.stage() == HouseholdBirthStage.DUE)
                .anyMatch(job -> state.sceneLeases().values().stream()
                        .filter(lease -> lease.status() == SceneLeaseStatus.HOT && FrontierSceneBehaviors.isHouseholdBirth(lease))
                        .filter(lease -> FrontierSceneBehaviors.householdBirth(lease).jobId().equals(job.id()))
                        .anyMatch(lease -> newbornOwnedByPermit(entity, lease, job,
                                SceneLease.deterministicEntityId(lease.worldId(), job.resident().id()))));
    }

    /** Converts only the exact completed permit's retained physical child into the next ambient epoch. */
    static boolean adoptObservedNewbornForAmbient(Entity entity, FrontierWorldState state, SubjectId actorId, AmbientActorLease ambient) {
        List<ResidentBirthJob> completed = state.humanPopulation().birthJobs().values().stream()
                .filter(job -> job.stage() == HouseholdBirthStage.COMPLETED && job.resident().id().equals(actorId)).toList();
        if (completed.size() != 1 || !(entity instanceof Villager) || entity.isRemoved()
                || !SceneLease.deterministicEntityId(state.bootstrap().worldId(), actorId).equals(entity.getUUID())) return false;
        FrontierV3ActorCarrierComposition.Declaration declaration = FrontierV3AmbientActorExecutor.carrierDeclaration(state, actorId,
                FrontierV3ActorCarrierComposition.Owner.AMBIENT_LEASE, entity.getUUID(),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, ambient.revision(), 1L);
        FrontierV3ActorCarrierComposition.stamp(entity, declaration);
        entity.getPersistentData().putString(FrontierV3AmbientActorExecutor.ACTOR_KEY, actorId.value());
        entity.getPersistentData().putString(FrontierV3AmbientActorExecutor.KIND_KEY, "RESIDENT");
        return true;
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
