package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Fresh-world bread admission: one baker, one declared facility and one station identity. */
final class BakeryJobAdmission {
    private BakeryJobAdmission() { }

    /** Family-owned probe for executable public or own-account production; no speculative job is retained. */
    static boolean availableWork(FrontierWorldState state, ResidentProfile resident, long atTick) {
        try { return availableOpportunity(state, resident, atTick).isPresent(); }
        catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) { return false; }
    }
    private record Opportunity(StrategicTask task, StrategicObjective objective, BakeryBatchSelection batch, ProductionJob job) { }
    private record Machine(ContainerRecord record, boolean usable) { }
    private static java.util.Map<SubjectId, Machine> machines(FrontierWorldState state, SubjectId facility) {
        var result = new java.util.HashMap<SubjectId, Machine>();
        for (var record : ProductionStationDirectory.inFacility(state.inventory(), facility)) {
            var spec = record.productionStation().orElseThrow();
            result.put(spec.id(), new Machine(record, state.productionStations().machines().containsKey(spec.id())
                    && !ReferenceContainerCustody.blocksCanonicalUse(state, record.id())));
        }
        return java.util.Map.copyOf(result);
    }
    private static boolean unavailableWithoutDiscovery(FrontierWorldState state, SubjectId home, long now) {
        var tasks = state.strategicPlans().tasksOwnedBy(home).stream().filter(task -> task.kind() == StrategicTaskKind.PRODUCE_AT_STATION
                && task.status() == StrategicTaskStatus.PENDING).filter(task -> {
                    var kind = state.strategicPlans().objectives().get(task.objectiveId()).kind();
                    return kind == StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD || kind == StrategicObjectiveKind.SETTLEMENT_COMPANY_PRODUCTION;
                }).toList();
        if (tasks.isEmpty()) return true;
        var workshop = ProductionProcess.workshop(FrontierWorldStateSupport.settlement(state.bootstrap(), home));
        if (!FacilityFunctionAvailability.mayUse(state, workshop.id())
                || !SettlementCommitmentComposition.ADMISSION.facilityAvailable(state, workshop.id())
                || ProductionStationSelection.usable(state, workshop.id(), BakeryRecipes.BREAD).isEmpty()) return true;
        return state.bootstrap().ruleset().goodsTrade().supplyPlanning().economics().isPresent()
                && tasks.stream().noneMatch(task -> state.strategicPlans().objectives().get(task.objectiveId()).kind()
                    == StrategicObjectiveKind.SETTLEMENT_COMPANY_PRODUCTION)
                && !ProductionStockDemand.read(state, home, SettlementFoodPolicy.BREAD, now).requested();
    }
    private static Optional<Opportunity> availableOpportunity(FrontierWorldState state, ResidentProfile resident, long atTick) {
        var settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), resident.settlementId());
        var workshop = ProductionProcess.workshop(settlement);
        if (!FacilityFunctionAvailability.mayUse(state, workshop.id())
                || !SettlementCommitmentComposition.ADMISSION.facilityAvailable(state, workshop.id())) return Optional.empty();
        for (var task : tasks(state, settlement.id())) {
            var selected = opportunityForTask(state, resident, atTick, settlement, workshop, task);
            if (selected.isPresent()) return selected;
        }
        return Optional.empty();
    }
    private static List<StrategicTask> tasks(FrontierWorldState state, SubjectId home) {
        return state.strategicPlans().tasksOwnedBy(home).stream()
                .filter(task -> task.ownerId().equals(home) && task.kind() == StrategicTaskKind.PRODUCE_AT_STATION
                        && task.status() == StrategicTaskStatus.PENDING)
                .sorted(java.util.Comparator.comparing(StrategicTask::id)).toList();
    }
    private static Optional<Opportunity> opportunityForTask(FrontierWorldState state, ResidentProfile resident, long atTick,
            Settlement settlement, SettlementStructure workshop, StrategicTask task) {
            var objective = state.strategicPlans().objectives().get(task.objectiveId());
            if (objective == null) throw new IllegalArgumentException("bakery opportunity lost its exact strategic objective");
            if (objective.kind() != StrategicObjectiveKind.SETTLEMENT_PRODUCE_BREAD
                    && objective.kind() != StrategicObjectiveKind.SETTLEMENT_COMPANY_PRODUCTION) return Optional.empty();
            var rights = objective.kind() == StrategicObjectiveKind.SETTLEMENT_COMPANY_PRODUCTION
                    ? CompanyBakeryPlanning.requestingCompany(state, settlement.id(), atTick).map(CompanyBakeryPlanning::rights)
                    : Optional.of(ProductionRights.publicService(settlement.id()));
            if (rights.isEmpty()) return Optional.empty();
            var batch = BakeryBatchSelection.admissible(state, rights.orElseThrow(), atTick);
            if (batch.isEmpty() || batch.orElseThrow().fungibleInput().filter(input ->
                    !ProductionResourceCustody.canStart(state, input, batch.orElseThrow().quantity())).isPresent()) return Optional.empty();
            var job = batch.orElseThrow().exactInput().isPresent()
                    ? exact(state, task, settlement, workshop, batch.orElseThrow().exactInput().orElseThrow(), resident, rights.orElseThrow())
                    : fungible(state, task, settlement, workshop, batch.orElseThrow().fungibleInput().orElseThrow(), resident, rights.orElseThrow());
            if (ProductionCommercialProcess.canReserve(state, job)) return Optional.of(new Opportunity(task, objective, batch.orElseThrow(), job));
        return Optional.empty();
    }

    /** A positive witness is enough for this family's preference. Keep the actual
     * proposed order and its access receipt; publication never chooses another
     * batch, destination, employee or route. This is availability evidence only:
     * actual production start keeps its own custody/authority admission. */
    static ResidentWorkAvailabilityPort.ReadCalculation prepareAvailability(FrontierWorldState state, ResidentProfile resident, long atTick) {
        return new ResidentWorkAvailabilityPort.ReadCalculation() {
            private boolean initialized, done;
            private List<StrategicTask> candidates;
            private int cursor;
            private Opportunity chosen;
            private Optional<ResidentWorkAvailabilityPort.Read> result = Optional.empty();
            public boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
                if (done) return true;
                if (!budget.tryAcquire()) return false;
                try {
                    if (!initialized) {
                        initialized = true;
                        if (unavailableWithoutDiscovery(state, resident.settlementId(), atTick)) {
                            result = Optional.of(new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.PRODUCTION, atTick, false,
                                    Optional.empty(), (current, now) -> unavailableWithoutDiscovery(current, resident.settlementId(), now)));
                            done = true; return true;
                        }
                        candidates = tasks(state, resident.settlementId()); return false;
                    }
                    if (chosen == null) {
                        var home = FrontierWorldStateSupport.settlement(state.bootstrap(), resident.settlementId());
                        var workshop = ProductionProcess.workshop(home);
                        chosen = opportunityForTask(state, resident, atTick, home, workshop, candidates.get(cursor++)).orElse(null);
                        if (chosen == null && cursor >= candidates.size()) { done = true; return true; }
                        return false;
                    }
                    result = positiveRead(state, resident, atTick, chosen); done = true; return true;
                } catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) {
                    done = true; return true;
                }
            }
            public Optional<ResidentWorkAvailabilityPort.Read> result() {
                if (!done) throw new IllegalStateException("bakery opportunity calculation is not complete");
                return result;
            }
        };
    }
    private static Optional<ResidentWorkAvailabilityPort.Read> positiveRead(FrontierWorldState state, ResidentProfile resident, long atTick, Opportunity chosen) {
            var job = chosen.job();
            boolean publicWork = job.rights().mode() == ProductionRights.Mode.PUBLIC_PRODUCTION;
            if (publicWork && state.bootstrap().ruleset().goodsTrade().supplyPlanning().economics().isEmpty()) return Optional.empty();
            var access = StationWorkAdmissionNavigation.propose(state, job);
            var actor = io.farfrontier.palemirror.frontier.v3.model.execution.ActorPreparationInputs.capture(state, resident.id());
            var station = ProductionStationDirectory.require(state.inventory(), job.stationWork().orElseThrow().stationId());
            var declarations = machines(state, job.facilityId());
            var expiry = publicWork ? state.companies().goodsTrade().participants().economicState(resident.settlementId()).accepted()
                    .map(SettlementEconomicPlan::reviewAtTick) : Optional.<Long>empty();
            return Optional.of(new ResidentWorkAvailabilityPort.Read(state.bootstrap(), resident, ResidentWorkKind.PRODUCTION, atTick, true, expiry,
                    (current, now) -> positiveCurrent(current, chosen, access, actor, station, declarations, now)));
    }
    private static boolean positiveCurrent(FrontierWorldState state, Opportunity chosen,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianAccessReceipt access,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorPreparationInputs actor,
            ContainerRecord station, java.util.Map<SubjectId, Machine> declarations, long now) {
        var job = chosen.job(); var work = job.stationWork().orElseThrow();
        if (!chosen.task().equals(state.strategicPlans().tasks().get(chosen.task().id()))
                || !chosen.objective().equals(state.strategicPlans().objectives().get(chosen.objective().id()))
                || !state.actorLocations().containsKey(actor.actorId())
                || !actor.equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorPreparationInputs.capture(state, actor.actorId()))
                || !declarations.equals(machines(state, job.facilityId()))
                || !state.productionStations().machines().containsKey(work.stationId())
                || !station.equals(state.inventory().containers().get(station.id()))
                || ReferenceContainerCustody.blocksCanonicalUse(state, station.id())
                || !FacilityFunctionAvailability.mayUse(state, job.facilityId())
                || !SettlementCommitmentComposition.ADMISSION.facilityAvailable(state, job.facilityId())) return false;
        if (job.rights().mode() == ProductionRights.Mode.PUBLIC_PRODUCTION
                && !ProductionStockDemand.read(state, job.settlementId(), SettlementFoodPolicy.BREAD, now).requested()) return false;
        if (job.rights().mode() == ProductionRights.Mode.COMPANY_OWN_ACCOUNT
                && !state.companies().goodsTrade().participants().participants().containsKey(job.rights().resourceOwner().id())) return false;
        if (chosen.batch().exactInput().isPresent()) {
            var item = chosen.batch().exactInput().orElseThrow();
            if (!item.equals(state.inventory().items().get(item.id()))
                    || ResourceSiteHarvestLineage.hasPendingOutputReceipt(state.resourceSites().sites().values(), item.id())) return false;
        } else {
            var input = chosen.batch().fungibleInput().orElseThrow();
            if (!ProductionResourceCustody.canStart(state, input, input.quantity())) return false;
            for (var id : input.lotQuantities().keySet()) {
                var lot = state.inventory().fungibleResources().lots().get(id);
                if (lot == null || !lot.economicOwnerId().equals(job.rights().resourceOwner().id()) || !lot.itemKind().equals("minecraft:wheat")) return false;
            }
        }
        try {
            if (!ProductionOutputCapacity.canAdmitBatch(state, job.rights(), chosen.batch().quantity(), chosen.batch().sourceContainer(state))
                    || !ProductionCommercialProcess.canReserve(state, job)) return false;
            StationWorkAdmissionNavigation.require(state, job, access); return true;
        } catch (IllegalArgumentException stale) { return false; }
    }

    static ResidentWorkProvider<ProductionJob> provider(StrategicTask task, Settlement settlement,
            SettlementStructure workshop, Optional<ExactItemStack> exactInput,
            Optional<FungibleResourceCustodySupport.LotSelection> fungibleInput) {
        return new ResidentWorkProvider<>() {
            @Override public ResidentWorkKind kind() { return ResidentWorkKind.PRODUCTION; }
            @Override public HumanCapability capability() { return HumanCapability.INDUSTRY; }
            @Override public Optional<ResidentWorkOffer<ProductionJob>> discover(
                    FrontierWorldState state, ResidentProfile resident, long atTick) {
                if (!ProductionFacilityReservations.available(state.productionJobs(), workshop.id())) return Optional.empty();
                ProductionJob job = propose(state, task, settlement, workshop, exactInput, fungibleInput, resident);
                var claims = StationWorkOrders.claims(job);
                return Optional.of(new ResidentWorkOffer<>(kind(), resident.id(), job, claims));
            }
        };
    }

    /** Read-only family proposal; the selected worker is never rediscovered by a constructor. */
    static ProductionJob propose(FrontierWorldState state, StrategicTask task, Settlement settlement,
                                  SettlementStructure workshop, Optional<ExactItemStack> exactInput,
                                  Optional<FungibleResourceCustodySupport.LotSelection> fungibleInput,
                                  ResidentProfile worker) {
        if (ReferenceContainerCustody.hasLiveCustody(state, exactInput.map(input -> ((InventoryCustody.ContainerSlot) input.custody()).containerId())
                    .orElseGet(() -> ((ResourceCustody.Container) state.inventory().fungibleResources().accounts().get(fungibleInput.orElseThrow().accountId()).custody()).containerId()))
                && exactInput.isPresent())
            return exact(state, task, settlement, workshop, exactInput.orElseThrow(), worker);
        return fungibleInput.map(input -> fungible(state, task, settlement, workshop, input, worker))
                .orElseGet(() -> exact(state, task, settlement, workshop, exactInput.orElseThrow(), worker));
    }

    static ProductionJob exact(FrontierWorldState state, StrategicTask task, Settlement settlement,
                               SettlementStructure workshop, ExactItemStack input, ResidentProfile worker) {
        return exact(state, task, settlement, workshop, input, worker, ProductionRights.publicService(settlement.id()));
    }
    static ProductionJob exact(FrontierWorldState state, StrategicTask task, Settlement settlement,
                               SettlementStructure workshop, ExactItemStack input, ResidentProfile worker, ProductionRights rights) {
        if (!input.economicOwnerId().equals(rights.resourceOwner().id())
                || !BakeryRecipes.bread(state).singleIngredient().accepts(input.itemKind()))
            throw new IllegalArgumentException("bakery exact input must belong to its declared production owner");
        SubjectId jobId = ProductionProcess.jobId(task);
        String stem = jobId.value().substring("job:".length());
        var selectedRights = ProductionOutputCapacity.selectDestination(state, rights, input.count(),
                ((InventoryCustody.ContainerSlot) input.custody()).containerId()).orElseThrow(
                () -> new IllegalArgumentException("bakery has no eligible output warehouse"));
        return new ProductionJob(jobId, task.id(), settlement.id(), workshop.id(), worker.id(), input.id(),
                new ProductionInputHold.Materialized(input.id()),
                new SubjectId("item:" + stem + "-bread"), BakeryRecipes.bread(state).product().itemKind(), BakeryRecipes.bread(state).outputForInput(input.count()),
                ProductionWorkProgress.notStarted(), anchor(jobId, workshop, state.actorLocations().get(worker.id())), 0,
                Optional.of(work(state, workshop, jobId, StationWorkProduct.Representation.EXACT_ITEM,
                        new SubjectId("custody:bakery-source-" + task.id().value().substring("task:".length())),
                        ((InventoryCustody.ContainerSlot) input.custody()).containerId(), selectedRights.destinationContainerId(), input.itemKind(), input.count()))).withRights(selectedRights);
    }

    static ProductionJob fungible(FrontierWorldState state, StrategicTask task, Settlement settlement,
                                  SettlementStructure workshop, FungibleResourceCustodySupport.LotSelection input,
                                  ResidentProfile worker) {
        return fungible(state, task, settlement, workshop, input, worker, ProductionRights.publicService(settlement.id()));
    }
    static ProductionJob fungible(FrontierWorldState state, StrategicTask task, Settlement settlement,
                                  SettlementStructure workshop, FungibleResourceCustodySupport.LotSelection input,
                                  ResidentProfile worker, ProductionRights rights) {
        return StationWorkOrders.propose(state, task, workshop, worker, ResidentWorkKind.PRODUCTION,
                BakeryRecipes.bread(state), input, Optional.empty(), rights);
    }

    private static TraversalTopology anchor(SubjectId jobId, SettlementStructure workshop, ActorLocation actor) {
        return TraversalTopology.corridor(new TraversalTopologyId("topology:bakery-anchor-" + jobId.value().replace(':', '-')),
                0L, workshop.id(), TraversalKind.PEDESTRIAN, Set.of(TraversalCapability.PEDESTRIAN),
                List.of(actor.supportingSurface()));
    }

    private static StationWorkState work(FrontierWorldState state, SettlementStructure workshop, SubjectId jobId,
                                        StationWorkProduct.Representation outputRepresentation, SubjectId sourceAccount, SubjectId sourceContainer, SubjectId destinationContainer,
                                        String inputKind, int inputQuantity) {
        ProductionStationSpec station = ProductionStationSelection.usable(state, workshop.id(), BakeryRecipes.BREAD)
                .orElseThrow(() -> new IllegalArgumentException("bakery facility has no usable declared machine"));
        String suffix = jobId.value().replace(':', '-');
        return new StationWorkState(StationWorkState.Phase.DEPOT_PICKUP, ResidentWorkKind.PRODUCTION, outputRepresentation, Optional.empty(), station.id(), BakeryRecipes.BREAD,
                inputKind, inputQuantity,
                sourceAccount, sourceContainer,
                new SubjectId("custody:" + suffix + "-baker-hand"), ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.INPUT)),
                FungibleResourceCustodySupport.accountAtContainer(state, destinationContainer).map(CustodyAccount::id)
                        .orElseGet(() -> ReferenceContainerCustody.scopeId(destinationContainer)));
    }

}
