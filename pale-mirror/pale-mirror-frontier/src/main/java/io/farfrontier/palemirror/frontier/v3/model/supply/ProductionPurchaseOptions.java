package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure;
import java.util.*;

/** Captured admissible physical supply alternatives. Selecting one is advice,
 * never a contract, reservation or permission to use a deferred foreign source. */
public record ProductionPurchaseOptions(long cashLimit, List<Lot> lots) {
    public static final ProductionPurchaseOptions NONE = new ProductionPurchaseOptions(0, List.of());
    /** Exact approved lots cannot be silently resized by the economic solver. */
    public record Lot(SourcingMarket.Offer offer, boolean exactQuantity) {
        public Lot(SourcingMarket.Offer offer) { this(offer, offer.exactQuantity()); }
        public Lot {
            Objects.requireNonNull(offer);
            if (offer.departure() != Departure.READY)
                throw new IllegalArgumentException("conditional purchase requires an admitted physical trial");
            if (offer.exactQuantity() && !exactQuantity) throw new IllegalArgumentException("approved source lot cannot become resizable");
        }
    }
    /** The complete immutable terms survive replay and re-optimization. */
    public record Choice(Lot lot, long quantity, int tariff) {
        public Choice {
            Objects.requireNonNull(lot);
            if (quantity < 1 || quantity > lot.offer().quantity() || lot.exactQuantity() && quantity != lot.offer().quantity()
                    || tariff < 0 || tariff >= lot.offer().transport().options().size()
                    || quantity > lot.offer().transport().options().get(tariff).capacity())
                throw new IllegalArgumentException("purchase differs from captured lot terms");
        }
        public LotTransportCost.Cost transport() { return lot.offer().transport().options().get(tariff).quote(quantity); }
        public long cash() { return Math.addExact(Math.multiplyExact(quantity, lot.offer().cashPerItem()), transport().cash()); }
        public long economic() { return Math.addExact(Math.multiplyExact(quantity, lot.offer().deliveredCostPerItem()), transport().economic()); }
        public SourcingMarket.Selection selection() {
            var offer = lot.offer();
            return new SourcingMarket.Selection(offer.id(), offer.item(), quantity, cash(), offer.deliveryTicks(), offer.departure(), offer.preparationGroup());
        }
    }
    public ProductionPurchaseOptions {
        lots = List.copyOf(lots);
        if (cashLimit < 0 || lots.size() > 4096 || lots.stream().map(lot -> lot.offer().id()).distinct().count() != lots.size())
            throw new IllegalArgumentException("invalid bounded purchase alternatives");
    }
    public void validate(List<Choice> selected) {
        var captured = lots.stream().collect(java.util.stream.Collectors.toMap(lot -> lot.offer().id(), lot -> lot));
        var used = new HashSet<String>();
        var preparation = new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();
        long cash = 0;
        for (var choice : selected) {
            var offer = choice.lot().offer();
            if (!choice.lot().equals(captured.get(offer.id())) || !used.add(offer.id())
                    || offer.preparationGroup().isPresent() && !preparation.add(offer.preparationGroup().orElseThrow()))
                throw new IllegalArgumentException("purchase witness does not match captured alternatives");
            cash = Math.addExact(cash, choice.cash());
        }
        if (cash > cashLimit) throw new IllegalArgumentException("purchase witness exceeds shared cash");
    }
    public static Map<String, List<SupplyPlanner.Arrival>> arrivals(List<Choice> selected) {
        var result = new TreeMap<String, List<SupplyPlanner.Arrival>>();
        for (var choice : selected) result.computeIfAbsent(choice.lot().offer().item(), ignored -> new ArrayList<>())
                .add(new SupplyPlanner.Arrival(choice.quantity(), choice.lot().offer().deliveryTicks()));
        result.replaceAll((item, lots) -> List.copyOf(lots));
        return Map.copyOf(result);
    }
}
