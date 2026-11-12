package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ResidentWorkPermissions;
import java.util.*;

public sealed interface SettlementEconomyEvent permits SettlementEconomyEvent.Reviewed, SettlementEconomyEvent.Completed {
    SettlementEconomyState apply(SettlementEconomyState state);
    record Reviewed(long expectedRevision, ResidentWorkPermissions permissions, int guardTarget, Optional<GuardRecruitmentOffer> offer) implements SettlementEconomyEvent {
        public Reviewed { Objects.requireNonNull(permissions); Objects.requireNonNull(offer); if (guardTarget < 0) throw new IllegalArgumentException("negative guard demand"); }
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (state.revision() != expectedRevision || state.pending().isPresent()
                    || offer.filter(value -> !value.operation().producer().equals(state.owner())
                        || value.operation().sequence() != Math.incrementExact(state.offerSequence())).isPresent())
                throw new IllegalArgumentException("economic review lost its exact local predecessor");
            return new SettlementEconomyState(state.owner(), Math.incrementExact(state.revision()), permissions, guardTarget,
                    offer.map(value -> value.operation().sequence()).orElse(state.offerSequence()), offer, state.lastSettled());
        }
    }
    record Completed(GuardRecruitmentOffer offer, boolean appointed) implements SettlementEconomyEvent {
        public Completed { Objects.requireNonNull(offer); }
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (!state.pending().equals(Optional.of(offer))) throw new IllegalArgumentException("completion belongs to another employment delivery");
            return new SettlementEconomyState(state.owner(), Math.incrementExact(state.revision()), state.permissions(), state.guardTarget(), state.offerSequence(),
                    Optional.empty(), Optional.of(new SettlementEconomyState.Settled(offer, appointed)));
        }
    }
}
