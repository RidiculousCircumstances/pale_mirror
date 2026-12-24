package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.ResidentAuthorityRules;
import java.util.*;

/** One attended workshop. Only retained jobs and published owner changes
 * advance records. The clock wakes a reviewer, never grants a repair. */
final class ForgeRun {
    private final WorkshopMap map;
    private final Map<SubjectId, ResidentAuthorityState> people;
    private final Map<SubjectId, ActorBodyOwnerState> bodies;
    private final Map<SubjectId, ExactEquipmentState> tools;
    private final ResidentAuthorityRules policy;
    private final KnownPedestrianRouteKnowledge geometry;
    private final ResourceStockGenesis.Source installed;
    private final SubjectId worker;
    private final Optional<SubjectId> target;
    private final WorkshopHousehold settlement;
    private final SettlementEconomyState economy;
    private final int openingDamage;
    private ResourceStockState stock;
    private SettlementActivityState household;
    private ProductionStationOwnerState station;
    private long tick;

    ForgeRun(WorkshopMap map, QuarryShift.StationDispatch input, Map<SubjectId, ResidentAuthorityState> people,
            Map<SubjectId, ActorBodyOwnerState> bodies, Map<SubjectId, ExactEquipmentState> tools,
            ResidentAuthorityRules policy, KnownPedestrianRouteKnowledge geometry, long now,
            WorkshopHousehold settlement, ProductionStationOwnerState selectedStation) {
        this.map = map;
        this.people = people;
        this.bodies = bodies;
        this.tools = tools;
        this.policy = policy;
        this.geometry = geometry;
        this.tick = now;
        this.settlement = settlement;
        household = settlement.view();
        stock = input.stock();
        if (!input.stations().contains(selectedStation)) throw new IllegalStateException("unstamped workplace");
        station = selectedStation;
        var order = station.supply().orElseThrow();
        target = order.maintenance().map(ExactItemStack::id);
        openingDamage = target.map(tools::get).map(state -> state.item().condition().damage()).orElse(0);
        installed = map.ports.stream().filter(port -> port.container().id().equals(station.station().containerId())).findFirst().orElseThrow();
        var positions = new TreeMap<SubjectId, SurfaceAnchor>();
        bodies.forEach((id, state) -> positions.put(id, state.body().location().supportingSurface()));
        var economics = input.economy();
        var staff = StationSupplyPlanning.staffing(map.rules, input.stations(), stock, tools.values(), map.living,
                positions, Set.of(), 0, tick, List.of());
        var role = ResidentWorkKind.PRODUCTION;
        var requirement = new SettlementStaffingPort.Demand(role, HumanCapability.INDUSTRY, staff.target(), staff.target(),
                map.rules.labour().entries().get(role).priority(), Set.of(), Set.of(), Optional.of(staff.timeToOutput()));
        var workers = people.values().stream().map(person -> new SettlementStaffingPolicy.Worker(person.profile().orElseThrow(),
                person.alive(), true, person.current().isEmpty(), false)).toList();
        var selected = SettlementStaffingPolicy.allocate(map.home, economics.permissions(), workers, List.of(requirement));
        economy = new SettlementEconomyEvent.Staffed(economics.permissions(), economics.guardTarget(),
                economics.offerSequence(), selected, economics.guardTarget()).apply(economics);
        worker = selected.workers(role).stream().sorted().filter(id -> ready(people.get(id)))
                .min(Comparator.comparingLong(id -> staff.timeToOutput().getOrDefault(id, Long.MAX_VALUE)))
                .orElseThrow(() -> new IllegalStateException("no admitted repair worker " + staff));
    }

    private boolean ready(ResidentAuthorityState resident) {
        if (!resident.alive() || resident.current().isPresent() || resident.pending().isPresent() || !resident.continuations().isEmpty())
            return false;
        var profile = resident.profile().orElseThrow();
        if (!OrdinaryWorkReadiness.admission(map.rules, household, profile, tick).permitted()) return false;
        var speed = StationSupplyPlanning.attendanceSpeed(map.rules, station.supply().orElseThrow().recipe(), profile);
        return speed > 0 && StationSupplyPlanning.approachReadyAt(map.rules, station, stock, tools.values(), speed,
                tick, List.of(), List.of()).isPresent();
    }

    private ExactEquipmentState unit() { return tools.get(target.orElseThrow()); }
    private Optional<ExactEquipmentState> selectedTool() { return target.map(tools::get); }
    private ResidentAuthorityState authority() { return people.get(worker); }
    private ActorBodyOwnerState body() { return bodies.get(worker); }
    private ActorBodyTravel.Vacancy vacancy() {
        return new ActorBodyTravel.Vacancy(body().body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
    }
    private Optional<HouseholdProductionJob> appointment() {
        return household.people().get(worker).production();
    }

    private HouseholdProductionJob offer() {
        if (!ready(authority())) throw new IllegalStateException("production needs another staffing publication");
        var order = station.supply().orElseThrow();
        var id = household.owner();
        long epoch = authority().acceptedSequences().getOrDefault(id, 0L) + 1;
        var claim = new SubjectId("work:production-" + worker.value().replace(':', '-') + "-" + epoch);
        var permit = new ResidentAuthorityChange.Acquire(authority().owner(),
                new OwnerOperationId(id, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, epoch), authority().generation(),
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, claim,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var position = body().body().location().supportingSurface();
        geometry.forProfile(body().body().location().navigationProfile()).localPlaceBetween(map.home, position, station.station().workerStation());
        if (order.maintenance().isEmpty())
            return HouseholdProductionJob.approaching(permit, station.station(), order, position, tick);
        return ProductionMaintenanceReview.offer(station, order, map.rules.production().require(order.recipe()), permit, claim, stock,
                unit().currentItem(), position, tick, () -> station.station().workerStation());
    }

    private Optional<ExactEquipmentChange> consequence(HouseholdProductionJob job) {
        if (target.isEmpty()) return Optional.empty();
        var current = station.machine().operation().filter(value -> value.complete() && !value.transformed()
                && value.samePlan(job.operation()) && value.inputCustody().maintenanceTarget().equals(unit().currentItem()));
        if (current.isEmpty() || unit().maintenance().isPresent() || unit().reservation().isEmpty() || unit().nativePending())
            return Optional.empty();
        var operation = current.orElseThrow();
        var recipe = map.rules.production().require(operation.recipeId());
        var before = unit().item();
        var after = ProductionIndividualResult.resolve(recipe, map.rules.tools(), before.id(), before.economicOwnerId(),
                new InventoryCustody.ContainerSlot(station.station().containerId(), station.station().outputSlot()), unit().currentItem());
        var controller = household.owner();
        return Optional.of(new EquipmentMaintenance.Prepared(unit().owner(), new OwnerOperationId(controller,
                OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, unit().acceptedSequences().get(controller) + 1),
                unit().revision(), unit().reservation().orElseThrow(), station.station(), operation, after));
    }

    private boolean householdReview(Optional<HouseholdProductionJob> request) {
        var home = household.people().get(worker);
        var detached = body().travel().isEmpty() ? Optional.of(new ResourceStockColdChange.Actor(body(), vacancy()))
                : Optional.<ResourceStockColdChange.Actor>empty();
        var input = new SettlementProductionReview.Input(home, authority(), body(), stock, economy, Optional.of(station),
                Optional.empty(), Optional.empty(), detached, Optional.empty(), request, Optional.empty(), false, tick, Optional.empty(),
                selectedTool(), home.production().flatMap(this::consequence), Optional.empty(),
                Optional.of(new SettlementProductionReview.AttendancePlan(map.rules, false, List.of())), Optional.empty());
        var event = SettlementProductionReview.review(household, input);
        event.ifPresent(settlement::settle);
        household = settlement.view();
        return event.isPresent();
    }

    private void move(ActorBodyOwnerEvent.Change command) {
        var initial = body();
        var operation = new ActorBodyOwnerEvent(initial.body().owner(), new UUID(3, initial.sequence() + 1), initial.sequence(), command);
        bodies.put(worker, initial.apply(operation, map.world.bounds()));
    }

    private long walk(HouseholdProductionJob job) {
        var location = body().body().location();
        var path = geometry.forProfile(location.navigationProfile()).localPlaceBetween(map.home, location.supportingSurface(), job.target());
        var grant = authority().current().filter(current -> authority().permitsActuation(current.execution())).orElseThrow();
        var pace = ResidentWalkingPace.read(map.rules, authority().profile().orElseThrow(), LocomotionMode.WALK);
        var route = new TimedKnownRoute(job.movementOrder(), path, tick, Math.max(1L, (long) Math.ceil(1.0 / pace.blocksPerTick())),
                grant.execution().generation());
        move(new ActorBodyOwnerEvent.TravelStarted(new ActorBodyTravel(grant, route, vacancy())));
        return route.arrivalTick();
    }

    record Observation(long tick, long wake, String action, long householdRevision, String stage, long stationRevision,
            String stationId, String worker, long stockRevision, long toolRevision, String maintenanceId,
            int initialDamage, int damage, String custody, boolean fenced, boolean reserved, boolean transformed,
            int raw, int readyFuel, long burnRemaining, boolean discharged) { }

    private Observation event(long wake, String action) {
        var input = station.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var inputInventory = stock.resources().accounts().get(ContainerResourceAccounts.id(input));
        var instrument = selectedTool();
        int availableFuel = station.station().fuelSlot().isPresent()
                ? Optional.ofNullable(stock.resources().accounts().get(ContainerResourceAccounts.id(
                        station.station().custody(ActorContainerItemOrder.StationPort.FUEL))))
                    .stream().flatMap(container -> container.lotQuantities().values().stream()).mapToInt(Integer::intValue).sum() : 0;
        return new Observation(tick, wake, action, household.revision(), appointment().map(value -> value.stage().name()).orElse("IDLE"),
                station.revision(), station.station().id().value(), worker.value(), stock.revision(), instrument.map(ExactEquipmentState::revision).orElse(0L),
                target.map(SubjectId::value).orElse(""), openingDamage,
                instrument.map(exact -> exact.item().condition().damage()).orElse(0),
                instrument.map(exact -> exact.item().custody().toString()).orElse(""), instrument.flatMap(ExactEquipmentState::maintenance).isPresent(),
                instrument.flatMap(ExactEquipmentState::reservation).isPresent(), station.machine().operation().map(ProductionOperation::transformed).orElse(false),
                inputInventory == null ? 0 : inputInventory.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(),
                availableFuel, station.machine().burnRemaining(tick),
                appointment().isEmpty() && authority().current().isEmpty() && station.pending().isEmpty()
                        && instrument.flatMap(ExactEquipmentState::maintenance).isEmpty() && instrument.flatMap(ExactEquipmentState::reservation).isEmpty());
    }

    private void handoff(ResidentAuthorityChange request) {
        var state = authority();
        if (!policy.admits(state, request)) throw new IllegalStateException("production handoff denied");
        state = new ResidentAuthorityEvent.Opened(request).apply(state);
        if (request instanceof ResidentAuthorityChange.Release) {
            if (station.pending().isPresent() || selectedTool().flatMap(ExactEquipmentState::reservation).isPresent() || body().travel().isPresent())
                throw new IllegalStateException("unfinished station action");
            vacancy().require(body().body());
            for (var mark : List.of(
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.ACTIVITY, household.owner()),
                    new ResidentAuthorityChange.Checkpoint(request, ResidentAuthorityChange.Party.PHYSICAL, body().body().owner()))) {
                if (!policy.admits(state, mark)) throw new IllegalStateException("production fence not accepted");
                state = new ResidentAuthorityEvent.Checkpointed(mark).apply(state);
            }
        }
        if (!policy.completes(state)) throw new IllegalStateException("production handoff awaits evidence");
        people.put(worker, new ResidentAuthorityEvent.Completed(request).apply(state));
    }

    ResourceStockState stock() { return stock; }
    SettlementEconomyState economy() { return economy; }
    ProductionStationOwnerState station() { return station; }

    ProductionStationReview.Decision reviewStation(long now, Optional<ProductionStationReview.Attendance> attendance) {
        if (now < tick) throw new IllegalArgumentException("time regression at workstation");
        return ProductionStationReview.decide(station, stock, attendance, installed,
                map.rules.production(), map.rules.workCatalog(), map.rules.tools(), now, selectedTool());
    }

    Observation step(long now) {
        if (now < tick) throw new IllegalArgumentException("time reversal at workplace");
        tick = now;
        household = settlement.view();
        if (body().travel().isPresent()) {
            var route = body().travel().orElseThrow();
            var path = (TimedKnownRoute) route.journey();
            if (!path.arrivedBy(now)) return event(path.arrivalTick(), "IN_TRANSIT");
            move(new ActorBodyOwnerEvent.TravelCheckpointed(route, tick, path.indexAt(tick)));
            return event(tick, "WORKSHOP_CONTACT");
        }
        var prior = appointment();
        if (prior.isEmpty()) {
            if (!householdReview(Optional.of(offer()))) throw new IllegalStateException("workshop offer declined");
            return event(now, "PRODUCTION_OFFER");
        }
        var job = prior.get();
        if (job.stage() == SettlementActivityState.Stage.ADMITTING && authority().current().isEmpty()) {
            handoff(job.admission());
            return event(now, "PRODUCTION_GRANT");
        }
        if (job.release().isPresent() && authority().current().isPresent()) {
            handoff(job.release().orElseThrow());
            return event(now, "PRODUCTION_RELEASE");
        }
        var message = job.maintenance().flatMap(visit -> visit.transport().request());
        if (message.isPresent() && !unit().lastAccepted().equals(message)) {
            var request = message.orElseThrow();
            var changed = unit().apply(request);
            tools.put(target.orElseThrow(), changed);
            return event(now, request.operation().kind().name());
        }
        if (householdReview(Optional.empty())) return event(now, "HOUSEHOLD_REVIEW");
        if (!body().body().location().supportingSurface().equals(job.target())) return event(walk(job), "DEPART_STATION");
        if (station.machine().operation().isEmpty() && (target.isEmpty() || ProductionMaintenanceReview.canStart(job, station, stock, economy.permissions()))) {
            var request = ProductionStationReview.attendedStart(station, stock, map.rules.production(), job.operation(),
                    authority().current().orElseThrow(), tick).orElseThrow();
            station = request.apply(station);
            return event(now, "ATTENDED_START");
        }
        var retained = station.pending().flatMap(ProductionStationOwnerState.Effect::cold).filter(messageToStock -> !stock.accepted(messageToStock));
        if (retained.isPresent()) {
            stock = settlement.book.apply(stock, retained.get(), tick);
            return event(now, "STATION_STOCK_USE");
        }
        if (!OrdinaryWorkReadiness.admission(map.rules, household, authority().profile().orElseThrow(), tick).permitted())
            throw new UnsupportedOperationException("workshop window changed before attendance");
        int speed = StationSupplyPlanning.attendanceSpeed(map.rules, job.recipeId(), authority().profile().orElseThrow());
        var attendance = new ProductionStationReview.Attendance(authority(), body(),
                body().travel().isEmpty() && body().body().location().supportingSurface().equals(station.station().workerStation()), speed);
        var decision = reviewStation(tick, Optional.of(attendance));
        if (decision.change().isPresent()) {
            station = decision.change().get().apply(station);
            return event(now, decision.gate().reason());
        }
        var due = decision.gate().deadline().orElse(Long.MAX_VALUE);
        if (due <= tick || due == Long.MAX_VALUE) throw new IllegalStateException("station waiting " + decision.gate()
                + " stage=" + job.stage() + " role=" + job.phase() + " at=" + tick);
        return event(due, "ATTENDANCE_BOUNDARY");
    }
}
