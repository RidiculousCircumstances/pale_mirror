package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Finite hypothetical local production. A failed branch spends neither stock nor shared labour in the accepted draft. */
public final class ProductionChainAllocation {
    public record Selection(ProductionChainAllocation next, long quantity, long existingStock) { }
    /** The actual accepted branch, including its fuel dependency. It is advice,
     * not ownership of either present materials or future output. */
    public record PlannedProcess(String process, String product, long batches,
            Map<String, Long> inputs, Map<String, Long> fuels) {
        public PlannedProcess { inputs = Map.copyOf(inputs); fuels = Map.copyOf(fuels); }
    }
    /** Material is usable only by processes bound to this physical scope. Two
     * recipe alternatives at one workplace share the same finite local stock. */
    public record ProcessStock(String scope, Map<String, Long> inputs, Map<String, Long> fuels, long heat, long operatingTicks) {
        /** A local stock scope need not declare a machine calendar. */
        public ProcessStock(String scope, Map<String, Long> inputs, Map<String, Long> fuels, long heat) {
            this(scope, inputs, fuels, heat, Long.MAX_VALUE);
        }
        public ProcessStock {
            inputs = Map.copyOf(inputs); fuels = Map.copyOf(fuels);
            if (scope.isBlank() || heat < 0 || operatingTicks < 0 || inputs.values().stream().anyMatch(n -> n < 0)
                    || fuels.values().stream().anyMatch(n -> n < 0)) throw new IllegalArgumentException("invalid process stock");
        }
    }
    private final Map<String, ProcessStock> local;
    private final Map<String, Map<String, Long>> localInputs, localFuels;
    private final Map<String, Long> operating;
    private final List<SupplyPlanner.Process> processes;
    private final Map<String, Long> prices;
    private FiniteProductionCapacity.Budget finite;
    private final Map<String, Long> existing, used, labour, heat, produced;
    private final Map<String, NavigableMap<Long, Long>> buffered;
    private final Map<String, PlannedProcess> planned;

    public ProductionChainAllocation(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, Long> usedRecipes, Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices) {
        this(processes, stock, usedRecipes, labour, heat, prices, Map.of());
    }
    public ProductionChainAllocation(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, Long> usedRecipes, Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices,
            Map<String, ProcessStock> local) {
        this.processes = List.copyOf(processes); this.prices = Map.copyOf(prices);
        this.local = Map.copyOf(local); localInputs = new TreeMap<>(); localFuels = new TreeMap<>(); operating = new TreeMap<>();
        finite = new FiniteProductionCapacity.Budget(processes);
        processes.forEach(process -> finite.consume(process, 0, usedRecipes.getOrDefault(process.id(), 0L)));
        this.existing = new TreeMap<>(stock); this.buffered = new TreeMap<>(); this.used = new HashMap<>(usedRecipes);
        this.planned = new TreeMap<>();
        this.labour = new TreeMap<>(labour); this.heat = new HashMap<>(heat); this.produced = new TreeMap<>();
        var scopes = new HashMap<String, ProcessStock>();
        local.forEach((id, value) -> {
            if (processes.stream().noneMatch(process -> process.id().equals(id)) || !stock.keySet().containsAll(value.inputs().keySet())
                    || !stock.keySet().containsAll(value.fuels().keySet())) throw new IllegalArgumentException("foreign process stock");
            var prior = scopes.putIfAbsent(value.scope(), value);
            if (prior != null && !prior.equals(value)) throw new IllegalArgumentException("inconsistent process scope");
            localInputs.putIfAbsent(value.scope(), new TreeMap<>(value.inputs()));
            localFuels.putIfAbsent(value.scope(), new TreeMap<>(value.fuels()));
            operating.putIfAbsent(value.scope(), value.operatingTicks());
            this.heat.put(value.scope(), value.heat());
        });
        if (processes.size() > 256 || stock.size() > 256 || !stock.keySet().equals(prices.keySet())
                || stock.values().stream().anyMatch(n -> n < 0) || usedRecipes.values().stream().anyMatch(n -> n < 0)
                || labour.values().stream().anyMatch(n -> n < 0) || heat.values().stream().anyMatch(n -> n < 0))
            throw new IllegalArgumentException("invalid local production allocation");
        for (var process : processes) {
            var scope = local.get(process.id());
            if (scope == null) continue;
            long consumed = operatingTime(process, usedRecipes.getOrDefault(process.id(), 0L));
            if (consumed > operating.get(scope.scope())) throw new IllegalArgumentException("used recipes exceed machine calendar");
            operating.merge(scope.scope(), -consumed, Math::addExact);
        }
    }
    private ProductionChainAllocation(ProductionChainAllocation source) {
        processes = source.processes; prices = source.prices; local = source.local;
        localInputs = copyLocal(source.localInputs); localFuels = copyLocal(source.localFuels);
        operating = new TreeMap<>(source.operating);
        finite = new FiniteProductionCapacity.Budget(source.finite);
        existing = new TreeMap<>(source.existing); buffered = copyBuffer(source.buffered); used = new HashMap<>(source.used);
        planned = new TreeMap<>(source.planned);
        labour = new TreeMap<>(source.labour); heat = new HashMap<>(source.heat); produced = new TreeMap<>(source.produced);
    }
    public Map<String, Long> additionalProduction() { return Map.copyOf(produced); }
    public List<PlannedProcess> plannedProcesses() { return List.copyOf(planned.values()); }

    public Selection allocate(String item, long maximum, long deadline, Set<String> allowedFinalProcesses) {
        if (!existing.containsKey(item) || maximum < 0 || deadline < 0) throw new IllegalArgumentException("invalid production request");
        long low = 0, high = maximum; var accepted = this;
        while (low < high) {
            long middle = low + Math.ceilDiv(high - low, 2);
            var draft = new ProductionChainAllocation(this);
            if (draft.supply(item, middle, deadline, Set.of(), Optional.of(allowedFinalProcesses))) { low = middle; accepted = draft; }
            else high = middle - 1;
        }
        return new Selection(accepted, low, existing.get(item) - accepted.existing.get(item));
    }

    private boolean supply(String item, long quantity, long deadline, Set<String> ancestors, Optional<Set<String>> allowed) {
        if (quantity == 0) return true;
        if (deadline < 0 || ancestors.contains(item) || ancestors.size() >= 256) return false;
        long needed = take(item, quantity, deadline);
        if (needed == 0) return true;
        var chain = new HashSet<>(ancestors); chain.add(item);
        for (var process : processes.stream().filter(p -> p.product().equals(item)
                && allowed.map(ids -> ids.contains(p.id())).orElse(true)).sorted(Comparator.comparing(SupplyPlanner.Process::id)).toList()) {
            long already = used.getOrDefault(process.id(), 0L);
            long batches = Math.min(Math.ceilDiv(needed, process.outputPerBatch()), process.recipesAvailableBy(deadline) - already);
            if (batches <= 0) continue;
            var trial = new ProductionChainAllocation(this);
            if (!trial.produce(process, batches, deadline, chain)) {
                // Several independent workplaces can each back only part of the
                // root. Keep the largest feasible contribution, then try peers.
                long low = 0, high = batches - 1; trial = null;
                while (low < high) {
                    long middle = low + Math.ceilDiv(high - low, 2);
                    var candidate = new ProductionChainAllocation(this);
                    if (candidate.produce(process, middle, deadline, chain)) { low = middle; trial = candidate; }
                    else high = middle - 1;
                }
                if (low == 0) continue;
                if (trial == null) { trial = new ProductionChainAllocation(this); if (!trial.produce(process, low, deadline, chain)) continue; }
            }
            copy(trial); needed = take(item, needed, deadline);
            if (needed == 0) return true;
        }
        return false;
    }
    private boolean produce(SupplyPlanner.Process process, long batches, long deadline, Set<String> ancestors) {
        long prior = used.getOrDefault(process.id(), 0L), total = Math.addExact(prior, batches);
        if (total > process.recipesAvailableBy(deadline) || !finite.permits(process, prior, batches)) return false;
        // Inputs must precede this operation. A future harvest at the horizon cannot feed an earlier bake.
        long ownDuration = Math.addExact(process.firstOutputDelayTicks(),
                Math.multiplyExact(Math.ceilDiv(batches, process.recipesPerOperation()) - 1, process.operationTicks()));
        long inputDeadline = deadline - ownDuration;
        var scope = local.get(process.id());
        long service = Math.subtractExact(operatingTime(process, total), operatingTime(process, prior));
        if (scope != null && service > operating.get(scope.scope())) return false;
        for (var entry : process.inputs().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            long needed = Math.multiplyExact(batches, entry.getValue());
            if (scope != null) needed -= takeLocal(localInputs.get(scope.scope()), entry.getKey(), needed);
            if (!supply(entry.getKey(), needed, inputDeadline, ancestors, Optional.empty())) return false;
        }
        String heatKey = scope == null ? process.id() : scope.scope();
        long neededHeat = Math.multiplyExact(batches, process.burnTicksPerBatch()), storedHeat = heat.getOrDefault(heatKey, 0L);
        var fuelInputs = new TreeMap<String, Long>();
        if (scope != null) for (var fuel : new TreeMap<>(process.fuels()).entrySet()) {
            if (storedHeat >= neededHeat) break;
            long count = takeLocal(localFuels.get(scope.scope()), fuel.getKey(), Math.ceilDiv(neededHeat - storedHeat, fuel.getValue()));
            if (count > 0) {
                storedHeat = Math.addExact(storedHeat, Math.multiplyExact(count, fuel.getValue()));
                fuelInputs.merge(fuel.getKey(), count, Math::addExact);
            }
        }
        if (storedHeat < neededHeat) {
            boolean fuelled = false;
            for (var fuel : process.fuels().entrySet().stream().sorted(Comparator
                    .<Map.Entry<String, Long>>comparingLong(e -> Math.ceilDiv(prices.get(e.getKey()), e.getValue()))
                    .thenComparing(Map.Entry::getKey)).toList()) {
                var draft = new ProductionChainAllocation(this);
                long count = Math.ceilDiv(neededHeat - storedHeat, fuel.getValue());
                if (!draft.supply(fuel.getKey(), count, inputDeadline, ancestors, Optional.empty())) continue;
                copy(draft); fuelInputs.merge(fuel.getKey(), count, Math::addExact);
                storedHeat = Math.addExact(storedHeat, Math.multiplyExact(count, fuel.getValue())); fuelled = true; break;
            }
            if (!fuelled) return false;
        }
        long work = Math.subtractExact(process.labourTicks(total), process.labourTicks(prior));
        if (!process.labourCapacity().isEmpty()) {
            long available = process.labourCapacity().keySet().stream().mapToLong(id -> labour.getOrDefault(id, 0L)).sum();
            if (work > available) return false;
            for (var id : new TreeSet<>(process.labourCapacity().keySet())) {
                long take = Math.min(work, labour.get(id)); labour.merge(id, -take, Math::addExact); work -= take;
            }
        }
        // Recursive inputs may have consumed the same finite tool pool.
        if (!finite.permits(process, prior, batches) || scope != null && service > operating.get(scope.scope())) return false;
        finite.consume(process, prior, batches);
        if (scope != null) operating.merge(scope.scope(), -service, Math::addExact);
        heat.put(heatKey, storedHeat - neededHeat); used.put(process.id(), total);
        long output = Math.multiplyExact(batches, process.outputPerBatch());
        // A future surplus is not present stock. Keep its accepted latest release
        // bound so another branch cannot spend it before that production deadline.
        buffered.computeIfAbsent(process.product(), ignored -> new TreeMap<>()).merge(deadline, output, Math::addExact);
        produced.merge(process.product(), output, Math::addExact);
        var priorPlan = planned.get(process.id());
        var materials = new TreeMap<String, Long>();
        process.inputs().forEach((kind, count) -> materials.put(kind, Math.multiplyExact(batches, count)));
        if (priorPlan != null) {
            priorPlan.inputs().forEach((kind, count) -> materials.merge(kind, count, Math::addExact));
            priorPlan.fuels().forEach((kind, count) -> fuelInputs.merge(kind, count, Math::addExact));
        }
        planned.put(process.id(), new PlannedProcess(process.id(), process.product(),
                Math.addExact(priorPlan == null ? 0 : priorPlan.batches(), batches), materials, fuelInputs));
        return true;
    }
    private static long operatingTime(SupplyPlanner.Process process, long recipes) {
        return recipes == 0 ? 0 : Math.addExact(process.firstOutputDelayTicks(),
                Math.multiplyExact(Math.ceilDiv(recipes, process.recipesPerOperation()) - 1, process.operationTicks()));
    }
    private static long takeLocal(Map<String, Long> stock, String kind, long wanted) {
        long taken = Math.min(wanted, stock.getOrDefault(kind, 0L));
        if (taken > 0) stock.merge(kind, -taken, Math::addExact);
        return taken;
    }
    private static Map<String, Map<String, Long>> copyLocal(Map<String, Map<String, Long>> source) {
        var result = new TreeMap<String, Map<String, Long>>();
        source.forEach((scope, stock) -> result.put(scope, new TreeMap<>(stock))); return result;
    }
    private long take(String item, long quantity, long deadline) {
        long held = Math.min(quantity, existing.get(item)); existing.merge(item, -held, Math::addExact);
        long remaining = quantity - held;
        var releases = buffered.get(item);
        if (releases != null) for (var entry : releases.headMap(deadline, true).entrySet()) {
            long made = Math.min(remaining, entry.getValue());
            entry.setValue(entry.getValue() - made); remaining -= made;
            if (remaining == 0) break;
        }
        return remaining;
    }
    private static Map<String, NavigableMap<Long, Long>> copyBuffer(Map<String, NavigableMap<Long, Long>> source) {
        var copy = new TreeMap<String, NavigableMap<Long, Long>>();
        source.forEach((item, releases) -> copy.put(item, new TreeMap<>(releases))); return copy;
    }
    private void copy(ProductionChainAllocation source) {
        operating.clear(); operating.putAll(source.operating);
        existing.clear(); existing.putAll(source.existing); buffered.clear(); buffered.putAll(copyBuffer(source.buffered));
        finite = new FiniteProductionCapacity.Budget(source.finite);
        localInputs.clear(); localInputs.putAll(copyLocal(source.localInputs));
        localFuels.clear(); localFuels.putAll(copyLocal(source.localFuels));
        used.clear(); used.putAll(source.used); labour.clear(); labour.putAll(source.labour);
        heat.clear(); heat.putAll(source.heat); produced.clear(); produced.putAll(source.produced);
        planned.clear(); planned.putAll(source.planned);
    }
}
