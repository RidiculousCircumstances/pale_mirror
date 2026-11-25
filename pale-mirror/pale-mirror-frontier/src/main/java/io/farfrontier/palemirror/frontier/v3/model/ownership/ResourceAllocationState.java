package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Stock-owned spending permissions, not a second inventory. Newly produced or
 * observed units acquire no economic spending permission until allocation.
 * Native admission spends permission before execution; its retained request
 * remains authoritative through observation even if the plan changes. */
public record ResourceAllocationState(Optional<SettlementProductionPlan> plan,
        Map<EconomicResourceUse, Long> remaining, Map<String, Long> unassigned) {
    public ResourceAllocationState {
        Objects.requireNonNull(plan); remaining = Map.copyOf(remaining); unassigned = Map.copyOf(unassigned);
        if (remaining.size() > 8192 || unassigned.size() > 256
                || remaining.values().stream().anyMatch(value -> value < 0)
                || unassigned.values().stream().anyMatch(value -> value < 0)
                || plan.isEmpty() && (!remaining.isEmpty() || !unassigned.isEmpty()))
            throw new IllegalArgumentException("invalid bounded economic assignments");
    }
    public static ResourceAllocationState fresh() { return new ResourceAllocationState(Optional.empty(), Map.of(), Map.of()); }
    public long sequence() { return plan.map(SettlementProductionPlan::sequence).orElse(0L); }
    public boolean manages(String kind) { return plan.filter(value -> value.managedItems().contains(kind)).isPresent(); }
    public long available(String kind, Optional<EconomicResourceUse> use) {
        if (!manages(kind)) return Long.MAX_VALUE;
        return use.map(value -> remaining.getOrDefault(value, 0L)).orElseGet(() -> unassigned.getOrDefault(kind, 0L));
    }
    public Optional<EconomicResourceUse> purpose(CanonicalOwnerId producer, ResourceCustody destination, String item) {
        if (!(destination instanceof ResourceCustody.Container container)) return Optional.empty();
        return plan.flatMap(value -> value.step(producer)).filter(step -> step.input().equals(container) || step.fuelPort().filter(container::equals).isPresent())
                .map(step -> new EconomicResourceUse(step.id(), producer, container, item));
    }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement> fuel(CanonicalOwnerId producer) {
        return plan.flatMap(value -> value.step(producer)).flatMap(step -> remaining.entrySet().stream()
                .filter(entry -> entry.getValue() > 0 && entry.getKey().step().equals(step.id()) && entry.getKey().producer().equals(producer)
                        && step.fuelPort().filter(entry.getKey().destination()::equals).isPresent())
                .sorted(Comparator.comparing(entry -> entry.getKey().item())).findFirst()
                .map(entry -> new io.farfrontier.palemirror.frontier.v3.model.supply.FuelRequirement(entry.getKey().item(), Math.min(64, entry.getValue()))));
    }
    public ResourceAllocationState admit(ResourceStockState stock, SettlementProductionPlan decision) {
        if (!stock.owner().world().equals(decision.owner().world()) || !stock.owner().subject().equals(decision.owner().subject()) || decision.sequence() <= sequence())
            throw new IllegalArgumentException("economic allocation lost its settlement or predecessor");
        var free = stored(stock, decision);
        // Already admitted HOT effects keep their real source portion. The new
        // decision cannot assign those still-visible units a second time.
        for (var pending : stock.pending().values()) {
            var order = transfer(pending.request());
            if (order != null && order.direction() == ActorContainerItemOrder.Direction.TAKE
                    && order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion && warehouse(portion.sourceCustody()))
                subtract(free, portion.itemKind(), quantity(portion));
        }
        var grants = new LinkedHashMap<EconomicResourceUse, Long>();
        // Preserve a borrower already at the source. Its exact purpose survives
        // generation changes; unused grants disappear when that access closes.
        for (var access : stock.access().values()) access.economicUse().ifPresent(use -> {
            long keep = Math.min(free.getOrDefault(use.item(), 0L), remaining.getOrDefault(use, 0L));
            if (keep > 0 && !grants.containsKey(use)) { grants.put(use, keep); subtract(free, use.item(), keep); }
        });
        // Conversion inputs are assigned before fuel. A fallback can use only
        // the residue; it cannot burn the material allocated to its supplier.
        for (var step : decision.steps()) for (var material : new TreeMap<>(step.materials()).entrySet()) {
            var use = new EconomicResourceUse(step.id(), step.producer(), step.input(), material.getKey());
            long needed = Math.max(0, material.getValue() - present(stock, step.input(), material.getKey()) - grants.getOrDefault(use, 0L) - pinned(stock, use));
            grant(grants, free, use, needed);
        }
        for (var step : decision.steps()) if (step.fuelPort().isPresent() && !step.fuels().isEmpty() && step.heat() > 0) {
            var destination = step.fuelPort().orElseThrow();
            var kinds = new TreeSet<String>(); long backed = 0;
            for (var fuel : step.fuels().entrySet()) {
                long count = present(stock, destination, fuel.getKey());
                if (count > 0) kinds.add(fuel.getKey());
                var key = new EconomicResourceUse(step.id(), step.producer(), destination, fuel.getKey());
                backed = Math.addExact(backed, Math.multiplyExact(count + pinned(stock, key) + grants.getOrDefault(key, 0L), fuel.getValue()));
            }
            long missing = Math.max(0, step.heat() - backed);
            var candidates = step.fuels().keySet().stream().sorted(Comparator
                    .<String>comparingInt(kind -> step.preferredFuel().filter(kind::equals).isPresent() ? 0 : 1).thenComparing(java.util.function.Function.identity())).toList();
            for (var kind : candidates) {
                if (!kinds.isEmpty() && !kinds.contains(kind) && step.preferredFuel().filter(kind::equals).isEmpty()) continue;
                // Drain a previous kind rather than perpetually refilling it
                // while the chosen conversion fuel is already available.
                if (step.preferredFuel().filter(preferred -> !preferred.equals(kind) && free.getOrDefault(preferred, 0L) > 0).isPresent() && backed > 0) continue;
                long heat = step.preferredFuel().filter(kind::equals).isPresent() ? missing : Math.max(0, Math.min(missing, step.currentHeat() - backed));
                long wanted = Math.min(64 - present(stock, destination, kind), Math.ceilDiv(heat, step.fuels().get(kind)));
                var use = new EconomicResourceUse(step.id(), step.producer(), destination, kind);
                long assigned = grant(grants, free, use, Math.max(0, wanted - grants.getOrDefault(use, 0L)));
                if (assigned > 0 || grants.getOrDefault(use, 0L) > 0) break; // PLACE retains the actual mixed-kind capacity wait.
            }
        }
        return new ResourceAllocationState(Optional.of(decision), grants, free);
    }
    public ResourceAllocationState spend(ResourceStockState stock, ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        if (!(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)) return this;
        if (plan.isPresent() && order.direction() == ActorContainerItemOrder.Direction.PLACE && portion.destinationCustody() instanceof ResourceCustody.Container destination
                && !warehouse(destination) && manages(portion.itemKind())) {
            var purpose = access.economicUse().orElseThrow(() -> new IllegalArgumentException("ECONOMIC_ALLOCATION_REQUIRED destination " + portion.itemKind()));
            if (!purpose.item().equals(portion.itemKind()) || !purpose.destination().equals(destination)
                    || order.containerEndpoint() instanceof ActorContainerItemOrder.ContainerEndpoint.FungibleStation station
                        && !station.spec().id().equals(purpose.producer().subject()))
                throw new IllegalArgumentException("economic delivery changed its admitted destination");
        }
        if (order.direction() != ActorContainerItemOrder.Direction.TAKE || !warehouse(portion.sourceCustody()) || portion.claimId().isPresent()) return this;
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
            return new ResourceAllocationState(plan, next, unassigned);
        }
        var next = new HashMap<>(unassigned); next.put(kind, next.get(kind) - quantity);
        return new ResourceAllocationState(plan, remaining, next);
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
    private static long grant(Map<EconomicResourceUse, Long> grants, Map<String, Long> free, EconomicResourceUse use, long wanted) {
        long count = Math.min(wanted, free.getOrDefault(use.item(), 0L));
        if (count > 0) { grants.merge(use, count, Math::addExact); subtract(free, use.item(), count); }
        return count;
    }
    private static Map<String, Long> stored(ResourceStockState stock, SettlementProductionPlan decision) {
        var result = new TreeMap<String, Long>(); decision.managedItems().forEach(kind -> result.put(kind, 0L));
        for (var account : stock.resources().accounts().values()) if (account.custody() instanceof ResourceCustody.Container container
                && warehouse(container) && decision.stores().contains(container.containerId())) {
            var kinds = account.lotQuantities().keySet().stream().map(id -> stock.resources().lots().get(id).itemKind()).collect(java.util.stream.Collectors.toSet());
            for (var kind : kinds) if (decision.managedItems().contains(kind))
                result.merge(kind, (long) stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), kind), Math::addExact);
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
    private static long quantity(ActorContainerItemOrder.Portion.Fungible portion) { return portion.lotQuantities().values().stream().mapToLong(Integer::longValue).sum(); }
    private static long pinned(ResourceStockState stock, EconomicResourceUse use) {
        return stock.pending().values().stream().filter(value -> value.request().access().economicUse().equals(Optional.of(use)))
                .map(value -> transfer(value.request())).filter(Objects::nonNull).filter(order -> order.direction() == ActorContainerItemOrder.Direction.TAKE)
                .mapToLong(order -> quantity((ActorContainerItemOrder.Portion.Fungible) order.portion())).sum();
    }
    private static void subtract(Map<String, Long> quantities, String kind, long count) { quantities.computeIfPresent(kind, (ignored, value) -> Math.max(0, value - count)); }
}
