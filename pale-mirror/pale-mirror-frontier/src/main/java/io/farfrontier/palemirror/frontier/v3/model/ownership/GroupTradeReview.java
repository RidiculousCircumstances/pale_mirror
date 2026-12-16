package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Commercial continuation around a separately owned transport mission. No
 * participant movement, cargo mutation or group selection happens here. */
public final class GroupTradeReview {
    private GroupTradeReview() { }
    public record Input(TransportOwnerState transport, FinanceOwnerState finance, TradeOwnerState seller, ResourceStockState destination,
            SettlementEconomyState dispatchEconomy, SettlementEconomyState buyingEconomy, Optional<GroupTradeJob> offer, Optional<FinanceChange> refusedMoney, Optional<TradeSaleChange> refusedSale,
            boolean dispatchRefused, long tick, Optional<TradeMarketPricing.PurchaseConsent> purchaseConsent) { }
    public static Optional<TradeOwnerState.Changed> review(TradeOwnerState state, Input in) {
        var job = state.group().orElseGet(() -> in.offer().orElse(null)); if (job == null || state.job().isPresent()) return Optional.empty();
        if (!job.agreement().buyer().equals(state.owner()) || !job.agreement().seller().equals(in.seller().owner())
                || !job.proposal().controller().equals(in.transport().owner()) || !in.destination().owner().subject().equals(state.owner().subject())
                || !in.dispatchEconomy().owner().subject().equals(in.transport().owner().subject())
                || !in.buyingEconomy().owner().subject().equals(state.owner().subject())
                || !in.buyingEconomy().owner().world().equals(state.owner().world()) || !in.finance().owner().world().equals(state.owner().world())) return Optional.empty();
        if (state.group().isEmpty()) {
            if (!state.permitsPurchaseFrom(in.seller(), job.agreement().item()) || job.sequence() != state.sequence() + 1 || job.phase() != GroupTradeJob.Phase.RESERVING_TRANSPORT || job.agreement().expiresAt() <= in.tick() ||
                in.transport().job().isPresent()
                    || !in.buyingEconomy().purchase(job.agreement().item()).covers(job.agreement())
                    || in.purchaseConsent().filter(consent -> consent.covers(job.agreement(), in.tick())).isEmpty()
                    || state.quoteExpires() <= in.tick() || in.seller().quoteExpires() <= in.tick() || job.agreement().price().compareTo(in.finance().ledger().availableToReserve(state.owner().subject())) > 0
                    || state.intents().stream().noneMatch(intent -> intent.side() == GoodsTradeOrder.Side.BUY && intent.itemKind().equals(job.agreement().item())
                        && intent.quantity() >= job.agreement().quantity())
                    || in.seller().intents().stream().noneMatch(intent -> intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(job.agreement().item())
                        && intent.quantity() >= job.agreement().quantity() && intent.limit().compareTo(job.agreement().unitPrice()) <= 0)
                    || job.proposal().provisions().members().keySet().stream().anyMatch(actor -> !in.dispatchEconomy().permissions().permits(ResidentWorkKind.LOGISTICS, actor))) return Optional.empty();
            return changed(state, Optional.of(job), Optional.empty(), Optional.empty());
        }
        if (state.money().isPresent()) {
            var request = state.money().orElseThrow();
            if (in.finance().accepted(request)) return changed(state, Optional.of(job), Optional.empty(), state.counterparty());
            if (in.refusedMoney().equals(Optional.of(request))) {
                if (!(request instanceof FinanceChange.Hold)) throw new IllegalStateException("retained grouped-trade payment refused");
                return changed(state, Optional.of(job.phase(GroupTradeJob.Phase.CANCELLING)), Optional.empty(), state.counterparty());
            }
            return Optional.empty();
        }
        if (state.counterparty().isPresent()) {
            var request = state.counterparty().orElseThrow();
            if (in.seller().accepted(request)) return changed(state, Optional.of(job), state.money(), Optional.empty());
            if (in.refusedSale().equals(Optional.of(request))) {
                if (request.action() != TradeSaleChange.Action.RESERVE) throw new IllegalStateException("retained grouped-trade sale completion refused");
                return changed(state, Optional.of(job.phase(GroupTradeJob.Phase.CANCELLING)), state.money(), Optional.empty());
            }
            return Optional.empty();
        }
        var mission = in.transport().job().filter(value -> value.id().equals(job.proposal().id()) && value.requestId().equals(job.agreement().id()) && value.requester().equals(state.owner())).orElse(null);
        switch (job.phase()) {
            case RESERVING_TRANSPORT -> {
                if (mission != null && mission.phase() == TransportJob.Phase.WAITING_FUNDING) return phase(state, job, GroupTradeJob.Phase.FUNDING);
                if (in.dispatchRefused() || mission != null && (mission.phase() == TransportJob.Phase.LOST || mission.phase() == TransportJob.Phase.CANCELLING))
                    return phase(state, job, GroupTradeJob.Phase.CANCELLING);
            }
            case FUNDING -> {
                var hold = new FinanceChange.Hold(in.finance().owner(), operation(state, job, OwnerOperationId.Kind.FINANCE_HOLD), job.agreement().funds());
                return in.finance().accepted(hold) ? phase(state, job, GroupTradeJob.Phase.CONSENT) : changed(state, Optional.of(job), Optional.of(hold), Optional.empty());
            }
            case CONSENT -> {
                var sale = in.seller().sales().get(state.owner());
                if (sale != null && sale.action() == TradeSaleChange.Action.RESERVE && sale.agreement().equals(job.agreement())) return phase(state, job, GroupTradeJob.Phase.DISPATCHING);
                return changed(state, Optional.of(job), Optional.empty(), Optional.of(new TradeSaleChange(job.agreement(), TradeSaleChange.Action.RESERVE, in.tick())));
            }
            case DISPATCHING -> {
                if (mission != null && mission.phase() != TransportJob.Phase.WAITING_FUNDING && mission.phase() != TransportJob.Phase.ADMITTING) return phase(state, job, GroupTradeJob.Phase.WAITING);
                if (in.dispatchRefused()) return phase(state, job, GroupTradeJob.Phase.CANCELLING);
            }
            case WAITING -> {
                if (mission == null) throw new IllegalStateException("accepted group trade lost its unacknowledged mission");
                boolean checkingDelivery = switch (mission.phase()) {
                    case PLACE, RECEIPT, REPLENISHING, RETURNING, RELEASING, COMPLETE, LOST -> true;
                    default -> false;
                };
                if (!checkingDelivery) return Optional.empty();
                boolean allParcelsClosed = true;
                int acquired = 0, delivered = 0;
                for (var permit : mission.cargo()) {
                    var entry = in.destination().cargo().entry(in.transport().owner(), permit.delivery());
                    if (entry == null || !entry.terminal()) allParcelsClosed = false;
                    else if (entry.phase() == ResourceCargoState.Phase.FINISHED || entry.phase() == ResourceCargoState.Phase.LOST) {
                        acquired = Math.addExact(acquired, permit.claim().quantity());
                        if (entry.phase() == ResourceCargoState.Phase.FINISHED) delivered = Math.addExact(delivered, permit.claim().quantity());
                    }
                }
                // Arrival settles the purchase. The transport owner still
                // retains the returning group and its final receipt.
                if (allParcelsClosed && acquired > 0 || mission.phase() == TransportJob.Phase.COMPLETE || mission.phase() == TransportJob.Phase.LOST)
                    return Optional.of(new TradeOwnerState.Changed(state.revision(), state.grouped(Optional.of(job.acquired(acquired)), Optional.empty(), Optional.empty(), OptionalInt.of(delivered))));
            }
            case PAYING -> {
                var payment = new FinanceChange.Settle(in.finance().owner(), operation(state, job, OwnerOperationId.Kind.FINANCE_SETTLE), job.agreement().funds(), job.agreement().unitPrice().multiply(job.acquired()));
                if (!in.finance().accepted(payment)) return changed(state, Optional.of(job), Optional.of(payment), Optional.empty());
                var sale = in.seller().sales().get(state.owner());
                if (sale == null || sale.action() != TradeSaleChange.Action.COMPLETE || !sale.agreement().equals(job.agreement()))
                    return changed(state, Optional.of(job), Optional.empty(), Optional.of(new TradeSaleChange(job.agreement(), TradeSaleChange.Action.COMPLETE, in.tick())));
                return phase(state, job, GroupTradeJob.Phase.CLEARING);
            }
            case CANCELLING -> {
                if (mission != null && mission.phase() != TransportJob.Phase.COMPLETE && mission.phase() != TransportJob.Phase.LOST) {
                    if (mission.phase() == TransportJob.Phase.ADMITTING || mission.phase() == TransportJob.Phase.WAITING_FUNDING || mission.phase() == TransportJob.Phase.CANCELLING
                            || mission.phase() == TransportJob.Phase.RELEASING) return Optional.empty();
                    return phase(state, job, GroupTradeJob.Phase.WAITING);
                }
                var sale = in.seller().sales().get(state.owner());
                if (sale != null && sale.action() == TradeSaleChange.Action.RESERVE && sale.agreement().equals(job.agreement()))
                    return changed(state, Optional.of(job), Optional.empty(), Optional.of(new TradeSaleChange(job.agreement(), TradeSaleChange.Action.CANCEL, in.tick())));
                return phase(state, job, GroupTradeJob.Phase.REFUNDING);
            }
            case REFUNDING -> {
                if (in.finance().ledger().reservations().containsKey(job.agreement().funds().id())) return changed(state, Optional.of(job),
                        Optional.of(new FinanceChange.Cancel(in.finance().owner(), operation(state, job, OwnerOperationId.Kind.FINANCE_CANCEL), job.agreement().funds())), Optional.empty());
                return phase(state, job, GroupTradeJob.Phase.CLEARING);
            }
            case CLEARING -> { if (mission == null) return changed(state, Optional.empty(), Optional.empty(), Optional.empty()); }
        }
        return Optional.empty();
    }
    private static OwnerOperationId operation(TradeOwnerState state, GroupTradeJob job, OwnerOperationId.Kind kind) { return new OwnerOperationId(state.owner(), kind, job.sequence()); }
    private static Optional<TradeOwnerState.Changed> phase(TradeOwnerState state, GroupTradeJob job, GroupTradeJob.Phase phase) { return changed(state, Optional.of(job.phase(phase)), Optional.empty(), Optional.empty()); }
    private static Optional<TradeOwnerState.Changed> changed(TradeOwnerState state, Optional<GroupTradeJob> job, Optional<FinanceChange> money, Optional<TradeSaleChange> sale) {
        return Optional.of(new TradeOwnerState.Changed(state.revision(), state.grouped(job, money, sale)));
    }
}
