package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Seller-owned warehouse preparation, not sale consent or incoming supply.
 * A current bid can justify one local load; ordinary logistics retains every
 * custody, worker, capacity and allocation check. No transport permit moves. */
final class FrontierV3OwnedExportStaging {
    private static final Set<ResourceStorageRole> STORES = Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER);
    record Input(FrontierWorldState geometry, TradeOwnerState seller, ResourceStockState stock,
            FinanceOwnerState finance, List<TradeOwnerState> peers, Map<SubjectId, ResourceStockGenesis.Source> stores,
            List<ExactEquipmentState> equipment, List<LogisticsJob> jobs, SurfaceAnchor packHome, long tick,
            Optional<GoodsProductionPricing.Assessment> valuation) {
        Input { peers = List.copyOf(peers); stores = Map.copyOf(stores); equipment = List.copyOf(equipment); jobs = List.copyOf(jobs); }
    }
    record Result(Optional<Plan> plan) { }
    record Opportunity(String item, int quantity, long marginPerItem, long expires) { }
    private record Contacts(FrontierWorldState geometry, WorldBounds area, List<SurfaceAnchor> human, List<SurfaceAnchor> pack) { }
    record Plan(String item, ShipmentEndpoint pickup, ShipmentEndpoint receiving, int quantity, long handlingTicks, long expires) {
        SubjectId id(CanonicalOwnerId owner) {
            var name = owner.subject().value() + "/" + pickup.containerId().value() + "/" + item;
            return new SubjectId("delivery:export-staging-" + UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)));
        }
        Optional<CargoDeliveryNeed> current(Input input) {
            var opportunity = opportunities(input).stream().filter(value -> value.item().equals(item)).findFirst().orElse(null);
            if (opportunity == null || input.tick() >= expires || handlingTicks >= opportunity.expires() - input.tick()) return Optional.empty();
            var from = input.stores().get(pickup.containerId()); var to = input.stores().get(receiving.containerId());
            if (from == null || to == null || !ResourceStorageSelection.permitsWithdrawal(from.container(), input.seller().owner().subject(), STORES)
                    || !ResourceStorageSelection.permits(to.container(), input.seller().owner().subject(), item, STORES)) return Optional.empty();
            int available = quantityAt(input, pickup, item);
            int ready = quantityAt(input, receiving, item);
            var id = id(input.seller().owner());
            // One admitted local trip already owns this preparation. Its retained
            // manifest must finish even if the bid later disappears.
            if (input.jobs().stream().anyMatch(job -> job.requester().equals(input.seller().owner()) && job.request().equals(id))) return Optional.empty();
            int count = Math.min(quantity, Math.min(available, Math.max(0, opportunity.quantity() - ready)));
            count = Math.min(count, room(input, receiving, item));
            if (count == 0 || !worthwhile(input, opportunity, count, handlingTicks)) return Optional.empty();
            return Optional.of(new CargoDeliveryNeed(input.seller().owner(), id,
                    new CargoDeliveryNeed.Relocate(pickup, receiving), new CargoDeliveryNeed.Material(item, count)));
        }
    }
    static List<Opportunity> opportunities(Input input) {
        if (input.seller().quoteExpires() <= input.tick()) return List.of();
        var result = new ArrayList<Opportunity>();
        for (var ask : input.seller().intents()) {
            if (ask.side() != GoodsTradeOrder.Side.SELL || ask.quantity() < 1 || ask.limit().raw() < 1) continue;
            long free = input.stock().allocations().available(ask.itemKind(), Optional.empty());
            int limit = (int) Math.min(64L, Math.min(ask.quantity(), free));
            if (limit < 1) continue;
            Opportunity best = null;
            for (var peer : input.peers()) {
                if (peer.owner().equals(input.seller().owner()) || peer.quoteExpires() <= input.tick()) continue;
                long cash = input.finance().ledger().availableToReserve(peer.owner().subject()).raw();
                for (var bid : peer.intents()) {
                    if (bid.side() != GoodsTradeOrder.Side.BUY || !bid.itemKind().equals(ask.itemKind()) || bid.limit().raw() <= ask.limit().raw()) continue;
                    int count = (int) Math.min(limit, Math.min(bid.quantity(), cash / ask.limit().raw()));
                    if (count == 0) continue;
                    var next = new Opportunity(ask.itemKind(), count, bid.limit().raw() - ask.limit().raw(), Math.min(peer.quoteExpires(), input.seller().quoteExpires()));
                    if (best == null || next.marginPerItem() * next.quantity() > best.marginPerItem() * best.quantity()) best = next;
                }
            }
            if (best != null) result.add(best);
        }
        return result.stream().sorted(Comparator.comparingLong((Opportunity value) -> value.marginPerItem() * value.quantity()).reversed()
                .thenComparing(Opportunity::item)).toList();
    }
    private static int quantityAt(Input input, ShipmentEndpoint endpoint, String item) {
        long count = FungibleResourceCustodySupport.accountsAt(input.stock().resources(), endpoint.custody()).stream()
                .mapToLong(account -> input.stock().resources().unclaimedQuantity(account.id(), input.seller().owner().subject(), item)).sum();
        return (int) Math.min(64, Math.min(count, input.stock().allocations().pickupLimit(endpoint.custody(), item, Optional.empty())));
    }
    private static int room(Input input, ShipmentEndpoint endpoint, String item) {
        var source = input.stock().sources().containers().get(endpoint.containerId());
        var installed = input.stores().get(endpoint.containerId());
        if (source == null || !source.available() || installed == null) return 0;
        // HOT advice may be optimistic; the existing native logistics admission
        // supplies the actual capacity proof. Known detached fullness is final.
        if (!source.permitsCold()) return Integer.MAX_VALUE;
        var occupied = new HashSet<Integer>();
        for (var equipment : input.equipment()) if (!equipment.retired()
                && equipment.lastItem().custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(endpoint.containerId())) occupied.add(slot.slot());
        var publisher = new CanonicalOwnerId(source.owner().world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, source.owner().subject());
        return new ColdContainerCapacity(publisher, source, installed.container().compartmentLayout(), occupied)
                .remaining(input.stock().resources(), (ResourceCustody.Container) endpoint.custody(), item);
    }
    private static boolean worthwhile(Input input, Opportunity opportunity, int quantity, long ticks) {
        var rules = input.geometry().bootstrap().ruleset(); var life = rules.residentLife();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        var commodity = rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                .filter(value -> value.itemKind().equals(food.itemKind())).findFirst().orElseThrow();
        var replacement = GoodsTransportValuation.replacement(input.seller().participant(), commodity, input.valuation());
        var expense = GoodsTransportValuation.estimate(life, food, replacement, input.tick(), ticks, 1);
        long cost = Math.addExact(expense.resourceExpense().raw(), Math.multiplyExact(expense.workerTicks(),
                rules.goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick()));
        return Math.multiplyExact(opportunity.marginPerItem(), quantity) > cost;
    }
    /** Single warehouse study per seller; other trade and production visits
     * remain independent. Its algorithm cursors survive every CPU/route wait. */
    static final class Task {
        Input input; volatile Input latestInput;
        final Opportunity opportunity; final PedestrianPreparationWaitIndex.Key key;
        final List<ResourceStockGenesis.Source> stores;
        final Map<SubjectId, Contacts> cache;
        final Map<SurfaceAnchor, ShipmentEndpoint> targets = new LinkedHashMap<>();
        final List<ResourceStockGenesis.Source> origins = new ArrayList<>();
        final List<KnownPedestrianRouteKnowledge.SettlementPassage> passages = new ArrayList<>();
        KnownPedestrianRouteKnowledge human, pack;
        FrontierWorldState knowledgeGeometry;
        List<SurfaceAnchor> goalWindow = List.of();
        int stage, index, point, sourceIndex;
        ResourceStockGenesis.Source building;
        List<SurfaceAnchor> potential;
        final List<SurfaceAnchor> humanPoints = new ArrayList<>(), packPoints = new ArrayList<>();
        ShipmentEndpoint receiving, pickup;
        SurfaceAnchor dock, contact;
        long outward, returning;
        boolean waiting;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        Task(Input input, Opportunity opportunity, Map<SubjectId, Contacts> cache) {
            this.input = input; latestInput = input; this.opportunity = opportunity; this.cache = new HashMap<>(cache);
            stores = input.stores().values().stream().filter(value -> ResourceStorageSelection.permitsWithdrawal(value.container(),
                    input.seller().owner().subject(), STORES) || ResourceStorageSelection.permits(value.container(),
                    input.seller().owner().subject(), opportunity.item(), STORES)).sorted(Comparator.comparing(value -> value.container().id())).toList();
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.seller().owner().subject()),
                    new CommandId("executor:export-staging/" + input.seller().owner().subject().value().replace(':', '/') + "/" + opportunity.item().replace(':', '/')));
        }
        Optional<Result> advance() {
            input = latestInput;
            if (stage > 0) knowledge();
            var budget = PreparationSliceBudget.bounded(128);
            while (budget.tryAcquire()) {
                if (stage == 0) {
                    if (index < stores.size()) { passages.addAll(ShipmentEndpointComposition.passages(input.geometry(), stores.get(index++).container().storage().orElseThrow().endpoint())); continue; }
                    passages.addAll(PedestrianLocalDeparture.interiorPassages(input.geometry(), input.seller().owner().subject(), input.packHome()));
                    knowledge();
                    stage = 1; index = 0;
                } else if (stage == 1) {
                    if (index == stores.size()) {
                        if (targets.isEmpty() || origins.isEmpty()) return Optional.of(new Result(Optional.empty()));
                        stage = 2; continue;
                    }
                    var source = stores.get(index); var endpoint = source.container().storage().orElseThrow().endpoint();
                    var cached = cache.get(source.container().id());
                    if (cached != null && KnownPedestrianRouteKnowledge.sameGeometryInputs(cached.geometry(), input.geometry(), cached.area())) {
                        accept(source, cached); index++; continue;
                    }
                    if (building == null) {
                        building = source; potential = StorageInteractionStations.potential(source.surface().position(), endpoint.station());
                        point = 0; humanPoints.clear(); packPoints.clear();
                    }
                    if (point < potential.size()) {
                        var p = potential.get(point++);
                        if (human.surfacesAt(p.x(), p.z()).contains(p) && human.clearStation(p)) humanPoints.add(p);
                        if (pack.surfacesAt(p.x(), p.z()).contains(p) && pack.clearStation(p)) packPoints.add(p);
                        continue;
                    }
                    var p = source.surface().position();
                    var facts = new Contacts(input.geometry(), new WorldBounds(p.x()-6, p.z()-6, 13, 13), List.copyOf(humanPoints), List.copyOf(packPoints));
                    cache.put(source.container().id(), facts); accept(source, facts); building = null; index++;
                } else if (stage == 2) {
                    if (targets.isEmpty()) return Optional.of(new Result(Optional.empty()));
                    var enough = targets.keySet().stream().filter(p -> quantityAt(input, targets.get(p), opportunity.item()) >= opportunity.quantity()).toList();
                    var goals = enough.isEmpty() ? List.copyOf(targets.keySet()) : enough;
                    goalWindow = goals.stream().sorted(Comparator.comparingLong((SurfaceAnchor p) -> p.support().manhattanDistance(input.packHome().support()))
                            .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y))
                            .limit(PedestrianRouteRequest.MAX_TARGETS).toList();
                    dock = route(pack, input.packHome(), goalWindow).destination(); receiving = targets.get(dock).withStation(dock); sourceIndex = 0; stage = 3;
                } else if (stage == 3) {
                    route(pack, dock, List.of(input.packHome()));
                    if (quantityAt(input, receiving, opportunity.item()) >= opportunity.quantity()) return Optional.of(new Result(Optional.empty()));
                    origins.sort(Comparator.comparingLong(value -> value.surface().position().manhattanDistance(dock.support())));
                    stage = 4;
                } else if (stage == 4) {
                    if (sourceIndex >= origins.size()) {
                        var rejected = receiving.containerId();
                        targets.entrySet().removeIf(entry -> entry.getValue().containerId().equals(rejected));
                        stage = 2; continue;
                    }
                    var source = origins.get(sourceIndex); var candidates = cache.get(source.container().id()).human();
                    if (source.container().id().equals(receiving.containerId())) { sourceIndex++; continue; }
                    var estimate = route(human, dock, candidates); contact = estimate.destination(); outward = estimate.estimatedEdges();
                    pickup = source.container().storage().orElseThrow().endpoint().withStation(contact); stage = 5;
                } else if (stage == 5) {
                    returning = route(human, contact, List.of(dock)).estimatedEdges();
                    stage = 6;
                } else {
                    // Re-read all proofs on one current immutable geometry. CPU
                    // yields never turn an old outbound path into a return proof.
                    route(pack, input.packHome(), List.of(dock));
                    route(pack, dock, List.of(input.packHome()));
                    outward = route(human, dock, List.of(contact)).estimatedEdges();
                    returning = route(human, contact, List.of(dock)).estimatedEdges();
                    long ticks = input.geometry().bootstrap().ruleset().expedition().plannedDuration(outward, returning);
                    var plan = new Plan(opportunity.item(), pickup, receiving, opportunity.quantity(), ticks, opportunity.expires());
                    if (plan.current(input).isPresent()) return Optional.of(new Result(Optional.of(plan)));
                    sourceIndex++; stage = 4;
                }
            }
            return Optional.empty();
        }
        private void knowledge() {
            if (knowledgeGeometry != null && KnownPedestrianRouteKnowledge.sameGeometryInputs(knowledgeGeometry, input.geometry())) return;
            var base = passages.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(input.geometry())
                    : KnownPedestrianRouteKnowledge.forJourney(input.geometry(), passages);
            human = base.forProfile(UnitNavigationProfile.VILLAGER);
            pack = base.forProfile(UnitNavigationProfile.enclosing(List.of(UnitNavigationProfile.VILLAGER, UnitNavigationProfile.DONKEY)));
            knowledgeGeometry = input.geometry();
        }
        private void accept(ResourceStockGenesis.Source source, Contacts contacts) {
            var endpoint = source.container().storage().orElseThrow().endpoint();
            if (!contacts.pack().isEmpty() && ResourceStorageSelection.permits(source.container(), input.seller().owner().subject(), opportunity.item(), STORES)
                    && room(input, endpoint, opportunity.item()) > 0)
                for (var p : contacts.pack()) targets.putIfAbsent(p, endpoint);
            if (!contacts.human().isEmpty() && ResourceStorageSelection.permitsWithdrawal(source.container(), input.seller().owner().subject(), STORES)
                    && quantityAt(input, endpoint, opportunity.item()) > 0) origins.add(source);
        }
        private PedestrianRouteEstimate route(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor start, List<SurfaceAnchor> goals) {
            try { return PedestrianRoutePlanning.forLocalTransferEstimate(() -> knowledge.estimateToAny(start, goals)); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.awaitable()) throw unavailable;
                if (stage == 2) { goalWindow.forEach(targets::remove); dock = null; }
                else if (knowledge == pack) { targets.remove(dock); stage = 2; dock = null; }
                else { sourceIndex++; stage = 4; }
                throw unavailable;
            }
        }
    }
    private final Runnable ready;
    private Task task;
    private Plan published;
    private List<CargoDeliveryNeed> demands = List.of();
    private Map<SubjectId, Contacts> contacts = Map.of();
    private long nextReview;
    private int nextItem;
    FrontierV3OwnedExportStaging(Runnable ready) { this.ready = ready; }
    List<CargoDeliveryNeed> demands(long tick) { return published != null && tick >= published.expires() ? List.of() : demands; }
    void advance(FrontierV3ResidentEnvironment environment, Supplier<Input> capture, long tick) {
        if (task != null && tick >= task.opportunity.expires()) {
            if (task.future != null) task.future.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(task.key); task = null;
        }
        if (task == null && tick < nextReview) return;
        if (task != null && task.future != null && !task.future.isDone()) return;
        if (task != null && task.waiting && !FrontierV3ResidentNavigation.nativeReady(task.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(task.input.geometry(), environment.geometry())) return;
        Input current = capture.get();
        demands = published == null ? List.of() : published.current(current).stream().toList();
        if (task == null) {
            var options = opportunities(current);
            if (options.isEmpty()) { nextReview = tick + retry(current); return; }
            task = new Task(current, options.get(Math.floorMod(nextItem++, options.size())), contacts);
        }
        var cursor = task; cursor.waiting = false;
        cursor.latestInput = current;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return;
            var step = cursor.future.join(); cursor.future = null;
            if (step.observation().result().isPresent()) {
                if (step.observation().result().orElseThrow().plan().isPresent()
                        && !KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.input.geometry(), current.geometry())) {
                    cursor.stage = 6; FrontierV3ResidentNavigation.retainNativeReads(cursor.key, step);
                } else {
                contacts = Map.copyOf(cursor.cache); published = step.observation().result().orElseThrow().plan().orElse(null);
                demands = published == null ? List.of() : published.current(current).stream().toList();
                FrontierV3ResidentNavigation.releaseNative(cursor.key); task = null; nextReview = tick + retry(current); return;
                }
            }
            FrontierV3ResidentNavigation.retainNativeReads(cursor.key, step);
            if (!step.observation().requests().isEmpty()) {
                cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, step, ready); return;
            }
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.BACKGROUND, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> {
                try { return cursor.advance(); }
                catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { return Optional.<Result>empty(); }
            })));
            return PedestrianRoutePlanning.completedStep(step);
        }).ifPresent(future -> { cursor.future = future; future.whenComplete((ignored, error) -> ready.run()); });
    }
    Map<String, Object> observation() {
        var result = new LinkedHashMap<String, Object>();
        result.put("phase", task == null ? "REVIEW" : task.stage);
        result.put("waitingRoute", task != null && task.waiting);
        result.put("cachedContainers", contacts.size());
        result.put("requests", demands.size());
        if (published != null) {
            result.put("item", published.item()); result.put("pickup", published.pickup().containerId().value());
            result.put("receiving", published.receiving().containerId().value()); result.put("handlingTicks", published.handlingTicks());
        }
        return Map.copyOf(result);
    }
    private static long retry(Input input) { return Math.max(1, input.geometry().bootstrap().ruleset().cadence().strategicReviewInterval()); }
}
