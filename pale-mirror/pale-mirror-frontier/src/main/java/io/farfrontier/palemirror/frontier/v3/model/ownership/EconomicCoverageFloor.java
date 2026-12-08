package io.farfrontier.palemirror.frontier.v3.model.ownership;

/** A dated household minimum shared by economic advice and stock admission.
 * Confirmed consumption advances one stock-owned counter; it is not a second
 * inventory balance or an indefinitely renewed reserve. */
public record EconomicCoverageFloor(String item, long quantity, long deadlineTick, long consumedAtCapture) {
    public EconomicCoverageFloor {
        if (item.isBlank() || quantity < 1 || deadlineTick < 0 || consumedAtCapture < 0)
            throw new IllegalArgumentException("invalid domestic coverage floor");
    }
    public long remaining(ResourceAllocationState stock) {
        return Math.max(0, quantity - Math.max(0, stock.householdConsumed().getOrDefault(item, 0L) - consumedAtCapture));
    }
}
