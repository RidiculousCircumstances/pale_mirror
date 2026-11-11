package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClockOwnerPreparationTest {
    @Test void anUnfinishedTownCannotFreezeAnotherTownsNutritionOrFieldClock() {
        var original = initial();
        var first = original.bootstrap().settlements().getFirst().residents().getFirst();
        var second = original.bootstrap().settlements().get(1).residents().getFirst();
        var site = original.resourceSites().siteIdsIn(second.settlementId()).getFirst();
        var state = prepared(original, site);
        var firstClock = need(state, first); var secondClock = need(state, second);
        long horizon = Math.max(firstClock.dueAt().ticks(), secondClock.dueAt().ticks());
        var plantClock = ResourceFieldGrowthProcess.next(state.resourceSites().site(site), horizon);
        var released = new AtomicBoolean();
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), state.bootstrap().seed());
        var delegate = base.scheduledPlanner();
        var planner = new ScheduledActionPlanner<FrontierWorldState>() {
            @Override public List<ProposedEvent> plan(FrontierWorldState s, ScheduledAction a) {
                throw new AssertionError("clock preparation bypassed its declared owner: " + a.kind());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState s, ScheduledAction a, SimInstant at) {
                return delegate.advice(s, a, at);
            }
            @Override public Optional<ScheduledAdviceCalculation<FrontierWorldState>> beginAdvice(ScheduledAdvisory<FrontierWorldState> work) {
                if (!work.executionOwner().subject().equals(first.settlementId()))
                    return ScheduledActionPlanner.super.beginAdvice(work);
                var result = work.prepare();
                return Optional.of(new ScheduledAdviceCalculation<>() {
                    @Override public boolean ready() { return released.get(); }
                    @Override public Optional<ScheduledAdvisory.Completion<FrontierWorldState>> poll() {
                        return released.get() ? Optional.of(result) : Optional.empty();
                    }
                });
            }
            @Override public ScheduledCalculation begin(FrontierWorldState s, ScheduledAction a, SimInstant at) {
                throw new AssertionError("clock acquired the global exact predecessor");
            }
        };
        var config = new FrontierEngineConfiguration<>(base.worldId(), state, SimInstant.ZERO, base.commandPlanner(), planner,
                base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(),
                List.of(firstClock, secondClock, plantClock), base.transactionCommitter(), base.stateValidator());
        var engine = FrontierEngines.createCanonicalStateAccess(config);
        var firstTurn = engine.advanceTo(new SimInstant(horizon), new WorkBudget(3, 64));
        assertEquals(EngineStatus.Kind.ACTIVE, firstTurn.status().kind());
        assertFalse(engine.hasPendingCalculation());
        var progressed = engine.canonicalState().state();
        assertEquals(state.humanPopulation().nutrition(first.id()), progressed.humanPopulation().nutrition(first.id()));
        assertEquals(secondClock.dueAt().ticks(), progressed.humanPopulation().nutrition(second.id()).lastEvaluatedTick());
        assertEquals(state.resourceSites().site(site).growthStage() + 1, progressed.resourceSites().site(site).growthStage());
        assertTrue(engine.checkpoint().schedules().contains(firstClock));
        // Several unrelated publications and a newer global clock do not
        // invalidate the first resident's unchanged local interval.
        released.set(true);
        engine.advanceTo(new SimInstant(horizon + 20), new WorkBudget(1, 64));
        assertEquals(firstClock.dueAt().ticks(), engine.canonicalState().state().humanPopulation().nutrition(first.id()).lastEvaluatedTick());
        assertFalse(engine.checkpoint().schedules().contains(firstClock));
        assertEquals(new SimInstant(horizon + 20), engine.canonicalState().instant());
    }

    @Test void oldNutritionCannotOverwriteAMealOrACompletedInterval() {
        var state = initial(); var resident = state.bootstrap().settlements().getFirst().residents().getFirst();
        var action = need(state, resident);
        var result = ResidentNeedProcess.planner().advice(state, action, action.dueAt()).orElseThrow().prepare();
        var integration = (ResidentNeedIntegrated) ResidentNeedProcess.plan(state, action).stream()
                .filter(event -> event.payload() instanceof ResidentNeedIntegrated).findFirst().orElseThrow().payload();
        var changed = ResidentNeedProcess.reduce(state, resident.id(), integration);
        assertTrue(result.revalidate(changed, new SimInstant(action.dueAt().ticks() + 1)).isEmpty());
        assertEquals("INPUTS_CHANGED", result.rejectionReason());
        assertTrue(result.revalidate(state, new SimInstant(action.dueAt().ticks() - 1)).isEmpty());
        assertEquals("TIME_REVERSED", result.rejectionReason());
        var ready = assertInstanceOf(ScheduledPreparation.Ready.class,
                result.revalidate(state, new SimInstant(action.dueAt().ticks() + 100)).orElseThrow());
        var retained = (ResidentNeedIntegrated) ready.prepare().get().stream()
                .filter(event -> event.payload() instanceof ResidentNeedIntegrated).findFirst().orElseThrow().payload();
        assertEquals(action.dueAt().ticks(), retained.atTick(), "publication never retimestamps a biological interval");
    }

    @Test void actorDeathInvalidatesPendingPhysiologyEvenWithUnchangedNutrition() {
        var state = initial(); var resident = state.bootstrap().settlements().getFirst().residents().getFirst();
        var action = need(state, resident);
        var result = ResidentNeedProcess.planner().advice(state, action, action.dueAt()).orElseThrow().prepare();
        var bodies = new LinkedHashMap<>(state.actorLocations());
        var body = bodies.get(resident.id()); bodies.put(resident.id(), body.deadAt(body.body()));
        var dead = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(bodies));
        assertTrue(result.revalidate(dead, action.dueAt()).isEmpty());
        assertEquals(state.humanPopulation().nutrition(resident.id()), dead.humanPopulation().nutrition(resident.id()));
        var retired = ResidentNeedProcess.planner().advice(dead, action, action.dueAt()).orElseThrow().prepare()
                .revalidate(dead, action.dueAt()).orElseThrow().prepare().get();
        assertEquals(List.of(new ProposedEvent(resident.id(), new ScheduleEffect.Consumed(action.id()))), retired);
    }

    @Test void anotherFieldsGrowthDoesNotCancelAnUnchangedFieldButItsOwnGrowthDoes() {
        var state = initial();
        var first = state.resourceSites().siteIdsIn(state.bootstrap().settlements().getFirst().id()).getFirst();
        var second = state.resourceSites().siteIdsIn(state.bootstrap().settlements().get(1).id()).getFirst();
        state = prepared(prepared(state, first), second);
        var action = ResourceFieldGrowthProcess.next(state.resourceSites().site(first), 5000);
        var result = ResourceFieldGrowthProcess.planner().advice(state, action, action.dueAt()).orElseThrow().prepare();
        var otherAction = ResourceFieldGrowthProcess.next(state.resourceSites().site(second), 5000);
        var other = grow(state, otherAction);
        assertInstanceOf(ScheduledPreparation.Ready.class, result.revalidate(other, new SimInstant(5100)).orElseThrow());
        assertTrue(result.revalidate(grow(other, action), new SimInstant(5100)).isEmpty());
        assertEquals("INPUTS_CHANGED", result.rejectionReason());
    }

    @Test void pendingClockIsRecoveredFromItsScheduleWithoutReplayingAnUnpublishedResult() {
        var state = initial(); var profile = state.bootstrap().settlements().getFirst().residents().getFirst();
        var action = need(state, profile);
        var base = FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), state.bootstrap().seed());
        var config = new FrontierEngineConfiguration<>(base.worldId(), state, SimInstant.ZERO, base.commandPlanner(), base.scheduledPlanner(),
                base.reducer(), base.stateCodec(), base.projectionMapper(), base.limits(), List.of(action), base.transactionCommitter(), base.stateValidator());
        var before = FrontierEngines.createCanonicalStateAccess(config);
        var recovered = FrontierEngines.recoverCanonicalStateAccess(config, new RecoveryImage(base.worldId(),
                Optional.of(new SnapshotRecord(before.checkpoint(), 0L)), List.of()));
        var result = recovered.advanceTo(action.dueAt(), new WorkBudget(1, 64));
        assertEquals(EngineStatus.Kind.ACTIVE, result.status().kind());
        assertEquals(1, result.transactions().size());
        assertEquals(action.dueAt().ticks(), recovered.canonicalState().state().humanPopulation().nutrition(profile.id()).lastEvaluatedTick());
        assertFalse(recovered.checkpoint().schedules().contains(action));
        assertEquals(1, recovered.checkpoint().schedules().stream().filter(a -> a.kind().equals(ResidentNeedProcess.REVIEW)).count());
    }

    @Test void hiveGrowthSurvivesForeignNutritionButRejectsNewStockAndItsOwnRetiredJob() {
        var state = growthTask(initial()); var hive = state.bootstrap().hive().id();
        var task = state.strategicPlans().tasks().values().iterator().next();
        var action = HiveGrowthProcess.start(task, 100);
        var absent = HiveGrowthProcess.startPlanner().advice(state, action, action.dueAt()).orElseThrow().prepare();
        var stocked = biomass(state);
        assertTrue(absent.revalidate(stocked, new SimInstant(120)).isEmpty(), "new stock must reopen a negative admission");
        var competingTask = new StrategicTask(new SubjectId("task:competing-owner-growth"), task.objectiveId(), hive,
                StrategicTaskKind.GROW_HIVE_ORGANISM, Optional.empty(), List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS),
                List.of(), StrategicTaskStatus.PENDING);
        stocked = stocked.withStrategicPlans(stocked.strategicPlans().addTask(competingTask));
        var competingAction = HiveGrowthProcess.start(competingTask, 100);
        var competing = HiveGrowthProcess.startPlanner().advice(stocked, competingAction, competingAction.dueAt()).orElseThrow().prepare();
        var result = HiveGrowthProcess.startPlanner().advice(stocked, action, action.dueAt()).orElseThrow().prepare();
        var resident = stocked.bootstrap().settlements().getFirst().residents().getFirst();
        var foreign = nutrition(stocked, need(stocked, resident));
        var publication = assertInstanceOf(ScheduledPreparation.Ready.class,
                result.revalidate(foreign, new SimInstant(200)).orElseThrow());
        var events = publication.prepare().get();
        var job = ((HiveGrowthStarted) events.stream().filter(e -> e.payload() instanceof HiveGrowthStarted).findFirst().orElseThrow().payload()).job();
        var complete = ((ScheduleEffect.Created) events.stream().filter(e -> e.payload() instanceof ScheduleEffect.Created).findFirst().orElseThrow().payload()).action();
        var active = foreign.withStrategicPlans(foreign.strategicPlans().transitionTask(task.id(), StrategicTaskStatus.ACTIVE));
        var started = HiveGrowthProcess.reduceStarted(active, hive, new HiveGrowthStarted(job));
        assertTrue(competing.revalidate(started, new SimInstant(200)).isEmpty(),
                "two independently prepared tasks cannot reserve the same biomass or colony growth slot");
        var consumed = HiveGrowthProcess.reduceConsumed(started, hive, new HiveGrowthBiomassConsumed(job.id(), job.consumedItemId()));
        consumed = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(consumed));
        var birth = HiveGrowthProcess.completionPlanner().advice(consumed, complete, complete.dueAt()).orElseThrow().prepare();
        var another = consumed.bootstrap().settlements().get(1).residents().getFirst();
        var advanced = nutrition(consumed, need(consumed, another));
        var ready = assertInstanceOf(ScheduledPreparation.Ready.class,
                birth.revalidate(advanced, new SimInstant(complete.dueAt().ticks() + 50)).orElseThrow());
        var born = (HiveGrowthCompleted) ready.prepare().get().getFirst().payload();
        var completed = HiveGrowthProcess.reduceCompleted(advanced, hive, born);
        assertTrue(completed.actorLocations().containsKey(job.bioform().id()));
        assertFalse(completed.hiveColony().growthJobs().containsKey(job.id()));
        assertTrue(birth.revalidate(completed, new SimInstant(complete.dueAt().ticks() + 51)).isEmpty());
        assertFalse(completed.inventory().fungibleResources().lots().containsKey(job.consumedItemId()), "birth cannot recreate consumed biomass");
    }

    @Test void infectionReadsOnlyItsExactTargetButTracksPreviouslyAbsentInfection() {
        var state = initial(); var hive = state.bootstrap().hive().id();
        var target = new InfectionCell(0, 0);
        var objective = new StrategicObjective(new SubjectId("objective:owner-infection"), hive,
                StrategicObjectiveKind.HIVE_EXPAND_INFECTION, Optional.of(target), 1, StrategicObjectiveStatus.ACTIVE);
        var task = new StrategicTask(new SubjectId("task:owner-infection"), objective.id(), hive,
                StrategicTaskKind.SPREAD_INFECTION_CELL, Optional.of(target), List.of(StrategicTaskRequirement.OPERATIONAL_GANGLION),
                List.of(), StrategicTaskStatus.PENDING);
        state = state.withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task));
        var action = HiveInfectionProcess.task(task, 1, 100);
        var result = HiveInfectionProcess.planner().advice(state, action, action.dueAt()).orElseThrow().prepare();
        var unrelated = state.withInfection(new InfectionCell(1, 0), new FixedRatio(FixedScalar.ONE));
        assertInstanceOf(ScheduledPreparation.Ready.class, result.revalidate(unrelated, new SimInstant(200)).orElseThrow());
        assertTrue(result.revalidate(unrelated.withInfection(target, new FixedRatio(FixedScalar.ONE)), new SimInstant(200)).isEmpty());
    }

    @Test void fieldPreparationDoesNotDependOnOtherFieldsButRejectsItsOwnAlreadyPreparedEpoch() {
        var state = initial();
        var site = state.resourceSites().siteIdsIn(state.bootstrap().settlements().getFirst().id()).getFirst();
        var other = state.resourceSites().siteIdsIn(state.bootstrap().settlements().get(1).id()).getFirst();
        var action = ResourceSiteProcess.preparation(site, 100);
        var scheduler = FrontierWorldRuntimeDefinition.configuration(state.bootstrap().worldId(), state.bootstrap().seed()).scheduledPlanner();
        assertTrue(scheduler.admissionInPreparation(action));
        var result = scheduler.advice(state, action, action.dueAt()).orElseThrow().prepare();
        var foreign = prepared(state, other);
        assertInstanceOf(ScheduledPreparation.Ready.class, result.revalidate(foreign, new SimInstant(500)).orElseThrow());
        assertTrue(result.revalidate(prepared(foreign, site), new SimInstant(500)).isEmpty());
        var recovery = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(foreign));
        var events = scheduler.advice(recovery, action, new SimInstant(600)).orElseThrow().prepare()
                .revalidate(recovery, new SimInstant(700)).orElseThrow().prepare().get();
        assertEquals(1, events.stream().filter(e -> e.payload() instanceof ResourceSitePrepared).count());
        var growth = events.stream().filter(e -> e.payload() instanceof ScheduleEffect.Created).map(e -> (ScheduleEffect.Created)e.payload()).findFirst().orElseThrow();
        assertEquals(100 + state.bootstrap().ruleset().cadence().resourceGrowthStageInterval(), growth.action().dueAt().ticks());
    }

    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:independent-clock-owners"), 125));
    }
    private static ScheduledAction need(FrontierWorldState state, Resident resident) {
        var rules = state.bootstrap().ruleset().residentLife();
        return ResidentNeedProcess.review(resident.id(), state.humanPopulation().nutrition(resident.id()).nextThresholdTick(
                rules, state.humanPopulation().resident(resident.id()).characteristics().effectiveMetabolismPermille(0)));
    }
    private static FrontierWorldState prepared(FrontierWorldState state, SubjectId site) {
        var events = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(site, 4000));
        state = ResourceSiteProcess.reducePreparationStarted(state, site, (ResourceSitePreparationStarted) events.getFirst().payload());
        return ResourceSiteProcess.reducePrepared(state, site, (ResourceSitePrepared) events.get(1).payload());
    }
    private static FrontierWorldState grow(FrontierWorldState state, ScheduledAction action) {
        for (var event : ResourceFieldGrowthProcess.plan(state, action))
            if (event.payload() instanceof ResourceSiteGrowthAdvanced growth)
                state = ResourceFieldGrowthProcess.reduce(state, action.subject(), growth);
        return state;
    }
    private static FrontierWorldState nutrition(FrontierWorldState state, ScheduledAction action) {
        for (var event : ResidentNeedProcess.plan(state, action)) {
            if (event.payload() instanceof ResidentStarvationIntegrated starvation)
                state = ResidentStarvationProcess.reduce(state, action.subject(), starvation);
            if (event.payload() instanceof ResidentNeedIntegrated nutrition)
                state = ResidentNeedProcess.reduce(state, action.subject(), nutrition);
        }
        return state;
    }
    private static FrontierWorldState growthTask(FrontierWorldState state) {
        var hive = state.bootstrap().hive().id();
        var objective = new StrategicObjective(new SubjectId("objective:owner-growth"), hive,
                StrategicObjectiveKind.HIVE_GROW_ORGANISM, Optional.empty(), 2, StrategicObjectiveStatus.ACTIVE);
        var task = new StrategicTask(new SubjectId("task:owner-growth"), objective.id(), hive, StrategicTaskKind.GROW_HIVE_ORGANISM,
                Optional.empty(), List.of(StrategicTaskRequirement.EXACT_HIVE_BIOMASS), List.of(), StrategicTaskStatus.PENDING);
        return state.withStrategicPlans(StrategicPlanState.empty().addObjective(objective).addTask(task))
                .withInventory(state.inventory().withFungibleResources(FungibleResourceLedger.empty()));
    }
    private static FrontierWorldState biomass(FrontierWorldState state) {
        var lot = new ResourceLot(new SubjectId("lot:owner-biomass"), state.bootstrap().hive().id(), "minecraft:rotten_flesh", 64, "fixture", List.of());
        var account = new CustodyAccount(new SubjectId("custody:owner-biomass"),
                new ResourceCustody.Container(new SubjectId("container:hive-west-store")), Map.of(lot.id(), 64), Map.of());
        return state.withInventory(state.inventory().withFungibleResources(state.inventory().fungibleResources().issue(lot, account)));
    }
}
