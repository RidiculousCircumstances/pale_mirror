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
    // Minecraft collision movement settles an exact cell centre on either side of a one-tick
    // 0.2-step (normally 0.4 from centre).  A 0.4^2 cutoff made a body endlessly cross the
    // threshold without acknowledging the retained node.  This is observation tolerance only;
    // all targets remain exact topology/station cells.
    private static final double OBSERVED_POSITION_DISTANCE_SQR = 0.25D;
    /** One exact Hall station exposes eight non-overlapping standing cells around its serving core. */
    private static final int[][] SERVING_RING = {{-1, -1}, {0, -1}, {1, -1}, {-1, 0}, {1, 0}, {-1, 1}, {0, 1}, {1, 1}};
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
        var checkpoint = runtime.canonicalState().orElseThrow();
        SceneLeaseId id = new SceneLeaseId("lease:provision-serving-" + value.allocation().allocationId().value().substring("allocation:".length()) + "-r" + checkpoint.revision().value());
        List<SceneMember> members = value.allocation().recipientIds().stream().map(actor -> new SceneMember(actor, SceneLease.deterministicEntityId(checkpoint.worldId(), actor))).toList();
        SceneLease lease = SceneLease.forCause(id, checkpoint.worldId(), new ProvisionServingSceneCause(value.provision().settlementId(), value.allocation().allocationId()),
                value.provision().servingStation().orElseThrow().position(), checkpoint.instant(), checkpoint.revision().value(), SceneLeaseStatus.PREPARED,
                members, SceneLease.bodiesAboveSupportCells(value.memberPositions()), Set.of(), Optional.empty());
        if (FrontierSceneAdmission.available(state, value.allocation().recipientIds())) {
            submit(runtime, "prepare", lease.id().value(), new ProvisionServingSceneLeasePrepared(lease));
        } else handoff(level, runtime, state, lease);
        return true;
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
    /** Captures the already-visible exact recipients; serving never replaces an ambient carrier. */
    private static void handoff(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                FrontierWorldState state, SceneLease lease) {
        List<SceneMemberPosition> captures = new ArrayList<>();
        for (SceneMember member : lease.members()) {
            AmbientActorLease ambient = state.ambientLeases().get(member.actorId());
            if (ambient == null || ambient.status() == AmbientLeaseStatus.CLOSED) continue;
            if (ambient.status() != AmbientLeaseStatus.HOT) return;
            Entity entity = level.getEntity(member.entityId());
            if (!(entity instanceof Mob body) || !body.isAlive() || !FrontierV3AmbientActorExecutor.owned(body, member.actorId(), false)) return;
            captures.add(new SceneMemberPosition(member.actorId(), new io.farfrontier.palemirror.frontier.v3.model.BodyPosition(
                    body.getBlockX(), body.getBlockY(), body.getBlockZ()), new io.farfrontier.palemirror.frontier.v3.api.FixedScalar(
                    Math.round(body.getHealth() * io.farfrontier.palemirror.frontier.v3.api.FixedScalar.SCALE))));
        }
        if (captures.isEmpty()) return;
        Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.BodyPosition> positions = new LinkedHashMap<>(lease.memberPositions());
        captures.forEach(capture -> positions.put(capture.actorId(), capture.body()));
        SceneLease captured = lease.withMemberPositions(positions).withAmbientHandoff(captures.stream().map(SceneMemberPosition::actorId)
                .collect(java.util.stream.Collectors.toSet()));
        FrontierV3DiagnosticTrace.recordScene(level.getServer(), "provision_serving_handoff", captured,
                submit(runtime, "handoff", lease.id().value(), new ProvisionServingSceneLeaseHandoff(captured, captures)));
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
        Settlement settlement = state.bootstrap().settlements().stream().filter(candidate -> candidate.id().equals(provision.settlementId()))
                .findFirst().orElseThrow(() -> new IllegalStateException("provision serving settlement is missing"));
        SurfaceAnchor ingressPort = SettlementAccessPort.forHall(settlement.structures().stream()
                .filter(structure -> structure.kind() == StructureKind.HALL).findFirst().orElseThrow()).routeSurface();
        boolean allAtStation = true;
        boolean retainedIngressAhead = false;
        for (int index = 0; index < lease.members().size(); index++) {
            SceneMember member = lease.members().get(index);
            Entity entity = level.getEntity(member.entityId());
            if (!(entity instanceof Mob body) || !body.isAlive() || !FrontierV3SceneExecutor.recognizes(runtime, body)) { forgetDwell(runtime, lease.id()); transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "recipient-conflict"); return; }
            // The public apron has a one-body pedestrian edge at each corner.  Advancing every
            // retained recipient onto that same edge in one entity turn only makes vanilla body
            // collision decide which exact actor can progress.  Preserve the lease's stable
            // roster order as a single natural queue: the first unsettled member retains the
            // existing ingress edge, all later members wait on their own declared home surface.
            // This grants neither a new route nor semantic progress and leaves every actor/body
            // under the one population-owned lease.
            if (retainedIngressAhead) { allAtStation = false; continue; }
            // Homes lie on the immutable resident apron.  Advance only one declared ingress
            // edge at a time to the Hall route port; a direct line through a Hall wall is not
            // natural travel and must never become a serving shortcut.
            BlockPosition support = new BlockPosition(body.getBlockX(), body.getBlockY() - 1, body.getBlockZ());
            List<SurfaceAnchor> ingress;
            try { ingress = SettlementResidentIngressPlan.pathToHallRoute(state, settlement, support); }
            // Older retained fixtures can begin at a declared local scene surface rather than
            // the resident-apron topology.  They keep their already exact local path; ordinary
            // population homes use the Hall ingress above and never gain a terrain fallback.
            catch (IllegalArgumentException unavailable) { ingress = List.of(); }
            // Body coordinates are continuous while the immutable ingress topology is cell
            // based.  Recompiling from a body part-way through an edge makes that fractional
            // cell look like a non-topological endpoint, then silently falls into the legacy
            // local-station case below.  Retain the captured hand-off support as the topology
            // origin and select only its next not-yet-observed edge; this is still one declared
            // ingress edge at a time, never a direct Hall shortcut or a new route.
            try {
                BodyPosition captured = lease.memberPositions().get(member.actorId());
                if (captured != null) ingress = SettlementResidentIngressPlan.pathToHallRoute(state, settlement, captured.supportingSurface().support());
            } catch (IllegalArgumentException unavailable) { }
            SurfaceAnchor next = nextIngressStep(body, ingress);
            if (next != null) {
                // The target is the one exact next topology node. A one-turn command stops
                // inside the ordinary arrival radius, rather than re-crossing a cell centre
                // under a continuously refreshed target. It cannot select a bypass, route,
                // or later node.
                FrontierV3ControlledMobMotion.moveToward(level, body,
                        new Vec3(next.x() + .5D, next.y() + 1D, next.z() + .5D));
                allAtStation = false; retainedIngressAhead = true;
                continue;
            }
            Vec3 memberStation = stationPoint(level, lease, index, station, ingressPort);
            if (memberStation == null) { forgetDwell(runtime, lease.id()); transition(runtime, lease.id(), SceneLeaseStatus.CONFLICT, "serving-station-slot-unavailable"); return; }
            if (body.distanceToSqr(memberStation) > OBSERVED_POSITION_DISTANCE_SQR) {
                FrontierV3ControlledMobMotion.followContinuously(level, body, memberStation);
                allAtStation = false; retainedIngressAhead = true;
            }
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
    /**
     * Returns the immediate successor of the physically nearest retained ingress surface.
     *
     * <p>A Minecraft collision step can stop just across a one-cell centre.  Requiring it to
     * re-approach the preceding node then makes it shuttle over that centre forever.  The
     * closest observed node is still one member of the immutable path, and this method returns
     * only its adjacent successor; it neither searches world geometry nor permits a route skip.
     * The deterministic lowest index breaks the only possible local tie at a corner.</p>
     */
    private static SurfaceAnchor nextIngressStep(Mob body, List<SurfaceAnchor> ingress) {
        if (ingress.size() < 2) return null;
        int nearest = 0; double nearestDistance = Double.MAX_VALUE;
        for (int index = 0; index < ingress.size(); index++) {
            SurfaceAnchor candidate = ingress.get(index);
            double distance = body.distanceToSqr(new Vec3(candidate.x() + .5D, candidate.y() + 1D, candidate.z() + .5D));
            if (distance < nearestDistance) { nearest = index; nearestDistance = distance; }
        }
        return nearest + 1 < ingress.size() ? ingress.get(nearest + 1) : null;
    }
    private static long dwellSince(FrontierV3ServerRuntime<?, ?> runtime, SceneLeaseId leaseId, long gameTime) {
        Map<SceneLeaseId, Long> values = STATION_ARRIVED_SINCE.computeIfAbsent(runtime, ignored -> new LinkedHashMap<>());
        if (values.size() >= MAX_OBSERVED_SERVINGS && !values.containsKey(leaseId)) return gameTime;
        return values.computeIfAbsent(leaseId, ignored -> gameTime);
    }
    /** Each exact recipient retains one real floor cell around the semantic serving core. */
    private static Vec3 stationPoint(ServerLevel level, SceneLease lease, int index, BlockPos center, SurfaceAnchor ingressPort) {
        if (lease.members().size() == 1) return new Vec3(center.getX() + .5D, center.getY(), center.getZ() + .5D);
        if (lease.members().size() > SERVING_RING.length) throw new IllegalArgumentException("provision serving batch exceeds Hall standing capacity");
        int[] offset = java.util.Arrays.stream(SERVING_RING)
                .sorted(Comparator.<int[]>comparingLong(candidate -> {
                    long x = Math.subtractExact(Math.addExact(center.getX(), candidate[0]), ingressPort.x());
                    long z = Math.subtractExact(Math.addExact(center.getZ(), candidate[1]), ingressPort.z());
                    return Math.addExact(x * x, z * z);
                }).reversed().thenComparing(candidate -> candidate[0]).thenComparing(candidate -> candidate[1]))
                .toList().get(index);
        BlockPos floor = center.offset(offset[0], -1, offset[1]);
        BlockPos standing = FrontierV3StandingPosition.aboveExactFloor(level,
                new BlockPosition(floor.getX(), floor.getY(), floor.getZ()));
        return standing == null ? null : new Vec3(standing.getX() + .5D, standing.getY(), standing.getZ() + .5D);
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
