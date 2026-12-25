package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Optional;

/** Field owner supplies its exact checkpoint and preserves work/cargo through interruption. */
final class HarvestActivityCapability implements ActorActivityCapability {
    public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.TravelPace> navigationPace(
            FrontierWorldState state, ActorExecutionId execution) {
        validateReference(state, execution); return java.util.Optional.of(ResidentWalkingPace.read(state,execution.actorId(),io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode.WALK));
    }

    private static final ImmutableReferenceIndex.Source<ResourceSiteState, io.farfrontier.palemirror.frontier.v3.api.SubjectId,
            ResourceSiteHarvestJob> JOBS = new ImmutableReferenceIndex.Source<>(ResourceSiteState::harvestJobs);
    private static final ImmutableReferenceIndex<ResourceSiteState, io.farfrontier.palemirror.frontier.v3.api.SubjectId, ActorExecution> REFERENCES =
            new ImmutableReferenceIndex<>(ActorExecutionState.MAX_ACTORS, 2, java.util.List.of(JOBS), (sites, execution) -> {
                var reads = new java.util.ArrayList<ImmutableReferenceIndex.Read<ResourceSiteState>>();
                execution.current().filter(id -> id.activityKind() == ActorActivityKind.FIELD_HARVEST)
                        .ifPresent(id -> reads.add(JOBS.at(id.activityOwnerId())));
                execution.continuations().stream().filter(id -> id.activityKind() == ActorActivityKind.FIELD_HARVEST).findFirst()
                        .ifPresent(id -> reads.add(JOBS.at(id.activityOwnerId())));
                return reads;
            }, (sites, actor, execution) -> {
                execution.current().filter(id -> id.activityKind() == ActorActivityKind.FIELD_HARVEST).ifPresent(id -> job(sites, id));
                execution.continuations().stream().filter(id -> id.activityKind() == ActorActivityKind.FIELD_HARVEST).findFirst().ifPresent(id -> job(sites, id));
            });
    @Override public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> navigationOrder(
            FrontierWorldState state, ActorExecutionId execution) {
        var job = job(state, execution);
        if (state.resourceSites().site(job.siteId()).phase() != ResourceSitePhase.HARVESTING
                || job.hasPendingPhysicalWork() || state.resourceSites().harvestMutationPending(job))
            return Optional.empty();
        return Optional.of(ResourceSiteHarvestGoal.current(state, job).movementOrder());
    }
    @Override public ActorActivityKind kind() { return ActorActivityKind.FIELD_HARVEST; }
    @Override public Optional<KnownPedestrianRouteKnowledge> navigationKnowledge(FrontierWorldState state,
            ActorExecutionId execution, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder order) {
        if (!permitsNavigationOrder(state, execution, order))
            throw new IllegalArgumentException("field route knowledge requested for a stale order");
        return Optional.of(ResourceSiteHarvestKnownNavigation.knowledge(state, job(state, execution)));
    }
    @Override public void validateAmbientRelease(FrontierWorldState state, ActorExecutionId execution) { }
    @Override public ActorActivityBodyCheckpoint bodyCheckpoint() { return ActorActivityBodyCheckpoint.usesActorLocation(); }
    @Override public Interruption interruption() { return Interruption.RETAIN_CONTINUATION; }
    @Override public ActorActivityResumption resumptionReference() { return ActorActivityResumption.noRetainedExecutionReference(); }
    @Override public Optional<ActorActivityDeath> deathAcknowledgement() {
        return Optional.of((state, execution, tick) -> new ActorActivityDeath.Acknowledgement(state, execution,
                acknowledgeWorkerDeath(state, job(state, execution), tick), ActorActivityDeath.Disposition.RETAIN_CAUSAL_OWNER));
    }
    /** Current and paused claims enter the same owning callback; the scene is not the owner. */
    private static FrontierWorldStateUpdate acknowledgeWorkerDeath(FrontierWorldState state, ResourceSiteHarvestJob job, long tick) {
        var lifecycle = state.resourceSites().site(job.siteId());
        if (job.progress().work().filter(WorkProgress::running).isPresent())
            lifecycle = lifecycle.pauseHarvestLabour(job, tick);
        // Death retires this worker's authority, not the field or its other workers.
        // Keep this exact job/cell/cargo until its physical aftermath is acknowledged.
        var sites = state.resourceSites().replace(lifecycle);
        var intent = state.physicalIntents().get(job.intentId());
        if (intent == null) throw new IllegalArgumentException("dead harvest worker has no exact physical intent");
        var intents = new java.util.LinkedHashMap<>(state.physicalIntents());
        intents.put(intent.id(), intent.withRecoveryUnknown(PhysicalIntentRecoveryDiagnosticProducer.RESOURCE_SITE_HARVEST.stamp(intent)));
        return FrontierWorldStateUpdate.begin().resourceSites(sites)
                .physicalIntents(intents);
    }
    @Override public FrontierWorldState release(FrontierWorldState state, ActorExecutionId execution) {
        throw new IllegalArgumentException("field work must retain its continuation or complete through its owner");
    }
    private ResourceSiteHarvestJob job(FrontierWorldState state, ActorExecutionId execution) {
        return job(state.resourceSites(), execution);
    }
    private static ResourceSiteHarvestJob job(ResourceSiteState sites, ActorExecutionId execution) {
        if (execution.activityKind() != ActorActivityKind.FIELD_HARVEST) throw new IllegalArgumentException("foreign field execution kind");
        var job = sites.harvestJob(execution.activityOwnerId()).orElseThrow(() -> new IllegalArgumentException("field execution lost its exact job"));
        if (!job.workerId().equals(execution.actorId())) throw new IllegalArgumentException("field execution has a foreign worker");
        return job;
    }
    static void validateReferences(ResourceSiteState sites, ActorExecutionState executions) {
        REFERENCES.validate(HarvestActivityCapability.class, executions.actors(), sites);
    }
    @Override public void validateReference(FrontierWorldState state, ActorExecutionId execution) { job(state, execution); }
    @Override public ActorActivityCheckpoint checkpoint(FrontierWorldState state, ActorExecutionId execution) {
        var job = job(state, execution);
        var waiting = switch (checkpointStatus(state, job)) {
            case PENDING_PHYSICAL_EFFECT -> Optional.of(new ActorActivityCheckpoint.Wait(
                    ActorActivityCheckpoint.Reason.PHYSICAL_OPERATION, job.siteId()));
            case READY -> Optional.<ActorActivityCheckpoint.Wait>empty();
            default -> throw new IllegalArgumentException("field checkpoint has no declared UAE translation");
        };
        return new ActorActivityCheckpoint(state, execution, waiting);
    }
    @Override public ActorActivityCheckpoint spatialYieldCheckpoint(FrontierWorldState state, ActorExecutionId execution) {
        var ordinary = checkpoint(state, execution);
        if (!ordinary.ready()) return ordinary;
        var job = job(state, execution);
        return job.progress().work().filter(WorkProgress::running).isPresent()
                ? new ActorActivityCheckpoint(state, execution, Optional.of(new ActorActivityCheckpoint.Wait(
                        ActorActivityCheckpoint.Reason.OWNER_TERMINAL_BOUNDARY, job.id()))) : ordinary;
    }
    @Override public boolean permitsAmbientMotion(FrontierWorldState state, ActorExecutionId execution, AmbientActorLease lease) {
        var job = job(state, execution);
        return lease.goal() == AmbientGoalKind.WORK
                && lease.goalBody().equals(state.actorLocations().get(job.workerId()).body());
    }
    static ResidentWorkYield.Status checkpointStatus(FrontierWorldState state, ResourceSiteHarvestJob job) {
        return job.hasPendingPhysicalWork() || state.resourceSites().harvestMutationPending(job)
                ? ResidentWorkYield.Status.PENDING_PHYSICAL_EFFECT : ResidentWorkYield.Status.READY;
    }
    @Override public FrontierWorldState pause(FrontierWorldState state, ActorExecutionId execution, long atTick) {
        return ResourceSiteHarvestLabour.pauseJob(state, job(state, execution), atTick);
    }
    @Override public FrontierWorldState resume(FrontierWorldState state, ActorExecutionId execution, long atTick) {
        var job = job(state, execution);
        if (state.resourceSites().site(job.siteId()).phase() != ResourceSitePhase.HARVESTING)
            throw new IllegalArgumentException("field continuation has no operational work owner");
        // Resume grants work authority, not accrued labour or arrival. The field owner
        // starts a new interval only after revalidating the actual work cell and schedule.
        if (job.progress().work().filter(WorkProgress::running).isPresent())
            throw new IllegalArgumentException("suspended field retained a running labour interval");
        if (job.progress().work().filter(work -> work.evaluatedAtTick() > atTick).isPresent())
            throw new IllegalArgumentException("field resume cannot run its labour clock backwards");
        return state;
    }
}
