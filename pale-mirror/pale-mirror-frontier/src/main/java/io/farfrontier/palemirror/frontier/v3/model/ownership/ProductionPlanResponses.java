package io.farfrontier.palemirror.frontier.v3.model.ownership;

/** Exact canonical evidence shared by request reconciliation and diagnostics.
 * An older publication/read is not refusal; a newer different plan is not success. */
public final class ProductionPlanResponses {
    private ProductionPlanResponses() { }
    public enum Status { CONFIRMED, NOT_CONFIRMED, SUPERSEDED, IDENTITY_CONFLICT }
    public static Status observe(SettlementProductionPlan expected, SettlementEconomyState state) {
        if (!state.owner().equals(expected.owner())) throw new IllegalArgumentException("foreign plan publication");
        var current = state.production();
        if (current.filter(expected::equals).isPresent()) return Status.CONFIRMED;
        long sequence = current.map(SettlementProductionPlan::sequence).orElse(0L);
        return sequence < expected.sequence() ? Status.NOT_CONFIRMED
                : sequence > expected.sequence() ? Status.SUPERSEDED : Status.IDENTITY_CONFLICT;
    }
}
