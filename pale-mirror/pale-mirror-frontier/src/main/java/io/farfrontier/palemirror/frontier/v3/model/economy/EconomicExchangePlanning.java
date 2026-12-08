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
            int totalUnits, long proceeds, long invoice, long receiptTick, long arrivalTick, boolean purchaseRequiresNewQuote) { }

    /** Counterfactual, never spending authority. Only the first real step is
     * admitted. The next quotation and invoice are revalidated after settlement. */
    public record Cycle(EconomicExportPlanning.SourceSale sale, TradeMarketPricing.Offer purchase, int quantity,
            long purchaseDeparture, long arrivalTick, long expectedProceeds, long invoice) {
        public Cycle {
            Objects.requireNonNull(sale); Objects.requireNonNull(purchase);
            if (quantity < 1 || quantity > purchase.quantity() || sale.receiptTick().isEmpty() || purchaseDeparture < sale.receiptTick().orElseThrow()
                    || arrivalTick != Math.addExact(purchaseDeparture, purchase.deliveryTicks()) || expectedProceeds < 1 || invoice < 1)
                throw new IllegalArgumentException("invalid linked exchange");
        }
    }
    public static List<Cycle> cycles(SubjectId home, SupplyPlanner.Plan supply,
            Collection<EconomicExportPlanning.SourceSale> sales, Collection<TradeMarketPricing.Offer> imports, long cash, long now) {
        if (supply.economy().isEmpty()) return List.of();
        var result = new ArrayList<Cycle>();
        for (var sale : sales) {
            if(sale.receiptTick().isEmpty()) continue;
            var lane = sale.order().lane();
            if (!lane.seller().equals(home) || lane.expires() <= now || sale.receiptTick().orElseThrow() < now
                    || sale.receiptTick().orElseThrow() - lane.deliveryTicks() >= lane.expires()) continue;
            long proceeds = lane.invoice(sale.quantity());
            for (var purchase : imports) {
                if (!purchase.buyer().equals(home) || purchase.expires() <= now || purchase.atTick() > now
                        || purchase.departure() != ProcurementSelection.Departure.READY || lane.item().equals(purchase.item())
                        || !purchase.organizer().equals(home) && !purchase.organizerApproved()) continue;
                var need = supply.demands().get(purchase.item());
                if (need == null || need.purchase() == 0) continue;
                long departure = sale.receiptTick().orElseThrow();
                if (lane.organizer().equals(purchase.organizer())) {
                    long away = lane.requirements().crewBusyTicks().values().stream().mapToLong(Long::longValue).max().orElse(0);
                    long release = sale.receiptTick().orElseThrow() - lane.deliveryTicks();
                    departure = Math.max(Math.addExact(departure, sale.order().returnTicks()), Math.addExact(release, away));
                }
                long arrival = Math.addExact(departure, purchase.deliveryTicks());
                int wanted = Math.toIntExact(Math.min(purchase.quantity(), need.purchaseCapacityAt(arrival - now, supply.economy().orElseThrow().horizonTicks())));
                int funded = purchase.affordableQuantity(wanted, Math.addExact(cash, proceeds));
                if (funded == 0 || funded <= purchase.affordableQuantity(wanted, cash)) continue;
                result.add(new Cycle(sale, purchase, funded, departure, arrival, proceeds, purchase.invoice(funded)));
            }
        }
        return result.stream().sorted(Comparator.comparingLong(Cycle::arrivalTick)
                .thenComparing(value -> value.sale().order().lane().reference()).thenComparing(value -> value.purchase().reference())).toList();
    }

    public static Optional<Exchange> next(SubjectId home, SupplyPlanner.Plan supply,
            List<EconomicExportPlanning.SourceSale> sales, Collection<TradeMarketPricing.Offer> imports, long now) {
        if (sales.isEmpty() || imports.isEmpty() || supply.economy().isEmpty()) return Optional.empty();
        var domestic = supply.economy().orElseThrow();
        Exchange best = null;
        for (var sale : sales) {
            if(sale.receiptTick().isEmpty()) continue;
            var lane = sale.order().lane();
            if (!home.equals(lane.seller()) || lane.expires() <= now || sale.receiptTick().orElseThrow() < now
                    || lane.expires() <= sale.receiptTick().orElseThrow() - lane.deliveryTicks()) continue;
            long revenue = Math.multiplyExact(lane.goods().raw(), sale.quantity());
            for (var offer : imports) {
                if (!home.equals(offer.buyer()) || offer.departure() != ProcurementSelection.Departure.READY
                        || offer.expires() <= now || offer.atTick() > now || lane.item().equals(offer.item())) continue;
                var need = supply.demands().get(offer.item());
                if (need == null || need.purchase() == 0) continue;
                long departure = sale.receiptTick().orElseThrow();
                if (lane.organizer().equals(offer.organizer())) departure = Math.addExact(departure, sale.order().returnTicks());
                long arrival = Math.addExact(departure, offer.deliveryTicks());
                int wanted = (int) Math.min(offer.quantity(), need.purchaseCapacityAt(arrival - now, domestic.horizonTicks()));
                if (wanted == 0) continue;
                long money = domestic.purchaseBudgets().getOrDefault(offer.item(), 0L);
                int before = offer.affordableQuantity(wanted, money);
                int after = offer.affordableQuantity(wanted, Math.addExact(money, revenue));
                if (after <= before) continue;
                var candidate = new Exchange(lane.reference(), offer.reference(), offer.item(), after - before, after,
                        revenue, offer.invoice(after), sale.receiptTick().orElseThrow(), arrival,
                        offer.expires() <= departure);
                if (best == null || prefer(candidate, best, supply)) best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Only defer a funded departure for dated export work for this same buyer.
     * The future lot is independently sized, never added to stock or today's budget. */
    public static OptionalLong consolidationRelease(TradeMarketPricing.Offer current, int fundedNow, int capacity,
            long cash, long roundTrip, SupplyPlanner.Demand need, long horizon, long now,
            Collection<EconomicExportPlanning.SourceSale> sales, long labour) {
        if (fundedNow < 1 || capacity <= fundedNow || roundTrip <= 0 || need.urgentPurchase() > 0) return OptionalLong.empty();
        long currentUnit = deliveredUnitCost(current, fundedNow, labour);
        long earliest = Long.MAX_VALUE;
        for (var sale : sales) {
            if(sale.receiptTick().isEmpty()) continue;
            var consent = sale.order();
            var future = consent.lane();
            if (!current.buyer().equals(future.buyer()) || !current.seller().equals(future.seller())
                    || !current.organizer().equals(future.organizer()) || !current.item().equals(future.item())
                    || future.atTick() > now || future.goods().compareTo(current.goods()) > 0) continue;
            long release = sale.receiptTick().orElseThrow() - future.deliveryTicks();
            if (release <= now || release >= Math.min(current.expires(), future.expires()) || sale.receiptTick().orElseThrow() > consent.requiredByTick()) continue;
            int lot = future.affordableQuantity(Math.min(capacity, sale.quantity()), cash);
            lot = (int) Math.min(lot, need.purchaseCapacityAt(sale.receiptTick().orElseThrow() - now, horizon));
            if (lot <= fundedNow || !consent.supports(lot, labour)) continue;
            long laterCycle = Math.addExact(sale.receiptTick().orElseThrow() - now, consent.returnTicks());
            // Both a cheaper delivered unit and more useful units per elapsed crew cycle.
            long futureUnit = deliveredUnitCost(future, lot, labour);
            if (futureUnit < currentUnit && java.math.BigInteger.valueOf(lot).multiply(java.math.BigInteger.valueOf(roundTrip))
                    .compareTo(java.math.BigInteger.valueOf(fundedNow).multiply(java.math.BigInteger.valueOf(laterCycle))) > 0)
                earliest = Math.min(earliest, release);
        }
        return earliest == Long.MAX_VALUE ? OptionalLong.empty() : OptionalLong.of(earliest);
    }

    private static long deliveredUnitCost(TradeMarketPricing.Offer offer, int lot, long labour) {
        long cost = Math.addExact(offer.delivery().resourceExpense().raw(), Math.multiplyExact(offer.delivery().workerTicks(), labour));
        return Math.addExact(offer.goods().raw(), Math.ceilDiv(cost, lot));
    }

    public static boolean prefer(Exchange next, Exchange previous, SupplyPlanner.Plan supply) {
        if (next.purchaseRequiresNewQuote() != previous.purchaseRequiresNewQuote()) return !next.purchaseRequiresNewQuote();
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
