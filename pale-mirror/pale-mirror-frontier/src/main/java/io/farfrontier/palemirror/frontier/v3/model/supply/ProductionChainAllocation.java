package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Immutable hypothetical commitments. A bounded batch search selects finite production;
 * actual stock, jobs and resource reservations remain with their existing owners. */
public final class ProductionChainAllocation {
    public record Selection(ProductionChainAllocation next, long quantity, long existingStock, boolean requestedCoverageComplete) { }
    /** The actual accepted branch, including its fuel dependency. It is advice,
     * not ownership of either present materials or future output. */
    public record PlannedProcess(String process, String product, long batches,
            Map<String, Long> inputs, Map<String, Long> fuels) {
        public PlannedProcess { inputs = Map.copyOf(inputs); fuels = Map.copyOf(fuels); }
    }
    /** Required producer throughput, not another consumer of its output.
     * Coefficients convert each exact process's additional batches to units;
     * a running completion can therefore share a floor with normal batches. */
    public record ProductionMinimum(String identity, Map<String, Long> processes, long quantity) {
        public ProductionMinimum {
            Objects.requireNonNull(identity); processes = Map.copyOf(processes);
            if (identity.isBlank() || processes.isEmpty() || processes.size() > 256 || quantity < 1
                    || processes.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank() || entry.getValue() < 1))
                throw new IllegalArgumentException("invalid retained production minimum");
        }
        boolean satisfied(List<PlannedProcess> planned) {
            long supplied = 0;
            for (var process : planned) supplied = Math.addExact(supplied,
                    Math.multiplyExact(process.batches(), processes.getOrDefault(process.process(), 0L)));
            return supplied >= quantity;
        }
    }
    /** One indivisible operation in the conditional material witness. Dates are
     * relative to its capture; execution must not merge distinct releases. */
    public record Release(String process, long batches, long startsAt, long releasedAt,
            Map<String, Long> inputs, Map<String, Long> fuels) {
        public Release {
            inputs = Map.copyOf(inputs); fuels = Map.copyOf(fuels);
            if (batches < 1 || startsAt < 0 || releasedAt < startsAt) throw new IllegalArgumentException("invalid production release");
        }
    }
    /** Material is usable only by processes bound to this physical scope. Two
     * recipe alternatives at one workplace share the same finite local stock. */
    public record ProcessStock(String scope, Map<String, Long> inputs, Map<String, Long> fuels, long heat, long operatingTicks,
            Set<String> predecessors) {
        public ProcessStock(String scope, Map<String, Long> inputs, Map<String, Long> fuels, long heat, long operatingTicks) {
            this(scope, inputs, fuels, heat, operatingTicks, Set.of());
        }
        /** A local stock scope need not declare a machine calendar. */
        public ProcessStock(String scope, Map<String, Long> inputs, Map<String, Long> fuels, long heat) {
            this(scope, inputs, fuels, heat, Long.MAX_VALUE);
        }
        public ProcessStock {
            inputs = Map.copyOf(inputs); fuels = Map.copyOf(fuels); predecessors = Set.copyOf(predecessors);
            if (scope.isBlank() || heat < 0 || operatingTicks < 0 || inputs.values().stream().anyMatch(n -> n < 0)
                    || fuels.values().stream().anyMatch(n -> n < 0)) throw new IllegalArgumentException("invalid process stock");
        }
    }

    /** A leftover keeps its producing event; it is never a second free stock source. */
    record Carry(String event, String process, long quantity, long releasedBy) { }
    enum Purpose { OUTPUT, PROTECTED, EQUIPMENT_SERVICE }
    record Goal(String item, long quantity, long deadline, Set<String> allowed, boolean fresh, List<Carry> carry, Purpose purpose) {
        Goal(String item,long quantity,long deadline,Set<String> allowed,boolean fresh,List<Carry> carry) {
            this(item,quantity,deadline,allowed,fresh,carry,Purpose.OUTPUT);
        }
        Goal protect() { return new Goal(item, quantity, deadline, allowed, fresh, carry, Purpose.PROTECTED); }
        Goal(String item,long quantity,long deadline,Set<String> allowed,boolean fresh) { this(item,quantity,deadline,allowed,fresh,List.of()); }
        Goal { allowed=Set.copyOf(allowed);carry=List.copyOf(carry); }
    }
    public record Absence(long from, long until) {
        public Absence { if (from < 0 || until <= from) throw new IllegalArgumentException("invalid worker absence"); }
    }
    /** Monetary batch advice shares the physical model; ordinary allocation keeps its existing refinement. */
    public record Costing(long labourValuePerTick, Map<String,Long> expenses) {
        public Costing {
            expenses=Map.copyOf(expenses);
            if(labourValuePerTick<1 || expenses.values().stream().anyMatch(value->value<0))
                throw new IllegalArgumentException("invalid batch costing");
        }
    }
    /** Economic use of owned inputs and actual productive work. Never a cash debit. */
    public record Expenditure(long ownedInputs, long productiveLabour, long operatingExpense, long productiveTicks) {
        public static final Expenditure ZERO = new Expenditure(0, 0, 0, 0);
        public Expenditure {
            if (ownedInputs < 0 || productiveLabour < 0 || operatingExpense < 0 || productiveTicks < 0)
                throw new IllegalArgumentException("negative production expenditure");
        }
        public long total() { return Math.addExact(ownedInputs, Math.addExact(productiveLabour, operatingExpense)); }
    }
    record Basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> used,
            Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices, Map<String, ProcessStock> local,
            Map<String, List<Absence>> absences, Optional<Costing> costing, Map<String, List<SupplyPlanner.Arrival>> purchases, Map<String, Long> serviceCaps, Optional<LabourCalendar> labourCalendar, Optional<LocalHaul> haul) {
        Basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> used,
            Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices, Map<String, ProcessStock> local,
            Map<String, List<Absence>> absences, Optional<Costing> costing, Map<String, List<SupplyPlanner.Arrival>> purchases, Map<String, Long> serviceCaps, Optional<LabourCalendar> labourCalendar) {
            this(processes, stock, used, labour, heat, prices, local, absences, costing, purchases, serviceCaps, labourCalendar, Optional.empty());
        }
        Basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> used,
                Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices, Map<String, ProcessStock> local,
                Map<String, List<Absence>> absences, Optional<Costing> costing, Map<String, List<SupplyPlanner.Arrival>> purchases, Map<String, Long> serviceCaps) {
            this(processes, stock, used, labour, heat, prices, local, absences, costing, purchases, serviceCaps, Optional.empty());
        }
        Basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> used,
                Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices, Map<String, ProcessStock> local,
                Map<String,List<Absence>> absences, Optional<Costing> costing, Map<String, List<SupplyPlanner.Arrival>> purchases) {
            this(processes, stock, used, labour, heat, prices, local, absences, costing, purchases, Map.of());
        }
        Basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> used,
                Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices, Map<String, ProcessStock> local,
                Map<String,List<Absence>> absences) {
            this(processes,stock,used,labour,heat,prices,local,absences,Optional.empty(), Map.of());
        }
        Basis(List<SupplyPlanner.Process> processes, Map<String, Long> stock, Map<String, Long> used,
                Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices, Map<String, ProcessStock> local) {
            this(processes, stock, used, labour, heat, prices, local, Map.of());
        }
        Basis {
            // Historical detached traces predate the physical haul snapshot.
            if (haul == null) haul = Optional.empty();
            Objects.requireNonNull(costing); Objects.requireNonNull(labourCalendar); serviceCaps = Map.copyOf(serviceCaps);
            if (!stock.keySet().containsAll(serviceCaps.keySet()) || serviceCaps.values().stream().anyMatch(value -> value != 1))
                throw new IllegalArgumentException("invalid finite service limits");
            var bought = new TreeMap<String, List<SupplyPlanner.Arrival>>();
            purchases.forEach((item, lots) -> bought.put(item, List.copyOf(lots))); purchases = Map.copyOf(bought);
            absences = Map.copyOf(absences);
            processes = List.copyOf(processes); stock = Map.copyOf(stock); used = Map.copyOf(used);
            labour = Map.copyOf(labour); heat = Map.copyOf(heat); prices = Map.copyOf(prices); local = Map.copyOf(local);
            if (processes.size() > 256 || stock.size() > 256 || !stock.keySet().equals(prices.keySet())
                    || processes.stream().map(SupplyPlanner.Process::id).distinct().count() != processes.size()
                    || stock.values().stream().anyMatch(n -> n < 0) || used.values().stream().anyMatch(n -> n < 0)
                    || labour.values().stream().anyMatch(n -> n < 0) || heat.values().stream().anyMatch(n -> n < 0)
                    || !stock.keySet().containsAll(purchases.keySet()))
                throw new IllegalArgumentException("invalid local production allocation");
            var scopes = new HashMap<String, ProcessStock>();
            var processIds = processes.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
            for (var entry : local.entrySet()) {
                if (processes.stream().noneMatch(process -> process.id().equals(entry.getKey()))
                        || !processIds.containsAll(entry.getValue().predecessors())
                        || !stock.keySet().containsAll(entry.getValue().inputs().keySet())
                        || !stock.keySet().containsAll(entry.getValue().fuels().keySet())) throw new IllegalArgumentException("foreign process stock");
                var before = scopes.putIfAbsent(entry.getValue().scope(), entry.getValue());
                if (before != null && !before.equals(entry.getValue())) throw new IllegalArgumentException("inconsistent process scope");
            }
        }
    }
    private final Basis basis;
    private final List<Goal> goals;
    private final Map<String, List<SupplyPlanner.Arrival>> arrivals;
    private final Map<String, Long> labourReservations;
    private final ProductionPlanningResult outcome;
    private volatile Set<String> possibleMaterials;

    public ProductionChainAllocation(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, Long> usedRecipes, Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices) {
        this(processes, stock, usedRecipes, labour, heat, prices, Map.of());
    }
    public ProductionChainAllocation(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, Long> usedRecipes, Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices,
            Map<String, ProcessStock> local) {
        this(new Basis(processes, stock, usedRecipes, labour, heat, prices, local, Map.of()), List.of(), Map.of(), Map.of(), ProductionPlanningResult.EMPTY);
    }
    private ProductionChainAllocation(Basis basis, List<Goal> goals, Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations, ProductionPlanningResult outcome) {
        this.basis = basis; this.goals = List.copyOf(goals); this.arrivals = Map.copyOf(arrivals);
        labourReservations = Map.copyOf(reservations); this.outcome = outcome;
    }
    /** Install internal service options before selecting any branch. Existing
     * worker budgets, station stocks and absences remain the same shared facts. */
    public ProductionChainAllocation withServices(List<FiniteProductionService> services) {
        if (services.isEmpty()) return this;
        if (!goals.isEmpty() || !outcome.planned().isEmpty()) throw new IllegalStateException("services must precede allocation");
        var processes = new ArrayList<>(basis.processes()); var stock = new TreeMap<>(basis.stock());
        var prices = new TreeMap<>(basis.prices()); var local = new TreeMap<>(basis.local());
        var caps = new TreeMap<>(basis.serviceCaps());
        for (var service : services) {
            if (stock.putIfAbsent(service.key(), 0L) != null) throw new IllegalArgumentException("duplicate service identity");
            prices.put(service.key(), 0L); caps.put(service.key(), 1L);
            processes.addAll(service.alternatives());
            service.workplaces().forEach((id, workplace) -> {
                var predecessors = new TreeSet<>(workplace.predecessors());
                local.values().stream().filter(existing -> existing.scope().equals(workplace.scope()))
                        .forEach(existing -> predecessors.addAll(existing.predecessors()));
                local.replaceAll((alias, existing) -> existing.scope().equals(workplace.scope())
                        ? new ProcessStock(existing.scope(), existing.inputs(), existing.fuels(), existing.heat(), existing.operatingTicks(), predecessors) : existing);
                var captured = new ProcessStock(workplace.scope(), workplace.inputs(), workplace.fuels(), workplace.heat(), workplace.operatingTicks(), predecessors);
                if (local.putIfAbsent(id, captured) != null) throw new IllegalArgumentException("duplicate service workplace");
            });
        }
        return new ProductionChainAllocation(new Basis(processes, stock, basis.used(), basis.labour(), basis.heat(), prices,
                local, basis.absences(), basis.costing(), basis.purchases(), caps, basis.labourCalendar(), basis.haul()), goals, arrivals, labourReservations, outcome);
    }
    /** Extra positions are options in a private schedule, never source permits. */
    public ProductionChainAllocation withExpansion(List<EquipmentTimeline.Expansion> candidates,
            Map<String, List<EquipmentTimeline.Recovery>> offers) {
        if (candidates.isEmpty()) return this;
        if (!goals.isEmpty()) throw new IllegalStateException("expansion must precede allocation");
        var processes = new ArrayList<>(basis.processes());
        var fenced = new HashSet<String>();
        for (var candidate : candidates) {
            if (processes.size() >= 256) break;
            var process = candidate.process();
            if (!basis.stock().containsKey(process.product())
                    || !basis.labour().keySet().containsAll(process.labourCapacity().keySet())) continue;
            var options = offers.getOrDefault(process.id(), List.of()).stream()
                    .filter(option -> option.speedPermille() == candidate.speedPermille()
                            && basis.stock().containsKey(option.product())).distinct().limit(256).toList();
            if (options.isEmpty()) continue;
            if (candidate.partition().filter(part -> part.firstOverlap() > 0).isPresent() && !fenced.contains(candidate.position())) {
                var partition = candidate.partition().orElseThrow();
                int base = -1;
                for (int i = 0; i < processes.size(); i++) if (processes.get(i).id().equals(partition.original())) base = i;
                if (base < 0 || processes.get(base).maximumBatches() < partition.firstOverlap()) continue;
                processes.set(base, candidate.fence(processes.get(base)));
                fenced.add(candidate.position());
            }
            processes.add(candidate.bind(options));
        }
        if (processes.size() == basis.processes().size()) return this;
        return new ProductionChainAllocation(new Basis(processes, basis.stock(), basis.used(), basis.labour(),
                basis.heat(), basis.prices(), basis.local(), basis.absences(), basis.costing(), basis.purchases(),
                basis.serviceCaps(), basis.labourCalendar(), basis.haul()), goals, arrivals, labourReservations, outcome);
    }
    public ProductionChainAllocation withRecovery(Map<String, List<EquipmentTimeline.Recovery>> offers) {
        if (offers.isEmpty()) return this;
        if (!goals.isEmpty()) throw new IllegalStateException("recovery must precede allocation");
        var processes = basis.processes().stream().map(p -> {
            var use = p.finite().flatMap(FiniteProductionCapacity::equipment);
            var options = offers.get(p.id());
            if (use.isEmpty() || options == null) return p;
            var crew = use.get();
            if (crew.requiresDelivery()) return p;
            int rate = crew.items().stream().mapToInt(EquipmentTimeline.Item::speedPermille).max().orElseThrow();
            var eligible = options.stream().filter(option -> option.speedPermille() >= rate)
                    .filter(option -> basis.stock().containsKey(option.product())).distinct().toList();
            if (eligible.isEmpty() || crew.items().stream().anyMatch(i -> i.availableAt() == Long.MAX_VALUE)) return p;
            var timed = p.finite().orElseThrow().timed(new EquipmentTimeline.Use(crew.items(), false, OptionalLong.empty(), eligible));
            return new SupplyPlanner.Process(p.id(), p.product(), p.outputPerBatch(), p.inputs(), p.burnTicksPerBatch(),
                    p.fuels(), p.availableFuelTicks(), p.firstOutputDelayTicks(), p.operationTicks(), p.maximumBatches(),
                    p.labourTicksPerOperation(), p.labourCapacity(), p.recipesPerOperation(), p.releases(), Optional.of(timed), p.labourLimits(), p.labourScopes());
        }).toList();
        return new ProductionChainAllocation(new Basis(processes, basis.stock(), basis.used(), basis.labour(), basis.heat(),
                basis.prices(), basis.local(), basis.absences(), basis.costing(), basis.purchases(), basis.serviceCaps(),
                basis.labourCalendar(), basis.haul()), goals, arrivals, labourReservations, outcome);
    }

    public ProductionChainAllocation withHaul(Optional<LocalHaul> haul) {
        if (!goals.isEmpty() || !outcome.planned().isEmpty()) throw new IllegalStateException("haul must precede allocation");
        return new ProductionChainAllocation(new Basis(basis.processes(), basis.stock(), basis.used(), basis.labour(),
                basis.heat(), basis.prices(), basis.local(), basis.absences(), basis.costing(), basis.purchases(),
                basis.serviceCaps(), basis.labourCalendar(), Objects.requireNonNull(haul)), goals, arrivals, labourReservations, outcome);
    }

    public ProductionChainAllocation withLabourCalendar(Optional<LabourCalendar> calendar) {
        if (!goals.isEmpty() || !outcome.planned().isEmpty()) throw new IllegalStateException("work calendar must precede allocation");
        return new ProductionChainAllocation(new Basis(basis.processes(), basis.stock(), basis.used(), basis.labour(), basis.heat(), basis.prices(),
                basis.local(), basis.absences(), basis.costing(), basis.purchases(), basis.serviceCaps(), calendar, basis.haul()), goals, arrivals, labourReservations, outcome);
    }
    public ProductionChainAllocation reserveLabour(Map<String, Long> backedRecipes) {
        var reserved = new TreeMap<>(labourReservations);
        backedRecipes.forEach((id, count) -> reserved.merge(id, count, Math::addExact));
        return new ProductionChainAllocation(basis, goals, arrivals, reserved, outcome);
    }
    public ProductionChainAllocation excludingLabour(Map<String, List<Absence>> absences) {
        if (absences.isEmpty()) return this;
        var copy = new TreeMap<String, List<Absence>>(); absences.forEach((worker, dates) -> copy.put(worker, List.copyOf(dates)));
        return new ProductionChainAllocation(new Basis(basis.processes(), basis.stock(), basis.used(), basis.labour(), basis.heat(), basis.prices(),
             basis.local(), copy,basis.costing(), basis.purchases(), basis.serviceCaps(), basis.labourCalendar(), basis.haul()),
                goals, arrivals, labourReservations, outcome);
    }
    public ProductionChainAllocation withArrivals(Map<String, List<SupplyPlanner.Arrival>> deliveries) {
        if (deliveries.isEmpty()) return this;
        var next = new TreeMap<>(arrivals);
        deliveries.forEach((item, values) -> {
            if (!basis.stock().containsKey(item)) return;
            var combined = new ArrayList<>(next.getOrDefault(item, List.of())); combined.addAll(values);
            next.put(item, List.copyOf(combined));
        });
        return new ProductionChainAllocation(basis, goals, next, labourReservations, outcome);
    }
    /** New purchases are paid in the portfolio's invoices, not again as owned input consumption. */
    public ProductionChainAllocation withPurchases(Map<String, List<SupplyPlanner.Arrival>> deliveries) {
        if (deliveries.isEmpty()) return this;
        var bought = new TreeMap<>(basis.purchases());
        deliveries.forEach((item, values) -> {
            if (!basis.stock().containsKey(item)) throw new IllegalArgumentException("unknown purchased commodity " + item);
            var combined = new ArrayList<>(bought.getOrDefault(item, List.of())); combined.addAll(values);
            bought.put(item, List.copyOf(combined));
        });
        return new ProductionChainAllocation(new Basis(basis.processes(), basis.stock(), basis.used(), basis.labour(), basis.heat(), basis.prices(), basis.local(),
                basis.absences(), basis.costing(), bought, basis.serviceCaps(), basis.labourCalendar(), basis.haul()), goals, arrivals, labourReservations, outcome);
    }
    public ProductionChainAllocation withAdditionalHeat(Set<String> stations, long ticks) {
        if (ticks <= 0 || !basis.local().values().stream().map(ProcessStock::scope).collect(java.util.stream.Collectors.toSet()).containsAll(stations))
            throw new IllegalArgumentException("expected positive heat for known workstations");
        var locals = new HashMap<String, ProcessStock>();
        basis.local().forEach((id, value) -> locals.put(id, stations.contains(value.scope())
                ? new ProcessStock(value.scope(), value.inputs(), value.fuels(), Math.addExact(value.heat(), ticks), value.operatingTicks(), value.predecessors()) : value));
        return new ProductionChainAllocation(new Basis(basis.processes(), basis.stock(), basis.used(), basis.labour(), basis.heat(), basis.prices(), locals, basis.absences(),basis.costing(), basis.purchases(), basis.serviceCaps(),
            basis.labourCalendar(), basis.haul()),
                goals, arrivals, labourReservations, outcome);
    }
    public Map<String, Long> additionalProduction() { return outcome.produced(); }
    public ProductionChainAllocation costing(Costing costing) {
        if(!goals.isEmpty()) throw new IllegalStateException("costing must precede batch selection");
        return new ProductionChainAllocation(new Basis(basis.processes(),basis.stock(),basis.used(),basis.labour(),basis.heat(),basis.prices(),basis.local(),basis.absences(),Optional.of(costing), basis.purchases(),
            basis.serviceCaps(), basis.labourCalendar(), basis.haul()),goals,arrivals,labourReservations,outcome);
    }
    /** Cost of this feasible selected branch, not stock, payment or a production grant. */
    public long monetaryCost() {
        if(basis.costing().isEmpty()) throw new IllegalStateException("allocation has no monetary costing");
        return outcome.monetaryCost();
    }
    public Optional<Expenditure> expenditure() {
        return basis.costing().isEmpty() ? Optional.empty() : Optional.of(outcome.expenditure().orElse(Expenditure.ZERO));
    }
    public ProductionSearchStatus searchStatus() { return outcome.status(); }
    public int searchWorkUnits() { return outcome.workUnits(); }
    /** Keep the full witness for explanation and review. Only releases whose
     * entire ancestry is physically quoted may become current work. */
    public record Execution(ProductionChainAllocation current, Set<String> deferred, Map<String, Long> tools,
            Map<String, Long> conditionalDemand) {}
    public Execution executable(Map<String, Long> sourceLimits) {
        var complete = new Execution(this, Set.of(), Map.of(), Map.of());
        if (outcome.materialWitness().isEmpty()) return complete;
        var witness = outcome.materialWitness().get();
        var deferred = new HashSet<String>();
        var left = new HashMap<>(sourceLimits);
        for (var process : basis.processes())
            if (process.finite().flatMap(FiniteProductionCapacity::equipment)
                    .filter(EquipmentTimeline.Use::requiresDelivery).isPresent()) left.put(process.id(), 0L);
        if (left.isEmpty()) return complete;
        var tools = new TreeMap<String, Long>();
        var children = new HashMap<String, List<String>>();
        for (var edge : witness.transfers()) {
            var from = witness.supplies().get(edge.source()).event();
            var to = witness.requirements().get(edge.consumer()).event();
            if (from.isPresent() && to.isPresent())
                children.computeIfAbsent(from.get(), k -> new ArrayList<>()).add(to.get());
        }
        for (var flow : witness.heat()) flow.predecessor().ifPresent(id ->
                children.computeIfAbsent(id, k -> new ArrayList<>()).add(flow.consumer()));
        for (var e : witness.events()) {
            if (!left.containsKey(e.process())) continue;
            var release = outcome.releases().get(e.rank());
            if (!release.inputs().isEmpty() || e.batches() > left.get(e.process())) {
                deferred.add(e.id());
                left.put(e.process(), 0L);
                release.inputs().forEach((item,n) -> tools.merge(item,n,Math::addExact));
            } else left.merge(e.process(), -e.batches(), Math::addExact);
        }
        if (deferred.isEmpty()) return complete;
        var queue = new ArrayDeque<>(deferred);
        while (!queue.isEmpty()) for (var next : children.getOrDefault(queue.remove(), List.of()))
            if (deferred.add(next)) queue.add(next);
        var unmet = new TreeMap<String, Long>();
        for (var edge : witness.transfers()) {
            var source = witness.supplies().get(edge.source());
            if (source.event().filter(deferred::contains).isPresent() && witness.requirements().get(edge.consumer()).event().isEmpty())
                unmet.merge(source.item(), edge.quantity(), Math::addExact);
        }
        var planned = new TreeMap<String, PlannedProcess>();
        var releases = new ArrayList<Release>();
        var produced = new TreeMap<String, Long>();
        for (var e : witness.events()) {
            if (deferred.contains(e.id())) continue;
            var release = outcome.releases().get(e.rank());
            releases.add(release);
            produced.merge(e.product(), e.output(), Math::addExact);
            var old = planned.get(e.process());
            var inputs = new TreeMap<>(release.inputs());
            var fuels = new TreeMap<>(release.fuels());
            if (old != null) {
                old.inputs().forEach((k,v) -> inputs.merge(k,v,Math::addExact));
                old.fuels().forEach((k,v) -> fuels.merge(k,v,Math::addExact));
            }
            planned.put(e.process(), new PlannedProcess(e.process(), e.product(),
                    e.batches() + (old == null ? 0 : old.batches()), inputs, fuels));
        }
        var current = new ProductionPlanningResult(outcome.quantity(), outcome.existingStock(), outcome.requestReady(), produced,
                List.copyOf(planned.values()), false, Map.of(), outcome.monetaryCost(), releases, outcome.footprint(),
                outcome.expenditure(), outcome.materialWitness(), outcome.status(), outcome.workUnits());
        return new Execution(new ProductionChainAllocation(basis, goals, arrivals, labourReservations, current),
                Set.copyOf(deferred), Map.copyOf(tools), Map.copyOf(unmet));
    }

    public List<PlannedProcess> plannedProcesses() { return outcome.planned(); }
    public List<Release> releases() { return outcome.releases(); }
    public Optional<ProductionMaterialWitness> materialWitness() { return outcome.materialWitness(); }
    /** Hypothetical allocations, never a withdrawal or an end-of-world inventory. */
    public record Footprint(Map<String, Long> stockDraw, Map<String, Long> localDraw,
            Map<String, Long> unallocatedSharedSupply, Map<String, Long> workerTicks, Map<String, Long> processTicks) {
        public Footprint {
            stockDraw = Map.copyOf(stockDraw); localDraw = Map.copyOf(localDraw);
            unallocatedSharedSupply = Map.copyOf(unallocatedSharedSupply);
            workerTicks = Map.copyOf(workerTicks); processTicks = Map.copyOf(processTicks);
        }
    }
    public Optional<Footprint> footprint() { return outcome.footprint(); }
    /** Lower priority numbers are fulfilled first. Equal-priority roots compete in one solve. */
    public record Request(String item, long maximum, long deadline, Set<String> allowed, int priority) {
        public Request {
            allowed = Set.copyOf(allowed);
            if (maximum < 0 || deadline < 0 || priority < 0) throw new IllegalArgumentException("invalid production root");
        }
    }
    /** Complete dated obligation, rather than the amount found by a prior solve.
     * Consumer obligations belong to total household roots; loading is separate
     * cargo and never provides household service. */
    public record Requirement(String key, Request request, boolean consumer) {
        public Requirement {
            Objects.requireNonNull(request);
            if (key.isBlank() || request.maximum() < 1) throw new IllegalArgumentException("invalid complete production requirement");
        }
    }
    public record JointSelection(ProductionChainAllocation next, Map<String, Long> quantities, boolean requestedCoverageComplete,
                                 Map<String, Long> nearTerm, Optional<String> query, Map<String, Map<String, Long>> serviceAssignments,
                                 List<ProductionPurchaseOptions.Choice> purchases) {
        public JointSelection(ProductionChainAllocation next, Map<String, Long> quantities, boolean requestedCoverageComplete,
                Map<String, Long> nearTerm, Optional<String> query, Map<String, Map<String, Long>> serviceAssignments) {
            this(next, quantities, requestedCoverageComplete, nearTerm, query, serviceAssignments, List.of());
        }
        public JointSelection(ProductionChainAllocation next, Map<String, Long> quantities, boolean requestedCoverageComplete,
                Map<String, Long> nearTerm, Optional<String> query) {
            this(next, quantities, requestedCoverageComplete, nearTerm, query, Map.of());
        }
        public JointSelection(ProductionChainAllocation next, Map<String, Long> quantities, boolean requestedCoverageComplete) {
            this(next, quantities, requestedCoverageComplete, Map.of());
        }
        public JointSelection(ProductionChainAllocation next, Map<String, Long> quantities, boolean requestedCoverageComplete, Map<String, Long> nearTerm) {
            this(next, quantities, requestedCoverageComplete, nearTerm, Optional.empty());
        }
        public JointSelection {
            quantities = Map.copyOf(quantities); nearTerm = Map.copyOf(nearTerm); Objects.requireNonNull(query);
            purchases = List.copyOf(purchases);
            serviceAssignments = serviceAssignments.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
            var assigned = new TreeMap<String, Long>();
            serviceAssignments.values().forEach(pool -> pool.forEach((item, quantity) -> {
                if (quantity < 0) throw new IllegalArgumentException("negative service assignment");
                assigned.merge(item, quantity, Math::addExact);
            }));
            for (var entry : assigned.entrySet()) if (entry.getValue() > quantities.getOrDefault(entry.getKey(), 0L)
                    - nearTerm.getOrDefault(entry.getKey(), 0L))
                throw new IllegalArgumentException("service assignment exceeds additional consumer quantity");
        }
        public JointSelection withNearTerm(Map<String, Long> timely) {
            return new JointSelection(next, quantities, requestedCoverageComplete, timely, query, serviceAssignments, purchases);
        }
        public JointSelection withServiceAssignments(Map<String, Map<String, Long>> assignments) {
            return new JointSelection(next, quantities, requestedCoverageComplete, nearTerm, query, assignments, purchases);
        }
    }
    /** A captured free-root problem. Dated load/floor goals are hard; ordinary
     * consumer quantities remain variables in a portfolio comparison. */
    public static final class PortfolioProblem {
        final Basis basis;
        final List<Goal> accepted;
        final Map<String, List<SupplyPlanner.Arrival>> arrivals;
        final Map<String, Long> reservations;
        final List<Request> requests;
        final Map<String, Long> fixedConsumer;
        final JointSelection incumbent;
        final boolean incumbentFeasible;
        final ProductionPurchaseOptions purchaseOptions;
        final List<ProductionMinimum> productionMinima;
        private record Key(Basis basis, List<Goal> accepted, Map<String, List<SupplyPlanner.Arrival>> arrivals,
                Map<String, Long> reservations, List<Request> requests, Map<String, Long> fixedConsumer, Map<String, Long> timely,
                Map<String, Long> quantities, Map<String, Map<String, Long>> serviceAssignments, ProductionPurchaseOptions purchaseOptions,
                List<ProductionPurchaseOptions.Choice> purchases, List<Release> releases, Expenditure expenditure, boolean incumbentFeasible,
                List<ProductionMinimum> productionMinima) { }
        private final Key key;
        /** Detached counterfactual facts invalidate the incumbent's proof. The
         * accepted obligations remain exactly the same for both search engines. */
        PortfolioProblem withEvidenceBasis(Basis changed) {
            return new PortfolioProblem(this, changed);
        }
        private PortfolioProblem(PortfolioProblem original, Basis changed) {
            basis = changed;
            accepted = original.accepted;
            arrivals = original.arrivals;
            reservations = original.reservations;
            requests = original.requests;
            fixedConsumer = original.fixedConsumer;
            incumbent = original.incumbent;
            incumbentFeasible = false;
            purchaseOptions = original.purchaseOptions;
            productionMinima = original.productionMinima;
            key = new Key(basis, accepted, arrivals, reservations, requests, fixedConsumer, incumbent.nearTerm(),
                    incumbent.quantities(), incumbent.serviceAssignments(), purchaseOptions, incumbent.purchases(),
                    incumbent.next().releases(), incumbent.next().expenditure().orElseThrow(), false, productionMinima);
        }
        private PortfolioProblem(PortfolioProblem original, JointSelection next) {
            this(original, next, original.purchaseOptions, true);
        }
        private PortfolioProblem(PortfolioProblem original, JointSelection next, ProductionPurchaseOptions options, boolean feasible) {
            this(original, next, options, feasible, List.of());
        }
        private PortfolioProblem(PortfolioProblem original, JointSelection next, ProductionPurchaseOptions options, boolean feasible, List<Goal> extension) {
            this(original, next, options, feasible, extension, original.productionMinima);
        }
        private PortfolioProblem(PortfolioProblem original, JointSelection next, ProductionPurchaseOptions options, boolean feasible,
                List<Goal> extension, List<ProductionMinimum> minima) {
            options.validate(next.purchases());
            var expected = new ProductionChainAllocation(original.basis, List.of(), Map.of(), Map.of(), ProductionPlanningResult.EMPTY)
                    .withPurchases(ProductionPurchaseOptions.arrivals(next.purchases())).basis;
            if (!expected.equals(next.next().basis) || !original.arrivals.equals(next.next().arrivals)
                    || !original.reservations.equals(next.next().labourReservations))
                throw new IllegalArgumentException("portfolio witness belongs to another physical basis");
            if (feasible && (!original.incumbentFeasible || next != original.incumbent) && (next.next().goals.size() < original.accepted.size()
                    || !next.next().goals.subList(0, original.accepted.size()).equals(original.accepted)))
                throw new IllegalArgumentException("portfolio witness does not retain its full obligations");
            purchaseOptions = options;
            basis = original.basis;
            var hard = new ArrayList<>(original.accepted); hard.addAll(extension); accepted = List.copyOf(hard);
            arrivals = original.arrivals; reservations = original.reservations;
            requests = original.requests; fixedConsumer = original.fixedConsumer; incumbent = next;
            productionMinima = List.copyOf(minima);
            incumbentFeasible = feasible && productionMinima.stream().allMatch(minimum -> minimum.satisfied(next.next().plannedProcesses()));
            key = new Key(basis, accepted, arrivals, reservations, requests, fixedConsumer, next.nearTerm(), next.quantities(), next.serviceAssignments(), purchaseOptions,
                    next.purchases(), next.next().releases(), next.next().expenditure().orElseThrow(), incumbentFeasible, productionMinima);
        }
        public PortfolioProblem withProductionMinima(List<ProductionMinimum> minima) {
            minima = List.copyOf(minima);
            var declared = basis.processes().stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet());
            if (minima.size() > 4096 || minima.stream().map(ProductionMinimum::identity).distinct().count() != minima.size()
                    || minima.stream().anyMatch(minimum -> !declared.containsAll(minimum.processes().keySet())))
                throw new IllegalArgumentException("retained production lost its exact processes");
            return new PortfolioProblem(this, incumbent, purchaseOptions, incumbentFeasible, List.of(), minima);
        }
        public PortfolioProblem withIncumbent(JointSelection next) { return new PortfolioProblem(this, next); }
        /** Source exports selected after household allocation retain their exact
         * extra goals, without fixing the free household roots or rebuying supply. */
        public PortfolioProblem withFinished(JointSelection selected, ProductionChainAllocation finished) {
            var prior = selected.next();
            if (!prior.basis.equals(finished.basis) || !prior.arrivals.equals(finished.arrivals)
                    || !prior.labourReservations.equals(finished.labourReservations) || finished.goals.size() < prior.goals.size()
                    || !finished.goals.subList(0, prior.goals.size()).equals(prior.goals))
                throw new IllegalArgumentException("export extension changed its selected physical basis");
            var retained = new JointSelection(finished, selected.quantities(), selected.requestedCoverageComplete(), selected.nearTerm(),
                    selected.query(), selected.serviceAssignments(), selected.purchases());
            return new PortfolioProblem(this, retained, purchaseOptions, true, finished.goals.subList(prior.goals.size(), finished.goals.size()));
        }
        public PortfolioProblem withPurchaseOptions(ProductionPurchaseOptions options) {
            if (options.lots().stream().anyMatch(lot -> !basis.stock().containsKey(lot.offer().item())))
                throw new IllegalArgumentException("unknown optional purchase commodity");
            return new PortfolioProblem(this, incumbent, options, incumbentFeasible);
        }
        private PortfolioProblem(ProductionChainAllocation prefix, List<Request> total, List<Request> due, JointSelection incumbent,
                ProductionChainAllocation finished) {
            basis = prefix.basis; arrivals = prefix.arrivals; reservations = prefix.labourReservations;
            purchaseOptions = ProductionPurchaseOptions.NONE;
            productionMinima = List.of();
            var hard = new ArrayList<>(prefix.goals);
            var remainder = new ArrayList<Request>();
            // Retain actual export/reserve obligations, not the previously
            // maximized household quantities between prefix and this suffix.
            hard.addAll(finished.goals.subList(incumbent.next().goals.size(), finished.goals.size()));
            fixedConsumer = incumbent.nearTerm();
            for (var request : due) {
                long quantity = fixedConsumer.getOrDefault(request.item(), 0L);
                if (quantity > 0) {
                    hard.add(new Goal(request.item(), quantity, request.deadline(), request.allowed(), false,
                            prefix.outcome.carry().getOrDefault(request.item(), List.of())));
                }
            }
            for (var request : total) remainder.add(new Request(request.item(),
                    Math.max(0, request.maximum() - fixedConsumer.getOrDefault(request.item(), 0L)), request.deadline(), request.allowed(), request.priority()));
            accepted = List.copyOf(hard); requests = List.copyOf(remainder);
            this.incumbent = new JointSelection(finished, incumbent.quantities(), incumbent.requestedCoverageComplete(), fixedConsumer,
                    incumbent.query(), incumbent.serviceAssignments(), incumbent.purchases());
            incumbentFeasible = true;
            key = new Key(basis, accepted, arrivals, reservations, requests, fixedConsumer, incumbent.nearTerm(), incumbent.quantities(), incumbent.serviceAssignments(), purchaseOptions, incumbent.purchases(),
                    finished.releases(), finished.expenditure().orElseThrow(), incumbentFeasible, productionMinima);
        }
        private PortfolioProblem(ProductionChainAllocation prefix, List<Request> total, List<Requirement> required) {
            if (!prefix.goals.isEmpty() || !prefix.outcome.planned().isEmpty())
                throw new IllegalArgumentException("capture full requirements before selecting a production branch");
            if (required.size() > 256 || required.stream().map(Requirement::key).distinct().count() != required.size()
                    || total.size() > 256 || total.stream().map(Request::item).distinct().count() != total.size()
                    || total.stream().anyMatch(request -> !prefix.basis.stock().containsKey(request.item()))
                    || required.stream().anyMatch(requirement -> !prefix.basis.stock().containsKey(requirement.request().item())))
                throw new IllegalArgumentException("invalid complete portfolio requirements");
            basis = prefix.basis; arrivals = prefix.arrivals; reservations = prefix.labourReservations;
            purchaseOptions = ProductionPurchaseOptions.NONE;
            productionMinima = List.of();
            accepted = required.stream().map(Requirement::request).map(request -> new Goal(request.item(), request.maximum(),
                    request.deadline(), request.allowed(), false)).toList();
            var consumer = new TreeMap<String, Long>();
            required.stream().filter(Requirement::consumer).map(Requirement::request)
                    .forEach(request -> consumer.merge(request.item(), request.maximum(), Math::addExact));
            var maxima = new TreeMap<String, Long>(); total.forEach(request -> maxima.put(request.item(), request.maximum()));
            if (consumer.entrySet().stream().anyMatch(entry -> entry.getValue() > maxima.getOrDefault(entry.getKey(), 0L)))
                throw new IllegalArgumentException("required consumer service exceeds its total demand");
            var roots = total.stream().collect(java.util.stream.Collectors.toMap(Request::item, request -> request));
            if (required.stream().filter(Requirement::consumer).map(Requirement::request).anyMatch(request -> {
                var root = roots.get(request.item());
                return root == null || request.deadline() > root.deadline() || !root.allowed().containsAll(request.allowed());
            })) throw new IllegalArgumentException("required consumer service differs from its captured root");
            fixedConsumer = Map.copyOf(consumer);
            requests = total.stream().map(request -> new Request(request.item(), request.maximum() - consumer.getOrDefault(request.item(), 0L),
                    request.deadline(), request.allowed(), request.priority())).toList();
            incumbent = new JointSelection(prefix, Map.of(), true);
            // A nonempty hard problem has no executable seed until the same
            // search satisfies its complete obligations, including purchases.
            incumbentFeasible = required.isEmpty();
            key = new Key(basis, accepted, arrivals, reservations, requests, fixedConsumer, Map.of(), Map.of(), Map.of(), purchaseOptions, List.of(),
                    List.of(), prefix.expenditure().orElseThrow(), incumbentFeasible, productionMinima);
        }
        @Override public boolean equals(Object other) { return other instanceof PortfolioProblem problem && key.equals(problem.key); }
        @Override public int hashCode() { return key.hashCode(); }
        public Map<String, Long> maximum() {
            var result = new TreeMap<String, Long>();
            requests.forEach(request -> result.put(request.item(), Math.addExact(request.maximum(), fixedConsumer.getOrDefault(request.item(), 0L))));
            return Map.copyOf(result);
        }
        JointSelection selection(ProductionPlanningResult outcome, Map<String, Long> quantities, String query,
                List<ProductionPurchaseOptions.Choice> purchases) {
            purchaseOptions.validate(purchases);
            var goals = new ArrayList<>(accepted);
            requests.forEach(request -> {
                long amount = quantities.getOrDefault(request.item(), 0L);
                if (amount > 0) goals.add(new Goal(request.item(), amount, request.deadline(), request.allowed(), false));
            });
            var total = new TreeMap<>(quantities); fixedConsumer.forEach((item, amount) -> total.merge(item, amount, Math::addExact));
            var selected = new ProductionChainAllocation(basis, goals, arrivals, reservations, outcome)
                    .withPurchases(ProductionPurchaseOptions.arrivals(purchases));
            return new JointSelection(selected, total, outcome.requestedCoverageComplete(), fixedConsumer, Optional.of(query), Map.of(), purchases);
        }
    }
    public PortfolioProblem portfolioProblem(List<Request> total, List<Request> due, JointSelection incumbent, ProductionChainAllocation finished) {
        return new PortfolioProblem(this, total, due, incumbent, finished);
    }
    public PortfolioProblem requiredPortfolio(List<Request> total, List<Requirement> required) {
        return new PortfolioProblem(this, total, required);
    }
    /** Secure the attainable near-term portion before optimizing the remaining
     * horizon. Both passes share the same stock, labour, calendars and accepted
     * dated goals; the early quantity is subtracted, never counted twice. */
    public JointSelection allocateWithDeadlines(List<Request> total, List<Request> due) {
        return allocateWithDeadlines(total, due, ProductionChainAllocation::allocateAll);
    }
    JointSelection allocateWithDeadlines(List<Request> total, List<Request> due,
            java.util.function.BiFunction<ProductionChainAllocation, List<Request>, JointSelection> allocate) {
        var byItem = total.stream().collect(java.util.stream.Collectors.toMap(Request::item, value -> value));
        for (var request : due) {
            var target = byItem.get(request.item());
            if (target == null || request.maximum() > target.maximum() || request.deadline() > target.deadline()
                    || !target.allowed().containsAll(request.allowed()))
                throw new IllegalArgumentException("near-term demand must be a dated subset of its total requirement");
        }
        if (due.isEmpty()) return allocate.apply(this, total);
        var early = allocate.apply(this, due);
        var remaining = total.stream().map(request -> new Request(request.item(),
                request.maximum() - early.quantities().getOrDefault(request.item(), 0L),
                request.deadline(), request.allowed(), request.priority())).filter(request -> request.maximum() > 0).toList();
        JointSelection later;
        try { later = allocate.apply(early.next(), remaining); }
        catch (ProductionPlanningIncomplete incomplete) {
            // The second calculation owns no witness of its own, but that must
            // not erase the already feasible dated prefix. Its stock, work and
            // calendars stay committed; nothing is granted to the remainder.
            if (early.quantities().values().stream().noneMatch(quantity -> quantity > 0)) throw incomplete;
            return new JointSelection(early.next(), early.quantities(), false, early.quantities());
        }
        var covered = new TreeMap<>(later.quantities()); early.quantities().forEach((item, count) -> covered.merge(item, count, Math::addExact));
        return new JointSelection(later.next(), covered, early.requestedCoverageComplete() && later.requestedCoverageComplete(), early.quantities());
    }
    public JointSelection allocateAll(List<Request> requests) {
        return allocateAll(requests, false);
    }
    /** Admission needs the complete dated group, not merely useful output. */
    public JointSelection allocateRequiredAll(List<Request> requests) {
        return allocateAll(requests, true);
    }
    private JointSelection allocateAll(List<Request> requests, boolean required) {
        if (requests.size() > 256 || requests.stream().map(Request::item).distinct().count() != requests.size()
                || requests.stream().anyMatch(r -> !basis.stock().containsKey(r.item()))) throw new IllegalArgumentException("invalid joint production roots");
        if (requests.isEmpty()) return new JointSelection(this, Map.of(), true);
        var result = BatchProductionPlanning.solveAll(basis, goals, requests, arrivals, labourReservations, outcome.carry(), required);
        var accepted = new ArrayList<>(goals);
        requests.forEach(r -> {
            long amount = result.quantities().getOrDefault(r.item(), 0L);
            if (amount > 0) accepted.add(new Goal(r.item(), amount, r.deadline(), r.allowed(), false, outcome.carry().getOrDefault(r.item(), List.of())));
        });
        return new JointSelection(new ProductionChainAllocation(basis, accepted, arrivals, labourReservations, result.outcome()),
                result.quantities(), result.outcome().requestedCoverageComplete(), Map.of(), Optional.of(result.query()));
    }
    public Selection allocate(String item, long maximum, long deadline, Set<String> allowed) {
        return allocate(item, maximum, deadline, allowed, false);
    }
    public Selection allocateNewOutput(String item, long maximum, long deadline, Set<String> allowed) {
        return allocate(item, maximum, deadline, allowed, true);
    }
    private Selection allocate(String item, long maximum, long deadline, Set<String> allowed, boolean fresh) {
        if (!basis.stock().containsKey(item) || maximum < 0 || deadline < 0) throw new IllegalArgumentException("invalid production request");
        if (maximum == 0) return new Selection(this, 0, 0, true);
        if (!possibleMaterials().contains(item)) return new Selection(this, 0, 0, true);
        var request = new Goal(item, maximum, deadline, allowed, fresh, outcome.carry().getOrDefault(item, List.of()));
        var result = BatchProductionPlanning.solve(basis, goals, request, arrivals, labourReservations);
        if (result.quantity() == 0) return new Selection(new ProductionChainAllocation(basis, goals, arrivals, labourReservations, result), 0, 0, result.requestedCoverageComplete());
        var accepted = new ArrayList<>(goals); accepted.add(new Goal(item, result.quantity(), fresh ? Math.min(deadline, result.requestReady()) : deadline,
                allowed, fresh, request.carry()));
        return new Selection(new ProductionChainAllocation(basis, accepted, arrivals, labourReservations, result), result.quantity(), result.existingStock(), result.requestedCoverageComplete());
    }
    /** Optimistic material closure proves absence only. Ignore deadlines,
     * scopes, allowed recipes, spent capacity, labour and heat here: those
     * restrictions remain the batch planner's responsibility for every positive case.
     * A hypothetical earlier allocation may be rearranged or retain a leftover. */
    private Set<String> possibleMaterials() {
        var ready = possibleMaterials;
        if (ready != null) return ready;
        var seeds = new HashMap<String, Long>();
        basis.stock().forEach((item, count) -> { if (count > 0) seeds.put(item, 1L); });
        basis.haul().ifPresent(haul -> haul.inbound().forEach(load -> seeds.put(load.item(), 1L)));
        basis.local().values().forEach(local -> {
            local.inputs().forEach((item, count) -> { if (count > 0) seeds.put(item, 1L); });
            local.fuels().forEach((item, count) -> { if (count > 0) seeds.put(item, 1L); });
        });
        arrivals.forEach((item, lots) -> { if (lots.stream().anyMatch(lot -> lot.quantity() > 0)) seeds.put(item, 1L); });
        basis.purchases().forEach((item, lots) -> { if (lots.stream().anyMatch(lot -> lot.quantity() > 0)) seeds.put(item, 1L); });
        outcome.carry().forEach((item, lots) -> { if (lots.stream().anyMatch(lot -> lot.quantity() > 0)) seeds.put(item, 1L); });
        ready = ProductionReachability.items(basis.processes(), seeds, Map.of(), Long.MAX_VALUE);
        possibleMaterials = ready;
        return ready;
    }
    public record DatedSelection(Selection lot, long afterTicks) { }
    public DatedSelection dateNewOutput(String item, Selection feasible, long deadline, Set<String> allowed) {
        if (feasible.quantity() <= 0) throw new IllegalArgumentException("an export date requires a nonempty lot");
        // The accepted material witness includes all upstream arrival/processing dates.
        return new DatedSelection(feasible, feasible.next().outcome.requestReady());
    }
    public long sourceReleaseTick(String item, Selection selection, long deadline) {
        return selection.next().outcome.requestReady();
    }
}
