package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Commercial selection uses actual declared quotes and existing make-or-buy
 * calculation. Route exploration keeps its cursor across asynchronous waits. */
final class FrontierV3OwnedTradePlanning {
    record Seller(TradeOwnerState trade, ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources) { public Seller { sources = Map.copyOf(sources); } }
    record Input(FrontierWorldState geometry, TradeOwnerState buyer, ResidentAuthorityState authority, ActorActuationFacts body,
            ResourceStockState destination, Map<SubjectId, ResourceStockGenesis.Source> stores, FinanceOwnerState finance,
            FrontierV3OwnedManufacturing.Input manufacturing, List<Seller> sellers, long tick) { public Input { stores = Map.copyOf(stores); sellers = List.copyOf(sellers); } }
    private record Candidate(Seller seller, GoodsParticipantPolicy.Intent ask, GoodsParticipantPolicy.Intent bid) { }
    private record Step(Optional<TradeJob> job) { }
    private record SelectedPath(ShipmentEndpoint pickup, ShipmentEndpoint receiving) { }
    private final class Planning {
        Input input; volatile Input latestInput;
        final List<Candidate> candidates;
        final SubjectId id, claim, cargo;
        final ResidentAuthorityChange.Acquire admission;
        final PedestrianPreparationWaitIndex.Key key;
        volatile FrontierWorldState geometry, latest;
        KnownPedestrianRouteKnowledge knowledge;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        int candidate, sourceIndex, sourceContact, destinationIndex, destinationContact;
        List<ResourceStockGenesis.Source> sources, destinations;
        List<SurfaceAnchor> sourcePoints, destinationPoints;
        FungibleResourceCustodySupport.LotSelection portion;
        ShipmentEndpoint pickup;
        SelectedPath selectedPath;
        long outward;
        boolean waiting, complete;
        long retryAt;
        String lastRefusal = "NONE", routeReason = "NONE";
        Map<String, Object> valuation = Map.of();
        volatile Map<String, Object> observed = Map.of("gate", "CREATED");
        Planning(Input input, Candidate choice, int ordinal) {
            this.input = input; latestInput = input; geometry = input.geometry(); latest = geometry;
            long sequence = input.buyer().sequence() + 1;
            id = new SubjectId("trade:" + input.buyer().owner().subject().value().replace(':', '-') + "-" + sequence);
            claim = new SubjectId("claim:" + id.value().replace(':', '-')); cargo = new SubjectId("custody:" + id.value().replace(':', '-'));
            long next = input.authority().acceptedSequences().getOrDefault(input.buyer().owner(), 0L) + 1;
            admission = new ResidentAuthorityChange.Acquire(input.authority().owner(), new OwnerOperationId(input.buyer().owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, next), input.authority().generation(),
                    Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.TRADE_TRANSPORT, id, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.TRADE_TRANSPORT).interruption()),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            candidates = List.of(choice);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.buyer().owner().subject()),
                    new CommandId("executor:trade-plan/" + id.value().replace(':', '/') + "/candidate-" + ordinal));
        }
        Optional<Step> advance() {
            var budget = PreparationSliceBudget.bounded(128);
            while (budget.tryAcquire()) {
                var result = one();
                if (result.isPresent()) PedestrianRoutePlanning.retireCompletedReadPhase();
                var progress = new HashMap<String, Object>(Map.of("gate", result.isEmpty() ? "WAITING_ROUTE" : candidate >= candidates.size() ? "EXHAUSTED" : pickup == null ? "SELECTING_SOURCE" : "SELECTING_RECEIVER",
                        "candidates", candidates.size(), "candidate", candidate, "source", sourceIndex, "sourceContact", sourceContact, "receiver", destinationIndex, "receiverContact", destinationContact, "lastRefusal", lastRefusal));
                progress.put("lastValuation", valuation); progress.put("routeReason", routeReason);
                if (candidate < candidates.size()) {
                    var choice = candidates.get(candidate);
                    progress.put("seller", choice.seller().trade().owner().subject().value()); progress.put("item", choice.ask().itemKind());
                }
                observed = Map.copyOf(progress);
                if (result.isEmpty() || result.orElseThrow().job().isPresent() || candidate >= candidates.size()) return result;
            }
            return Optional.of(new Step(Optional.empty()));
        }
        Optional<Step> one() {
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (candidate >= candidates.size()) return Optional.of(new Step(Optional.empty()));
            if (selectedPath != null) return refreshSelected();
            var choice = candidates.get(candidate);
            var rules = geometry.bootstrap().ruleset(); var buyer = input.buyer(); var seller = choice.seller();
            var pocket = ActorConsumables.freePocket(input.destination().resources(), admission.target().subject()).orElse(null);
            if (pocket == null) { next(); return empty(); }
            if (sources == null) {
                sources = seller.sources().values().stream().filter(value -> ResourceStorageSelection.permitsWithdrawal(value.container(), seller.trade().owner().subject(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                        .filter(value -> affordableSource(choice, value))
                        .sorted(Comparator.comparing(value -> value.container().id())).toList();
                destinations = input.stores().values().stream().filter(value -> ResourceStorageSelection.permits(value.container(), buyer.owner().subject(), choice.ask().itemKind(), Set.of(ResourceStorageRole.WAREHOUSE,
                        ResourceStorageRole.LOCAL_BUFFER)))
                        .sorted(Comparator.comparing(value -> value.container().id())).toList();
            }
            // A quote without actual available merchandise is not a route request.
            // Current stock and the retained portion are still checked at admission.
            if (sources.isEmpty() || destinations.isEmpty()) { next(); return empty(); }
            ensureKnowledge();
            if (pickup == null) {
                if (sourceIndex >= sources.size()) { next(); return empty(); } var source = sources.get(sourceIndex);
                if (sourcePoints == null) sourcePoints = StorageInteractionStations.potential(source.surface().position());
                if (sourceContact >= sourcePoints.size()) { sourceIndex++; sourceContact = 0; sourcePoints = null; portion = null; return empty(); }
                if (portion == null) {
                    var ledger = seller.stock().resources();
                    var account = FungibleResourceCustodySupport.accountsAt(ledger, source.container().storage().orElseThrow().endpoint().custody()).stream()
                            .max(Comparator.comparingInt(value -> ledger.unclaimedQuantity(value.id(), seller.trade().owner().subject(), choice.ask().itemKind()))).orElse(null);
                    int quantity = account == null ? 0 : Math.min(64, Math.min(Math.min(choice.ask().quantity(), choice.bid().quantity()), ledger.unclaimedQuantity(account.id(), seller.trade().owner().subject(), choice.ask().itemKind())));
                    if (quantity < 1) { sourceContact = sourcePoints.size(); return empty(); }
                    portion = FungibleResourceCustodySupport.selectAtAccount(ledger, account.id(), seller.trade().owner().subject(), choice.ask().itemKind(), quantity).orElse(null);
                    if (portion == null) { sourceContact = sourcePoints.size(); return empty(); }
                }
                var point = sourcePoints.get(sourceContact);
                if (!supported(point)) { sourceContact++; return empty(); }
                // Even the optimistic return journey must fit the published price.
                // Reject before requesting a detailed remote path; passing this
                // bound still requires all ordinary route and funding checks below.
                var life = rules.residentLife(); var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
                var foodPrice = rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream().filter(value -> value.itemKind().equals(food.itemKind())).findFirst().orElseThrow().minimumSellPrice();
                double pace = ResidentWalkingPace.read(rules, input.authority().profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick();
                var minimumCost = GoodsTransportValuation.estimate(life, food, foodPrice,
                        GoodsTransportValuation.minimumReturnTicks(input.body().location().supportingSurface(), point, pace), 1);
                int maximumQuantity = portion.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
                if (choice.ask().limit().plus(minimumCost.unitCharge(choice.ask().limit(), choice.ask().limit().multiply(maximumQuantity))).compareTo(choice.bid().limit()) > 0) {
                    lastRefusal = "MINIMUM_RETURN_PRICE_LIMIT"; sourceContact++; return empty();
                }
                try { outward = knowledge.plannedItinerary(input.body().location().supportingSurface(), point).edges(); }
                catch (KnownPedestrianNavigation.RouteUnavailable pending) { routeReason = pending.status() + ":" + Objects.toString(pending.getMessage(), ""); if (pending.awaitable()) return Optional.empty(); sourceContact++; return empty(); }
                routeReason = "FOUND";
                pickup = source.container().storage().orElseThrow().endpoint().withStation(point); return empty();
            }
            if (destinationIndex >= destinations.size()) {
                sourceContact++; pickup = null; destinationIndex = 0; destinationContact = 0; destinationPoints = null; return empty();
            }
            var destination = destinations.get(destinationIndex);
            if (destinationPoints == null) destinationPoints = StorageInteractionStations.potential(destination.surface().position());
            if (destinationContact >= destinationPoints.size()) { destinationIndex++; destinationContact = 0; destinationPoints = null; return empty(); }
            var point = destinationPoints.get(destinationContact);
            if (!supported(point)) { destinationContact++; return empty(); }
            selectedPath = new SelectedPath(pickup, destination.container().storage().orElseThrow().endpoint().withStation(point));
            return refreshSelected();
        }
        private void ensureKnowledge() {
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, input.buyer().owner().subject(), input.body().location().supportingSurface()));
                sources.forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value.container().storage().orElseThrow().endpoint())));
                destinations.forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value.container().storage().orElseThrow().endpoint())));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.authority().profile().orElseThrow(), input.body(), passages);
            }
        }
        /** Keep technical route progress across quote renewal; the commercial
         * proposal itself uses current stock, prices, labour and money. */
        private Optional<Step> refreshSelected() {
            input = latestInput;
            var prior = candidates.getFirst();
            var choice = choices(input).stream().filter(value -> sameOption(prior, value)).findFirst().orElse(null);
            if (choice == null || input.buyer().quoteExpires() <= input.tick()) { next(); return empty(); }
            var buyer = input.buyer(); var seller = choice.seller(); var rules = geometry.bootstrap().ruleset();
            var source = seller.sources().get(selectedPath.pickup().containerId());
            var destination = input.stores().get(selectedPath.receiving().containerId());
            var roles = Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER);
            if (source == null || destination == null
                    || !ResourceStorageSelection.permitsWithdrawal(source.container(), seller.trade().owner().subject(), roles)
                    || !ResourceStorageSelection.permits(destination.container(), buyer.owner().subject(), choice.ask().itemKind(), roles)
                    || !source.container().storage().orElseThrow().endpoint().withStation(selectedPath.pickup().station()).equals(selectedPath.pickup())
                    || !destination.container().storage().orElseThrow().endpoint().withStation(selectedPath.receiving().station()).equals(selectedPath.receiving())) {
                next(); return empty();
            }
            ensureKnowledge();
            pickup = selectedPath.pickup(); var point = selectedPath.receiving().station();
            if (!supported(pickup.station()) || !supported(point)) { selectedPath = null; destinationContact++; return empty(); }
            var pocket = ActorConsumables.freePocket(input.destination().resources(), admission.target().subject()).orElse(null);
            var ledger = seller.stock().resources();
            var account = FungibleResourceCustodySupport.accountsAt(ledger, pickup.custody()).stream()
                    .max(Comparator.comparingInt(value -> ledger.unclaimedQuantity(value.id(), seller.trade().owner().subject(), choice.ask().itemKind()))).orElse(null);
            int available = account == null ? 0 : Math.min(64, Math.min(Math.min(choice.ask().quantity(), choice.bid().quantity()),
                    ledger.unclaimedQuantity(account.id(), seller.trade().owner().subject(), choice.ask().itemKind())));
            if (pocket == null || available < 1) { next(); return empty(); }
            portion = FungibleResourceCustodySupport.selectAtAccount(ledger, account.id(), seller.trade().owner().subject(), choice.ask().itemKind(), available).orElseThrow();
            long homeward, returning;
            try { outward = knowledge.plannedItinerary(input.body().location().supportingSurface(), pickup.station()).edges(); }
            catch (KnownPedestrianNavigation.RouteUnavailable pending) {
                routeReason = pending.status() + ":" + Objects.toString(pending.getMessage(), "");
                if (pending.awaitable()) return Optional.empty();
                selectedPath = null; sourceContact++; pickup = null; destinationIndex = 0; destinationContact = 0; destinationPoints = null; return empty();
            }
            try {
                homeward = knowledge.plannedItinerary(pickup.station(), point).edges();
                returning = knowledge.plannedItinerary(point, input.body().location().supportingSurface()).edges();
            } catch (KnownPedestrianNavigation.RouteUnavailable pending) {
                routeReason = pending.status() + ":" + Objects.toString(pending.getMessage(), "");
                if (pending.awaitable()) return Optional.empty();
                selectedPath = null; destinationContact++; return empty();
            }
            routeReason = "FOUND";
            var sourcing = rules.goodsTrade().supplyPlanning().sourcing().orElseThrow();
            double pace = ResidentWalkingPace.read(rules, input.authority().profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick();
            long deliveryTicks = Math.max(1, (long) Math.ceil((outward + homeward) / pace));
            long duration = Math.max(1, (long) Math.ceil((outward + homeward + returning) / pace));
            var life = rules.residentLife(); var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
            var foodPrice = rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream().filter(value -> value.itemKind().equals(food.itemKind())).findFirst().orElseThrow().minimumSellPrice();
            var expense = GoodsTransportValuation.estimate(life, food, foodPrice, duration, 1);
            long tripCost = Math.addExact(expense.resourceExpense().raw(), Math.multiplyExact(expense.workerTicks(), sourcing.labourValuePerTick()));
            int quantity = portion.lotQuantities().values().stream().mapToInt(Integer::intValue).sum();
            valuation = Map.of("quantity", quantity, "askRaw", choice.ask().limit().raw(), "bidRaw", choice.bid().limit().raw(), "resourceExpenseRaw", expense.resourceExpense().raw(),
                    "economicTripCostRaw", tripCost, "outwardBlocks", outward, "homewardBlocks", homeward, "returnBlocks", returning, "journeyTicks", duration);
            // The existing commercial limit includes provisions. Labour is an
            // opportunity cost for make-or-buy below, never another price charge.
            if (choice.ask().limit().plus(expense.unitCharge(choice.ask().limit(), choice.ask().limit().multiply(quantity))).compareTo(choice.bid().limit()) > 0) {
                lastRefusal = "BUYER_DELIVERED_PRICE_LIMIT"; selectedPath = null; destinationContact++; return empty();
            }
            var offer = new SourcingMarket.Offer(id.value(), choice.ask().itemKind(), quantity, choice.ask().limit().raw(), choice.ask().limit().raw(), deliveryTicks, tripCost);
            var plan = input.manufacturing().calculate(new SourcingMarket(input.finance().ledger().availableToReserve(buyer.owner().subject()).raw(), sourcing.switchingSavingsPermille(), Map.of(), List.of(offer)));
            long purchased = plan.supply().preferredPurchaseQuantities().getOrDefault(choice.ask().itemKind(), 0L);
            if (purchased < 1) { lastRefusal = "MAKE_OR_BUY_NO_FUNDED_PURCHASE"; selectedPath = null; destinationContact++; return empty(); }
            quantity = Math.toIntExact(Math.min(quantity, purchased));
            if (choice.ask().limit().plus(expense.unitCharge(choice.ask().limit(), choice.ask().limit().multiply(quantity))).compareTo(choice.bid().limit()) > 0) {
                lastRefusal = "BUYER_DELIVERED_PRICE_LIMIT_AFTER_FUNDING"; selectedPath = null; destinationContact++; return empty();
            }
            portion = FungibleResourceCustodySupport.selectAtAccount(seller.stock().resources(), portion.accountId(), seller.trade().owner().subject(), choice.ask().itemKind(), quantity).orElseThrow();
            var deal = new TradeAgreement(id, buyer.owner(), buyer.participant().party(), seller.trade().owner(), seller.trade().participant().party(), choice.ask().itemKind(), quantity, choice.ask().limit(), new FixedScalar(tripCost),
                    buyer.sequence() + 1, input.tick(), Math.min(buyer.quoteExpires(), seller.trade().quoteExpires()));
            var split = new HashMap<SubjectId, SubjectId>(); int index = 0; for (var lot : portion.lotQuantities().keySet().stream().sorted().toList()) split.put(lot, new SubjectId("lot:" + id.value().replace(':', '-') + "-" + index++));
            var claimValue = new ClaimAllocation(claim, id, seller.trade().owner().subject(), deal.item(), quantity, portion.lotQuantities(), ClaimPurpose.GOODS_TRADE);
            var permit = new ResourceCargoPermit(id, seller.stock().owner(), input.destination().owner(), new ResidentAuthorityState.Grant(admission, admission.successor()), portion.accountId(), cargo,
                    claimValue, pickup, destination.container().storage().orElseThrow().endpoint().withStation(point), split);
            var take = new ActorContainerItemOrder(id, admission.target().subject(), ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(portion.accountId(), pickup.custody(), cargo, new ResourceCustody.Actor(admission.target().subject()), Optional.of(claim), deal.item(), portion.lotQuantities()),
                    pickup.pickupPort(), pickup.station(), pocket, 1, 1);
            return Optional.of(new Step(Optional.of(new TradeJob(deal, admission, permit, take, Optional.empty(), input.body().location().supportingSurface(), TradeJob.Phase.ADMITTING, Optional.empty(), false, buyer.sequence() + 1, 1))));
        }
        private boolean affordableSource(Candidate choice, ResourceStockGenesis.Source source) {
            var seller = choice.seller(); var ledger = seller.stock().resources();
            int available = FungibleResourceCustodySupport.accountsAt(ledger, source.container().storage().orElseThrow().endpoint().custody()).stream()
                    .mapToInt(account -> ledger.unclaimedQuantity(account.id(), seller.trade().owner().subject(), choice.ask().itemKind())).max().orElse(0);
            int quantity = Math.min(64, Math.min(available, Math.min(choice.ask().quantity(), choice.bid().quantity())));
            if (quantity < 1) return false;
            var rules = input.geometry().bootstrap().ruleset(); var life = rules.residentLife();
            var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
            var foodPrice = rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                    .filter(value -> value.itemKind().equals(food.itemKind())).findFirst().orElseThrow().minimumSellPrice();
            double pace = ResidentWalkingPace.read(rules, input.authority().profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick();
            long duration = GoodsTransportValuation.minimumReturnTicks(input.body().location().supportingSurface(),
                    StorageInteractionStations.potential(source.surface().position()), pace);
            var minimum = GoodsTransportValuation.estimate(life, food, foodPrice, duration, 1);
            var freight = minimum.unitCharge(choice.ask().limit(), choice.ask().limit().multiply(quantity));
            valuation = Map.of("phase", "SOURCE_LOWER_BOUND", "item", choice.ask().itemKind(), "quantity", quantity,
                    "askUnit", choice.ask().limit().raw(), "bidUnit", choice.bid().limit().raw(), "minimumReturnTicks", duration,
                    "minimumFoodExpense", minimum.resourceExpense().raw(), "minimumFreightUnit", freight.raw());
            boolean affordable = choice.ask().limit().plus(freight).compareTo(choice.bid().limit()) <= 0;
            if (!affordable) lastRefusal = "SOURCE_MINIMUM_RETURN_PRICE_LIMIT";
            return affordable;
        }
        private Optional<Step> empty() { return Optional.of(new Step(Optional.empty())); }
        private boolean supported(SurfaceAnchor point) { return knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point); }
        private void next() { candidate++; sourceIndex = 0; sourceContact = 0; destinationIndex = 0; destinationContact = 0; sourcePoints = null; destinationPoints = null; sources = null; destinations = null; portion = null; pickup = null; selectedPath = null;
                knowledge = null; }
    }
    private static List<Candidate> choices(Input input) {
        if (input.buyer().quoteExpires() <= input.tick()) return List.of();
        var values = new ArrayList<Candidate>();
        for (var seller : input.sellers()) if (seller.trade().quoteExpires() > input.tick() && input.buyer().participant().knows(seller.trade().participant().party(), seller.trade().owner().subject()))
            for (var ask : seller.trade().intents()) if (ask.side() == GoodsTradeOrder.Side.SELL)
                for (var bid : input.buyer().intents()) if (bid.side() == GoodsTradeOrder.Side.BUY && bid.itemKind().equals(ask.itemKind()) && bid.limit().compareTo(ask.limit()) >= 0)
                    values.add(new Candidate(seller, ask, bid));
        return values.stream().sorted(Comparator.comparing((Candidate value) -> value.ask().limit())
                .thenComparing(value -> value.seller().trade().owner().subject()).thenComparing(value -> value.ask().itemKind())).toList();
    }
    private final Runnable ready;
    private List<Planning> tasks = List.of();
    private Planning task;
    private Input basis;
    private int nextTask;
    private long retryAfter;
    private int nextOrdinal;
    private Map<String, Object> lastObservation = Map.of("gate", "NOT_STARTED");
    FrontierV3OwnedTradePlanning(Runnable ready) { this.ready = ready; }
    Optional<TradeJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (!tasks.isEmpty()) {
            var prior = basis;
            if (prior.authority().generation() != input.authority().generation()
                    || !prior.authority().profile().equals(input.authority().profile()) || !prior.authority().pending().equals(input.authority().pending())
                    || !prior.body().location().supportingSurface().equals(input.body().location().supportingSurface()) || prior.geometry().bootstrap() != input.geometry().bootstrap()
                    || prior.buyer().sequence() != input.buyer().sequence() || input.buyer().quoteExpires() <= tick) clear();
        }
        if (tasks.isEmpty()) {
            if (tick < retryAfter) return Optional.empty();
            var choices = choices(input); var preparing = new ArrayList<Planning>();
            for (var choice : choices) preparing.add(new Planning(input, choice, nextOrdinal++));
            tasks = List.copyOf(preparing); basis = input; nextTask = 0;
            if (tasks.isEmpty()) { retryAfter = tick + retryInterval(input); return Optional.empty(); }
        }
        var currentOptions = reconcile(input);
        if (tasks.isEmpty()) return Optional.empty();
        for (int inspected = 0; inspected < Math.min(8, tasks.size()); inspected++) {
            var chosen = tasks.get(nextTask); nextTask = (nextTask + 1) % tasks.size();
            if (chosen.complete) {
                if (tick < chosen.retryAt) continue;
                var previous = chosen.candidates.getFirst();
                var fresh = currentOptions.stream().filter(choice -> choice.seller().trade().owner().equals(previous.seller().trade().owner())
                        && choice.ask().itemKind().equals(previous.ask().itemKind())).findFirst();
                if (fresh.isEmpty()) { chosen.retryAt = tick + retryInterval(input); continue; }
                var replacement = new Planning(input, fresh.orElseThrow(), nextOrdinal++);
                var updated = new ArrayList<>(tasks); updated.set(tasks.indexOf(chosen), replacement); tasks = List.copyOf(updated);
                chosen = replacement;
            }
            var cursor = chosen;
            task = cursor; if (cursor.future == null) { cursor.latest = input.geometry(); cursor.latestInput = input; }
            if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key)
                    && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)) continue;
            cursor.waiting = false;
            if (cursor.future != null) {
                if (!cursor.future.isDone()) continue;
                var result = cursor.future.join(); cursor.future = null;
                if (result.observation().result().isPresent()) {
                    var offered = result.observation().result().orElseThrow().job();
                    var selected = offered.filter(value -> value.agreement().expiresAt() > tick);
                    if (selected.isPresent()) { clear(); return selected; }
                    if (offered.isPresent() || cursor.candidate >= cursor.candidates.size()) {
                        cursor.complete = true; cursor.retryAt = tick + retryInterval(input); FrontierV3ResidentNavigation.releaseNative(cursor.key); continue;
                    }
                    FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                } else {
                    cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, result, ready); continue;
                }
            }
            var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
            var admitted = environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
                var result = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance)));
                return result.observation().result().isPresent() || !result.observation().requests().isEmpty() ? Optional.of(result) : Optional.empty();
            });
            if (admitted.isPresent()) {
                cursor.future = admitted.orElseThrow(); cursor.future.whenComplete((ignored, failure) -> ready.run()); return Optional.empty();
            }
        }
        if (tasks.stream().allMatch(cursor -> cursor.complete)) { clear(); retryAfter = tick + retryInterval(input); }
        return Optional.empty();
    }
    private static boolean sameOption(Candidate left, Candidate right) {
        return left.seller().trade().owner().equals(right.seller().trade().owner()) && left.ask().itemKind().equals(right.ask().itemKind());
    }
    /** A new quote may add/remove opportunities without retiring unrelated paths. */
    List<Candidate> reconcile(Input input) {
        var current = choices(input); var options = new ArrayList<>(current); var retained = new ArrayList<Planning>();
        for (var cursor : tasks) {
            var fresh = options.stream().filter(value -> sameOption(cursor.candidates.getFirst(), value)).findFirst();
            if (fresh.isPresent()) { retained.add(cursor); options.remove(fresh.orElseThrow()); }
            else {
                if (cursor.future != null) cursor.future.cancel(false);
                FrontierV3ResidentNavigation.releaseNative(cursor.key);
            }
        }
        for (var choice : options) retained.add(new Planning(input, choice, nextOrdinal++));
        tasks = List.copyOf(retained); if (task != null && !tasks.contains(task)) task = null;
        nextTask = tasks.isEmpty() ? 0 : nextTask % tasks.size();
        return current;
    }
    private static long retryInterval(Input input) { return Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()); }
    Map<String, Object> observation() {
        var current = task; var result = new HashMap<String, Object>(current == null ? lastObservation : current.observed);
        if (current != null) result.put("routeWait", FrontierV3ResidentNavigation.diagnostic(current.key));
        result.put("candidates", tasks.size()); result.put("candidate", current == null ? 0 : tasks.indexOf(current));
        result.put("waitingCandidates", tasks.stream().filter(cursor -> cursor.waiting).count());
        result.put("completedCandidates", tasks.stream().filter(cursor -> cursor.complete).count());
        result.put("retained", current != null); result.put("waiting", current != null && current.waiting); result.put("preparationPending", current != null && current.future != null && !current.future.isDone()); return Map.copyOf(result);
    }
    void clear() {
        if (task != null) lastObservation = task.observed;
        for (var cursor : tasks) {
            if (cursor.future != null) cursor.future.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(cursor.key);
        }
        tasks = List.of(); task = null; basis = null; nextTask = 0; nextOrdinal = 0;
    }
}
