package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.BatchProductionPlanning.MAX_EVENTS;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.*;

import io.farfrontier.palemirror.frontier.v3.model.supply.BatchProductionPlanning.Budget;
import io.farfrontier.palemirror.frontier.v3.model.supply.BatchProductionPlanning.Limit;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Requirement;

import java.util.*;

/** A copyable hypothetical schedule. Physical state and mutations remain with domain owners. */
final class BatchProductionSchedule {
    private record Draw(int source, long quantity, List<Trip> trips) {
        Draw(int source, long quantity) { this(source, quantity, new ArrayList<>()); }
    }
    private Map<Integer, LocalHaul.Inbound> inbound = Map.of();
    private Map<Integer, LocalHaul.Lot> stores = new HashMap<>();
    private Map<Integer, LocalHaul.Point> outputs = new HashMap<>();
    private Map<String, LocalHaul.Point> positions = new HashMap<>();
    private List<Delivery> deliveries = new ArrayList<>();

    private record Heat(String predecessor, long amount, long at) {}

    final Basis basis;
    private final Map<String, Integer> eligibleProcesses;
    private final Map<String, Long> directRecoveryDates;
    final Budget budget;
    final int variant;
    /** In explicit mode the agenda owns every discretionary producer choice. The
     * calendar still checks exact stock, scope, custody, work, wear and dates. */
    final boolean explicit;
    final boolean traceAssignments;
    record WorkerSpan(String worker, String process, long from, long until, long work, boolean haul) {}
    record ToolSpan(String item, String process, long from, long until, boolean conditional) {}
    record HaulSpan(String item, int source, String scope, String courier, LocalHaul.Point origin, LocalHaul.Point destination,
                    long quantity, long start, long pickup, long arrival) {}
    List<WorkerSpan> workerSpans = new ArrayList<>();
    List<ToolSpan> toolSpans = new ArrayList<>();
    List<HaulSpan> haulSpans = new ArrayList<>();
    record Shortfall(String item, long quantity, long deadline, Set<String> allowed, String scope, boolean fuel, boolean fresh) {}
    record Mode(String process, String fuel, String worker, String courier) {
        static final Mode DEFAULT = new Mode("", "", "", "");
    }
    Set<Shortfall> shortfalls = new LinkedHashSet<>();
    Mode mode = Mode.DEFAULT;
    Map<String, String> preferredProducers = new TreeMap<>();
    Set<String> blockedItems = new TreeSet<>();
    // Shared ONLY within one failed inquiry. These hints carry no resources or schedule
    // authority; successful nested choices must remain discoverable after branch rollback.
    Set<String> checkedProducers = new LinkedHashSet<>(), blockedWorkers = new TreeSet<>(), blockedStations = new TreeSet<>();
    List<Supply> supply = new ArrayList<>();
    // Immutable item buckets are shared by speculative copies; add replaces one bucket.
    Map<String, List<Integer>> supplyByItem = new HashMap<>();
    List<Long> remaining = new ArrayList<>();
    List<Requirement> needs = new ArrayList<>();
    List<Transfer> transfers = new ArrayList<>();
    List<Event> events = new ArrayList<>();
    List<HeatTransfer> heatFlows = new ArrayList<>();
    Map<String, Long> used = new TreeMap<>(),
            workerUsed = new TreeMap<>(),
            workerAt = new TreeMap<>(),
            processWork = new TreeMap<>(),
            machineAt = new TreeMap<>(),
            operating = new TreeMap<>();
    Map<String, Map<String, Long>> eligibilityUsed = new TreeMap<>();
    Map<String, Heat> heat = new TreeMap<>();
    Map<String, List<Absence>> occupied = new TreeMap<>();
    FiniteProductionCapacity.Budget finite;
    boolean protect;
    private record Recovery(int index, long prefix, EquipmentTimeline.Recovery quote, long availableAt, Event provider, Optional<RenewableWorkForecast.Forecast> dated) {}
    private Set<String> conditional = Set.of();
    private Map<String, Recovery> recovered = Map.of();
    private Set<String> creditedEquipmentService = Set.of();
    EquipmentTimeline equipment = new EquipmentTimeline();
    final Map<String, Long> reservations;
    Map<String, Long> rootCarry = new TreeMap<>(), rootCarryDates = new TreeMap<>();
    Set<String> producing = new HashSet<>();
    long ownedExpense, work, operatingExpense, lastRootReady, lastRootExisting;

    BatchProductionSchedule(
            Basis b,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations,
            Budget budget,
            int variant) {
        this(b, arrivals, reservations, budget, variant, false);
    }

    BatchProductionSchedule(Basis b, Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations, Budget budget, int variant, boolean explicit) {
        this(b, arrivals, reservations, budget, variant, explicit, false);
    }

    BatchProductionSchedule(Basis b, Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations, Budget budget, int variant, boolean explicit, boolean traceAssignments) {
        basis = b;
        // Worker versatility is constant across speculative branches of this basis.
        var counts = new HashMap<String, Integer>();
        for (var process : b.processes())
            for (var worker : process.labourCapacity().keySet()) counts.merge(worker, 1, Integer::sum);
        eligibleProcesses = Map.copyOf(counts);
        this.explicit = explicit;
        this.traceAssignments = traceAssignments;
        directRecoveryDates = !explicit && variant != 1 ? directRecoveryDates(b, budget) : Map.of();
        this.budget = budget;
        this.variant = variant;
        this.reservations = reservations;
        used.putAll(b.used());
        b.haul().ifPresent(haul -> workerAt.putAll(haul.busyUntil()));
        finite = new FiniteProductionCapacity.Budget(b.processes());
        b.stock().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> stock(e.getKey(), e.getValue()));
        if (b.haul().isPresent() && !b.haul().get().inbound().isEmpty()) {
            var loaded = new HashMap<Integer, LocalHaul.Inbound>();
            for (var cargo : b.haul().get().inbound()) {
                if (!b.stock().containsKey(cargo.item())) continue;
                loaded.put(supply.size(), cargo);
                add(Origin.ARRIVAL, cargo.item(), cargo.quantity(), cargo.ready(), null, null);
            }
            inbound = Map.copyOf(loaded);
        }
        arrivals.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(
                        e ->
                                e.getValue()
                                        .forEach(
                                                a ->
                                                        add(
                                                                Origin.ARRIVAL,
                                                                e.getKey(),
                                                                a.quantity(),
                                                                a.afterTicks(),
                                                                null,
                                                                null)));
        b.purchases().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(
                        e ->
                                e.getValue()
                                        .forEach(
                                                a ->
                                                        add(
                                                                Origin.PURCHASE,
                                                                e.getKey(),
                                                                a.quantity(),
                                                                a.afterTicks(),
                                                                null,
                                                                null)));
        var scopes = new TreeMap<String, ProcessStock>();
        b.local().values().forEach(l -> scopes.put(l.scope(), l));
        scopes.forEach(
                (scope, l) -> {
                    new TreeMap<>(l.inputs())
                            .forEach((item, n) -> add(Origin.LOCAL_INPUT, item, n, 0, null, scope));
                    new TreeMap<>(l.fuels())
                            .forEach((item, n) -> add(Origin.LOCAL_FUEL, item, n, 0, null, scope));
                    heat.put(scope, new Heat(null, l.heat(), 0));
                    operating.put(scope, l.operatingTicks());
                });
        new TreeMap<>(b.heat())
                .forEach((scope, n) -> heat.putIfAbsent(scope, new Heat(null, n, 0)));
        for (var p : b.processes()) {
            long prior = b.used().getOrDefault(p.id(), 0L);
            if (prior > 0) finite.consume(p, 0, prior);
            long reserve = reservations.getOrDefault(p.id(), 0L);
            if (reserve > 0
                    && !staffPrefix(
                                    p, prior, prior + reserve,
                                    p.labourTicks(prior + reserve) - p.labourTicks(prior),
                                    0,
                                    Long.MAX_VALUE)
                            .isPresent())
                throw new ProductionPlanningIncomplete(
                        ProductionPlanningIncomplete.Reason.NO_WITNESS,
                        "RESERVED_LABOUR_UNAVAILABLE");
        }
    }

    BatchProductionSchedule(BatchProductionSchedule s) {
        this(s, s.budget);
    }

    BatchProductionSchedule(BatchProductionSchedule s, Budget budget) {
        basis = s.basis;
        eligibleProcesses = s.eligibleProcesses;
        directRecoveryDates = s.directRecoveryDates;
        protect = s.protect;
        budget.copyWork(s.supply.size() + s.events.size() + s.needs.size() + s.transfers.size() + s.supplyByItem.size());
        supplyByItem = new HashMap<>(s.supplyByItem);
        preferredProducers = new TreeMap<>(s.preferredProducers);
        blockedItems = s.blockedItems;
        checkedProducers = s.checkedProducers;
        blockedWorkers = s.blockedWorkers;
        blockedStations = s.blockedStations;
        this.budget = budget;
        variant = s.variant;
        explicit = s.explicit;
        traceAssignments = s.traceAssignments;
        if (traceAssignments) {
            budget.copyWork(s.workerSpans.size() + s.toolSpans.size() + s.haulSpans.size());
            workerSpans = new ArrayList<>(s.workerSpans);
            toolSpans = new ArrayList<>(s.toolSpans);
            haulSpans = new ArrayList<>(s.haulSpans);
        }
        shortfalls = s.shortfalls;
        mode = s.mode;
        reservations = s.reservations;
        supply = new ArrayList<>(s.supply);
        remaining = new ArrayList<>(s.remaining);
        needs = new ArrayList<>(s.needs);
        transfers = new ArrayList<>(s.transfers);
        events = new ArrayList<>(s.events);
        heatFlows = new ArrayList<>(s.heatFlows);
        used = new TreeMap<>(s.used);
        workerUsed = new TreeMap<>(s.workerUsed);
        inbound = s.inbound;
        stores = s.stores; // completed during capture
        budget.copyWork(s.outputs.size() + s.positions.size() + s.deliveries.size());
        outputs = new HashMap<>(s.outputs);
        positions = new HashMap<>(s.positions);
        deliveries = new ArrayList<>(s.deliveries);
        workerAt = new TreeMap<>(s.workerAt);
        processWork = new TreeMap<>(s.processWork);
        machineAt = new TreeMap<>(s.machineAt);
        operating = new TreeMap<>(s.operating);
        s.eligibilityUsed.forEach((id, v) -> eligibilityUsed.put(id, new TreeMap<>(v)));
        heat = new TreeMap<>(s.heat);
        s.occupied.forEach((k, v) -> occupied.put(k, new ArrayList<>(v)));
        finite = new FiniteProductionCapacity.Budget(s.finite);
        equipment = new EquipmentTimeline(s.equipment);
        recovered = s.recovered;
        creditedEquipmentService = s.creditedEquipmentService;
        conditional = s.conditional;
        ownedExpense = s.ownedExpense;
        work = s.work;
        operatingExpense = s.operatingExpense;
        lastRootReady = s.lastRootReady;
        lastRootExisting = s.lastRootExisting;
        rootCarry = new TreeMap<>(s.rootCarry);
        rootCarryDates = new TreeMap<>(s.rootCarryDates);
        producing = new HashSet<>(s.producing);
    }

    void copy(BatchProductionSchedule s) {
        preferredProducers = s.preferredProducers;
        blockedItems = s.blockedItems;
        checkedProducers = s.checkedProducers;
        blockedWorkers = s.blockedWorkers;
        blockedStations = s.blockedStations;
        supply = s.supply;
        supplyByItem = s.supplyByItem;
        remaining = s.remaining;
        needs = s.needs;
        transfers = s.transfers;
        events = s.events;
        heatFlows = s.heatFlows;
        used = s.used;
        workerUsed = s.workerUsed;
        outputs = s.outputs;
        positions = s.positions;
        workerSpans = s.workerSpans;
        toolSpans = s.toolSpans;
        haulSpans = s.haulSpans;
        deliveries = s.deliveries;
        workerAt = s.workerAt;
        processWork = s.processWork;
        machineAt = s.machineAt;
        operating = s.operating;
        eligibilityUsed = s.eligibilityUsed;
        heat = s.heat;
        occupied = s.occupied;
        finite = s.finite;
        equipment = s.equipment;
        recovered = s.recovered;
        creditedEquipmentService = s.creditedEquipmentService;
        conditional = s.conditional;
        ownedExpense = s.ownedExpense;
        work = s.work;
        operatingExpense = s.operatingExpense;
        lastRootReady = s.lastRootReady;
        lastRootExisting = s.lastRootExisting;
        rootCarry = s.rootCarry;
        rootCarryDates = s.rootCarryDates;
        producing = s.producing;
    }

    private void stock(String item, long amount) {
        if (basis.haul().isPresent()) {
            for (var lot : basis.haul().get().stores().getOrDefault(item, List.of())) {
                if (amount == 0) break;
                long n = Math.min(amount, lot.quantity());
                stores.put(supply.size(), lot);
                add(Origin.STOCK, item, n, 0, null, null);
                amount -= n;
            }
        }
        // Unknown custody still counts for valuation and consumption, never for a dated station input.
        add(Origin.STOCK, item, amount, 0, null, null);
    }

    private LocalHaul.Point source(LocalHaul haul, int index) {
        var lot = supply.get(index);
        return switch (lot.origin()) {
            case STOCK -> stores.containsKey(index) ? stores.get(index).point() : null;
            case PRODUCTION -> outputs.get(index);
            case PURCHASE, ARRIVAL -> haul.depot();
            case LOCAL_INPUT, LOCAL_FUEL -> haul.stations().get(lot.scope().orElseThrow());
        };
    }

    private record Trip(int source, String scope, String courier, long quantity, long start, long pickup, long arrival) {}
    private record Delivery(Transfer transfer, List<Trip> trips) {}

    private Trip earliest(int index, String scope, long quantity, long latest) {
        var haul = basis.haul().orElseThrow();
        var to = haul.stations().get(scope);
        var from = source(haul, index);
        var lot = supply.get(index);
        int capacity = haul.loads().getOrDefault(lot.item(), 0);
        if (to == null || from == null || capacity == 0) return null;
        Trip best = null;
        // Charge a bounded pass over scalar lower bounds, then one full check for
        // each courier that can still improve the best known arrival.
        budget.copyWork(haul.couriers().size());
        Collection<Map.Entry<String, LocalHaul.Courier>> candidates = haul.couriers().entrySet();
        if (explicit && !mode.courier().isBlank()) {
            var ranked = new ArrayList<>(candidates);
            ranked.sort(Comparator.comparing(entry -> !entry.getKey().equals(mode.courier())));
            candidates = ranked;
        }
        for (var entry : candidates) {
            String worker = entry.getKey();
            var courier = entry.getValue();
            long free = Math.max(workerReady(worker, ""), courier.freeAt());
            long cap = Math.min(courier.budget(), basis.labour().getOrDefault(worker, Long.MAX_VALUE))
                    - workerUsed.getOrDefault(worker, 0L);
            long walk = courier.travel(positions.getOrDefault(worker, courier.position()), from);
            long loaded = courier.travel(from, to);
            if (free >= latest || walk > latest - free || loaded > latest - free - walk - 2) continue;
            long start = Math.max(free, lot.availableAt() - walk);
            long duration = walk + loaded + 2;
            if (duration > cap || start > latest - duration || best != null && start + duration >= best.arrival()) continue;
            budget.step();
            var dates = basis.absences().getOrDefault(worker, List.of());
            var absent = dates.size() < 2 ? dates : LabourCalendar.union(dates);
            for (var absence : absent) {
                budget.step();
                if (absence.from() >= start + duration) break;
                start = Math.max(start, absence.until());
            }
            if (start <= latest - duration && (best == null || start + duration < best.arrival())) {
                best = new Trip(index, scope, worker, Math.min(quantity, capacity), start, start + walk, start + duration);
                if (explicit && worker.equals(mode.courier())) return best;
            }
        }
        return best;
    }

    private long deliver(List<Draw> draws, String scope, long latest) {
        if (scope == null || basis.haul().isEmpty()) return date(draws);
        long ready = date(draws);
        for (var draw : draws) {
            if (supply.get(draw.source()).scope().isPresent() || inbound.containsKey(draw.source())) continue;
            long left = draw.quantity();
            while (left > 0) {
                var trip = earliest(draw.source(), scope, left, latest);
                if (trip == null) return -1;
                draw.trips().add(trip);
                long cost = trip.arrival() - trip.start();
                workerAt.put(trip.courier(), trip.arrival());
                positions.put(trip.courier(), basis.haul().get().stations().get(scope));
                workerUsed.merge(trip.courier(), cost, Math::addExact);
                if (traceAssignments) {
                    workerSpans.add(new WorkerSpan(trip.courier(), "", trip.start(), trip.arrival(), cost, true));
                    var haul = basis.haul().orElseThrow();
                    haulSpans.add(new HaulSpan(supply.get(trip.source()).item(), trip.source(), scope, trip.courier(),
                            source(haul, trip.source()), haul.stations().get(scope), trip.quantity(), trip.start(), trip.pickup(), trip.arrival()));
                }
                work = Math.addExact(work, cost);
                left -= trip.quantity();
                ready = Math.max(ready, trip.arrival());
            }
        }
        return ready;
    }

    private long workerReady(String worker, String process) {
        long ready = workerAt.getOrDefault(worker, 0L);
        var occupation = basis.haul().map(haul -> haul.sourceOccupations().get(worker)).orElse(null);
        if (occupation != null && !occupation.process().equals(process)) ready = Math.max(ready, occupation.availableAt());
        return ready;
    }

    private long stationReady(SupplyPlanner.Process process, long start) {
        if (basis.haul().isEmpty() || process.labourCapacity().isEmpty()) return start;
        long earliest = Long.MAX_VALUE;
        var spent = eligibilityUsed.getOrDefault(process.id(), Map.of());
        for (var e : process.labourCapacity().entrySet()) {
            String id = e.getKey();
            if (spent.getOrDefault(id, 0L) < e.getValue() && workerUsed.getOrDefault(id, 0L) < basis.labour().getOrDefault(id, 0L))
            {
                long ready = Math.max(start, workerReady(id, process.id()));
                for (var absence : LabourCalendar.union(basis.absences().getOrDefault(id, List.of()))) {
                    if (absence.from() > ready) break;
                    ready = Math.max(ready, absence.until());
                }
                earliest = Math.min(earliest, ready);
            }
        }
        return earliest == Long.MAX_VALUE ? start : Math.max(start, earliest);
    }

    void add(Origin origin, String item, long n, long at, String event, String scope) {
        if (n == 0) return;
        if (supply.size() >= 32768) throw new Limit();
        supply.add(
                new Supply(
                        origin,
                        item,
                        n,
                        at,
                        Optional.ofNullable(event),
                        Optional.ofNullable(scope)));
        remaining.add(n);
        budget.step();
        var bucket = new ArrayList<>(supplyByItem.getOrDefault(item, List.of()));
        budget.copyWork(bucket.size());
        bucket.add(supply.size() - 1);
        // The map belongs to this Schedule; only immutable buckets are shared. Building
        // N distinct items is linear, rather than copying every foreign bucket N times.
        supplyByItem.put(item, List.copyOf(bucket));
    }

    boolean root(Goal goal, long quantity) {
        protect = goal.purpose() == Purpose.PROTECTED;
        long serviceAt = 0;
        var newlyCredited = new HashSet<String>();
        // One installed tool can discharge its equipment service goal once.
        // It is not another stock lot or a second material transfer.
        if (goal.purpose() == Purpose.EQUIPMENT_SERVICE && !recovered.isEmpty()) {
            for (var entry : new TreeMap<>(recovered).entrySet()) {
                if (creditedEquipmentService.contains(entry.getKey())) continue;
                var provider = entry.getValue().provider();
                if (quantity > 0 && goal.item().equals(provider.product()) && goal.allowed().contains(provider.process())
                        && provider.releasedAt() <= goal.deadline()) {
                    quantity--;
                    serviceAt = Math.max(serviceAt, provider.releasedAt());
                    newlyCredited.add(entry.getKey());
                }
            }
        }
        // Previously produced surplus is eligible by exact event identity, never as fresh
        // capacity.
        Set<String> allowed = goal.allowed();
        rootCarry = new TreeMap<>();
        rootCarryDates = new TreeMap<>();
        goal.carry()
                .forEach(
                        c -> {
                            rootCarry.put(c.event(), c.quantity());
                            rootCarryDates.put(c.event(), c.releasedBy());
                        });
        if (!explicit && variant % 2 == 1)
            for (var p : basis.processes())
                if (allowed.contains(p.id())
                        && p.product().equals(goal.item())
                        && p.inputs().containsKey(goal.item())) {
                    while (available(goal.item(), goal.deadline()) < quantity) {
                        var trial = new BatchProductionSchedule(this);
                        if (!trial.produce(p, 1, goal.deadline(), Set.of(goal.item()))) break;
                        copy(trial);
                    }
                }
        var draws =
                supply(
                        goal.item(),
                        quantity,
                        goal.deadline(),
                        Set.of(),
                        allowed,
                        null,
                        false,
                        goal.fresh());
        if (draws == null) return false;
        if (!newlyCredited.isEmpty()) {
            var credited = new HashSet<>(creditedEquipmentService);
            credited.addAll(newlyCredited);
            creditedEquipmentService = Set.copyOf(credited);
        }
        rootCarry.clear();
        rootCarryDates.clear();
        lastRootReady = Math.max(serviceAt, date(draws));
        lastRootExisting =
                draws.stream()
                        .filter(d -> supply.get(d.source()).origin() == Origin.STOCK)
                        .mapToLong(Draw::quantity)
                        .sum();
        require(Use.CONSUMER, goal.item(), draws, lastRootReady, null, null);
        return true;
    }

    long available(String item, long deadline) {
        long n = 0;
        for (int i : supplyByItem.getOrDefault(item, List.of()))
            if (!inbound.containsKey(i) && supply.get(i).scope().isEmpty()
                    && supply.get(i).availableAt() <= deadline) n += remaining.get(i);
        return n;
    }

    long date(List<Draw> draws) {
        return draws.stream().mapToLong(d -> supply.get(d.source()).availableAt()).max().orElse(0);
    }

    List<Draw> take(
            String item,
            long wanted,
            long deadline,
            Set<String> allowed,
            String scope,
            boolean fuel,
            boolean fresh) {
        var result = new ArrayList<Draw>();
        var ids = new ArrayList<>(supplyByItem.getOrDefault(item, List.of()));
        budget.copyWork(ids.size());
        var dates = new HashMap<Integer, Long>();
        if (scope != null && basis.haul().isPresent() && ids.size() > 1) {
            for (int i : ids) {
                if (remaining.get(i) == 0 || supply.get(i).scope().isPresent() || inbound.containsKey(i)) continue;
                var trip = earliest(i, scope, remaining.get(i), deadline);
                dates.put(i, trip == null ? Long.MAX_VALUE : trip.arrival());
            }
            ids.removeIf(i -> dates.getOrDefault(i, 0L) == Long.MAX_VALUE);
        }
        ids.sort(
                Comparator.<Integer>comparingInt(i -> supply.get(i).scope().isPresent() ? 0 : 1)
                        .thenComparingLong(i -> dates.getOrDefault(i, supply.get(i).availableAt()))
                        .thenComparingInt(i -> i));
        for (int i : ids) {
            budget.step();
            var s = supply.get(i);
            if (!s.item().equals(item) || s.availableAt() > deadline || remaining.get(i) == 0)
                continue;
            if (s.scope().isPresent()
                    && (!s.scope().equals(Optional.ofNullable(scope))
                            || (s.origin() == Origin.LOCAL_FUEL) != fuel)) continue;
            if (explicit && protect && s.event().filter(conditional::contains).isPresent()) continue;
            var load = inbound.get(i);
            if (load != null && (!load.scope().equals(scope) || load.fuel() != fuel)) continue;
            long carryLimit = Long.MAX_VALUE;
            if (allowed != null
                    && s.origin() == Origin.PRODUCTION
                    && !allowed.contains(
                            events.stream()
                                    .filter(e -> e.id().equals(s.event().orElseThrow()))
                                    .findFirst()
                                    .orElseThrow()
                                    .process())) {
                carryLimit = rootCarry.getOrDefault(s.event().orElseThrow(), 0L);
                if (carryLimit == 0
                        || s.availableAt()
                                > rootCarryDates.getOrDefault(s.event().orElseThrow(), -1L))
                    continue;
            }
            if (fresh && s.origin() != Origin.PRODUCTION) continue;
            long n = Math.min(carryLimit, Math.min(wanted, remaining.get(i)));
            if (carryLimit != Long.MAX_VALUE)
                rootCarry.put(s.event().orElseThrow(), carryLimit - n);
            remaining.set(i, remaining.get(i) - n);
            result.add(new Draw(i, n));
            wanted -= n;
            if (wanted == 0) break;
        }
        return result;
    }

    List<Draw> supply(
            String item,
            long quantity,
            long deadline,
            Set<String> ancestors,
            Set<String> allowed,
            String scope,
            boolean fuel,
            boolean fresh) {
        budget.step();
        if (quantity == 0) return new ArrayList<>();
        if (deadline < 0) return null;
        var draws = take(item, quantity, deadline, allowed, scope, fuel, fresh);
        long missing = quantity - draws.stream().mapToLong(Draw::quantity).sum();
        if (missing == 0) return draws;
        if (explicit) {
            shortfalls.add(new Shortfall(item, missing, deadline, allowed == null ? null : Set.copyOf(allowed), scope, fuel, fresh));
            blockedItems.add(item);
            return null;
        }
        if (ancestors.contains(item) || ancestors.size() >= 64) return null;
        var chain = new HashSet<>(ancestors);
        chain.add(item);
        var producers =
                basis.processes().stream()
                        .filter(
                                p ->
                                        p.product().equals(item)
                                                && (allowed == null || allowed.contains(p.id())))
                        // Recovery is forbidden while proving the protected prefix. A
                        // source that has no owned tool can only enter through recovery.
                        // Leave the finite work budget for admissible material paths.
                        .filter(p -> !protect || p.finite().flatMap(FiniteProductionCapacity::equipment)
                                .filter(EquipmentTimeline.Use::requiresDelivery).isEmpty())
                        .sorted(
                                Comparator.<SupplyPlanner.Process>comparingInt(
                                                p -> p.finite().flatMap(FiniteProductionCapacity::equipment)
                                                        .filter(EquipmentTimeline.Use::requiresDelivery).isPresent() ? 1 : 0)
                                        .thenComparingInt(p ->
                                                        p.id().equals(preferredProducers.get(item))
                                                                ? 0
                                                                : 1)
                                        .thenComparingLong(this::recoveryFirstRelease)
                                        .thenComparingLong(p -> variant % 2 == 1 ? inputCost(p) : p.completionTicks(1))
                                        .thenComparingLong(this::firstRelease)
                                        .thenComparingLong(this::localMissing)
                                        .thenComparing(SupplyPlanner.Process::id))
                        .toList();
        // The first two variants keep whole runs. In the later variants
        // split once at an operation boundary, then charge the same worker,
        // courier and material calendars to the second station.
        boolean split = variant >= 2 && producers.size() >= 2 && missing > 1
                && parallelStations(producers.getFirst(), producers.get(1));
        for (var p : producers) {
            boolean divide = split && p == producers.getFirst();
            while (missing > 0) {
                long prior = used.getOrDefault(p.id(), 0L),
                        max =
                                Math.min(
                                        Math.ceilDiv(missing, p.outputPerBatch()),
                                        p.recipesAvailableBy(deadline) - prior);
                if (max <= 0) break;
                if (divide) {
                    long group = p.recipesPerOperation();
                    long half = Math.ceilDiv(max, 2);
                    max = Math.min(max, Math.ceilDiv(half, group) * group);
                }
                long low = 0;
                BatchProductionSchedule chosen = null;
                var batchSizes = BatchQuantityProbes.fullFirst(max, p.recipesPerOperation());
                for (long n : batchSizes) {
                    if (n <= low) continue;
                    var trial = new BatchProductionSchedule(this);
                    if (trial.produce(p, n, deadline, chain)) {
                        low = n;
                        chosen = trial;
                        if (low == max) break;
                    }
                }
                if (low < max && max > batchSizes.size()) budget.sampleTruncated = true;
                if (low == 0 || chosen == null) break;
                copy(chosen);
                var more = take(item, missing, deadline, allowed, scope, fuel, fresh);
                draws.addAll(more);
                missing -= more.stream().mapToLong(Draw::quantity).sum();
                if (missing == 0) return draws;
                if (divide) break;
            }
        }
        blockedItems.add(item);
        return null;
    }

    private boolean parallelStations(SupplyPlanner.Process first, SupplyPlanner.Process second) {
        var a = basis.local().get(first.id());
        var b = basis.local().get(second.id());
        return a != null && b != null && !a.scope().equals(b.scope());
    }

    /** Date-oriented comparison starts from a directly provisionable recovery path.
     * A nominal field release omits the prerequisite tool entirely. This hint
     * only orders candidates; the same joint scheduler must still prove the
     * delivery, work, wear, station and consumer deadlines. One cost-oriented
     * variant retains the established ordering, including indirect recovery. */
    private static Map<String, Long> directRecoveryDates(Basis basis, Budget budget) {
        var products = new HashSet<String>();
        for (var process : basis.processes()) process.finite().flatMap(FiniteProductionCapacity::equipment)
                .filter(EquipmentTimeline.Use::requiresDelivery).ifPresent(use -> {
                    budget.copyWork(use.options().size());
                    use.options().forEach(option -> products.add(option.product()));
                });
        if (products.isEmpty()) return Map.of();
        budget.copyWork(basis.processes().size());
        var dates = directlyProvisionedDates(basis, products);
        var first = new HashMap<String, Long>();
        for (var process : basis.processes()) process.finite().flatMap(FiniteProductionCapacity::equipment)
                .filter(EquipmentTimeline.Use::requiresDelivery).ifPresent(use -> {
                    budget.copyWork(use.options().size());
                    long earliest = Long.MAX_VALUE;
                    for (var option : use.options()) {
                        long ready = dates.getOrDefault(option.product(), Long.MAX_VALUE);
                        if (ready == Long.MAX_VALUE) continue;
                        earliest = Math.min(earliest, Math.addExact(ready, option.delivery()));
                    }
                    first.put(process.id(), earliest == Long.MAX_VALUE ? earliest : Math.addExact(earliest, process.completionTicks(1)));
                });
        return Map.copyOf(first);
    }

    /** A direct stock-backed source is an ordering hint, never admission. */
    static Map<String, Long> directlyProvisionedDates(Basis basis, Set<String> products) {
        var dates = new HashMap<String, Long>();
        for (var process : basis.processes()) {
            if (!products.contains(process.product()) || process.maximumBatches() < 1) continue;
            var local = basis.local().get(process.id());
            long heat = local == null ? process.availableFuelTicks() : local.heat();
            if (heat < process.burnTicksPerBatch()) continue;
            if (!process.inputs().entrySet().stream().allMatch(input -> input.getValue() <= basis.stock().getOrDefault(input.getKey(), 0L)
                    + (local == null ? 0 : local.inputs().getOrDefault(input.getKey(), 0L)))) continue;
            dates.merge(process.product(), process.completionTicks(1), Math::min);
        }
        return Map.copyOf(dates);
    }

    private long recoveryFirstRelease(SupplyPlanner.Process process) {
        return directRecoveryDates.getOrDefault(process.id(), 0L);
    }

    private long firstRelease(SupplyPlanner.Process process) {
        var local = basis.local().get(process.id());
        if (local == null) return process.completionTicks(1);
        long duration = process.completionTicks(1);
        long start = slot(local.scope(), stationReady(process, 0), duration);
        return start > Long.MAX_VALUE - duration ? Long.MAX_VALUE : start + duration;
    }

    private long inputCost(SupplyPlanner.Process p) {
        long inputs = p.inputs().entrySet().stream().mapToLong(e ->
                e.getValue() * basis.prices().getOrDefault(e.getKey(), 0L)).sum();
        return inputs / p.outputPerBatch();
    }

    long localMissing(SupplyPlanner.Process p) {
        var local = basis.local().get(p.id());
        if (local == null) return p.inputs().values().stream().mapToLong(Integer::longValue).sum();
        return p.inputs().entrySet().stream()
                .mapToLong(
                        e ->
                                Math.max(
                                        0,
                                        e.getValue() - local.inputs().getOrDefault(e.getKey(), 0L)))
                .sum();
    }

    void require(Use use, String item, List<Draw> draws, long at, String event, String scope) {
        if (draws.isEmpty()) return;
        int id = needs.size();
        needs.add(
                new Requirement(
                        use,
                        item,
                        draws.stream().mapToLong(Draw::quantity).sum(),
                        at,
                        Optional.ofNullable(event),
                        Optional.ofNullable(scope)));
        for (var d : draws) {
            transfers.add(new Transfer(d.source(), id, d.quantity()));
            var s = supply.get(d.source());
            var loaded = inbound.get(d.source());
            if (loaded != null && (!loaded.scope().equals(scope) || loaded.fuel() != (use == Use.FUEL) || loaded.ready() > at))
                throw new IllegalStateException("misdirected loaded transfer");
            if (loaded == null && basis.haul().isPresent() && scope != null && s.scope().isEmpty()) {
                if (d.trips().stream().mapToLong(Trip::quantity).sum() != d.quantity()
                        || d.trips().stream().anyMatch(t -> t.source() != d.source() || !t.scope().equals(scope)
                            || t.pickup() < s.availableAt() || t.arrival() > at))
                    throw new IllegalStateException("unbacked local transfer");
                deliveries.add(new Delivery(transfers.getLast(), List.copyOf(d.trips())));
            }
            if (use != Use.CONSUMER
                    && s.origin() != Origin.PRODUCTION
                    && s.origin() != Origin.PURCHASE)
                ownedExpense =
                        Math.addExact(
                                ownedExpense,
                                Math.multiplyExact(
                                        d.quantity(), basis.prices().getOrDefault(item, 0L)));
        }
    }

    boolean produce(SupplyPlanner.Process p, long batches, long deadline, Set<String> ancestors) {
        if (!producing.add(p.id())) return false;
        try {
            boolean feasible = produceBatch(p, batches, deadline, ancestors);
            if (feasible) checkedProducers.add(p.id());
            return feasible;
        } finally {
            producing.remove(p.id());
        }
    }

    boolean produceBatch(
            SupplyPlanner.Process p, long batches, long deadline, Set<String> ancestors) {
        budget.step();
        if (events.size() >= MAX_EVENTS) throw new Limit();
        long prior = used.getOrDefault(p.id(), 0L), total = prior + batches;
        if (total > p.recipesAvailableBy(deadline)) return false;
        if (recovered.containsKey(p.id()) || p.finite().flatMap(FiniteProductionCapacity::equipment)
                .filter(EquipmentTimeline.Use::requiresDelivery).isPresent() || !finite.permits(p, prior, batches))
            return recover(p, prior, batches, deadline, ancestors);
        return schedule(p, prior, batches, deadline, ancestors, null, Map.of());
    }

    private boolean recover(SupplyPlanner.Process p, long prior, long batches, long deadline, Set<String> ancestors) {
        var use = p.finite().flatMap(FiniteProductionCapacity::equipment).orElse(null);
        if (use == null || protect) return false;
        var previous = recovered.get(p.id());
        if (previous != null)
            return schedule(p, prior, batches, deadline, ancestors, previous, Map.of());
        if (use.options().isEmpty() || !p.inputs().isEmpty() || p.burnTicksPerBatch() != 0
                || p.labourCapacity().isEmpty() || basis.local().containsKey(p.id())) return false;
        long physical = use.requiresDelivery() ? 0 : finite.maximum(p, prior, batches);
        budget.copyWork(Long.SIZE - Long.numberOfLeadingZeros(batches));
        if (physical > 0 && !produceBatch(p, physical, deadline, ancestors)) return false;
        long prefix = prior + physical;
        var curves = p.finite().orElseThrow().requirements();
        var ids = use.items().stream().map(EquipmentTimeline.Item::id).collect(java.util.stream.Collectors.toSet());
        for (int index = 0; index < curves.size(); index++) {
            var curve = curves.get(index);
            if (use.requiresDelivery() ? index != 0 : !ids.containsAll(curve.available().keySet())) continue;
            long wear = curve.required(prior + batches) - curve.required(prefix);
            for (var option : use.options()) {
                budget.step();
                if (wear <= 0 || wear > option.wear() || option.delivery() > deadline) continue;
                var trial = new BatchProductionSchedule(this);
                // A fresh event is mandatory, even if the stock view includes
                // the very tool whose remaining wear the prefix just spent.
                var draws = trial.supply(option.product(), 1, deadline - option.delivery(),
                        ancestors, null, null, false, true);
                if (draws == null) continue;
                long date = Math.addExact(trial.date(draws), option.delivery());
                var event = trial.supply.get(draws.getFirst().source()).event().orElseThrow();
                var provider = trial.events.stream().filter(e -> e.id().equals(event)).findFirst().orElseThrow();
                Optional<RenewableWorkForecast.Forecast> dated = Optional.empty();
                if (use.partition().isPresent()) {
                    var split = use.partition().get();
                    if (basis.labourCalendar().isEmpty() || date >= split.horizon()) continue;
                    var calendar = basis.labourCalendar().get();
                    budget.copyWork(split.sources().size());
                    long available = Math.max(date, trial.workerReady(p.labourCapacity().keySet().iterator().next(), p.id()));
                    var quote = RenewableWorkForecast.delayed(split, calendar, available, budget);
                    budget.copyWork(quote.wear().size());
                    dated = Optional.of(quote);
                }
                var recovery = new Recovery(index, prefix, option, date, provider, dated);
                if (!trial.schedule(p, prefix, batches - physical, deadline, ancestors, recovery,
                        Map.of(option.product(), draws))) continue;
                var next = new HashMap<>(trial.recovered);
                next.put(p.id(), recovery);
                trial.recovered = Map.copyOf(next);
                copy(trial);
                return true;
            }
        }
        return false;
    }

    private boolean schedule(SupplyPlanner.Process p, long prior, long batches, long deadline, Set<String> ancestors,
            Recovery recovery, Map<String, List<Draw>> equipmentInputs) {
        if (events.size() >= MAX_EVENTS) throw new Limit();
        long total = prior + batches;
        if (recovery != null) {
            var curve = p.finite().orElseThrow().requirements().get(recovery.index());
            if (curve.required(total) - curve.required(recovery.prefix()) > recovery.quote().wear()) return false;
        }
        if (events.stream()
                                .filter(e -> e.product().equals(p.product()))
                                .mapToLong(Event::output)
                                .sum()
                        + batches * p.outputPerBatch()
                > basis.serviceCaps().getOrDefault(p.product(), Long.MAX_VALUE)) return false;
        if (extendGroup(p, batches, deadline, ancestors)) return true;
        var local = basis.local().get(p.id());
        String scope = local == null ? null : local.scope(),
                heatKey = scope == null ? p.id() : scope;
        // Owner-dated waves already include biological/travel waiting. Charge active
        // processing once and retain the owner's cumulative release as a floor.
        long duration =
                p.releases().isEmpty()
                        ? Math.addExact(
                                p.firstOutputDelayTicks(),
                                Math.multiplyExact(
                                        Math.ceilDiv(batches, p.recipesPerOperation()) - 1,
                                        p.operationTicks()))
                        : Math.multiplyExact(
                                Math.ceilDiv(batches, p.recipesPerOperation()), p.operationTicks());
        // The source owner can report a paid cut awaiting its physical effect at tick zero.
        // Its nominal period describes subsequent work. Wear and custody are still checked.
        if (local == null && p.inputs().isEmpty() && p.burnTicksPerBatch() == 0
                && !p.releases().isEmpty() && !p.labourLimits().isEmpty()
                && p.completionTicks(total) == 0 && p.labourTicks(total) == 0) duration = 0;
        // Shift the owner's dated remainder, including renewal and travel,
        // behind delivery. Do not make an immature crop immediately available.
        if (recovery != null)
            duration = Math.max(duration, p.completionTicks(total) - (prior == 0 ? 0 : p.completionTicks(prior)));
        if (recovery != null && recovery.dated().isPresent()) {
            var actual = recovery.dated().get();
            var release = actual.releases().stream().filter(value -> value.recipes() >= total).findFirst();
            if (release.isEmpty() || FiniteProductionCapacity.required(actual.wear(), total) > recovery.quote().wear()) return false;
            duration = Math.max(0, release.get().afterTicks() - Math.max(recovery.availableAt(), machineAt.getOrDefault(p.id(), 0L)));
        }
        long latest = deadline == Long.MAX_VALUE ? Long.MAX_VALUE : deadline - duration;
        if (latest < 0) return false;
        long start = recovery == null ? 0 : Math.max(recovery.availableAt(), machineAt.getOrDefault(p.id(), 0L));
        if (local != null)
            for (var before : local.predecessors()) {
                if (before.equals(p.id())) continue;
                var predecessor =
                        basis.processes().stream()
                                .filter(v -> v.id().equals(before))
                                .findFirst()
                                .orElseThrow();
                long left = predecessor.maximumBatches() - used.getOrDefault(before, 0L);
                if (left > 0 && !produce(predecessor, left, latest, ancestors)) return false;
                start = Math.max(start, machineAt.getOrDefault(before, 0L));
            }
        var inputs = new TreeMap<String, List<Draw>>(equipmentInputs);
        for (var e : new TreeMap<>(p.inputs()).entrySet()) {
            var draws =
                    supply(
                            e.getKey(),
                            Math.multiplyExact(batches, e.getValue()),
                            latest,
                            ancestors,
                            null,
                            scope,
                            false,
                            false);
            if (draws == null) return false;
            inputs.put(e.getKey(), draws);
            start = Math.max(start, date(draws));
        }
        boolean dependent = recovery != null;
        if (!conditional.isEmpty() && recovery == null) {
            long executable = batches;
            for (var input : inputs.entrySet()) {
                long physical = 0;
                for (var draw : input.getValue()) {
                    if (supply.get(draw.source()).event().filter(conditional::contains).isPresent()) break;
                    physical += draw.quantity();
                }
                executable = Math.min(executable, physical / p.inputs().get(input.getKey()));
            }
            // Preserve the independent bakery prefix. Put back only the
            // uncommitted draws, then date and charge both operations separately.
            if (executable > 0 && executable < batches) {
                for (var draws : inputs.values()) for (var draw : draws)
                    remaining.set(draw.source(), Math.addExact(remaining.get(draw.source()), draw.quantity()));
                return produceBatch(p, executable, deadline, ancestors)
                        && produceBatch(p, batches - executable, deadline, ancestors);
            }
            dependent = executable == 0;
        }
        if (scope != null) {
            for (var draws : inputs.values()) {
                long arrival = deliver(draws, scope, latest);
                if (arrival < 0) return false;
                start = Math.max(arrival, start);
            }
            start = stationReady(p, start);
            if (start > latest) return false;
        }
        if (p.burnTicksPerBatch() > 0)
            start = Math.max(start, heat.getOrDefault(heatKey, new Heat(null, 0, 0)).at());
        var use = p.finite().flatMap(FiniteProductionCapacity::equipment);
        if (recovery != null) use = Optional.empty();
        if (use.isPresent()) {
            budget.copyWork(use.get().items().size());
            start = equipment.earliest(use.get(), start);
            if (start == Long.MAX_VALUE || start > latest) return false;
        }
        start = slot(heatKey, start, duration);
        var oldHeat = heat.getOrDefault(heatKey, new Heat(null, p.availableFuelTicks(), 0));
        long
                usable =
                        (start < oldHeat.at()
                                ? 0
                                : Math.max(0, oldHeat.amount() - (start - oldHeat.at()))),
                needed = Math.multiplyExact(batches, p.burnTicksPerBatch());
        var fuels = new TreeMap<String, List<Draw>>();
        long freshHeat = 0;
        var choices = new ArrayList<>(p.fuels().entrySet());
        if (explicit && mode.process().equals(p.id()) && !mode.fuel().isBlank())
            choices.removeIf(choice -> !choice.getKey().equals(mode.fuel()));
        choices.sort(
                Comparator.<Map.Entry<String, Long>>comparingDouble(
                                e ->
                                        (double) basis.prices().getOrDefault(e.getKey(), 0L)
                                                / e.getValue())
                        .thenComparing(Map.Entry::getKey));
        if (!choices.isEmpty()) Collections.rotate(choices, -variant % choices.size());
        if (usable < needed && scope != null) {
            for (var f : choices) {
                long want = Math.ceilDiv(Math.max(0, needed - usable - freshHeat), f.getValue());
                var localDraws = new ArrayList<Draw>();
                for (int i : supplyByItem.getOrDefault(f.getKey(), List.of())) {
                    if (want == 0) break;
                    budget.step();
                    var a = supply.get(i);
                    if (a.origin() != Origin.LOCAL_FUEL
                            || !a.scope().equals(Optional.of(scope))
                            || !a.item().equals(f.getKey())) continue;
                    long n = Math.min(want, remaining.get(i));
                    if (n > 0) {
                        remaining.set(i, remaining.get(i) - n);
                        localDraws.add(new Draw(i, n));
                        want -= n;
                        freshHeat += n * f.getValue();
                    }
                }
                if (!localDraws.isEmpty()) fuels.put(f.getKey(), localDraws);
            }
        }
        while (usable + freshHeat < needed && scope != null) {
            boolean found = false;
            for (var f : choices) {
                // A courier at the port can wait for ignition to free the slot
                // when even one recipe needs a top-up (StationSupplyPlanning).
                // A larger run must instead split at the local fuel boundary.
                if (!fuels.isEmpty() && !fuels.containsKey(f.getKey())
                        && (batches > 1 || fuels.size() > 1)) continue;
                var trial = new BatchProductionSchedule(this);
                long n = Math.ceilDiv(needed - usable - freshHeat, f.getValue());
                var draws =
                        trial.supply(f.getKey(), n, latest, ancestors, null, scope, true, false);
                if (draws == null) continue;
                long arrival = trial.deliver(draws, scope, latest);
                if (arrival < 0) continue;
                long next = trial.slot(heatKey, trial.stationReady(p, Math.max(start, arrival)), duration);
                if (next > latest) continue;
                copy(trial);
                start = next;
                usable = Math.max(0, oldHeat.amount() - (start - oldHeat.at()));
                fuels.computeIfAbsent(f.getKey(), k -> new ArrayList<>()).addAll(draws);
                freshHeat += n * f.getValue();
                start = Math.max(start, date(draws));
                found = true;
                break;
            }
            if (!found) return false;
        }
        if (usable + freshHeat < needed) {
            for (var f : choices) {
                long want = Math.ceilDiv(needed - usable - freshHeat, f.getValue());
                if (want <= 0) break;
                long low = 0;
                BatchProductionSchedule chosen = null;
                List<Draw> selected = null;
                if (explicit) {
                    var trial = new BatchProductionSchedule(this);
                    var d = trial.take(f.getKey(), want, latest, null, null, true, false);
                    low = d.stream().mapToLong(Draw::quantity).sum();
                    if (low < want) trial.shortfalls.add(new Shortfall(f.getKey(), want - low, latest, null, null, true, false));
                    if (low > 0) {
                        chosen = trial;
                        selected = d;
                    }
                } else {
                    var fuelSizes = BatchQuantityProbes.fullFirst(want, 1);
                    for (long n : fuelSizes) {
                        if (n <= low) continue;
                        var trial = new BatchProductionSchedule(this);
                        var d = trial.supply(f.getKey(), n, latest, ancestors, null, null, true, false);
                        if (d != null) {
                            low = n;
                            chosen = trial;
                            selected = d;
                            if (low == want) break;
                        }
                    }
                    if (low < want && want > fuelSizes.size()) budget.sampleTruncated = true;
                }
                if (low > 0) {
                    copy(chosen);
                    fuels.put(f.getKey(), selected);
                    freshHeat += low * f.getValue();
                    start = Math.max(start, date(selected));
                }
            }
        }
        usable =
                (start < oldHeat.at() ? 0 : Math.max(0, oldHeat.amount() - (start - oldHeat.at())));
        if (usable + freshHeat < needed) return false;
        long reserve = reservations.getOrDefault(p.id(), 0L),
                base = basis.used().getOrDefault(p.id(), 0L);
        long eventWork =
                p.labourLimits().isEmpty()
                        ? p.labourTicks(batches)
                        : p.labourTicks(total) - p.labourTicks(prior);
        if (recovery != null && recovery.dated().isPresent()) {
            var labour = recovery.dated().get().labour();
            eventWork = FiniteProductionCapacity.required(labour, total) - FiniteProductionCapacity.required(labour, prior);
        }
        long coveredWork = Math.max(0, p.labourTicks(base + reserve) - p.labourTicks(prior));
        long charge = Math.max(0, eventWork - coveredWork);
        long uncoveredPrefix = Math.max(prior, Math.min(total, base + reserve));
        var staffEnd = staffPrefix(p, uncoveredPrefix, total, charge, start, deadline);
        if (staffEnd.isEmpty()) return false;
        long end =
                Math.max(
                        p.completionTicks(total),
                        Math.max(Math.addExact(start, duration), staffEnd.getAsLong()));
        if (end > deadline || slot(heatKey, start, end - start) != start) {
            blockedStations.add(heatKey);
            return false;
        }
        if (recovery == null && !finite.permits(p, prior, batches)) return false;
        if (local != null && duration > operating.getOrDefault(scope, 0L)) {
            blockedStations.add(scope);
            return false;
        }
        if (use.isPresent() && !equipment.occupy(use.get(), start, end)) return false;
        if (traceAssignments && use.isPresent()) {
            var reserved = use.get();
            long free = reserved.service() && reserved.returnTravel().isEmpty() ? Long.MAX_VALUE : Math.addExact(end, reserved.returnTravel().orElse(0));
            for (var item : reserved.items()) toolSpans.add(new ToolSpan(item.id(), p.id(), start, free, false));
        }
        if (traceAssignments && recovery != null)
            toolSpans.add(new ToolSpan(recovery.provider().id(), p.id(), start, end, true));
        if (recovery == null) finite.consume(p, prior, batches);
        else if (!finite.substitute(p, prior, batches, recovery.index())) return false;
        if (local != null) operating.put(scope, operating.get(scope) - duration);
        String id = p.id() + "#" + events.stream().filter(e -> e.process().equals(p.id())).count();
        if (dependent || !conditional.isEmpty() && fuels.values().stream().flatMap(Collection::stream)
                .anyMatch(d -> supply.get(d.source()).event().filter(conditional::contains).isPresent())) {
            var next = new HashSet<>(conditional);
            next.add(id);
            conditional = Set.copyOf(next);
        }
        int rank = events.size();
        events.add(
                new Event(
                        id,
                        p.id(),
                        Optional.ofNullable(scope),
                        p.burnTicksPerBatch() > 0 ? Optional.of(heatKey) : Optional.empty(),
                        p.product(),
                        batches,
                        batches * p.outputPerBatch(),
                        rank,
                        start,
                        end));
        for (var e : inputs.entrySet())
            require(Use.INPUT, e.getKey(), e.getValue(), start, id, scope);
        for (var e : fuels.entrySet())
            require(Use.FUEL, e.getKey(), e.getValue(), start, id, scope);
        if (p.burnTicksPerBatch() > 0) {
            if (usable > 0)
                heatFlows.add(
                        new HeatTransfer(
                                Optional.ofNullable(oldHeat.predecessor()),
                                id,
                                heatKey,
                                oldHeat.amount(),
                                Math.min(needed, usable),
                                oldHeat.at(),
                                start));
            if (end >= oldHeat.at())
                heat.put(heatKey, new Heat(id, Math.max(0, usable + freshHeat - needed), end));
        }
        if (end > start)
            occupied.computeIfAbsent(heatKey, k -> new ArrayList<>()).add(new Absence(start, end));
        machineAt.merge(heatKey, end, Math::max);
        machineAt.merge(p.id(), end, Math::max);
        used.put(p.id(), total);
        work = Math.addExact(work, eventWork);
        processWork.merge(p.id(), charge, Math::addExact);
        operatingExpense +=
                Math.multiplyExact(
                        Math.ceilDiv(batches, p.recipesPerOperation()),
                        basis.costing().map(c -> c.expenses().getOrDefault(p.id(), 0L)).orElse(0L));
        if (basis.haul().isPresent()) {
            var haul = basis.haul().get();
            outputs.put(supply.size(), scope == null ? haul.depot() : haul.stations().get(scope));
        }
        add(Origin.PRODUCTION, p.product(), batches * p.outputPerBatch(), end, id, null);
        return true;
    }

    long slot(String scope, long start, long duration) {
        for (var occupied :
                occupied.getOrDefault(scope, List.of()).stream()
                        .sorted(Comparator.comparingLong(Absence::from))
                        .toList()) {
            if (start + duration <= occupied.from()) break;
            if (start < occupied.until()) start = occupied.until();
        }
        return start;
    }

    boolean extendGroup(
            SupplyPlanner.Process p, long batches, long deadline, Set<String> ancestors) {
        if (!conditional.isEmpty() || p.finite().flatMap(FiniteProductionCapacity::equipment).isPresent() || events.isEmpty() || p.burnTicksPerBatch() != 0 || !p.labourLimits().isEmpty())
            return false;
        var before = events.getLast();
        if (!before.process().equals(p.id())
                || before.releasedAt() > deadline
                || before.batches() + batches > p.recipesPerOperation()) return false;
        var trial = new BatchProductionSchedule(this);
        var ins = new TreeMap<String, List<Draw>>();
        for (var input : new TreeMap<>(p.inputs()).entrySet()) {
            var d =
                    trial.take(
                            input.getKey(),
                            batches * input.getValue(),
                            before.startsAt(),
                            null,
                            before.scope().orElse(null),
                            false,
                            false);
            if (d.stream().mapToLong(Draw::quantity).sum() != batches * input.getValue())
                return false;
            if (trial.deliver(d, before.scope().orElse(null), before.startsAt()) < 0) return false;
            ins.put(input.getKey(), d);
        }
        trial.finite.consume(p, used.getOrDefault(p.id(), 0L), batches);
        trial.used.merge(p.id(), batches, Math::addExact);
        trial.events.set(
                trial.events.size() - 1,
                new Event(
                        before.id(),
                        before.process(),
                        before.scope(),
                        before.heatScope(),
                        before.product(),
                        before.batches() + batches,
                        before.output() + batches * p.outputPerBatch(),
                        before.rank(),
                        before.startsAt(),
                        before.releasedAt()));
        ins.forEach(
                (item, d) ->
                        trial.require(
                                Use.INPUT,
                                item,
                                d,
                                before.startsAt(),
                                before.id(),
                                before.scope().orElse(null)));
        int source = -1;
        for (int i = 0; i < trial.supply.size(); i++)
            if (trial.supply.get(i).event().equals(Optional.of(before.id()))) source = i;
        if (source < 0) return false;
        var old = trial.supply.get(source);
        long output = batches * p.outputPerBatch();
        trial.supply.set(
                source,
                new Supply(
                        old.origin(),
                        old.item(),
                        old.capturedQuantity() + output,
                        old.availableAt(),
                        old.event(),
                        old.scope()));
        trial.remaining.set(source, trial.remaining.get(source) + output);
        copy(trial);
        return true;
    }

    private OptionalLong staffPrefix(SupplyPlanner.Process p, long prior, long total, long wanted, long start, long deadline) {
        if (p.labourScopes().isEmpty()) return staff(p, wanted, start, deadline);
        long scopedWork = p.labourScopes().stream().mapToLong(scope -> scope.work(total) - scope.work(prior)).sum();
        if (scopedWork != wanted) return OptionalLong.empty();
        long end = start;
        for (var scope : p.labourScopes()) {
            var finished = staff(p, scope.work(total) - scope.work(prior), start, deadline, scope.workers());
            if (finished.isEmpty()) return OptionalLong.empty();
            end = Math.max(end, finished.getAsLong());
        }
        return OptionalLong.of(end);
    }

    OptionalLong staff(SupplyPlanner.Process p, long wanted, long start, long deadline) {
        return staff(p, wanted, start, deadline, p.labourCapacity().keySet());
    }

    private OptionalLong staff(SupplyPlanner.Process p, long wanted, long start, long deadline, Set<String> eligible) {
        if (wanted == 0 || p.labourCapacity().isEmpty()) return OptionalLong.of(start);
        var calendar = basis.haul().isPresent() && basis.local().containsKey(p.id())
                ? Optional.<LabourCalendar>empty() : basis.labourCalendar();
        long end = start;
        var people = new ArrayList<>(eligible);
        people.sort(Comparator.<String>comparingInt(id -> eligibleProcesses.getOrDefault(id, 0))
                .thenComparing(id -> id));
        if (variant >= 2) Collections.reverse(people);
        if (calendar.isEmpty() && basis.haul().isPresent()) people.sort(Comparator.comparingLong(id ->
                Math.max(start, workerReady(id, p.id()))));
        if (explicit && mode.process().equals(p.id()) && !mode.worker().isBlank())
            people.sort(Comparator.comparing(id -> !id.equals(mode.worker())));
        var spent = eligibilityUsed.computeIfAbsent(p.id(), k -> new TreeMap<>());
        for (String person : people) {
            budget.step();
            long cap =
                    Math.min(
                            basis.labour().getOrDefault(person, 0L)
                                    - workerUsed.getOrDefault(person, 0L),
                            p.labourCapacity().get(person) - spent.getOrDefault(person, 0L));
            long from = Math.max(start, workerReady(person, p.id()));
            var absent = LabourCalendar.union(basis.absences().getOrDefault(person, List.of()));
            long until =
                    deadline == Long.MAX_VALUE
                            ? Math.min(
                                    Long.MAX_VALUE / 1024, from + Math.max(1, cap) * 32 + 1000000)
                            : deadline;
            long available =
                    Math.max(
                            0,
                            LabourCalendar.availableUntil(calendar, absent, until)
                                    - LabourCalendar.availableUntil(
                                            calendar, absent, from));
            long n = Math.min(wanted, Math.min(cap, available));
            if (n <= 0) continue;
            long low = from, high = until;
            while (low < high) {
                budget.step();
                long mid = low + (high - low) / 2;
                if (LabourCalendar.availableUntil(calendar, absent, mid)
                                - LabourCalendar.availableUntil(
                                        calendar, absent, from)
                        >= n) high = mid;
                else low = mid + 1;
            }
            workerUsed.merge(person, n, Math::addExact);
            if (traceAssignments) workerSpans.add(new WorkerSpan(person, p.id(), from, low, n, false));
            spent.merge(person, n, Math::addExact);
            workerAt.put(person, low);
            if (basis.haul().isPresent() && basis.local().containsKey(p.id())) {
                var station = basis.haul().get().stations().get(basis.local().get(p.id()).scope());
                if (station != null) positions.put(person, station);
            }
            end = Math.max(end, low);
            wanted -= n;
            if (wanted == 0) return OptionalLong.of(end);
        }
        blockedWorkers.addAll(eligible);
        return OptionalLong.empty();
    }

    void resetConflictHints() {
        blockedItems = new TreeSet<>();
        checkedProducers = new LinkedHashSet<>();
        blockedWorkers = new TreeSet<>();
        blockedStations = new TreeSet<>();
        shortfalls = new LinkedHashSet<>();
    }

    long lastService() {
        return needs.stream().filter(need -> need.use() == Use.CONSUMER)
                .mapToLong(Requirement::neededAt).max().orElse(0);
    }

    long cost() {
        return ownedExpense
                + operatingExpense
                + work * basis.costing().map(Costing::labourValuePerTick).orElse(0L);
    }

    ProductionPlanningResult result(
            Goal first,
            Map<String, Long> quantities,
            boolean covered,
            String invocation,
            boolean limited,
            int workUnits) {
        var produced = new TreeMap<String, Long>();
        var planned = new TreeMap<String, PlannedProcess>();
        var releases = new ArrayList<Release>();
        var carry = new TreeMap<String, List<Carry>>();
        for (var e : events) {
            var ins = new TreeMap<String, Long>();
            var fs = new TreeMap<String, Long>();
            for (var n : needs)
                if (n.event().equals(Optional.of(e.id())))
                    (n.use() == Use.FUEL ? fs : ins).merge(n.item(), n.quantity(), Math::addExact);
            releases.add(
                    new Release(e.process(), e.batches(), e.startsAt(), e.releasedAt(), ins, fs));
            produced.merge(e.product(), e.output(), Math::addExact);
            var old = planned.get(e.process());
            if (old != null) {
                old.inputs().forEach((k, v) -> ins.merge(k, v, Math::addExact));
                old.fuels().forEach((k, v) -> fs.merge(k, v, Math::addExact));
            }
            planned.put(
                    e.process(),
                    new PlannedProcess(
                            e.process(),
                            e.product(),
                            e.batches() + (old == null ? 0 : old.batches()),
                            ins,
                            fs));
        }
        for (int i = 0; i < supply.size(); i++)
            if (remaining.get(i) > 0 && supply.get(i).origin() == Origin.PRODUCTION) {
                var s = supply.get(i);
                var e =
                        events.stream()
                                .filter(v -> Optional.of(v.id()).equals(s.event()))
                                .findFirst()
                                .orElseThrow();
                carry.computeIfAbsent(s.item(), k -> new ArrayList<>())
                        .add(new Carry(e.id(), e.process(), remaining.get(i), e.releasedAt()));
            }
        var witness =
                new ProductionMaterialWitness(
                        invocation, events, supply, needs, transfers, heatFlows);
        var balance = witness.balance();
        return new ProductionPlanningResult(
                quantities.getOrDefault(first.item(), 0L),
                lastRootExisting,
                lastRootReady,
                produced,
                List.copyOf(planned.values()),
                covered,
                carry,
                cost(),
                releases,
                Optional.of(
                        new Footprint(
                                balance.stockDraw(),
                                balance.localDraw(),
                                balance.unallocatedSharedSupply(),
                                workerUsed,
                                processWork)),
                basis.costing()
                        .map(
                                c ->
                                        new Expenditure(
                                                ownedExpense,
                                                work * c.labourValuePerTick(),
                                                operatingExpense,
                                                work)),
                Optional.of(witness),
                limited
                        ? ProductionSearchStatus.WORK_LIMIT
                        : covered
                                ? ProductionSearchStatus.REQUEST_SATISFIED
                                : ProductionSearchStatus.CHECKED_OPTIONS,
                workUnits);
    }
}
