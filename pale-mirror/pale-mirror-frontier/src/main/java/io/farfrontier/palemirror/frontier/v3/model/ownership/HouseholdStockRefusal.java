package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Optional;

/** A stock owner may refuse an ordinary household withdrawal, for example when the accepted plan
 * has no free units of that food. The visit ends, its access is released and the resident is free
 * to choose again; nothing moved and no portion remains promised. */
public final class HouseholdStockRefusal {
    private HouseholdStockRefusal() { }

    public static Optional<SettlementActivityState.Changed> reconsider(SettlementActivityState state, ResourceStockChange request,
            ResourceStockState stock, ResidentAuthorityState resident) {
        var use = state.stock().filter(value -> value.request().equals(request)).orElse(null);
        if (use == null || !(request instanceof ResourceStockChange.Prepared || request instanceof ResourceStockColdChange)
                || !use.access().equals(stock.access().get(state.owner())) || stock.pending().containsKey(state.owner())) return Optional.empty();
        var release = new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.RESOURCE_RELEASE,
                use.access().operation().sequence() + 1), use.access());
        var person = state.people().get(use.resident());
        boolean transfer = request instanceof ResourceStockChange.Transfer || request instanceof ResourceStockColdChange.Transfer;
        if (person.production().isPresent() && transfer) {
            var job = person.production().orElseThrow();
            if (job.phase() == HouseholdProductionJob.Phase.TAKE)
                person = person.withProduction(Optional.of(job.refuelling().isPresent() ? job.refuelUnused(job.changedAt()) : job.clearing(job.changedAt())));
            else if (job.phase() == HouseholdProductionJob.Phase.PLACE && job.materialTrip())
                person = person.withProduction(Optional.of(job.waitingReturn(job.changedAt())));
        }
        if (transfer && person.meal().isPresent() && resident != null) {
            var meal = person.meal().orElseThrow();
            if (resident.permitsActuation(meal.activity().executionId())) person = person.withMeal(Optional.of(meal.clearing(meal.phaseAt())));
        }
        return Optional.of(new SettlementActivityState.Changed(state.revision(), use.resident(), person,
                Optional.of(new SettlementActivityState.StockUse(use.resident(), release))));
    }
}
