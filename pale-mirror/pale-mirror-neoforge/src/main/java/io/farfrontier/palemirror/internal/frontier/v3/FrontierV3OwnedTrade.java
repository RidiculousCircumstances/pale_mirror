package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.apache.pekko.actor.typed.ActorSystem;

/** Current-world trade adapter. Minecraft work uses the shared native cargo
 * executor; pure quote and make-or-buy/route preparation run in worker slices. */
final class FrontierV3OwnedTrade {
    record Seller(TradeOwnerState trade, ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources, Map<String, Integer> sourceCapacity,
            List<EconomicExportPlanning.SourceSale> exportOrders) {
        Seller { exportOrders = List.copyOf(exportOrders); sources = Map.copyOf(sources); sourceCapacity = Map.copyOf(sourceCapacity); }
    }
    static Map<String, Object> exchangeFacts(TradeExchangeIntent value) {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("phase", value.complete() ? "COMPLETE" : !value.settled() ? value.sale().isEmpty() ? "AWAITING_SALE" : "AWAITING_PAYMENT"
                : value.purchase().isEmpty() ? "AWAITING_PURCHASE" : "DELIVERY");
        facts.put("saleBuyer", value.saleBuyer().value()); facts.put("saleItem", value.saleItem()); facts.put("saleQuantity", value.saleQuantity());
        facts.put("purchaseSeller", value.purchaseSeller().value()); facts.put("purchaseItem", value.purchaseItem()); facts.put("purchaseQuantity", value.purchaseQuantity());
        facts.put("expectedPayment", value.expectedPayment()); facts.put("expectedArrival", value.expectedArrival()); facts.put("reviewBy", value.reviewBy());
        facts.put("sale", value.sale().map(SubjectId::value).orElse("")); facts.put("purchase", value.purchase().map(SubjectId::value).orElse(""));
        facts.put("received", value.received()); return facts;
    }
    private final FrontierV3PerformanceMetrics metrics;
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    FrontierV3OwnedTrade(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, ActorSystem<?> system, Runnable ready, FrontierV3PerformanceMetrics metrics) {
        this.metrics = Objects.requireNonNull(metrics);
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.actors = actors; this.system = system; this.ready = ready;
        homes = bindings.trades().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
    }
    SettlementManufacturing.Market market(SubjectId home, long tick) {
        try (var ignored = metrics.economicPhase(FrontierV3PerformanceMetrics.EconomicPhase.MARKET, home)) {
            return captureMarket(home, tick);
        }
    }
    private SettlementManufacturing.Market captureMarket(SubjectId home, long tick) {
        var policy = bootstrap.ruleset().goodsTrade().supplyPlanning().sourcing().orElseThrow();
        var finance = bindings.finance().state();
        long cash = finance.map(value -> value.ledger().availableToReserve(home).raw()).orElse(0L);
        long receivables = finance.flatMap(value -> bindings.trades().get(home).state()
                .map(trade -> trade.fundedReceivables(value).raw())).orElse(0L);
        var offers = new ArrayList<TradeMarketPricing.Offer>();
        var exports = new ArrayList<TradeMarketPricing.ProspectiveExport>();
        var qualifications = new HashMap<SettlementManufacturing.Market.QuoteKey, java.util.function.Supplier<SettlementManufacturing.Market.QuoteCapacity>>();
        long publicationBuilds = 0, publicationReuses = 0;
        for (var publisher : homes) {
            long buildsBefore = publisher.group.publicationBuilds(), reusesBefore = publisher.group.publicationReuses();
            var publication = publisher.group.productionPublications(tick);
            publicationBuilds += publisher.group.publicationBuilds() - buildsBefore;
            publicationReuses += publisher.group.publicationReuses() - reusesBefore;
            offers.addAll(publication.purchases()); exports.addAll(publication.exports());
            publication.qualifications().ifPresent(qualifications::putAll);
        }
        var revisions = homes.stream().map(value -> value.group.productionPriceRevision(home, tick)).toList();
        var prices = homes.stream().map(value -> value.group.pricing(tick)).toList();
        var prospective = homes.stream().map(value -> value.group.prospectiveExports(tick)).toList();
        var consumptions = FrontierV3OwnedManufacturing.activeConsumptions(bindings, home);
        var peers = FrontierV3OwnedManufacturing.peerSelections(bindings, home, offers, tick);
        metrics.marketInputs(home, homes.size(), peers.examined(), offers.size(), exports.size(), qualifications.size(),
                publicationBuilds, publicationReuses, peers.refreshed());
        return new SettlementManufacturing.Market(cash, receivables, revisions,
                prices, prospective, tick, policy.switchingSavingsPermille(), policy.labourValuePerTick(),
                consumptions, peers.selections(),
                    FrontierV3OwnedManufacturing.activeOperations(bindings, home), bindings.trades().get(home).state().flatMap(TradeOwnerState::exchange),
                Optional.of(new SettlementManufacturing.Market.Publications(offers, exports, Optional.of(qualifications))));
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) { homes.get(index).advance(level, environment); }
    void preparationCapacityChanged(SubjectId organizer) {
        for (var home : homes) if (home.group.awaitsPreparation(organizer)) {
            home.group.refreshOpportunities();
            bindings.economicClientReady(home.owner.owner);
        }
    }
    void exportCapacityChanged(SubjectId seller, Set<String> products) {
        for (var home : homes) {
            var buyer = home.owner.state();
            if (buyer.isEmpty() || buyer.get().participant().known().stream().noneMatch(peer -> peer.settlementId().equals(seller))
                    || buyer.get().intents().stream().noneMatch(intent -> intent.side() == GoodsTradeOrder.Side.BUY && products.contains(intent.itemKind())))
                continue;
            home.group.refreshOpportunities();
            bindings.economicClientReady(home.owner.owner);
        }
    }
    private final class Home {
        final Runnable ready;
        final FrontierV3SecurityOwners.TradeHandle owner;
        final FrontierV3SecurityOwners.ResourceHandle destination;
        final List<SubjectId> people;
        final Map<SubjectId, FrontierV3OwnedCargo> cargo = new HashMap<>();
        final Map<SubjectId, ResourceStockColdChange.Transfer> pins = new HashMap<>();
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        final FrontierV3OwnedGroupTrade group;
        final FrontierV3OwnedExportStaging staging;
        final Optional<SurfaceAnchor> packHome;
        CompletableFuture<PersistentTrade.Receipt> reply;
        CompletableFuture<TradeQuotePlanning.Quote> quotation;
        long nextQuote, quoteRevision, quotedMarketRevision = -1, pendingMarketRevision;
        GoodsParticipantView quotedView, pendingQuoteView;
        boolean quoteReply;
        final java.util.concurrent.atomic.AtomicBoolean replyWaitReported = new java.util.concurrent.atomic.AtomicBoolean();
        boolean rejectedReceiver;
        ServerLevel nativeLevel;
        TradeOwnerState traced;
        Home(FrontierV3SecurityOwners.TradeHandle owner) {
            this.owner = owner; ready = bindings.economicContinuation(owner.owner, FrontierV3OwnedTrade.this.ready); destination = bindings.resources().get(owner.owner.subject());
            group = new FrontierV3OwnedGroupTrade(owner, bindings, actors, system, ready);
            staging = new FrontierV3OwnedExportStaging(ready);
            packHome = actors.values().stream().map(FrontierV3ResidentOwners.ResidentHandle::declaration)
                    .filter(value -> value.settlementId().equals(owner.owner.subject()) && value.initialLocation().kind() == ActorKind.PACK_ANIMAL)
                    .sorted(Comparator.comparing(OwnedActorDeclaration::id)).map(value -> value.attachedStorage().orElseThrow().homeStation()).findFirst();
            people = owner.state().map(value -> value.residents().stream().sorted().toList()).orElseGet(() -> bootstrap.settlements().stream().filter(value -> value.id().equals(owner.owner.subject()))
                    .findFirst().orElseThrow().residents().stream().map(Resident::id).sorted().toList());
        }
        FrontierV3OwnedCargo cargo(FrontierV3SecurityOwners.ResourceHandle resource) {
            return cargo.computeIfAbsent(resource.owner.subject(), ignored -> new FrontierV3OwnedCargo(owner.owner,
                    () -> owner.state().flatMap(TradeOwnerState::job).map(value -> Set.of(value.actor())).orElse(Set.of()), this::admitted, resource, bindings, residents, system, ready, actor -> ready.run()));
        }
        boolean admitted(ResourceStockChange.Prepared request) {
            var job = owner.state().flatMap(TradeOwnerState::job).orElse(null);
            if (job == null || !job.admission().successor().equals(request.access().activity().execution()) || !(request instanceof ResourceStockChange.Transfer transfer)
                    || job.phase() != TradeJob.Phase.TAKE && job.phase() != TradeJob.Phase.PLACE
                    || !(job.phase() == TradeJob.Phase.TAKE ? job.take() : job.place().orElseThrow()).equals(transfer.order())) return false;
            var entity = nativeLevel == null ? null : nativeLevel.getEntity(ActorBodyId.entityId(bootstrap.worldId(), job.actor()));
            return !(entity instanceof Villager resident) || FrontierV3SemanticMovement.arrived(nativeLevel, resident, job.target());
        }
        SettlementManufacturing.Input manufacturing(long tick) {
            var machines = bindings.homeStations(owner.owner.subject()).stream().flatMap(value -> value.state().stream()).toList();
            var living = people.stream().map(residents::get).flatMap(person -> person.authorityView().stream()).map(PersistentResidentAuthority.Projection::state)
                    .filter(ResidentAuthorityState::alive).map(value -> value.profile().orElseThrow()).toList();
            return FrontierV3OwnedManufacturing.capture(bootstrap, bindings, owner.owner.subject(), destination.state().orElseThrow(),
                    destination.containers, bindings.activities().get(owner.owner.subject()).state().orElseThrow(), machines, living, tick, residents);
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            nativeLevel = level;
            if (owner.failed() || destination.failed() || bindings.finance().failed()) throw new IllegalStateException("trade participant stopped");
            var state = owner.state().orElse(null); var finance = bindings.finance().state().orElse(null);
            if (state == null || finance == null || destination.state().isEmpty() || bindings.activities().get(owner.owner.subject()).state().isEmpty()) return;
            if (packHome.isPresent() && bindings.homeEquipment(owner.owner.subject()).stream().allMatch(value -> value.state().isPresent() && !value.failed())) {
                staging.advance(environment, () -> new FrontierV3OwnedExportStaging.Input(environment.geometry(), state, destination.state().orElseThrow(), finance,
                        state.participant().known().stream().map(peer -> bindings.trades().get(peer.settlementId())).filter(Objects::nonNull)
                            .flatMap(value -> value.state().stream()).toList(), destination.sources,
                        bindings.homeEquipment(owner.owner.subject()).stream().flatMap(value -> value.state().stream()).toList(),
                        bindings.logistics().get(owner.owner.subject()).state().map(value -> List.copyOf(value.jobs().values())).orElse(List.of()),
                        packHome.orElseThrow(), level.getGameTime(), bindings.economies().get(owner.owner.subject())
                                .currentProductionAssessment().map(OwnedProductionDemand.Result::valuation)), level.getGameTime());
                var before = owner.exportDemands; owner.exportDemands = staging.demands(level.getGameTime());
                if (!before.equals(owner.exportDemands)) { bindings.staffingReady(owner.owner.subject()); ready.run(); }
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, null, "export-staging", ActivityTrace.Kind.DECISION,
                        owner.exportDemands.isEmpty() ? "PREPARING" : "REQUESTED", "", owner.owner.subject().value(),
                        level.getGameTime(), state.revision(), "ADVISORY", staging.observation());
            }
            var publication = owner.view().orElseThrow(); var job = state.job().orElse(null);
            cargo.values().forEach(value -> value.advance(level));
            pins.entrySet().removeIf(entry -> {
                var request = entry.getValue(); var stock = bindings.resources().get(entry.getKey());
                boolean done = stock.state().orElseThrow().accepted(request) || publication.refusedResource().equals(Optional.of(request)) || reply == null && state.resource().filter(request::equals).isEmpty();
                if (done) stock.completeCold(request); return done;
            });
            trace(level, state);
            if (reply != null) {
                if (!reply.isDone()) return; var receipt = reply.join(); reply = null; replyWaitReported.set(false);
                if (quoteReply) {
                    if (receipt.accepted()) { quotedView = pendingQuoteView; quotedMarketRevision = pendingMarketRevision; }
                    pendingQuoteView = null;
                    nextQuote = level.getGameTime() + (receipt.accepted() ? Math.max(1, bootstrap.ruleset().cadence().strategicReviewInterval()) : 0); quoteReply = false; }
                owner.published(new PersistentTrade.Projection(receipt.state().revision(), receipt.state(), publication.refusedResource(), publication.refusedMoney(), publication.refusedSale()));
                if (receipt.accepted()) ready.run(); return;
            }
            // A long journey still leaves the settlement trading as a seller.
            // Quote computation can overlap travel. Submit at most one command
            // against the trade owner's current revision in this visit.
            long tick = level.getGameTime();
            if (state.group().isPresent() && !group.tradeCommandPending()
                    && (quotation != null || tick >= nextQuote || group.priceRevision() != quotedMarketRevision)
                    && quote(level, environment, state, finance, manufacturing(tick))) return;
            if (group.advance(level, state)) { owner.opportunity = false; return; }
            if (job == null) {
                var input = manufacturing(level.getGameTime());
                if (quote(level, environment, state, finance, input)) return;
                // A one-person trip is also an expedition: the existing transport
                // owner provisions real food before departure and replenishes it.
                group.prepare(level, environment, state, finance, input);
                owner.opportunity = false; group.offer(level, state); return;
            }
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null); if (economy == null) return;
            var actor = job.actor(); var person = residents.get(actor);
            if (person.failed() || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return;
            var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state(); var facts = person.actuationFacts().orElseThrow();
            owner.opportunity = true;
            navigation.computeIfAbsent(actor, ignored -> new FrontierV3OwnedActivityNavigation(person, owner.owner, new FrontierV3ResidentBodyActivities(() -> bindings), ready)).advance(level, environment);
            var source = bindings.resources().get(job.cargo().source().subject()); var seller = bindings.trades().get(job.agreement().seller().subject());
            if (source == null || seller == null || source.state().isEmpty() || seller.state().isEmpty()) return;
            if (source.failed() || seller.failed()) throw new IllegalStateException("declared seller stopped");
            cargo(source).advance(level); cargo(destination).advance(level);
            var hot = actuation(level, person, facts);
            var coldActor = hot.isEmpty() && body.travel().isEmpty() ? FrontierV3BodyVacancy.read(level, body).map(value -> new ResourceStockColdChange.Actor(body, value)) : Optional.<ResourceStockColdChange.Actor>empty();
            var arrival = Optional.<ActorStationArrival>empty(); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            if (hot.isPresent() && entity instanceof Villager resident && FrontierV3SemanticMovement.arrived(level, resident, job.target())) arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(),
                    body.sequence()), job.target()));
            var transfer = Optional.<ActorItemTransferStep>empty(); var cold = Optional.<ResourceStockColdChange.Transfer>empty(); boolean unavailable = false;
            var refusal = navigation.get(actor).routeRefusal(environment.geometry());
            if (job.phase() == TradeJob.Phase.TO_DESTINATION && refusal.isPresent() && state.resource().isEmpty()) {
                rejectedReceiver = true;
                cargo(destination).rejectedContact(job.place().orElseThrow(), environment.geometry());
            }
            var receiving = Optional.<ActorContainerItemOrder>empty(); var receivingEndpoint = Optional.<ShipmentEndpoint>empty();
            if (job.phase() == TradeJob.Phase.TO_DESTINATION && rejectedReceiver && state.resource().isEmpty()) {
                var replacement = cargo(destination).destination(level, environment, new FrontierV3OwnedCargo.Job(job.admission(), job.cargo().cargoAccount(), List.of(job.returnTo())), hot.isEmpty()).order();
                if (replacement.isPresent()) {
                    var order = replacement.orElseThrow(); var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                    receiving = Optional.of(new ActorContainerItemOrder(order.ownerId(), order.actorId(), order.direction(), new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(),
                            portion.destinationAccountId(), portion.destinationCustody(), Optional.of(job.cargo().claim().id()), portion.itemKind(), portion.lotQuantities()),
                            order.containerEndpoint(), order.station(), order.actorSlot(), order.goalOrdinal(), order.goalRevision()));
                    receivingEndpoint = Optional.of(destination.sources.get(order.containerEndpoint().containerId()).container().storage().orElseThrow().endpoint().withStation(order.station())); rejectedReceiver = false;
                }
            }
            var access = state.resource().filter(ResourceStockChange.Borrow.class::isInstance).map(ResourceStockChange.Borrow.class::cast).orElse(null);
            if (access != null && (job.phase() == TradeJob.Phase.TAKE || job.phase() == TradeJob.Phase.PLACE)) {
                var stock = job.phase() == TradeJob.Phase.TAKE ? source : destination;
                if (stock.state().orElseThrow().accepted(access)) {
                    var order = job.phase() == TradeJob.Phase.TAKE ? job.take() : job.place().orElseThrow();
                    if (hot.isPresent() && arrival.isPresent()) { transfer = cargo(stock).step(level, order, hot.orElseThrow(), body.sequence()); unavailable = transfer.isEmpty(); }
                    else if (coldActor.isPresent() && body.body().location().supportingSurface().equals(job.target())) {
                        var pinned = pins.get(stock.owner.subject());
                        if (pinned != null) cold = Optional.of(pinned);
                        else {
                            var resources = stock.state().orElseThrow(); var container = resources.sources().containers().get(order.containerEndpoint().containerId());
                            if (container != null && container.permitsCold()) {
                                var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? FrontierV3ColdStorageCapacity.capture(bindings, stock, container, order.portion().itemKind()) : Optional.<ColdContainerCapacity>empty();
                                if (order.direction() == ActorContainerItemOrder.Direction.TAKE || capacity.isPresent()) {
                                    var request = new ResourceStockColdChange.Transfer(stock.owner, new OwnerOperationId(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                                            resources.operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), access, coldActor.orElseThrow(), order, container, capacity);
                                    stock.prepareCold(request); pins.put(stock.owner.subject(), request); cold = Optional.of(request);
                                } else unavailable = true;
                            } else if (container == null) unavailable = true;
                        }
                    }
                    if (unavailable && job.phase() == TradeJob.Phase.PLACE) { rejectedReceiver = true; cargo(destination).rejected(order, level.getGameTime(), bootstrap.ruleset()); }
                }
            }
            var input = new TradeReview.Input(authority, body, source.state().orElseThrow(), destination.state().orElseThrow(), finance, seller.state().orElseThrow(), economy, hot, arrival, coldActor, cold, transfer,
                    receiving, receivingEndpoint, publication.refusedResource(), publication.refusedMoney(), publication.refusedSale(), unavailable, insufficientTravelFood(job, authority, body, level.getGameTime()), level.getGameTime(), refusal);
            reply = FrontierV3RetainedOwnerAsk.<PersistentTrade.Command, PersistentTrade.Receipt>ask(owner.actor,
                    answer -> new PersistentTrade.Review(state.revision(), input, answer), system,
                    owner::failed, error -> reportReplyWait("review"), Duration.ofSeconds(3));
            reply.whenComplete((ignored, failure) -> ready.run());
        }
        private void reportReplyWait(String operation) {
            if (replyWaitReported.compareAndSet(false, true))
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_TRADE_REPLY_WAIT owner={} operation={} result=UNKNOWN retaining=true", owner.owner, operation);
        }
        /** A conservative negative over the remaining journey. This never
         * authorizes travel or substitutes for the transport owner's full plan. */
        boolean insufficientTravelFood(TradeJob job, ResidentAuthorityState authority, ActorBodyOwnerState body, long tick) {
            var household = bindings.activities().get(owner.owner.subject()).state().orElse(null);
            var person = household == null ? null : household.people().get(job.actor());
            if (person == null || authority.profile().isEmpty()) return false;
            var life = bootstrap.ruleset().residentLife(); var food = life.foods().require(FoodCatalog.BREAD);
            int metabolism = authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
            int satiety = person.nutrition().accrueThrough(tick, life, metabolism).satietyUnits();
            var points = List.of(body.body().location().supportingSurface(), job.cargo().pickup().station(), job.cargo().receiving().station(), job.returnTo());
            long edges = 0;
            for (int index = 1; index < points.size(); index++) edges = Math.addExact(edges,
                    Math.abs((long) points.get(index).x() - points.get(index - 1).x()) + Math.abs((long) points.get(index).z() - points.get(index - 1).z()));
            double pace = ResidentWalkingPace.read(bootstrap.ruleset(), authority.profile().orElseThrow(), LocomotionMode.WALK).blocksPerTick();
            long duration = Math.max(1, (long) Math.ceil(edges / pace));
            int required = io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning.requiredFoodItems(duration, satiety, metabolism, food, life);
            var ledger = destination.state().orElseThrow().resources();
            int carried = ActorCarriedResources.accounts(ledger, job.actor()).stream()
                    .mapToInt(account -> ledger.unclaimedQuantity(account.id(), owner.owner.subject(), food.itemKind())).sum();
            return carried < required;
        }
        boolean quote(ServerLevel level, FrontierV3ResidentEnvironment environment, TradeOwnerState state, FinanceOwnerState finance,
                SettlementManufacturing.Input input) {
            if (quotation != null) {
                // The currently published quote remains usable while its
                // successor is being calculated. Only submission owns the
                // shared trade-owner reply slot.
                if (!quotation.isDone()) return false;
                var next = quotation.join(); quotation = null; long revision = quoteRevision;
                pendingQuoteView = next.view();
                reply = FrontierV3RetainedOwnerAsk.<PersistentTrade.Command, PersistentTrade.Receipt>ask(owner.actor,
                        answer -> new PersistentTrade.Quote(revision, next.participant(), next.intents(), next.expires(), next.exchange(), answer), system,
                        owner::failed, error -> reportReplyWait("quote"), Duration.ofSeconds(3));
                ActivityTrace.record(FrontierV3ActivityTrace.scope(level, owner.owner.subject()), null, "trade-quote", ActivityTrace.Kind.DECISION,
                        "SUBMITTED", "", owner.owner.subject().value(), level.getGameTime(), revision, "ADVISORY",
                        Map.of("intents", next.intents().size(), "marketRevision", pendingMarketRevision));
                quoteReply = true; reply.whenComplete((ignored, failure) -> ready.run()); return true;
            }
            if (level.getGameTime() < nextQuote && group.priceRevision() == quotedMarketRevision) return false;
            var economic = bindings.economies().get(owner.owner.subject());
            var assessment = economic == null ? Optional.<OwnedProductionDemand.Result>empty()
                    : input.economy().production().flatMap(economic::productionAssessment);
            if (assessment.isEmpty()) return false; // the economic owner's readiness wakes this client
            var needs = assessment.orElseThrow();
            var stock = destination.state().orElseThrow(); long tick = level.getGameTime();
            var priceSnapshots = homes.stream().map(home -> home.group.pricing(tick)).toList();
            var peers = new HashMap<SubjectId, GoodsParticipantView>();
            for (var home : homes) if (home.quotedView != null && home.owner.state().filter(value -> value.quoteExpires() > tick).isPresent()) {
                var view = home.quotedView; var current = home.owner.state().orElseThrow().participant();
                peers.put(home.owner.owner.subject(), new GoodsParticipantView(current, view.residents(), finance.ledger().availableToReserve(home.owner.owner.subject()),
                        view.stocks(), view.purchaseLimits(), view.supplyPlan(), view.awaitingReview(), view.receivableExposure()));
            }
            var sellerQuotes = state.participant().known().stream().map(peer -> bindings.trades().get(peer.settlementId()))
                    .filter(Objects::nonNull).flatMap(peer -> peer.state().stream()).map(seller -> {
                        var economy = bindings.economies().get(seller.owner().subject());
                        var output = economy == null ? Map.<String, Integer>of() : economy.sourceCapacity(tick, owner.owner.subject(), FrontierV3ForecastUse.Kind.TRADE_SOURCE);
                        return new TradeQuotePlanning.SellerOutlook(seller, output);
                    }).toList();
            long marketRevision = group.priceRevision();
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            environment.<TradeQuotePlanning.Quote>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()), ScheduledExecutionUrgency.ORDINARY,
                    () -> {
                        var offers = priceSnapshots.stream().flatMap(snapshot -> snapshot.get().stream()).toList();
                        // The economic owner selects the portfolio. A quote may
                        // update prices, but cannot secretly select a second one.
                        var indicative = TradeQuotePlanning.indicativeExpenses(bootstrap, state, finance, needs, sellerQuotes, tick);
                        var result = TradeQuotePlanning.calculate(bootstrap.ruleset(), state, stock, input.stores(), finance, needs,
                                offers, Map.copyOf(peers), indicative, input.anticipatedPurchases(), tick);
                        if (ActivityTrace.enabled(scope)) {
                            io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning.next(state.owner().subject(), needs.supply(),
                                    needs.exportOrders(), offers, tick).ifPresent(exchange -> ActivityTrace.record(scope, null, "trade-portfolio",
                                    ActivityTrace.Kind.DECISION, "SALE_THEN_PURCHASE", "", exchange.sale().value(), tick, state.revision(),
                                    "CONDITIONAL", Map.of("purchase", exchange.purchase().value(), "item", exchange.item(),
                                            "additionalUnits", exchange.additionalUnits(), "totalUnits", exchange.totalUnits(),
                                            "proceeds", exchange.proceeds(), "invoice", exchange.invoice(), "receiptTick", exchange.receiptTick(),
                                            "arrivalTick", exchange.arrivalTick(), "purchaseRequiresNewQuote", exchange.purchaseRequiresNewQuote())));
                            if (!indicative.isEmpty()) ActivityTrace.record(scope, null, "trade-quote", ActivityTrace.Kind.DECISION,
                                    "INDICATIVE", "", state.owner().subject().value(), tick, state.revision(), "PRICE_ONLY", Map.of("items", indicative));
                            traceQuoteChanges(scope, state, result, stock, needs, input.economy().production(), tick);
                            traceQuoteOffers(scope, state, result, offers, tick, marketRevision, input.economy().production());
                        }
                        return Optional.of(result);
                    }).ifPresent(value -> {
                        quoteRevision = state.revision(); pendingMarketRevision = marketRevision; quotation = value;
                        ActivityTrace.record(scope, null, "trade-quote", ActivityTrace.Kind.DECISION, "PREPARING", "",
                                owner.owner.subject().value(), tick, state.revision(), "ADVISORY", Map.of("marketRevision", marketRevision));
                        value.whenComplete((ignored, failure) -> ready.run());
                    });
            return false;
        }
        private void traceQuoteChanges(ActivityTrace.Scope scope, TradeOwnerState state, TradeQuotePlanning.Quote quote,
                ResourceStockState stock, OwnedProductionDemand.Result needs, Optional<SettlementProductionPlan> accepted, long tick) {
            var plan = quote.view().supplyPlan().orElseThrow();
            for (var commodity : bootstrap.ruleset().goodsTrade().policies().get(state.participant().policy())) {
                var item = commodity.itemKind(); var next = quote.participant().prices().get(item);
                var before = state.participant().prices().get(item);
                if (before != null && before.ask().equals(next.ask())) continue;
                var stored = quote.view().stocks().get(item);
                ActivityTrace.record(scope, null, "trade-price", ActivityTrace.Kind.DECISION, "PROPOSED", "", item,
                        tick, state.revision(), "EXISTING_STOCK_ADVICE", Map.ofEntries(
                                Map.entry("askRaw", next.ask().raw()), Map.entry("previousAskRaw", before == null ? 0 : before.ask().raw()),
                                Map.entry("referenceRaw", next.reference().raw()), Map.entry("replacementCostRaw", needs.valuation().opportunities().getOrDefault(item, FixedScalar.ZERO).raw()),
                                Map.entry("releasableStock", quote.view().releasableStock(commodity)), Map.entry("unclaimedStorage", stored.unclaimedInStorage()),
                                Map.entry("protectedStorage", stored.protectedMinimum()), Map.entry("stockAllocation", stock.allocations().sequence()),
                                Map.entry("cashRecoveryRaw", quote.view().operatingRecoveryCash()), Map.entry("salePurpose", next.salePlan().kind().name())));
            }
            for (var previous : state.intents()) {
                var item = previous.itemKind();
                var itemInterests = quote.intents().stream().filter(intent -> intent.itemKind().equals(item)).toList();
                if (itemInterests.stream().anyMatch(intent -> intent.side() == previous.side())) continue;
                var next = itemInterests.stream().findFirst();
                var demand = plan.require(item);
                var stored = quote.view().stocks().get(item);
                var chain = needs.chain().stream().filter(process -> process.product().equals(item)
                        || process.inputs().containsKey(item) || process.fuels().containsKey(item)).limit(4)
                        .map(process -> Map.of("process", process.process(), "batches", process.batches(),
                                "input", process.inputs().getOrDefault(item, 0L), "fuel", process.fuels().getOrDefault(item, 0L)))
                        .toList();
                ActivityTrace.record(scope, null, "trade-quote", ActivityTrace.Kind.DECISION, "INTENT_CHANGED",
                        previous.side().name(), item, tick, state.revision(), "ADVISORY",
                        Map.ofEntries(Map.entry("next", next.map(intent -> intent.side().name()).orElse("NONE")),
                                Map.entry("previousQuantity", previous.quantity()), Map.entry("nextQuantity", next.map(GoodsParticipantPolicy.Intent::quantity).orElse(0)),
                                Map.entry("purchase", demand.purchase()), Map.entry("urgentPurchase", demand.urgentPurchase()),
                                Map.entry("protectedInput", demand.protectedInput()), Map.entry("deadlineTicks", demand.deadlineTicks()),
                                Map.entry("selectedPurchase", plan.preferredPurchaseQuantities().getOrDefault(item, 0L)),
                                Map.entry("production", demand.production()), Map.entry("recoveryProduction", demand.recoveryProduction()),
                                Map.entry("acceptedPlan", accepted.map(SettlementProductionPlan::sequence).orElse(0L)),
                                Map.entry("acceptedPurchase", accepted.map(value -> value.supply().demands().get(item))
                                        .map(SupplyPlanner.Demand::purchase).orElse(0L)),
                                Map.entry("chain", chain), Map.entry("expectedIncoming", stored.expectedIncoming()),
                                Map.entry("unclaimedStorage", stored.unclaimedInStorage()), Map.entry("protectedStorage", stored.protectedMinimum()),
                                Map.entry("stockAllocation", stock.allocations().sequence()),
                                Map.entry("fundingRaw", GoodsParticipantFunding.purchase(quote.view(), bootstrap.ruleset().goodsTrade(), item).raw())));
            }
        }
        private void traceQuoteOffers(ActivityTrace.Scope scope, TradeOwnerState state, TradeQuotePlanning.Quote quote,
                List<TradeMarketPricing.Offer> offers, long tick, long marketRevision, Optional<SettlementProductionPlan> accepted) {
            var plan = quote.view().supplyPlan().orElseThrow();
            for (var offer : offers) {
                if (!offer.buyer().equals(owner.owner.subject()) || offer.expires() <= tick) continue;
                var item = offer.item(); var demand = plan.require(item);
                var bid = quote.intents().stream().filter(intent -> intent.side() == GoodsTradeOrder.Side.BUY && intent.itemKind().equals(item)).findFirst();
                ActivityTrace.record(scope, null, "trade-quote", ActivityTrace.Kind.DECISION, "VALUED", offer.departure().name(),
                        offer.reference().value(), tick, state.revision(), "STOCK_BACKED_ROUTE",
                        Map.ofEntries(Map.entry("seller", offer.seller().value()), Map.entry("item", item), Map.entry("quantity", offer.quantity()),
                                Map.entry("askRaw", offer.goods().raw()), Map.entry("bidRaw", bid.map(intent -> intent.limit().raw()).orElse(0L)),
                                Map.entry("treasuryRaw", quote.view().availableMoney().raw()), Map.entry("fundingRaw",
                                        GoodsParticipantFunding.purchase(quote.view(), bootstrap.ruleset().goodsTrade(), item).raw()),
                                Map.entry("purchaseDemand", demand.purchase()), Map.entry("deadlineTicks", demand.deadlineTicks()),
                                Map.entry("selectedPurchase", plan.preferredPurchaseQuantities().getOrDefault(item, 0L)),
                                Map.entry("acceptedPurchase", accepted.map(value -> value.supply().preferredPurchaseQuantities().getOrDefault(item, 0L)).orElse(0L)),
                                Map.entry("acceptedPlan", accepted.map(SettlementProductionPlan::sequence).orElse(0L)),
                                Map.entry("marketRevision", marketRevision)));
            }
        }
        void trace(ServerLevel level, TradeOwnerState state) {
            if (traced == state) return; var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (ActivityTrace.enabled(scope)) state.job().ifPresent(job -> ActivityTrace.record(scope, job.admission().successor(), "trade", ActivityTrace.Kind.STATE,
                    job.phase().name(), "", job.id().value(), level.getGameTime(), state.revision(), "OWNER_CURSOR", Map.of("seller", job.agreement().seller().subject().value(), "item", job.agreement().item(), "quantity",
                            job.agreement().quantity(), "price", job.agreement().price().raw(), "transportCost", job.agreement().transportCost().raw(), "resourcePending", state.resource().isPresent(), "moneyPending",
                            state.money().isPresent(), "sellerPending", state.counterparty().isPresent())));
            traced = state;
        }
    }

    private Optional<ActorActuationId> actuation(ServerLevel level, FrontierV3ResidentOwners.ResidentHandle person, ActorActuationFacts facts) {
        var binding = facts.body().orElse(null); var execution = facts.execution().orElse(null); if (binding == null || execution == null || !facts.executionAdmitted()) return Optional.empty();
        var id = new ActorActuationId(new ActorBodyId(person.declaration().id(), binding.authorityEpoch()), execution); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), person.declaration().id()));
        return entity instanceof Villager resident && FrontierV3ActorActuation.current(facts, id, resident) ? Optional.of(id) : Optional.empty();
    }
}
