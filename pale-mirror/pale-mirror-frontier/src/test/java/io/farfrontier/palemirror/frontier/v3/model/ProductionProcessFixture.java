package io.farfrontier.palemirror.frontier.v3.model;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.persistence.RecoveryImage;
import io.farfrontier.palemirror.frontier.v3.persistence.SnapshotRecord;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding;
import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.CauseChain;
import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.FrontierCommand;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines;
import io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngineConfiguration;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;
import io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
/** Shared setup only: no inherited JUnit test declarations. */
final class ProductionProcessFixture {
    private ProductionProcessFixture() { }

    static FrontierWorldState productionTask(FrontierWorldState state, StrategicTaskStatus status) {
        SubjectId settlement = new SubjectId("settlement:1");
        StrategicObjective objective = new StrategicObjective(new SubjectId("objective:test-production"), settlement,
                StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD, Optional.empty(), 1, StrategicObjectiveStatus.ACTIVE);
        StrategicTask task = new StrategicTask(new SubjectId("task:test-production"), objective.id(), settlement, StrategicTaskKind.PRODUCE_AT_STATION,
                Optional.empty(), List.of(StrategicTaskRequirement.ACTIVE_PRODUCTION_FACILITY, StrategicTaskRequirement.AVAILABLE_PRODUCTION_INPUT), List.of(), status);
        return state.withStrategicPlans(StrategicPlanState.initial(state.bootstrap()).addObjective(objective).addTask(task));
    }

    static PreparedProduction activePhysicalProduction() {
        MaterializedProduction materialized = activeMaterializedProduction();
        ProductionJob ready = materialized.job().withWorkProgress(ProductionWorkProgress.outputReady());
        materialized = new MaterializedProduction(materialized.state().withChanges(FrontierWorldStateUpdate.begin()
                .productionJobs(java.util.Map.of(ready.id(), ready))), ready, materialized.order(), materialized.settlementId(), materialized.taskId());
        PhysicalIntent intent = new PhysicalIntent(new PhysicalIntentId("intent:production-transform-1-physical"), PhysicalIntentKind.PRODUCTION_TRANSFORMATION,
                PhysicalIntentStatus.PREPARED, materialized.job().id(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.production(materialized.job().id(), materialized.job().consumedItemId(), materialized.job().outputItemId()),
                new FixedPosition(FixedScalar.ZERO, FixedScalar.ZERO, FixedScalar.ZERO), 0, PhysicalPostcondition.PRODUCTION_TRANSFORMED_OBSERVED,
                io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.PRODUCTION_WORK);
        return new PreparedProduction(PhysicalIntentLifecycleFixture.prepare(materialized.state(), materialized.settlementId(), intent), materialized.job(), intent,
                materialized.order(), materialized.settlementId(), materialized.taskId());
    }

    static MaterializedProduction activeMaterializedProduction() {
        FrontierWorldState initial = withLegacyExactWheat(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:production-physical"), 91L)));
        SubjectId settlement = new SubjectId("settlement:1"), depot = new SubjectId("container:1-depot");
        for (ProposedEvent event : OptionalCompanyEmploymentFixture.foundation(initial, settlement, 4_000L)) {
            if (event.payload() instanceof CompanyRegistered registered) initial = CompanyFoundationProcess.reduce(initial, settlement, registered);
            if (event.payload() instanceof EmploymentContractOpened opened) initial = SettlementEmploymentProcess.reduceEmployment(initial, settlement, opened);
        }
        SubjectId worker = initial.companies().companies().get(CompanyFoundationProcess.companyId(settlement)).founderId();
        FrontierWorldState state = productionTask(initial.withInventory(initial.inventory().withSurfaceStatus(depot, ContainerSurfaceStatus.PREPARED)
                .withSurfaceStatus(depot, ContainerSurfaceStatus.ACTIVE)), StrategicTaskStatus.ACTIVE);
        StrategicTask task = state.strategicPlans().tasks().values().iterator().next();
        ProductionJob job = new ProductionJob(new SubjectId("job:production-1-physical"), task.id(), settlement, new SubjectId("structure:1-workshop"),
                worker, new SubjectId("item:bootstrap-1-wheat"), new SubjectId("item:production-1-physical-bread"), "minecraft:bread", 64)
                .withRights(OptionalCompanyEmploymentFixture.publicCompanyService(state, settlement));
        state = ProductionCommercialProcess.reserve(state.withProductionJob(job), job);
        EmploymentContract contract = ProductionCommercialProcess.contractFor(state, job).orElseThrow();
        FinancialReservation reservation = ProductionCommercialProcess.reservation(job, contract);
        MarketDemand demand = new MarketDemand(new SubjectId("demand:production-1-physical"), settlement, task.id(), "minecraft:bread", 64,
                FixedScalar.whole(2L), 0L, 1_000L, MarketDemandStatus.OPEN);
        CompanyQuote quote = new CompanyQuote(new SubjectId("quote:production-1-physical"), demand.id(), contract.employer().id(), 64, contract.invoicePerCompletedJob(), 0L, 1_000L);
        MarketWorkOrder order = new MarketWorkOrder(new SubjectId("order:production-1-physical"), demand.id(), quote.id(), contract.employer().id(), task.id(), job.id(),
                reservation.id(), quote.totalPrice(), MarketWorkOrderStatus.ACCEPTED);
        state = state.withCompanies(state.companies().withMarket(MarketOrderBook.empty().open(demand).publish(quote, 0L).accept(order, 0L)));
        return new MaterializedProduction(state, job, order, settlement, task.id());
    }

    static ColdMarketJob coldMarketJob() {
        FrontierWorldState state = withLegacyExactWheat(FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:production-cold-cancel"), 91L)));
        SubjectId settlement = new SubjectId("settlement:1");
        for (ProposedEvent event : OptionalCompanyEmploymentFixture.foundation(state, settlement, 4_000L)) {
            if (event.payload() instanceof CompanyRegistered registered) state = CompanyFoundationProcess.reduce(state, settlement, registered);
            if (event.payload() instanceof EmploymentContractOpened opened) state = SettlementEmploymentProcess.reduceEmployment(state, settlement, opened);
        }
        state = productionTask(state, StrategicTaskStatus.ACTIVE);
        StrategicTask task = state.strategicPlans().tasks().values().iterator().next();
        ExactItemStack input = state.inventory().items().get(new SubjectId("item:bootstrap-1-wheat"));
        SubjectId company = CompanyFoundationProcess.companyId(settlement);
        SubjectId worker = state.companies().companies().get(company).founderId();
        ProductionJob job = new ProductionJob(new SubjectId("job:production-1-cold-cancel"), task.id(), settlement, new SubjectId("structure:1-workshop"), worker,
                input.id(), new ProductionInputHold.Cold(input), new SubjectId("item:production-1-cold-cancel-bread"), "minecraft:bread", input.count())
                .withRights(OptionalCompanyEmploymentFixture.publicCompanyService(state, settlement));
        state = ProductionCommercialProcess.reserve(state.startProductionJob(job, input.id()), job);
        EmploymentContract contract = ProductionCommercialProcess.contractFor(state, job).orElseThrow();
        FinancialReservation reservation = ProductionCommercialProcess.reservation(job, contract);
        MarketDemand demand = new MarketDemand(new SubjectId("demand:production-1-cold-cancel"), settlement, task.id(), "minecraft:bread", input.count(),
                FixedScalar.whole(2L), 0L, 1_000L, MarketDemandStatus.OPEN);
        CompanyQuote quote = new CompanyQuote(new SubjectId("quote:production-1-cold-cancel"), demand.id(), company, input.count(), contract.invoicePerCompletedJob(), 0L, 1_000L);
        MarketWorkOrder order = new MarketWorkOrder(new SubjectId("order:production-1-cold-cancel"), demand.id(), quote.id(), company, task.id(), job.id(),
                reservation.id(), quote.totalPrice(), MarketWorkOrderStatus.ACCEPTED);
        MarketOrderBook market = MarketOrderBook.empty().open(demand).publish(quote, 0L).accept(order, 0L);
        return new ColdMarketJob(state.withCompanies(state.companies().withMarket(market)), settlement, job, input, order);
    }

    static CommandResult submitTransition(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine, WorldId world,
                                                  String suffix, PhysicalIntentId intent, PhysicalIntentStatus status, Optional<PhysicalEffectObservation> observation) {
        CommandId command = new CommandId("command:production-" + suffix);
        var checkpoint = engine.checkpoint();
        return engine.submit(new FrontierCommand(1, command, world, checkpoint.revision(), checkpoint.instant(), FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR,
                CauseChain.root(command), new PhysicalIntentTransition(intent, status, observation)));
    }

    /** Isolates retained exact-materialization recovery tests from the fungible production bootstrap. */
    static FrontierWorldState withLegacyExactWheat(FrontierWorldState state) {
        SubjectId settlement = new SubjectId("settlement:1"), depot = FrontierWorldState.depotId(settlement);
        FungibleResourceLedger resources = state.inventory().fungibleResources().destroy(new SubjectId("custody:container-1-depot"),
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 64), Map.of());
        SubjectId item = new SubjectId("item:bootstrap-1-wheat");
        var inventory = state.inventory().withFungibleResources(resources);
        ExactItemStack wheat = new ExactItemStack(item, settlement, "minecraft:wheat", 64,
                new InventoryCustody.ContainerSlot(depot, inventory.availableSlots(depot).getFirst()));
        return state.withInventory(inventory.store(wheat));
    }

    static CommandResult submitSurface(io.farfrontier.palemirror.frontier.v3.api.FrontierEngine<FrontierWorldProjection> engine, WorldId world,
                                               String suffix, SubjectId container, ContainerSurfaceStatus status) {
        var checkpoint = engine.checkpoint(); CommandId id = new CommandId("command:" + suffix);
        return engine.submit(new FrontierCommand(1, id, world, checkpoint.revision(), checkpoint.instant(),
                FrontierWorldRuntimeDefinition.PHYSICAL_EXECUTOR, CauseChain.root(id), new ContainerSurfaceTransition(container, status)));
    }

    static HarvestLineage completedHarvestAndSuccessor(FrontierWorldState state, SubjectId siteId) {
        FrontierWorldState ready = readyHarvestSite(state, siteId);
        FrontierWorldState firstTasked = planHarvestTask(ready, siteId, 5_000L);
        StrategicTask firstTask = harvestTask(firstTasked, siteId);
        List<ProposedEvent> firstPlan = ResourceSiteHarvestProcess.plan(firstTasked, ResourceSiteHarvestProcess.start(firstTask, 5_100L));
        ResourceSiteHarvestStarted firstStarted = firstPlan.stream().map(ProposedEvent::payload).filter(ResourceSiteHarvestStarted.class::isInstance)
                .map(ResourceSiteHarvestStarted.class::cast).findFirst().orElseThrow();
        PhysicalIntentPrepared firstPrepared = firstPlan.stream().map(ProposedEvent::payload).filter(PhysicalIntentPrepared.class::isInstance)
                .map(PhysicalIntentPrepared.class::cast).findFirst().orElseThrow();
        FrontierWorldState harvesting = StrategicObjectiveProcess.reduceTaskTransition(firstTasked, new SubjectId("settlement:1"),
                firstPlan.stream().map(ProposedEvent::payload).filter(StrategicTaskTransition.class::isInstance)
                        .map(StrategicTaskTransition.class::cast).findFirst().orElseThrow());
        harvesting = ResourceSiteHarvestProcess.reduceStarted(harvesting, siteId, firstStarted);
        harvesting = ResourceSiteHarvestProcess.reducePrepared(harvesting, siteId, firstPrepared.intent());
        ScheduledAction progress = firstPlan.stream().map(ProposedEvent::payload)
                .filter(ScheduleEffect.Created.class::isInstance).map(ScheduleEffect.Created.class::cast)
                .map(ScheduleEffect.Created::action).findFirst().orElseThrow();
        for (int turn = 0; harvesting.resourceSites().site(siteId).phase() == ResourceSitePhase.HARVESTING
                && turn < 700; turn++) {
            List<ProposedEvent> events = ResourceSiteHarvestProcess.planColdProgress(harvesting, progress);
            assertFalse(events.isEmpty(), "a COLD farmer must have a bounded next harvest/depot action");
            for (ProposedEvent event : events) {
                if (event.payload() instanceof ResourceSiteHarvestColdGoalAdvanced advanced)
                    harvesting = ResourceSiteHarvestProcess.reduceColdGoalAdvanced(harvesting, siteId, advanced);
                else if (event.payload() instanceof ResourceSiteHarvestColdTraversalAdvanced advanced)
                    harvesting = ResourceSiteHarvestProcess.reduceColdTraversalAdvanced(harvesting, siteId, advanced);
                else if (event.payload() instanceof FieldEquipmentChanged changed)
                    harvesting = io.farfrontier.palemirror.frontier.v3.process.FieldEquipmentProcess.reduce(harvesting, siteId, changed, progress.dueAt().ticks());
                else if (event.payload() instanceof ResourceSiteHarvestLabourChange changed)
                    harvesting = io.farfrontier.palemirror.frontier.v3.process.ResourceSiteHarvestWorkProcess.reduce(harvesting, siteId, changed);
                else if (event.payload() instanceof ResourceSiteHarvestSegmentRenewed renewed)
                    harvesting = ResourceSiteHarvestProcess.reduceSegmentRenewed(harvesting, siteId, renewed);
                else if (event.payload() instanceof ResourceSiteHarvestCropPrepared prepared)
                    harvesting = ResourceSiteHarvestProcess.reduceCropPrepared(harvesting, siteId, prepared);
                else if (event.payload() instanceof ResourceSiteHarvestColdWorkCompleted completed)
                    harvesting = ResourceSiteHarvestProcess.reduceColdWorkCompleted(harvesting, siteId, completed);
                else if (event.payload() instanceof ResourceSiteHarvestProgressed advanced)
                    harvesting = ResourceSiteHarvestProcess.reduceProgressed(harvesting, siteId, advanced);
                else if (event.payload() instanceof ResourceSiteHarvestReturned returned)
                    harvesting = ResourceSiteHarvestProcess.reduceReturned(harvesting, siteId, returned, returned.coldDueAt());
                else if (event.payload() instanceof StrategicTaskTransition transition)
                    harvesting = StrategicObjectiveProcess.reduceTaskTransition(harvesting, new SubjectId("settlement:1"), transition);
                else if (event.payload() instanceof ScheduleEffect.Rescheduled rescheduled)
                    progress = rescheduled.replacement();
                else if (!(event.payload() instanceof ScheduleEffect.Created || event.payload() instanceof ScheduleEffect.Cancelled))
                    throw new AssertionError("unexpected COLD harvest continuation: " + event.payload());
            }
        }
        assertEquals(ResourceSitePhase.GROWING, harvesting.resourceSites().site(siteId).phase(),
                "the farmer must deliver the harvested part before successor lineage exists; due=" + progress.dueAt()
                        + " jobs=" + harvesting.resourceSites().site(siteId).harvestJobs().values().stream()
                            .map(job -> job.id().value() + ":" + job.progress().completedCropSlots() + "/" + job.progress().totalCropSlots()).toList()
                        + " execution=" + harvesting.actorExecutions().actors().get(firstStarted.job().workerId()));
        ResourceSiteHarvestLineage completed = harvesting.resourceSites().site(siteId).harvestLineages().values().stream().reduce(HarvestFixtureOwners::rejectMultiple).orElseThrow();
        assertFalse(harvesting.physicalIntents().containsKey(firstPrepared.intent().id()),
                "terminal COLD composition cannot leave its prior physical subject unowned before the next growth epoch");
        FrontierWorldState grown = harvesting;
        for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) {
            ResourceSiteLifecycle lifecycle = grown.resourceSites().site(siteId);
            grown = ResourceSiteProcess.reduceGrowth(grown, siteId,
                    new ResourceSiteGrowthAdvanced(siteId, lifecycle.growthEpoch(), lifecycle.growthStage()));
        }
        FrontierWorldState successorTasked = planHarvestTask(grown, siteId, 9_000L);
        StrategicTask successorTask = harvestTask(successorTasked, siteId);
        List<ProposedEvent> successorPlan = ResourceSiteHarvestProcess.plan(successorTasked,
                ResourceSiteHarvestProcess.start(successorTask, 9_100L));
        ResourceSiteHarvestStarted successorStarted = successorPlan.stream().map(ProposedEvent::payload)
                .filter(ResourceSiteHarvestStarted.class::isInstance).map(ResourceSiteHarvestStarted.class::cast).findFirst().orElseThrow();
        FrontierWorldState successorState = StrategicObjectiveProcess.reduceTaskTransition(successorTasked, new SubjectId("settlement:1"),
                successorPlan.stream().map(ProposedEvent::payload).filter(StrategicTaskTransition.class::isInstance)
                        .map(StrategicTaskTransition.class::cast).findFirst().orElseThrow());
        successorState = ResourceSiteHarvestProcess.reduceStarted(successorState, siteId, successorStarted);
        return new HarvestLineage(successorState, completed.workerId(), successorStarted.job());
    }

    static FrontierWorldState readyHarvestSite(FrontierWorldState state, SubjectId siteId) {
        FrontierWorldState prepared = state;
        if (prepared.resourceSites().site(siteId).phase() == ResourceSitePhase.UNPREPARED) {
            List<ProposedEvent> preparation = ResourceSiteProcess.planPreparation(prepared, ResourceSiteProcess.preparation(siteId, 4_000L));
            prepared = ResourceSiteProcess.reducePreparationStarted(prepared, siteId,
                    preparation.stream().map(ProposedEvent::payload).filter(ResourceSitePreparationStarted.class::isInstance)
                            .map(ResourceSitePreparationStarted.class::cast).findFirst().orElseThrow());
            prepared = ResourceSiteProcess.reducePrepared(prepared, siteId,
                    preparation.stream().map(ProposedEvent::payload).filter(ResourceSitePrepared.class::isInstance)
                            .map(ResourceSitePrepared.class::cast).findFirst().orElseThrow());
        }
        while (prepared.resourceSites().site(siteId).phase() == ResourceSitePhase.GROWING) {
            ResourceSiteLifecycle lifecycle = prepared.resourceSites().site(siteId);
            prepared = ResourceSiteProcess.reduceGrowth(prepared, siteId,
                    new ResourceSiteGrowthAdvanced(siteId, lifecycle.growthEpoch(), lifecycle.growthStage()));
        }
        assertEquals(ResourceSitePhase.READY, prepared.resourceSites().site(siteId).phase());
        return prepared;
    }

    static FrontierWorldState planHarvestTask(FrontierWorldState state, SubjectId siteId, long dueAt) {
        List<ProposedEvent> planned = StrategicObjectiveProcess.planResourceHarvestOpportunity(state,
                StrategicObjectiveProcess.resourceHarvestOpportunity(state, state.resourceSites().site(siteId), dueAt));
        StrategicObjectiveSelected objective = planned.stream().map(ProposedEvent::payload).filter(StrategicObjectiveSelected.class::isInstance)
                .map(StrategicObjectiveSelected.class::cast).findFirst().orElseThrow();
        StrategicTaskPlanned task = planned.stream().map(ProposedEvent::payload).filter(StrategicTaskPlanned.class::isInstance)
                .map(StrategicTaskPlanned.class::cast).findFirst().orElseThrow();
        return StrategicObjectiveProcess.reduceTask(StrategicObjectiveProcess.reduceObjective(state, new SubjectId("settlement:1"), objective),
                new SubjectId("settlement:1"), task);
    }

    static StrategicTask harvestTask(FrontierWorldState state, SubjectId siteId) {
        return state.strategicPlans().tasks().values().stream().filter(task -> task.kind() == StrategicTaskKind.HARVEST_RESOURCE_SITE)
                .filter(task -> task.resourceSiteTarget().equals(Optional.of(siteId))).filter(task -> task.status() == StrategicTaskStatus.PENDING)
                .findFirst().orElseThrow();
    }


    static FrontierWorldState transition(FrontierWorldState state, SubjectId settlement, PhysicalIntent intent,
                                                 PhysicalIntentStatus status, Optional<PhysicalEffectObservation> observation) {
        return PhysicalIntentLifecycleFixture.transition(state, settlement, intent, status, observation);
    }

    record PreparedProduction(FrontierWorldState state, ProductionJob job, PhysicalIntent intent, MarketWorkOrder order, SubjectId settlementId, SubjectId taskId) { }
    record MaterializedProduction(FrontierWorldState state, ProductionJob job, MarketWorkOrder order, SubjectId settlementId, SubjectId taskId) { }
    record ColdMarketJob(FrontierWorldState state, SubjectId settlementId, ProductionJob job, ExactItemStack input, MarketWorkOrder order) { }
    record HarvestLineage(FrontierWorldState state, SubjectId farmerId, ResourceSiteHarvestJob successor) { }
    static FrontierWorldState withoutWorkContact(FrontierWorldState state, ProductionJob job) {
        var building = FrontierWorldStateSupport.structureById(state.bootstrap(), job.facilityId());
        var station = SettlementWorkshopServicePort.forWorkshop(building).workStation().support();
        return StructureIntegrity.observe(state, StructureObservationFixtures.missingCell(state, building, station, "player:test-work-contact-loss"));
    }
}
