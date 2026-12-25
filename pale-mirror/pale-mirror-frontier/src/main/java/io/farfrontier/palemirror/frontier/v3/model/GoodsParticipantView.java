package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import java.util.*;

/** Read-only economic projection for one participant. A policy receives no mutable world or other stocks. */
public record GoodsParticipantView(GoodsParticipant participant, int residents, FixedScalar availableMoney,
                                   Map<String, Stock> stocks, Map<String, Integer> purchaseLimits,
                                   Optional<io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan> supplyPlan,
                                   Set<String> awaitingReview, FixedScalar receivableExposure) {
    public GoodsParticipantView(GoodsParticipant participant, int residents, FixedScalar availableMoney, Map<String, Stock> stocks, Map<String, Integer> purchaseLimits,
                Optional<io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan> supplyPlan, Set<String> awaitingReview) {
        this(participant, residents, availableMoney, stocks, purchaseLimits, supplyPlan, awaitingReview, FixedScalar.ZERO);
    }
    public long operatingRecoveryCash() {
        long required = supplyPlan.flatMap(p -> p.economy()).map(p -> p.operatingCashRequirement()).orElse(0L);
        return Math.max(0, required - Math.min(required, Math.addExact(availableMoney.raw(), receivableExposure.raw())));
    }
    public GoodsParticipantView(GoodsParticipant participant, int residents, FixedScalar availableMoney,
            Map<String, Stock> stocks, Map<String, Integer> purchaseLimits,
            Optional<io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan> supplyPlan) {
        this(participant, residents, availableMoney, stocks, purchaseLimits, supplyPlan, Set.of());
    }
    private static final ImmutableKeyedInputView<io.farfrontier.palemirror.frontier.v3.api.SubjectId, GoodsParticipantView> VIEWS =
            new ImmutableKeyedInputView<>(GoodsParticipantState.MAX_PARTICIPANTS);
    public GoodsParticipantView(GoodsParticipant participant, int residents, FixedScalar availableMoney,
                                Map<String, Stock> stocks, Map<String, Integer> purchaseLimits) {
        this(participant, residents, availableMoney, stocks, purchaseLimits, Optional.empty());
    }
    public GoodsParticipantView(GoodsParticipant participant, int residents, FixedScalar availableMoney, Map<String, Stock> stocks) {
        this(participant, residents, availableMoney, stocks, Map.of());
    }
    public record Stock(int ownedInStorage, int unclaimedInStorage, int expectedIncoming, int protectedMinimum) {
        public Stock(int ownedInStorage, int unclaimedInStorage, int expectedIncoming) {
            this(ownedInStorage, unclaimedInStorage, expectedIncoming, 0);
        }
        public Stock {
            if (ownedInStorage < 0 || unclaimedInStorage < 0 || unclaimedInStorage > ownedInStorage || expectedIncoming < 0 || protectedMinimum < 0)
                throw new IllegalArgumentException("invalid participant stock view");
        }
    }
    public int target(GoodsTradeRules.Commodity commodity) {
        var item = commodity.itemKind();
        int baseline = StockTargetDemand.target(commodity, residents, stocks.get(item).protectedMinimum());
        return supplyPlan.map(plan -> {
            var reserve = plan.reserves().get(item);
            long target = reserve == null ? baseline : reserve.quantity();
            // Workplace-scoped supply still owns its protected inputs when no
            // independent reserve policy has published a target for this item.
            return Math.toIntExact(Math.max(target, plan.require(item).protectedInput()));
        }).orElse(baseline);
    }
    public int saleable(GoodsTradeRules.Commodity commodity) {
        if (awaitingReview.contains(commodity.itemKind())) return 0;
        int available = releasableStock(commodity);
        return permittedSale(commodity, available);
    }
    /** Physical/policy surplus independent of the previous quotation's exposure cap. */
    public int releasableStock(GoodsTradeRules.Commodity commodity) {
        var stock = stocks.get(commodity.itemKind());
        int unprotected = Math.max(0, stock.unclaimedInStorage() - stock.protectedMinimum());
        return supplyPlan.flatMap(plan -> plan.economy())
                .map(plan -> Math.min(Math.toIntExact(plan.saleableStock().get(commodity.itemKind())), unprotected))
                .orElseGet(() -> Math.min(unprotected, Math.max(0, stock.unclaimedInStorage() - target(commodity))));
    }
    private int permittedSale(GoodsTradeRules.Commodity commodity, int available) {
        var quote = participant.prices().get(commodity.itemKind());
        if (quote != null && quote.salePlan().kind() == io.farfrontier.palemirror.frontier.v3.model.market.StockSalePlan.Kind.OPERATING_RECOVERY) {
            long required = supplyPlan.flatMap(p -> p.economy()).map(p -> p.operatingCashRequirement()).orElse(0L);
            if (availableMoney.raw() >= required) return 0;
            // One economical lot may exceed the minimum invoice. Account for
            // every already-bound sale across all goods without treating its
            // receivable as spendable cash. Draft reservations reduce this cap.
            long overshoot = Math.max(0, Math.multiplyExact(quote.salePlan().quantityLimit(), quote.ask().raw()) - quote.salePlan().cashRequirement());
            long exposure = Math.max(0, Math.subtractExact(Math.addExact(required, overshoot), Math.addExact(availableMoney.raw(), receivableExposure.raw())));
            available = Math.toIntExact(Math.min(available, Math.min(quote.salePlan().quantityLimit(), exposure / quote.ask().raw())));
        }
        return available;
    }
    public GoodsParticipantView {
        Objects.requireNonNull(participant); Objects.requireNonNull(availableMoney); Objects.requireNonNull(receivableExposure); stocks = Map.copyOf(stocks);
        supplyPlan = Objects.requireNonNull(supplyPlan); awaitingReview = Set.copyOf(awaitingReview);
        purchaseLimits = Map.copyOf(purchaseLimits);
        if (purchaseLimits.values().stream().anyMatch(value -> value < 0)) throw new IllegalArgumentException("negative purchase limit");
        if (residents < 0 || availableMoney.raw() < 0 || receivableExposure.raw() < 0) throw new IllegalArgumentException("invalid participant economic view");
    }
    /** Facts only. Evaluation belongs to the explicit economic review owner. */
    public static GoodsParticipantView observe(FrontierWorldState state, GoodsParticipant participant) {
        // Depend on stock, eligibility and accepted protection, never the world/tick.
        var inventory = state.inventory();
        var participants = state.companies().goodsTrade().participants().participants();
        if (participants.get(participant.party().id()) != participant) return project(state, participant);
        var inputs = new ArrayList<Object>();
        Collections.addAll(inputs, inventory.items(), inventory.containers(), inventory.surfaces(),
                inventory.fungibleResources().accounts(), inventory.fungibleResources().lots(), inventory.fungibleResources().claims(),
                inventory.economics(), state.shipments(), state.replicaCustody(), state.fencedRecovery(),
                state.companies().goodsTrade().contracts(), participant,
                state.companies().goodsTrade().participants().economicState(participant.party().id()).accepted(),
                LivingResidentStockView.counts(state), WorkEquipmentClaimComposition.reserved(state),
                ActorIdentityDeclarations.lifeStatuses(state.bootstrap(), state.actorLocations()));
        // Dynamic reserve protection reads this owner's accepted publication.
        // Baseline profiles instead read resident membership and current satiety.
        if (!SettlementReservePlanning.enabled(state)) {
            inputs.add(state.humanPopulation().residents()); inputs.add(state.humanPopulation().nutrition());
        }
        return VIEWS.get(state.bootstrap(), participant.party().id(), inputs, () -> project(state, participant));
    }
    private static GoodsParticipantView project(FrontierWorldState state, GoodsParticipant participant) {
        participant.party().validate(state.inventory().economics());
        var ledger = state.inventory().fungibleResources();
        var result = new HashMap<String, Stock>();
        for (var commodity : state.bootstrap().ruleset().goodsTrade().policies().get(participant.policy())) {
            var containers = GoodsParticipantStorage.containers(state, participant, commodity.itemKind());
            var accounts = containers.stream().flatMap(container -> FungibleResourceCustodySupport.accountAtContainer(state, container).stream()).toList();
            int owned = accounts.stream().mapToInt(value -> FungibleResourceReadIndex.held(
                    ledger, value.id(), participant.party().id(), commodity.itemKind())).reduce(0, Math::addExact);
            int unclaimed = accounts.stream().mapToInt(value -> ledger.unclaimedQuantity(value.id(), participant.party().id(), commodity.itemKind())).reduce(0, Math::addExact);
            if (commodity.stock().representation() == GoodsStockSpecification.Representation.INDIVIDUAL) {
                owned = Math.toIntExact(ExactItemReadIndex.owned(state.inventory(), participant.party().id(), commodity.itemKind()).stream().filter(item ->
                        item.economicOwnerId().equals(participant.party().id()) && item.itemKind().equals(commodity.itemKind())
                        && commodity.stock().accepts(item) && item.custody() instanceof InventoryCustody.ContainerSlot slot
                        && containers.contains(slot.containerId())).count());
                unclaimed = containers.stream().mapToInt(container -> GoodsParticipantStorage.individualStock(state, participant, container, commodity.itemKind()).size()).sum();
            }
            int incoming = state.companies().goodsTrade().purchases(participant.party()).stream()
                    .filter(contract -> !contract.terminal()
                            && contract.itemKind().equals(commodity.itemKind()) && containers.contains(contract.receiverContainerId()))
                    .mapToInt(GoodsTradeContract::remainingQuantity).reduce(0, Math::addExact);
            for (var container : containers) incoming = Math.addExact(incoming, InternalShipmentIncomingStock.quantity(
                    state.shipments(), participant.party().id(), container, commodity.itemKind()));
            int protectedMinimum = participant.policy() == GoodsPolicyKind.PUBLIC_SETTLEMENT
                    ? PublicStockProtection.initialMinimum(state, participant.party().id(), commodity.itemKind()) : 0;
            result.put(commodity.itemKind(), new Stock(owned, unclaimed, incoming, protectedMinimum));
        }
        int residents = LivingResidentStockView.counts(state).getOrDefault(participant.settlementId(), 0);
        return new GoodsParticipantView(participant, residents,
                state.inventory().economics().availableToReserve(participant.party().id()), result, Map.of(), Optional.empty(), Set.of(),
                new FixedScalar(state.companies().goodsTrade().sales(participant.party()).stream().filter(c -> !c.terminal())
                        .mapToLong(c -> c.outstandingPrice().raw()).reduce(0L, Math::addExact)));
    }
    static GoodsParticipantView planned(FrontierWorldState state, GoodsParticipantView observed,
            Optional<io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan> plan) {
        var participant = observed.participant();
        var result = new HashMap<>(observed.stocks());
        int residents = observed.residents();
        var advice = plan.isPresent() ? planningAdvice(plan.orElseThrow()) : participant.policy() == GoodsPolicyKind.PUBLIC_SETTLEMENT
                && !state.bootstrap().ruleset().goodsTrade().supplyPlanning().enabled()
                ? SettlementFoodPurchases.assess(state, participant.party().id(), residents, result)
                : new SettlementFoodPurchases.Advice(Map.of(), Map.of());
        advice.protectedInputs().forEach((kind, minimum) -> {
            var stock = result.get(kind);
            int local = plan.flatMap(value -> value.economy()).isPresent()
                    ? Math.toIntExact(plan.orElseThrow().reserves().get(kind).protectedQuantity()) : stock.protectedMinimum();
            result.put(kind, new Stock(stock.ownedInStorage(), stock.unclaimedInStorage(), stock.expectedIncoming(),
                    Math.max(minimum, local)));
        });
        return new GoodsParticipantView(participant, residents, observed.availableMoney(), result, advice.limits(), plan, Set.of(), observed.receivableExposure());
    }
    private static SettlementFoodPurchases.Advice planningAdvice(io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan plan) {
        var limits = new HashMap<String, Integer>(); var protection = new HashMap<String, Integer>();
        plan.demands().forEach((item, demand) -> {
            limits.put(item, Math.toIntExact(demand.purchase()));
            protection.put(item, Math.toIntExact(demand.protectedInput()));
        });
        return new SettlementFoodPurchases.Advice(limits, protection);
    }
}
