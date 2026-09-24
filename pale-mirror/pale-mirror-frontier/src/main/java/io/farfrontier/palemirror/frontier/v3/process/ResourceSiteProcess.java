package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Advances a canonical field by COLD server time; projection never gates its food economy. */
public final class ResourceSiteProcess {
    public static final String PREPARATION_ACTION = "frontier.resource_site.prepare";
    private ResourceSiteProcess() { }

    public static ScheduledAction nextGrowth(ResourceSiteLifecycle lifecycle, long dueAt) {
        if (lifecycle.phase() != ResourceSitePhase.GROWING) throw new IllegalArgumentException("only growing resource sites can schedule growth");
        return new ScheduledAction(new ScheduleId("schedule:resource-site-growth-" + lifecycle.siteId().value().substring("site:".length())
                + "-" + lifecycle.growthEpoch() + "-" + lifecycle.growthStage()), new SimInstant(dueAt), 0, lifecycle.siteId(),
                "frontier.resource_site.growth", 1);
    }

    public static ScheduledAction preparation(SubjectId siteId, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resource-site-prepare-" + siteId.value().substring("site:".length())), new SimInstant(dueAt), 0,
                siteId, PREPARATION_ACTION, 1);
    }

    public static List<ProposedEvent> planPreparation(FrontierWorldState state, ScheduledAction action) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(action.subject());
        if (lifecycle.phase() != ResourceSitePhase.UNPREPARED || lifecycle.activeWork().isPresent() || !action.id().equals(preparation(lifecycle.siteId(), action.dueAt().ticks()).id())) return List.of();
        String suffix = lifecycle.siteId().value().substring("site:".length()); ResourceSitePreparationJob job = new ResourceSitePreparationJob(
                new SubjectId("job:site-prepare-" + suffix), lifecycle.siteId(), new PhysicalIntentId("intent:site-prepare-" + suffix));
        ResourceSite site = FrontierResourceSitePlan.compile(state.bootstrap()).get(lifecycle.siteId()); BlockPosition origin = site.cropSlots().getFirst();
        ResourceSiteLifecycle prepared = lifecycle.preparing(job).prepared();
        return List.of(new ProposedEvent(lifecycle.siteId(), new ResourceSitePreparationStarted(job)), new ProposedEvent(lifecycle.siteId(), new ResourceSitePrepared(job)),
                new ProposedEvent(lifecycle.siteId(), new ScheduleEffect.Created(nextGrowth(prepared, Math.addExact(action.dueAt().ticks(),
                        state.bootstrap().ruleset().cadence().resourceGrowthStageInterval())))));
    }

    public static FrontierWorldState reducePreparationStarted(FrontierWorldState state, SubjectId subject, ResourceSitePreparationStarted started) {
        ResourceSitePreparationJob job = started.job();
        if (!subject.equals(job.siteId())) throw new IllegalArgumentException("resource-site preparation has a foreign event owner");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(job.siteId());
        return state.withResourceSites(state.resourceSites().replace(lifecycle.preparing(job)));
    }

    public static FrontierWorldState reducePrepared(FrontierWorldState state, SubjectId subject, ResourceSitePrepared prepared) {
        ResourceSitePreparationJob job = prepared.job();
        if (!subject.equals(job.siteId())) throw new IllegalArgumentException("resource-site preparation completion has a foreign event owner");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(job.siteId());
        ResourceSitePreparationJob active = lifecycle.activeWork().filter(ResourceSitePreparationJob.class::isInstance).map(ResourceSitePreparationJob.class::cast)
                .orElseThrow(() -> new IllegalArgumentException("resource-site preparation completion has no active work"));
        if (!active.equals(job)) throw new IllegalArgumentException("resource-site preparation completion does not match active work");
        ResourceFieldCycle seeded = ResourceFieldCycle.seeded(job.siteId(),
                state.resourceSites().cycle(job.siteId()).layout(), 1L);
        return state.withResourceSites(state.resourceSites().replace(lifecycle.prepared(), seeded));
    }

    public static FrontierWorldState reducePrepared(FrontierWorldState state, SubjectId subject, PhysicalIntent intent) {
        if (intent.kind() != PhysicalIntentKind.RESOURCE_SITE_PREPARATION || !subject.equals(intent.causeSubjectId())) throw new IllegalArgumentException("resource-site preparation intent is invalid");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(intent.causeSubjectId());
        ResourceSitePreparationJob job = lifecycle.activeWork().filter(ResourceSitePreparationJob.class::isInstance).map(ResourceSitePreparationJob.class::cast)
                .orElseThrow(() -> new IllegalArgumentException("resource-site preparation lacks active work"));
        if (!intent.id().equals(job.intentId()) || !intent.roles().equals(PhysicalIntentRoleBinding.sitePreparation(job.siteId(), job.id())) || intent.postcondition() != PhysicalPostcondition.RESOURCE_SITE_PREPARED_OBSERVED) {
            throw new IllegalArgumentException("resource-site preparation intent does not bind its active work");
        }
        return state.preparePhysicalIntent(intent);
    }

    public static List<ProposedEvent> planPreparationTransition(FrontierWorldState state, PhysicalIntent intent, PhysicalIntentTransition transition, long now) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(intent.causeSubjectId());
        if (lifecycle.phase() == ResourceSitePhase.DESTROYED) {
            if (transition.status() != PhysicalIntentStatus.UNKNOWN_AFTER_RESTART) throw new IllegalArgumentException("destroyed resource site can only retain unknown preparation evidence");
            return List.of(new ProposedEvent(lifecycle.siteId(), transition));
        }
        if (lifecycle.activeWork().filter(ResourceSitePreparationJob.class::isInstance).map(ResourceSitePreparationJob.class::cast)
                .filter(job -> job.intentId().equals(intent.id())).isEmpty()) throw new IllegalArgumentException("resource-site preparation transition has no active work");
        if (transition.status() == PhysicalIntentStatus.CONFIRMED) {
            return List.of(new ProposedEvent(lifecycle.siteId(), transition), new ProposedEvent(lifecycle.siteId(), new ScheduleEffect.Created(
                    nextGrowth(lifecycle.prepared(), Math.addExact(now, state.bootstrap().ruleset().cadence().resourceGrowthStageInterval())))));
        }
        return List.of(new ProposedEvent(lifecycle.siteId(), transition));
    }

    public static List<ProposedEvent> planGrowth(FrontierWorldState state, ScheduledAction action) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(action.subject());
        if (lifecycle.phase() != ResourceSitePhase.GROWING || !action.id().equals(nextGrowth(lifecycle, action.dueAt().ticks()).id())) return List.of();
        ResourceSiteGrowthAdvanced advanced = new ResourceSiteGrowthAdvanced(lifecycle.siteId(), lifecycle.growthEpoch(), lifecycle.growthStage());
        ResourceSiteLifecycle next = lifecycle.advanceGrowth();
        if (next.phase() == ResourceSitePhase.READY) return List.of(new ProposedEvent(lifecycle.siteId(), advanced), new ProposedEvent(lifecycle.siteId(),
                new ScheduleEffect.Created(StrategicObjectiveProcess.resourceHarvestOpportunity(state, next, Math.addExact(action.dueAt().ticks(), 1L)))));
        return List.of(new ProposedEvent(lifecycle.siteId(), advanced), new ProposedEvent(lifecycle.siteId(), new ScheduleEffect.Created(nextGrowth(next,
                Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().resourceGrowthStageInterval())))));
    }

    public static FrontierWorldState reduceGrowth(FrontierWorldState state, SubjectId subject, ResourceSiteGrowthAdvanced advanced) {
        if (!subject.equals(advanced.siteId())) throw new IllegalArgumentException("resource-site growth has a foreign event owner");
        ResourceSiteLifecycle current = state.resourceSites().site(advanced.siteId());
        if (current.phase() != ResourceSitePhase.GROWING || current.growthEpoch() != advanced.growthEpoch() || current.growthStage() != advanced.growthStage()) {
            throw new IllegalArgumentException("resource-site growth event is stale or invalid");
        }
        ResourceFieldCycle cycle = state.resourceSites().cycle(current.siteId());
        return state.withResourceSites(state.resourceSites().replace(current.advanceGrowth(), cycle.advanceGrowthStage()));
    }

    /** Persists one exact permission before Vanilla can remove the owned crop. */
    public static FrontierWorldState reducePlayerBreakPrepared(FrontierWorldState state, SubjectId subject,
                                                               ResourceFieldPlayerBreakPrepared prepared) {
        if (!subject.equals(prepared.siteId()))
            throw new IllegalArgumentException("prepared field break has a foreign event owner");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(prepared.siteId());
        if (lifecycle.phase() == ResourceSitePhase.UNPREPARED || lifecycle.phase() == ResourceSitePhase.CONFLICT
                || lifecycle.phase() == ResourceSitePhase.DESTROYED)
            throw new IllegalArgumentException("prepared field break has no active owned field");
        ResourceFieldCycle cycle = state.resourceSites().cycle(prepared.siteId());
        if (cycle.layout().revision() != prepared.layoutRevision())
            throw new IllegalArgumentException("prepared field break has a stale layout revision");
        ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast).orElse(null);
        if (job != null && job.progress().hasPendingCrop()
                && cycle.layout().cells().get(job.progress().pendingCropSlotIndex()).id().equals(prepared.cellId()))
            throw new IllegalArgumentException("player break overlaps an unresolved farmer effect");
        var pending = new ResourceFieldCycle.PendingPlayerBreak(prepared.playerId(), prepared.actionId(), prepared.before());
        return state.withResourceSites(state.resourceSites().replace(lifecycle,
                cycle.preparePlayerBreak(prepared.cellId(), pending)));
    }

    /** Reduces one adapter-declared postcondition without retiring an otherwise usable field. */
    public static FrontierWorldState reduceCellObserved(FrontierWorldState state, SubjectId subject,
                                                        ResourceFieldCellObserved observed) {
        if (!subject.equals(observed.siteId()))
            throw new IllegalArgumentException("field cell observation has a foreign event owner");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(observed.siteId());
        if (lifecycle.phase() == ResourceSitePhase.UNPREPARED || lifecycle.phase() == ResourceSitePhase.CONFLICT
                || lifecycle.phase() == ResourceSitePhase.DESTROYED)
            throw new IllegalArgumentException("field cell observation has no active owned field");
        ResourceFieldCycle cycle = state.resourceSites().cycle(observed.siteId());
        if (cycle.layout().revision() != observed.layoutRevision())
            throw new IllegalArgumentException("field cell observation has a stale layout revision");
        ResourceFieldCycle.CellState prior = cycle.cell(observed.cellId());
        if (!ResourceFieldPhysicalSurface.Condition.of(prior).equals(observed.before()))
            throw new IllegalArgumentException("field cell observation has a stale canonical predecessor");
        ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast).orElse(null);
        if (job != null && job.progress().hasPendingCrop()
                && cycle.layout().cells().get(job.progress().pendingCropSlotIndex()).id().equals(observed.cellId()))
            throw new IllegalArgumentException("field cell observation overlaps an unresolved farmer effect");
        ResourceFieldCycle ready = cycle;
        if (observed.source() == ResourceFieldCellObserved.Source.PLAYER) {
            var pending = cycle.pendingPlayerBreaks().get(observed.cellId());
            if (pending == null || !pending.actionId().equals(observed.causationId())
                    || !pending.before().equals(observed.before()))
                throw new IllegalArgumentException("player field observation lacks its exact durable break permission");
            ready = cycle.closePlayerBreak(observed.cellId(), observed.causationId());
        } else if (cycle.pendingPlayerBreaks().containsKey(observed.cellId())) {
            throw new IllegalArgumentException("world field observation overlaps an unresolved player action");
        }
        ResourceFieldCycle next = switch (observed.change()) {
            case CROP_REMOVED -> ready.cropRemoved(observed.cellId());
            case SOIL_BECAME_DIRT -> ready.soilBecameDirt(observed.cellId());
            case UNCHANGED -> ready;
        };
        if (!ResourceFieldPhysicalSurface.Condition.of(next.cell(observed.cellId())).equals(observed.after()))
            throw new IllegalArgumentException("field cell observation disagrees with its canonical successor");
        return state.withResourceSites(state.resourceSites().replace(lifecycle, next));
    }

    public static FrontierWorldState reduceConflict(FrontierWorldState state, SubjectId subject, ResourceSiteConflictObserved conflict) {
        if (!subject.equals(conflict.siteId())) throw new IllegalArgumentException("resource-site conflict has a foreign event owner");
        ResourceSite site = FrontierResourceSitePlan.compile(state.bootstrap()).get(conflict.siteId());
        boolean retainedTraversalSupport = lifecycleTraversalSupport(state, conflict);
        if (site == null || (!site.managedSlots().contains(conflict.position()) && !retainedTraversalSupport)) {
            throw new IllegalArgumentException("resource-site conflict must name one exact field cell");
        }
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(conflict.siteId());
        if (lifecycle.phase() == ResourceSitePhase.DESTROYED || lifecycle.phase() == ResourceSitePhase.CONFLICT) return state;
        ConflictIncident incident = ResourceSiteConflictIncidents.first(lifecycle, conflict);
        ResourceSiteConflictDisposition disposition = ResourceSiteConflictDisposition.requiresRecoveryInspection(conflict.reason())
                ? ResourceSiteConflictDisposition.recovery(conflict.position(), conflict.reason(), incident)
                : ResourceSiteConflictDisposition.terminal(conflict.position(), conflict.reason(), incident);
        ResourceSiteLifecycle conflicted = lifecycle.conflicted(disposition);
        if (lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance).isEmpty()) {
            return state.withResourceSites(state.resourceSites().replace(conflicted));
        }

        // A player-observed field loss is one authoritative disposition, not an invitation for
        // the field worker or its intent to continue.  Install every consequence in the same
        // aggregate transition: after this returns there is no nonterminal harvest intent whose
        // canonical subjects were just retired, and no HOT scene can reinterpret the break.
        ResourceSiteHarvestJob job = (ResourceSiteHarvestJob) lifecycle.activeWork().orElseThrow();
        PhysicalIntent intent = state.physicalIntents().get(job.intentId());
        if (intent == null || intent.kind() != PhysicalIntentKind.RESOURCE_SITE_HARVEST
                || !intent.causeSubjectId().equals(lifecycle.siteId())
                || (intent.status() != PhysicalIntentStatus.PREPARED && intent.status() != PhysicalIntentStatus.RUNNING)) {
            throw new IllegalArgumentException("resource-site player conflict has no active exact harvest intent");
        }
        Map<PhysicalIntentId, PhysicalIntent> intents = new LinkedHashMap<>(state.physicalIntents());
        // A direct physical disposition is not a restart ambiguity.  Both a pre-effect and a
        // running field intent become terminal under the same exact site owner; only a real
        // restart path may use UNKNOWN_AFTER_RESTART.
        intents.put(intent.id(), intent.withStatus(PhysicalIntentStatus.CONFLICTED, Optional.empty()));
        Map<SceneLeaseId, SceneLease> leases = new LinkedHashMap<>(state.sceneLeases());
        leases.replaceAll((id, lease) -> {
            if (!FrontierSceneBehaviors.isResourceSiteHarvest(lease)
                    || !FrontierSceneBehaviors.resourceSiteHarvest(lease).siteId().equals(job.siteId())
                    || !FrontierSceneBehaviors.resourceSiteHarvest(lease).jobId().equals(job.id())) return lease;
            return switch (lease.status()) {
                case HOT, UNKNOWN_AFTER_RESTART -> lease.withStatus(SceneLeaseStatus.DRAINING);
                case PREPARED -> lease.withStatus(SceneLeaseStatus.CONFLICT);
                default -> lease;
            };
        });
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .resourceSites(state.resourceSites().replace(conflicted))
                .strategicPlans(state.strategicPlans().transitionTask(job.taskId(), StrategicTaskStatus.BLOCKED))
                .physicalIntents(intents)
                .sceneLeases(leases)
                .fencedRecovery(FencedRecoveryPhysicalIntentSupport.transition(state.fencedRecovery(), intent, PhysicalIntentStatus.CONFLICTED,
                        FencedRecoveryAsset.EFFECT)));
    }

    private static boolean lifecycleTraversalSupport(FrontierWorldState state, ResourceSiteConflictObserved conflict) {
        if (conflict.producer().source() != ResourceSiteConflictSource.SCENE_TRAVERSAL) return false;
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(conflict.siteId());
        return lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast)
                .map(job -> job.traversal().linearCorridorSurfaces().stream()
                        .anyMatch(surface -> surface.support().equals(conflict.position())))
                .orElse(false);
    }

    public static List<ProposedEvent> planConflict(FrontierWorldState state, ResourceSiteConflictObserved conflict) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(conflict.siteId());
        ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast).orElse(null);
        reduceConflict(state, conflict.siteId(), conflict);
        // The accepted player disposition retires the one engine-owned continuation in the same
        // transaction.  Leaving its exact due action behind is not harmless bookkeeping: after
        // conflict it would remain a durable false claim that the field worker may resume.
        return job == null
                ? List.of(new ProposedEvent(conflict.siteId(), conflict))
                : List.of(new ProposedEvent(conflict.siteId(), conflict), new ProposedEvent(conflict.siteId(),
                        new ScheduleEffect.Cancelled(ResourceSiteHarvestProcess.coldProgress(job, 0L).id())));
    }

}
