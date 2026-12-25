package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** Buyer-owned commercial obligation. The independent transport owner alone
 * advances the proposed mission after its funded dispatch is admitted. */
public record GroupTradeJob(TradeAgreement agreement, TransportJob proposal, Phase phase, int acquired, long sequence, long transition) {
    public enum Phase {
        FUNDING(1), CONSENT(2), DISPATCHING(3), WAITING(4), PAYING(5), CLEARING(6), CANCELLING(7), REFUNDING(8), RESERVING_TRANSPORT(9);
        private final int tag; Phase(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Phase require(int tag) { for (var phase : values()) if (phase.tag == tag) return phase; throw new IllegalArgumentException("unknown grouped trade phase"); }
    }
    public GroupTradeJob {
        Objects.requireNonNull(agreement); Objects.requireNonNull(proposal); Objects.requireNonNull(phase);
        if (!(agreement.delivery() instanceof TradeAgreement.Group group) || !group.owner().equals(proposal.controller()) || !group.mission().equals(proposal.id())
                || !group.parcels().equals(proposal.cargo().stream().map(ResourceCargoPermit::delivery).toList())
                || !agreement.buyer().equals(proposal.requester()) || !agreement.id().equals(proposal.requestId())
                || proposal.phase() != TransportJob.Phase.ADMITTING || proposal.transition() != 1
                || acquired < 0 || acquired > agreement.quantity() || sequence < 1 || agreement.sequence() != sequence || transition < 1
                || proposal.cargo().stream().mapToInt(value -> value.claim().quantity()).sum() != agreement.quantity())
            throw new IllegalArgumentException("group trade lost its exact funded contract or transport proposal");
    }
    public GroupTradeJob phase(Phase next) { return new GroupTradeJob(agreement, proposal, next, acquired, sequence, Math.incrementExact(transition)); }
    public GroupTradeJob acquired(int count) { return new GroupTradeJob(agreement, proposal, count == 0 ? Phase.CANCELLING : Phase.PAYING, count, sequence, Math.incrementExact(transition)); }
}
