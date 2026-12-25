package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

/** Production declares its protected fuel buffer; commerce merely obeys this current minimum. */
public final class ProductionFuelPolicy {
    /** Current independent station/stock facts. Quantity is bounded by one real
     * source; a retained operation may request another delivery after it burns. */
    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement> nextDelivery(
            ProductionCatalog catalog, WorkCatalog work, ProductionRecipe recipe, ProductionStations.Machine machine,
            ProductionStationSpec station, FungibleResourceLedger resources, SubjectId home,
            java.util.Collection<ContainerRecord> containers, int speedPermille, long tick) {
        return nextDelivery(catalog, work, recipe, machine, station, resources, home, containers, 1, speedPermille, tick);
    }
    /** Initial provisioning must retain the selected batch; running machines
     * already carry their remaining whole-operation work in the station clock. */
    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement> nextDelivery(
            ProductionCatalog catalog, WorkCatalog work, ProductionRecipe recipe, ProductionStations.Machine machine,
            ProductionStationSpec station, FungibleResourceLedger resources, SubjectId home,
            java.util.Collection<ContainerRecord> containers, int batches, int speedPermille, long tick) {
        return nextDelivery(catalog, work, recipe, machine, station, resources, home, containers, batches, speedPermille, tick, 0);
    }
    /** The producer may retain an ingredient-backed next-load floor. This is
     * not another operation: existing heat is deducted once, and delivery still
     * uses one real source and the one-stack fuel port. */
    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement> nextDelivery(
            ProductionCatalog catalog, WorkCatalog work, ProductionRecipe recipe, ProductionStations.Machine machine,
            ProductionStationSpec station, FungibleResourceLedger resources, SubjectId home,
            java.util.Collection<ContainerRecord> containers, int batches, int speedPermille, long tick, long backedHeatFloor) {
        return nextDelivery(catalog, work, recipe, machine, station, resources, home, containers, batches, speedPermille, tick, backedHeatFloor, java.util.Optional.empty());
    }
    /** Preserve a producer's usable selection while delivery preparation is in
     * flight. Availability and the heat obligation are evaluated again. */
    public static java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement> nextDelivery(
            ProductionCatalog catalog, WorkCatalog work, ProductionRecipe recipe, ProductionStations.Machine machine,
            ProductionStationSpec station, FungibleResourceLedger resources, SubjectId home,
            java.util.Collection<ContainerRecord> containers, int batches, int speedPermille, long tick, long backedHeatFloor,
            java.util.Optional<String> previousKind) {
        if (backedHeatFloor < 0) throw new IllegalArgumentException("negative backed fuel floor");
        if (batches < 1 || batches > 64) throw new IllegalArgumentException("invalid bounded production batch");
        if (!recipe.requiresCombustion()) return java.util.Optional.empty();
        if (speedPermille < 1 || speedPermille > 100_000 || tick < 0) throw new IllegalArgumentException("invalid fuel work interval");
        long required = requiredBurnTicks(work, recipe, machine, batches, speedPermille, tick, backedHeatFloor);
        long backed = machine.burnRemaining(tick);
        var port = resources.accounts().get(ContainerResourceAccounts.id(station.custody(ActorContainerItemOrder.StationPort.FUEL)));
        if (port != null) for (var fuel : catalog.fuels()) backed = Math.addExact(backed, Math.multiplyExact(resources.unclaimedQuantity(port.id(), home, fuel.itemKind()), fuel.burnTicks()));
        long missing = Math.max(0, required - backed); if (missing == 0) return java.util.Optional.empty();
        var available = new java.util.HashMap<String, Long>(); var oneSource = new java.util.HashMap<String, Long>(); var durations = new java.util.HashMap<String, Long>();
        for (var fuel : catalog.fuelsFor(recipe)) for (var source : containers) if (ResourceStorageSelection.permitsWithdrawal(source, home,
                java.util.Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) {
            for (var account : FungibleResourceReadIndex.containerAccounts(resources, source.id())) {
                long count = resources.unclaimedQuantity(account.id(), home, fuel.itemKind()); if (count == 0) continue;
                available.merge(fuel.itemKind(), count, Math::addExact); oneSource.merge(fuel.itemKind(), count, Math::max); durations.put(fuel.itemKind(), fuel.burnTicks());
            }
        }
        // The declared fuel port is one stack. Different fuel kinds cannot be
        // mixed even when both would provide sufficient heat.
        int occupied = port == null ? 0 : port.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
        var presentKinds = port == null ? java.util.Set.<String>of() : port.lotQuantities().keySet().stream()
                .map(id -> resources.lots().get(id).itemKind()).collect(java.util.stream.Collectors.toSet());
        if (occupied >= 64) return java.util.Optional.empty();
        if (durations.isEmpty()) return java.util.Optional.empty();
        var compatible = new java.util.HashMap<>(durations);
        if (!presentKinds.isEmpty()) compatible.keySet().removeIf(kind -> !presentKinds.contains(kind));
        // Preparing a delivery is not mixing fuel. An alternative already being
        // prepared still waits for the consuming slot to empty before PLACE.
        var retained = previousKind.filter(durations::containsKey);
        var alternatives = retained.map(kind -> java.util.Map.of(kind, durations.get(kind)))
                .orElseGet(() -> compatible.isEmpty() ? durations : compatible);
        var selected = io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement.select(missing,
                alternatives, item -> available.getOrDefault(item, 0L));
        boolean replacing = !presentKinds.isEmpty() && !presentKinds.contains(selected.item());
        long room = replacing ? 64L : 64L - occupied;
        return java.util.Optional.of(new io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement(selected.item(), Math.min(room, Math.min(selected.quantity(), oneSource.get(selected.item())))));
    }
    /** Independent of warehouse availability: a courier taking the last fuel
     * source does not erase the station's current heat obligation. */
    public static long requiredBurnTicks(WorkCatalog work, ProductionRecipe recipe, ProductionStations.Machine machine,
            int batches, int speedPermille, long tick, long backedHeatFloor) {
        if (batches < 1 || batches > 64 || speedPermille < 1 || speedPermille > 100000 || tick < 0 || backedHeatFloor < 0)
            throw new IllegalArgumentException("invalid fuel obligation");
        if (!recipe.requiresCombustion()) return 0;
        boolean processing = machine.operation().filter(operation -> !operation.transformed()).isPresent();
        long required = processing ? remainingBurnTicks(work, recipe, machine, speedPermille, tick)
                : Math.multiplyExact(batchBurnTicks(work, recipe, speedPermille), batches);
        // Running INPUT already backs its own remaining work. Warehouse-backed
        // next-load heat is additional, otherwise it appears only as this load
        // runs out and the courier is dispatched too late for continuous work.
        required = processing ? Math.addExact(required, backedHeatFloor) : Math.max(required, backedHeatFloor);
        return required;
    }
    public static long batchBurnTicks(WorkCatalog work, ProductionRecipe recipe, int speedPermille) {
        if (!recipe.requiresCombustion()) return 0;
        int speed = recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC ? 1000 : speedPermille;
        return Math.ceilDiv(Math.multiplyExact(work.require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L), speed);
    }
    /** Heat obligation alone, before choosing a source or deducting existing fuel. */
    public static long remainingBurnTicks(WorkCatalog work, ProductionRecipe recipe, ProductionStations.Machine machine, int speedPermille, long tick) {
        if (!recipe.requiresCombustion()) return 0;
        if (speedPermille < 1 || speedPermille > 100_000 || tick < 0) throw new IllegalArgumentException("invalid fuel work interval");
        long remaining = Math.multiplyExact(work.require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L);
        var operation = machine.operation().filter(value -> value.recipeId().equals(recipe.id())).orElse(null);
        if (operation != null) {
            if (operation.transformed()) return 0;
            remaining = operation.progress().map(value -> value.requiredMilliWork() - value.completedAt(Math.max(tick, value.evaluatedAtTick())))
                    .orElseGet(() -> Math.multiplyExact(Math.multiplyExact(work.require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), 1000L),
                            operation.inputQuantity() / recipe.inputUnitsPerBatch()));
        }
        return Math.ceilDiv(remaining, recipe.processingMode() == ProductionRecipe.ProcessingMode.AUTOMATIC ? 1000 : speedPermille);
    }
    public static int reserveRequirement(FrontierWorldState state, SubjectId home, String itemKind) {
        var catalog = state.bootstrap().ruleset().production();
        var fuel = catalog.fuels().stream().filter(value -> value.itemKind().equals(itemKind)).findFirst();
        if (fuel.isEmpty()) return 0;
        long heat = state.inventory().containers().values().stream().filter(record -> record.ownerId().equals(home)
                && state.inventory().surfaces().get(record.id()).status() != ContainerSurfaceStatus.RETIRED
                && state.inventory().surfaces().get(record.id()).status() != ContainerSurfaceStatus.CONFLICT)
                .flatMap(record -> record.productionStation().stream()).mapToLong(station -> catalog.recipes().stream()
                        .filter(recipe -> recipe.capability() == station.capability())
                        .mapToLong(recipe -> Math.multiplyExact(recipe.nominalBurnTicksPerBatch(state.bootstrap().ruleset().workCatalog()), 2L * ProductionBatchSizing.maximumRecipeBatches(recipe)))
                        .max().orElse(0)).sum();
        return Math.toIntExact(Math.ceilDiv(heat, fuel.orElseThrow().burnTicks()));
    }
    private ProductionFuelPolicy() { }
}
