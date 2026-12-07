package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ClaimAllocation;
import java.util.*;

/** Captured obligations shared with the production allocator. Quantities are
 * actual outstanding inputs, not a second stock ledger or execution grant. */
public record ProductionCommitments(Map<String, Long> inputs, Map<String, Long> workerTicks,
                                    Set<SubjectId> earmarkedAccounts, Map<String, Long> deadlines,
                                    Map<String, Long> coveredDemand, Map<String, Long> urgentCoverage, Map<String, Long> addedTargets) {
    public static final ProductionCommitments NONE = new ProductionCommitments(Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), Map.of(), Map.of());
    public ProductionCommitments {
        addedTargets = Map.copyOf(addedTargets); deadlines = Map.copyOf(deadlines); coveredDemand = Map.copyOf(coveredDemand); urgentCoverage = Map.copyOf(urgentCoverage);
        inputs = Map.copyOf(inputs); workerTicks = Map.copyOf(workerTicks); earmarkedAccounts = Set.copyOf(earmarkedAccounts);
        if (java.util.stream.Stream.of(inputs, workerTicks, deadlines, coveredDemand, urgentCoverage, addedTargets)
                .flatMap(values -> values.values().stream()).anyMatch(value -> value < 0))
            throw new IllegalArgumentException("negative captured production obligation");
    }
    public static int outstanding(ResourceStockState stock, ResourceConsumptionCommitment use) {
        var receipt = stock.allocations().consumptions().get(use.consumer());
        if (receipt == null || !receipt.use().equals(use.use())) return use.quantity();
        int held = receipt.reservations().keySet().stream().map(stock.resources().claims()::get).filter(Objects::nonNull)
                .mapToInt(ClaimAllocation::quantity).sum();
        return Math.max(0, use.quantity() - receipt.covered() - held);
    }
    public static ProductionCommitments capture(ResourceStockState stock, List<ResourceConsumptionCommitment> uses,
                                                Map<String, Long> workers) {
        var inputs = new TreeMap<String, Long>(); var accounts = new HashSet<SubjectId>();
        var consumers = new HashSet<CanonicalOwnerId>();
        for (var use : uses) {
            if (!use.consumer().world().equals(stock.owner().world()) || !use.consumer().subject().equals(stock.owner().subject())
                    || !consumers.add(use.consumer())) throw new IllegalArgumentException("foreign or competing consumption obligation");
            inputs.merge(use.item(), (long) outstanding(stock, use), Math::addExact);
            var receipt = stock.allocations().consumptions().get(use.consumer());
            if (receipt != null && receipt.use().equals(use.use())) accounts.addAll(receipt.loadedAccounts().keySet());
        }
        return new ProductionCommitments(inputs, workers, accounts, Map.of(), Map.of(), Map.of(), inputs);
    }
    public Map<String, Long> remainingLabour(Map<String, Long> capacities) {
        var remaining = new TreeMap<>(capacities);
        workerTicks.forEach((worker, ticks) -> remaining.computeIfPresent(worker, (id, available) -> Math.max(0, available - ticks)));
        return Map.copyOf(remaining);
    }
}
