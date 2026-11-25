package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ResidentWorkPermissions;
import java.util.*;

public sealed interface SettlementEconomyEvent permits SettlementEconomyEvent.Reviewed, SettlementEconomyEvent.Staffed, SettlementEconomyEvent.Completed,
        SettlementEconomyEvent.ProductionPlanned, SettlementEconomyEvent.ProductionAdmitted {
    SettlementEconomyState apply(SettlementEconomyState state);
    record ProductionPlanned(long previous, SettlementProductionPlan plan) implements SettlementEconomyEvent {
        public ProductionPlanned { Objects.requireNonNull(plan); if (previous < 0 || plan.sequence() != previous + 1) throw new IllegalArgumentException("invalid production decision sequence"); }
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (!plan.owner().equals(state.owner()) || state.production().map(SettlementProductionPlan::sequence).orElse(0L) != previous || state.productionAdmitted() != previous)
                throw new IllegalArgumentException("previous economic decision is still awaiting stock admission");
            return new SettlementEconomyState(state.owner(), state.revision() + 1, state.permissions(), state.guardTarget(), state.offerSequence(), state.pending(), state.lastSettled(), Optional.of(plan), state.productionAdmitted());
        }
    }
    record ProductionAdmitted(long sequence) implements SettlementEconomyEvent {
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (state.production().map(SettlementProductionPlan::sequence).orElse(0L) != sequence || sequence <= state.productionAdmitted())
                throw new IllegalArgumentException("stock acknowledgement changed its economic decision");
            return new SettlementEconomyState(state.owner(), state.revision() + 1, state.permissions(), state.guardTarget(), state.offerSequence(), state.pending(), state.lastSettled(), state.production(), sequence);
        }
    }
    /** Staffing is independent of an outstanding recruitment delivery. Its own
     * predecessor excludes completion-only revisions, but includes newly issued offers. */
    record Staffed(ResidentWorkPermissions previous, int previousGuardTarget, long expectedOfferSequence,
            ResidentWorkPermissions permissions, int guardTarget) implements SettlementEconomyEvent {
        public Staffed {
            Objects.requireNonNull(previous); Objects.requireNonNull(permissions);
            if (previousGuardTarget < 0 || guardTarget < 0 || expectedOfferSequence < 0) throw new IllegalArgumentException("invalid staffing predecessor");
        }
        public boolean current(SettlementEconomyState state) {
            return state.permissions().equals(previous) && state.guardTarget() == previousGuardTarget && state.offerSequence() == expectedOfferSequence;
        }
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (!current(state)) throw new IllegalArgumentException("staffing lost its permission or recruitment predecessor");
            return new SettlementEconomyState(state.owner(), Math.incrementExact(state.revision()), permissions, guardTarget,
                    state.offerSequence(), state.pending(), state.lastSettled(), state.production(), state.productionAdmitted());
        }
    }
    record Reviewed(long expectedRevision, ResidentWorkPermissions permissions, int guardTarget, Optional<GuardRecruitmentOffer> offer) implements SettlementEconomyEvent {
        public Reviewed { Objects.requireNonNull(permissions); Objects.requireNonNull(offer); if (guardTarget < 0) throw new IllegalArgumentException("negative guard demand"); }
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (state.revision() != expectedRevision || state.pending().isPresent()
                    || offer.filter(value -> !value.operation().producer().equals(state.owner())
                        || value.operation().sequence() != Math.incrementExact(state.offerSequence())
                        || value.desiredStaffing() != guardTarget
                        || !permissions.permits(io.farfrontier.palemirror.frontier.v3.model.ResidentWorkKind.GUARD, value.residentAuthority().subject())).isPresent())
                throw new IllegalArgumentException("economic review lost its exact local predecessor");
            return new SettlementEconomyState(state.owner(), Math.incrementExact(state.revision()), permissions, guardTarget,
                    offer.map(value -> value.operation().sequence()).orElse(state.offerSequence()), offer, state.lastSettled(), state.production(), state.productionAdmitted());
        }
    }
    record Completed(GuardRecruitmentOffer offer, boolean appointed) implements SettlementEconomyEvent {
        public Completed { Objects.requireNonNull(offer); }
        public SettlementEconomyState apply(SettlementEconomyState state) {
            if (!state.pending().equals(Optional.of(offer))) throw new IllegalArgumentException("completion belongs to another employment delivery");
            return new SettlementEconomyState(state.owner(), Math.incrementExact(state.revision()), state.permissions(), state.guardTarget(), state.offerSequence(),
                    Optional.empty(), Optional.of(new SettlementEconomyState.Settled(offer, appointed)), state.production(), state.productionAdmitted());
        }
    }
}
