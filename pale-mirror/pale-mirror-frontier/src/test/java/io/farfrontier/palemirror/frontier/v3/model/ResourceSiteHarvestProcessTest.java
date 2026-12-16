package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestProcess;
import io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestRetargeting;
import io.farfrontier.palemirror.frontier.v3.process.ResourceSiteProcess;
import io.farfrontier.palemirror.frontier.v3.process.StrategicObjectiveProcess;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static io.farfrontier.palemirror.frontier.v3.model.HarvestObservationFixture.inspectGoal;

/** Remaining aggregate-harvest helpers for tests awaiting disposition. */
class ResourceSiteHarvestProcessTest {

    static FrontierWorldState initial() { return initial(125L); }
    static FrontierWorldState initial(long seed) {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:resource-site-harvest-" + seed), seed));
    }
    static FrontierWorldState ready(FrontierWorldState state) {
        SubjectId site = new SubjectId("site:1-wheat-field");
        var preparation = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(site, 4_000L));
        state = ResourceSiteProcess.reducePreparationStarted(state, site, (ResourceSitePreparationStarted) preparation.getFirst().payload());
        state = ResourceSiteProcess.reducePrepared(state, site, (ResourceSitePrepared) preparation.get(1).payload());
        for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) {
            ResourceSiteLifecycle current = state.resourceSites().site(site);
            state = ResourceSiteProcess.reduceGrowth(state, site, new ResourceSiteGrowthAdvanced(site, current.growthEpoch(), current.growthStage()));
        }
        return state;
    }
    static ColdHarvest coldHarvestAfterSteps(long seed, int coldSteps) {
        return coldHarvestAfterSteps(seed, coldSteps, true);
    }
    private static ColdHarvest coldHarvestAfterSteps(long seed, int coldSteps, boolean small) {
        return coldHarvestAfterSteps(seed, coldSteps, small, true);
    }
    static ColdHarvest awaitingEquipment(long seed) { return coldHarvestAfterSteps(seed, 0, true, false); }
    static ColdHarvest coldHarvestAfterSteps(long seed, int coldSteps,
            java.util.function.UnaryOperator<FrontierWorldState> initialStorage) {
        return coldHarvestAfterSteps(seed, coldSteps, true, true, initialStorage);
    }
    private static ColdHarvest coldHarvestAfterSteps(long seed, int coldSteps, boolean small, boolean equipped) {
        return coldHarvestAfterSteps(seed, coldSteps, small, equipped, java.util.function.UnaryOperator.identity());
    }
    private static ColdHarvest coldHarvestAfterSteps(long seed, int coldSteps, boolean small, boolean equipped,
            java.util.function.UnaryOperator<FrontierWorldState> initialStorage) {
        // Single-batch helpers keep an explicit 64-cell fixture; live bootstrap size is independent.
        WorldId world = new WorldId("frontier:resource-site-harvest-" + seed);
        FrontierWorldState state = ready(FrontierWorldState.initial(small
                ? FrontierResourceSiteHarvestFixture.smallFieldBootstrap(world, seed)
                : FrontierBootstrapper.create(world, seed)));
        state = initialStorage.apply(state);
        SubjectId site = new SubjectId("site:1-wheat-field");
        // These older harvest fixtures exercise the 22k work instant. Keep that
        // instant within a declared WORK window instead of bypassing activity policy.
        state = state.withHumanPopulation(state.humanPopulation().withSchedule(new SubjectId("settlement:1"),
                new SettlementDailySchedule(24_000, List.of(
                        new SettlementDailySchedule.Segment(0, 23_999, SettlementDailySchedule.Window.WORK),
                        new SettlementDailySchedule.Segment(23_999, 24_000, SettlementDailySchedule.Window.FREE)))));
        var opportunity = StrategicObjectiveProcess.planResourceHarvestOpportunity(state,
                StrategicObjectiveProcess.resourceHarvestOpportunity(state, state.resourceSites().site(site), 22_000L));
        state = StrategicObjectiveProcess.reduceObjective(state, new SubjectId("settlement:1"),
                (StrategicObjectiveSelected) opportunity.getFirst().payload());
        state = StrategicObjectiveProcess.reduceTask(state, new SubjectId("settlement:1"),
                (StrategicTaskPlanned) opportunity.get(1).payload());
        StrategicTask task = state.strategicPlans().tasks().values().stream()
                .filter(value -> value.kind() == StrategicTaskKind.HARVEST_RESOURCE_SITE).findFirst().orElseThrow();
        var start = ResourceSiteHarvestProcess.plan(state, ResourceSiteHarvestProcess.start(task, 22_100L));
        state = StrategicObjectiveProcess.reduceTaskTransition(state, new SubjectId("settlement:1"),
                (StrategicTaskTransition) start.getFirst().payload());
        state = ResourceSiteHarvestProcess.reduceStarted(state, site, (ResourceSiteHarvestStarted) start.get(1).payload());
        state = ResourceSiteHarvestProcess.reducePrepared(state, site, ((PhysicalIntentPrepared) start.get(2).payload()).intent());
        if (equipped) {
            var admitted = ((ResourceSiteHarvestStarted) start.get(1).payload()).job();
            state = state.withActorBody(admitted.workerId(), admitted.equipment().source().station().standingBody());
            state = io.farfrontier.palemirror.frontier.v3.process.FieldEquipmentProcess.reduce(state, site,
                    new FieldEquipmentChanged(site, admitted.id(), WorkToolAssignment.Stage.ACQUIRING,
                            FieldEquipmentChanged.Action.COLD_TRANSFER, Optional.empty()), 22_100L);
        }
        ScheduledAction due = start.stream().map(ProposedEvent::payload).filter(ScheduleEffect.Created.class::isInstance)
                .map(ScheduleEffect.Created.class::cast).map(ScheduleEffect.Created::action).findFirst().orElseThrow();
        for (int index = 0; index < coldSteps; index++) {
            var step = stepCold(state, site, due);
            state = step.state(); due = step.next();
        }
        return new ColdHarvest(state, site, (ResourceSiteHarvestJob) state.resourceSites().site(site).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow());
    }
    static ColdHarvest fullBatchAtDepotWithoutFutureCapacity() {
        var start = coldHarvestAfterSteps(125L, 0, false);
        FrontierWorldState state = start.state();
        ScheduledAction due = ResourceSiteHarvestProcess.coldProgress(start.job(), 22_301L);
        ResourceSiteHarvestJob job = start.job();
        for (int step = 0; step < 1024 && !job.returningForBatch(); step++) {
            Step next = stepCold(state, start.site(), due);
            state = next.state(); due = next.next();
            job = state.resourceSites().site(start.site()).harvestJob(job.id()).orElseThrow();
        }
        assertTrue(job.returningForBatch());
        assertEquals(64, job.undeliveredYieldQuantity());
        state = state.withActorBody(job.workerId(), ResourceSiteHarvestGoal.depotPort(state, job).stations().getFirst().standingBody());
        var depot = job.outputSlot().containerId();
        for (int stack = 0; stack < 54 && state.firstFreeContainerSlot(depot).isPresent(); stack++) {
            var resources = state.inventory().fungibleResources();
            var lots = new java.util.LinkedHashMap<>(resources.lots());
            var id = new SubjectId("lot:capacity-turnover-bread-" + stack);
            lots.put(id, new ResourceLot(id, new SubjectId("settlement:1"), "minecraft:bread", 64, "test", List.of()));
            var accounts = new java.util.LinkedHashMap<>(resources.accounts());
            var account = accounts.get(job.depotAccountId());
            var quantities = new java.util.LinkedHashMap<>(account.lotQuantities()); quantities.put(id, 64);
            accounts.put(account.id(), new CustodyAccount(account.id(), account.custody(), quantities, account.claimQuantities()));
            state = state.withInventory(state.inventory().withFungibleResources(new FungibleResourceLedger(
                    lots, resources.claims(), accounts, resources.bindings())));
        }
        assertTrue(state.firstFreeContainerSlot(depot).isEmpty());
        return new ColdHarvest(state, start.site(), job);
    }
    static HotHarvest hotHarvestAfterColdSteps(int coldSteps) { return hotHarvestAfterColdSteps(125L, coldSteps); }
    static ColdHarvest coldHarvestWithCargo(long seed) {
        ColdHarvest start = coldHarvestAfterSteps(seed, 0);
        FrontierWorldState state = start.state();
        ScheduledAction due = ResourceSiteHarvestProcess.coldProgress(start.job(), 22_301L);
        for (int turn = 0; turn < 256 && !state.inventory().fungibleResources().accounts()
                .containsKey(start.job().actorAccountId()); turn++) {
            Step step = stepCold(state, start.site(), due); state = step.state(); due = step.next();
        }
        assertTrue(state.inventory().fungibleResources().accounts().containsKey(start.job().actorAccountId()),
                "fixture must reach cargo; actual choice=" + ResidentActivityCoordinator.assessEligibility(state, start.job().workerId(), due.dueAt().ticks())
                        + " at=" + due.dueAt().ticks() + " movement=" + state.actorMovements().get(start.job().workerId()));
        return new ColdHarvest(state, start.site(), (ResourceSiteHarvestJob) state.resourceSites().site(start.site()).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow());
    }
    static HotHarvest hotHarvestAfterColdSteps(long seed, int coldSteps) {
        ColdHarvest cold = coldHarvestAfterSteps(seed, coldSteps);
        SceneLease lease = newHarvestLease(cold.state(), cold.site(), cold.job(), "hot-goal-" + seed + "-" + coldSteps);
        FrontierWorldState state = confirmedPhysicalParticipants(cold.state().prepareSceneLease(lease), lease)
                .transitionSceneLease(lease.id(), SceneLeaseStatus.HOT);
        return new HotHarvest(state, cold.site(), cold.job(), state.sceneLeases().get(lease.id()));
    }
    /** Modeled physical evidence, not native acceptance or a scene-owned body transition. */
    static FrontierWorldState confirmedPhysicalParticipants(FrontierWorldState state, SceneLease lease) {
        for (var member : lease.members()) {
            var body = ActorBodyAuthority.current(state, member.actorId());
            if (ActorBodyAuthority.require(state, body).phase() == FencedRecoveryPhase.RUNNING) continue;
            var location = state.actorLocations().get(member.actorId());
            state = ActorBodyAuthority.present(state, new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent(
                    body, location.body(), location.condition().health(), location.body(), location.condition().health(), java.util.Optional.empty(), java.util.Optional.empty()));
        }
        return state;
    }
    static SceneLease newHarvestLease(FrontierWorldState state, SubjectId site, ResourceSiteHarvestJob job, String suffix) {
        BodyPosition current = state.actorLocations().get(job.workerId()).body();
        BlockPosition anchor = FrontierResourceSitePlan.compile(state.bootstrap()).get(site).cropSlots()
                .get(job.progress().complete() ? job.progress().lastCompletedCropSlotIndex()
                        : job.progress().nextCropSlotIndex());
        return SceneLease.forCause(new SceneLeaseId("lease:site-harvest-" + suffix), state.bootstrap().worldId(),
                new ResourceSiteHarvestSceneCause(site, job.id()), anchor, new SimInstant(22_300L), 1L,
                SceneLeaseStatus.PREPARED,
                List.of(new SceneMember(job.workerId(), SceneLease.deterministicEntityId(state.bootstrap().worldId(), job.workerId()))), java.util.Set.of(job.workerId()), Optional.empty());
    }
    static FrontierWorldState completeHarvestWorkHot(FrontierWorldState state, SubjectId site,
                                                    ResourceSiteHarvestJob job, SceneLeaseId leaseId) {
        for (int slot = job.progress().completedCropSlots(); slot < job.progress().totalCropSlots(); slot++) {
            ResourceSiteHarvestJob current = (ResourceSiteHarvestJob) state.resourceSites().site(site).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
            ResourceSiteHarvestGoal goal = ResourceSiteHarvestGoal.current(state, current);
            BodyPosition station = goal.representative().standingBody();
            if (!ResourceSiteHarvestGoal.actorAtWorkCell(state, current))
                state = inspectGoal(state, site, current, leaseId);
            state = completeLabourHot(state, site, leaseId);
            current = (ResourceSiteHarvestJob) state.resourceSites().site(site).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
            int selected = current.progress().nextCropSlotIndex();
            state = ResourceSiteHarvestProcess.reduceCropPrepared(state, site,
                    new ResourceSiteHarvestCropPrepared(current.id(), selected, current.target().generation()));
            ResourceFieldCycle field = state.resourceSites().cycle(site);
            ResourceFieldLayout.CellId cell = field.layout().cells().get(selected).id();
            ScheduledAction due = ResourceSiteHarvestProcess.coldProgress(current, 22_301L);
            SceneLease lease = state.sceneLeases().get(leaseId);
            int hand = ResourceSiteHarvestCargo.quantity(state, current) +
                    (field.expectedWorkOutcome(cell) == ResourceFieldCycle.WorkOutcome.HARVESTED ? 1 : 0);
            state = ResourceSiteHarvestProcess.reduceProgressed(state, site,
                    new ResourceSiteHarvestProgressed(site, field.epoch(), current.id(), current.progress().completedCropSlots() + 1,
                            field.layout().revision(), cell, current.target().generation(), field.expectedWorkOutcome(cell), due.id(), due.dueAt().ticks(),
                            Optional.of(new ResourceSiteHarvestProgressed.HandObservation(
                                    new PhysicalStackAddress.ActorHand(current.workerId(), lease.members().getFirst().entityId()),
                                    lease.revision(), hand))));
            var accepted = state.resourceSites().site(site).harvestJob(current.id()).orElseThrow().progress().acceptance();
            if (accepted.isPresent()) state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestAcceptanceProcess
                    .acknowledge(state, site, new ResourceSiteHarvestWorkAcknowledged(accepted.orElseThrow()));
        }
        return state;
    }
    static FrontierWorldState completeLabourHot(FrontierWorldState state, SubjectId site, SceneLeaseId lease) {
        var job = (ResourceSiteHarvestJob) state.resourceSites().site(site).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        long tick = job.progress().work().map(WorkProgress::evaluatedAtTick).orElse(22_301L);
        for (int interval = 0; interval < 8 && !job.progress().work().map(WorkProgress::complete).orElse(false); interval++) {
            boolean running = job.progress().work().map(WorkProgress::running).orElse(false);
            if (running) tick = job.progress().work().orElseThrow().activeUntilTick();
            else if (!ResidentActivityCoordinator.ordinaryWorkPermitted(state, job.workerId(), tick))
                tick = ResidentActivityCoordinator.nextOrdinaryWorkCheck(state, job.workerId(), tick);
            var changed = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestWorkProcess.change(
                    state, job, tick, !running, ResourceSiteHarvestProcess.coldProgress(job, tick), Optional.of(lease));
            state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestWorkProcess.reduce(state, site, changed);
            job = (ResourceSiteHarvestJob) state.resourceSites().site(site).harvestJobs().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        }
        assertTrue(job.progress().work().orElseThrow().complete());
        return state;
    }
    static Step stepCold(FrontierWorldState state, SubjectId site, ScheduledAction due) {
        ScheduledAction next = null;
        for (ProposedEvent event : ResourceSiteHarvestProcess.planColdProgress(state, due)) {
            switch (event.payload()) {
                case FieldEquipmentChanged changed -> state = io.farfrontier.palemirror.frontier.v3.process.FieldEquipmentProcess.reduce(
                        state, site, changed, due.dueAt().ticks());
                case ResourceSiteHarvestColdGoalAdvanced advanced -> state = ResourceSiteHarvestProcess.reduceColdGoalAdvanced(state, site, advanced);
                case ResourceSiteHarvestLabourChange changed -> state = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestWorkProcess.reduce(state, site, changed);
                case ResourceSiteHarvestImmatureCellSkipped skipped -> state = ResourceSiteHarvestProcess.reduceCellSkipped(state, site, skipped);
                case ResourceSiteHarvestCropPrepared prepared -> state = ResourceSiteHarvestProcess.reduceCropPrepared(state, site, prepared);
                case ResourceSiteHarvestColdWorkCompleted completed -> state = ResourceSiteHarvestProcess.reduceColdWorkCompleted(state, site, completed);
                case ResourceSiteHarvestProgressed progressed -> state = ResourceSiteHarvestProcess.reduceProgressed(state, site, progressed);
                case ResourceSiteHarvestReturned returned -> state = ResourceSiteHarvestProcess.reduceReturned(state, site, returned, returned.coldDueAt());
                case ResourceSiteHarvestColdGoalHeld held -> state = ResourceSiteHarvestProcess.reduceColdGoalHeld(state, site, held);
                case ResourceSiteHarvestBlockedCellSkipped skipped -> state = ResourceSiteHarvestProcess.reduceBlockedCellSkipped(state, site, skipped);
                case ResourceSiteHarvestTargetRetargeted retargeted -> state = ResourceSiteHarvestRetargeting.reduceTargetRetargeted(state, site, retargeted);
                case ResourceSiteHarvestStorageRetargeted retargeted -> state = HarvestStorageReplacement.apply(state, site, retargeted);
                case ScheduleEffect.Rescheduled scheduled -> next = scheduled.replacement();
                default -> { }
            }
        }
        return new Step(state, next);
    }
    record HotHarvest(FrontierWorldState state, SubjectId site, ResourceSiteHarvestJob job, SceneLease lease) { }
    record ColdHarvest(FrontierWorldState state, SubjectId site, ResourceSiteHarvestJob job) { }
    record Step(FrontierWorldState state, ScheduledAction next) { }
}
