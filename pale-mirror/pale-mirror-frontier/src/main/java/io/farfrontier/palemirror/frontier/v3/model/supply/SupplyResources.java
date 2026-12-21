package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Ephemeral forecast allocation, not inventory custody. Unknown arrivals cannot fund timed output. */
final class SupplyResources {
    private final Map<String, NavigableMap<Long, Long>> available = new HashMap<>();
    private final Map<String, Long> undated = new HashMap<>();
    private final Map<String, Long> unsecuredOutput = new HashMap<>();
    private final Map<String, String> fuels = new HashMap<>();
    private final Map<String, SupplyPlanner.ProcessLimit> limits;
    private final Map<String, List<SupplyPlanner.Process>> selectedConsumers = new HashMap<>();
    private final Map<String, Long> remaining = new HashMap<>();
    private final Map<String, ProductionChainAllocation.PlannedProcess> planned = new TreeMap<>();
    private final Map<String, Long> processReady = new HashMap<>();
    private final Map<String, Long> inputRequirements = new HashMap<>();
    private final Map<String, Long> directUses;
    private final Map<String, Long> urgentInputRequirements = new HashMap<>();
    private ProductionLabour labour;
    private final FiniteProductionCapacity.Budget finite;
    private final Map<String, Map<String, Long>> restartInputs = new TreeMap<>();
    void protect(String product, String resource, long quantity) {
        restartInputs.computeIfAbsent(product, ignored -> new TreeMap<>()).merge(resource, quantity, Math::addExact);
    }
    private final Map<String, Long> recoveryInputs = new TreeMap<>();
    void requireRecovery(String resource, long quantity) { recoveryInputs.put(resource, quantity); }
    void withholdUnsecuredOutput(String item, long quantity) {
        undated.merge(item, -quantity, Math::addExact);
        unsecuredOutput.put(item, quantity);
    }
    long useUnsecuredOutput(String item, long needed) {
        long used = Math.min(needed, unsecuredOutput.getOrDefault(item, 0L));
        if (used > 0) unsecuredOutput.merge(item, -used, Math::addExact);
        return used;
    }
    List<SupplyPlanner.Restart> restarts() {
        var result = new ArrayList<SupplyPlanner.Restart>();
        // Buying a finished recovery input and producing that input are separate
        // alternatives, never a self-dependent recipe requiring its own output.
        recoveryInputs.forEach((item, quantity) -> result.add(new SupplyPlanner.Restart(item, Map.of(item, quantity))));
        restartInputs.forEach((product, inputs) -> result.add(new SupplyPlanner.Restart(product, inputs)));
        return List.copyOf(result);
    }
    private final Map<String, ProductionChainAllocation.ProcessStock> local;
    private final Map<String, Map<String, Long>> localInputs = new HashMap<>(), localFuels = new HashMap<>();
    private final Map<String, Long> localHeat = new HashMap<>(), operating = new HashMap<>();
    record Requirements(Map<String, Long> inputs, Optional<FuelRequirement> fuel, Map<String, Long> heldFuels,
            Map<String, Long> localInputs, Map<String, Long> localFuels) {
        Map<String, Long> fuelQuantities() {
            var result = new TreeMap<>(heldFuels);
            fuel.ifPresent(value -> result.merge(value.item(), value.quantity(), Math::addExact)); return result;
        }
        Map<String, Long> external() {
            var result = new TreeMap<>(inputs); fuelQuantities().forEach((item, quantity) -> result.merge(item, quantity, Math::addExact)); return result;
        }
    }
    private final Map<String, Long> backedRecipes = new TreeMap<>();
    Map<String, Long> backedRecipes() { return Map.copyOf(backedRecipes); }

    long requireInput(String item, long quantity) {
        inputRequirements.merge(item, quantity, Math::addExact);
        return inputRequired(item);
    }
    Map<String, Long> inputRequirements() { return Map.copyOf(inputRequirements); }
    long inputRequired(String item) {
        return Math.addExact(directUses.getOrDefault(item, 0L), inputRequirements.getOrDefault(item, 0L));
    }
    long requireUrgentInput(String item, long quantity) {
        return urgentInputRequirements.merge(item, quantity, Math::addExact);
    }

    SupplyResources(Map<String, SupplyPlanner.Stock> stocks, List<SupplyPlanner.Process> processes,
                    Map<String, Long> directUses, Map<String, ProductionChainAllocation.ProcessStock> local,
                    Map<String, SupplyPlanner.ProcessLimit> limits) {
        this.limits = Map.copyOf(limits);
        if (!processes.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet()).containsAll(limits.keySet()))
            throw new IllegalArgumentException("selected ceiling lacks its process");
        limits.values().forEach(limit -> {
            var prior = remaining.putIfAbsent(limit.group(), limit.batches());
            if (prior != null && prior != limit.batches()) throw new IllegalArgumentException("inconsistent shared recipe ceiling");
        });
        for (var process : processes) if (limits.containsKey(process.id()) && limits.get(process.id()).batches() > 0)
            process.inputs().keySet().forEach(item -> selectedConsumers.computeIfAbsent(item, ignored -> new ArrayList<>()).add(process));
        this.directUses = Map.copyOf(directUses); this.local = Map.copyOf(local);
        var scopes = new HashMap<String, ProductionChainAllocation.ProcessStock>();
        local.values().forEach(value -> {
            var before = scopes.putIfAbsent(value.scope(), value);
            if (before != null && !before.equals(value)) throw new IllegalArgumentException("inconsistent scoped supply stock");
            localInputs.computeIfAbsent(value.scope(), ignored -> new TreeMap<>(value.inputs()));
            localFuels.computeIfAbsent(value.scope(), ignored -> new TreeMap<>(value.fuels()));
            localHeat.put(value.scope(), value.heat()); operating.put(value.scope(), value.operatingTicks());
        }); finite = new FiniteProductionCapacity.Budget(processes);
        labour = ProductionLabour.quote(processes);
        stocks.forEach((item, stock) -> {
            var quantities = new TreeMap<Long, Long>(); quantities.put(0L, stock.available());
            stock.arrivals().forEach(arrival -> quantities.merge(arrival.afterTicks(), arrival.quantity(), Math::addExact));
            available.put(item, quantities);
            undated.put(item, Math.addExact(stock.promisedProduction(), stock.incoming() - stock.arrivals().stream().mapToLong(SupplyPlanner.Arrival::quantity).sum()));
            // This is dated forecast allocation only, not a resource claim or
            // an export ban. Unknown future purchases cannot back another recipe.
            consume(item, directUses.getOrDefault(item, 0L));
        });
    }

    long labourBatches(SupplyPlanner.Process process, long allocated) {
        long work = process.labourCapacity().isEmpty() ? process.maximumBatches() - allocated
                : process.recipesForLabour(Math.addExact(process.labourTicks(allocated),
                        labour.available(process))) - allocated;
        long maximum = finite.maximum(process, allocated, Math.min(work, process.maximumBatches() - allocated));
        var limit = limits.get(process.id());
        if (limit != null) maximum = Math.min(maximum, remaining.get(limit.group()));
        var scope = local.get(process.id()); if (scope == null) return maximum;
        long low = 0, high = maximum;
        while (low < high) {
            long middle = low + Math.ceilDiv(high - low, 2);
            if (operatingTicks(process, allocated, middle) <= operating.get(scope.scope())) low = middle; else high = middle - 1;
        }
        return low;
    }
    void allocateLabour(SupplyPlanner.Process process, long batches, long allocated) {
        var limit = limits.get(process.id());
        if (limit != null) {
            long left = remaining.get(limit.group()) - batches;
            if (left < 0) throw new IllegalArgumentException("production exceeds selected recipe ceiling");
            remaining.put(limit.group(), left);
        }
        finite.consume(process, allocated, batches);
        var scope = local.get(process.id()); if (scope != null) operating.merge(scope.scope(), -operatingTicks(process, allocated, batches), Math::addExact);
        if (process.labourCapacity().isEmpty()) return;
        long needed = Math.subtractExact(process.labourTicks(Math.addExact(allocated, batches)), process.labourTicks(allocated));
        labour = labour.allocate(process, needed).orElseThrow(() -> new IllegalArgumentException("production overcommits shared labour"));
    }

    Set<String> retain(List<SupplyPlanner.Dependency> commitments) {
        var unsecured = new HashSet<String>();
        for (var dependency : commitments.stream().sorted(Comparator.comparing(SupplyPlanner.Dependency::product)
                .thenComparing(SupplyPlanner.Dependency::resource)).toList()) {
            long held = available.get(dependency.resource()).getOrDefault(0L, 0L);
            if (held < dependency.quantity()) unsecured.add(dependency.product());
            // Existing jobs own these inputs first, even if their remaining processing
            // deadline is unknown. Do not use the same arriving cargo for another job.
            consume(dependency.resource(), dependency.quantity());
        }
        return Set.copyOf(unsecured);
    }

    private static long operatingTicks(SupplyPlanner.Process process, long allocated, long batches) {
        return Math.multiplyExact(Math.ceilDiv(allocated + batches, process.recipesPerOperation()) - Math.ceilDiv(allocated, process.recipesPerOperation()), process.operationTicks());
    }
    Requirements requirements(SupplyPlanner.Process process, long batches, long allocated) {
        return requirements(process, batches, allocated, Optional.empty());
    }
    Requirements requirements(SupplyPlanner.Process process, long batches, long allocated, long backed) {
        return requirements(process, batches, allocated, backed == 0 ? Optional.empty()
                : Optional.of(requirements(process, backed, allocated)));
    }
    private Requirements requirements(SupplyPlanner.Process process, long batches, long allocated, Optional<Requirements> prefix) {
        var scope = local.get(process.id()); String id = scope == null ? "" : scope.scope();
        var heldInputs = localInputs.getOrDefault(id, Map.of()); var heldFuels = localFuels.getOrDefault(id, Map.of());
        var inputs = new TreeMap<String, Long>(); var takenInputs = new TreeMap<String, Long>();
        process.inputs().forEach((item, quantity) -> {
            long wanted = Math.multiplyExact(batches, quantity); long taken = Math.min(wanted, heldInputs.getOrDefault(item, 0L));
            inputs.put(item, wanted - taken); if (taken > 0) takenInputs.put(item, taken);
        });
        long heat = Math.max(0, Math.multiplyExact(batches, process.burnTicksPerBatch())
                - Math.max(0, process.availableFuelTicks() - Math.multiplyExact(allocated, process.burnTicksPerBatch())));
        long retainedHeat = Math.min(heat, localHeat.getOrDefault(id, 0L)); heat -= retainedHeat;
        var takenFuels = new TreeMap<String, Long>(); var currentFuels = new TreeMap<String, Long>(); var fuel = Optional.<FuelRequirement>empty();
        // A secured prefix is an actual allocation, not another independent
        // feasibility probe. Retain it even when a combustible ingredient's
        // larger future input requirement changes the remaining fuel choice.
        prefix.ifPresent(value -> { takenFuels.putAll(value.localFuels()); currentFuels.putAll(value.fuelQuantities()); });
        for (var entry : takenFuels.entrySet()) heat = Math.max(0, heat - Math.multiplyExact(entry.getValue(), process.fuels().get(entry.getKey())));
        for (var entry : currentFuels.entrySet()) heat = Math.max(0, heat - Math.multiplyExact(entry.getValue(), process.fuels().get(entry.getKey())));
        // A station's existing fuel is already in its dedicated port. Use it
        // before choosing any external alternative, as the finite allocator does.
        for (var entry : new TreeMap<>(process.fuels()).entrySet()) {
            if (heat == 0) break;
            long taken = Math.min(heldFuels.getOrDefault(entry.getKey(), 0L) - takenFuels.getOrDefault(entry.getKey(), 0L), Math.ceilDiv(heat, entry.getValue()));
            if (taken > 0) {
                takenFuels.merge(entry.getKey(), taken, Math::addExact);
                heat = Math.max(0, heat - Math.multiplyExact(taken, entry.getValue()));
            }
        }
        if (heat > 0) {
            var selected = limits.get(process.id());
            var eligible = process.fuels().keySet().stream().filter(item -> selected == null
                    || selected.recoveryFuels().isEmpty() || selected.recoveryFuels().contains(item)).toList();
            String retained = fuels.get(process.id());
            String item = retained != null && eligible.contains(retained) ? retained : eligible.stream()
                    .sorted(Comparator.<String>comparingLong(key -> Math.multiplyExact(available.get(key).values().stream().reduce(0L, Math::addExact), process.fuels().get(key))).reversed()
                            .thenComparing(Comparator.<String>comparingLong(key -> Math.multiplyExact(undated.get(key), process.fuels().get(key))).reversed())
                            .thenComparing(java.util.function.Function.identity())).findFirst().orElseThrow();
            fuels.put(process.id(), item);
            if (selected == null || selected.recoveryFuels().isEmpty())
                fuel = Optional.of(new FuelRequirement(item, Math.ceilDiv(heat, process.fuels().get(item))));
            else {
                // Actual stock may fund a finite prefix without replacing the
                // selected source of the entire remaining programme. Future
                // arrivals retain their dates through readyAt, never "held now".
                var availableFuel = new HashMap<String, Long>();
                for (String kind : process.fuels().keySet()) {
                    long free = available.get(kind).getOrDefault(0L, 0L) - inputs.getOrDefault(kind, 0L) - currentFuels.getOrDefault(kind, 0L);
                    if (!selected.recoveryFuels().contains(kind) && free > 0)
                        free -= selectedInputReserve(selected.group(), kind);
                    availableFuel.put(kind, Math.max(0, free));
                }
                var provision = FuelRequirement.provision(heat, process.fuels(), item, availableFuel::get);
                provision.held().forEach((kind, quantity) -> currentFuels.merge(kind, quantity, Math::addExact)); fuel = provision.recovery();
            }
        }
        return new Requirements(inputs, fuel, currentFuels, takenInputs, takenFuels);
    }

    /**
     * A temporary fuel substitution must leave the materials of another
     * immediately provisionable selected recipe available. Variants of one
     * recipe share their remaining ceiling, and already local inputs do not
     * consume free stock. A selected fuel itself is still allocated normally.
     */
    private long selectedInputReserve(String fuelGroup, String item) {
        var consumers = selectedConsumers.get(item);
        if (consumers == null) return 0;
        var byGroup = new HashMap<String, Long>();
        for (var consumer : consumers) {
            var limit = limits.get(consumer.id());
            if (fuelGroup.equals(limit.group()) || remaining.get(limit.group()) == 0) continue;
            var previous = planned.get(consumer.id());
            long allocated = previous == null ? 0 : previous.batches();
            long batches = labourBatches(consumer, allocated);
            var scope = local.get(consumer.id());
            var held = scope == null ? Map.<String, Long>of() : localInputs.get(scope.scope());
            for (var input : consumer.inputs().entrySet()) {
                long present = Math.addExact(available.get(input.getKey()).getOrDefault(0L, 0L), held.getOrDefault(input.getKey(), 0L));
                batches = Math.min(batches, present / input.getValue());
            }
            if (consumer.burnTicksPerBatch() > 0) {
                // Do not hold a speculative recipe's input merely because its
                // selected heat may arrive later.
                long heat = Math.max(0, consumer.availableFuelTicks() - Math.multiplyExact(allocated, consumer.burnTicksPerBatch()));
                if (scope != null) {
                    heat = Math.addExact(heat, localHeat.getOrDefault(scope.scope(), 0L));
                    for (var fuel : localFuels.get(scope.scope()).entrySet())
                        heat = Math.addExact(heat, Math.multiplyExact(fuel.getValue(), consumer.fuels().getOrDefault(fuel.getKey(), 0L)));
                }
                batches = Math.min(batches, heat / consumer.burnTicksPerBatch());
            }
            long needed = Math.max(0, Math.multiplyExact(batches, consumer.inputs().get(item)) - held.getOrDefault(item, 0L));
            byGroup.merge(limit.group(), needed, Math::max);
        }
        return byGroup.values().stream().mapToLong(Long::longValue).reduce(0L, Math::addExact);
    }

    void sourceRecoveryFuel(SupplyPlanner.Process process, FuelRequirement current,
            SourcingMarket.Allocation sourcing, long deadline) {
        long heat = Math.multiplyExact(current.quantity(), process.fuels().get(current.item()));
        var selected = limits.get(process.id());
        var choices = new TreeMap<>(process.fuels());
        if (selected != null && !selected.recoveryFuels().isEmpty()) choices.keySet().retainAll(selected.recoveryFuels());
        sourcing.recoveryFuel(choices, heat, deadline).ifPresent(item -> fuels.put(process.id(), item));
    }
    OptionalLong readyAt(SupplyPlanner.Process process, long batches, long allocated) {
        long ready = processReady.getOrDefault(process.id(), 0L);
        for (var entry : requirements(process, batches, allocated).external().entrySet()) {
            long missing = entry.getValue();
            for (var tranche : available.get(entry.getKey()).entrySet()) {
                if (missing <= 0) break;
                missing -= tranche.getValue(); ready = Math.max(ready, tranche.getKey());
            }
            if (missing > 0) return OptionalLong.empty();
        }
        return OptionalLong.of(ready);
    }
    void commit(SupplyPlanner.Process process, long planned, long backed, long allocated) {
        var intended = requirements(process, planned, allocated, backed); var secured = requirements(process, backed, allocated);
        var previous = this.planned.get(process.id());
        var inputs = new TreeMap<>(intended.inputs());
        intended.localInputs().forEach((item, quantity) -> inputs.merge(item, quantity, Math::addExact));
        inputs.values().removeIf(quantity -> quantity == 0);
        var fuel = new TreeMap<>(intended.localFuels());
        intended.fuelQuantities().forEach((item, quantity) -> fuel.merge(item, quantity, Math::addExact));
        if (previous != null) {
            previous.inputs().forEach((item, quantity) -> inputs.merge(item, quantity, Math::addExact));
            previous.fuels().forEach((item, quantity) -> fuel.merge(item, quantity, Math::addExact));
        }
        this.planned.put(process.id(), new ProductionChainAllocation.PlannedProcess(process.id(), process.product(),
                Math.addExact(planned, previous == null ? 0 : previous.batches()), inputs, fuel));
        if (backed > 0) {
            long ready = readyAt(process, backed, allocated).orElseThrow(() -> new IllegalArgumentException("unbacked production coverage"));
            processReady.put(process.id(), ready); secured.external().forEach(this::consume);
            backedRecipes.merge(process.id(), backed, Math::addExact);
        }
        var scope = local.get(process.id()); if (scope == null) return;
        intended.localInputs().forEach((item, quantity) -> localInputs.get(scope.scope()).merge(item, -quantity, Math::addExact));
        intended.localFuels().forEach((item, quantity) -> localFuels.get(scope.scope()).merge(item, -quantity, Math::addExact));
        long generated = intended.localFuels().entrySet().stream().mapToLong(entry -> Math.multiplyExact(entry.getValue(), process.fuels().get(entry.getKey()))).sum();
        generated = Math.addExact(generated, secured.fuelQuantities().entrySet().stream()
                .mapToLong(value -> Math.multiplyExact(value.getValue(), process.fuels().get(value.getKey()))).reduce(0L, Math::addExact));
        long requiredHeat = Math.max(0, Math.multiplyExact(planned, process.burnTicksPerBatch())
                - Math.max(0, process.availableFuelTicks() - Math.multiplyExact(allocated, process.burnTicksPerBatch())));
        localHeat.put(scope.scope(), Math.max(0, Math.addExact(localHeat.get(scope.scope()), generated) - requiredHeat));
    }
    List<ProductionChainAllocation.PlannedProcess> plannedProcesses() {
        // Reconciliation may visit an exhausted alternative with zero batches.
        // It remains a shortage, not an executable station commitment.
        return planned.values().stream().filter(process -> process.batches() > 0).toList();
    }
    private void consume(String item, long quantity) {
        for (var entry : available.get(item).entrySet()) {
            long used = Math.min(quantity, entry.getValue());
            entry.setValue(entry.getValue() - used); quantity -= used;
            if (quantity == 0) break;
        }
    }
}
