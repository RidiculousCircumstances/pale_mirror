package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;
import org.pcollections.TreePMap;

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
    private TreePMap<String, TreePMap<String, Long>> localInputs, localFuels;
    private TreePMap<String, Long> operating;
    private final List<SupplyPlanner.Process> processes;
    private final Map<String, Long> prices;
    private FiniteProductionCapacity.Budget finite;
    private TreePMap<String, Long> existing, used, heat, produced;
    private ProductionLabour labour;
    private TreePMap<String, TreePMap<Long, Long>> buffered;
    private TreePMap<String, TreePMap<Long, Long>> arrivals = TreePMap.empty();
    private TreePMap<String, PlannedProcess> planned;

    public ProductionChainAllocation(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, Long> usedRecipes, Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices) {
        this(processes, stock, usedRecipes, labour, heat, prices, Map.of());
    }
    public ProductionChainAllocation(List<SupplyPlanner.Process> processes, Map<String, Long> stock,
            Map<String, Long> usedRecipes, Map<String, Long> labour, Map<String, Long> heat, Map<String, Long> prices,
            Map<String, ProcessStock> local) {
        this.processes = List.copyOf(processes); this.prices = Map.copyOf(prices);
        this.local = Map.copyOf(local); localInputs = TreePMap.empty(); localFuels = TreePMap.empty(); operating = TreePMap.empty();
        finite = new FiniteProductionCapacity.Budget(processes);
        processes.forEach(process -> finite.consume(process, 0, usedRecipes.getOrDefault(process.id(), 0L)));
        this.existing = TreePMap.from(stock); this.buffered = TreePMap.empty(); this.used = TreePMap.from(usedRecipes);
        this.planned = TreePMap.empty();
        this.labour = new ProductionLabour(processes, labour); this.heat = TreePMap.from(heat); this.produced = TreePMap.empty();
        var scopes = new HashMap<String, ProcessStock>();
        local.forEach((id, value) -> {
            if (processes.stream().noneMatch(process -> process.id().equals(id)) || !stock.keySet().containsAll(value.inputs().keySet())
                    || !stock.keySet().containsAll(value.fuels().keySet())) throw new IllegalArgumentException("foreign process stock");
            var prior = scopes.putIfAbsent(value.scope(), value);
            if (prior != null && !prior.equals(value)) throw new IllegalArgumentException("inconsistent process scope");
            if (prior == null) {
                localInputs = localInputs.plus(value.scope(), TreePMap.from(value.inputs()));
                localFuels = localFuels.plus(value.scope(), TreePMap.from(value.fuels()));
                operating = operating.plus(value.scope(), value.operatingTicks());
            }
            this.heat = this.heat.plus(value.scope(), value.heat());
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
            operating = operating.plus(scope.scope(), Math.subtractExact(operating.get(scope.scope()), consumed));
        }
    }
    private ProductionChainAllocation(ProductionChainAllocation source) {
        processes = source.processes; prices = source.prices; local = source.local;
        // Branches share immutable roots. Updating a branch copies only the
        // changed tree path; rejecting or accepting it never copies the whole budget.
        copy(source);
    }
    /** Reserve the already backed domestic workload before pricing any exports. */
    public ProductionChainAllocation reserveLabour(Map<String, Long> backedRecipes) {
        var next = new ProductionChainAllocation(this);
        for (var process : processes) next.labour = next.labour.allocate(process,
                process.labourTicks(backedRecipes.getOrDefault(process.id(), 0L))).orElseThrow();
        return next;
    }

    /** Shipment receipts can fund inputs only after delivery. Unlike surplus
     * from local batches, a receipt is never freshly produced export stock. */
    public ProductionChainAllocation withArrivals(Map<String, List<SupplyPlanner.Arrival>> deliveries) {
        if (deliveries.isEmpty()) return this;
        var draft = new ProductionChainAllocation(this);
        deliveries.forEach((item, entries) -> {
            if (!existing.containsKey(item)) return;
            var byDate = draft.arrivals.getOrDefault(item, TreePMap.empty());
            for (var entry : entries) byDate = byDate.plus(entry.afterTicks(), Math.addExact(
                    byDate.getOrDefault(entry.afterTicks(), 0L), entry.quantity()));
            draft.arrivals = draft.arrivals.plus(item, byDate);
        });
        return draft;
    }

    /** Private sensitivity trial over existing, scoped machines. */
    public ProductionChainAllocation withAdditionalHeat(Set<String> stations, long ticks) {
        if (ticks <= 0 || !operating.keySet().containsAll(stations))
            throw new IllegalArgumentException("expected positive heat for known workstations");
        var draft = new ProductionChainAllocation(this);
        for (var station : stations)
            draft.heat = draft.heat.plus(station, Math.addExact(ticks, draft.heat.getOrDefault(station, 0L)));
        return draft;
    }

    public Map<String, Long> additionalProduction() { return Map.copyOf(produced); }
    public List<PlannedProcess> plannedProcesses() { return List.copyOf(planned.values()); }

    /** Source quotations price new output. Stock already earmarked for another
     * purpose, including predicted receipts, cannot be sold a second time. */
    public Selection allocateNewOutput(String item, long maximum, long deadline, Set<String> allowed) {
        var production = forNewOutput(item);
        var selected = production.allocate(item, maximum, deadline, allowed);
        return selected.quantity() == 0 ? new Selection(this, 0, 0) : restoreHeldStock(item, selected);
    }

    private ProductionChainAllocation forNewOutput(String item) {
        var production = new ProductionChainAllocation(this);
        production.existing = existing.plus(item, 0L);
        production.arrivals = arrivals.minus(item);
        return production;
    }

    private Selection restoreHeldStock(String item, Selection selected) {
        selected.next().existing = selected.next().existing.plus(item, existing.get(item));
        if (arrivals.containsKey(item)) selected.next().arrivals = selected.next().arrivals.plus(item, arrivals.get(item));
        return selected;
    }

    public record DatedSelection(Selection lot, long afterTicks) { }

    /** Advance a feasible assembled lot to a proven release date. Each trial sizes only
     * the already selected quantity. Retain the allocation that proves that date, since
     * an earlier release can require a different input source or fuel. */
    public DatedSelection dateNewOutput(String item, Selection feasible, long deadline, Set<String> allowed) {
        if (feasible.quantity() <= 0) throw new IllegalArgumentException("an export date requires a nonempty lot");
        var basis = forNewOutput(item);
        long first = 0, last = deadline;
        while (first < last) {
            long at = first + (last - first) / 2;
            var draft = new ProductionChainAllocation(basis);
            if (draft.supply(item, feasible.quantity(), at, Set.of(), Optional.of(allowed))) {
                feasible = restoreHeldStock(item, new Selection(draft, feasible.quantity(), 0));
                last = at;
            } else first = at + 1;
        }
        return new DatedSelection(feasible, last);
    }

    /** Delivery can start when the lot selected by allocateNewOutput is ready.
     * Sibling sources already allocated to later domestic work do not delay this lot. */
    public long sourceReleaseTick(String item, Selection selection, long deadline) {
        long latest = 0, remaining = selection.quantity();
        var prior = buffered.get(item);
        if (prior != null) for (var release : prior.headMap(deadline, true).entrySet()) {
            if (remaining == 0) break;
            if (release.getValue() == 0) continue;
            remaining -= Math.min(remaining, release.getValue());
            latest = Math.max(latest, release.getKey());
        }
        if (remaining > 0) for (var process : processes) {
            if (!process.product().equals(item)) continue;
            long batches = selection.next().used.getOrDefault(process.id(), 0L);
            if (batches > used.getOrDefault(process.id(), 0L))
                latest = Math.max(latest, process.completionTicks(batches));
        }
        return latest;
    }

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
            if (scope != null) needed -= takeLocal(false, scope.scope(), entry.getKey(), needed);
            if (!supply(entry.getKey(), needed, inputDeadline, ancestors, Optional.empty())) return false;
        }
        String heatKey = scope == null ? process.id() : scope.scope();
        long neededHeat = Math.multiplyExact(batches, process.burnTicksPerBatch()), storedHeat = heat.getOrDefault(heatKey, 0L);
        var fuelInputs = new TreeMap<String, Long>();
        if (scope != null) for (var fuel : new TreeMap<>(process.fuels()).entrySet()) {
            if (storedHeat >= neededHeat) break;
            long count = takeLocal(true, scope.scope(), fuel.getKey(), Math.ceilDiv(neededHeat - storedHeat, fuel.getValue()));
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
        var staff = labour.allocate(process, work);
        if (staff.isEmpty()) return false;
        labour = staff.orElseThrow();
        // Recursive inputs may have consumed the same finite tool pool.
        if (!finite.permits(process, prior, batches) || scope != null && service > operating.get(scope.scope())) return false;
        finite.consume(process, prior, batches);
        if (scope != null) operating = operating.plus(scope.scope(), Math.subtractExact(operating.get(scope.scope()), service));
        heat = heat.plus(heatKey, storedHeat - neededHeat); used = used.plus(process.id(), total);
        long output = Math.multiplyExact(batches, process.outputPerBatch());
        // A future surplus is not present stock. Keep its accepted latest release
        // bound so another branch cannot spend it before that production deadline.
        var releases = buffered.getOrDefault(process.product(), TreePMap.empty());
        buffered = buffered.plus(process.product(), releases.plus(deadline, Math.addExact(releases.getOrDefault(deadline, 0L), output)));
        produced = produced.plus(process.product(), Math.addExact(produced.getOrDefault(process.product(), 0L), output));
        var priorPlan = planned.get(process.id());
        var materials = new TreeMap<String, Long>();
        process.inputs().forEach((kind, count) -> materials.put(kind, Math.multiplyExact(batches, count)));
        if (priorPlan != null) {
            priorPlan.inputs().forEach((kind, count) -> materials.merge(kind, count, Math::addExact));
            priorPlan.fuels().forEach((kind, count) -> fuelInputs.merge(kind, count, Math::addExact));
        }
        planned = planned.plus(process.id(), new PlannedProcess(process.id(), process.product(),
                Math.addExact(priorPlan == null ? 0 : priorPlan.batches(), batches), materials, fuelInputs));
        return true;
    }
    private static long operatingTime(SupplyPlanner.Process process, long recipes) {
        return recipes == 0 ? 0 : Math.addExact(process.firstOutputDelayTicks(),
                Math.multiplyExact(Math.ceilDiv(recipes, process.recipesPerOperation()) - 1, process.operationTicks()));
    }
    private long takeLocal(boolean fuel, String scope, String kind, long wanted) {
        var scopes = fuel ? localFuels : localInputs;
        var stock = scopes.get(scope);
        long taken = Math.min(wanted, stock.getOrDefault(kind, 0L));
        if (taken > 0) {
            var changed = scopes.plus(scope, stock.plus(kind, Math.subtractExact(stock.get(kind), taken)));
            if (fuel) localFuels = changed; else localInputs = changed;
        }
        return taken;
    }
    private long take(String item, long quantity, long deadline) {
        long held = Math.min(quantity, existing.get(item)); existing = existing.plus(item, Math.subtractExact(existing.get(item), held));
        long remaining = quantity - held;
        var deliveries = arrivals.get(item);
        if (deliveries != null && remaining > 0) {
            var changed = deliveries;
            for (var entry : deliveries.headMap(deadline, true).entrySet()) {
                long taken = Math.min(remaining, entry.getValue());
                changed = taken == entry.getValue() ? changed.minus(entry.getKey()) : changed.plus(entry.getKey(), entry.getValue() - taken);
                remaining -= taken;
                if (remaining == 0) break;
            }
            arrivals = arrivals.plus(item, changed);
        }
        var releases = buffered.get(item);
        if (releases != null && remaining > 0) {
            var changed = releases;
            for (var entry : releases.headMap(deadline, true).entrySet()) {
                long made = Math.min(remaining, entry.getValue());
                changed = changed.plus(entry.getKey(), entry.getValue() - made); remaining -= made;
                if (remaining == 0) break;
            }
            buffered = buffered.plus(item, changed);
        }
        return remaining;
    }
    private void copy(ProductionChainAllocation source) {
        operating = source.operating; existing = source.existing; buffered = source.buffered; arrivals = source.arrivals;
        finite = new FiniteProductionCapacity.Budget(source.finite);
        localInputs = source.localInputs; localFuels = source.localFuels;
        used = source.used; labour = source.labour; heat = source.heat; produced = source.produced; planned = source.planned;
    }
}
