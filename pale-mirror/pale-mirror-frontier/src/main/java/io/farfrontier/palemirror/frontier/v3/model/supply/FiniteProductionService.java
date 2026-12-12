package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** A complete, bounded service in the hypothetical production model. Its
 * output is a solver token, never an inventory item or an execution receipt. */
public record FiniteProductionService(String key, List<SupplyPlanner.Process> alternatives,
        Map<String, ProductionChainAllocation.ProcessStock> workplaces, ProductionPortfolioChoice.ServiceValue value, long deadline) {
    public FiniteProductionService {
        alternatives = List.copyOf(alternatives); workplaces = Map.copyOf(workplaces);
        if (!key.startsWith("service:") || alternatives.isEmpty() || value == null || deadline < 1
                || alternatives.stream().anyMatch(process -> !process.product().equals(key)
                    || process.outputPerBatch() != 1 || process.maximumBatches() != 1)
                || alternatives.stream().map(SupplyPlanner.Process::id).distinct().count() != alternatives.size()
                || !alternatives.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toSet()).containsAll(workplaces.keySet()))
            throw new IllegalArgumentException("invalid finite production service");
    }
    public Set<String> processes() {
        return alternatives.stream().map(SupplyPlanner.Process::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
