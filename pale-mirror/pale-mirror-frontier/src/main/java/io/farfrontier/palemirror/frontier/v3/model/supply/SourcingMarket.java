package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.math.BigInteger;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure;

/** Immutable external facts. Offers are alternatives, never incoming inventory or reserved money. */
public record SourcingMarket(long availableMoney, int switchingSavingsPermille,
                             Map<String, Long> processUnitCosts, List<Offer> offers) {
    public record Offer(String id, String item, long quantity, long cashPerItem, long deliveredCostPerItem,
                        long deliveryTicks, LotTransportCost transport, Departure departure, Optional<SubjectId> preparationGroup, boolean exactQuantity) {
        public Offer(String id, String item, long quantity, long cashPerItem, long deliveredCostPerItem,
                long deliveryTicks, LotTransportCost transport, Departure departure, Optional<SubjectId> preparationGroup) {
            this(id, item, quantity, cashPerItem, deliveredCostPerItem, deliveryTicks, transport, departure, preparationGroup, false);
        }
        public Offer(String id, String item, long quantity, long cashPerItem, long deliveredCostPerItem,
                long deliveryTicks, LotTransportCost transport) {
            this(id, item, quantity, cashPerItem, deliveredCostPerItem, deliveryTicks, transport, Departure.READY, Optional.empty());
        }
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
            Objects.requireNonNull(departure); Objects.requireNonNull(preparationGroup);
            if (departure == Departure.DEFERRED && preparationGroup.isEmpty())
                throw new IllegalArgumentException("conditional source needs its shared preparation capacity");
            transport.quote(quantity);
        }
        public long tripCost() { return transport.quote(quantity).economic(); }
        public long tripCashCost() { return transport.quote(quantity).cash(); }
    }
    /** One common-budget choice. It is not an arrival, financial hold or work grant. */
    public record Selection(String offer, String item, long quantity, long cash, long deliveryTicks, Departure departure, Optional<SubjectId> preparationGroup) {
        public Selection {
            Objects.requireNonNull(offer); Objects.requireNonNull(item); Objects.requireNonNull(departure); Objects.requireNonNull(preparationGroup);
            if (offer.isBlank() || item.isBlank() || quantity < 1 || cash < 0 || deliveryTicks < 0 || departure == Departure.DEFERRED && preparationGroup.isEmpty())
                throw new IllegalArgumentException("invalid selected source");
        }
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
    /** Preserve a full replenishment interval after the earliest fundable
     * delivery for each required item. Alternatives are not stock or a shared
     * budget grant; the portfolio still chooses quantities and spends once. */
    public io.farfrontier.palemirror.frontier.v3.model.SupplyPlanningWindow planningWindow(
            io.farfrontier.palemirror.frontier.v3.model.SupplyPlanningWindow base) {
        var earliest = new HashMap<String, Long>();
        for (var offer : offers) {
            if (offer.transport().funded(0, new LotTransportCost.Cost(0, 0), offer.quantity(),
                    offer.cashPerItem(), availableMoney).isPresent())
                earliest.merge(offer.item(), offer.deliveryTicks(), Math::min);
        }
        long lead = earliest.values().stream().mapToLong(Long::longValue).max().orElse(0);
        return new io.farfrontier.palemirror.frontier.v3.model.SupplyPlanningWindow(Math.addExact(base.ticks(), lead));
    }
    /** Dated physical projection of selected READY lines. Conditional intent
     * can share an item name, but never borrows a ready line's quantity or ETA. */
    public static Map<String, List<SupplyPlanner.Arrival>> readyArrivals(List<Selection> selections, Map<String, Long> quantities) {
        var remaining = new HashMap<>(quantities);
        var result = new TreeMap<String, List<SupplyPlanner.Arrival>>();
        for (var choice : selections.stream().filter(value -> value.departure() == Departure.READY)
                .sorted(Comparator.comparingLong(Selection::deliveryTicks).thenComparing(Selection::offer)).toList()) {
            long quantity = Math.min(choice.quantity(), remaining.getOrDefault(choice.item(), 0L));
            if (quantity <= 0) continue;
            result.computeIfAbsent(choice.item(), ignored -> new ArrayList<>()).add(new SupplyPlanner.Arrival(quantity, choice.deliveryTicks()));
            remaining.merge(choice.item(), -quantity, Math::addExact);
        }
        result.replaceAll((item, arrivals) -> List.copyOf(arrivals));
        return Map.copyOf(result);
    }
    public Allocation allocate() { return new Allocation(this, Optional.empty(), Optional.empty()); }
    /** Reconsider quantities within an accepted portfolio without inventing
     * offers, arrival dates or another source-selection decision. */
    public static Allocation retained(SupplyPlanner.Plan selected, Map<String, Long> costs) {
        return retained(selected, costs, Optional.empty());
    }

    private static Allocation retained(SupplyPlanner.Plan selected, Map<String, Long> costs,
            Optional<Map<String, List<Selection>>> dates) {
        long budget = selected.preferredPurchaseSpending().values().stream().reduce(0L, Math::addExact);
        return new Allocation(new SourcingMarket(budget, 0, costs, List.of()), Optional.of(selected), dates);
    }

    /** Keep the dates of the selected lines when a physical programme is
     * re-netted. A distant shipment can fund replenishment after its arrival,
     * but cannot replace a locally executable batch at an earlier deadline. */
    public static Allocation retained(SupplyPlanner.Plan selected, Map<String, Long> costs, List<Selection> lines) {
        var byItem = new TreeMap<String, List<Selection>>();
        lines.stream().filter(line -> line.departure() == Departure.READY)
                .sorted(Comparator.comparingLong(Selection::deliveryTicks).thenComparing(Selection::offer))
                .forEach(line -> byItem.computeIfAbsent(line.item(), ignored -> new ArrayList<>()).add(line));
        byItem.replaceAll((item, purchases) -> List.copyOf(purchases));
        return retained(selected, costs, Optional.of(Map.copyOf(byItem)));
    }

    /** One planning invocation shares the budget and offer capacity across every dependency. */
    public static final class Allocation {
        private final SourcingMarket market;
        private final Optional<SupplyPlanner.Plan> retained;
        private final Optional<Map<String, List<Selection>>> datedRetained;
        private final Map<String, Long> used = new HashMap<>();
        private final Map<SubjectId, String> preparationGroups = new HashMap<>();
        private final Map<String, LotTransportCost.Cost> transport = new HashMap<>();
        private final Map<String, Long> spending = new TreeMap<>();
        private final Map<String, Long> purchased = new TreeMap<>();
        private final Map<String, Long> retainedLimits = new HashMap<>();
        private long remaining;
        private Allocation(SourcingMarket market, Optional<SupplyPlanner.Plan> retained,
                Optional<Map<String, List<Selection>>> datedRetained) {
            this.market = market;
            this.retained = retained;
            this.datedRetained = datedRetained;
            remaining = market.availableMoney();
        }
        /** Cheap negative before pricing another local recovery alternative.
         * This is quote capacity, not reserved cash or incoming goods. */
        boolean hasAvailableOffer(String item) {
            if (retained.isPresent()) return purchased.getOrDefault(item, 0L) < retained.orElseThrow().preferredPurchaseQuantities().getOrDefault(item, 0L)
                    && datedRetained.map(lines -> lines.getOrDefault(item, List.of()).stream()
                            .anyMatch(line -> used.getOrDefault(line.offer(), 0L) < line.quantity())).orElse(true);
            return market.offers().stream().anyMatch(offer -> offer.item().equals(item)
                    && capacityAvailable(offer) && funded(offer, offer.quantity() - used.getOrDefault(offer.id(), 0L)).isPresent());
        }
        void limitToUncovered(String item, long uncovered) {
            if (retained.isPresent()) retainedLimits.put(item, uncovered);
        }
        private record FuelChoice(String item, long coveredHeat, long delivery, long cost) { }
        /** Estimates only a replacement for a branch with no backed batch.
         * Quotes are compared against the remaining common purchase budget. */
        Optional<String> recoveryFuel(Map<String, Long> fuels, long heat, long deadline) {
            if (heat <= 0) return Optional.empty();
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
            if (datedRetained.isPresent()) return retainDated(item, quantity, deadline);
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
                offer.preparationGroup().ifPresent(group -> preparationGroups.put(group, offer.id()));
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
            if (!capacityAvailable(offer)) return Optional.empty();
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
        private long retainDated(String item, long quantity, long deadline) {
            var plan = retained.orElseThrow();
            long ceiling = plan.preferredPurchaseQuantities().getOrDefault(item, 0L);
            long requested = Math.min(quantity, Math.max(0, Math.min(ceiling, retainedLimits.getOrDefault(item, ceiling))
                    - purchased.getOrDefault(item, 0L)));
            long bought = 0;
            for (var line : datedRetained.orElseThrow().getOrDefault(item, List.of())) {
                if (line.deliveryTicks() > deadline || bought == requested) break;
                long previous = used.getOrDefault(line.offer(), 0L);
                long cash = Math.min(remaining, plan.preferredPurchaseSpending().getOrDefault(item, 0L) - spending.getOrDefault(item, 0L));
                // A smaller retained lot still needs its entire agreed invoice
                // ceiling until a fresh quote prices the actual partial cargo.
                // Proportional allocation could lose the fixed freight.
                long cost = previous == 0 ? line.cash() : 0;
                long take = Math.min(requested - bought, line.quantity() - previous);
                if (take == 0 || cost > cash) continue;
                used.put(line.offer(), previous + take);
                spending.merge(item, cost, Math::addExact);
                purchased.merge(item, take, Math::addExact);
                remaining -= cost;
                bought += take;
            }
            return bought;
        }
        private boolean capacityAvailable(Offer offer) {
            return offer.preparationGroup().isEmpty() || preparationGroups.getOrDefault(offer.preparationGroup().orElseThrow(), offer.id()).equals(offer.id());
        }
        Map<String, Long> processUnitCosts() { return market.processUnitCosts(); }
        /** Financial continuation starts from this exact choice, preserving supplier
         * capacity and already-paid fixed freight. No second commodity budget. */
        public Allocation retainSelections(List<Selection> selections) {
            if (!used.isEmpty() || !purchased.isEmpty()) throw new IllegalStateException("source allocation already used");
            var byId = market.offers().stream().collect(java.util.stream.Collectors.toMap(Offer::id, value -> value));
            for (var selected : selections) {
                var offer = Objects.requireNonNull(byId.get(selected.offer()), "selected source is absent");
                long freightCash = Math.subtractExact(selected.cash(), Math.multiplyExact(selected.quantity(), offer.cashPerItem()));
                // The economically cheapest mode can need more cash than the
                // funded mode actually selected. Retain that affordable tariff.
                var freight = offer.transport().options().stream().filter(option -> option.capacity() >= selected.quantity())
                        .map(option -> option.quote(selected.quantity())).filter(cost -> cost.cash() == freightCash)
                        .min(Comparator.comparingLong(LotTransportCost.Cost::economic))
                        .orElseThrow(() -> new IllegalArgumentException("selected source lost its funded transport mode"));
                long cash = Math.addExact(Math.multiplyExact(selected.quantity(), offer.cashPerItem()), freight.cash());
                if (!selected.item().equals(offer.item()) || selected.quantity() > offer.quantity() || cash != selected.cash()
                        || selected.departure() != offer.departure() || !selected.preparationGroup().equals(offer.preparationGroup())
                        || cash > remaining || used.containsKey(offer.id()) || !capacityAvailable(offer))
                    throw new IllegalArgumentException("selected source lost its common budget or capacity");
                used.put(offer.id(), selected.quantity()); transport.put(offer.id(), freight);
                purchased.merge(offer.item(), selected.quantity(), Math::addExact); spending.merge(offer.item(), cash, Math::addExact);
                remaining -= cash;
                offer.preparationGroup().ifPresent(group -> preparationGroups.put(group, offer.id()));
            }
            return this;
        }
        public Allocation fork() {
            var copy = new Allocation(market, retained, datedRetained);
            copy.used.putAll(used); copy.transport.putAll(transport); copy.spending.putAll(spending);
            copy.purchased.putAll(purchased); copy.retainedLimits.putAll(retainedLimits); copy.preparationGroups.putAll(preparationGroups);
            copy.remaining = remaining;
            return copy;
        }
        public long purchase(String item, long quantity, long deadline) { return preferPurchase(item, quantity, deadline, Optional.empty()); }
        public List<Selection> selections() {
            return market.offers().stream().filter(offer -> used.getOrDefault(offer.id(), 0L) > 0)
                    .map(offer -> new Selection(offer.id(), offer.item(), used.get(offer.id()),
                            Math.addExact(Math.multiplyExact(used.get(offer.id()), offer.cashPerItem()), transport.get(offer.id()).cash()),
                            offer.deliveryTicks(), offer.departure(), offer.preparationGroup())).sorted(Comparator.comparing(Selection::offer)).toList();
        }
        public Map<String, Long> spending() { return Map.copyOf(spending); }
        public Map<String, Long> purchased() { return Map.copyOf(purchased); }
    }
}
