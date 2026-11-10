package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;

import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Exact candidate and validation boundary for one actor-owned field-work scene. */
public final class FrontierResourceSiteHarvestSceneSupport {
    static boolean mayResumeWork(FrontierWorldState state, HumanAssignment assignment) {
        ResourceSiteHarvestJob job = assignmentJob(state, assignment);
        return state.resourceSites().site(job.siteId()).phase() == ResourceSitePhase.HARVESTING
                && !FieldEquipment.waitingForStorage(state, job)
                && (!job.deliveryDue() || ResourceSiteHarvestCargo.deliveryCapacityAvailable(state, job));
    }
    private FrontierResourceSiteHarvestSceneSupport() { }
    /** Cancels only unstarted work admission after its exact execution yielded.
     * The independent body may already be running under a previous scope. */
    public static boolean yieldedPreparation(FrontierWorldState state, SceneLease lease) {
        if (lease.status() != SceneLeaseStatus.PREPARED || !FrontierSceneBehaviors.isResourceSiteHarvest(lease)
                || lease.members().size() != 1 || !lease.ambientHandoffActorIds().isEmpty()
                || lease.recoveryEvidence().isPresent() || FrontierSceneLeaseStateSupport.hasBoundSceneHand(state, lease)) return false;
        var cause = FrontierSceneBehaviors.resourceSiteHarvest(lease);
        var site = state.resourceSites().sites().get(cause.siteId());
        var job = site == null ? null : site.harvestJob(cause.jobId()).orElse(null);
        return job != null && lease.members().getFirst().actorId().equals(job.workerId())
                && !job.hasPendingPhysicalWork() && !state.resourceSites().harvestMutationPending(job)
                && state.actorExecutions().retainsSuspended(job.workerId(),
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FIELD_HARVEST, job.id());
    }
    static Set<SubjectId> resumeWakeKeys(FrontierWorldState state, HumanAssignment assignment) {
        ResourceSiteHarvestJob job = assignmentJob(state, assignment);
        var keys = new java.util.HashSet<SubjectId>();
        keys.add(job.id()); keys.add(job.siteId()); keys.add(job.outputSlot().containerId());
        keys.add(job.equipment().itemId()); keys.add(job.equipment().source().containerId());
        job.equipment().returnTarget().ifPresent(target -> keys.add(target.containerId()));
        return Set.copyOf(keys);
    }

    /** Holding cargo does not entitle a capacity-blocked worker to monopolize the depot. */
    static boolean waitingForServiceResource(FrontierWorldState state, HumanAssignment assignment) {
        ResourceSiteHarvestJob job = assignmentJob(state, assignment);
        return (FieldEquipment.waitingForStorage(state, job)
                || job.deliveryDue() && !ResourceSiteHarvestCargo.deliveryCapacityAvailable(state, job))
                && ServiceAccessCoordinator.turnoverPoint(state, assignment.residentId()).isPresent();
    }

    /** Declared assignment identity is independent of interruption readiness or cargo volume. */
    private static ResourceSiteHarvestJob assignmentJob(FrontierWorldState state, HumanAssignment assignment) {
        if (assignment.kind() != HumanAssignmentKind.FIELD_HARVEST)
            throw new IllegalArgumentException("field checkpoint requires a declared field assignment");
        var job = state.resourceSites().harvestJob(assignment.ownerId().orElseThrow()).orElseThrow(
                () -> new IllegalArgumentException("field checkpoint lost its exact job"));
        if (!job.workerId().equals(assignment.residentId()))
            throw new IllegalArgumentException("field checkpoint names a foreign worker");
        return job;
    }
    /** Field owner proves its own safe stop; generic execution never reads crop stages. */
    static ActivityExecutionCheckpoint executionCheckpoint(FrontierWorldState state, HumanAssignment assignment) {
        var job = assignmentJob(state, assignment);
        return new ActivityExecutionCheckpoint(state, assignment, HarvestActivityCapability.checkpointStatus(state, job));
    }

    static Optional<ActorCarriedResources.Presentation> carriedResources(FrontierWorldState state, HumanAssignment assignment) {
        // Cargo accounting validates ownership; it does not decide whether work can yield.
        var job = assignmentJob(state, assignment);
        if (!state.inventory().fungibleResources().accounts().containsKey(job.actorAccountId())) return Optional.empty();
        var carried = new ActorCarriedResources.Presentation(job.workerId(), job.actorAccountId(),
                new ActorItemSlot.Hand(ActorContainerItemOrder.Hand.OFF));
        carried.requireAccount(state.inventory().fungibleResources());
        return Optional.of(carried);
    }

    /**
     * Complete, bounded and stable inventory of canonical candidates.
     *
     * <p>This boundary deliberately knows nothing about loaded chunks or players.  A physical
     * executor must evaluate demand for every member of this inventory; choosing the global
     * first candidate before doing so would let an unloaded field suppress an observed one.</p>
     */
    public static List<Candidate> candidates(FrontierWorldState state) {
        return state.resourceSites().sites().values().stream().sorted(java.util.Comparator.comparing(ResourceSiteLifecycle::siteId))
                .flatMap(site -> site.harvestJobs().values().stream())
                .map(job -> candidate(state, job)).flatMap(Optional::stream).toList();
    }

    public static Optional<Candidate> candidate(FrontierWorldState state, ResourceSiteHarvestJob job) {
        return candidate(state, job, true);
    }
    private static Optional<Candidate> candidate(FrontierWorldState state, ResourceSiteHarvestJob job, boolean rejectExistingScene) {
        if ((rejectExistingScene && hasNonClosedScene(state, job))
                || state.humanPopulation().meals().containsKey(job.workerId())
                || state.actorMovements().containsKey(job.workerId())) return Optional.empty();
        // An exact physical-effect lifecycle is not a scene-readiness bit.  Before F0.2, the
        // retained traversal may use a PREPARED intent but must leave its non-replayable effect
        // unbegun; after F0.2 the process-owned effect admission supplies RUNNING instead.
        // This remains process policy, not a generic scene-family branch.
        if (!ResourceSitePhysicalIntentStateSupport.admitsTraversal(state.physicalIntents().get(job.intentId()))) return Optional.empty();
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(job.siteId());
        if (lifecycle.phase() != ResourceSitePhase.HARVESTING
                || lifecycle.harvestJob(job.id()).filter(job::equals).isEmpty()) return Optional.empty();
        if (!job.hasPendingPhysicalWork()
                && !HarvestStorageReplacement.retainedAvailable(state, job)) return Optional.empty();
        ResourceSite site = state.resourceSite(job.siteId());
        ActorLocation worker = state.actorLocations().get(job.workerId());
        if (site == null || !FacilityFunctionAvailability.mayUse(state, site.facilityId())
                || worker == null || worker.condition().status() != ActorLifeStatus.ALIVE) return Optional.empty();
        HumanAssignment assignment = HumanAssignmentProjection.compile(state).assignment(job.workerId());
        if (assignment.kind() != HumanAssignmentKind.FIELD_HARVEST || !assignment.ownerId().equals(Optional.of(job.id()))) return Optional.empty();
        // A completed crop cursor still owns the retained delivery journey. Demand follows
        // that worker's canonical station, not the now-distant last crop. No crop work is
        // reopened when a player first reaches the worker near the depot. A worker
        // already at a delivery station still needs a HOT scope for hand/chest effects.
        boolean workerSide = followsWorker(job);
        int demandCropIndex = workerSide
                ? Math.max(0, job.progress().lastCompletedCropSlotIndex()) : job.progress().nextCropSlotIndex();
        BodyPosition body = worker.body();
        BlockPosition crop = workerSide
                ? new BlockPosition(body.x(), body.y(), body.z()) : site.cropSlots().get(demandCropIndex);
        BlockPosition workerSurface = worker.supportingSurface().support();
        if (!state.bootstrap().bounds().contains(workerSurface)) return Optional.empty();
        return Optional.of(new Candidate(job.id(), job.siteId(), job.workerId(), demandCropIndex, crop,
                Map.of(job.workerId(), workerSurface)));
    }

    /** The same exact scope follows service travel at admission and throughout its HOT lifetime. */
    public static boolean followsWorker(ResourceSiteHarvestJob job) {
        return FieldEquipment.transferring(job) || job.navigationBlock().isPresent()
                || job.progress().complete() || job.returningForBatch();
    }

    public static BlockPosition demandPosition(FrontierWorldState state, ResourceSiteHarvestJob job) {
        if (!followsWorker(job)) return state.resourceSite(job.siteId()).cropSlots().get(job.progress().nextCropSlotIndex());
        var body = state.actorLocations().get(job.workerId()).body();
        return new BlockPosition(body.x(), body.y(), body.z());
    }

    public static ResourceSiteHarvestJob require(FrontierWorldState state, ResourceSiteHarvestSceneCause cause) {
        return activeJob(state, cause)
                .orElseThrow(() -> new IllegalArgumentException("resource-site harvest scene has no active harvest job"));
    }

    /**
     * The terminal output receipt consumes the active job before the same HOT body's DRAINING
     * scene can publish its body-exit receipt.  That is a valid one-tick ownership boundary,
     * not an invitation to invent a new farmer or a new field owner. Growth may advance
     * while body release waits; the exact predecessor relation, not growth stage zero,
     * retains authority throughout the immediately succeeding unassigned growth epoch.
     */
    public static boolean isTerminalReceiptRelease(FrontierWorldState state, ResourceSiteHarvestSceneCause cause) {
        return activeJob(state, cause).isEmpty() && terminalReceiptSite(state.bootstrap(), state.resourceSites(), cause) != null;
    }

    /** Validation overload for the scene-state constructor, before a complete world state exists. */
    public static boolean isTerminalReceiptRelease(FrontierBootstrap bootstrap, ResourceSiteState resourceSites,
                                                   ResourceSiteHarvestSceneCause cause) {
        ResourceSiteLifecycle lifecycle = resourceSites.sites().get(cause.siteId());
        return lifecycle != null && lifecycle.harvestJob(cause.jobId()).isEmpty()
                && terminalReceiptSite(bootstrap, resourceSites, cause) != null;
    }

    private static Optional<ResourceSiteHarvestJob> activeJob(FrontierWorldState state, ResourceSiteHarvestSceneCause cause) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().sites().get(cause.siteId());
        return lifecycle == null ? Optional.empty() : lifecycle.harvestJob(cause.jobId()).filter(job -> job.siteId().equals(cause.siteId()));
    }

    public static SubjectId owner(FrontierWorldState state, ResourceSiteHarvestSceneCause cause) {
        return site(state, cause).settlementId();
    }

    /** Exact active or retained terminal owner; never reconstruct a consumed job. */
    public static ResourceSite site(FrontierWorldState state, ResourceSiteHarvestSceneCause cause) {
        ResourceSiteHarvestJob job = activeJob(state, cause).orElse(null);
        ResourceSite site = job == null ? terminalReceiptSite(state.bootstrap(), state.resourceSites(), cause)
                : state.resourceSite(job.siteId());
        if (site == null) throw new IllegalArgumentException("resource-site harvest scene has an unknown field");
        return site;
    }

    /**
     * Returns the immutable site only for the exact completed predecessor retained by the
     * current unassigned successor epoch. The lifecycle-owned lineage is the authoritative
     * relation: a stale, foreign, or later successor scene cannot borrow this terminal-release
     * exception by reconstructing a plausible identifier from a site and epoch.
     */
    static ResourceSite terminalReceiptSite(FrontierBootstrap bootstrap, ResourceSiteState resourceSites,
                                                    ResourceSiteHarvestSceneCause cause) {
        ResourceSiteLifecycle lifecycle = resourceSites.sites().get(cause.siteId());
        if (lifecycle == null || lifecycle.harvestJob(cause.jobId()).isPresent()
                || lifecycle.harvestLineages().values().stream().noneMatch(lineage ->
                        lineage.predecessorJobId().equals(cause.jobId()))) return null;
        return resourceSites.descriptor(bootstrap, cause.siteId());
    }

    /**
     * Requires the sole HOT process scope and its exact living canonical participant.
     * A different harvest lease, a second member or merely a similarly named HOT scene is not
     * evidence for this worker's checkpoint.
     */
    public static SceneLease requireHotLease(FrontierWorldState state, ResourceSiteHarvestJob job, SceneLeaseId leaseId) {
        return requireParticipantLease(state, job, leaseId, java.util.Set.of(SceneLeaseStatus.HOT));
    }

    /** An already applied hand acknowledgement survives loss of presentation demand.
     * This admits no work, movement, resource issuance or body recreation. */
    public static SceneLease requireHandAcknowledgementLease(FrontierWorldState state,
            ResourceSiteHarvestJob job, SceneLeaseId leaseId) {
        return requireParticipantLease(state, job, leaseId, java.util.Set.of(SceneLeaseStatus.HOT,
                SceneLeaseStatus.DRAINING, SceneLeaseStatus.UNKNOWN_AFTER_RESTART, SceneLeaseStatus.CONFLICT));
    }

    private static SceneLease requireParticipantLease(FrontierWorldState state, ResourceSiteHarvestJob job,
            SceneLeaseId leaseId, java.util.Set<SceneLeaseStatus> statuses) {
        SceneLease lease = state.sceneLeases().get(leaseId);
        if (lease == null || !statuses.contains(lease.status()) || !FrontierSceneBehaviors.isResourceSiteHarvest(lease)
                || !FrontierSceneBehaviors.resourceSiteHarvest(lease).siteId().equals(job.siteId())
                || !FrontierSceneBehaviors.resourceSiteHarvest(lease).jobId().equals(job.id())
                || lease.members().size() != 1 || !lease.members().getFirst().actorId().equals(job.workerId())) {
            throw new IllegalArgumentException("resource-site checkpoint has no matching exact farmer lease");
        }
        ActorLocation actor = state.actorLocations().get(job.workerId());
        if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE) {
            throw new IllegalArgumentException("resource-site HOT scope has no living canonical worker");
        }
        return lease;
    }

    /** Retains the family gate only after the common body owner independently inspected arrival. */
    public static FrontierWorldState arriveGoal(FrontierWorldState state, ResourceSiteLifecycle lifecycle,
                                                 ResourceSiteHarvestJob job, ResourceSiteHarvestGoal goal,
                                                 SceneLeaseId leaseId, BodyPosition observedWorker) {
        java.util.Objects.requireNonNull(observedWorker, "observed field goal body");
        if (!goal.jobId().equals(job.id()) || !goal.siteId().equals(job.siteId())
                || !goal.workerId().equals(job.workerId())
                || goal.legalStations().stream().noneMatch(station -> station.standingBody().equals(observedWorker)))
            throw new IllegalArgumentException("field HOT arrival is not at a declared semantic station");
        requireHotLease(state, job, leaseId);
        ActorLocation actor = state.actorLocations().get(job.workerId());
        if (!actor.body().equals(observedWorker))
            throw new IllegalArgumentException("field HOT goal body must be independently inspected");
        if (job.arriveAtSemanticGoal(goal).equals(job))
            throw new IllegalArgumentException("field HOT goal arrival is already retained");
        ResourceSiteLifecycle arrived = lifecycle.arriveHarvestGoal(job, goal);
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .resourceSites(state.resourceSites().replace(arrived)));
    }

    public static void validatePrepared(FrontierWorldState state, SceneLease lease) {
        ResourceSiteHarvestSceneCause cause = FrontierSceneBehaviors.resourceSiteHarvest(lease);
        ResourceSiteHarvestJob job = require(state, cause);
        Candidate candidate = candidate(state, job, false).orElseThrow(() -> new IllegalArgumentException("resource-site harvest scene has no exact ready worker/crop"));
        if (!lease.handoffPosition().equals(candidate.cropSlot())
                || !lease.memberBodies(state.actorLocations()).equals(SceneLease.bodiesAboveSupportCells(candidate.memberPositions()))
                || !lease.members().stream().map(SceneMember::actorId).collect(java.util.stream.Collectors.toSet()).equals(Set.of(job.workerId()))) {
            throw new IllegalArgumentException("resource-site harvest scene must retain its exact worker and current crop slot");
        }
    }

    public static boolean hasNonClosedScene(FrontierWorldState state, ResourceSiteHarvestJob job) {
        // A retained conflict still owns this farmer until its explicit recovery path closes
        // it; do not create a second exact-worker lease while the first one remains visible.
        return state.sceneLeases().values().stream().filter(lease -> lease.status() != SceneLeaseStatus.CLOSED)
                .filter(FrontierSceneBehaviors::isResourceSiteHarvest)
                .anyMatch(lease -> FrontierSceneBehaviors.resourceSiteHarvest(lease).siteId().equals(job.siteId())
                        && FrontierSceneBehaviors.resourceSiteHarvest(lease).jobId().equals(job.id()));
    }

    public record Candidate(SubjectId jobId, SubjectId siteId, SubjectId workerId, int cropSlotIndex, BlockPosition cropSlot,
                            Map<SubjectId, BlockPosition> memberPositions) { }
}
