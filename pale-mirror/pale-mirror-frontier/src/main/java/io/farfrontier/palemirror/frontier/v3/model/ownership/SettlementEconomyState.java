package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Local staffing policy and one retained employment delivery. No resident, item or assignment is copied here. */
public record SettlementEconomyState(CanonicalOwnerId owner, long revision, ResidentWorkPermissions permissions, int guardTarget,
        long offerSequence, Optional<GuardRecruitmentOffer> pending, Optional<Settled> lastSettled) {
    public record Settled(GuardRecruitmentOffer offer, boolean appointed) {
        public Settled { Objects.requireNonNull(offer); }
    }
    public SettlementEconomyState {
        Objects.requireNonNull(owner); Objects.requireNonNull(permissions); Objects.requireNonNull(pending); Objects.requireNonNull(lastSettled);
        if (owner.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY || revision < 0 || offerSequence < 0 || guardTarget < 0)
            throw new IllegalArgumentException("economy requires its explicit owner and sequence");
        pending.ifPresent(offer -> {
            if (!offer.operation().producer().equals(owner) || offer.operation().sequence() != offerSequence || offer.desiredStaffing() != guardTarget
                    || !permissions.permits(ResidentWorkKind.GUARD, offer.residentAuthority().subject()))
                throw new IllegalArgumentException("employment delivery lacks its local staffing permission");
        });
        lastSettled.ifPresent(settled -> {
            if (!settled.offer().operation().producer().equals(owner) || settled.offer().operation().sequence() > offerSequence)
                throw new IllegalArgumentException("foreign economic completion");
        });
    }
    public static SettlementEconomyState fresh(CanonicalOwnerId owner, ResidentWorkPermissions permissions) {
        return new SettlementEconomyState(owner, 0, permissions, 0, 0, Optional.empty(), Optional.empty());
    }
}
