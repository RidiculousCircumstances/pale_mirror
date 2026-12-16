package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Set;

/** Rebuildable wake reference. The consumer checks readiness against current
 * authoritative publications; a wake grants no work or resource authority. */
public sealed interface OwnerDependency permits OwnerReplyDependency, OwnerCalculationPartDependency, OwnerWorkResultDependency, OwnerOperationDependency, OwnerPublicationDependency, OwnerVersionDependency,
    OwnerCalculationDependency, OwnerNavigationDependency, OwnerReviewDependency, OwnerResultDependency, OwnerNativeEffectDependency, OwnerStockRequestDependency, OwnerProductionPlanDependency {
    Set<CanonicalOwnerId> producers();
    default boolean observes(CanonicalOwnerId producer) { return producers().contains(producer); }
}
