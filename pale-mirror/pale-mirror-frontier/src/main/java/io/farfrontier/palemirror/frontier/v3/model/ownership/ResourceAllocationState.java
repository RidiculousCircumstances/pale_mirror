package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import java.util.*;

/** Stock-owned spending permissions, not a second inventory. Newly produced or
 * observed units acquire no economic spending permission until allocation.
 * Native admission spends permission before execution; its retained request
 * remains authoritative through observation even if the plan changes. */
public record ResourceAllocationState(Optional<SettlementProductionPlan> plan,
        Map<EconomicResourceUse, Long> remaining, Map<String, Long> unassigned, Set<SubjectId> shortfalls,
        Map<CanonicalOwnerId, ResourceConsumptionReceipt> consumptions, Map<String, Long> householdConsumed,
        ProductionMaterialProgress materialProgress, ProductionUse productionUse) {
    public ResourceAllocationState(Optional<SettlementProductionPlan> plan, Map<EconomicResourceUse, Long> remaining,
            Map<String, Long> unassigned, Set<SubjectId> shortfalls, Map<CanonicalOwnerId, ResourceConsumptionReceipt> consumptions, Map<String, Long> householdConsumed,
            ProductionMaterialProgress materialProgress) {
        this(plan, remaining, unassigned, shortfalls, consumptions, householdConsumed, materialProgress, ProductionUse.NONE);
    }
    public ResourceAllocationState(Optional<SettlementProductionPlan> plan, Map<EconomicResourceUse, Long> remaining,
            Map<String, Long> unassigned, Set<SubjectId> shortfalls, Map<CanonicalOwnerId, ResourceConsumptionReceipt> consumptions, Map<String, Long> householdConsumed) {
        this(plan, remaining, unassigned, shortfalls, consumptions, householdConsumed, ProductionMaterialProgress.empty());
    }
    public ResourceAllocationState(Optional<SettlementProductionPlan> plan, Map<EconomicResourceUse, Long> remaining,
            Map<String, Long> unassigned, Set<SubjectId> shortfalls, Map<CanonicalOwnerId, ResourceConsumptionReceipt> consumptions) {
        this(plan, remaining, unassigned, shortfalls, consumptions, Map.of());
    }
    public ResourceAllocationState(Optional<SettlementProductionPlan> plan, Map<EconomicResourceUse, Long> remaining,
            Map<String, Long> unassigned, Set<SubjectId> shortfalls) {
        this(plan, remaining, unassigned, shortfalls, Map.of());
    }
    public ResourceAllocationState {
        Objects.requireNonNull(materialProgress); Objects.requireNonNull(productionUse);
        householdConsumed = Map.copyOf(householdConsumed);
        if (householdConsumed.size() > 256 || householdConsumed.values().stream().anyMatch(value -> value < 0))
            throw new IllegalArgumentException("invalid household consumption progress");
        consumptions = Map.copyOf(consumptions);
        Objects.requireNonNull(plan); remaining = Map.copyOf(remaining); unassigned = Map.copyOf(unassigned);
        shortfalls = Set.copyOf(shortfalls);
        if (consumptions.size() > 4096 || consumptions.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().use().consumer()))
                || remaining.size() > 8192 || unassigned.size() > 256 || shortfalls.size() > 4096
                || remaining.values().stream().anyMatch(value -> value < 0)
                || unassigned.values().stream().anyMatch(value -> value < 0)
                || plan.isEmpty() && (!remaining.isEmpty() || !unassigned.isEmpty() || !shortfalls.isEmpty()))
            throw new IllegalArgumentException("invalid bounded economic assignments");
    }
    public static ResourceAllocationState fresh() { return new ResourceAllocationState(Optional.empty(), Map.of(), Map.of(), Set.of()); }
    public long sequence() { return plan.map(SettlementProductionPlan::sequence).orElse(0L); }
    /** Raw inputs requested by the published allocation, until a successor is admitted. */
    public Map<String, Long> rawRequirements() { return plan.map(SettlementProductionPlan::shortfalls).orElseGet(Map::of); }
    public boolean manages(String kind) { return plan.filter(value -> value.managedItems().contains(kind)).isPresent(); }
    public long available(String kind, Optional<EconomicResourceUse> use) {
        if (!manages(kind)) return Long.MAX_VALUE;
        return use.map(value -> remaining.getOrDefault(value, 0L)).orElseGet(() -> unassigned.getOrDefault(kind, 0L));
    }
    public long pickupLimit(ResourceCustody source, String kind, Optional<EconomicResourceUse> use) {
        return warehouse(source) || output(source) && use.isPresent() ? available(kind, use) : Long.MAX_VALUE;
    }
    public Optional<EconomicResourceUse> purpose(CanonicalOwnerId producer, ResourceCustody destination, String item) {
        if (!(destination instanceof ResourceCustody.Container container)) return Optional.empty();
        return plan.flatMap(value -> value.step(producer)).filter(step -> step.input().equals(container) || step.fuelPort().filter(container::equals).isPresent())
                .map(step -> new EconomicResourceUse(step.id(), producer, container, item));
    }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement> fuel(CanonicalOwnerId producer) {
        return fuelQuantities(producer).entrySet().stream().findFirst()
                .map(entry -> new io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement(entry.getKey(), Math.min(64, entry.getValue())));
    }
    public Map<String, Long> fuelQuantities(CanonicalOwnerId producer) {
        var result = new TreeMap<String, Long>();
        plan.flatMap(value -> value.step(producer)).ifPresent(step -> remaining.entrySet().stream()
                .filter(entry -> entry.getValue() > 0 && entry.getKey().step().equals(step.id()) && entry.getKey().producer().equals(producer)
                        && step.fuelPort().filter(entry.getKey().destination()::equals).isPresent())
                .forEach(entry -> result.put(entry.getKey().item(), entry.getValue())));
        return Collections.unmodifiableMap(result);
    }
    public boolean acceptsPreparation(StationSupplyOrder order) {
        return plan.isEmpty() || !shortfalls.contains(order.output())
                && plan.orElseThrow().authorizesPreparation(order);
    }
    /** An admitted successor may retire an unstarted order. Without an economic
     * plan, stations still follow their registered local processing policy. */
    public boolean retains(CanonicalOwnerId producer, SubjectId stepId) {
        return plan.isEmpty() || plan.orElseThrow().step(producer).filter(step -> step.id().equals(stepId)).isPresent();
    }
    /** Absence of the binding publication is unknown. A different accepted
     * generation of the same output (notably a repaired item) is replaced. */
    public Optional<Boolean> currentIntent(OwnerIntentReference intent) {
        if (plan.isEmpty()) return Optional.empty();
        var step = plan.orElseThrow().step(intent.owner());
        if (step.isEmpty() || !step.orElseThrow().id().equals(intent.subject())) return Optional.of(false);
        return step.orElseThrow().preparation().map(order -> order.intent().equals(intent));
    }
    /** Delivery outlives a short production batch. This grants no authority to
     * start that batch again, and does not replenish a spent withdrawal. */
    public boolean retainsDelivery(EconomicResourceUse use) {
        return plan.isEmpty() || plan.orElseThrow().steps().stream().anyMatch(step -> step.id().equals(use.step())
                && step.producer().equals(use.producer()) && step.phase() != SettlementProductionPlan.Phase.DISPATCH
                && (step.input().equals(use.destination()) && (step.phase() != SettlementProductionPlan.Phase.RESTOCK
                        || step.materials().containsKey(use.item()))
                    || step.fuelPort().filter(use.destination()::equals).isPresent() && step.fuels().containsKey(use.item())));
    }
    public boolean releasesStationInputs(CanonicalOwnerId producer) {
        return plan.filter(value -> value.owner().world().equals(producer.world()) && value.step(producer).isEmpty()
                && value.steps().stream().noneMatch(step -> step.producer().equals(producer)
                    && step.phase() == SettlementProductionPlan.Phase.RESTOCK)).isPresent();
    }
    /** The same finite residual is used by logistics and by the stock owner at TAKE.
     * A retained input buffer protects its quantity, not every item in the station. */
    public long stationReclaimable(ResourceStockState stock, ProductionStationSpec station, ActorContainerItemOrder.StationPort port, String item) {
        var producer = new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.id());
        if (plan.isEmpty()) return 0;
        var selected = plan.orElseThrow();
        // A preparation reserves only its declared inputs. A running operation
        // still excludes collection, as do all fuel ports of active stations.
        for (var step : selected.steps()) {
            if (!step.producer().equals(producer) || step.phase() == SettlementProductionPlan.Phase.DISPATCH
                    || step.phase() == SettlementProductionPlan.Phase.RESTOCK) continue;
            if (port != ActorContainerItemOrder.StationPort.INPUT || step.phase() != SettlementProductionPlan.Phase.SUPPLY
                    || step.preparation().isEmpty() || step.materials().containsKey(item)
                    || step.preparation().orElseThrow().materials().containsKey(item)) return 0;
        }
        var custody = station.custody(port);
        var account = stock.resources().accounts().get(ContainerResourceAccounts.id(custody));
        long present = account == null ? 0 : stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), item);
        long protectedQuantity = 0;
        for (var step : plan.orElseThrow().steps()) {
            if (!step.producer().equals(producer) || step.phase() != SettlementProductionPlan.Phase.RESTOCK) continue;
            if (port == ActorContainerItemOrder.StationPort.INPUT) protectedQuantity += step.materials().getOrDefault(item, 0);
            // Existing fuel manifests retain their declared kind. fuels stores
            // burn ticks, not a number of items; no new fuel buffer is invented.
            else if (step.fuelPort().filter(custody::equals).isPresent() && step.fuels().containsKey(item)) return 0;
        }
        if (present <= protectedQuantity) return 0;
        // Local supplies in the accepted schedule may outlive a preparation.
        // Only its assigned quantities are reserved; an unused captured lot is
        // not a commitment. Use the same witness at advice and at stock TAKE.
        var origin = port == ActorContainerItemOrder.StationPort.INPUT
                ? ProductionMaterialWitness.Origin.LOCAL_INPUT : ProductionMaterialWitness.Origin.LOCAL_FUEL;
        if (selected.materialProgramme().isPresent()) {
            var witness = selected.materialProgramme().orElseThrow().witness();
            for (var transfer : witness.transfers()) {
                var source = witness.supplies().get(transfer.source());
                if (source.origin() == origin && source.item().equals(item)
                        && source.scope().filter(producer.subject().value()::equals).isPresent())
                    protectedQuantity = Math.addExact(protectedQuantity, transfer.quantity());
            }
        }
        return Math.max(0, present - protectedQuantity);
    }
    public boolean permitsStationPickup(ResourceStockState stock, ActorContainerItemOrder order) {
        if (order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station)
                || station.port() == ActorContainerItemOrder.StationPort.OUTPUT) return true;
        return order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion
                ? quantity(portion) <= stationReclaimable(stock, station.spec(), station.port(), portion.itemKind())
                : releasesStationInputs(new CanonicalOwnerId(stock.owner().world(), CanonicalOwnerId.Kind.PRODUCTION_STATION, station.spec().id()));
    }
    public ResourceAllocationState admit(ResourceStockState stock, SettlementProductionPlan decision) {
        return admit(stock, decision, stock.resources());
    }
    ResourceAllocationState admit(ResourceStockState stock, SettlementProductionPlan decision, FungibleResourceLedger resources) {
        if (!stock.owner().world().equals(decision.owner().world()) || !stock.owner().subject().equals(decision.owner().subject()) || decision.sequence() <= sequence())
            throw new IllegalArgumentException("economic allocation lost its settlement or predecessor");
        var budget = new Budget(stock, resources, decision.stores(), decision.managedItems());
        var steps = new HashMap<SubjectId, SettlementProductionPlan.Step>();
        decision.steps().forEach(step -> steps.put(step.id(), step));
        var shortfalls = new HashSet<SubjectId>();
        for (var group : decision.allocations()) {
            if (shortfalls.contains(group.step())) continue;
            if (!budget.assign(steps.get(group.step()), group) && group.required()) shortfalls.add(group.step());
        }
        return new ResourceAllocationState(Optional.of(decision), budget.grants, budget.free, shortfalls, consumptions, householdConsumed, materialProgress.admit(decision),
                decision.materialProgramme().map(value -> productionUse.on(value.capturedAtTick() / ProductionUse.DAY_TICKS)).orElse(productionUse));
    }

    ResourceAllocationState produced(OwnerOperationId effect, StationStockUse use, FungibleResourceLedger before) {
        var materials = new TreeMap<String, Long>();
        use.lots().forEach((lot, quantity) -> materials.merge(before.lots().get(lot).itemKind(), (long) quantity, Math::addExact));
        return new ResourceAllocationState(plan, remaining, unassigned, shortfalls, consumptions, householdConsumed,
                materialProgress.produced(effect, use, before), productionUse.used(materials));
    }
    ResourceAllocationState extracted(ResourceExtractionAccrued effect) { return withProgress(materialProgress.extracted(effect)); }
    private ResourceAllocationState withProgress(ProductionMaterialProgress progress) {
        return progress == materialProgress ? this : new ResourceAllocationState(plan, remaining, unassigned, shortfalls, consumptions, householdConsumed, progress, productionUse);
    }

    /** Actual warehouse residue after commitments, shared by planning and confirmation. */
    static final class Budget {
        private final ResourceStockState stock;
        private final Map<String, Long> free;
        private final Map<EconomicResourceUse, Long> grants = new LinkedHashMap<>();
        private final Map<EconomicResourceUse, Long> pending = new HashMap<>();

        Budget(ResourceStockState stock, Set<SubjectId> stores, Set<String> managed) {
            this(stock, stock.resources(), stores, managed);
        }
        Budget(ResourceStockState stock, FungibleResourceLedger resources, Set<SubjectId> stores, Set<String> managed) {
            this.stock = stock;
            free = stored(resources, stock.owner().subject(), stores, managed);
            // An unobserved native TAKE still appears in the ledger. Its units
            // are unavailable to other work but already cover its own target.
            for (var retained : stock.pending().values()) {
                if (retained.observed().isPresent()) continue;
                var order = transfer(retained.request());
                if (order == null || order.direction() != ActorContainerItemOrder.Direction.TAKE
                        || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                        || !(warehouse(portion.sourceCustody()) || output(portion.sourceCustody())) || !stores.contains(((ResourceCustody.Container) portion.sourceCustody()).containerId())
                        || portion.claimId().isPresent()) continue;
                long units = quantity(portion);
                subtract(free, portion.itemKind(), units);
                retained.request().access().economicUse().ifPresent(use -> pending.merge(use, units, Math::addExact));
            }
            var accesses = stock.access().values().stream().flatMap(access -> access.economicUse().stream()).distinct()
                    .sorted(Comparator.comparing(EconomicResourceUse::toString)).toList();
            for (var use : accesses) {
                long keep = Math.min(free(use.item()), stock.allocations().remaining().getOrDefault(use, 0L));
                if (keep > 0) {
                    grants.put(use, keep);
                    subtract(free, use.item(), keep);
                }
            }
        }

        long free(String item) { return free.getOrDefault(item, 0L); }

        long covered(EconomicResourceUse use) {
            return present(stock, use.destination(), use.item()) + reserved(use);
        }
        long reserved(EconomicResourceUse use) { return pending.getOrDefault(use, 0L) + grants.getOrDefault(use, 0L); }

        boolean assign(SettlementProductionPlan.Step step, SettlementProductionPlan.Allocation group) {
            var wanted = new LinkedHashMap<EconomicResourceUse, Long>();
            group.materials().forEach((item, count) -> need(wanted, step, step.input(), item, count));
            group.fuel().forEach((item, count) -> need(wanted, step, step.fuelPort().orElseThrow(), item, count));
            var combined = new HashMap<String, Long>();
            wanted.forEach((use, count) -> combined.merge(use.item(), count, Math::addExact));
            if (combined.entrySet().stream().anyMatch(entry -> entry.getValue() > free(entry.getKey()))) return false;
            wanted.forEach((use, count) -> grants.merge(use, count, Math::addExact));
            combined.forEach((item, count) -> subtract(free, item, count));
            return true;
        }

        private void need(Map<EconomicResourceUse, Long> wanted, SettlementProductionPlan.Step step, ResourceCustody.Container port,
                String item, long target) {
            var use = new EconomicResourceUse(step.id(), step.producer(), port, item);
            long missing = target - covered(use);
            if (missing > 0) wanted.put(use, missing);
        }
    }

    public ResourceAllocationState spend(ResourceStockState stock, ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        if (!(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)) return this;
        if (!permitsStationPickup(stock, order))
            throw new IllegalArgumentException("station inputs still back a production step");
        if (plan.isPresent() && order.direction() == ActorContainerItemOrder.Direction.PLACE && portion.destinationCustody() instanceof ResourceCustody.Container destination
                && !warehouse(destination) && manages(portion.itemKind())) {
            var purpose = access.economicUse().orElseThrow(() -> new IllegalArgumentException("ECONOMIC_ALLOCATION_REQUIRED destination " + portion.itemKind()));
            if (!purpose.item().equals(portion.itemKind()) || !purpose.destination().equals(destination)
                    || order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station
                        && !station.spec().id().equals(purpose.producer().subject()))
                throw new IllegalArgumentException("economic delivery changed its admitted destination");
        }
        // Collecting OUTPUT into storage only relocates free stock. A direct
        // supply to another station spends that station's exact allocation,
        // just as a pickup from the warehouse does.
        if (order.direction() != ActorContainerItemOrder.Direction.TAKE
                || !(warehouse(portion.sourceCustody()) || output(portion.sourceCustody()) && access.economicUse().isPresent())
                || portion.claimId().isPresent()) return this;
        var use = access.economicUse();
        use.ifPresent(value -> {
            if (!value.item().equals(portion.itemKind())) throw new IllegalArgumentException("withdrawal changed its allocated material");
        });
        return spend(portion.itemKind(), quantity(portion), use);
    }
    public ResourceAllocationState spend(String kind, long quantity, Optional<EconomicResourceUse> use) {
        if (!manages(kind)) return this;
        if (quantity < 1 || available(kind, use) < quantity) throw new IllegalArgumentException("ECONOMIC_ALLOCATION_REQUIRED " + kind);
        if (use.isPresent()) {
            var next = new HashMap<>(remaining); next.put(use.orElseThrow(), next.get(use.orElseThrow()) - quantity);
            return new ResourceAllocationState(plan, next, unassigned, shortfalls, consumptions, householdConsumed, materialProgress, productionUse);
        }
        var next = new HashMap<>(unassigned); next.put(kind, next.get(kind) - quantity);
        return new ResourceAllocationState(plan, remaining, next, shortfalls, consumptions, householdConsumed, materialProgress, productionUse);
    }
    public ResourceAllocationState consumedByHousehold(ResourceStockChange.Borrow access, FungibleResourceLedger before, Map<SubjectId, Integer> lots) {
        if (access.activity().execution().activityKind() != io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.MEAL) return this;
        var totals = new TreeMap<>(householdConsumed);
        lots.forEach((lot, quantity) -> totals.merge(before.lots().get(lot).itemKind(), (long) quantity, Math::addExact));
        return new ResourceAllocationState(plan, remaining, unassigned, shortfalls, consumptions, totals, materialProgress, productionUse);
    }
    Map<String, Long> protectedHousehold(SettlementProductionPlan decision, FungibleResourceLedger resources) {
        var protectedFood = new TreeMap<String, Long>();
        decision.minimumUrgent().forEach(floor -> protectedFood.merge(floor.item(), floor.remaining(this), Math::max));
        var expedition = new HashSet<SubjectId>();
        decision.consumptions().forEach(use -> {
            var receipt = consumptions.get(use.consumer());
            if (receipt != null && receipt.use().equals(use.use())) expedition.addAll(receipt.loadedAccounts().keySet());
        });
        for (var account : resources.accounts().values()) if (account.custody() instanceof ResourceCustody.Actor && !expedition.contains(account.id()))
            protectedFood.replaceAll((item, needed) -> Math.max(0, needed - resources.unclaimedQuantity(account.id(), decision.owner().subject(), item)));
        return protectedFood;
    }
    public void require(StationStockUse use) {
        if (plan.isEmpty()) return;
        var step = plan.orElseThrow().step(use.producer()).orElseThrow(() -> new IllegalArgumentException("station has no accepted economic step"));
        var operation = switch (use) {
            case StationStockUse.Recipe recipe -> recipe.operation();
            case StationStockUse.Manufacture manufacture -> manufacture.operation();
            case StationStockUse.Repair repair -> repair.operation();
            case StationStockUse.Fuel ignored -> null;
        };
        if (operation != null && (!operation.outputId().equals(step.id()) || !operation.recipeId().equals(step.recipe())))
            throw new IllegalArgumentException("station consequence changed its economic step");
    }
    public static ActorContainerItemOrder transfer(ResourceStockChange.Prepared request) {
        if (request instanceof ResourceStockChange.Transfer transfer && transfer.order() instanceof ActorContainerItemOrder order) return order;
        return request instanceof ResourceStockSourceTransfer transfer ? transfer.order() : null;
    }
    private static Map<String, Long> stored(FungibleResourceLedger resources, SubjectId owner, Set<SubjectId> stores, Set<String> managed) {
        var result = new TreeMap<String, Long>(); managed.forEach(kind -> result.put(kind, 0L));
        for (var account : resources.accounts().values()) if (account.custody() instanceof ResourceCustody.Container container
                && (warehouse(container) || output(container)) && stores.contains(container.containerId())) {
            var kinds = account.lotQuantities().keySet().stream().map(id -> resources.lots().get(id).itemKind()).collect(java.util.stream.Collectors.toSet());
            for (var kind : kinds) if (managed.contains(kind))
                result.merge(kind, (long) resources.unclaimedQuantity(account.id(), owner, kind), Math::addExact);
        }
        return result;
    }
    private static long present(ResourceStockState stock, ResourceCustody.Container destination, String kind) {
        var id = ContainerResourceAccounts.id(destination);
        return stock.resources().accounts().containsKey(id) ? stock.resources().unclaimedQuantity(id, stock.owner().subject(), kind) : 0;
    }
    private static boolean warehouse(ResourceCustody custody) {
        return custody instanceof ResourceCustody.Container container && container.section().equals(ContainerSectionId.STOCK);
    }
    private static boolean output(ResourceCustody custody) {
        return custody instanceof ResourceCustody.Container container && container.section().equals(ContainerSectionId.OUTPUT);
    }
    private static long quantity(ActorContainerItemOrder.Portion.Fungible portion) { return portion.lotQuantities().values().stream().mapToLong(Integer::longValue).sum(); }
    private static void subtract(Map<String, Long> quantities, String kind, long count) { quantities.computeIfPresent(kind, (ignored, value) -> Math.max(0, value - count)); }
}
