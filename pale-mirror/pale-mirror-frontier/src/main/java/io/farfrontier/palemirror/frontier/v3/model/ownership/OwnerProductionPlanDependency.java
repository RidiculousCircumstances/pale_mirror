package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Set;

/** Confirmation names the complete submitted witness, not just a later revision. */
public record OwnerProductionPlanDependency(SettlementProductionPlan plan) implements OwnerDependency {
    public OwnerProductionPlanDependency { Objects.requireNonNull(plan); }
    @Override public Set<CanonicalOwnerId> producers() { return Set.of(plan.owner()); }
    public String resultKey() { return "production-plan-result:" + plan.owner().subject().value() + "/" + plan.sequence(); }
}
