package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;

/** Composition of domain demand adapters into the shared staffing allocator.
 * Recruitment, tool/route searches and their delivery waits never own this lane. */
final class FrontierV3ResidentStaffing {
    private record Person(ResidentAuthorityState authority, ActorBodyOwnerState body) { }
    private record Production(SettlementActivityState household, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, List<ContainerRecord> containers,
            FrontierV3OwnedManufacturing.Input manufacturing, List<LogisticsJob> arrivedSupplies, List<StationSupplyPlanning.Delivery> approaching) { }
    private record Input(FrontierWorldState geometry, SettlementEconomyState economy, GuardRecruitmentState security,
            List<Person> people, List<GuardStaffingAvailability.Weapon> weapons, Optional<Production> production, Optional<CultivationOwnerState> cultivation, Optional<ForestryOwnerState> forestry, Optional<ExtractionOwnerState>
                extraction, LogisticsOwnerState logistics, List<CargoDeliveryNeed> deliveries, TradeOwnerState trade, boolean tradeOpportunity, TransportOwnerState transport, int proposedCrew, long tick) { }
    private static final class Preparation {
        private final Input input;
        private ProtectionObligations.Calculation coverage;
        private final List<SettlementStaffingPort.Demand> demands = new ArrayList<>();
        private int phase, guardTarget;
        private CultivationWorkload.Staffing agriculturalWork;
        private CultivationWorkload.ExecutionScope agriculturalScope;
        Preparation(Input input) { this.input = input; }
        Optional<SettlementEconomyEvent.Staffed> advance() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.economy().owner().subject();
            var pending = input.economy().pending().map(offer -> offer.residentAuthority().subject());
            var guards = new HashSet<SubjectId>();
            input.security().appointments().values().forEach(value -> guards.add(value.duty().execution().actorId()));
            input.security().pending().ifPresent(value -> guards.add(value.offer().residentAuthority().subject()));
            pending.ifPresent(guards::add);
            if (phase == 0) {
                if (rules.labour().entries().containsKey(ResidentWorkKind.GUARD)) {
                    if (coverage == null) coverage = ProtectionObligations.prepare(input.geometry(), home);
                    if (!coverage.advance(PreparationSliceBudget.bounded(256))) return Optional.empty();
                    var town = FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), home);
                    guardTarget = GuardEquipment.target(rules, SecurityCoverage.required(rules.security(), rules.resourceHarvestColdTravelTicksPerEdge(), true,
                            new SurfaceAnchor(town.anchor()), coverage.result().targets().stream().map(ProtectedTarget::observationAnchor).toList()));
                    int staffable = GuardStaffingAvailability.staffable(guardTarget, input.security(), input.economy().pending(), input.weapons());
                    demands.add(new SettlementStaffingPort.Demand(ResidentWorkKind.GUARD, HumanCapability.SECURITY, staffable, staffable,
                            rules.labour().entries().get(ResidentWorkKind.GUARD).priority(), Set.copyOf(guards)));
                }
                phase++; return Optional.empty();
            }
            if (phase == 1) {
                if (input.production().isPresent() && rules.labour().entries().containsKey(ResidentWorkKind.PRODUCTION)) {
                    var production = input.production().orElseThrow();
                    var retained = production.household().people().entrySet().stream().filter(entry -> entry.getValue().production().isPresent()).map(Map.Entry::getKey)
                            .collect(java.util.stream.Collectors.toSet());
                    var candidates = input.people().stream().filter(person -> person.authority().alive()
                                    && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE)
                            .map(person -> person.authority().profile().orElseThrow()).filter(person -> !retained.contains(person.id())).toList();
                    var positions = new HashMap<SubjectId, SurfaceAnchor>();
                    var availableAfter = new HashMap<SubjectId, Long>();
                    input.people().forEach(person -> {
                        var release = release(input, person);
                        positions.put(person.authority().owner().subject(), release.position());
                        availableAfter.put(person.authority().owner().subject(), release.afterTicks());
                    });
                    var staffing = StationSupplyPlanning.staffing(rules, production.stations(), production.stock(),
                            production.manufacturing().equipment(), candidates, positions, production.household().people().values().stream()
                                    .flatMap(person -> person.production().stream()).filter(HouseholdProductionJob::occupiesStation).map(job -> job.station().id())
                                    .collect(java.util.stream.Collectors.toSet()), retained.size(), input.tick(), production.arrivedSupplies(), production.approaching(), availableAfter);
                    demands.add(new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, staffing.target(), staffing.target(),
                            rules.labour().entries().get(ResidentWorkKind.PRODUCTION).priority(), retained, Set.of(), Optional.of(staffing.timeToOutput())));
                }
                phase++; return Optional.empty();
            }
            if (phase == 2) {
                if (input.production().isPresent() && input.cultivation().isPresent() && rules.labour().entries().containsKey(ResidentWorkKind.AGRICULTURE)) {
                    var production = input.production().orElseThrow(); var field = input.cultivation().orElseThrow();
                    var living = input.people().stream().filter(person -> person.authority().alive() && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE)
                            .map(person -> person.authority().profile().orElseThrow()).toList();
                    var food = HouseholdFoodDemand.calculate(rules, living, production.household(), production.stock(), input.tick());
                    var accepted = production.manufacturing().economy().production().orElse(null);
                    var crops = accepted == null ? Map.<ResourceSiteKind,Long>of()
                            : OwnedCropDemand.read(rules, food, accepted.shortfalls(), accepted.supply());
                    var scope = CultivationProductionRequests.staffingScope(input.geometry().bootstrap(), field, production.stock(), production.manufacturing().surveys());
                    var workload = CultivationWorkload.admitted(input.geometry().bootstrap(), SettlementDailySchedule.from(rules.residentLife()),
                            field.fields(), home, living, crops, input.economy().permissions(),
                            CultivationWorkload.receivingStores(rules, home, production.containers()), production.manufacturing().surveys(), scope).staffing();
                    int staffable = CultivationStart.staffable(field, production.stock(), rules, production.manufacturing().equipment(),
                            scope.activeWorkers(), workload.targetWorkers(), tool -> {
                                var source = (InventoryCustody.ContainerSlot) tool.item().custody();
                                return Optional.ofNullable(production.stock().sources().containers().get(source.containerId()))
                                        .filter(ResourceStockSource::available).isPresent()
                                        && EquipmentSourceAccess.workPortAvailable(tool.item(), production.stations());
                            });
                    agriculturalWork = workload; agriculturalScope = scope;
                    var yieldable = new HashSet<>(field.jobs().keySet()); yieldable.removeAll(scope.activeWorkers());
                    var policy = rules.labour().entries().get(ResidentWorkKind.AGRICULTURE);
                    demands.add(new SettlementStaffingPort.Demand(ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE,
                            staffable, Math.min(staffable, policy.minimumLocalStaff()), policy.priority(), field.jobs().keySet(), Set.copyOf(yieldable)));
                }
                phase++; return Optional.empty();
            }
            if (phase == 3) {
                if (input.production().isPresent() && input.forestry().isPresent() && rules.labour().entries().containsKey(ResidentWorkKind.FORESTRY)) {
                    var production = input.production().orElseThrow(); var forest = input.forestry().orElseThrow();
                    var selectedWorkers = TimberProductionRequests.staffing(production.stock(), forest, rules, production.manufacturing().living(), production.manufacturing().equipment(), input.tick());
                    int target = Math.min(selectedWorkers.positions(), Math.min(rules.forestry().workersPerSettlement(), rules.labour().entries().get(ResidentWorkKind.FORESTRY).targetWorkers()));
                    target = Math.max(target, forest.jobs().size());
                    demands.add(new SettlementStaffingPort.Demand(ResidentWorkKind.FORESTRY, HumanCapability.EXTRACTION, target, target,
                            rules.labour().entries().get(ResidentWorkKind.FORESTRY).priority(), forest.jobs().keySet(), Set.of(), Optional.of(selectedWorkers.timeToOutput())));
                }
                phase++; return Optional.empty();
            }
            if (phase == 4) {
                if (input.production().isPresent() && input.extraction().isPresent() && rules.labour().entries().containsKey(ResidentWorkKind.EXTRACTION)) {
                    var mines = input.extraction().orElseThrow();
                    var stock = input.production().orElseThrow().stock();
                    long available = MiningProductionRequests.read(stock, mines).stream()
                            .filter(request -> MiningProductionRequests.progress(request, stock, mines).availableBatches() > 0)
                            .flatMap(request -> ((MiningProductionWitness) request.witness()).prefix(request.quantity()).stream())
                            .map(target -> target.key().site()).filter(mines.sources()::containsKey).distinct().count();
                    int target = Math.max(mines.jobs().size(), Math.toIntExact(Math.min(available, rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers())));
                    demands.add(new SettlementStaffingPort.Demand(ResidentWorkKind.EXTRACTION, HumanCapability.EXTRACTION, target, target,
                            rules.labour().entries().get(ResidentWorkKind.EXTRACTION).priority(), mines.jobs().keySet()));
                }
                phase++; return Optional.empty();
            }
            var clinical = input.production().map(value -> value.manufacturing().clinical());
            if (phase == 5) {
                if (clinical.isPresent() && rules.labour().entries().containsKey(ResidentWorkKind.MEDICAL)) {
                    var value = clinical.orElseThrow();
                    var retained = value.session().map(session -> Set.of(session.carer())).orElse(Set.of());
                    int target = value.wounds().values().stream().anyMatch(wound -> wound.untreated() > 0) || !retained.isEmpty() ? 1 : 0;
                    demands.add(new SettlementStaffingPort.Demand(ResidentWorkKind.MEDICAL, HumanCapability.MEDICINE, target, target,
                            rules.labour().entries().get(ResidentWorkKind.MEDICAL).priority(), retained));
                }
                phase++; return Optional.empty();
            }
            if (phase == 6) {
                var policy = rules.labour().entries().get(ResidentWorkKind.LOGISTICS);
                var retained = new HashSet<>(input.logistics().jobs().keySet()); input.trade().job().ifPresent(job -> retained.add(job.actor()));
                input.transport().job().ifPresent(job -> retained.addAll(job.provisions().members().keySet()));
                demands.add(logisticsDemand(input, policy, retained));
                phase++; return Optional.empty();
            }
            var patients = clinical.map(OwnedClinicalDemand::patients).orElse(Set.of());
            var workers = input.people().stream().map(person -> new SettlementStaffingPolicy.Worker(person.authority().profile().orElseThrow(),
                    person.authority().alive() && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE, !patients.contains(person.authority().owner().subject()),
                    !guards.contains(person.authority().owner().subject()) && person.authority().current()
                        .filter(value -> !ActorExecutionComposition.CAPABILITIES.require(value.execution().activityKind()).availableForStaffing()).isEmpty()
                        && person.authority().pending().isEmpty() && person.authority().continuations().isEmpty()
                        && input.cultivation().filter(value -> value.jobs().containsKey(person.authority().owner().subject())).isEmpty()
                        && input.forestry().filter(value -> value.jobs().containsKey(person.authority().owner().subject())).isEmpty()
                        && input.extraction().filter(value -> value.jobs().containsKey(person.authority().owner().subject())).isEmpty()
                        && !input.logistics().jobs().containsKey(person.authority().owner().subject())
                        && input.trade().job().filter(job -> job.actor().equals(person.authority().owner().subject())).isEmpty()
                        && input.transport().job().filter(job -> job.provisions().members().containsKey(person.authority().owner().subject())).isEmpty()
                        && clinical.flatMap(ClinicalOwnerState::session).filter(value -> value.participants().containsKey(person.authority().owner().subject())).isEmpty()
                        && input.production().flatMap(value -> Optional.ofNullable(value.household().people().get(person.authority().owner().subject())))
                            .flatMap(SettlementActivityState.Person::production).isEmpty(), false)).toList();
            var permissions = SettlementStaffingPolicy.allocate(home, input.economy().permissions(), workers, demands);
            return Optional.of(new SettlementEconomyEvent.Staffed(input.economy().permissions(), input.economy().guardTarget(),
                    input.economy().offerSequence(), permissions, guardTarget));
        }
    }
    private static final class Planning {
        final Preparation preparation;
        final Readiness readiness;
        CompletableFuture<SettlementEconomyEvent.Staffed> future;
        Planning(Input input, Readiness readiness) { preparation = new Preparation(input); this.readiness = readiness; }
    }
    /** Executable work and vacant workers, not every stock/body clock revision. */
    static Set<FrontierV3OwnedLogisticsPlanning.RequestOrder> uncoveredDeliveries(List<CargoDeliveryNeed> needs,
            Collection<LogisticsJob> jobs, ResourceAllocationState allocations) {
        return needs.stream().filter(need -> need.remainingAfter(jobs, allocations).isPresent())
                .map(FrontierV3OwnedLogisticsPlanning.RequestOrder::of)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private static SettlementStaffingPort.Demand logisticsDemand(Input input, SettlementLabourRules.Entry policy, Set<SubjectId> retained) {
        var rules = input.geometry().bootstrap().ruleset();
        var busy = new HashMap<SubjectId, Long>();
        for (var actor : retained) busy.put(actor, Long.MAX_VALUE); // Away trade crews do not service local demand.
        for (var job : input.logistics().jobs().values()) {
            var person = input.people().stream().filter(value -> value.authority().owner().subject().equals(job.actor())).findFirst().orElseThrow();
            long distance = person.body().body().location().supportingSurface().manhattanDistance(job.target());
            if (job.pendingPickup()) distance += job.cargo().source().manhattanDistance(job.cargo().destination());
            long remaining = person.body().travel().filter(travel -> travel.journey().order().arrivedAt(job.target()))
                    .map(travel -> Math.max(0, travel.journey().arrivalTick() - input.tick())
                        + (job.pendingPickup() ? travelTicks(rules, person, job.cargo().source().manhattanDistance(job.cargo().destination())) : 0))
                    .orElse(Math.max(rules.cadence().strategicReviewInterval(), travelTicks(rules, person, distance))) + 1;
            if (job.phase() == LogisticsJob.Phase.RELEASING) remaining = 1;
            busy.put(job.actor(), remaining);
        }
        var work = new ArrayList<DeliveryWorkload.Request>();
        var completion = new HashMap<SubjectId, Long>();
        var production = input.production().orElse(null);
        for (var need : input.deliveries()) {
            var pickup = pickup(input, need);
            if (pickup.isEmpty()) continue; // No known stock/endpoint is not an executable courier vacancy.
            SurfaceAnchor source = pickup.orElseThrow().station();
            SurfaceAnchor receiver = switch (need.route()) {
                case CargoDeliveryNeed.Supply route -> route.receiving().station();
                case CargoDeliveryNeed.Relocate route -> route.receiving().station();
                default -> production == null ? source : production.containers().stream().flatMap(value -> value.storage().stream())
                        .filter(value -> value.role() == ResourceStorageRole.WAREHOUSE).map(value -> value.endpoint().station())
                        .min(Comparator.comparingLong(source::manhattanDistance)).orElse(source);
            };
            long haul = Math.max(1, source.manhattanDistance(receiver));
            long service = Math.max(1, rules.residentLife().workTicks());
            if (need.payload() instanceof CargoDeliveryNeed.Material material) {
                var commodity = rules.goodsTrade().supplyPlanning().commodities().get(material.kind());
                if (commodity != null) service = Math.max(1, commodity.leadTicks());
            }
            long ticks = Long.MAX_VALUE;
            for (var person : input.people()) {
                var worker = person.authority().profile().orElseThrow();
                if (worker.capability(HumanCapability.LOGISTICS) <= 0) continue;
                var id = person.authority().owner().subject();
                var release = release(input, person);
                double pace = ResidentWalkingPace.read(rules, worker,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode.WALK).blocksPerTick();
                long trip = LocalHaul.directTicks(release.position().manhattanDistance(source), haul, pace);
                ticks = Math.min(ticks, trip);
                completion.merge(id, Math.addExact(release.afterTicks(), trip), Math::min);
            }
            if (ticks != Long.MAX_VALUE)
                work.addAll(DeliveryWorkload.requests(need, ticks, pickup.orElseThrow().trips(), pickup.orElseThrow().unitsPerTrip(), input.tick(), service));
        }
        int localTarget = DeliveryWorkload.target(busy.values(), work, policy.targetWorkers());
        if (input.tradeOpportunity() || input.proposedCrew() > 0) input.people().forEach(person ->
                completion.putIfAbsent(person.authority().owner().subject(), (long)rules.residentLife().workTicks()));
        int target = Math.max(retained.size(), Math.min(ResidentWorkPermissions.MAX_WORKERS_PER_KIND,
                localTarget + (input.tradeOpportunity() ? 1 : 0) + input.proposedCrew()));
        return new SettlementStaffingPort.Demand(ResidentWorkKind.LOGISTICS, HumanCapability.LOGISTICS, target, target,
                policy.priority(), retained, Set.of(), Optional.of(completion));
    }
    /** The withdrawing domain still owns its real release. Consumers only use
     * the resulting availability estimate, shared by production and transport. */
    private record Release(SurfaceAnchor position, long afterTicks) { }
    private static Release release(Input input, Person person) {
        var rules = input.geometry().bootstrap().ruleset();
        var position = person.body().body().location().supportingSurface();
        var farmer = input.cultivation().map(value -> value.jobs().get(person.authority().owner().subject())).orElse(null);
        if (farmer == null) return new Release(position, 0);
        long delay = 0;
        if (farmer.stock().isPresent() && farmer.delivery().isPresent()) {
            var drop = farmer.delivery().orElseThrow().station();
            delay += travelTicks(rules, person, position.manhattanDistance(drop)); position = drop;
        }
        var readyAt = farmer.equipment().map(value -> value.returning().endpoint().station()).orElse(position);
        delay += travelTicks(rules, person, position.manhattanDistance(readyAt));
        if (farmer.work().isPresent()) {
            var clock = farmer.work().orElseThrow().progress();
            long remaining = clock.requiredMilliWork() - clock.completedAt(Math.max(clock.evaluatedAtTick(), input.tick()));
            delay += Math.ceilDiv(remaining, clock.ratePermille() > 0 ? clock.ratePermille() : 1000);
        }
        return new Release(readyAt, delay);
    }
    private static long travelTicks(FrontierRuleset rules, Person person, long distance) {
        return (long)Math.ceil(distance / ResidentWalkingPace.read(rules, person.authority().profile().orElseThrow(),
                io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode.WALK).blocksPerTick());
    }
    private record Pickup(SurfaceAnchor station, int trips, int unitsPerTrip) { }
    private static Optional<Pickup> pickup(Input input, CargoDeliveryNeed need) {
        if (need.route() instanceof CargoDeliveryNeed.Collect route) return Optional.of(new Pickup(route.pickup().station(), 1, 64));
        if (need.route() instanceof CargoDeliveryNeed.Drain route) return Optional.of(new Pickup(route.pickup().station(), 1, 64));
        if (need.route() instanceof CargoDeliveryNeed.Relocate route) return Optional.of(new Pickup(route.pickup().station(), 1, 64));
        var receiver = ((CargoDeliveryNeed.Supply)need.route()).receiving();
        if (input.production().isEmpty()) return Optional.empty();
        var production = input.production().orElseThrow();
        if (need.payload() instanceof CargoDeliveryNeed.Equipment exact) return production.manufacturing().equipment().stream()
                .filter(value -> value.owner().equals(exact.item())).flatMap(value -> production.containers().stream()
                    .filter(container -> value.item().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(container.id())))
                .flatMap(container -> container.storage().stream()).map(value -> new Pickup(value.endpoint().station(), 1, 1)).findFirst();
        var material = (CargoDeliveryNeed.Material)need.payload();
        var sources = OwnedStockAvailability.withdrawable(input.geometry().bootstrap(), receiver.settlementId(), production.stock().resources(),
                production.containers(), material.kind(), true);
        return sources.stream().min((left, right) -> FrontierV3OwnedLogisticsPlanning.comparePickupEffort(
                    receiver.station().manhattanDistance(left.contact()), Math.min(material.quantity(), left.quantity()),
                    receiver.station().manhattanDistance(right.contact()), Math.min(material.quantity(), right.quantity())))
                .map(source -> new Pickup(source.contact(), (int)Math.ceilDiv(Math.min(material.quantity(),
                        sources.stream().mapToLong(ResourceStorageSelection.Source::quantity).sum()), Math.min(64, source.quantity())), Math.min(64, source.quantity())));
    }
    private record Readiness(Set<SubjectId> suppliedStations, Set<SubjectId> vacantResidents, Set<CargoDeliveryNeed> deliveries,
            Set<SubjectId> couriers, Set<GuardStaffingAvailability.Weapon> weapons, Set<String> rawNeeds, long timberSources,
            Set<SubjectId> acceptedTimberTools, boolean tradeOpportunity, int proposedCrew, FieldReadiness fields, long cropGrowthTick) { }
    private record FieldReadiness(Map<SubjectId, Long> allowances, Map<SubjectId, List<Long>> sites,
            Set<SubjectId> active, Set<ResourceFieldWorkTarget> occupied) { }
    private static FieldReadiness fieldReadiness(CultivationOwnerState cultivation, ResourceStockState readinessStock) {
        var cropAllowances = cultivation == null ? Map.<SubjectId, Long>of() : CultivationProductionRequests.read(readinessStock, cultivation).stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(SourceProductionRequest::id,
                        request -> CultivationProductionRequests.remaining(request, cultivation, readinessStock)));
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
    private final Set<SubjectId> refreshAfterSplit = new HashSet<>();
    FrontierV3ResidentStaffing(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
    }
    int size() { return bootstrap.settlements().size(); }
    FrontierV3EconomicReviewTurn.Version productionVersion(SubjectId home) {
        var economy = bindings.economies().get(home).state();
        var stock = bindings.resources().get(home).state();
        return new FrontierV3EconomicReviewTurn.Version(economy.map(state -> state.production().map(SettlementProductionPlan::sequence).orElse(0L)).orElse(-1L),
                economy.map(SettlementEconomyState::productionAdmitted).orElse(-1L),
                stock.map(state -> state.allocations().sequence()).orElse(-1L));
    }
    void refreshAfterSplit(SubjectId home) { refreshAfterSplit.add(home); nextReview.remove(home); }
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
        boolean refresh = refreshAfterSplit.contains(home.id());
        if (plan != null && refresh) {
            // The previous calculation is advisory. Let an admitted worker
            // slice finish so owner serialization still covers its actual return.
            if (plan.future != null && !plan.future.isDone()) return;
            if (plan.future != null) plan.future.join();
            plans.remove(home.id());
        }
        if (plan != null && !refresh) {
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
                var field = bindings.cultivations().get(home.id()).state().orElse(null);
                var stock = bindings.resources().get(home.id()).state().orElse(null);
                if (stock == null || !plan.readiness.fields().equals(fieldReadiness(field, stock))) {
                    nextReview.remove(home.id());
                    ready.run();
                    return;
                }
            }
            var scope = FrontierV3ActivityTrace.scope(level, home.id());
            if (io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.enabled(scope)) {
                var preparation = plan.preparation; var field = preparation.agriculturalWork;
                var demands = preparation.demands.stream().map(demand -> Map.of(
                        "kind", demand.kind().name(), "target", demand.targetWorkers(), "minimum", demand.minimumLocalStaff(),
                        "retained", demand.retainedWorkers().size(), "selected", decision.permissions().workers(demand.kind()).stream()
                                .sorted().map(SubjectId::value).toList())).toList();
                io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.record(scope, null, "staffing-allocation",
                        io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace.Kind.DECISION, "PREPARED",
                        decision.current(state) ? "CURRENT_PREDECESSOR" : "STALE_PREDECESSOR", home.id().value(),
                        level.getGameTime(), state.revision(), "ADVISORY", Map.of("capturedAtTick", preparation.input.tick(),
                                "demands", demands, "fieldWorkTicks", field == null ? 0 : field.workTicks(),
                                "fieldActionableCells", field == null ? 0 : field.cells(),
                                "fieldOperations", field == null ? Map.of() : field.operations(),
                                "occupiedCells", plan.readiness.fields().occupied().size(),
                                "admittedHarvestCells", preparation.agriculturalScope == null ? 0 : preparation.agriculturalScope.harvestCells().values().stream().mapToInt(Set::size).sum(),
                                "activeFieldWorkers", preparation.agriculturalScope == null ? 0 : preparation.agriculturalScope.activeWorkers().size()));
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
        var remainingNeeds = logistics.demands.stream().flatMap(need -> need.remainingAfter(logisticsState.jobs().values(), readinessStock.allocations()).stream()).toList();
        var deliveryNeeds = uncoveredDeliveries(logistics.demands, logisticsState.jobs().values(), readinessStock.allocations());
        var weapons = FrontierV3GuardEquipmentAvailability.capture(level, bootstrap.ruleset(), bindings, state, protection);
        if (weapons.isEmpty()) return;
        var armament = weapons.orElseThrow().stream().map(FrontierV3GuardEquipmentAvailability.Stock::weapon).toList();
        var rawNeeds = resource.state().orElseThrow().allocations().rawRequirements().entrySet().stream()
                .filter(entry -> entry.getValue() > 0).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
        var forestry = bindings.forestries().get(home.id()).state();
        long timberSources = forestry.stream().flatMap(forest -> forest.sources().values().stream())
                .filter(source -> source.tree().remaining() > 0).count();
        var acceptedTimberTools = forestry.map(forest -> TimberProductionRequests.read(readinessStock, forest).stream()
                .map(request -> ((TimberProductionWitness) request.witness()).tool())
                .collect(java.util.stream.Collectors.toUnmodifiableSet())).orElse(Set.of());
        int proposedCrew = bindings.transports().get(home.id()).offers.values().stream().mapToInt(Set::size).max().orElse(0);
        var trade = bindings.trades().get(home.id());
        var cultivation = bindings.cultivations().get(home.id()).state().orElse(null);
        var readiness = new Readiness(supplied, vacant, Set.copyOf(remainingNeeds), logisticsState.jobs().keySet(), Set.copyOf(armament), rawNeeds,
                timberSources, acceptedTimberTools, trade.opportunity, proposedCrew, fieldReadiness(cultivation, readinessStock), cultivation == null ? -1 : cultivation.plantTick());
        if (!refresh && level.getGameTime() < nextReview.getOrDefault(home.id(), 0L) && readiness.equals(reviewedReadiness.get(home.id()))) return;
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
        refreshAfterSplit.remove(home.id());
        plans.put(home.id(), new Planning(new Input(environment.geometry(), state, protection, List.copyOf(people), armament, production,
                Optional.ofNullable(bindings.cultivations().get(home.id())).flatMap(FrontierV3SecurityOwners.CultivationHandle::state),
                Optional.ofNullable(bindings.forestries().get(home.id())).flatMap(FrontierV3SecurityOwners.ForestryHandle::state),
                Optional.ofNullable(bindings.extractions().get(home.id())).flatMap(FrontierV3SecurityOwners.ExtractionHandle::state),
                logisticsState, remainingNeeds, trade.state().orElseThrow(), trade.opportunity,
                        bindings.transports().get(home.id()).state().orElseThrow(), proposedCrew,
                        level.getGameTime()), readiness));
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
