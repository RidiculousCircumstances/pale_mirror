package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;

/** Closed two-home control, one courier and one item. Both ledgers can retain
 * the same parcel evidence until the handoff acknowledgement reaches the source. */
public record ExchangeBalance(int source, int detached, int destination, FixedScalar payer,
        FixedScalar payee, FixedScalar held) {
    public static ExchangeBalance observe(TradeJob order, ResourceStockState source,
            ResourceStockState destination, FinanceOwnerState finance) {
        var permit = order.cargo();
        var agreement = order.agreement();
        if (!source.owner().equals(permit.source()) || !destination.owner().equals(permit.destination())
                || !finance.owner().world().equals(source.owner().world()))
            throw new IllegalArgumentException("exchange owner scope changed");
        var outgoing = source.cargo().entry(agreement.buyer(), permit.delivery());
        var incoming = destination.cargo().entry(agreement.buyer(), permit.delivery());
        int detached = 0;
        if (outgoing != null && outgoing.phase() == ResourceCargoState.Phase.EXPORTED) {
            var parcel = outgoing.parcel().orElseThrow();
            if (!parcel.delivery().equals(permit.delivery()) || !parcel.item().equals(agreement.item())
                    || parcel.quantity() != agreement.quantity() || !parcel.source().equals(agreement.seller().subject())
                    || !parcel.recipient().equals(agreement.buyer().subject()))
                throw new IllegalStateException("exported parcel disagrees with the sale");
            if (incoming == null || incoming.phase() == ResourceCargoState.Phase.RESERVED)
                detached = parcel.quantity();
            else if (incoming.phase() == ResourceCargoState.Phase.IMPORTED) {
                if (!incoming.parcel().equals(outgoing.parcel()))
                    throw new IllegalStateException("imported cargo differs from source handoff");
            } else if (incoming.phase() != ResourceCargoState.Phase.FINISHED)
                throw new IllegalStateException("closed pair lacks a live recipient");
        }
        var ledger = finance.ledger();
        var hold = ledger.reservations().get(agreement.funds().id());
        if (hold != null && !hold.equals(agreement.funds())) throw new IllegalStateException("foreign money hold");
        return new ExchangeBalance(source.resources().totalQuantity(agreement.seller().subject(), agreement.item()),
                detached, destination.resources().totalQuantity(agreement.buyer().subject(), agreement.item()),
                ledger.require(agreement.buyer().subject()).balance(), ledger.require(agreement.seller().subject()).balance(),
                hold == null ? FixedScalar.ZERO : hold.amount());
    }

    public int total() { return Math.addExact(source, Math.addExact(detached, destination)); }

    public void requireConserved(ExchangeBalance opening) {
        Objects.requireNonNull(opening);
        if (total() != opening.total() || !payer.plus(payee).equals(opening.payer.plus(opening.payee)))
            throw new IllegalStateException("cross-settlement inventory or money diverged");
    }
}
