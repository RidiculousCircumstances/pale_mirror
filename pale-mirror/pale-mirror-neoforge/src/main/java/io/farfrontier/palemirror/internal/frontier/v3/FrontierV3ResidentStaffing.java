package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementStaffingReview.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;

/** Captures published facts, resumes staffing and publishes the retained decision. */
final class FrontierV3ResidentStaffing {
    private static final class Planning {
        final Preparation preparation;
        final Readiness readiness;
        CompletableFuture<SettlementEconomyEvent.Staffed> future;
        Planning(Input input, Readiness readiness) { preparation = new Preparation(input); this.readiness = readiness; }
    }
    /** Executable work and vacant workers, not every stock/body clock revision. */
    static Set<DeliveryWorkSelection.RequestOrder> uncoveredDeliveries(List<CargoDeliveryNeed> needs,
            Collection<LogisticsJob> jobs, ResourceAllocationState allocations) {
        return needs.stream().filter(need -> need.remainingAfter(jobs, allocations).isPresent())
                .map(DeliveryWorkSelection.RequestOrder::of)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private record Readiness(Set<SubjectId> suppliedStations, Set<SubjectId> vacantResidents, Set<CargoDeliveryNeed> deliveries,
            Set<SubjectId> couriers, Set<GuardStaffingAvailability.Weapon> weapons, Set<String> rawNeeds, long timberSources,
            Set<SubjectId> acceptedTimberTools, boolean tradeOpportunity, int proposedCrew, FieldReadiness fields, long cropGrowthTick) { }
    private record FieldReadiness(Map<SubjectId, Long> allowances, Map<SubjectId, List<Long>> sites,
            Set<SubjectId> active, Set<ResourceFieldWorkTarget> occupied) { }
    private static FieldReadiness fieldReadiness(CultivationOwnerState cultivation, ResourceStockState readinessStock) {
        var cropAllowances = cultivation == null ? Map.<SubjectId, Long>of() : CultivationProductionRequests.read(readinessStock, cultivation).stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(SourceProductionRequest::id,
                        request -> CultivationProductionRequests.allowance(request, cultivation, readinessStock)));
        var fieldWorkScope = cultivation == null ? Map.<SubjectId, List<Long>>of() : cultivation.fields().cycles().entrySet().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,
                        entry -> List.of(entry.getValue().layout().revision(), entry.getValue().sowing().revision(),
                                entry.getValue().epoch(), (long) entry.getValue().accountedCount(),
                                (long) entry.getValue().pendingPlayerBreaks().size(),
                                (long) cultivation.fields().site(entry.getKey()).phase().ordinal())));
        return new FieldReadiness(cropAllowances, fieldWorkScope,
                cultivation == null ? Set.of() : CultivationProductionRequests.activeWorkers(cultivation, readinessStock),
                cultivation == null ? Set.of() : cultivation.jobs().values().stream().flatMap(job -> job.work().stream())
                        .map(CultivationJob.CellWork::target).collect(java.util.stream.Collectors.toUnmodifiableSet()));
    }
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final Map<SubjectId, Planning> plans = new HashMap<>();
    private record Delivery(SettlementEconomyEvent.Staffed decision, Readiness readiness, CompletableFuture<PersistentSettlementEconomy.Receipt> receipt) { }
    private final Map<SubjectId, Delivery> deliveries = new HashMap<>();
    private final Map<SubjectId, Long> nextReview = new HashMap<>();
    private final Map<SubjectId, Readiness> reviewedReadiness = new HashMap<>();
    FrontierV3ResidentStaffing(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
    }
    int size() { return bootstrap.settlements().size(); }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) {
        var home = bootstrap.settlements().get(index); var economy = bindings.economies().get(home.id()); var security = bindings.homes().get(home.id());
        if (economy == null || security == null) return;
        if (economy.failed() || security.failed()) throw new IllegalStateException("staffing input owner stopped");
        var state = economy.state().orElse(null); var protection = security.view().map(value -> value.state()).orElse(null);
        if (state == null || protection == null) return;
        var delivery = deliveries.get(home.id());
        if (delivery != null) {
            if (!delivery.receipt().isDone()) return;
            deliveries.remove(home.id());
            if (delivery.receipt().isCompletedExceptionally()) {
                // A timeout does not prove refusal: the actor may already have
                // accepted this predecessor. Retry the exact retained decision;
                // a newer published policy instead requires fresh preparation.
                if (delivery.decision().current(state)) send(home.id(), economy, delivery.decision(), delivery.readiness());
                else nextReview.remove(home.id());
                return;
            }
            var receipt = delivery.receipt().join();
            economy.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state()));
            if (receipt.accepted()) reviewedReadiness.put(home.id(), delivery.readiness());
            nextReview.put(home.id(), receipt.accepted() ? level.getGameTime() + bootstrap.ruleset().cadence().strategicReviewInterval() : level.getGameTime());
            return;
        }
        var plan = plans.get(home.id());
        if (plan != null) {
            if (plan.future == null) {
                environment.prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home.id()),
                        ScheduledExecutionUrgency.ORDINARY, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(plan.preparation::advance))).ifPresent(future -> {
                            plan.future = future; future.whenComplete((ignored, failure) -> bindings.signalEconomicReady(economy.owner, ready));
                        });
                return;
            }
            if (!plan.future.isDone()) return;
            var decision = plan.future.join(); plans.remove(home.id());
            // Review only facts affecting changed field permissions. Unrelated
            // ownership publications and growth clock advances may proceed.
            if (!decision.permissions().workers(ResidentWorkKind.AGRICULTURE)
                    .equals(state.permissions().workers(ResidentWorkKind.AGRICULTURE))) {
                var field = cultivationState(home.id()).orElse(null);
                var stock = bindings.resources().get(home.id()).state().orElse(null);
                if (stock == null || !plan.readiness.fields().equals(fieldReadiness(field, stock))) {
                    nextReview.remove(home.id());
                    ready.run();
                    return;
                }
            }
            var household = bindings.activities().get(home.id()).state().orElse(null);
            var logistics = bindings.logistics().get(home.id()).state().orElse(null);
            if (household == null || logistics == null || plan.preparation.overtaken(decision, new Working(household, cultivationState(home.id()),
                    forestryState(home.id()), extractionState(home.id()), logistics))) {
                nextReview.remove(home.id());
                ready.run();
                return;
            }
            var scope = FrontierV3ActivityTrace.scope(level, home.id());
            if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope)) {
                var preparation = plan.preparation; var field = preparation.agriculturalWork().orElse(null);
                var scopeOfWork = preparation.agriculturalScope().orElse(null);
                var demands = preparation.demands().stream().map(demand -> Map.of(
                        "kind", demand.kind().name(), "target", demand.targetWorkers(), "minimum", demand.minimumLocalStaff(),
                        "retained", demand.retainedWorkers().size(), "selected", decision.permissions().workers(demand.kind()).stream()
                                .sorted().map(SubjectId::value).toList())).toList();
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "staffing-allocation",
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "PREPARED",
                        decision.current(state) ? "CURRENT_PREDECESSOR" : "STALE_PREDECESSOR", home.id().value(),
                        level.getGameTime(), state.revision(), "ADVISORY", Map.of("capturedAtTick", preparation.capturedAt(),
                                "demands", demands, "fieldWorkTicks", field == null ? 0 : field.workTicks(),
                                "fieldActionableCells", field == null ? 0 : field.cells(),
                                "fieldOperations", field == null ? Map.of() : field.operations(),
                                "occupiedCells", plan.readiness.fields().occupied().size(),
                                "admittedHarvestCells", scopeOfWork == null ? 0 : scopeOfWork.harvestCells().values().stream().mapToInt(Set::size).sum(),
                                "activeFieldWorkers", scopeOfWork == null ? 0 : scopeOfWork.activeWorkers().size()));
            }
            if (FrontierV3ActivityTrace.openingEnabled("staffing")) {
                var planning = plan.preparation;
                FrontierV3ActivityTrace.opening("staffing", home.id(), level.getGameTime(), Map.of(
                        "capturedAt", planning.capturedAt(), "guardTarget", decision.guardTarget(),
                        "current", decision.current(state), "revision", state.revision(),
                        "demands", planning.demands().stream().map(demand -> Map.of(
                                "kind", demand.kind(), "target", demand.targetWorkers(), "minimum", demand.minimumLocalStaff(),
                                "retained", demand.retainedWorkers().size(),
                                "selected", decision.permissions().workers(demand.kind()).stream().sorted().map(SubjectId::value).toList())).toList()));
            }
            send(home.id(), economy, decision, plan.readiness); return;
        }
        var people = new ArrayList<Person>();
        for (var declaration : home.residents()) {
            var resident = residents.get(declaration.id());
            if (resident == null) return;
            if (resident.failed()) throw new IllegalStateException("staffing resident owner stopped");
            if (resident.authorityView().isEmpty() || resident.bodyView().isEmpty()) return;
            people.add(new Person(resident.authorityView().orElseThrow().state(), resident.bodyView().orElseThrow().state()));
        }
        var resource = bindings.resources().get(home.id()); var household = bindings.activities().get(home.id());
        if (resource == null || household == null || resource.state().isEmpty() || household.state().isEmpty()) return;
        if (resource.failed() || household.failed()) throw new IllegalStateException("staffing production owner stopped");
        var machines = bindings.homeStations(home.id()).stream().flatMap(value -> value.state().stream()).toList();
        var equipment = machines.stream().flatMap(machine -> machine.supply().stream()).flatMap(order -> order.maintenance().stream())
                .map(target -> bindings.equipment().get(target.id())).filter(Objects::nonNull)
                .flatMap(handle -> handle.state().stream()).toList();
        var rules = bootstrap.ruleset();
        var living = people.stream().filter(person -> person.authority().alive()
                    && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE)
                .map(person -> person.authority().profile().orElseThrow()).toList();
        var arrivedSupplies = FrontierV3OwnedProductionStations.arrivedSupplies(level, bindings.logistics().get(home.id()), residents);
        var approaching = FrontierV3OwnedProductionStations.approachingSupplies(level, rules, bindings.logistics().get(home.id()), residents);
        var readinessStock = resource.state().orElseThrow();
        var supplied = machines.stream().filter(machine -> StationSupplyPlanning.readyForStaffing(rules, machine,
                    readinessStock, equipment, living, level.getGameTime(), arrivedSupplies, approaching))
                .map(machine -> machine.station().id()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var vacant = people.stream().filter(person -> person.authority().alive() && person.authority().current().isEmpty()
                && person.authority().pending().isEmpty() && person.authority().continuations().isEmpty())
                .map(person -> person.authority().owner().subject()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        var logistics = bindings.logistics().get(home.id());
        var logisticsState = logistics.state().orElseThrow();
        var remainingNeeds = logistics.demands.stream().flatMap(need -> need.remainingAfter(logisticsState.deliveries(), readinessStock.allocations()).stream()).toList();
        var deliveryNeeds = uncoveredDeliveries(logistics.demands, logisticsState.deliveries(), readinessStock.allocations());
        var weapons = FrontierV3GuardEquipmentAvailability.capture(level, bootstrap.ruleset(), bindings, state, protection);
        if (weapons.isEmpty()) return;
        var armament = weapons.orElseThrow().stream().map(FrontierV3GuardEquipmentAvailability.Stock::weapon).toList();
        var rawNeeds = resource.state().orElseThrow().allocations().rawRequirements().entrySet().stream()
                .filter(entry -> entry.getValue() > 0).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
        var forestry = Optional.ofNullable(bindings.forestries().get(home.id()))
                .flatMap(FrontierV3SecurityOwners.ForestryHandle::state);
        long timberSources = forestry.stream().flatMap(forest -> forest.sources().values().stream())
                .filter(source -> source.tree().remaining() > 0).count();
        var acceptedTimberTools = forestry.map(forest -> TimberProductionRequests.read(readinessStock, forest).stream()
                .map(request -> ((TimberProductionWitness) request.witness()).tool())
                .collect(java.util.stream.Collectors.toUnmodifiableSet())).orElse(Set.of());
        int proposedCrew = bindings.transports().get(home.id()).offers.values().stream().mapToInt(Set::size).max().orElse(0);
        var trade = bindings.trades().get(home.id());
        var cultivation = cultivationState(home.id()).orElse(null);
        var readiness = new Readiness(supplied, vacant, Set.copyOf(remainingNeeds), logisticsState.jobs().keySet(), Set.copyOf(armament), rawNeeds,
                timberSources, acceptedTimberTools, trade.opportunity, proposedCrew, fieldReadiness(cultivation, readinessStock), cultivation == null ? -1 : cultivation.plantTick());
        if (level.getGameTime() < nextReview.getOrDefault(home.id(), 0L) && readiness.equals(reviewedReadiness.get(home.id()))) return;
        var scope = FrontierV3ActivityTrace.scope(level, home.id());
        if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope)) {
            for (var machine : machines) {
                var order = machine.supply().orElse(null);
                var recipe = order == null ? null : rules.production().require(order.recipe());
                int speed = recipe == null ? 0 : StationSupplyPlanning.provisioningSpeed(rules, recipe, living);
                var inputBatch = order == null ? Optional.<StationSupplyOrder.ReadyBatch>empty()
                        : order.readyBatch(recipe, readinessStock, machine.station(), home.id());
                long heat = StationSupplyPlanning.heatAtPort(rules.production(), machine, readinessStock, level.getGameTime());
                var operation = machine.machine().operation();
                var facts = new LinkedHashMap<String, Object>();
                facts.put("stockRevision", readinessStock.revision()); facts.put("stockPlan", readinessStock.allocations().sequence());
                boolean physicallyReady = StationSupplyPlanning.readyForStaffing(rules, machine, readinessStock, equipment, living, level.getGameTime(), arrivedSupplies);
                facts.put("ruleset", rules.id()); facts.put("supplied", physicallyReady);
                facts.put("approachReady", supplied.contains(machine.station().id()));
                facts.put("order", order == null ? "" : order.output().value());
                facts.put("batches", order == null ? 0 : order.batches());
                facts.put("inputBatches", inputBatch.map(StationSupplyOrder.ReadyBatch::batches).orElse(0));
                facts.put("retainedAllocation", order != null && readinessStock.allocations().retains(machine.owner(), order.output()));
                facts.put("ports", portInventory(machine, readinessStock));
                facts.put("burnRemaining", machine.machine().burnRemaining(level.getGameTime()));
                facts.put("arrivedCouriers", arrivedSupplies.stream().filter(job -> job.requester().equals(machine.owner()))
                        .map(job -> job.actor().value()).limit(8).toList());
                facts.put("approaching", approaching.stream().filter(load -> load.job().requester().equals(machine.owner()))
                        .limit(8).map(load -> Map.of("actor", load.job().actor().value(), "arrival", load.arrivalTick())).toList());
                facts.put("heatAtPort", heat); facts.put("provisioningSpeedPermille", speed);
                facts.put("heatPerBatchAtProvisioningSpeed", recipe == null || speed == 0 ? -1L : ProductionFuelPolicy.batchBurnTicks(rules.workCatalog(), recipe, speed));
                facts.put("worker", machine.worker().map(value -> value.execution().toString()).orElse(""));
                facts.put("pendingEffect", machine.pending().isPresent());
                facts.put("operation", operation.map(value -> value.id().value().value()).orElse(""));
                facts.put("transformed", operation.filter(ProductionOperation::transformed).isPresent());
                facts.put("requiredMilliWork", operation.flatMap(ProductionOperation::progress).map(WorkProgress::requiredMilliWork).orElse(-1L));
                facts.put("completedMilliWork", operation.flatMap(ProductionOperation::progress).map(WorkProgress::completedMilliWork).orElse(0L));
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "station-readiness",
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.STATE,
                        physicallyReady ? "READY" : supplied.contains(machine.station().id()) ? "APPROACH_READY" : "NOT_READY", "ACTUAL_STAFFING_INPUT",
                        machine.station().id().value(), level.getGameTime(), machine.revision(), "BOOKKEEPING", facts);
            }
            io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "staffing-review",
                    io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "PREPARING",
                    readiness.equals(reviewedReadiness.get(home.id())) ? "REVIEW_DEADLINE" : "EXECUTABLE_INPUT_CHANGED", home.id().value(),
                    level.getGameTime(), state.revision(), "", Map.of("suppliedStations", supplied.stream().sorted().map(SubjectId::value).toList(),
                            "vacantResidents", vacant.size(), "deliveryNeeds", deliveryNeeds.size(), "previousDeadline", nextReview.getOrDefault(home.id(), 0L),
                            "rawNeeds", new TreeSet<>(rawNeeds), "acceptedTimberTools", acceptedTimberTools.stream().sorted().map(SubjectId::value).toList(),
                            "stockPlan", resource.state().orElseThrow().allocations().sequence(),
                            "economyPlan", state.production().map(SettlementProductionPlan::sequence).orElse(0L),
                            "permitted", state.permissions().workers().entrySet().stream().collect(java.util.stream.Collectors.toMap(
                                    entry -> entry.getKey().name(), entry -> entry.getValue().size())), "foresters", state.permissions().workers().getOrDefault(ResidentWorkKind.FORESTRY, Set.of()).size()));
        }
        var production = Optional.<Production>empty();
        if (bootstrap.ruleset().goodsTrade().supplyPlanning().reserves().isPresent()) {
            var stores = resource.activeContainers;
            production = Optional.of(new Production(household.state().orElseThrow(), resource.state().orElseThrow(), machines, stores,
                    FrontierV3OwnedManufacturing.capture(bootstrap, bindings, home.id(), resource.state().orElseThrow(), stores,
                        household.state().orElseThrow(), machines, living, level.getGameTime(), residents), arrivedSupplies, approaching));
        }
        plans.put(home.id(), new Planning(new Input(environment.geometry(), state, protection, List.copyOf(people), armament, production,
                cultivationState(home.id()),
                forestryState(home.id()),
                extractionState(home.id()),
                logisticsState, remainingNeeds, trade.state().orElseThrow(), trade.opportunity,
                        bindings.transports().get(home.id()).state().orElseThrow(), proposedCrew,
                        level.getGameTime()), readiness));
    }
    private Optional<CultivationOwnerState> cultivationState(SubjectId home) {
        return Optional.ofNullable(bindings.cultivations().get(home)).flatMap(FrontierV3SecurityOwners.CultivationHandle::state);
    }
    private Optional<ForestryOwnerState> forestryState(SubjectId home) {
        return Optional.ofNullable(bindings.forestries().get(home)).flatMap(FrontierV3SecurityOwners.ForestryHandle::state);
    }
    private Optional<ExtractionOwnerState> extractionState(SubjectId home) {
        return Optional.ofNullable(bindings.extractions().get(home)).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state);
    }
    private void send(SubjectId home, FrontierV3SecurityOwners.EconomyHandle economy, SettlementEconomyEvent.Staffed decision, Readiness readiness) {
        var response = FrontierV3RetainedOwnerAsk.<PersistentSettlementEconomy.Command, PersistentSettlementEconomy.Receipt>ask(economy.actor,
                reply -> new PersistentSettlementEconomy.Staff(decision, reply), system, economy::failed,
                timeout -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_STAFF_REPLY_WAIT owner={}", economy.owner), Duration.ofSeconds(3));
        deliveries.put(home, new Delivery(decision, readiness, response)); response.whenComplete((ignored, failure) -> bindings.signalEconomicReady(economy.owner, ready));
    }


    private static Map<String, Integer> portInventory(ProductionStationOwnerState station, ResourceStockState stock) {
        var quantities = new TreeMap<String, Integer>();
        for (var port : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.OUTPUT,
                ActorContainerItemOrder.StationPort.FUEL)) {
            if (port == ActorContainerItemOrder.StationPort.FUEL && station.station().fuelSlot().isEmpty()) continue;
            var id = ContainerResourceAccounts.id(station.station().custody(port));
            var account = stock.resources().accounts().get(id);
            if (account == null) continue;
            for (var lot : account.lotQuantities().entrySet()) {
                String kind = stock.resources().lots().get(lot.getKey()).itemKind();
                quantities.merge(port.name() + "/" + kind, lot.getValue(), Math::addExact);
            }
        }
        return Map.copyOf(quantities);
    }
}
