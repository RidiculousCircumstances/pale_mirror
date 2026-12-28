package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** Composition of domain demand adapters into the shared staffing allocator.
 * Recruitment, tool/route searches and their delivery waits never own this lane. */
public final class SettlementStaffingReview {
    private SettlementStaffingReview() { }
    public interface Manufacturing {
        List<ExactEquipmentState> equipment();
        List<ResidentProfile> living();
        ClinicalOwnerState clinical();
        Map<Region, SurveyedTerrain> surveys();
    }

    public record Person(ResidentAuthorityState authority, ActorBodyOwnerState body) { }
    public record Production(SettlementActivityState household, ResourceStockState stock,
            List<ProductionStationOwnerState> stations, List<ContainerRecord> containers,
            Manufacturing manufacturing, List<LogisticsJob> arrivedSupplies, List<StationSupplyPlanning.Delivery> approaching) { }
    public record Input(FrontierWorldState geometry, SettlementEconomyState economy, GuardRecruitmentState security,
            List<Person> people, List<GuardStaffingAvailability.Weapon> weapons, Optional<Production> production, Optional<CultivationOwnerState> cultivation, Optional<ForestryOwnerState> forestry, Optional<ExtractionOwnerState>
                extraction, LogisticsOwnerState logistics, List<CargoDeliveryNeed> deliveries, TradeOwnerState trade, boolean tradeOpportunity, TransportOwnerState transport, int proposedCrew, long tick) { }
    /** People whose work was already known to the review may still be moved on purpose. */
    static boolean callsOff(List<SettlementStaffingPort.Demand> demands, SettlementEconomyEvent.Staffed decision,
            java.util.function.Function<ResidentWorkKind, Set<SubjectId>> working) {
        return demands.stream().anyMatch(demand -> working.apply(demand.kind()).stream().anyMatch(id -> !demand.retainedWorkers().contains(id)
                && decision.previous().permits(demand.kind(), id) && !decision.permissions().permits(demand.kind(), id)));
    }
    /** Who holds a job of each trade at the moment of publication. */
    public record Working(SettlementActivityState household, Optional<CultivationOwnerState> cultivation, Optional<ForestryOwnerState> forestry,
            Optional<ExtractionOwnerState> extraction, LogisticsOwnerState logistics) {
        Set<SubjectId> at(ResidentWorkKind kind) {
            return switch (kind) {
                case AGRICULTURE -> cultivation.map(value -> value.jobs().keySet()).orElse(Set.of());
                case FORESTRY -> forestry.map(value -> value.jobs().keySet()).orElse(Set.of());
                case EXTRACTION -> extraction.map(value -> value.jobs().keySet()).orElse(Set.of());
                case LOGISTICS -> logistics.jobs().keySet();
                case PRODUCTION -> household.people().entrySet().stream().filter(entry -> entry.getValue().production().isPresent())
                        .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
                default -> Set.of();
            };
        }
    }
    public static final class Preparation {
        private final Input input;
        private ProtectionObligations.Calculation coverage;
        private final List<SettlementStaffingPort.Demand> demands = new ArrayList<>();
        private int phase, guardTarget;
        private CultivationWorkload.Staffing agriculturalWork;
        private CultivationWorkload.ExecutionScope agriculturalScope;
        public Preparation(Input input) { this.input = Objects.requireNonNull(input); }

        public long capturedAt() { return input.tick(); }
        public List<SettlementStaffingPort.Demand> demands() { return List.copyOf(demands); }
        public Optional<CultivationWorkload.Staffing> agriculturalWork() { return Optional.ofNullable(agriculturalWork); }
        public Optional<CultivationWorkload.ExecutionScope> agriculturalScope() { return Optional.ofNullable(agriculturalScope); }
        /** Somebody took up the work while this review was still being prepared. Its answer would call that person off
         * at once, tool in hand, so the review has to read the town again. */
        public boolean overtaken(SettlementEconomyEvent.Staffed decision, Working now) {
            return input.geometry().bootstrap().ruleset().labour().commonWork().isPresent() && callsOff(demands, decision, now::at);
        }
        public Optional<SettlementEconomyEvent.Staffed> advance() {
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
                    var accepted = input.economy().production().orElse(null);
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
                    int target = MiningProductionRequests.staffingTarget(stock, mines,
                            rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers());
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
            var resting = input.production().map(value -> input.people().stream().filter(person -> person.authority().profile().isPresent()
                            && !guards.contains(person.authority().owner().subject())
                            && OrdinaryWorkReadiness.needsRest(rules, value.household(), person.authority().profile().orElseThrow(), input.tick()))
                    .map(person -> person.authority().owner().subject()).collect(java.util.stream.Collectors.toSet())).orElse(Set.of());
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
                            .flatMap(SettlementActivityState.Person::production).isEmpty(), false))
                    .map(worker -> resting.contains(worker.resident().id()) ? worker.atRest() : worker).toList();
            var permissions = rules.labour().commonWork().isPresent()
                    ? openWork(patients).assign(input.economy().permissions(), workers, demands, input.people().stream().collect(java.util.stream.Collectors.toMap(
                            person -> person.authority().owner().subject(), person -> release(input, person).position())))
                    : SettlementStaffingPolicy.allocate(home, input.economy().permissions(), workers, demands);
            return Optional.of(new SettlementEconomyEvent.Staffed(input.economy().permissions(), input.economy().guardTarget(),
                    input.economy().offerSequence(), permissions, guardTarget));
        }
        /** Each trade describes its open work in the common form. How many hands it may take is still its own demand. */
        private SettlementWorkChoice openWork(Set<SubjectId> patients) {
            var rules = input.geometry().bootstrap().ruleset();
            var town = new SurfaceAnchor(FrontierWorldStateSupport.settlement(input.geometry().bootstrap(), input.economy().owner().subject()).anchor());
            var work = new SettlementWorkChoice(rules, town, input.tick());
            if (rules.labour().commonWork().orElseThrow().datesRawWork()) input.production().ifPresent(production -> {
                input.economy().production().ifPresent(plan -> work.dateRawWork(new RawSupplyDates(rules, plan.shortfalls(),
                        OwnedStockAvailability.stored(production.stock(), production.containers()), input.tick())));
                input.forestry().ifPresent(forest -> work.date(ResidentWorkKind.FORESTRY, items(TimberProductionRequests.read(production.stock(), forest))));
                input.extraction().ifPresent(mines -> work.date(ResidentWorkKind.EXTRACTION, items(MiningProductionRequests.read(production.stock(), mines))));
            });
            input.cultivation().filter(ignored -> agriculturalScope != null).ifPresent(field -> work.fields(field, agriculturalScope));
            input.production().ifPresent(production -> {
                var attended = production.household().people().values().stream().flatMap(person -> person.production().stream())
                        .map(job -> job.station().id()).collect(java.util.stream.Collectors.toSet());
                var living = production.manufacturing().living();
                for (var station : production.stations()) if (!attended.contains(station.station().id()) && StationSupplyPlanning.readyForStaffing(rules, station,
                        production.stock(), production.manufacturing().equipment(), living, input.tick(), production.arrivedSupplies(), production.approaching()))
                    work.open(station.station().id().value(), ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY, station.station().workerStation(), 1, 1, work.now());
            });
            for (var need : input.deliveries()) pickup(input, need).ifPresent(source -> work.open(need.id().value(), ResidentWorkKind.LOGISTICS,
                    HumanCapability.LOGISTICS, source.station(), source.trips(), 1, need.unblocksWork() ? work.now()
                            : need.timing().map(dates -> OptionalLong.of(dates.usefulByTick())).orElse(OptionalLong.empty())));
            // Distances to separate trees and faces are measured by the trade itself when the job is admitted.
            input.forestry().ifPresent(forest -> forest.sources().values().stream().filter(source -> source.tree().remaining() > 0)
                    .map(source -> new SurfaceAnchor(source.tree().declaration().origin())).min(near(town)).ifPresent(tree ->
                            work.open("trees", ResidentWorkKind.FORESTRY, HumanCapability.EXTRACTION, tree, 1, 1, work.date(ResidentWorkKind.FORESTRY))));
            if (!patients.isEmpty()) work.open("patients", ResidentWorkKind.MEDICAL, HumanCapability.MEDICINE, town, 1, 1, work.now());
            return work;
        }
        private static Set<String> items(List<SourceProductionRequest> requests) {
            return requests.stream().map(request -> request.witness().item()).collect(java.util.stream.Collectors.toSet());
        }
        private static Comparator<SurfaceAnchor> near(SurfaceAnchor town) {
            return Comparator.comparingLong(town::manhattanDistance).thenComparing(place -> place.support().toString());
        }
    }
    private static SettlementStaffingPort.Demand logisticsDemand(Input input, SettlementLabourRules.Entry policy, Set<SubjectId> retained) {
        var rules = input.geometry().bootstrap().ruleset();
        var busy = new HashMap<SubjectId, Long>();
        for (var actor : retained) busy.put(actor, Long.MAX_VALUE); // Away trade crews do not service local demand.
        for (var job : input.logistics().jobs().values()) {
            var person = input.people().stream().filter(value -> value.authority().owner().subject().equals(job.actor())).findFirst().orElseThrow();
            long distance = person.body().body().location().supportingSurface().manhattanDistance(job.target());
            distance += job.onwardDistance();
            long remaining = person.body().travel().filter(travel -> travel.journey().order().arrivedAt(job.target()))
                    .map(travel -> Math.max(0, travel.journey().arrivalTick() - input.tick())
                        + (job.onwardDistance() > 0 ? travelTicks(rules, person, job.onwardDistance()) : 0))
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
        return sources.stream().min((left, right) -> comparePickupEffort(
                    receiver.station().manhattanDistance(left.contact()), Math.min(material.quantity(), left.quantity()),
                    receiver.station().manhattanDistance(right.contact()), Math.min(material.quantity(), right.quantity())))
                .map(source -> new Pickup(source.contact(), (int)Math.ceilDiv(Math.min(material.quantity(),
                        sources.stream().mapToLong(ResourceStorageSelection.Source::quantity).sum()), Math.min(64, source.quantity())), Math.min(64, source.quantity())));
    }
    public static int comparePickupEffort(long leftDistance, int leftQuantity, long rightDistance, int rightQuantity) {
        if (leftDistance < 0 || rightDistance < 0 || leftQuantity < 1 || rightQuantity < 1 || leftQuantity > 64 || rightQuantity > 64)
            throw new IllegalArgumentException("invalid bounded pickup offer");
        return Long.compare(Math.multiplyExact(Math.max(1L, leftDistance), rightQuantity), Math.multiplyExact(Math.max(1L, rightDistance), leftQuantity));
    }
}
