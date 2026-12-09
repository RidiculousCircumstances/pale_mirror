package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.market.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority;
import java.util.*;

/** Qualified transport advice, not an order, route authority or resource hold.
 * Unknown delivery has no Offer; a known route awaiting food can inform
 * pricing before its cargo enters the buyer's executable supply calculation. */
public final class TradeMarketPricing {
    /** Physical requirements survive commercial preparation withdrawal. A
     * price-only quote must never become a resource-free ready arrival. */
    public record Requirements(Optional<ResourceConsumptionCommitment> consumption, Map<SubjectId, Long> crewBusyTicks, Map<SubjectId, Integer> personalLoads,
            Optional<SubjectId> sharedAccount, int sharedLoad) {
        public Requirements(Optional<ResourceConsumptionCommitment> consumption, Map<SubjectId, Long> crewBusyTicks) {
            this(consumption, crewBusyTicks, Map.of(), Optional.empty(), 0);
        }
        public static final Requirements NONE = new Requirements(Optional.empty(), Map.of());
        public Requirements {
            Objects.requireNonNull(consumption); crewBusyTicks = Map.copyOf(crewBusyTicks);
            personalLoads = Map.copyOf(personalLoads); Objects.requireNonNull(sharedAccount);
            if (sharedLoad < 0 || sharedLoad > 0 && sharedAccount.isEmpty() || !crewBusyTicks.keySet().containsAll(personalLoads.keySet())
                    || personalLoads.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("invalid captured provision destinations");
            if (crewBusyTicks.values().stream().anyMatch(ticks -> ticks < 0)) throw new IllegalArgumentException("negative crew occupancy");
        }
    }
    public record Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
            FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires,
            ProcurementSelection.Departure departure, Optional<Preparation> preparation, Requirements requirements, boolean organizerApproved) {
        public Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
                FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires,
                ProcurementSelection.Departure departure, Optional<Preparation> preparation, Requirements requirements) {
            this(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires, departure,
                    preparation, requirements, true);
        }
        public Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
                FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires,
                ProcurementSelection.Departure departure, Optional<Preparation> preparation) {
            this(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires,
                    departure, preparation, new Requirements(preparation.map(Preparation::consumption), Map.of()));
        }
        public Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
                FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires) {
            this(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires,
                    ProcurementSelection.Departure.READY);
        }
        public Offer(SubjectId reference, SubjectId buyer, SubjectId seller, SubjectId organizer, String item, int quantity,
                FixedScalar goods, DeliveryCost delivery, boolean collection, long deliveryTicks, long atTick, long expires,
                ProcurementSelection.Departure departure) {
            this(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires, departure, Optional.empty(), Requirements.NONE);
        }
        public Offer {
            Objects.requireNonNull(departure); Objects.requireNonNull(preparation); Objects.requireNonNull(requirements);
            if (preparation.filter(value -> !value.consumption().consumer().subject().equals(organizer) || !value.consumption().justification().equals(reference)).isPresent())
                throw new IllegalArgumentException("trade preparation changed its organizer or quote");
            if (requirements.consumption().filter(value -> !value.consumer().subject().equals(organizer)
                    || !value.justification().equals(reference)).isPresent()
                    || preparation.filter(value -> !requirements.consumption().equals(Optional.of(value.consumption()))).isPresent())
                throw new IllegalArgumentException("quote physical requirements changed their organizer or preparation");
            Objects.requireNonNull(reference); Objects.requireNonNull(buyer); Objects.requireNonNull(seller); Objects.requireNonNull(organizer);
            Objects.requireNonNull(item); Objects.requireNonNull(goods); Objects.requireNonNull(delivery);
            if (buyer.equals(seller) || !organizer.equals(collection ? buyer : seller) || item.isBlank() || quantity < 1
                    || quantity > 4096 || goods.raw() < 1 || deliveryTicks < 1 || atTick < 0 || expires <= atTick)
                throw new IllegalArgumentException("invalid qualified trade price advice");
        }
        public io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer sourcing(long labourPerTick) {
            if (departure == ProcurementSelection.Departure.DEFERRED && preparation.isEmpty())
                throw new IllegalStateException("conditional source needs qualified preparation");
            // A foreign carrier's labour is not the buyer's displaced work.
            // Its agreed freight is already included in the delivered invoice.
            long expense = collection ? Math.addExact(delivery.resourceExpense().raw(), Math.multiplyExact(delivery.workerTicks(), labourPerTick)) : cashFreight();
            return new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer(reference.value(), item, quantity,
                    goods.raw(), goods.raw(), deliveryTicks,
                    collection ? io.farfrontier.palemirror.frontier.v3.model.supply.LotTransportCost.fixed(quantity, expense, 0)
                            : io.farfrontier.palemirror.frontier.v3.model.supply.LotTransportCost.fixedPerUnitInvoice(quantity, expense, cashFreight()),
                    sourcingDeparture(), Optional.of(organizer));
        }
        public long invoice(int items) {
            if (items < 1 || items > quantity) throw new IllegalArgumentException("invoice exceeds quoted lot");
            return Math.multiplyExact(items, Math.addExact(goods.raw(), Math.ceilDiv(cashFreight(), items)));
        }
        public int affordableQuantity(int wanted, long cash) {
            int count = FundedCargoLot.quantity(Math.min(quantity, wanted), goods.raw(), cashFreight(), cash);
            while (count > 0 && invoice(count) > cash) count--;
            return count;
        }
        public Offer lot(int items) {
            if (items == quantity) return this;
            if (items < 1 || items > quantity) throw new IllegalArgumentException("invalid lot for offer");
            return new Offer(reference, buyer, seller, organizer, item, items, goods, delivery, collection,
                    deliveryTicks, atTick, expires, departure, preparation, requirements, organizerApproved);
        }
        /** The buyer's own collection may cost less than its admitted goods budget.
         * This compares price only; route, stock, crew, dates and approvals stay separate. */
        public boolean purchasePriceCoveredBy(Offer accepted) {
            return goods.equals(accepted.goods()) || collection && accepted.collection()
                    && organizer.equals(buyer) && accepted.organizer().equals(accepted.buyer())
                    && goods.compareTo(accepted.goods()) < 0;
        }
        public Offer organizationApproved(boolean approved) {
            return new Offer(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection,
                    deliveryTicks, atTick, expires, departure, preparation, requirements, approved);
        }
        private ProcurementSelection.Departure sourcingDeparture() {
            return organizer.equals(buyer) || organizerApproved ? departure : ProcurementSelection.Departure.DEFERRED;
        }
        public Offer requiring(Requirements value) {
            return new Offer(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection,
                    deliveryTicks, atTick, expires, departure, preparation, value, organizerApproved);
        }
        public Offer preparing(ResourceConsumptionCommitment consumption, long deadline) {
            return new Offer(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires, departure,
                    Optional.of(new Preparation(consumption, deadline)), new Requirements(Optional.of(consumption), requirements.crewBusyTicks(), requirements.personalLoads(), requirements.sharedAccount(), requirements.sharedLoad()), organizerApproved);
        }
        /** Remaining local preparation before the quoted transit starts. This
         * is a conservative loading date, not the quote's admission expiry. */
        public long preparationTicks(long tick) {
            return departure == ProcurementSelection.Departure.READY ? 0 : preparation
                    .map(value -> Math.max(0, value.deadline() - Math.max(0, tick - atTick) - deliveryTicks)).orElse(0L);
        }
        /** Price discovery may retain an above-bid quote. Reserving provisions
         * still requires a currently affordable lot at the buyer's current limit. */
        public Offer requalifyPreparation(FixedScalar deliveredLimit, long availableCash) {
            if (preparation.isEmpty()) return this;
            long freight = cashFreight();
            int funded = FundedCargoLot.quantity(quantity, goods.raw(), freight, availableCash);
            while (funded > 0 && Math.multiplyExact(funded, Math.addExact(goods.raw(), Math.ceilDiv(freight, funded))) > availableCash) funded--;
            if (funded > 0 && Math.addExact(goods.raw(), Math.ceilDiv(freight, funded)) <= deliveredLimit.raw()) return this;
            return new Offer(reference, buyer, seller, organizer, item, quantity, goods, delivery, collection, deliveryTicks, atTick, expires, departure, Optional.empty(), requirements, organizerApproved);
        }
        /** Discovery is not spending consent. Let the economic owner compare a
         * funded physical alternative even when its indicative bid is lower. */
        public Offer fundedPreparation(long availableCash) {
            return preparation.isEmpty() || affordableQuantity(quantity, availableCash) > 0 ? this : withoutPreparation();
        }
        public Offer withoutPreparation() {
            return preparation.isEmpty() ? this : new Offer(reference, buyer, seller, organizer, item, quantity, goods, delivery,
                    collection, deliveryTicks, atTick, expires, departure, Optional.empty(), requirements, organizerApproved);
        }
        long cashFreight() { return collection ? 0 : delivery.resourceExpense().raw(); }
        Offer quantity(int count) { return new Offer(reference, buyer, seller, organizer, item, count, goods, delivery, collection, deliveryTicks, atTick, expires, departure, preparation, requirements, organizerApproved); }
        ProcurementSelection.Offer procurement() { return new ProcurementSelection.Offer(reference,
                Map.of(item, new ProcurementSelection.Line(quantity, goods)), delivery.resourceExpense(), deliveryTicks, collection ? delivery.workerTicks() : 0, sourcingDeparture()); }
        SellerPriceDiscovery.Offer competing() { return new SellerPriceDiscovery.Offer(seller, quantity, goods, delivery.resourceExpense(), new FixedScalar(cashFreight()), deliveryTicks,
                collection ? delivery.workerTicks() : 0, 1, sourcingDeparture()); }
    }
    /** One free organizer prepares only a currently selected buyer intent.
     * Existing accepted missions are retained by their authority, not this advice. */
    public static Optional<Offer> selectedPreparation(SubjectId organizer, List<Offer> offers,
            Map<SubjectId, List<SourcingMarket.Selection>> selections,
            Collection<ResourceConsumptionCommitment.Use> previous, long labour, long tick) {
        return selectedOperation(organizer, offers, selections, previous, labour, tick).filter(offer -> offer.preparation().isPresent());
    }
    public static Optional<Offer> selectedOperation(SubjectId organizer, List<Offer> offers,
            Map<SubjectId, List<SourcingMarket.Selection>> selections,
            Collection<ResourceConsumptionCommitment.Use> previous, long labour, long tick) {
        return requestedOperations(organizer, offers, selections, previous, labour, tick).stream().findFirst();
    }
    /** Funded buyer requests are alternatives for economic evaluation. Refusing
     * one request must not hide another request using the same free organizer. */
    public static List<Offer> requestedOperations(SubjectId organizer, List<Offer> offers,
            Map<SubjectId, List<SourcingMarket.Selection>> selections,
            Collection<ResourceConsumptionCommitment.Use> previous, long labour, long tick) {
        return offers.stream().filter(offer -> offer.organizer().equals(organizer)
                    && offer.atTick() <= tick && offer.expires() > tick)
                .filter(offer -> selections.getOrDefault(offer.buyer(), List.of()).stream().anyMatch(selected ->
                    matchesSelection(offer, selected)))
                .sorted(Comparator.<Offer>comparingInt(offer -> offer.preparation().map(value -> previous.contains(value.consumption().use())).orElse(false) ? 0 : 1)
                        .thenComparingLong(offer -> offer.preparation().map(Preparation::deadline).orElse(Long.MAX_VALUE))
                        .thenComparingLong(offer -> Math.addExact(offer.delivery().resourceExpense().raw(), Math.multiplyExact(offer.delivery().workerTicks(), labour)))
                        .thenComparing(Offer::reference)).toList();
    }
    public static boolean matchesSelection(Offer offer, SourcingMarket.Selection selected) {
        return selected.offer().equals(offer.reference().value()) && selected.item().equals(offer.item()) && selected.quantity() <= offer.quantity()
                && (offer.collection() ? selected.cash() >= offer.invoice(Math.toIntExact(selected.quantity()))
                    : selected.cash() == offer.invoice(Math.toIntExact(selected.quantity())))
                && selected.preparationGroup().filter(offer.organizer()::equals).isPresent();
    }
    /** Exact current economic choice passed to admission, never inferred from
     * the aggregate budget for an item or from an indicative unit bid. */
    public record PurchaseConsent(Offer offer, SourcingMarket.Selection selected) {
        public PurchaseConsent { Objects.requireNonNull(offer); Objects.requireNonNull(selected); }
        public boolean covers(TradeAgreement agreement, long tick) {
            return offer.atTick() <= tick && offer.expires() > tick && offer.organizerApproved()
                    && matchesSelection(offer, selected) && offer.buyer().equals(agreement.buyer().subject())
                    && offer.seller().equals(agreement.seller().subject()) && offer.item().equals(agreement.item())
                    && agreement.delivery() instanceof TradeAgreement.Group group && offer.organizer().equals(group.owner().subject())
                    && group.deliveryTicks().equals(OptionalLong.of(offer.deliveryTicks()))
                    && selected.deliveryTicks() == offer.deliveryTicks()
                    && offer.quantity() == agreement.quantity() && selected.quantity() == agreement.quantity()
                    && selected.cash() >= agreement.price().raw()
                    && offer.invoice(agreement.quantity()) == agreement.price().raw();
        }
    }
    /** Requote nonbinding foreign preparation wishes within their captured
     * invoice ceilings and today's remaining cash. Physical selections keep
     * exact terms and still require ordinary approval; nothing reserves money. */
    public static List<SourcingMarket.Selection> refreshForeignIntents(
            SubjectId buyer, List<SourcingMarket.Selection> selected,
            Collection<Offer> offers, long cash, long tick) {
        long committed = selected.stream().filter(value -> value.departure() != ProcurementSelection.Departure.DEFERRED
                || value.preparationGroup().filter(buyer::equals).isPresent())
                .mapToLong(SourcingMarket.Selection::cash).reduce(0, Math::addExact);
        long remaining = Math.max(0, cash - committed);
        var result = new ArrayList<SourcingMarket.Selection>();
        for (var choice : selected) {
            if (choice.departure() != ProcurementSelection.Departure.DEFERRED || choice.preparationGroup().filter(buyer::equals).isPresent()) {
                result.add(choice); continue;
            }
            var latest = offers.stream().filter(offer -> offer.reference().value().equals(choice.offer()) && offer.item().equals(choice.item())
                    && offer.buyer().equals(buyer) && !offer.organizer().equals(buyer)
                    && choice.preparationGroup().filter(offer.organizer()::equals).isPresent()
                    && offer.atTick() <= tick && offer.expires() > tick).findFirst();
            if (latest.isEmpty()) continue;
            var offer = latest.orElseThrow();
            long ceiling = Math.min(remaining, choice.cash());
            int quantity = offer.affordableQuantity(Math.toIntExact(Math.min(choice.quantity(), offer.quantity())), ceiling);
            if (quantity == 0) continue;
            long invoice = offer.invoice(quantity);
            remaining -= invoice;
            result.add(new SourcingMarket.Selection(choice.offer(), choice.item(), quantity,
                    invoice, offer.deliveryTicks(), ProcurementSelection.Departure.DEFERRED, choice.preparationGroup()));
        }
        return List.copyOf(result);
    }
    public record Preparation(ResourceConsumptionCommitment consumption, long deadline) {
        public Preparation { Objects.requireNonNull(consumption); if (deadline < 0) throw new IllegalArgumentException("negative trade need deadline"); }
    }
    /** A qualified lane and current bid for future source output. A deferred
     * lane requires independent provision preparation. This is neither a
     * stock-backed purchase, a dated sale receipt nor incoming material. */
    public record ProspectiveExport(Offer lane, FixedScalar deliveredCeiling, long buyerCash, long requiredByTick, long returnTicks) {
        public ProspectiveExport(Offer lane, FixedScalar deliveredCeiling, long buyerCash, long requiredByTick) {
            this(lane, deliveredCeiling, buyerCash, requiredByTick, 0);
        }
        public ProspectiveExport(Offer lane, FixedScalar deliveredCeiling, long buyerCash) {
            this(lane, deliveredCeiling, buyerCash, Long.MAX_VALUE);
        }
        public ProspectiveExport {
            Objects.requireNonNull(lane); Objects.requireNonNull(deliveredCeiling);
            if (deliveredCeiling.raw() < 1 || buyerCash < 0 || requiredByTick < 0 || returnTicks < 0 || lane.departure() != ProcurementSelection.Departure.READY && lane.preparation().isEmpty())
                throw new IllegalArgumentException("invalid prospective purchase consent");
        }
        /** Time left for producing this cargo before the buyer needs it delivered. */
        public long productionWindow(long tick) {
            if (tick < lane.atTick() || tick >= lane.expires() || tick >= requiredByTick) return 0;
            return Math.max(0, requiredByTick - tick - lane.deliveryTicks());
        }
        public int affordable(long labour) { return affordable(labour, buyerCash); }
        public int affordable(long labour, long remainingBudget) {
            int count = lane.affordableQuantity(lane.quantity(), Math.min(buyerCash, remainingBudget));
            return supports(count, labour) ? count : 0;
        }
        public boolean supports(int quantity, long labour) {
            if (quantity < 1 || quantity > lane.quantity() || budgetCost(quantity) > buyerCash) return false;
            // Commercial consent is a cash ceiling. The organizer evaluates
            // physical labour/provisions jointly with its domestic programme.
            return lane.invoice(quantity) <= Math.multiplyExact(deliveredCeiling.raw(), quantity);
        }
        public long budgetCost(int quantity) {
            return lane.invoice(quantity);
        }
    }
    /** A buyer's current request is a single economic opportunity across sellers. */
    public static List<ProspectiveExport> preferredProspective(List<ProspectiveExport> candidates, long labour, long tick) {
        record BuyerItem(SubjectId buyer, String item) { }
        var chosen = new LinkedHashMap<BuyerItem, ProspectiveExport>();
        var cash = new HashMap<SubjectId, Long>();
        for (var candidate : candidates) if (candidate.productionWindow(tick) > 0)
            cash.merge(candidate.lane().buyer(), candidate.buyerCash(), Math::min);
        var dispatchers = new HashSet<SubjectId>();
        var ranked = candidates.stream().filter(quote -> quote.productionWindow(tick) > 0 && quote.affordable(labour) > 0)
                .sorted(Comparator.comparingLong(ProspectiveExport::requiredByTick)
                        .thenComparingLong(quote -> {
                            var lane = quote.lane();
                            long freight = Math.addExact(lane.delivery().resourceExpense().raw(), Math.multiplyExact(lane.delivery().workerTicks(), labour));
                            return Math.addExact(lane.goods().raw(), Math.ceilDiv(freight, quote.affordable(labour)));
                        }).thenComparingLong(quote -> quote.lane().deliveryTicks()).thenComparing(quote -> quote.lane().reference())).toList();
        for (var quote : ranked) {
            var lane = quote.lane();
            var need = new BuyerItem(lane.buyer(), lane.item());
            if (chosen.containsKey(need) || dispatchers.contains(lane.organizer())) continue;
            long remaining = cash.get(lane.buyer());
            int lot = quote.affordable(labour, remaining);
            if (lot == 0) continue;
            chosen.put(need, new ProspectiveExport(lane.lot(lot), quote.deliveredCeiling(), quote.buyerCash(), quote.requiredByTick(), quote.returnTicks()));
            cash.put(lane.buyer(), remaining - quote.budgetCost(lot));
            dispatchers.add(lane.organizer());
        }
        return List.copyOf(chosen.values());
    }
    public record Context(Map<String, AcquisitionQuote> acquisitions, Map<String, SellerPriceDiscovery.Market> markets,
            Map<String, Long> conditionalUnitExpenses) {
        public Context {
            acquisitions = Map.copyOf(acquisitions);
            markets = Map.copyOf(markets);
            conditionalUnitExpenses = Map.copyOf(conditionalUnitExpenses);
        }
        public static Context empty() { return new Context(Map.of(), Map.of(), Map.of()); }
    }
    record Need(long quantity, long deadline, long urgentDeadline) {
        private Need join(Need other) {
            return new Need(Math.max(quantity, other.quantity), Math.min(deadline, other.deadline),
                    Math.min(urgentDeadline, other.urgentDeadline));
        }
    }
    static Map<String, Need> interchangeableFuelNeeds(Collection<ProductionCatalog.Fuel> fuels, SupplyPlanner.Plan plan) {
        long heat = 0;
        long deadline = Long.MAX_VALUE;
        long urgentDeadline = Long.MAX_VALUE;
        for (var fuel : fuels) {
            var demand = plan.demands().get(fuel.itemKind());
            if (demand == null || !demand.reasons().contains(SupplyPlanner.Reason.PRODUCTION_FUEL)) continue;
            long chosen = plan.preferredPurchaseQuantities().getOrDefault(fuel.itemKind(), 0L);
            long missing = Math.max(0, Math.max(demand.purchase(), demand.recoveryProduction()) - chosen);
            if (missing == 0) continue;
            heat = Math.addExact(heat, Math.multiplyExact(missing, fuel.burnTicks()));
            deadline = Math.min(deadline, demand.deadlineTicks());
            if (demand.urgent(Long.MAX_VALUE) && demand.urgentPurchase() > chosen)
                urgentDeadline = Math.min(urgentDeadline, demand.deadlineTicks());
        }
        if (heat == 0) return Map.of();
        var result = new HashMap<String, Need>();
        for (var fuel : fuels) if (plan.demands().containsKey(fuel.itemKind()))
            result.put(fuel.itemKind(), new Need(Math.ceilDiv(heat, fuel.burnTicks()), deadline, urgentDeadline));
        return Map.copyOf(result);
    }
    private static Need need(SupplyPlanner.Plan plan, Map<String, Need> alternatives, String item) {
        var required = plan.require(item);
        var direct = new Need(Math.addExact(required.production(), Math.max(required.purchase(), required.recoveryProduction())),
                required.deadlineTicks(), required.urgent(Long.MAX_VALUE) ? required.deadlineTicks() : Long.MAX_VALUE);
        var substitute = alternatives.get(item);
        return substitute == null ? direct : direct.join(substitute);
    }
    public static Map<String, SupplyPriority> supplyPriorities(FrontierRuleset rules, Optional<SettlementProductionPlan> decision,
            Collection<GoodsParticipantPolicy.Intent> intents) {
        var alternatives = decision.map(plan -> interchangeableFuelNeeds(rules.production().fuels(), plan.supply())).orElseGet(Map::of);
        var priorities = new HashMap<String, SupplyPriority>();
        for (var bid : intents) {
            if (bid.side() != GoodsTradeOrder.Side.BUY) continue;
            var item = bid.itemKind();
            var policy = rules.goodsTrade().supplyPlanning().commodities().get(item);
            long lead = policy == null ? 0 : policy.leadTicks();
            var demand = decision.map(plan -> plan.supply().demands().get(item));
            long target = decision.map(plan -> plan.targets().getOrDefault(item, (long) bid.quantity())).orElse((long) bid.quantity());
            var direct = SupplyPriority.from(bid.quantity(), target, demand, lead);
            var substitute = alternatives.get(item);
            if (substitute != null) {
                var tier = substitute.urgentDeadline() <= lead ? SupplyPriority.Tier.CRITICAL : SupplyPriority.Tier.PRODUCTION;
                var alternative = new SupplyPriority(tier, substitute.deadline(), Math.min(substitute.quantity(), bid.quantity()), substitute.quantity());
                if (alternative.compareTo(direct) < 0) direct = alternative;
            }
            priorities.put(item, direct);
        }
        return Map.copyOf(priorities);
    }
    private TradeMarketPricing() { }
    public static Context assess(GoodsTradeRules rules, GoodsParticipantView own, Map<SubjectId, GoodsParticipantView> peers,
            List<Offer> offered, long tick) {
        return assess(rules, own, peers, offered, List.of(), tick);
    }
    static Context assess(GoodsTradeRules rules, GoodsParticipantView own, Map<SubjectId, GoodsParticipantView> peers,
            List<Offer> offered, Collection<ProductionCatalog.Fuel> fuels, long tick) {
        if (offered.isEmpty()) return Context.empty();
        var views = new HashMap<>(peers); views.put(own.participant().party().id(), own);
        var alternatives = new HashMap<SubjectId, Map<String, Need>>();
        views.forEach((id, view) -> view.supplyPlan().ifPresent(plan -> alternatives.put(id, interchangeableFuelNeeds(fuels, plan))));
        var eligible = new ArrayList<Offer>(); var affordable = new ArrayList<Offer>();
        var conditional = new ArrayList<Offer>();
        for (var offer : offered) {
            if (offer.atTick() > tick || offer.expires() <= tick) continue;
            var buyer = views.get(offer.buyer());
            if (buyer == null || buyer.supplyPlan().isEmpty() || buyer.awaitingReview().contains(offer.item())
                    || !buyer.participant().known().stream().anyMatch(peer -> peer.party().id().equals(offer.seller()))) continue;
            long missing = need(buyer.supplyPlan().orElseThrow(), alternatives.getOrDefault(offer.buyer(), Map.of()), offer.item()).quantity();
            // Price the actual transport alternative before allocating the
            // shared budget. A shortage with no offer cannot reserve the cash
            // needed to assess a different one. The finance view already
            // excludes actual holds; the sourcing plan allocates it only once.
            long cash = buyer.availableMoney().raw();
            if (missing > 0 && cash > offer.cashFreight()) eligible.add(offer.quantity(Math.toIntExact(Math.min(offer.quantity(), missing))));
            int quantity = FundedCargoLot.quantity(Math.toIntExact(Math.min(offer.quantity(), missing)), offer.goods().raw(), offer.cashFreight(), cash);
            // Invoice rounding belongs to the whole lot, not a fictitious free
            // trip for a smaller parcel. This loop is bounded by offered cargo.
            while (quantity > 0 && Math.multiplyExact(quantity,
                    Math.addExact(offer.goods().raw(), Math.ceilDiv(offer.cashFreight(), quantity))) > cash) quantity--;
            if (quantity > 0) {
                var funded = offer.quantity(quantity);
                if (offer.departure() == ProcurementSelection.Departure.READY) affordable.add(funded);
                else if (offer.buyer().equals(own.participant().party().id())) conditional.add(funded);
            }
        }
        if (eligible.isEmpty()) return Context.empty();
        long labour = rules.supplyPlanning().sourcing().orElseThrow().labourValuePerTick();
        var acquisitions = new TreeMap<String, AcquisitionQuote>(); var markets = new TreeMap<String, SellerPriceDiscovery.Market>();
        var conditionalUnitExpenses = new TreeMap<String, Long>();
        for (var item : rules.supplyPlanning().commodities().keySet()) {
            var ownOffers = affordable.stream().filter(offer -> offer.buyer().equals(own.participant().party().id()) && offer.item().equals(item)).toList();
            long ownDeadline = own.supplyPlan().map(plan -> need(plan,
                    alternatives.getOrDefault(own.participant().party().id(), Map.of()), item).deadline()).orElse(Long.MAX_VALUE);
            var selected = preferred(item, ownOffers, ownDeadline, labour);
            selected.ifPresent(offer -> acquisitions.put(item, new AcquisitionQuote(offer.goods(),
                    new FixedScalar(Math.ceilDiv(offer.delivery().resourceExpense().raw(), offer.quantity())))));
            if (selected.isEmpty()) {
                var ownConditional = conditional.stream().filter(offer -> offer.item().equals(item)).toList();
                preferred(item, ownConditional, ownDeadline, labour).ifPresent(offer -> conditionalUnitExpenses.put(item,
                        Math.addExact(offer.goods().raw(), Math.ceilDiv(offer.delivery().resourceExpense().raw(), offer.quantity()))));
            }
            var buyers = new ArrayList<SellerPriceDiscovery.Demand>();
            for (var buyer : views.values()) {
                if (buyer.participant().party().id().equals(own.participant().party().id())) continue;
                var choices = eligible.stream().filter(offer -> offer.buyer().equals(buyer.participant().party().id()) && offer.item().equals(item)).toList();
                if (choices.stream().noneMatch(offer -> offer.seller().equals(own.participant().party().id()))) continue;
                long deadline = need(buyer.supplyPlan().orElseThrow(), alternatives.getOrDefault(buyer.participant().party().id(), Map.of()), item).deadline();
                var local = preferred(item, choices.stream().filter(offer -> offer.seller().equals(own.participant().party().id())).toList(), deadline, labour);
                if (local.isEmpty()) continue;
                var offer = local.orElseThrow(); var rivals = new ArrayList<SellerPriceDiscovery.Offer>();
                var rivalOffers = affordable.stream().filter(value -> value.buyer().equals(buyer.participant().party().id()) && value.item().equals(item)).toList();
                for (var seller : rivalOffers.stream().map(Offer::seller).filter(id -> !id.equals(offer.seller())).distinct().toList())
                    preferred(item, rivalOffers.stream().filter(value -> value.seller().equals(seller)).toList(), deadline, labour).ifPresent(value -> rivals.add(value.competing()));
                var commodity = rules.policies().get(buyer.participant().policy()).stream().filter(value -> value.itemKind().equals(item)).findFirst().orElseThrow();
                buyers.add(new SellerPriceDiscovery.Demand(buyer.participant().party().id(), offer.quantity(), buyer.availableMoney(),
                        GoodsParticipantPricing.bid(buyer.participant(), commodity), FixedScalar.ZERO, rivals, offer.delivery().resourceExpense(), 1,
                        new FixedScalar(offer.cashFreight()), deadline, offer.deliveryTicks(),
                        offer.delivery().workerTicks(), labour, offer.departure()));
            }
            markets.put(item, new SellerPriceDiscovery.Market(buyers));
        }
        return new Context(acquisitions, markets, conditionalUnitExpenses);
    }
    /** Alternative crews/accounts of one seller quote do not multiply that
     * seller's consent. Keep one preferred transport option per seller/item. */
    public static List<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer> sourcingOffers(
            SupplyPlanner.Plan needs, SubjectId buyer, List<Offer> offers, long labour, long tick) {
        return sourcingOffers(needs, buyer, offers, List.of(), labour, tick);
    }
    public static List<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer> sourcingOffers(
            SupplyPlanner.Plan needs, SubjectId buyer, List<Offer> offers, Collection<ProductionCatalog.Fuel> fuels, long labour, long tick) {
        return sourcingOffers(needs, buyer, offers, fuels, labour, tick, Long.MAX_VALUE);
    }
    public static List<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer> sourcingOffers(
            SupplyPlanner.Plan needs, SubjectId buyer, List<Offer> offers, Collection<ProductionCatalog.Fuel> fuels,
            long labour, long tick, long availableCash) {
        var alternatives = interchangeableFuelNeeds(fuels, needs);
        var groups = offers.stream().filter(offer -> (offer.preparation().isPresent() || offer.departure() == ProcurementSelection.Departure.READY && offer.requirements().consumption().isEmpty())
                        && offer.buyer().equals(buyer) && offer.atTick() <= tick && offer.expires() > tick)
                .collect(java.util.stream.Collectors.groupingBy(offer -> offer.seller().value() + "/" + offer.item(), TreeMap::new, java.util.stream.Collectors.toList()));
        var result = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer>();
        for (var choices : groups.values()) {
            var item = choices.getFirst().item();
            var need = need(needs, alternatives, item);
            if (need.quantity() == 0) continue;
            var requirement = new ProcurementSelection.Requirement(item, Math.toIntExact(Math.min(Integer.MAX_VALUE, need.quantity())), need.deadline());
            var funded = new ArrayList<Offer>();
            for (var lane : choices) {
                int count = lane.affordableQuantity(requirement.quantity(), availableCash);
                if (count > 0) funded.add(lane.lot(count));
            }
            new ProcurementSelection().preferred(requirement, funded.stream().map(Offer::procurement).toList(), labour)
                    .flatMap(value -> funded.stream().filter(offer -> offer.reference().equals(value.id())).findFirst())
                    .ifPresent(value -> result.add(value.sourcing(labour)));
        }
        return List.copyOf(result);
    }
    /** Qualified alternatives for a joint portfolio, including upstream fuel
     * not selected by the no-market plan. The allocator decides whether any
     * quantity is useful; this projection grants neither cash nor an arrival. */
    public static List<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer> portfolioOffers(
            SubjectId buyer, List<Offer> offered, long labour, long tick, long cash, long horizon) {
        var groups = portfolioLanes(buyer, offered, tick, cash).stream()
                .collect(java.util.stream.Collectors.groupingBy(offer -> offer.seller().value() + "/" + offer.item(), TreeMap::new, java.util.stream.Collectors.toList()));
        var result = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer>();
        for (var group : groups.values()) {
            preferred(group.getFirst().item(), group, horizon, labour).ifPresent(offer -> result.add(offer.sourcing(labour)));
        }
        return List.copyOf(result);
    }
    /** Keep the qualified departure alternatives for the physical preparation
     * trial. A preliminary price preference does not prove that its crew and
     * household can share the available food, fuel and workers. */
    public static List<Offer> portfolioLanes(SubjectId buyer, List<Offer> offered, long tick, long cash) {
        return offered.stream().filter(offer -> offer.buyer().equals(buyer) && offer.atTick() <= tick && offer.expires() > tick
                        && (offer.preparation().isPresent() || offer.departure() == ProcurementSelection.Departure.READY && offer.requirements().consumption().isEmpty()))
                .map(offer -> { int quantity = offer.affordableQuantity(offer.quantity(), cash);
                    return quantity == 0 ? Optional.<Offer>empty() : Optional.of(offer.lot(quantity)); })
                .flatMap(Optional::stream).sorted(Comparator.comparing(Offer::reference)).toList();
    }
    private static Optional<Offer> preferred(String item, List<Offer> options, long deadline, long labour) {
        if (options.isEmpty()) return Optional.empty();
        int quantity = options.stream().mapToInt(Offer::quantity).max().orElseThrow();
        var picked = new ProcurementSelection().preferred(new ProcurementSelection.Requirement(item, quantity, deadline),
                options.stream().map(Offer::procurement).toList(), labour);
        return picked.flatMap(value -> options.stream().filter(offer -> offer.reference().equals(value.id())).findFirst());
    }
}
