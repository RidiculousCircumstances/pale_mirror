package io.farfrontier.palemirror.frontier.v3.model.economy;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection;
import io.farfrontier.palemirror.frontier.v3.model.ownership.TradeMarketPricing;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import java.util.*;

/** One sequential sale and purchase against the same domestic plan. Current
 * quotations can expire before settlement; these alternatives never reserve money. */
public final class EconomicExchangePlanning {
    private EconomicExchangePlanning() { }

    public record Exchange(SubjectId sale, SubjectId purchase, String item, int additionalUnits,
            int totalUnits, long proceeds, long invoice, long receiptTick, long arrivalTick, boolean requiresNewQuote) { }

    public static Optional<Exchange> next(SubjectId home, SupplyPlanner.Plan supply,
            List<EconomicExportPlanning.SourceSale> sales, Collection<TradeMarketPricing.Offer> imports, long now) {
        if (sales.isEmpty() || imports.isEmpty() || supply.economy().isEmpty()) return Optional.empty();
        var domestic = supply.economy().orElseThrow();
        Exchange best = null;
        for (var sale : sales) {
            var lane = sale.order().lane();
            if (!home.equals(lane.seller()) || lane.expires() <= now || sale.receiptTick() < now) continue;
            long revenue = Math.multiplyExact(lane.goods().raw(), sale.quantity());
            for (var offer : imports) {
                if (!home.equals(offer.buyer()) || offer.departure() != ProcurementSelection.Departure.READY
                        || offer.expires() <= now || offer.atTick() > now || lane.item().equals(offer.item())) continue;
                var need = supply.demands().get(offer.item());
                if (need == null || need.purchase() == 0) continue;
                long departure = sale.receiptTick();
                if (lane.organizer().equals(offer.organizer())) departure = Math.addExact(departure, sale.order().returnTicks());
                long arrival = Math.addExact(departure, offer.deliveryTicks());
                if (arrival - now > Math.min(domestic.horizonTicks(), need.deadlineTicks())) continue;
                int wanted = (int) Math.min(offer.quantity(), need.purchase());
                long money = domestic.purchaseBudgets().getOrDefault(offer.item(), 0L);
                int before = offer.affordableQuantity(wanted, money);
                int after = offer.affordableQuantity(wanted, Math.addExact(money, revenue));
                if (after <= before) continue;
                var candidate = new Exchange(lane.reference(), offer.reference(), offer.item(), after - before, after,
                        revenue, offer.invoice(after), sale.receiptTick(), arrival,
                        offer.expires() <= departure || lane.expires() <= sale.receiptTick() - lane.deliveryTicks());
                if (best == null || prefer(candidate, best, supply)) best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    public static boolean prefer(Exchange next, Exchange previous, SupplyPlanner.Plan supply) {
        if (next.requiresNewQuote() != previous.requiresNewQuote()) return !next.requiresNewQuote();
        var a = supply.require(next.item());
        var b = supply.require(previous.item());
        int urgency = Long.compare(a.deadlineTicks(), b.deadlineTicks());
        if (urgency != 0) return urgency < 0;
        // Compare the fraction of missing units covered, across different goods.
        var left = java.math.BigInteger.valueOf(next.additionalUnits()).multiply(java.math.BigInteger.valueOf(b.purchase()));
        var right = java.math.BigInteger.valueOf(previous.additionalUnits()).multiply(java.math.BigInteger.valueOf(a.purchase()));
        int coverage = left.compareTo(right);
        if (coverage != 0) return coverage > 0;
        if (next.arrivalTick() != previous.arrivalTick()) return next.arrivalTick() < previous.arrivalTick();
        int id = next.sale().compareTo(previous.sale());
        return id != 0 ? id < 0 : next.purchase().compareTo(previous.purchase()) < 0;
    }

}
