package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Plans one exact 64-cell harvest through the physical-intent boundary.
 *
 * <p>A mature field reserves its farmer, depot slot and output identity in canonical state. Its
 * COLD driver advances the same exact farmer and retained approach cursor until the next physical
 * crop station.  COLD commits the same bounded per-crop semantic receipt and retains its
 * deferred materialization in that cursor; natural loading later projects that exact current
 * partial field.  HOT owns visible pose, local collision, and the loaded physical continuation.
 * The one named output stack becomes canonical depot custody at the terminal COLD receipt.  A
 * later loaded-world receipt only materializes and confirms that already-owned stack; it cannot
 * choose the output, hold the successor, or manufacture another one.</p>
 */
public final class ResourceSiteHarvestProcess {
    public static final String COLD_PROGRESS_KIND = "frontier.resource_site.harvest.cold_progress";
    private ResourceSiteHarvestProcess() { }

    /** Physical materialization remains a loaded postcondition; exact output ownership does not. */
    public static boolean irreversibleCropEffectsAdmitted() { return true; }

    public static ScheduledAction start(StrategicTask task, long dueAt) {
        if (task.kind() != StrategicTaskKind.HARVEST_RESOURCE_SITE || task.resourceSiteTarget().isEmpty()) {
            throw new IllegalArgumentException("resource-site harvest start requires its exact strategic task");
        }
        return new ScheduledAction(new ScheduleId("schedule:resource-site-harvest-task-start-" + task.id().value().replace(':', '-')),
                new SimInstant(dueAt), 0, task.id(), "frontier.resource_site.harvest", 1);
    }

    public static List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
        StrategicTask task = task(state, action.subject(), StrategicTaskStatus.PENDING);
        if (!action.id().equals(start(task, action.dueAt().ticks()).id())) return List.of();
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(task.resourceSiteTarget().orElseThrow());
        if (lifecycle.phase() != ResourceSitePhase.READY) return blocked(task);
        ResourceSite site = site(state, lifecycle.siteId()); Settlement settlement = settlement(state, site.settlementId());
        if (!ResourceSiteHarvestTraversal.supportsCurrentHarvest(site)) return blocked(task);
        if (!task.ownerId().equals(settlement.id()) || !task.resourceSiteTarget().equals(java.util.Optional.of(site.id()))) {
            throw new IllegalArgumentException("resource-site harvest task has a foreign field owner");
        }
        if (state.structureConditions().get(site.facilityId()) != StructureCondition.INTACT) return blocked(task);
        ResidentProfile farmer = successorFarmer(state, lifecycle, settlement.id());
        if (farmer == null) return blocked(task);
        // Selecting an idle strategic worker is not enough to take its physical body.  In
        // particular, an ordinary ambient lease can still be carrying its prior post-work
        // return goal through restart recovery.  Starting a field cursor from that body would
        // give COLD and HOT different owners of the same actor.  Keep this durable task pending
        // and retry its stable start action only after that hand-off is conclusively closed.
        if (!FrontierSceneAdmission.available(state, List.of(farmer.id()))
                && !retainsExactAmbientHandoff(state, lifecycle, farmer)) {
            long retryAt = Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().resourceHarvestRetryInterval());
            return List.of(reschedule(action, start(task, retryAt)));
        }
        SubjectId depot = FrontierWorldState.depotId(settlement.id());
        OptionalInt slot = state.firstFreeContainerSlot(depot); if (slot.isEmpty()) return blocked(task);
        ResourceSiteHarvestJob job = job(state, lifecycle, task, farmer, new InventoryCustody.ContainerSlot(depot, slot.getAsInt()));
        PhysicalIntent intent = intent(site, job);
        long firstColdStep = Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().resourceHarvestTraversalInterval());
        return List.of(transition(task, StrategicTaskStatus.ACTIVE), new ProposedEvent(lifecycle.siteId(), new ResourceSiteHarvestStarted(job)),
                new ProposedEvent(lifecycle.siteId(), new PhysicalIntentPrepared(intent)), schedule(coldProgress(job, firstColdStep)));
    }

    /**
     * Policy chooses a farmer only for the first epoch.  A completed epoch has
     * already admitted its successor identity in the resource-site lifecycle;
     * loss of that exact resident is a local blocked task, never permission to
     * select another currently eligible farmer.
     */
    private static ResidentProfile successorFarmer(FrontierWorldState state, ResourceSiteLifecycle lifecycle, SubjectId settlementId) {
        if (lifecycle.harvestLineage().isEmpty()) {
            return FrontierWorldStateSupport.availableFieldResident(state, settlementId, ResidentProfession.AGRICULTURAL_WORKER).orElse(null);
        }
        SubjectId workerId = lifecycle.harvestLineage().orElseThrow().workerId();
        ResidentProfile farmer = state.humanPopulation().resident(workerId);
        if (farmer == null || !farmer.settlementId().equals(settlementId) || farmer.profession() != ResidentProfession.AGRICULTURAL_WORKER
                || !FrontierWorldStateSupport.workCapable(state, farmer)
                || !HumanAssignmentProjection.compile(state).idle(workerId)) {
            return null;
        }
        return farmer;
    }

    /**
     * A field start may transfer one exact idle PATROL body into its registered scene.  This is
     * required for the first epoch as well as a retained successor: the candidate which names
     * the scene cannot exist until the start declares the job, while waiting for a HOT ambient
     * body to close leaves a READY field permanently self-blocked under player demand.  A later
     * epoch may additionally retain its lifecycle-owned WORK hand-off.  No other ambient purpose
     * is eligible, and the exact body/idle/no-scene checks keep this a transfer rather than a
     * second authority over a visible actor.
     */
    private static boolean retainsExactAmbientHandoff(FrontierWorldState state, ResourceSiteLifecycle lifecycle,
                                                      ResidentProfile farmer) {
        boolean successor = lifecycle.harvestLineage().filter(lineage -> lineage.workerId().equals(farmer.id())).isPresent();
        AmbientActorLease lease = state.ambientLeases().get(farmer.id());
        var location = state.actorLocations().get(farmer.id());
        // The first epoch admits only the idle PATROL at its own retained body.  WORK is a
        // lifecycle-owned recovery hand-off and therefore remains valid only for the exact
        // successor worker retained by the preceding epoch.
        if (lease == null || location == null || lease.status() != AmbientLeaseStatus.HOT
                || (lease.goal() != AmbientGoalKind.PATROL && (!successor || lease.goal() != AmbientGoalKind.WORK))
                || !HumanAssignmentProjection.compile(state).idle(farmer.id())
                || !location.body().equals(lease.handoffBody()) || !location.body().equals(lease.goalBody())) return false;
        return state.sceneLeases().values().stream().noneMatch(scene -> scene.status() != SceneLeaseStatus.CLOSED
                && scene.members().stream().anyMatch(member -> member.actorId().equals(farmer.id())));
    }

    /**
     * One deterministic COLD step of the exact harvest worker. The action declares its site
     * owner; its stable ID still identifies the job, so HOT hand-off and later release resume
     * the same due action rather than creating
     * an auxiliary scene cursor or a second worker journey.
     */
    public static ScheduledAction coldProgress(ResourceSiteHarvestJob job, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:resource-site-harvest-cold-progress-"
                + job.id().value().substring("job:".length())), new SimInstant(dueAt), 0, job.siteId(),
                COLD_PROGRESS_KIND, 1);
    }

    /** Descriptor-owned validation of the one engine action that may continue this field job. */
    public static void requireContinuationBinding(ResourceSiteHarvestJob job, ScheduledAction action) {
        Objects.requireNonNull(job, "resource-site harvest job");
        Objects.requireNonNull(action, "resource-site harvest continuation binding");
        ScheduledAction expected = coldProgress(job, action.dueAt().ticks());
        if (!expected.equals(action)) {
            throw new IllegalArgumentException("resource-site harvest binding is not its exact cold continuation");
        }
    }

    /** Only an already-due retained continuation may authorize irreversible crop work. */
    public static void requireDueContinuationBinding(ResourceSiteHarvestJob job, ScheduledAction action, long instant) {
        requireContinuationBinding(job, action);
        if (instant < action.dueAt().ticks()) {
            throw new IllegalArgumentException("resource-site crop work is before its retained continuation due turn");
        }
    }

    /** Semantic crop completion uses the same retained cadence transition as COLD. */
    public static ProposedEvent advanceBoundContinuation(FrontierWorldState state, ResourceSiteHarvestJob job, ScheduledAction action) {
        Objects.requireNonNull(state, "resource-site harvest continuation state");
        requireContinuationBinding(job, action);
        long nextDue = Math.addExact(action.dueAt().ticks(), continuationInterval(state, job));
        return reschedule(action, coldProgress(job, nextDue));
    }

    /**
     * Advances one retained COLD work step while no harvest scene owns the worker.  The crop
     * receipt is canonical and durable before a later natural physical projection; it never
     * reads or writes an unloaded Minecraft crop or depot surface.
     */
    public static List<ProposedEvent> planColdProgress(FrontierWorldState state, ScheduledAction action) {
        ResourceSiteHarvestJob job = activeJobAtSite(state, action.subject());
        // A terminal receipt retires its recurrent continuation by stable schedule identity.
        // Recovery can still encounter that exact, already-retired action in a pre-transition
        // checkpoint/WAL seam.  It is a bounded terminal disposition only when the owning
        // lifecycle retains the resolved predecessor lineage.  Do not turn an arbitrary absent
        // job into a harmless no-op: an unknown durable action is a temporal referential-
        // integrity violation and must retain the kernel's fail-closed boundary.
        if (job == null) {
            if (!retiredContinuation(state, action)) {
                throw new IllegalArgumentException("resource-site harvest continuation has no active owner or resolved terminal disposition");
            }
            return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
        }
        if (!coldProgress(job, action.dueAt().ticks()).equals(action)) {
            if (retiredContinuation(state, action))
                return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
            throw new IllegalArgumentException("resource-site harvest continuation is neither this site's active job nor its resolved terminal tail");
        }
        // A player-admitted conflict retains this job only as terminal causal evidence.  Its
        // already-durable COLD action must be consumed without a successor; otherwise a stale
        // scheduler turn could recreate field-work after the sole player disposition.
        if (state.resourceSites().site(job.siteId()).phase() == ResourceSitePhase.CONFLICT)
            return List.of(new ProposedEvent(action.subject(), new ScheduleEffect.Consumed(action.id())));
        if (state.resourceSites().site(job.siteId()).phase() != ResourceSitePhase.HARVESTING)
            throw new IllegalArgumentException("resource-site harvest continuation has an active job outside HARVESTING or terminal CONFLICT");
        long nextDue = Math.addExact(action.dueAt().ticks(), continuationInterval(state, job));
        if (coldProgressHeld(state, action)) {
            // The current engine action is also the HOT checkpoint's only binding.  Advancing its
        // due instant while another owner holds this step (a HOT scene or a pending player
        // removal at the next cell) makes its eventual observation wait for an unrelated
        // cadence turn. Preserve the action byte-for-byte until that owner closes it.
            return List.of(reschedule(action, action));
        }
        // COLD owns the same recurrent duty cycle as HOT while no physical scene owns this
        // worker.  Stopping after the first receipt left a farmer permanently parked at crop
        // one across unload/restart intervals, so elapsed zero-player time had no truthful
        // continuation.  Each step below advances one retained pedestrian edge or one exact
        // crop receipt; it still never touches an unloaded block or manufactures final output.
        // A scene may have observed the final crop while its physical output receipt is still
        // pending. Keep the exact action until that receipt atomically cancels it; an empty
        // planner result would quarantine the scheduler, while consuming it here would make
        // the later confirmed physical receipt's cancellation fail.
        if (job.progress().complete()) return List.of(reschedule(action, action));
        if (!job.hasNextTraversalStep()) return coldCropReceipt(state, action, job);
        int nextCursor = job.traversalCursor() + 1;
        ProposedEvent traversal = new ProposedEvent(job.siteId(),
                new ResourceSiteHarvestColdTraversalAdvanced(job.id(), job.workerId(), nextCursor));
        // A COLD edge which reaches the current crop station has completed the only retained
        // approach precondition.  Commit its semantic crop receipt in the same durable action;
        // otherwise a zero-player interval can end between the approach and an artificial
        // HOT-only crop boundary, recreating the observed crop-0 first-lease defect.
        if (nextCursor == job.cropCursor()) return coldCropReceipt(state, action, job, traversal);
        return List.of(traversal, reschedule(action, coldProgress(job, nextDue)));
    }

    public static boolean coldProgressHeld(FrontierWorldState state, ScheduledAction action) {
        ResourceSiteHarvestJob job = activeJobAtSite(state, action.subject());
        return job != null && action.equals(coldProgress(job, action.dueAt().ticks()))
                && state.resourceSites().site(job.siteId()).phase() == ResourceSitePhase.HARVESTING
                && (job.progress().complete()
                    || FrontierResourceSiteHarvestSceneSupport.hasNonClosedScene(state, job)
                    || !FrontierSceneAdmission.available(state, List.of(job.workerId()))
                    || pendingPlayerBreakAtNextCell(state, job));
    }

    private static boolean pendingPlayerBreakAtNextCell(FrontierWorldState state, ResourceSiteHarvestJob job) {
        if (job.progress().complete()) return false;
        ResourceFieldCycle cycle = state.resourceSites().cycle(job.siteId());
        ResourceFieldLayout.CellId nextCell = cycle.layout().cells().get(job.progress().completedCropSlots()).id();
        // A durable Vanilla removal permission is not yet a crop-loss observation.  Neither
        // travel onto the workstation nor a COLD receipt may overtake that unresolved effect.
        return cycle.pendingPlayerBreaks().containsKey(nextCell);
    }

    private static List<ProposedEvent> coldCropReceipt(FrontierWorldState state, ScheduledAction action, ResourceSiteHarvestJob job, ProposedEvent... prefix) {
        if (!job.atCurrentCropStation() && (prefix.length != 1 || job.traversalCursor() + 1 != job.cropCursor())) {
            throw new IllegalArgumentException("resource-site COLD crop receipt requires its exact retained station");
        }
        ResourceSiteHarvestProgress progressed = job.progress().prepareNextCrop().confirmPreparedCrop();
        ResourceSiteHarvestJob replacement = job.withProgress(progressed);
        ResourceFieldCycle field = state.resourceSites().cycle(job.siteId());
        ResourceFieldLayout.CellId cellId = field.layout().cells().get(job.progress().completedCropSlots()).id();
        List<ProposedEvent> events = new java.util.ArrayList<>(List.of(prefix));
        events.add(new ProposedEvent(job.siteId(), new ResourceSiteHarvestCropPrepared(job.id(), job.progress().nextCropSlotIndex())));
        events.add(new ProposedEvent(job.siteId(), new ResourceSiteHarvestProgressed(job.id(), progressed.completedCropSlots(),
                field.layout().revision(), cellId, field.expectedWorkOutcome(cellId), action.id(), action.dueAt().ticks())));
        if (progressed.complete()) {
            if (progressed.totalCropSlots() != ResourceSiteHarvestProgress.TOTAL_CROP_SLOTS)
                throw new IllegalArgumentException("variable-yield field cannot use the fixed-output harvest terminal");
            // COLD owns the last retained crop just as it owns every preceding crop.  Its exact
            // output becomes canonical in the matching reducer.  An untouched PREPARED effect
            // can be composed and fenced there; a HOT-started RUNNING effect is an actual
            // physical fact and must instead retain its exact deferred-receipt owner.  Treating
            // the latter as an inadmissible COLD terminal state quarantines the lawful
            // HOT-release -> COLD continuation path.
            PhysicalIntent terminalIntent = state.physicalIntents().get(job.intentId());
            if (terminalIntent == null || (terminalIntent.status() != PhysicalIntentStatus.PREPARED
                    && terminalIntent.status() != PhysicalIntentStatus.RUNNING)) {
                throw new IllegalArgumentException("resource-site COLD terminal output has no admissible physical receipt state");
            }
            StrategicTask task = task(state, job.taskId(), StrategicTaskStatus.ACTIVE);
            ResourceSiteLifecycle terminal = state.resourceSites().site(job.siteId()).harvestedDeferred(replacement,
                    terminalIntent.status() == PhysicalIntentStatus.PREPARED);
            events.add(transition(task, StrategicTaskStatus.COMPLETED));
            events.add(new ProposedEvent(job.siteId(), new ScheduleEffect.Cancelled(coldProgress(job, action.dueAt().ticks()).id())));
            events.add(new ProposedEvent(job.siteId(), new ScheduleEffect.Created(ResourceSiteProcess.nextGrowth(terminal, Math.addExact(action.dueAt().ticks(),
                    state.bootstrap().ruleset().cadence().resourceGrowthStageInterval())))));
        } else {
            events.add(reschedule(action, coldProgress(replacement, Math.addExact(action.dueAt().ticks(), continuationInterval(state, replacement)))));
        }
        return List.copyOf(events);
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject, ResourceSiteHarvestStarted started) {
        ResourceSiteHarvestJob job = started.job(); if (!subject.equals(job.siteId())) throw new IllegalArgumentException("resource-site harvest has a foreign event owner");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(job.siteId()); validateJob(state, lifecycle, job);
        return state.withResourceSites(state.resourceSites().replace(lifecycle.harvesting(job)));
    }

    public static FrontierWorldState reducePrepared(FrontierWorldState state, SubjectId subject, PhysicalIntent intent) {
        if (intent.kind() != PhysicalIntentKind.RESOURCE_SITE_HARVEST || !subject.equals(intent.causeSubjectId())) throw new IllegalArgumentException("resource-site harvest intent is invalid");
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(intent.causeSubjectId()); validateIntent(state, lifecycle, intent);
        FrontierWorldState prepared = state.preparePhysicalIntent(intent);
        return prepared.withChanges(FrontierWorldStateUpdate.begin().fencedRecovery(
                FencedRecoveryPhysicalIntentSupport.prepared(prepared.fencedRecovery(), intent, FencedRecoveryAsset.EFFECT)));
    }

    public static FrontierWorldState reduceProgressed(FrontierWorldState state, SubjectId subject, ResourceSiteHarvestProgressed progressed) {
        // The event already declares its site owner. Never discover authority by
        // scanning for a matching job in another site's active-work collection.
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(subject);
        ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast)
                .orElseThrow(() -> new IllegalArgumentException("resource-site harvest progress has no active job at its declared site owner"));
        if (!job.id().equals(progressed.jobId()))
            throw new IllegalArgumentException("resource-site harvest progress has a foreign job for its declared site owner");
        requireContinuationBinding(job, new ScheduledAction(progressed.coldScheduleId(), new SimInstant(progressed.coldDueAt()),
                0, subject, COLD_PROGRESS_KIND, 1));
        ResourceFieldCycle field = state.resourceSites().cycle(job.siteId());
        ResourceFieldLayout.Cell cell = field.layout().cells().get(job.progress().completedCropSlots());
        if (progressed.layoutRevision() != field.layout().revision() || !progressed.cellId().equals(cell.id()))
            throw new IllegalArgumentException("resource-site harvest receipt targets a stale or foreign field cell");
        ResourceFieldCycle worked = field.worked(cell.id(), progressed.outcome());
        ResourceSiteLifecycle advanced = lifecycle.advanceHarvest(job, progressed.completedCropSlots());
        ResourceSiteLifecycle next = progressed.completedCropSlots() == job.progress().totalCropSlots()
                && !FrontierResourceSiteHarvestSceneSupport.hasNonClosedScene(state, job)
                ? terminalLifecycle(state, advanced, job, progressed)
                : advanced;
        if (next.phase() != ResourceSitePhase.GROWING || progressed.completedCropSlots() != job.progress().totalCropSlots()) {
            return state.withResourceSites(state.resourceSites().replace(next, worked));
        }
        if (job.progress().totalCropSlots() != ResourceSiteHarvestProgress.TOTAL_CROP_SLOTS
                || !worked.cycleAccounted())
            throw new IllegalArgumentException("fixed-output harvest cannot complete with unaccounted or non-yielding field cells");
        ResourceFieldYield yield = ResourceFieldYield.fromCompletedCycle(job.siteId(),
                site(state, job.siteId()).settlementId(), worked);
        if (yield.quantity() != ResourceSiteHarvestProgress.TOTAL_CROP_SLOTS)
            throw new IllegalArgumentException("fixed-output harvest cannot credit a partial cell-derived yield");
        ResourceFieldCycle successor = worked.nextEpoch();
        ExactItemStack output = new ExactItemStack(job.outputItemId(), site(state, job.siteId()).settlementId(),
                "minecraft:wheat", 64, job.outputSlot());
        PhysicalIntent intent = state.physicalIntents().get(job.intentId());
        if (intent == null || (intent.status() != PhysicalIntentStatus.PREPARED && intent.status() != PhysicalIntentStatus.RUNNING)) {
            throw new IllegalArgumentException("resource-site COLD completion lacks its exact admissible physical intent");
        }
        // Only an untouched request can be composed away.  A running effect already has a
        // physical history, so its terminal lineage stays pending until that exact receipt is
        // observed or its local recovery disposition resolves it; neither COLD nor a successor
        // may erase that fact.
        java.util.Map<PhysicalIntentId, PhysicalIntent> intents = new java.util.LinkedHashMap<>(state.physicalIntents());
        FencedRecoveryState recovery = retireSupersededPendingReceipt(state, lifecycle, intents);
        FrontierWorldStateUpdate update = FrontierWorldStateUpdate.begin()
                .resourceSites(state.resourceSites().replace(next, successor))
                .inventory(state.inventory().store(output))
                .physicalIntents(intents)
                .fencedRecovery(recovery)
                .actorLocations(terminalDeparture(state, job));
        if (intent.status() == PhysicalIntentStatus.RUNNING) return state.withChanges(update);
        intents.remove(intent.id());
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .resourceSites(state.resourceSites().replace(next, successor))
                .inventory(state.inventory().store(output))
                .physicalIntents(intents)
                .fencedRecovery(FencedRecoveryPhysicalIntentSupport.composed(recovery, intent, FencedRecoveryAsset.EFFECT))
                .actorLocations(terminalDeparture(state, job)));
    }

    /**
     * The final crop receipt is the one COLD boundary allowed to retain the worker at the
     * compiled field-edge station.  It is not a synthetic route or a player-triggered move:
     * every crop cursor is already complete, and the terminal receipt carries this exact
     * collision-clear position across restart for later physical admission.
     */
    private static java.util.Map<SubjectId, ActorLocation> terminalDeparture(FrontierWorldState state, ResourceSiteHarvestJob job) {
        ActorLocation actor = state.actorLocations().get(job.workerId());
        BodyPosition crop = job.traversal().linearCorridorSurfaces().get(job.cropCursor()).standingBody();
        BodyPosition departure = job.traversal().linearCorridorSurfaces().getLast().standingBody();
        if (actor == null || !actor.body().equals(crop)) {
            throw new IllegalArgumentException("resource-site COLD terminal departure lacks its exact final crop worker");
        }
        java.util.Map<SubjectId, ActorLocation> actors = new java.util.LinkedHashMap<>(state.actorLocations());
        actors.put(job.workerId(), actor.withBody(departure));
        return java.util.Map.copyOf(actors);
    }

    /**
     * A renewable site can begin its exact successor while the preceding HOT effect remains
     * physically unresolved.  If that successor reaches its own COLD terminal boundary first,
     * the one retained lineage slot must not silently orphan the older RUNNING intent.  Retire
     * that older effect as one bounded local ambiguity: its immutable recovery tombstone rejects
     * a later stale replica without replaying either wheat result, while the new terminal keeps
     * its own exact receipt authority.
     */
    private static FencedRecoveryState retireSupersededPendingReceipt(FrontierWorldState state,
                                                                        ResourceSiteLifecycle lifecycle,
                                                                        java.util.Map<PhysicalIntentId, PhysicalIntent> intents) {
        ResourceSiteHarvestLineage predecessor = lifecycle.harvestLineage()
                .filter(ResourceSiteHarvestLineage::receiptPending).orElse(null);
        if (predecessor == null) return state.fencedRecovery();
        PhysicalIntent prior = intents.remove(predecessor.predecessorIntentId());
        if (prior == null || prior.status() != PhysicalIntentStatus.RUNNING
                || !prior.causeSubjectId().equals(lifecycle.siteId())) {
            throw new IllegalArgumentException("resource-site successor terminal lacks its exact pending predecessor receipt");
        }
        return FencedRecoveryPhysicalIntentSupport.transition(state.fencedRecovery(), prior, PhysicalIntentStatus.CONFLICTED,
                FencedRecoveryAsset.EFFECT);
    }

    private static ResourceSiteLifecycle terminalLifecycle(FrontierWorldState state, ResourceSiteLifecycle advanced,
                                                            ResourceSiteHarvestJob job, ResourceSiteHarvestProgressed progressed) {
        PhysicalIntent intent = state.physicalIntents().get(job.intentId());
        if (intent == null || (intent.status() != PhysicalIntentStatus.PREPARED && intent.status() != PhysicalIntentStatus.RUNNING)) {
            throw new IllegalArgumentException("resource-site COLD terminal lifecycle lacks its exact admissible physical intent");
        }
        ScheduledAction action = new ScheduledAction(progressed.coldScheduleId(), new SimInstant(progressed.coldDueAt()),
                0, job.siteId(), COLD_PROGRESS_KIND, 1);
        requireContinuationBinding(job, action);
        ResourceSiteHarvestJob completed = advanced.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast).orElseThrow();
        return advanced.harvestedDeferred(completed, intent.status() == PhysicalIntentStatus.PREPARED,
                ResourceSiteHarvestCausality.captured(state, completed, action, intent.status() == PhysicalIntentStatus.RUNNING));
    }

    public static FrontierWorldState reduceCropPrepared(FrontierWorldState state, SubjectId subject, ResourceSiteHarvestCropPrepared prepared) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(subject);
        ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast)
                .orElseThrow(() -> new IllegalArgumentException("resource-site harvest crop preparation has no active job at its declared site owner"));
        if (!job.id().equals(prepared.jobId()))
            throw new IllegalArgumentException("resource-site harvest crop preparation has a foreign job for its declared site owner");
        if (!job.atCurrentCropStation()) throw new IllegalArgumentException("resource-site harvest crop preparation requires its exact retained workstation");
        return state.withResourceSites(state.resourceSites().replace(lifecycle.prepareHarvestCrop(job, prepared.cropSlotIndex())));
    }

    /**
     * Advances one retained semantic edge without physical authority.  COLD may never forge a
     * lease or observed Minecraft body: it proves the current actor/cursor directly from the
     * canonical job, then atomically moves that same actor with the job cursor.
     */
    public static FrontierWorldState reduceColdTraversalAdvanced(FrontierWorldState state, SubjectId subject,
                                                                  ResourceSiteHarvestColdTraversalAdvanced advanced) {
        HarvestTraversal current = requireTraversal(state, subject, advanced.jobId(), advanced.workerId(), advanced.nextCursor());
        if (FrontierResourceSiteHarvestSceneSupport.hasNonClosedScene(state, current.job())) {
            throw new IllegalArgumentException("resource-site COLD traversal cannot advance while its physical lease is retained");
        }
        if (!FrontierSceneAdmission.available(state, List.of(current.job().workerId()))) {
            throw new IllegalArgumentException("resource-site COLD traversal cannot advance while its ambient authority is retained");
        }
        BodyPosition retained = current.job().traversal().linearCorridorSurfaces().get(current.job().traversalCursor()).standingBody();
        ActorLocation actor = state.actorLocations().get(current.job().workerId());
        if (actor == null || !actor.body().equals(retained)) {
            throw new IllegalArgumentException("resource-site COLD traversal actor diverges from its retained cursor");
        }
        ResourceSiteHarvestJob replacement = current.job().advanceTraversal(advanced.nextCursor());
        BodyPosition next = replacement.traversal().linearCorridorSurfaces().get(replacement.traversalCursor()).standingBody();
        java.util.Map<SubjectId, ActorLocation> actors = new java.util.LinkedHashMap<>(state.actorLocations());
        actors.put(replacement.workerId(), actor.withBody(next));
        return state.withChanges(FrontierWorldStateUpdate.begin()
                .actorLocations(actors)
                .resourceSites(state.resourceSites().replace(current.lifecycle().advanceHarvestTraversal(current.job(), advanced.nextCursor()))));
    }

    /**
     * Commits a loaded checkpoint from one exact HOT lease.  The same semantic job transition as
     * COLD is applied, but its observed body is additionally the lease recovery checkpoint and
     * the only canonical actor position.  No partial job/lease/actor state can be installed.
     */
    public static FrontierWorldState reduceHotTraversalAdvanced(FrontierWorldState state, SubjectId subject,
                                                                 ResourceSiteHarvestHotTraversalAdvanced advanced) {
        HarvestTraversal current = requireTraversal(state, subject, advanced.jobId(), advanced.workerId(), advanced.nextCursor());
        return FrontierResourceSiteHarvestSceneSupport.advanceWorker(state, current.lifecycle(), current.job(),
                current.replacement(), advanced.leaseId(), advanced.observedWorker());
    }

    /** Shared semantic precondition for both COLD and HOT executions of one retained edge. */
    private static HarvestTraversal requireTraversal(FrontierWorldState state, SubjectId subject, SubjectId jobId,
                                                      SubjectId workerId, int nextCursor) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(subject);
        ResourceSiteHarvestJob job = lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast)
                .orElseThrow(() -> new IllegalArgumentException("resource-site field-work traversal has no active job at its declared site owner"));
        if (!job.id().equals(jobId) || !job.workerId().equals(workerId))
            throw new IllegalArgumentException("resource-site field-work traversal has a foreign job or worker for its declared site owner");
        ResourceSiteHarvestJob replacement = job.advanceTraversal(nextCursor);
        return new HarvestTraversal(lifecycle, job, replacement);
    }

    private record HarvestTraversal(ResourceSiteLifecycle lifecycle, ResourceSiteHarvestJob job,
                                    ResourceSiteHarvestJob replacement) { }

    /**
     * An ambient body is free to complete a sub-cell local turn between harvest admission and
     * the first loaded scene tick.  The durable hand-off observation, rather than that stale
     * admission sample, is therefore the only correct start of an otherwise unstarted field
     * topology.  Once COLD or HOT has retained an edge, a later hand-off must prove the exact
     * retained station and may not rebase it.
     */
    public static FrontierWorldState rebaseForAmbientHandoff(FrontierWorldState state, SubjectId subject,
                                                              ResourceSiteHarvestSceneLeaseHandoff handoff) {
        ResourceSiteHarvestJob job = FrontierResourceSiteHarvestSceneSupport.require(state, FrontierSceneBehaviors.resourceSiteHarvest(handoff.lease()));
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(job.siteId());
        ResourceSite site = site(state, job.siteId());
        if (!subject.equals(site.settlementId()) || handoff.ambientMembers().size() != 1
                || !handoff.ambientMembers().getFirst().actorId().equals(job.workerId())) {
            throw new IllegalArgumentException("resource-site field-work hand-off must capture its one exact farmer");
        }
        SceneMemberPosition capture = handoff.ambientMembers().getFirst();
        ActorLocation current = state.actorLocations().get(job.workerId());
        if (current == null || current.condition().status() != ActorLifeStatus.ALIVE) {
            throw new IllegalArgumentException("resource-site field-work hand-off has no living farmer");
        }
        if (job.progress().completedCropSlots() == 0 && !job.progress().hasPendingCrop() && job.traversalCursor() == 0) {
            TraversalTopology rebased = ResourceSiteHarvestTraversal.compile(state.bootstrap(), site,
                    new ActorLocation(capture.body(), current.condition()), job.id());
            return state.withResourceSites(state.resourceSites().replace(lifecycle.rebaseUnstartedHarvestTraversal(job, rebased)));
        }
        BodyPosition retained = job.traversal().linearCorridorSurfaces().get(job.traversalCursor()).standingBody();
        if (!retained.equals(current.body()) || !retained.equals(capture.body())) {
            throw new IllegalArgumentException("resource-site field-work hand-off must retain its exact COLD/HOT cursor station");
        }
        return state;
    }

    public static List<ProposedEvent> planTransition(FrontierWorldState state, PhysicalIntent intent, PhysicalIntentTransition transition, long now) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(intent.causeSubjectId());
        if (lifecycle.harvestLineage().filter(ResourceSiteHarvestLineage::receiptPending)
                .filter(lineage -> lineage.predecessorIntentId().equals(intent.id())).isPresent()) {
            if (transition.status() == PhysicalIntentStatus.RUNNING) {
                FencedRecoveryPhysicalIntentSupport.requirePreparedExecutionAuthority(state.fencedRecovery(), intent,
                        FencedRecoveryAsset.EFFECT);
                validateRunningTransition(state, intent); return List.of(new ProposedEvent(lifecycle.siteId(), transition));
            }
            if (transition.status() == PhysicalIntentStatus.CONFIRMED && intent.status() == PhysicalIntentStatus.RUNNING) {
                return List.of(new ProposedEvent(lifecycle.siteId(), transition));
            }
            if (transition.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART
                    && (intent.status() == PhysicalIntentStatus.PREPARED || intent.status() == PhysicalIntentStatus.RUNNING)) {
                // COLD has already closed its task, output custody and exact-successor
                // eligibility. A later missing or foreign physical receipt therefore resolves
                // only this retained materialization owner into its typed local conflict.
                return List.of(new ProposedEvent(lifecycle.siteId(), transition));
            }
            throw new IllegalArgumentException("resource-site deferred harvest receipt has an invalid transition");
        }
        validateBinding(state, lifecycle, intent);
        ResourceSiteHarvestJob job = harvest(lifecycle, intent.id()); StrategicTask task = task(state, job.taskId(), StrategicTaskStatus.ACTIVE);
        if (transition.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART) {
            return List.of(new ProposedEvent(lifecycle.siteId(), transition), transition(task, StrategicTaskStatus.BLOCKED));
        }
        if (transition.status() == PhysicalIntentStatus.RUNNING) validateRunningTransition(state, intent);
        if (transition.status() == PhysicalIntentStatus.CONFIRMED && intent.status() != PhysicalIntentStatus.RUNNING) {
            throw new IllegalArgumentException("resource-site harvest confirmation requires its durable running boundary");
        }
        if (transition.status() != PhysicalIntentStatus.CONFIRMED) return List.of(new ProposedEvent(lifecycle.siteId(), transition));
        if (!job.progress().complete()) throw new IllegalArgumentException("resource-site harvest output cannot complete before every crop is observed");
        ResourceSiteLifecycle next = lifecycle.harvested();
        return List.of(new ProposedEvent(lifecycle.siteId(), transition), transition(task, StrategicTaskStatus.COMPLETED),
                new ProposedEvent(lifecycle.siteId(), new ScheduleEffect.Cancelled(coldProgress(job, now).id())),
                new ProposedEvent(lifecycle.siteId(), new ScheduleEffect.Created(ResourceSiteProcess.nextGrowth(next, Math.addExact(now,
                        state.bootstrap().ruleset().cadence().resourceGrowthStageInterval())))));
    }

    private static boolean hotLeaseOwnsCropWork(FrontierWorldState state, ResourceSiteHarvestJob job) {
        return state.sceneLeases().values().stream().filter(FrontierSceneBehaviors::isResourceSiteHarvest)
                .anyMatch(lease -> lease.status() == SceneLeaseStatus.HOT
                        && FrontierSceneBehaviors.resourceSiteHarvest(lease).siteId().equals(job.siteId())
                        && FrontierSceneBehaviors.resourceSiteHarvest(lease).jobId().equals(job.id()));
    }

    /**
     * A RUNNING harvest intent has exactly two lawful owners.  HOT may admit the next observed
     * crop while it owns the farmer body; after COLD has durably completed that same retained
     * 64-slot cursor, COLD may admit only the deferred physical receipt.  The latter never
     * creates a body, route, output, or alternate worker.
     */
    public static void validateRunningTransition(FrontierWorldState state, PhysicalIntent intent) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().site(intent.causeSubjectId());
        if (lifecycle.harvestLineage().filter(ResourceSiteHarvestLineage::receiptPending)
                .filter(lineage -> lineage.predecessorIntentId().equals(intent.id())).isPresent()) {
            ActorLocation actor = state.actorLocations().get(lifecycle.harvestLineage().orElseThrow().workerId());
            if (actor == null || actor.condition().status() != ActorLifeStatus.ALIVE
                    || !actor.body().equals(lifecycle.harvestLineage().orElseThrow().terminalBody())) {
                throw new IllegalArgumentException("resource-site deferred terminal admission has no living exact farmer");
            }
            return;
        }
        validateBinding(state, lifecycle, intent);
        ResourceSiteHarvestJob job = harvest(lifecycle, intent.id());
        if (hotLeaseOwnsCropWork(state, job)) return;
        ActorLocation actor = state.actorLocations().get(job.workerId());
        BodyPosition terminal = job.traversal().linearCorridorSurfaces().get(job.traversalCursor()).standingBody();
        if (!job.progress().complete() || FrontierResourceSiteHarvestSceneSupport.hasNonClosedScene(state, job)
                || actor == null || !actor.body().equals(terminal)) {
            throw new IllegalArgumentException("resource-site COLD terminal admission lacks its exact completed farmer cursor");
        }
    }

    public static void validateIntent(FrontierWorldState state, ResourceSiteLifecycle lifecycle, PhysicalIntent intent) {
        if (intent.status() != PhysicalIntentStatus.PREPARED) throw new IllegalArgumentException("resource-site harvest must begin prepared");
        validateBinding(state, lifecycle, intent);
    }

    public static void validateBinding(FrontierWorldState state, ResourceSiteLifecycle lifecycle, PhysicalIntent intent) {
        ResourceSiteHarvestJob job = harvest(lifecycle, intent.id()); ResourceSite site = site(state, lifecycle.siteId());
        BlockPosition origin = site.cropSlots().getFirst(); FixedPosition expected = new FixedPosition(FixedScalar.whole(origin.x()), FixedScalar.whole(origin.y()), FixedScalar.whole(origin.z()));
        if (!intent.roles().equals(PhysicalIntentRoleBinding.siteHarvest(job.siteId(), job.id(), job.workerId(), job.outputItemId()))
                || !intent.origin().equals(expected) || intent.radiusBlocks() != 0 || intent.postcondition() != PhysicalPostcondition.RESOURCE_SITE_HARVESTED_OBSERVED) {
            throw new IllegalArgumentException("resource-site harvest intent does not exactly bind its mature field and output");
        }
    }

    public static ResourceSiteHarvestJob harvest(ResourceSiteLifecycle lifecycle, PhysicalIntentId intentId) {
        return lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance).map(ResourceSiteHarvestJob.class::cast)
                .filter(job -> job.intentId().equals(intentId)).orElseThrow(() -> new IllegalArgumentException("resource-site harvest has no matching active work"));
    }

    private static ResourceSiteHarvestJob activeJobAtSite(FrontierWorldState state, SubjectId siteId) {
        ResourceSiteLifecycle lifecycle = state.resourceSites().sites().get(siteId);
        return lifecycle == null ? null : lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast).filter(job -> job.siteId().equals(siteId)).orElse(null);
    }

    /**
     * Accepts only a recoverable tail for the exact terminal owner that atomically retired it.
     * The renewable site retains one bounded predecessor lineage; once a later epoch replaces
     * that lineage, an older action is no longer classified and therefore fails closed.
     */
    private static boolean retiredContinuation(FrontierWorldState state, ScheduledAction action) {
        if (!COLD_PROGRESS_KIND.equals(action.kind()) || action.priority() != 0 || action.weight() != 1) return false;
        ResourceSiteLifecycle lifecycle = state.resourceSites().sites().get(action.subject());
        if (lifecycle == null) return false;
        return lifecycle.harvestLineage().stream().filter(ResourceSiteHarvestLineage::outputReceiptResolved)
                .map(ResourceSiteHarvestLineage::causality)
                .anyMatch(causality -> action.id().value().equals(causality.coldScheduleId())
                        && action.dueAt().ticks() == causality.coldDueAt());
    }

    /**
     * Traversal has its own persisted cadence.  Reusing the crop-work retry here made a
     * scheduler due turn the visible stop/start clock of a travelling farmer.  Once the next
     * retained edge would arrive at the crop station, retain the work retry instead: COLD may
     * wait for the real HOT crop effect, but it never paces a pending pedestrian edge.
     */
    private static long continuationInterval(FrontierWorldState state, ResourceSiteHarvestJob job) {
        int nextCursor = job.traversalCursor() + 1;
        return job.hasNextTraversalStep() && nextCursor < job.cropCursor()
                ? state.bootstrap().ruleset().cadence().resourceHarvestTraversalInterval()
                : state.bootstrap().ruleset().cadence().resourceHarvestRetryInterval();
    }


    private static List<ProposedEvent> blocked(StrategicTask task) {
        return List.of(transition(task, StrategicTaskStatus.BLOCKED));
    }

    private static void validateJob(FrontierWorldState state, ResourceSiteLifecycle lifecycle, ResourceSiteHarvestJob job) {
        if ((lifecycle.phase() != ResourceSitePhase.READY && lifecycle.phase() != ResourceSitePhase.HARVESTING)
                || lifecycle.growthStage() != ResourceSiteLifecycle.MATURE_STAGE) throw new IllegalArgumentException("resource-site harvest requires a ready field");
        if (lifecycle.phase() == ResourceSitePhase.HARVESTING && lifecycle.activeWork().filter(ResourceSiteHarvestJob.class::isInstance)
                .map(ResourceSiteHarvestJob.class::cast).filter(job::equals).isEmpty()) {
            throw new IllegalArgumentException("resource-site harvest completion does not match active work");
        }
        ResourceSite site = site(state, job.siteId()); Settlement settlement = settlement(state, site.settlementId());
        if (job.progress().totalCropSlots() != state.resourceSites().cycle(job.siteId()).layout().cells().size())
            throw new IllegalArgumentException("resource-site harvest job has a foreign admitted cell count");
        StrategicTask task = task(state, job.taskId(), StrategicTaskStatus.ACTIVE);
        if (!task.ownerId().equals(settlement.id()) || !task.resourceSiteTarget().equals(java.util.Optional.of(job.siteId()))) {
            throw new IllegalArgumentException("resource-site harvest job has a foreign strategic task");
        }
        if (state.structureConditions().get(site.facilityId()) != StructureCondition.INTACT) throw new IllegalArgumentException("resource-site harvest farm is unavailable");
        ResidentProfile worker = lifecycle.phase() == ResourceSitePhase.READY
                ? FrontierWorldStateSupport.availableFieldResident(state, settlement.id(), ResidentProfession.AGRICULTURAL_WORKER).orElse(null)
                : state.humanPopulation().resident(job.workerId());
        if (worker == null || !worker.id().equals(job.workerId()) || worker.profession() != ResidentProfession.AGRICULTURAL_WORKER) {
            throw new IllegalArgumentException("resource-site harvest worker is unavailable");
        }
        if (lifecycle.phase() == ResourceSitePhase.READY) {
            ActorLocation location = state.actorLocations().get(job.workerId());
            if (location == null || !job.traversal().equals(ResourceSiteHarvestTraversal.compile(state.bootstrap(), site, location, job.id()))
                    || job.traversalCursor() != 0) {
                throw new IllegalArgumentException("resource-site harvest must pin its worker's immutable field-work traversal at admission");
            }
        }
        if (lifecycle.phase() == ResourceSitePhase.HARVESTING) {
            HumanAssignment assignment = HumanAssignmentProjection.compile(state).assignment(job.workerId());
            if (assignment.kind() != HumanAssignmentKind.FIELD_HARVEST || !assignment.ownerId().equals(java.util.Optional.of(job.id()))) {
                throw new IllegalArgumentException("resource-site harvest worker lacks the exact active assignment");
            }
        }
        SubjectId depot = FrontierWorldState.depotId(settlement.id());
        if (!job.outputSlot().containerId().equals(depot) || !state.containerSlotAvailable(job.outputSlot())) {
            throw new IllegalArgumentException("resource-site harvest output slot is unavailable");
        }
        if (state.inventory().items().containsKey(job.outputItemId())) throw new IllegalArgumentException("resource-site harvest output identity already exists");
    }

    private static ResourceSiteHarvestJob job(FrontierWorldState state, ResourceSiteLifecycle lifecycle, StrategicTask task, ResidentProfile farmer,
                                              InventoryCustody.ContainerSlot outputSlot) {
        String suffix = lifecycle.siteId().value().substring("site:".length()) + "-" + lifecycle.growthEpoch();
        SubjectId jobId = new SubjectId("job:site-harvest-" + suffix);
        ResourceSite site = site(state, lifecycle.siteId()); ActorLocation worker = state.actorLocations().get(farmer.id());
        if (worker == null) throw new IllegalArgumentException("resource-site harvest worker has no canonical body");
        return new ResourceSiteHarvestJob(jobId, task.id(), lifecycle.siteId(), farmer.id(),
                new SubjectId("item:site-harvest-" + suffix + "-wheat"), outputSlot, new PhysicalIntentId("intent:site-harvest-" + suffix),
                ResourceSiteHarvestProgress.notStarted(site.layout().cells().size()),
                ResourceSiteHarvestTraversal.compile(state.bootstrap(), site, worker, jobId), 0);
    }

    private static PhysicalIntent intent(ResourceSite site, ResourceSiteHarvestJob job) {
        BlockPosition origin = site.cropSlots().getFirst();
        return new PhysicalIntent(job.intentId(), PhysicalIntentKind.RESOURCE_SITE_HARVEST, PhysicalIntentStatus.PREPARED, job.siteId(),
                PhysicalIntentRoleBinding.siteHarvest(job.siteId(), job.id(), job.workerId(), job.outputItemId()),
                new FixedPosition(FixedScalar.whole(origin.x()), FixedScalar.whole(origin.y()), FixedScalar.whole(origin.z())), 0,
                PhysicalPostcondition.RESOURCE_SITE_HARVESTED_OBSERVED, io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.RESOURCE_SITE_HARVEST);
    }

    private static StrategicTask task(FrontierWorldState state, SubjectId taskId, StrategicTaskStatus status) {
        StrategicTask task = state.strategicPlans().tasks().get(taskId);
        if (task == null || task.kind() != StrategicTaskKind.HARVEST_RESOURCE_SITE || task.status() != status) {
            throw new IllegalArgumentException("resource-site harvest has no matching strategic task");
        }
        return task;
    }
    private static ProposedEvent transition(StrategicTask task, StrategicTaskStatus status) {
        return new ProposedEvent(task.ownerId(), new StrategicTaskTransition(task.id(), status));
    }
    private static ProposedEvent schedule(ScheduledAction action) { return new ProposedEvent(action.subject(), new ScheduleEffect.Created(action)); }
    private static ProposedEvent reschedule(ScheduledAction current, ScheduledAction replacement) {
        if (!current.id().equals(replacement.id())) throw new IllegalArgumentException("resource-site harvest COLD step must retain its schedule identity");
        return new ProposedEvent(current.subject(), new ScheduleEffect.Rescheduled(current.id(), replacement));
    }

    private static ResourceSite site(FrontierWorldState state, SubjectId siteId) {
        ResourceSite site = FrontierResourceSitePlan.compile(state.bootstrap()).get(siteId);
        if (site == null) throw new IllegalArgumentException("resource-site harvest has an unknown site"); return site;
    }
    private static Settlement settlement(FrontierWorldState state, SubjectId settlementId) { return FrontierWorldStateSupport.settlement(state.bootstrap(), settlementId); }
}
