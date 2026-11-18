package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** A funded and consented commercial request, not an operator-created journey.
 * The mission owns fulfillment; the agreement's buyer retains payment. */
public record TransportAdmission(TransportJob mission, TradeAgreement agreement, FinanceOwnerState finance, TradeOwnerState seller) {
    public TransportAdmission {
        Objects.requireNonNull(mission); Objects.requireNonNull(agreement); Objects.requireNonNull(finance); Objects.requireNonNull(seller);
        var consent = seller.sales().get(agreement.buyer()); var hold = finance.ledger().reservations().get(agreement.funds().id());
        var home = switch (mission.itinerary()) { case SOURCE_DELIVERY -> agreement.seller().subject(); case DESTINATION_COLLECTION -> agreement.buyer().subject(); };
        if (!mission.requester().equals(agreement.buyer()) || !mission.requestId().equals(agreement.id()) || !mission.controller().subject().equals(home)
                || !(agreement.delivery() instanceof TradeAgreement.Group group) || !group.owner().equals(mission.controller()) || !group.mission().equals(mission.id())
                || !group.parcels().equals(mission.cargo().stream().map(ResourceCargoPermit::delivery).toList())
                || !mission.controller().world().equals(agreement.buyer().world()) || !seller.owner().equals(agreement.seller())
                || consent == null || consent.action() != TradeSaleChange.Action.RESERVE || !consent.agreement().equals(agreement)
                || !agreement.funds().equals(hold) || mission.cargo().stream().mapToInt(value -> value.claim().quantity()).sum() != agreement.quantity()
                || mission.cargo().stream().anyMatch(value -> !value.claim().itemKind().equals(agreement.item()) || !value.source().subject().equals(agreement.seller().subject())
                    || !value.destination().subject().equals(agreement.buyer().subject())))
            throw new IllegalArgumentException("transport dispatch lacks its exact funded agreement, seller consent or economic home");
    }
}
