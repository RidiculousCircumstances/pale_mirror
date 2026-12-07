package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Independent settlement trade policy, own courier and peer obligations. The
 * money and resource owners remain the only authorities for their ledgers. */
public record TradeOwnerState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents, GoodsParticipant participant,
        List<GoodsParticipantPolicy.Intent> intents, long quoteExpires, Map<CanonicalOwnerId, TradeSaleChange> sales,
        Optional<TradeJob> job, Optional<ResourceStockChange> resource, Optional<FinanceChange> money,
        Optional<TradeSaleChange> counterparty, long sequence, Optional<GroupTradeJob> group, Optional<TradeExchangeIntent> exchange) {
    public TradeOwnerState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents, GoodsParticipant participant,
            List<GoodsParticipantPolicy.Intent> intents, long quoteExpires, Map<CanonicalOwnerId, TradeSaleChange> sales,
            Optional<TradeJob> job, Optional<ResourceStockChange> resource, Optional<FinanceChange> money,
            Optional<TradeSaleChange> counterparty, long sequence, Optional<GroupTradeJob> group) {
        this(owner, revision, residents, participant, intents, quoteExpires, sales, job, resource, money, counterparty, sequence, group, Optional.empty());
    }
    public TradeOwnerState(CanonicalOwnerId owner, long revision, Set<SubjectId> residents, GoodsParticipant participant,
            List<GoodsParticipantPolicy.Intent> intents, long quoteExpires, Map<CanonicalOwnerId, TradeSaleChange> sales,
            Optional<TradeJob> job, Optional<ResourceStockChange> resource, Optional<FinanceChange> money, Optional<TradeSaleChange> counterparty, long sequence) {
        this(owner, revision, residents, participant, intents, quoteExpires, sales, job, resource, money, counterparty, sequence, Optional.empty());
    }
    public TradeOwnerState {
        Objects.requireNonNull(owner); Objects.requireNonNull(participant); residents = Set.copyOf(residents); intents = List.copyOf(intents); sales = Map.copyOf(sales);
        Objects.requireNonNull(job); Objects.requireNonNull(resource); Objects.requireNonNull(money); Objects.requireNonNull(counterparty); Objects.requireNonNull(group); Objects.requireNonNull(exchange);
        if (owner.kind() != CanonicalOwnerId.Kind.TRADE || revision < 0 || sequence < 0 || quoteExpires < 0 || residents.isEmpty() || residents.size() > SimulationCapacity.MAX_RESIDENTS
                || !participant.party().id().equals(owner.subject()) || !participant.settlementId().equals(owner.subject())
                || participant.policy() != GoodsPolicyKind.PUBLIC_SETTLEMENT || intents.size() > 2 * GoodsTradeRules.MAX_COMMODITIES || sales.size() > 2 * SimulationCapacity.MAX_SETTLEMENTS
                || sales.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(entry.getValue().agreement().buyer()) || !owner.equals(entry.getValue().agreement().seller())))
            throw new IllegalArgumentException("trade owner lost its explicit home, participant, roster or bounded consent");
        if (job.isPresent() && group.isPresent()) throw new IllegalArgumentException("trade cannot own two simultaneous purchase fulfillments");
        group.ifPresent(value -> { if (!value.agreement().buyer().equals(owner) || value.sequence() != sequence) throw new IllegalArgumentException("group trade changed its buyer or sequence"); });
        var roster = residents;
        job.ifPresent(value -> {
            if (!owner.equals(value.agreement().buyer()) || !roster.contains(value.actor()) || value.sequence() != sequence)
                throw new IllegalArgumentException("trade job belongs to another owner, actor or sequence");
        });
        resource.ifPresent(value -> { if (!value.operation().producer().equals(owner)) throw new IllegalArgumentException("foreign trade resource continuation"); });
        money.ifPresent(value -> { if (!value.operation().producer().equals(owner)) throw new IllegalArgumentException("foreign trade money continuation"); });
        counterparty.ifPresent(value -> { if (!value.agreement().buyer().equals(owner)) throw new IllegalArgumentException("foreign seller continuation"); });
    }
    public static TradeOwnerState fresh(CanonicalOwnerId owner, Set<SubjectId> residents, GoodsParticipant participant) {
        return new TradeOwnerState(owner, 0, residents, participant, List.of(), 0, Map.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 0);
    }
    public record Changed(long predecessor, TradeOwnerState next) {
        public Changed { Objects.requireNonNull(next); if (predecessor < 0 || next.revision() != predecessor + 1) throw new IllegalArgumentException("trade predecessor changed"); }
        public TradeOwnerState apply(TradeOwnerState current) {
            if (current.revision() != predecessor || !current.owner().equals(next.owner()) || !current.residents().equals(next.residents()))
                throw new IllegalArgumentException("trade publication lost its current owner or roster");
            return next;
        }
    }
    public TradeOwnerState quoted(GoodsParticipant next, List<GoodsParticipantPolicy.Intent> values, long expires) {
        return quoted(next, values, expires, Optional.empty());
    }
    public TradeOwnerState quoted(GoodsParticipant next, List<GoodsParticipantPolicy.Intent> values, long expires, Optional<TradeExchangeIntent> proposal) {
        if (!next.party().equals(participant.party()) || !next.known().equals(participant.known()) || next.reviewedAtTick() < participant.reviewedAtTick() || expires < next.reviewedAtTick())
            throw new IllegalArgumentException("quote changed its participant declaration or logical time");
        var retained = exchange.filter(value -> !value.complete() && value.sale().isPresent()
                && (value.reviewBy() > next.reviewedAtTick() || sales.values().stream().anyMatch(sale -> value.sale().equals(Optional.of(sale.agreement().id()))
                    && sale.action() == TradeSaleChange.Action.RESERVE) || group.filter(job -> value.purchase().equals(Optional.of(job.agreement().id()))).isPresent()));
        var chosen = retained.isPresent() ? retained : proposal.filter(value -> value.reviewBy() > next.reviewedAtTick());
        // Consent may arrive while the economic proposal is being prepared.
        // Bind that exact existing reservation before awaiting its completion.
        if (retained.isEmpty()) for (var sale : sales.values()) if (sale.action() == TradeSaleChange.Action.RESERVE)
            chosen = chosen.flatMap(value -> value.sale(sale));
        return new TradeOwnerState(owner, revision + 1, residents, next, values, expires, sales, job, resource, money, counterparty, sequence, group, chosen);
    }
    public Map<String, Long> incoming() {
        return job.filter(value -> switch (value.phase()) {
            case TO_SOURCE, TAKE, EXPORTING, IMPORTING, ACKNOWLEDGING, TO_DESTINATION, PLACE, RECEIPT -> true;
            default -> false;
        }).map(value -> Map.of(value.agreement().item(), (long) value.agreement().quantity())).orElse(Map.of());
    }
    /** Remaining parcels of the exact active transport, valued once at the destination.
     * An overdue journey retains its commercial obligation but loses its dated forecast. */
    public record ShipmentOutlook(Map<String, Long> quantities, Set<SubjectId> cargoAccounts, OptionalLong expectedAt) {
        public static final ShipmentOutlook EMPTY = new ShipmentOutlook(Map.of(), Set.of(), OptionalLong.empty());
        public ShipmentOutlook { quantities = Map.copyOf(quantities); cargoAccounts = Set.copyOf(cargoAccounts); }
    }
    public ShipmentOutlook shipment(Optional<TransportJob> transport, ResourceStockState destination, long tick) {
        if (group.isEmpty()) return ShipmentOutlook.EMPTY;
        var order = group.orElseThrow();
        if (order.phase() != GroupTradeJob.Phase.DISPATCHING && order.phase() != GroupTradeJob.Phase.WAITING)
            return ShipmentOutlook.EMPTY;
        var match = transport.filter(job -> job.id().equals(order.proposal().id()) && job.requestId().equals(order.agreement().id())
                && job.controller().equals(order.proposal().controller()) && job.requester().equals(owner));
        if (match.isEmpty() || !destination.owner().subject().equals(owner.subject())) return ShipmentOutlook.EMPTY;
        var mission = match.orElseThrow();
        int first = switch (mission.phase()) {
            case RETURNING, RELEASING, COMPLETE, CANCELLING, LOST -> mission.cargo().size();
            case PLACE, RECEIPT -> mission.item();
            case REPLENISHING -> mission.itinerary() == TransportOrganization.Itinerary.SOURCE_DELIVERY
                    ? mission.cargo().size() : 0;
            default -> 0;
        };
        long remaining = 0;
        var accounts = new HashSet<SubjectId>();
        for (int i = first; i < mission.cargo().size(); i++) {
            var permit = mission.cargo().get(i);
            var receipt = destination.cargo().entry(mission.controller(), permit.delivery());
            if (receipt != null && receipt.terminal()) continue;
            accounts.add(permit.cargoAccount());
            remaining += permit.claim().quantity();
        }
        if (remaining == 0) return ShipmentOutlook.EMPTY;
        long start = order.agreement().quotedAt();
        var groupDelivery = (TradeAgreement.Group) order.agreement().delivery();
        long duration = groupDelivery.deliveryTicks().orElse(mission.provisions().durationTicks());
        long eta = start + Math.min(Long.MAX_VALUE - start, duration);
        return new ShipmentOutlook(Map.of(order.agreement().item(), remaining), accounts,
                eta > tick ? OptionalLong.of(eta) : OptionalLong.empty());
    }
    /** An invoice waiting for custody and payment is exposure, not spending money. */
    public FixedScalar fundedReceivables(FinanceOwnerState finance) {
        long total = sales.values().stream().filter(sale -> sale.action() == TradeSaleChange.Action.RESERVE)
                .map(TradeSaleChange::agreement).map(TradeAgreement::funds)
                .filter(hold -> hold.equals(finance.ledger().reservations().get(hold.id())))
                .mapToLong(hold -> hold.amount().raw()).reduce(0, Math::addExact);
        return new FixedScalar(total);
    }
    /** An admitted sale suppresses its mirror purchase until it closes. Different goods
     * and counterparties remain independent. */
    public boolean permitsPurchaseFrom(TradeOwnerState seller, String item) {
        if (exchange.filter(value -> value.awaitingSale() && value.purchaseItem().equals(item)
                && value.purchaseSeller().equals(seller.owner().subject())).isPresent()) return false;
        var outward = sales.get(seller.owner());
        return !(outward != null && outward.action() == TradeSaleChange.Action.RESERVE && outward.agreement().item().equals(item))
                && !seller.purchasingFrom(owner, item);
    }
    private boolean purchasingFrom(CanonicalOwnerId seller, String item) {
        var current = group.filter(value -> switch (value.phase()) {
            case CLEARING, REFUNDING -> false;
            default -> true;
        }).map(GroupTradeJob::agreement).or(() -> job.filter(value -> switch (value.phase()) {
            case CLEARING, REFUNDING, RELEASING -> false;
            default -> true;
        }).map(TradeJob::agreement));
        return current.filter(deal -> deal.seller().equals(seller) && deal.item().equals(item)).isPresent();
    }
    public boolean accepted(TradeSaleChange change) { return change.equals(sales.get(change.agreement().buyer())); }
    public TradeOwnerState sale(TradeSaleChange change) {
        var deal = change.agreement();
        if (!owner.equals(deal.seller()) || !participant.knows(deal.buyingParty(), deal.buyer().subject())) throw new IllegalArgumentException("sale has an unknown or foreign buyer");
        if (accepted(change)) return this;
        var old = sales.get(deal.buyer()); var offers = intents;
        if (change.action() == TradeSaleChange.Action.RESERVE) {
            // If both buyers began from older views, only the lower-id endpoint arbitrates
            // the crossing requests in its own mailbox. The other sale can still proceed.
            if (owner.subject().compareTo(deal.buyer().subject()) < 0 && purchasingFrom(deal.buyer(), deal.item()))
                throw new IllegalArgumentException("reciprocal shipment of the same commodity is underway");
            if (change.atTick() >= quoteExpires || change.atTick() >= deal.expiresAt() || old != null
                    && (old.action() == TradeSaleChange.Action.RESERVE || old.agreement().sequence() >= deal.sequence()))
                throw new IllegalArgumentException("sale repeats an obligation or uses an expired quote");
            var offered = intents.stream().filter(intent -> intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(deal.item())).findFirst().orElse(null);
            if (offered == null || offered.quantity() < deal.quantity() || offered.limit().compareTo(deal.unitPrice()) > 0)
                throw new IllegalArgumentException("seller did not consent to this quantity or price");
            var next = new ArrayList<>(intents); next.remove(offered);
            if (offered.quantity() > deal.quantity()) next.add(new GoodsParticipantPolicy.Intent(offered.itemKind(), offered.side(), offered.quantity() - deal.quantity(), offered.limit()));
            offers = List.copyOf(next);
        } else if (old == null || old.action() != TradeSaleChange.Action.RESERVE || !old.agreement().equals(deal))
            throw new IllegalArgumentException("sale completion lost its exact seller consent");
        return new TradeOwnerState(owner, revision + 1, residents, participant, offers, quoteExpires, ImmutableLookupMap.withEntry(sales, deal.buyer(), change),
                job, resource, money, counterparty, sequence, group, exchange.flatMap(value -> value.sale(change)));
    }
    public TradeOwnerState working(Optional<TradeJob> work, Optional<ResourceStockChange> stock, Optional<FinanceChange> finance, Optional<TradeSaleChange> peer) {
        return working(work, stock, finance, peer, OptionalInt.empty());
    }
    public TradeOwnerState working(Optional<TradeJob> work, Optional<ResourceStockChange> stock, Optional<FinanceChange> finance, Optional<TradeSaleChange> peer, OptionalInt delivered) {
        var retained = exchange;
        if (work.isEmpty() && job.isPresent()) retained = retained.map(TradeExchangeIntent::releasedPurchase);
        if (work.isPresent()) {
            var agreement = work.orElseThrow().agreement();
            if (job.isEmpty()) retained = retained.map(value -> value.purchasing(agreement));
            if (delivered.isPresent()) retained = retained.map(value -> value.delivered(agreement, delivered.getAsInt()));
        }
        return new TradeOwnerState(owner, revision + 1, residents, participant, intents, quoteExpires, sales, work, stock, finance, peer, work.map(TradeJob::sequence).orElse(sequence), group, retained);
    }
    public TradeOwnerState grouped(Optional<GroupTradeJob> next, Optional<FinanceChange> finance, Optional<TradeSaleChange> peer) {
        if (job.isPresent() || resource.isPresent()) throw new IllegalArgumentException("courier or inventory continuation still owns this purchase");
        return grouped(next, finance, peer, OptionalInt.empty());
    }
    public TradeOwnerState grouped(Optional<GroupTradeJob> next, Optional<FinanceChange> finance, Optional<TradeSaleChange> peer, OptionalInt delivered) {
        if (job.isPresent() || resource.isPresent()) throw new IllegalArgumentException("courier or inventory continuation still owns this purchase");
        var retained = exchange;
        if (next.isEmpty() && group.isPresent()) retained = retained.map(TradeExchangeIntent::releasedPurchase);
        if (next.isPresent()) {
            var agreement = next.orElseThrow().agreement();
            if (group.isEmpty()) retained = retained.map(value -> value.purchasing(agreement));
            if (delivered.isPresent()) retained = retained.map(value -> value.delivered(agreement, delivered.getAsInt()));
        }
        return new TradeOwnerState(owner, revision + 1, residents, participant, intents, quoteExpires, sales, Optional.empty(), Optional.empty(), finance, peer,
                next.map(GroupTradeJob::sequence).orElse(sequence), next, retained);
    }

}
