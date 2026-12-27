package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.FungibleResourceCustodySupport;
import io.farfrontier.palemirror.frontier.v3.model.ActorContainerItemOrder;
import io.farfrontier.palemirror.frontier.v3.model.BakeryRecipes;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.ProductionRecipe;
import io.farfrontier.palemirror.frontier.v3.model.ResourceCustody;
import java.util.*;

/** Selects concrete port assignments against one settlement's finite stock. */
final class SettlementWorkAllocation {
    private final ResourceStockState stock;
    private final Map<ProductionWorkplace.Key, ProductionWorkplace> workplaces;
    private final Map<SubjectId, Map<String, Long>> completionFuels;
    private final ResourceAllocationState.Budget budget;
    private final List<SettlementProductionPlan.Allocation> groups = new ArrayList<>();
    private final Set<SubjectId> pickups = new HashSet<>();
    private final Set<SubjectId> fuelPickups = new HashSet<>();
    private final Map<SubjectId, SettlementProductionPlan.Step> resized = new HashMap<>();
    private Optional<Set<String>> feedstock = Optional.empty();
    private final Map<SubjectId, Set<String>> occupied = new HashMap<>();

    SettlementWorkAllocation(ResourceStockState stock, Set<SubjectId> stores, Set<String> managed) {
        this(stock, stores, managed, List.of());
    }
    SettlementWorkAllocation(ResourceStockState stock, Set<SubjectId> stores, Set<String> managed, List<ProductionWorkplace> selected) {
        this(stock, stores, managed, selected, Map.of());
    }
    SettlementWorkAllocation(ResourceStockState stock, Set<SubjectId> stores, Set<String> managed,
            List<ProductionWorkplace> selected, Map<SubjectId, Map<String, Long>> completionFuels) {
        this.stock = stock;
        this.completionFuels = Map.copyOf(completionFuels);
        var choices = new HashMap<ProductionWorkplace.Key, ProductionWorkplace>();
        selected.forEach(value -> choices.put(value.key(), value));
        workplaces = Map.copyOf(choices);
        budget = new ResourceAllocationState.Budget(stock, stores, managed);
    }

    private Optional<ProductionWorkplace> workplace(SettlementProductionPlan.Step step) {
        var target = step.preparation().flatMap(StationSupplyOrder::maintenance).map(ExactItemStack::id);
        if (step.preparation().isEmpty()) {
            var repair = workplaces.get(new ProductionWorkplace.Key(step.producer().subject(), step.recipe().value(), Optional.of(step.id())));
            if (repair != null) return Optional.of(repair);
        }
        return Optional.ofNullable(workplaces.get(new ProductionWorkplace.Key(step.producer().subject(), step.recipe().value(), target)));
    }
    private Optional<Set<String>> selectedFuels(SettlementProductionPlan.Step step) {
        return selectedFuelQuantities(step).map(Map::keySet);
    }
    private Optional<Map<String, Long>> selectedFuelQuantities(SettlementProductionPlan.Step step) {
        var completion = completionFuels.get(step.id());
        return completion == null ? workplace(step).map(ProductionWorkplace::fuels) : Optional.of(completion);
    }
    /** The plan names the fuel it would like to spend, perhaps one still to be felled. With this choice a hearth
     * that cannot get it yet burns what the store already holds, except the materials of the selected chain;
     * the plan restores the reserve afterwards. */
    void burnStored(Set<String> materials) { feedstock = Optional.of(Set.copyOf(materials)); }
    /** A few pieces in the hearth cannot finish a batch, yet they bar every other kind: only more of the same helps. */
    void topUpOnly(SubjectId step, Set<String> kinds) { occupied.put(step, Set.copyOf(kinds)); }
    List<SettlementProductionPlan.Allocation> groups() { return List.copyOf(groups); }
    boolean hasPickup(SubjectId step) { return pickups.contains(step); }
    /** An order that leaves the plan takes its promised pickups along: a courier who has not taken the goods yet lets them lie.
     * What was set aside for it stays out of this one plan. */
    void withdraw(SubjectId step) {
        groups.removeIf(group -> group.step().equals(step));
        pickups.remove(step); fuelPickups.remove(step); resized.remove(step);
    }

    SettlementProductionPlan.Step resized(SettlementProductionPlan.Step step) {
        return resized.getOrDefault(step.id(), step);
    }

    void resize(SettlementProductionPlan.Step step, SettlementProductionPlan.Step original) {
        // Existing pickups target the same output identity even if the newly
        // chosen preparation is smaller than the earlier upper bound.
        var targets = new TreeMap<>(step.materials());
        if (hasPickup(step.id())) original.materials().forEach((kind, count) -> targets.merge(kind, count, Math::max));
        resized.put(step.id(), new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(), step.phase(),
                step.input(), step.fuelPort(), targets, step.preparation(), step.fuels(), original.preferredFuel(),
                step.heat(), step.currentHeat(), step.dependencies()));
    }

    void retainPickups(List<SettlementProductionPlan.Step> steps, List<SettlementProductionPlanning.PickupCommitment> commitments) {
        var byId = new HashMap<SubjectId, SettlementProductionPlan.Step>();
        steps.forEach(step -> byId.put(step.id(), step));
        var requested = new LinkedHashMap<EconomicResourceUse, Long>();
        for (var pickup : commitments) {
            var use = pickup.use();
            var step = byId.get(use.step());
            if (step != null && step.producer().equals(use.producer()) && step.phase() != SettlementProductionPlan.Phase.DISPATCH
                    && FungibleResourceCustodySupport.canUseUnclaimed(stock.resources(), pickup.source()))
                requested.merge(use, (long) pickup.source().quantity(), Math::addExact);
        }
        requested.forEach((use, count) -> {
            var step = byId.get(use.step());
            long target = SettlementProductionPlanning.present(stock, use.destination(), use.item()) + count;
            if (use.destination().equals(step.input()) && target <= step.materials().getOrDefault(use.item(), 0)
                    && assign(step, Map.of(use.item(), target), Map.of())) pickups.add(step.id());
            if (step.fuelPort().filter(use.destination()::equals).isPresent() && step.fuels().containsKey(use.item())
                    && target <= 64 && assign(step, Map.of(), Map.of(use.item(), target))) { pickups.add(step.id()); fuelPickups.add(step.id()); }
        });
    }

    boolean resume(SettlementProductionPlan.Step step) {
        return support(step, Map.of(), step.currentHeat(), true, true);
    }

    Optional<StationSupplyOrder.ReadyBatch> prepare(SettlementProductionPlan.Step step, ProductionRecipe recipe,
            int maximum, Collection<LogisticsJob> couriers,
            long heatPerBatch, long combustionAndIncoming) {
        return prepare(step, recipe, maximum, couriers, heatPerBatch, combustionAndIncoming, null);
    }
    Optional<StationSupplyOrder.ReadyBatch> prepare(SettlementProductionPlan.Step step, ProductionRecipe recipe,
            int maximum, Collection<LogisticsJob> couriers,
            long heatPerBatch, long combustionAndIncoming, StationDecision.Sink trace) {
        var order = step.preparation().orElseThrow();
        var arrivedOrEnRoute = new HashMap<String, Integer>();
        var available = new HashMap<String, Integer>();
        var allowed = new TreeMap<>(order.materials());
        var funding = trace == null ? null : new TreeMap<String, Object>();
        allowed.forEach((item, count) -> {
            int incoming = SettlementProductionPlanning.incoming(couriers, step.id(), step.producer(), step.input(), item);
            arrivedOrEnRoute.put(item, incoming);
            var use = use(step, step.input(), item);
            if (funding != null) funding.put(item, Map.of("required", count, "incoming", incoming,
                    "covered", budget.covered(use), "free", budget.free(item)));
            available.put(item, Math.toIntExact(Math.min(count, incoming + budget.covered(use) + budget.free(item))));
        });
        String last = "LIMIT";
        for (int count = maximum; count > 0; count--) {
            var inputs = recipe.allocate(available, count);
            if (inputs.isEmpty()) { last = "MATERIALS"; continue; }
            var quantities = inputs.orElseThrow().quantities();
            var targets = new TreeMap<String, Long>();
            quantities.forEach((item, quantity) -> {
                long target = (long) quantity - arrivedOrEnRoute.get(item);
                if (target > 0) targets.put(item, target);
            });
            long needed = Math.max(0, Math.multiplyExact(heatPerBatch, count) - combustionAndIncoming);
            boolean attended = recipe.processingMode() == ProductionRecipe.ProcessingMode.ATTENDED;
            if (support(step, targets, needed, attended, attended && count == 1)) {
                if (trace != null) trace.accept(new StationDecision(step.producer().subject().value(), recipe.id().value(), "BACKED",
                        Map.of("intentKey", order.intent().resultKey(), "inputBudget", funding, "limit", maximum,
                                "batches", count, "backedHeat", combustionAndIncoming, "missingHeat", needed,
                                "lastRejection", count == maximum ? "NONE" : last)));
                groups.add(new SettlementProductionPlan.Allocation(step.id(), true, Map.of(), Map.of(), count, quantities));
                return Optional.of(new StationSupplyOrder.ReadyBatch(count, quantities));
            }
            last = "SUPPORT";
        }
        if (trace != null) trace.accept(new StationDecision(step.producer().subject().value(), recipe.id().value(), last,
                Map.of("intentKey", order.intent().resultKey(), "inputBudget", funding, "limit", maximum,
                        "batches", 0, "backedHeat", combustionAndIncoming, "heatPerBatch", heatPerBatch)));
        return Optional.empty();
    }

    /** Prepare tangible inputs while the first batch waits for heat. Arrival
     * advice gates this staging only; no fuel spending permission is created. */
    boolean stageInputs(SettlementProductionPlan.Step step, ProductionRecipe recipe, int batches, Collection<LogisticsJob> couriers, long perBatch,
            long combustionAndIncoming, boolean restoresCapacity, ProductionFuelArrivals arrivals) {
        var order = step.preparation().orElseThrow();
        var selected = recipe.allocate(order.materials(), batches); if (selected.isEmpty()) return false;
        var operationMaterials = selected.orElseThrow().quantities();
        long missing = perBatch * batches - combustionAndIncoming - coveredHeat(step);
        if (missing <= 0) return false;
        var fuelOptions = new TreeMap<>(step.fuels());
        selectedFuels(step).ifPresent(kinds -> fuelOptions.keySet().retainAll(kinds));
        boolean forecastBacked = arrivals.canCover(fuelOptions, missing);
        if (!restoresCapacity && !forecastBacked) return false;
        var materials = new TreeMap<String, Long>();
        operationMaterials.forEach((item, count) -> {
            long target = count - SettlementProductionPlanning.incoming(couriers, step.id(), step.producer(), step.input(), item);
            if (target > 0) materials.put(item, target);
        });
        if (!assign(step, materials, Map.of())) return false;
        if (forecastBacked) arrivals.commit(fuelOptions, step.preferredFuel(), missing);
        groups.add(new SettlementProductionPlan.Allocation(step.id(), true, Map.of(), Map.of(), batches, operationMaterials));
        return true;
    }

    private boolean support(SettlementProductionPlan.Step step, Map<String, Long> materials, long requiredHeat, boolean compatibleAfterIgnition, boolean mixed) {
        long missing = requiredHeat - coveredHeat(step);
        var fuel = reserveFuel(step, materials, missing, true, compatibleAfterIgnition, selectedFuels(step));
        if (fuel.isEmpty() && missing > 0 && mixed) fuel = mixedFuel(step, materials, missing);
        if (fuel.isEmpty() && missing > 0) fuel = storedFuel(step, materials, missing, compatibleAfterIgnition);
        return (missing <= 0 || !fuel.isEmpty()) && assign(step, materials, fuel);
    }

    private Map<String, Long> storedFuel(SettlementProductionPlan.Step step, Map<String, Long> materials, long missing, boolean compatibleAfterIgnition) {
        if (feedstock.isEmpty() || step.fuelPort().isEmpty() || selectedFuels(step).isEmpty()) return Map.of();
        var port = step.fuelPort().orElseThrow();
        // Bread may use the whole reserve; other hearths leave half of it.
        long share = step.recipe().equals(BakeryRecipes.BREAD) ? 1 : 2;
        var kinds = step.fuels().keySet().stream().filter(kind -> !feedstock.orElseThrow().contains(kind))
                .filter(kind -> Math.ceilDiv(missing, step.fuels().get(kind)) <= budget.free(kind) / share + budget.covered(use(step, port, kind)))
                .collect(java.util.stream.Collectors.toSet());
        return kinds.isEmpty() ? Map.of() : reserveFuel(step, materials, missing, true, compatibleAfterIgnition, Optional.of(kinds), Optional.empty());
    }

    boolean reservePartialHeat(SettlementProductionPlan.Step step) {
        var fuel = reserveFuel(step, Map.of(), step.currentHeat() - coveredHeat(step), false, true, selectedFuels(step));
        return !fuel.isEmpty() && assign(step, false, Map.of(), fuel);
    }

    /** A forge binds and dispatches one exact item at a time. Its courier may
     * stock several selected repetitions on the same visit, after every
     * station has received its mandatory first-batch assignment. */
    SettlementProductionPlan.Step toolInputs(SettlementProductionPlan.Step step, ProductionRecipe recipe,
            Map<String, Long> ingredients, long batches, Collection<LogisticsJob> couriers,
            Collection<SettlementProductionPlan.Step> candidates, Map<CanonicalOwnerId, ProductionStationOwnerState> stations) {
        int limit = (int) Math.min(batches, 64 / recipe.inputUnitsPerBatch());
        if (limit < 2) return step;
        // A station may have staged its grain without receiving a fuel grant,
        // or may still have no executable step. Protect the next dated fuel
        // tranche before optional tool buffers spend its shared material.
        var protection = nextFuelProtection(step, candidates, stations, couriers);
        var available = new TreeMap<String, Integer>();
        var carried = new HashMap<String, Integer>();
        ingredients.forEach((item, selected) -> {
            int incoming = SettlementProductionPlanning.incoming(couriers, step.id(), step.producer(), step.input(), item);
            carried.put(item, incoming);
            long held = budget.covered(use(step, step.input(), item))
                    + Math.max(0, budget.free(item) - protection.getOrDefault(item, 0L)) + incoming;
            available.put(item, (int) Math.min(64, Math.min(selected, held)));
        });
        var batch = recipe.allocate(available, 1);
        if (batch.isEmpty()) return step;
        var portions = batch.orElseThrow().quantities();
        int repetitions = Math.min(limit, portions.entrySet().stream()
                .mapToInt(entry -> available.get(entry.getKey()) / entry.getValue()).min().orElseThrow());
        if (repetitions < 2) return step;
        var targets = new TreeMap<>(step.materials());
        portions.forEach((item, quantity) -> {
            int missing = repetitions * quantity - carried.getOrDefault(item, 0);
            if (missing > 0) targets.merge(item, missing, Math::max);
        });
        if (targets.equals(step.materials())) return step;
        return new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(), step.phase(),
                step.input(), step.fuelPort(), targets, step.preparation(), step.fuels(), step.preferredFuel(),
                step.heat(), step.currentHeat(), step.dependencies());
    }

    private Map<String, Long> nextFuelProtection(SettlementProductionPlan.Step tool,
            Collection<SettlementProductionPlan.Step> candidates, Map<CanonicalOwnerId, ProductionStationOwnerState> stations,
            Collection<LogisticsJob> couriers) {
        var first = new HashMap<SubjectId, ProductionWorkplace.Release>();
        var byDate = Comparator.comparingLong(ProductionWorkplace.Release::startsAtTick)
                .thenComparingLong(ProductionWorkplace.Release::releasedAtTick);
        for (var workplace : workplaces.values().stream().sorted(Comparator.comparing(ProductionWorkplace::station)
                .thenComparing(ProductionWorkplace::recipe)
                .thenComparing(value -> value.maintenanceTarget().map(SubjectId::value).orElse(""))).toList()) {
            if (workplace.station().equals(tool.producer().subject())) continue;
            workplace.releases().stream().filter(release -> !release.fuels().isEmpty()).min(byDate)
                    .ifPresent(release -> first.merge(workplace.station(), release, (a, b) -> byDate.compare(a, b) <= 0 ? a : b));
        }
        var protectedFuel = new TreeMap<String, Long>();
        first.forEach((id, release) -> {
            var producer = new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, id);
            var state = stations.get(producer);
            if (state == null || state.station().fuelSlot().isEmpty()) return;
            var port = state.station().custody(ActorContainerItemOrder.StationPort.FUEL);
            release.fuels().forEach((item, count) -> {
                long covered = SettlementProductionPlanning.present(stock, port, item);
                for (var candidate : candidates) {
                    if (!candidate.producer().equals(producer) || candidate.phase() == SettlementProductionPlan.Phase.DISPATCH
                            || candidate.fuelPort().filter(port::equals).isEmpty()) continue;
                    covered += budget.reserved(use(candidate, port, item))
                            + SettlementProductionPlanning.incoming(couriers, candidate.id(), producer, port, item);
                }
                protectedFuel.merge(item, Math.max(0, count - covered), Math::addExact);
            });
        });
        return protectedFuel;
    }

    void replenish(SettlementProductionPlan.Step step, Set<String> plannedFuels) {
        var materials = new TreeMap<String, Long>();
        step.materials().forEach((item, count) -> materials.put(item, (long) count));
        assign(step, false, materials, Map.of());
        long backed = coveredHeat(step);
        long target = plannedFuels.isEmpty() ? step.currentHeat() : step.heat();
        // A fallback may finish the current batch. An optional next load
        // must respect the chosen fuel chain and leave its feedstock usable.
        assign(step, false, Map.of(), reserveFuel(step, Map.of(), target - backed, false,
                step.phase() == SettlementProductionPlan.Phase.WORK, plannedFuels.isEmpty() ? Optional.empty() : Optional.of(plannedFuels)));
    }

    /** Fills up a trip for ingredients that has to be made anyway. It takes at most half of what no selected step
     * needs, so that other stations and the ovens keep a choice. The surplus serves the next order at this station. */
    SettlementProductionPlan.Step fillInputTrip(SettlementProductionPlan.Step step, int load, Collection<SettlementProductionPlan.Step> candidates,
            Map<CanonicalOwnerId, ProductionStationOwnerState> stations, Collection<LogisticsJob> couriers) {
        var protection = nextFuelProtection(step, candidates, stations, couriers);
        var targets = new TreeMap<>(step.materials());
        var wanted = new TreeMap<String, Long>();
        step.materials().keySet().forEach(kind -> {
            var use = use(step, step.input(), kind);
            if (budget.reserved(use) <= 0) return;
            long covered = budget.covered(use);
            long incoming = SettlementProductionPlanning.incoming(couriers, step.id(), step.producer(), step.input(), kind);
            long spare = Math.max(0, budget.free(kind) - protection.getOrDefault(kind, 0L)) / 2;
            long more = Math.min(load - covered - incoming, spare);
            if (more <= 0) return;
            wanted.put(kind, covered + more);
            targets.merge(kind, Math.toIntExact(covered + more), Math::max);
        });
        if (wanted.isEmpty()) return step;
        var filled = new SettlementProductionPlan.Step(step.id(), step.producer(), step.recipe(), step.phase(),
                step.input(), step.fuelPort(), targets, step.preparation(), step.fuels(), step.preferredFuel(),
                step.heat(), step.currentHeat(), step.dependencies());
        return assign(filled, false, wanted, Map.of()) ? filled : step;
    }

    /** Fills up a fuel trip that has to be made anyway. It takes only free fuel that no selected recipe uses as
     * an ingredient, and leaves the next dated work of every other station its share. Of the rest one part in
     * {@code share} may go. */
    void fillFuelTrip(SettlementProductionPlan.Step step, int lot, int share, Set<String> feedstock, Collection<SettlementProductionPlan.Step> candidates,
            Map<CanonicalOwnerId, ProductionStationOwnerState> stations, Collection<LogisticsJob> couriers) {
        if (step.fuelPort().isEmpty() || fuelPickups.contains(step.id())) return;
        var port = step.fuelPort().orElseThrow();
        var kinds = step.fuels().keySet().stream().filter(kind -> budget.reserved(use(step, port, kind)) > 0).toList();
        // One slot holds one kind; a mixed delivery already has its exact order.
        if (kinds.size() != 1 || feedstock.contains(kinds.getFirst())) return;
        String kind = kinds.getFirst();
        if (step.fuels().keySet().stream().anyMatch(other -> !other.equals(kind) && SettlementProductionPlanning.present(stock, port, other) > 0)) return;
        long covered = budget.covered(use(step, port, kind));
        long incoming = SettlementProductionPlanning.incoming(couriers, step.id(), step.producer(), port, kind);
        long spare = (budget.free(kind) - nextFuelProtection(step, candidates, stations, couriers).getOrDefault(kind, 0L)) / share;
        long more = Math.min(lot - covered - incoming, spare);
        if (more > 0) assign(step, false, Map.of(), Map.of(kind, covered + more));
    }

    private Map<String, Long> reserveFuel(SettlementProductionPlan.Step step, Map<String, Long> materials,
            long missing, boolean complete, boolean compatibleAfterIgnition, Optional<Set<String>> plannedFuels) {
        return reserveFuel(step, materials, missing, complete, compatibleAfterIgnition, plannedFuels, selectedFuelQuantities(step));
    }
    private Map<String, Long> reserveFuel(SettlementProductionPlan.Step step, Map<String, Long> materials, long missing, boolean complete,
            boolean compatibleAfterIgnition, Optional<Set<String>> plannedFuels, Optional<Map<String, Long>> selected) {
        if (step.fuelPort().isEmpty() || missing <= 0) return Map.of();
        var port = step.fuelPort().orElseThrow();
        var reserved = step.fuels().keySet().stream().filter(item -> budget.reserved(use(step, port, item)) > 0).min(String::compareTo);
        var present = step.fuels().keySet().stream().filter(item -> SettlementProductionPlanning.present(stock, port, item) > 0).min(String::compareTo);
        var candidates = step.fuels().keySet().stream()
                .filter(kind -> plannedFuels.isEmpty() || plannedFuels.orElseThrow().contains(kind))
                .filter(kind -> occupied.getOrDefault(step.id(), Set.of(kind)).contains(kind)).sorted(Comparator
                .comparing((String kind) -> (plannedFuels.isPresent() || step.phase() == SettlementProductionPlan.Phase.SUPPLY) && present.filter(kind::equals).isEmpty())
                .thenComparing(kind -> step.preferredFuel().filter(kind::equals).isEmpty()).thenComparing(kind -> kind)).toList();
        for (String kind : candidates) {
            if (reserved.filter(item -> !item.equals(kind)).isPresent()) continue;
            boolean preferred = step.preferredFuel().filter(kind::equals).isPresent();
            if (present.filter(item -> !item.equals(kind)).isPresent() && (!compatibleAfterIgnition
                    || step.phase() == SettlementProductionPlan.Phase.WORK && plannedFuels.isEmpty() && !preferred)) continue;
            long incomingMaterial = Math.max(0, materials.getOrDefault(kind, 0L) - budget.covered(use(step, step.input(), kind)));
            long onPort = budget.covered(use(step, port, kind));
            long wanted = Math.ceilDiv(missing, step.fuels().get(kind));
            long units = Math.min(Math.min(wanted, 64 - onPort), budget.free(kind) - incomingMaterial);
            if (selected.isPresent()) units = Math.min(units, Math.max(0, selected.orElseThrow().getOrDefault(kind, 0L) - onPort));
            if (units > 0 && (!complete || wanted == units)) return Map.of(kind, onPort + units);
        }
        return Map.of();
    }

    /** The forecast can fund one attended operation with two sequential
     * fuel visits. Reserve both contributions together against the same
     * material budget. Physical delivery still needs an empty/compatible port;
     * admission verifies the first fuel and an actually arrived second cargo. */
    private Map<String, Long> mixedFuel(SettlementProductionPlan.Step step, Map<String, Long> materials, long missing) {
        var selected = selectedFuelQuantities(step).orElse(Map.of());
        if (selected.size() < 2 || step.fuelPort().isEmpty() || occupied.containsKey(step.id())) return Map.of();
        var port = step.fuelPort().orElseThrow();
        var retained = new HashSet<String>();
        step.fuels().keySet().forEach(kind -> { if (budget.covered(use(step, port, kind)) > 0) retained.add(kind); });
        var candidates = selected.keySet().stream().filter(step.fuels()::containsKey)
                .sorted(Comparator.comparing((String kind) -> !retained.contains(kind))
                        .thenComparing(kind -> step.preferredFuel().filter(kind::equals).isEmpty()).thenComparing(String::compareTo)).toList();
        var available = new TreeMap<String, Long>();
        for (String kind : candidates) {
            long covered = budget.covered(use(step, port, kind));
            long otherInput = Math.max(0, materials.getOrDefault(kind, 0L) - budget.covered(use(step, step.input(), kind)));
            long units = Math.min(Math.min(64 - covered, selected.get(kind) - covered), budget.free(kind) - otherInput);
            if (units > 0) available.put(kind, units);
        }
        for (String first : candidates) {
            if (!available.containsKey(first)) continue;
            var kinds = new HashSet<>(retained); kinds.add(first);
            if (kinds.size() > 2) continue;
            long firstUnits = Math.min(available.get(first), Math.ceilDiv(missing, step.fuels().get(first)));
            long left = Math.max(0, missing - Math.multiplyExact(firstUnits, step.fuels().get(first)));
            long firstTarget = budget.covered(use(step, port, first)) + firstUnits;
            if (left == 0) return Map.of(first, firstTarget);
            for (String second : candidates) {
                if (first.equals(second) || !available.containsKey(second) || kinds.size() == 2 && !kinds.contains(second)) continue;
                long secondUnits = Math.ceilDiv(left, step.fuels().get(second));
                if (secondUnits <= available.get(second)) return Map.of(first, firstTarget, second, budget.covered(use(step, port, second)) + secondUnits);
            }
        }
        return Map.of();
    }

    private long coveredHeat(SettlementProductionPlan.Step step) {
        if (step.fuelPort().isEmpty()) return 0;
        var port = step.fuelPort().orElseThrow();
        return step.fuels().entrySet().stream().mapToLong(entry ->
                Math.multiplyExact(budget.covered(use(step, port, entry.getKey())), entry.getValue())).reduce(0, Math::addExact);
    }

    private boolean assign(SettlementProductionPlan.Step step, Map<String, Long> materials, Map<String, Long> fuel) {
        return assign(step, true, materials, fuel);
    }

    private boolean assign(SettlementProductionPlan.Step step, boolean required, Map<String, Long> materials, Map<String, Long> fuel) {
        if (materials.isEmpty() && fuel.isEmpty()) return true;
        if (!required && fuel.isEmpty() && materials.entrySet().stream().allMatch(entry ->
                budget.covered(use(step, step.input(), entry.getKey())) >= entry.getValue())) return true;
        var group = new SettlementProductionPlan.Allocation(step.id(), required, materials, fuel);
        if (!budget.assign(step, group)) return false;
        groups.add(group);
        return true;
    }

    private static EconomicResourceUse use(SettlementProductionPlan.Step step, ResourceCustody.Container port, String kind) {
        return new EconomicResourceUse(step.id(), step.producer(), port, kind);
    }
}
