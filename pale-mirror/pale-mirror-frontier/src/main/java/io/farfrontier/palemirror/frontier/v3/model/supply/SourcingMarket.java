package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.math.BigInteger;
import java.util.*;

/** Immutable external facts. Offers are alternatives, never incoming inventory or reserved money. */
public record SourcingMarket(long availableMoney, int switchingSavingsPermille,
                             Map<String, Long> processUnitCosts, List<Offer> offers) {
    public record Offer(String id, String item, long quantity, long cashPerItem, long deliveredCostPerItem,
                        long deliveryTicks, LotTransportCost transport) {
        public Offer(String id, String item, long quantity, long cashPerItem, long deliveredCostPerItem, long deliveryTicks, long tripCost, long tripCashCost) {
            this(id, item, quantity, cashPerItem, deliveredCostPerItem, deliveryTicks, LotTransportCost.fixed(quantity, tripCost, tripCashCost));
        }
        public Offer(String id, String item, long quantity, long cashPerItem, long deliveredCostPerItem, long deliveryTicks, long tripCost) {
            this(id, item, quantity, cashPerItem, deliveredCostPerItem, deliveryTicks, tripCost, 0);
        }
        public Offer {
            if (id == null || id.isBlank() || item == null || item.isBlank() || quantity < 1 || cashPerItem < 1
                    || deliveredCostPerItem < cashPerItem || deliveryTicks < 0 || transport == null)
                throw new IllegalArgumentException("invalid priced supply offer");
            transport.quote(quantity);
        }
        public long tripCost() { return transport.quote(quantity).economic(); }
        public long tripCashCost() { return transport.quote(quantity).cash(); }
    }
    public SourcingMarket {
        processUnitCosts = Map.copyOf(processUnitCosts); offers = List.copyOf(offers);
        if (availableMoney < 0 || switchingSavingsPermille < 0 || switchingSavingsPermille >= 1000
                || offers.size() > 4096 || processUnitCosts.size() > 256
                || processUnitCosts.values().stream().anyMatch(cost -> cost < 0)
                || offers.stream().map(Offer::id).distinct().count() != offers.size())
            throw new IllegalArgumentException("invalid bounded sourcing market");
    }
    public static SourcingMarket none() { return new SourcingMarket(0, 0, Map.of(), List.of()); }
    public Allocation allocate() { return new Allocation(this, Optional.empty()); }
    /** Reconsider quantities within an accepted portfolio without inventing
     * offers, arrival dates or another source-selection decision. */
    public static Allocation retained(SupplyPlanner.Plan selected, Map<String, Long> costs) {
        long budget = selected.preferredPurchaseSpending().values().stream().reduce(0L, Math::addExact);
        return new Allocation(new SourcingMarket(budget, 0, costs, List.of()), Optional.of(selected));
    }

    /** One planning invocation shares the budget and offer capacity across every dependency. */
    public static final class Allocation {
        private final SourcingMarket market;
        private final Optional<SupplyPlanner.Plan> retained;
        private final Map<String, Long> used = new HashMap<>();
        private final Map<String, LotTransportCost.Cost> transport = new HashMap<>();
        private final Map<String, Long> spending = new TreeMap<>();
        private final Map<String, Long> purchased = new TreeMap<>();
        private final Map<String, Long> retainedLimits = new HashMap<>();
        private long remaining;
        private Allocation(SourcingMarket market, Optional<SupplyPlanner.Plan> retained) { this.market = market; this.retained = retained; remaining = market.availableMoney(); }
        /** Cheap negative before pricing another local recovery alternative.
         * This is quote capacity, not reserved cash or incoming goods. */
        boolean hasAvailableOffer(String item) {
            if (retained.isPresent()) return purchased.getOrDefault(item, 0L) < retained.orElseThrow().preferredPurchaseQuantities().getOrDefault(item, 0L);
            return remaining > 0 && market.offers().stream().anyMatch(offer -> offer.item().equals(item)
                    && used.getOrDefault(offer.id(), 0L) < offer.quantity());
        }
        void limitToUncovered(String item, long uncovered) {
            if (retained.isPresent()) retainedLimits.put(item, uncovered);
        }
        private record FuelChoice(String item, long coveredHeat, long delivery, long cost) { }
        /** Estimates only a replacement for a branch with no backed batch.
         * Quotes are compared against the remaining common purchase budget. */
        Optional<String> recoveryFuel(Map<String, Long> fuels, long heat, long deadline) {
            if (heat <= 0 || remaining == 0) return Optional.empty();
            if (retained.isPresent()) {
                var selected = retained.orElseThrow().preferredPurchaseQuantities();
                return fuels.keySet().stream().filter(item -> hasAvailableOffer(item))
                        .sorted(Comparator.<String>comparingLong(item -> Math.multiplyExact(fuels.get(item),
                                selected.get(item) - purchased.getOrDefault(item, 0L))).reversed().thenComparing(Comparator.naturalOrder()))
                        .findFirst();
            }
            var choices = new ArrayList<FuelChoice>();
            for (var offer : market.offers()) {
                long burn = fuels.getOrDefault(offer.item(), 0L);
                if (burn == 0) continue;
                var lot = funded(offer, Math.ceilDiv(heat, burn));
                if (lot.isEmpty()) continue;
                var purchase = lot.orElseThrow();
                var prior = transport.getOrDefault(offer.id(), new LotTransportCost.Cost(0, 0));
                long cost = Math.addExact(Math.multiplyExact(purchase.added(), offer.deliveredCostPerItem()),
                        purchase.totalTransport().economic() - prior.economic());
                long covered = Math.min(heat, Math.multiplyExact(purchase.added(), burn));
                choices.add(new FuelChoice(offer.item(), covered, offer.deliveryTicks(), cost));
            }
            return choices.stream().min((first, second) -> compareFuel(first, second, deadline)).map(FuelChoice::item);
        }
        private static int compareFuel(FuelChoice first, FuelChoice second, long deadline) {
            boolean timely = first.delivery() <= deadline;
            int timing = Boolean.compare(timely, second.delivery() <= deadline);
            if (timing != 0) return -timing;
            if (!timely) {
                int rate = ratio(second.coveredHeat(), Math.max(1, second.delivery()), first.coveredHeat(), Math.max(1, first.delivery()));
                if (rate != 0) return rate;
            } else {
                int quantity = Long.compare(second.coveredHeat(), first.coveredHeat());
                if (quantity != 0) return quantity;
            }
            int price = ratio(first.cost(), first.coveredHeat(), second.cost(), second.coveredHeat());
            return price != 0 ? price : first.item().compareTo(second.item());
        }
        private static int ratio(long first, long firstDivisor, long second, long secondDivisor) {
            return BigInteger.valueOf(first).multiply(BigInteger.valueOf(secondDivisor))
                    .compareTo(BigInteger.valueOf(second).multiply(BigInteger.valueOf(firstDivisor)));
        }
        public long processCost(SupplyPlanner.Process process) {
            return market.processUnitCosts().getOrDefault(process.id(), Long.MAX_VALUE);
        }
        public long preferPurchase(String item, long quantity, long deadline, Optional<SupplyPlanner.Process> process) {
            if (retained.isPresent()) {
                var selected = retained.orElseThrow(); long limit = selected.preferredPurchaseQuantities().getOrDefault(item, 0L);
                long previous = purchased.getOrDefault(item, 0L); long take = Math.min(quantity, Math.max(0, Math.min(limit, retainedLimits.getOrDefault(item, limit)) - previous));
                if (take == 0) return 0;
                long total = Math.addExact(previous, take); purchased.put(item, total);
                long cost = BigInteger.valueOf(selected.preferredPurchaseSpending().get(item)).multiply(BigInteger.valueOf(total))
                        .add(BigInteger.valueOf(limit - 1)).divide(BigInteger.valueOf(limit)).longValueExact();
                remaining -= cost - spending.getOrDefault(item, 0L); spending.put(item, cost); return take;
            }
            if (process.isPresent() && !market.processUnitCosts().containsKey(process.orElseThrow().id())) return 0;
            long ownCost = process.map(this::processCost).orElse(Long.MAX_VALUE);
            long bought = 0;
            for (var offer : market.offers().stream().filter(value -> value.item().equals(item))
                    .sorted(Comparator.<Offer>comparingLong(value -> effectiveCost(value, quantity)).thenComparing(Offer::id)).toList()) {
                if (offer.deliveryTicks() > deadline) continue;
                var allocation = funded(offer, quantity - bought);
                if (allocation.isEmpty()) continue;
                var purchase = allocation.orElseThrow(); long take = purchase.added();
                var priorCost = transport.getOrDefault(offer.id(), new LotTransportCost.Cost(0, 0));
                if (!cheaper(Math.addExact(offer.deliveredCostPerItem(), Math.ceilDiv(
                        purchase.totalTransport().economic() - priorCost.economic(), take)), ownCost)) continue;
                long cost = Math.addExact(Math.multiplyExact(take, offer.cashPerItem()), purchase.totalTransport().cash() - priorCost.cash());
                transport.put(offer.id(), purchase.totalTransport());
                used.merge(offer.id(), take, Math::addExact); spending.merge(item, cost, Math::addExact);
                purchased.merge(item, take, Math::addExact);
                remaining -= cost; bought += take;
                if (bought == quantity) break;
            }
            return bought;
        }
        private boolean cheaper(long external, long local) {
            return local == Long.MAX_VALUE || BigInteger.valueOf(external).multiply(BigInteger.valueOf(1000))
                    .compareTo(BigInteger.valueOf(local).multiply(BigInteger.valueOf(1000L - market.switchingSavingsPermille()))) < 0;
        }
        private Optional<LotTransportCost.Purchase> funded(Offer offer, long quantity) {
            long prior = used.getOrDefault(offer.id(), 0L);
            return offer.transport().funded(prior, transport.getOrDefault(offer.id(), new LotTransportCost.Cost(0, 0)),
                    Math.min(quantity, offer.quantity() - prior), offer.cashPerItem(), remaining);
        }
        private long effectiveCost(Offer offer, long quantity) {
            var purchase = funded(offer, quantity);
            if (purchase.isEmpty()) return Long.MAX_VALUE;
            var prior = transport.getOrDefault(offer.id(), new LotTransportCost.Cost(0, 0));
            return Math.addExact(offer.deliveredCostPerItem(), Math.ceilDiv(
                    purchase.orElseThrow().totalTransport().economic() - prior.economic(), purchase.orElseThrow().added()));
        }
        public Map<String, Long> spending() { return Map.copyOf(spending); }
        public Map<String, Long> purchased() { return Map.copyOf(purchased); }
    }
}
