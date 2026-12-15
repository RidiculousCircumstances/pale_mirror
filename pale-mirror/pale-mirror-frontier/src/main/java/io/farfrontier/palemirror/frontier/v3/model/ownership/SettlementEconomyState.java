package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Local economic decisions and their addressed deliveries. Physical resources
 * and worker authority remain with their independent owners. */
public record SettlementEconomyState(CanonicalOwnerId owner, long revision, ResidentWorkPermissions permissions, int guardTarget,
        long offerSequence, Optional<GuardRecruitmentOffer> pending, Optional<Settled> lastSettled,
        Optional<SettlementProductionPlan> production, long productionAdmitted) {
    public SettlementEconomyState(CanonicalOwnerId owner, long revision, ResidentWorkPermissions permissions, int guardTarget,
            long offerSequence, Optional<GuardRecruitmentOffer> pending, Optional<Settled> lastSettled) {
        this(owner, revision, permissions, guardTarget, offerSequence, pending, lastSettled, Optional.empty(), 0);
    }
    public record Settled(GuardRecruitmentOffer offer, boolean appointed) {
        public Settled { Objects.requireNonNull(offer); }
    }
    public SettlementEconomyState {
        Objects.requireNonNull(owner); Objects.requireNonNull(permissions); Objects.requireNonNull(pending); Objects.requireNonNull(lastSettled);
        Objects.requireNonNull(production);
        if (productionAdmitted < 0 || productionAdmitted > production.map(SettlementProductionPlan::sequence).orElse(0L)
                || production.filter(plan -> !plan.owner().equals(owner)).isPresent()) throw new IllegalArgumentException("foreign economic production decision");
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || revision < 0 || offerSequence < 0 || guardTarget < 0)
            throw new IllegalArgumentException("economy requires its explicit owner and sequence");
        pending.ifPresent(offer -> {
            if (!offer.operation().producer().equals(owner) || offer.operation().sequence() != offerSequence)
                throw new IllegalArgumentException("employment delivery lost its exact retained identity");
        });
        lastSettled.ifPresent(settled -> {
            if (!settled.offer().operation().producer().equals(owner) || settled.offer().operation().sequence() > offerSequence)
                throw new IllegalArgumentException("foreign economic completion");
        });
    }
    /** The persistent owner supplies its registered household on admission and recovery. */
    public void requireResidents(Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId> residents) {
        if (permissions.workers().values().stream().anyMatch(workers -> !residents.containsAll(workers)))
            throw new IllegalArgumentException("economic staffing contains an unregistered resident");
    }
    /** Accepted quantity and cash limits from the shared settlement portfolio. */
    public record Purchase(long quantity, long spending) {
        public boolean covers(TradeAgreement agreement) {
            return agreement.quantity() <= quantity && agreement.price().raw() <= spending;
        }
    }
    private static final Purchase NO_PURCHASE = new Purchase(0, 0);
    public Purchase purchase(String item) {
        return production.map(SettlementProductionPlan::supply).map(plan -> new Purchase(
                plan.preferredPurchaseQuantities().getOrDefault(item, 0L),
                plan.preferredPurchaseSpending().getOrDefault(item, 0L))).orElse(NO_PURCHASE);
    }
    public static SettlementEconomyState fresh(CanonicalOwnerId owner, ResidentWorkPermissions permissions) {
        return new SettlementEconomyState(owner, 0, permissions, 0, 0, Optional.empty(), Optional.empty());
    }
}
