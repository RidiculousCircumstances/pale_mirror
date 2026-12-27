package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Stations, their workers and local couriers on the settlement's common clock.
 * Every decision belongs to a shared owner review; this host only publishes
 * accepted transitions and wakes those who can read the new publication. */
final class SettlementWorkshops {
    interface Meals {
        boolean ready(SubjectId resident);
        void request();
        /** The resident's production appointment has closed. */
        void resume(SubjectId resident);
    }

    final TurnQueue queue;
    final SettlementOpening opening;
    final SettlementAdmission owners;
    final List<TurnQueue.Wake> turns;
    final List<Map<String, Object>> audit = new ArrayList<>();
    Map<SubjectId, StationFuelReceiving.Requirement> fuelRequirements = Map.of();
    private final Set<SubjectId> buffers;
    private final TurnQueue.Delivery staff;
    private final TurnQueue.Delivery changed;
    private final Meals meals;
    private final Map<SubjectId, SettlementCourier> couriers = new TreeMap<>();
    private final Map<SubjectId, SettlementCraft> producers = new TreeMap<>();
    private final Map<SubjectId, Long> deadlines = new TreeMap<>();
    private final Map<String, Long> completions = new TreeMap<>();
    private boolean posted;
    private List<Object> demandBasis;
    private long nextDemands;
    private DeliveryWorkSelection.Preparation delivery;
    private StationWorkSelection.Preparation station;
    private final Set<DeliveryWorkSelection.RequestKey> declinedNeeds = new HashSet<>();
    private final Set<SubjectId> declinedWorkers = new HashSet<>();
    private Object readiness;

    SettlementWorkshops(TurnQueue queue, SettlementOpening opening, SettlementAdmission owners, List<TurnQueue.Wake> turns,
            CultivationOwnerState cultivation, TurnQueue.Delivery staff, TurnQueue.Delivery changed, Meals meals) {
        this.queue = queue;
        this.opening = opening;
        this.owners = owners;
        this.turns = turns;
        this.staff = staff;
        this.changed = changed;
        this.meals = meals;
        buffers = SettlementDeliveryDemands.buffers(opening.state.world,
                cultivation.fields().descriptors(opening.state.world).values(), opening.state.storage);
    }

    private long now() { return queue.dispatch().tick(); }
    boolean mealReady(SubjectId resident) { return meals.ready(resident); }

    /** Coalesces every publication of this turn into one addressed review. */
    void published() {
        if (posted) return;
        posted = true;
        queue.post(now(), TurnQueue.Lane.REVIEW, "workshops/publication", () -> {
            posted = false;
            turns.add(queue.dispatch());
            for (var id : List.copyOf(opening.stations.keySet())) review(id);
            demands();
            couriers.values().forEach(visit -> visit.wake(visit.scope() + "/publication"));
            producers.values().forEach(visit -> visit.wake(visit.scope() + "/publication"));
            meals.request();
            staffing();
            selectDelivery();
            selectProducer();
        });
    }

    void retired(SettlementCourier visit) {
        couriers.remove(visit.actor, visit);
        declinedNeeds.clear();
        published();
    }

    void retired(SettlementCraft visit) {
        if (producers.remove(visit.actor, visit)) {
            meals.resume(visit.actor);
            published();
        }
    }

    void apply(ProductionStationOwnerState before, ProductionStationOwnerState.Changed change, String reason) {
        var id = before.station().id();
        if (opening.stations.get(id) != before) throw new IllegalStateException("station moved before its transition");
        var next = change.apply(before);
        opening.stations.put(id, next);
        var operation = next.machine().operation();
        boolean finished = operation.filter(ProductionOperation::transformed).isPresent()
                && before.machine().operation().filter(ProductionOperation::transformed).isEmpty();
        audit.add(Map.of("tick", now(), "station", id.value(), "revision", next.revision(), "reason", reason,
                "recipe", operation.map(value -> value.recipeId().value()).orElse(""),
                "supply", next.supply().map(value -> value.recipe().value() + "x" + value.batches()).orElse("")));
        if (finished) {
            completions.merge(operation.orElseThrow().recipeId().value(), 1L, Math::addExact);
            changed.run();
        }
        declinedWorkers.clear();
        published();
    }

    private Optional<StationSupplyOrder> preparation(ProductionStationOwnerState state) {
        if (state.supply().isPresent() || !state.canPrepareNext()) return Optional.empty();
        var economy = owners.economy();
        var allocations = owners.stock().allocations();
        return economy.production().filter(plan -> plan.sequence() == economy.productionAdmitted()
                        && allocations.plan().equals(Optional.of(plan)))
                .flatMap(plan -> plan.step(state.owner())).flatMap(SettlementProductionPlan.Step::preparation)
                .filter(allocations::acceptsPreparation).filter(order -> order.sequence() == state.revision() + 1);
    }

    private void review(SubjectId id) {
        for (int turn = 0; turn < 64; turn++) if (!step(id)) return;
        throw new IllegalStateException("station does not settle in one tick " + id);
    }

    private boolean step(SubjectId id) {
        var state = opening.stations.get(id);
        var rules = opening.state.world.ruleset();
        var withdrawn = state.withdrawUnbacked(owners.stock().allocations());
        if (withdrawn.isPresent()) {
            apply(state, withdrawn.orElseThrow(), "ORDER_WITHDRAWN");
            return true;
        }
        var order = preparation(state);
        if (order.isPresent()) {
            apply(state, state.prepared(order.orElseThrow()), "ORDER_PREPARED");
            return true;
        }
        var effect = state.pending().flatMap(ProductionStationOwnerState.Effect::cold).filter(change -> !owners.stock().accepted(change));
        if (effect.isPresent()) {
            owners.transfer(effect.orElseThrow(), now());
            return true;
        }
        var output = state.machine().outputAdmission().orElse(null);
        if (output != null && state.pending().isEmpty()) return output(state, output);
        var target = state.machine().operation().map(ProductionOperation::outputId).map(opening.tools::get);
        var attendance = state.worker().map(worker -> producers.get(worker.execution().actorId())).flatMap(SettlementCraft::attendance);
        var decision = ProductionStationReview.decide(state, owners.stock(), attendance, opening.port(state.station().containerId()),
                rules.production(), rules.workCatalog(), rules.tools(), now(), target);
        if (decision.change().isPresent()) {
            apply(state, decision.change().orElseThrow(), decision.gate().reason());
            return true;
        }
        decision.gate().deadline().ifPresent(due -> schedule(id, due));
        return false;
    }

    /** The item owner is born from the station's receipt, then releases the port. */
    private boolean output(ProductionStationOwnerState state, ProductionOutputAdmission output) {
        var request = output.request();
        if (!output.acknowledged()) {
            var world = opening.state.world.worldId();
            var declaration = new ExactEquipmentOwnerRecord.Initialized(opening.state.registration, request, request.initial(world));
            if (opening.tools.putIfAbsent(output.target().subject(), declaration.initial()) != null)
                throw new IllegalStateException("manufactured identity already exists " + output.target());
            apply(state, new ProductionStationOwnerState.Changed(state.revision(), state.machine().acknowledgeOutput(declaration),
                    state.worker(), state.pending(), state.nextReviewTick()), "OUTPUT_CREATED");
            return true;
        }
        var item = opening.tools.get(output.target().subject());
        if (item.revision() == 0 || item.transfer().isPresent() || item.containerMove().pending().isPresent()
                || item.currentItem().filter(value -> value.custody().equals(request.item().custody())).isPresent()) return false;
        var machine = state.machine().outputDeparted(request);
        apply(state, new ProductionStationOwnerState.Changed(state.revision(), machine.release(machine.operation().orElseThrow().id()),
                Optional.empty(), state.pending(), state.nextReviewTick()), "OUTPUT_DEPARTED");
        return true;
    }

    private void schedule(SubjectId id, long due) {
        if (due <= now() || due == Long.MAX_VALUE) return;
        var prior = deadlines.get(id);
        if (prior != null && prior > now() && prior <= due) return;
        deadlines.put(id, due);
        queue.post(due, TurnQueue.Lane.REVIEW, "station/" + id.value(), () -> {
            if (!deadlines.remove(id, due)) return;
            turns.add(queue.dispatch());
            review(id);
        });
    }

    private void demands() {
        long tick = now();
        var stock = owners.stock();
        var stations = opening.stations();
        var basis = new ArrayList<Object>();
        basis.add(stock.allocations().sequence());
        for (var station : stations) {
            var operation = station.machine().operation();
            basis.add(List.of(station.supply(), operation.map(ProductionOperation::id), operation.filter(ProductionOperation::transformed).isPresent(),
                    station.machine().burnRemaining(tick) > 0));
            for (var port : List.of(ActorContainerItemOrder.StationPort.INPUT, ActorContainerItemOrder.StationPort.OUTPUT, ActorContainerItemOrder.StationPort.FUEL))
                if (port != ActorContainerItemOrder.StationPort.FUEL || station.station().fuelSlot().isPresent())
                    basis.add(Optional.ofNullable(stock.resources().accounts().get(ContainerResourceAccounts.id(station.station().custody(port)))));
        }
        if (basis.equals(demandBasis) && tick < nextDemands) return;
        demandBasis = basis;
        var rules = opening.state.world.ruleset();
        var speeds = SettlementDeliveryDemands.speeds(rules, stations, opening.living(), id -> opening.authorities.get(id).profile().orElseThrow());
        var result = SettlementDeliveryDemands.read(new SettlementDeliveryDemands.Input(opening.state.world, opening.logistics.owner(), stock,
                stations, opening.state.storage, opening.equipment(), Optional.of(opening.population.view()), owners.economy().production(),
                opening.living(), speeds, List.of(), buffers, opening.deliveries, opening.logistics.deliveries(), tick));
        fuelRequirements = result.fuel();
        if (!result.deliveries().equals(opening.deliveries)) {
            var revised = result.deliveries().stream().filter(need -> !opening.deliveries.contains(need)).map(CargoDeliveryNeed::toString).sorted().toList();
            opening.deliveries = result.deliveries();
            declinedNeeds.clear();
            audit.add(Map.of("tick", tick, "deliveries", opening.deliveries.stream().map(need -> need.id().value()).sorted().toList(),
                    "revised", revised));
        }
        nextDemands = tick + Math.max(1, rules.cadence().resourceHarvestRetryInterval());
        queue.post(nextDemands, TurnQueue.Lane.REVIEW, "logistics/demand-deadline", () -> {
            declinedNeeds.clear();
            declinedWorkers.clear();
            if (now() >= nextDemands) published();
        });
    }

    /** Staffing follows executable work and vacancies, not each stock revision. */
    private void staffing() {
        var rules = opening.state.world.ruleset();
        var stock = owners.stock();
        var arrived = opening.arrivedSupplies();
        var approaching = opening.approachingSupplies(now());
        var ready = opening.stations().stream().filter(value -> StationSupplyPlanning.readyForStaffing(rules, value, stock,
                opening.equipment(), opening.living(), now(), arrived, approaching)).map(value -> value.station().id()).toList();
        var vacant = opening.authorities.values().stream().filter(DeliveryWorkSelection.Worker::available)
                .map(value -> value.owner().subject()).toList();
        var needs = new TreeSet<DeliveryWorkSelection.RequestOrder>();
        uncovered().forEach(need -> needs.add(DeliveryWorkSelection.RequestOrder.of(need)));
        var current = List.of(ready, vacant, needs, Set.copyOf(opening.logistics.jobs().keySet()));
        if (current.equals(readiness)) return;
        readiness = current;
        staff.run();
    }

    private List<CargoDeliveryNeed> uncovered() {
        var jobs = opening.logistics.deliveries();
        return opening.deliveries.stream().flatMap(need -> need.remainingAfter(jobs, owners.stock().allocations()).stream()).toList();
    }

    void permitted() {
        declinedNeeds.clear();
        declinedWorkers.clear();
        published();
    }

    DeliveryWorkSelection.Input deliveryInput() {
        var workers = owners.economy().permissions().workers(ResidentWorkKind.LOGISTICS).stream().sorted()
                .map(id -> new DeliveryWorkSelection.Worker(opening.authorities.get(id), opening.facts(id)))
                .filter(worker -> worker.authority().alive() && !OrdinaryWorkReadiness.needsRest(opening.state.world.ruleset(), opening.population.view(),
                        worker.authority().profile().orElseThrow(), now())).toList();
        return new DeliveryWorkSelection.Input(opening.state.geography(), opening.logistics, owners.stock(), opening.sources(),
                opening.equipment(), workers, opening.deliveries, buffers);
    }

    private void selectDelivery() {
        if (delivery != null) return;
        var input = deliveryInput();
        var free = input.workers().stream().filter(DeliveryWorkSelection.Worker::available).findFirst();
        if (free.isEmpty()) return;
        var need = uncovered().stream().filter(value -> !declinedNeeds.contains(DeliveryWorkSelection.RequestKey.of(value)))
                .min(Comparator.comparing(DeliveryWorkSelection.RequestOrder::of));
        if (need.isEmpty()) return;
        delivery = new DeliveryWorkSelection.Preparation(input, new DeliveryWorkSelection.Need(need.orElseThrow(),
                free.orElseThrow().body().location().navigationProfile()));
        delivery.plannedAtTick = now();
        resumeDelivery();
    }

    private void resumeDelivery() {
        queue.resume("logistics/prepare", () -> {
            turns.add(queue.dispatch());
            var plan = delivery;
            plan.latest = deliveryInput();
            var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> PedestrianRoutePlanning.prepareCursor(PedestrianRoutePlanning.readView(),
                            PedestrianCalculationMemory.empty(), plan::advance).observation().result()));
            if (answer.isEmpty()) {
                resumeDelivery();
                return;
            }
            delivery = null;
            var planned = plan.selected.value();
            boolean admitted = answer.orElseThrow().job().filter(offer -> admit(planned, offer.job())).isPresent();
            if (!admitted) {
                declinedNeeds.add(DeliveryWorkSelection.RequestKey.of(planned));
                audit.add(Map.of("tick", now(), "need", planned.id().value(), "declined",
                        answer.orElseThrow().waitingForWorker() ? "NO_WORKER" : answer.orElseThrow().job().isEmpty() ? "NO_ROUTE_OR_SOURCE" : "CHANGED"));
            }
            published();
        });
    }

    private boolean admit(CargoDeliveryNeed planned, LogisticsJob offered) {
        var need = uncovered().stream().filter(value -> DeliveryWorkSelection.RequestKey.of(value)
                .equals(DeliveryWorkSelection.RequestKey.of(planned))).findFirst().orElse(null);
        if (need == null) return false;
        var job = DeliveryWorkSelection.forCurrentNeed(planned, need, offered).orElse(null);
        if (job == null || !DeliveryWorkSelection.sourceCurrent(job, owners.stock())) return false;
        var person = opening.person(job.actor());
        var result = LogisticsReview.review(opening.logistics, new LogisticsReview.Input(person.authority(), person.body(), owners.stock(), owners.economy(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(job), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false,
                need.materialDestination().isPresent() ? Optional.of(need) : Optional.empty(), now(), LogisticsReview.Receiving.READY, Optional.empty(), true));
        if (result.change().isEmpty()) return false;
        opening.logistics = result.change().orElseThrow().apply(opening.logistics);
        audit.add(Map.of("tick", now(), "courier", job.actor().value(), "request", job.request().value(), "phase", "ADMITTED",
                "revision", opening.logistics.revision()));
        var visit = new SettlementCourier(this, job.actor());
        if (couriers.putIfAbsent(job.actor(), visit) != null) throw new IllegalStateException("courier has two visits");
        visit.wake(visit.scope() + "/admitted");
        return true;
    }

    private StationWorkSelection.Input stationInput(SubjectId actor) {
        var household = opening.population.view();
        var busy = new TreeSet<SubjectId>();
        household.people().values().stream().flatMap(value -> value.production().stream()).filter(HouseholdProductionJob::occupiesStation)
                .forEach(value -> busy.add(value.station().id()));
        return new StationWorkSelection.Input(opening.state.geography(), household.owner(), opening.authorities.get(actor), opening.facts(actor),
                owners.stock(), opening.sources(), opening.stations(), opening.living(), household, busy, opening.arrivedSupplies(),
                opening.approachingSupplies(now()), opening.planning.apply(owners.economy(), owners.stock()));
    }

    private void selectProducer() {
        if (station != null) return;
        var household = opening.population.view();
        var candidate = owners.economy().permissions().workers(ResidentWorkKind.PRODUCTION).stream().sorted()
                .filter(id -> !declinedWorkers.contains(id) && DeliveryWorkSelection.Worker.available(opening.authorities.get(id))
                        && household.people().get(id).meal().isEmpty() && household.people().get(id).production().isEmpty())
                .findFirst();
        if (candidate.isEmpty()) return;
        var input = stationInput(candidate.orElseThrow());
        if (StationWorkSelection.offers(input).isEmpty()) return;
        station = new StationWorkSelection.Preparation(input, now());
        resumeProducer(candidate.orElseThrow());
    }

    private void resumeProducer(SubjectId actor) {
        queue.resume("production/prepare", () -> {
            turns.add(queue.dispatch());
            var plan = station;
            plan.latestInput = stationInput(actor);
            plan.latest = opening.state.geography();
            var answer = FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(plan::advance));
            if (answer.isEmpty()) {
                resumeProducer(actor);
                return;
            }
            station = null;
            var offer = answer.orElseThrow().job();
            boolean admitted = false;
            if (offer.isPresent() && DeliveryWorkSelection.Worker.available(opening.authorities.get(actor))) {
                var visit = new SettlementCraft(this, actor);
                admitted = visit.review(offer);
                if (admitted) {
                    if (producers.putIfAbsent(actor, visit) != null) throw new IllegalStateException("producer has two visits");
                    visit.wake(visit.scope() + "/admitted");
                }
            }
            if (!admitted) {
                declinedWorkers.add(actor);
                audit.add(Map.of("tick", now(), "producer", actor.value(), "declined", offer.isEmpty() ? "NO_STATION" : "CHANGED"));
            }
            published();
        });
    }

    Map<String, Long> completions() { return Collections.unmodifiableMap(completions); }

    Map<String, Object> report() {
        var out = new TreeMap<String, Object>();
        out.put("events", List.copyOf(audit));
        out.put("completions", completions());
        out.put("couriers", couriers.keySet().stream().map(SubjectId::value).toList());
        out.put("producers", producers.keySet().stream().map(SubjectId::value).toList());
        out.put("unserved", uncovered().stream().map(need -> need.id().value()).sorted().toList());
        return out;
    }
}
