package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionProvisioning;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionBatchValuation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import net.minecraft.server.level.ServerLevel;

/** Trade's native publication/continuation port for an independently owned
 * group mission. Business transitions remain GroupTradeReview decisions. */
final class FrontierV3OwnedGroupTrade {
    private final FrontierV3SecurityOwners.TradeHandle owner;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final FrontierV3OwnedGroupTradePlanning planning;
    private GroupTradeJob prepared;
    private CompletableFuture<PersistentTrade.Receipt> reply;
    private CompletableFuture<PersistentTransport.Receipt> transportReply;
    private GroupTradeJob.Phase requestedPhase;
    private boolean refused;
    private boolean searched;
    private long retryAt;
    private TradeOwnerState traced;
    private ResidentWorkPermissions staffingBasis;
    private SubjectId staffingHome;
    private long staffingReviewAfter, workforceExpires, staffingRetryTicks = 1;
    FrontierV3OwnedGroupTrade(FrontierV3SecurityOwners.TradeHandle owner, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, ActorSystem<?> system, Runnable ready) {
        this.owner = owner; this.bindings = bindings; this.actors = actors; this.system = system; this.ready = ready;
        planning = new FrontierV3OwnedGroupTradePlanning(ready, home -> bindings.economicClientReady(bindings.economies().get(home).owner));
    }
    void refreshOpportunities() { searched = false; }
    boolean tradeCommandPending() { return reply != null; }
    long priceRevision() { return planning.priceRevision(); }
    boolean awaitsPreparation(SubjectId organizer) { return planning.awaitsPreparation(organizer); }
    long productionPriceRevision(SubjectId home, long tick) { return planning.productionPriceRevision(home, tick); }
    java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>> prospectiveExports(long tick) { return planning.prospectiveExports(tick); }
    java.util.function.Supplier<List<TradeMarketPricing.Offer>> pricing(long tick) { return planning.pricing(tick); }
    SettlementManufacturing.Market.Publications productionPublications(long tick) { return planning.productionPublications(tick); }
    long publicationBuilds() { return planning.publicationBuilds(); }
    long publicationReuses() { return planning.publicationReuses(); }
    /** True means this continuation owns the trade adapter visit. */
    boolean advance(ServerLevel level, TradeOwnerState state) {
        if (reply != null) {
            if (!reply.isDone()) return true; var receipt = reply.join(); reply = null;
            var previous = owner.view().orElseThrow(); owner.published(new PersistentTrade.Projection(receipt.state().revision(), receipt.state(), previous.refusedResource(), previous.refusedMoney(), previous.refusedSale())); return true;
        }
        var job = state.group().orElse(null);
        if (job != null) planning.clearPricing();
        if (job == null) return false;
        prepared = null; planning.clear(); searched = false;
        var transport = bindings.transports().get(job.proposal().controller().subject()); var finance = bindings.finance().state().orElse(null);
        var seller = bindings.trades().get(job.agreement().seller().subject()).state().orElse(null); var stock = bindings.resources().get(owner.owner.subject()).state().orElse(null);
        var economy = bindings.economies().get(transport.owner.subject()).state().orElse(null);
        var buyingEconomy = buyingEconomy().orElse(null);
        if (transport.failed()) throw new IllegalStateException("group trade dispatcher stopped");
        if (transport.state().isEmpty() || finance == null || seller == null || stock == null || economy == null || buyingEconomy == null) return true;
        if (transportReply != null) {
            if (!transportReply.isDone()) return true;
            if (transportReply.isCompletedExceptionally()) { transportReply = null; return true; }
            var receipt = transportReply.join(); transportReply = null;
            transport.published(new PersistentTransport.Projection(receipt.state().revision(), receipt.state(), transport.view().orElseThrow().refused())); refused = !receipt.accepted();
        }
        if (requestedPhase != job.phase()) { requestedPhase = job.phase(); refused = false; }
        var mission = transport.state().orElseThrow().job().filter(value -> value.requester().equals(owner.owner) && value.requestId().equals(job.agreement().id())).orElse(null);
        if (mission != null) clearOffers();
        if (!refused) {
            if (job.phase() == GroupTradeJob.Phase.RESERVING_TRANSPORT && mission == null) {
                transportReply = AskPattern.<PersistentTransport.Command, PersistentTransport.Receipt>ask(transport.actor,
                        answer -> new PersistentTransport.Reserve(transport.state().orElseThrow().revision(), job.proposal(), job.sequence(), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            } else if (job.phase() == GroupTradeJob.Phase.DISPATCHING && mission != null && mission.phase() == TransportJob.Phase.WAITING_FUNDING) {
                var approval = new TransportAdmission(job.proposal(), job.agreement(), finance, seller);
                transportReply = AskPattern.<PersistentTransport.Command, PersistentTransport.Receipt>ask(transport.actor,
                        answer -> new PersistentTransport.Admit(transport.state().orElseThrow().revision(), approval, answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            } else if (job.phase() == GroupTradeJob.Phase.CANCELLING && mission != null
                    && (mission.phase() == TransportJob.Phase.ADMITTING || mission.phase() == TransportJob.Phase.WAITING_FUNDING)) {
                transportReply = AskPattern.<PersistentTransport.Command, PersistentTransport.Receipt>ask(transport.actor,
                        answer -> new PersistentTransport.Cancel(owner.owner, job.agreement().id(), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            } else if (job.phase() == GroupTradeJob.Phase.CLEARING && mission != null
                    && (mission.phase() == TransportJob.Phase.COMPLETE || mission.phase() == TransportJob.Phase.LOST)
                    && transport.state().orElseThrow().resource().isEmpty()) {
                transportReply = AskPattern.<PersistentTransport.Command, PersistentTransport.Receipt>ask(transport.actor,
                        answer -> new PersistentTransport.Acknowledge(owner.owner, job.agreement().id(), answer), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            }
            if (transportReply != null) { transportReply.whenComplete((ignored, failure) -> ready.run()); return true; }
        }
        var publication = owner.view().orElseThrow();
        var input = new GroupTradeReview.Input(transport.state().orElseThrow(), finance, seller, stock, economy, buyingEconomy, Optional.empty(), publication.refusedMoney(), publication.refusedSale(), refused, level.getGameTime(), Optional.empty());
        send(level, state, input); trace(level, state); return true;
    }
    void prepare(ServerLevel level, FrontierV3ResidentEnvironment environment, TradeOwnerState state, FinanceOwnerState finance, SettlementManufacturing.Input manufacturing) {
        staffingRetryTicks = Math.max(1, environment.geometry().bootstrap().ruleset().cadence().strategicReviewInterval());
        if (workforceExpires > 0 && level.getGameTime() >= workforceExpires) clearOffers();
        if (staffingBasis != null) {
            var economy = bindings.economies().get(staffingHome).state().orElseThrow();
            if (staffingBasis.equals(economy.permissions()) && level.getGameTime() < staffingReviewAfter) return;
            staffingBasis = null;
        }
        if (prepared != null && (prepared.agreement().expiresAt() <= level.getGameTime() || !current(prepared))) {
            boolean expired = prepared.agreement().expiresAt() <= level.getGameTime();
            selection(level, state, "REJECTED", expired ? "QUOTE_EXPIRED" : currentGate(prepared));
            prepared = null; searched = false; if (expired) { planning.clear(); clearOffers(); } else planning.reconsider();
        }
        if (searched && prepared == null && level.getGameTime() >= retryAt) searched = false;
        if (prepared != null || searched) return;
        var rules = environment.geometry().bootstrap().ruleset();
        var life = rules.residentLife();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        long tick = level.getGameTime();
        long minimumDuration = rules.expedition().plannedDuration(0, 0);
        var homes = new ArrayList<FrontierV3OwnedGroupTradePlanning.Home>();
        // Only the buyer and its declared trading partners may dispatch this trip.
        var dispatchers = new TreeSet<SubjectId>();
        dispatchers.add(state.owner().subject());
        state.participant().known().forEach(peer -> dispatchers.add(peer.settlementId()));
        for (var dispatcher : dispatchers) {
            var handle = bindings.transports().get(dispatcher);
            if (handle == null) continue;
            var transport = handle.state().orElse(null); var household = bindings.activities().get(handle.owner.subject()).state().orElse(null);
            var stock = bindings.resources().get(handle.owner.subject()); var economy = bindings.economies().get(handle.owner.subject()).state().orElse(null);
            if (transport == null || household == null || stock.state().isEmpty() || economy == null) continue;
            var people = new ArrayList<FrontierV3OwnedGroupTradePlanning.Participant>(); var assets = new LinkedHashMap<SubjectId, FrontierV3OwnedGroupTradePlanning.Participant>();
            var provisions = new HashMap<SubjectId, Integer>();
            var resources = stock.state().orElseThrow();
            var roster = new HashSet<>(transport.residents()); roster.addAll(transport.assets().keySet());
            for (var actor : roster.stream().sorted().toList()) {
                var body = actors.get(actor); if (body == null || body.failed() || body.authorityView().isEmpty() || body.actuationFacts().isEmpty()) continue;
                var authority = body.authorityView().orElseThrow().state();
                if (!authority.alive() || authority.current().filter(value -> !ActorExecutionComposition.CAPABILITIES.require(value.execution().activityKind()).availableForStaffing()).isPresent()
                        || authority.pending().isPresent() || !authority.continuations().isEmpty()) continue;
                if (body.declaration().initialLocation().kind() == ActorKind.PACK_ANIMAL) assets.put(actor,
                        new FrontierV3OwnedGroupTradePlanning.Participant(authority, body.actuationFacts().orElseThrow(), Optional.empty()));
                else if (authority.profile().orElseThrow().capability(HumanCapability.LOGISTICS) > 0 && household.people().containsKey(actor)) {
                    var nutrition = household.people().get(actor).nutrition();
                    var ledger = resources.resources();
                    int rate = authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
                    int satiety = nutrition.accrueThrough(tick, life, rate).satietyUnits();
                    long carried = ActorCarriedResources.accounts(ledger, actor).stream()
                            .mapToLong(account -> ledger.unclaimedQuantity(account.id(), handle.owner.subject(), food.itemKind())).sum();
                    provisions.put(actor, ExpeditionProvisioning.foodToCollect(minimumDuration, satiety, rate, food, life, carried));
                    people.add(new FrontierV3OwnedGroupTradePlanning.Participant(authority, body.actuationFacts().orElseThrow(), Optional.of(nutrition)));
                }
            }
            people.sort(Comparator.comparingInt((FrontierV3OwnedGroupTradePlanning.Participant person) -> provisions.get(person.authority().owner().subject()))
                    .thenComparing(person -> !economy.permissions().permits(ResidentWorkKind.LOGISTICS, person.authority().owner().subject()))
                    .thenComparing(Comparator.comparingInt((FrontierV3OwnedGroupTradePlanning.Participant person) -> person.authority().profile().orElseThrow().capability(HumanCapability.LOGISTICS)).reversed())
                    .thenComparing(person -> person.authority().owner().subject()));
            // Publish current dispatch facts even while its people/transport
            // are busy. Availability admits a new crew, not a terrain study.
            int minimumFood = people.isEmpty() ? 0 : provisions.get(people.getFirst().authority().owner().subject());
            // Optimistic study filter only: independent capacity already
            // includes its stock, so use the maximum, never their sum.
            var foodProvider = bindings.economies().get(handle.owner.subject());
            var independentFood = foodProvider.independentFoodSupply(tick, owner.owner.subject());
            long presentFood = people.isEmpty() || minimumFood == 0 ? 0L : resources.resources().totalQuantity(handle.owner.subject(), food.itemKind());
            boolean minimumProspectiveRation = !people.isEmpty() && (minimumFood == 0
                    || Math.max(presentFood, independentFood.capacity().getOrDefault(food.itemKind(), 0L)) >= minimumFood);
            if (minimumProspectiveRation && minimumFood > presentFood) foodProvider.forecastOnlyRation();
            var organizer = bindings.trades().get(dispatcher);
            if (organizer == null || organizer.state().isEmpty()) continue;
            var party = organizer.state().orElseThrow().participant();
            var ration = rules.goodsTrade().policies().get(party.policy()).stream()
                    .filter(value -> value.itemKind().equals(food.itemKind())).findFirst().orElseThrow();
            var assessment = bindings.economies().get(dispatcher).currentProductionAssessment();
            var replacement = GoodsTransportValuation.replacement(party, ration, assessment.map(OwnedProductionDemand.Result::valuation));
            homes.add(new FrontierV3OwnedGroupTradePlanning.Home(transport, economy, resources, stock.sources, people, assets,
                    minimumProspectiveRation, replacement, independentFood,
                    assessment.flatMap(OwnedProductionDemand.Result::definition).flatMap(OwnedProductionDemand.Definition::transport),
                    assessment.flatMap(OwnedProductionDemand.Result::definition).map(definition->replacementBasis(definition,resources,
                            stock.sources.values().stream().map(ResourceStockGenesis.Source::container).toList(),rules,party))));
        }
        var sellers = state.participant().known().stream().map(peer -> bindings.trades().get(peer.settlementId())).filter(Objects::nonNull)
                .filter(value -> value.state().isPresent() && bindings.resources().get(value.owner.subject()).state().isPresent())
                .map(value -> {
                    var source = bindings.resources().get(value.owner.subject());
                    var assessment = bindings.economies().get(value.owner.subject()).currentProductionAssessment();
                    return new FrontierV3OwnedTrade.Seller(value.state().orElseThrow(), source.state().orElseThrow(), source.sources,
                            bindings.economies().get(value.owner.subject()).sourceCapacity(tick, owner.owner.subject(), FrontierV3ForecastUse.Kind.GROUP_SOURCE),
                            assessment.map(OwnedProductionDemand.Result::exportOrders).orElse(List.of()));
                }).toList();
        var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        Optional<java.util.function.Consumer<FrontierV3OwnedGroupTradePlanning.CandidateOutcome>> outcomes = ActivityTrace.enabled(scope)
                ? Optional.of(result -> ActivityTrace.record(scope, null, "group-trade-candidate", ActivityTrace.Kind.DECISION,
                    result.phase(), result.reason(), result.seller().value(), level.getGameTime(), state.revision(), result.route(),
                    Map.of("dispatcher", result.dispatcher().value(), "item", result.item(), "crew", result.crew(), "pack", result.pack(), "prospective", result.prospective(),
                        "askRaw", result.askRaw(), "bidRaw", result.bidRaw(), "provisioning", result.provisioning(), "valuation", result.valuation())))
                : Optional.empty();
        long expectedProceeds = manufacturing.economy().production().flatMap(plan -> plan.supply().economy())
                .map(plan -> plan.inquiryCash(0)).orElse(0L);
        expectedProceeds = Math.max(expectedProceeds, bindings.economies().get(owner.owner.subject()).currentProductionAssessment()
                .map(assessment -> TradeQuotePlanning.saleInquiryCeiling(manufacturing.rules(), state.participant(), assessment,
                        OwnedStockAvailability.stored(manufacturing.stock(), manufacturing.stores()))).orElse(0L));
        prepared = planning.advance(environment, new FrontierV3OwnedGroupTradePlanning.Input(environment.geometry(), state, bindings.resources().get(owner.owner.subject()).state().orElseThrow(),
                bindings.resources().get(owner.owner.subject()).sources, finance, manufacturing, sellers, level.getGameTime(), homes, expectedProceeds, acceptedSources()), level.getGameTime(), outcomes).orElse(null);
        searched = planning.complete();
        if (searched) retryAt = level.getGameTime() + Math.max(1, environment.geometry().bootstrap().ruleset().cadence().strategicReviewInterval());
        if (prepared != null) {
            var dispatch = bindings.transports().get(prepared.proposal().controller().subject());
            var members = prepared.proposal().provisions().members().keySet();
            var prior = dispatch.offers.put(owner.owner, members);
            workforceExpires = prepared.agreement().expiresAt();
            if (!members.equals(prior)) { bindings.staffingReady(dispatch.owner.subject()); ready.run(); }
        } else if (searched) clearOffers();
        selection(level, state, prepared != null ? "OFFER" : searched ? "NONE" : "PREPARING", prepared == null ? "" : currentGate(prepared));
    }
    private void selection(ServerLevel level, TradeOwnerState state, String phase, String gate) {
        var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject()); if (!ActivityTrace.enabled(scope)) return;
        var details = new LinkedHashMap<String, Object>(planning.observation());
        // The route has its own bounded observation. Embedding it in the
        // selection dropped both records when several approaches were pending.
        var route = details.remove("routeWait");
        if (prepared != null) {
            details.put("quantity", prepared.agreement().quantity()); details.put("priceRaw", prepared.agreement().price().raw());
            details.put("transportCostRaw", prepared.agreement().transportCost().raw()); details.put("landedUnitCost", FrontierV3OwnedGroupTradePlanning.cost(prepared));
            details.put("dispatcher", prepared.proposal().controller().subject().value()); details.put("pack", prepared.proposal().asset().isPresent());
        }
        ActivityTrace.record(scope, null, "group-trade-selection", ActivityTrace.Kind.DECISION, phase, "", owner.owner.subject().value(), level.getGameTime(), state.revision(), gate, details);
        if (route != null) ActivityTrace.record(scope, null, "group-trade-route", ActivityTrace.Kind.DECISION, phase, "",
                owner.owner.subject().value(), level.getGameTime(), state.revision(), gate,
                Map.of("selection", owner.owner.subject().value(), "routeWait", route));
        for (var accepted : planning.acceptedObservations())
            ActivityTrace.record(scope, null, "group-trade-accepted", ActivityTrace.Kind.STATE, phase, "",
                    accepted.get("quote").toString(), level.getGameTime(), state.revision(), "ADMITTED_SELECTION", accepted);
        for (var family : planning.familyObservations())
            ActivityTrace.record(scope, null, "group-trade-family", ActivityTrace.Kind.STATE, phase, "",
                    family.get("seller") + "/" + family.get("item"), level.getGameTime(), state.revision(), "ADVISORY", family);
    }
    boolean offer(ServerLevel level, TradeOwnerState state) {
        if (prepared == null) return false;
        if (!current(prepared)) {
            selection(level, state, "REJECTED", currentGate(prepared));
            prepared = null; searched = false; planning.reconsider(); return false;
        }
        var dispatch = bindings.transports().get(prepared.proposal().controller().subject()); var economy = bindings.economies().get(dispatch.owner.subject()).state().orElseThrow();
        if (prepared.proposal().provisions().members().keySet().stream().anyMatch(actor -> !economy.permissions().permits(ResidentWorkKind.LOGISTICS, actor))) {
            // The allocator needs a persistent count, not ownership of these
            // prospective people. Refresh the selected route with its actual
            // permitted crew when that allocation is published.
            selection(level, state, "WAITING_FOR_STAFFING", "LOGISTICS_PERMISSION");
            staffingHome = dispatch.owner.subject();
            staffingBasis = planning.selectedPermissions(staffingHome).orElse(economy.permissions());
            staffingReviewAfter = level.getGameTime() + Math.max(1, staffingRetryTicks);
            prepared = null; searched = false; planning.reconsider(); return false;
        }
        var job = prepared; var seller = bindings.trades().get(job.agreement().seller().subject()).state().orElseThrow(); var publication = owner.view().orElseThrow();
        send(level, state, new GroupTradeReview.Input(dispatch.state().orElseThrow(), bindings.finance().state().orElseThrow(), seller,
                bindings.resources().get(owner.owner.subject()).state().orElseThrow(), economy, buyingEconomy().orElseThrow(), Optional.of(job), publication.refusedMoney(), publication.refusedSale(), false, level.getGameTime(),
                    planning.selectedConsent(acceptedSources())));
        return true;
    }
    private Optional<SettlementEconomyState> buyingEconomy() {
        return bindings.economies().get(owner.owner.subject()).state();
    }
    private List<SourcingMarket.Selection> acceptedSources() {
        return bindings.economies().get(owner.owner.subject()).currentProductionAssessment()
                .map(OwnedProductionDemand.Result::sourcingSelections).orElse(List.of());
    }
    private boolean current(GroupTradeJob job) { return currentGate(job).equals("READY"); }
    private String currentGate(GroupTradeJob job) {
        var deal = job.agreement();
        if (!planning.selectedLot(acceptedSources(), deal)) return "SOURCE_SELECTION_CHANGED";
        if (buyingEconomy().filter(value -> value.purchase(deal.item()).covers(deal)).isEmpty()) return "BUYING_PORTFOLIO_CHANGED";
        var dispatch = bindings.transports().get(job.proposal().controller().subject());
        if (dispatch.state().filter(value -> value.job().isEmpty()).isEmpty()) return "DISPATCH_BUSY";
        for (var entry : new TreeMap<>(job.proposal().admissions()).entrySet()) {
            var actor = actors.get(entry.getKey()); var authority = actor == null ? null : actor.authorityView().map(PersistentResidentAuthority.Projection::state).orElse(null);
            if (authority == null) return "ACTOR_UNAVAILABLE:" + entry.getKey().value();
            if (!authority.alive()) return "ACTOR_DEAD:" + entry.getKey().value();
            if (authority.generation() != entry.getValue().expectedGeneration()) return "STALE_GENERATION:" + entry.getKey().value();
            if (!authority.current().map(ResidentAuthorityState.Grant::execution).equals(entry.getValue().predecessor())) return "STALE_PREDECESSOR:" + entry.getKey().value();
            if (authority.pending().isPresent() || !authority.continuations().isEmpty()) return "ACTOR_HANDOFF:" + entry.getKey().value();
        }
        return "READY";
    }
    private static ProductionBatchValuation.Basis replacementBasis(OwnedProductionDemand.Definition definition,ResourceStockState stock,
            List<ContainerRecord> stores,FrontierRuleset rules,GoodsParticipant participant) {
        var prices=new TreeMap<String,Long>();
        rules.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).forEach(commodity->prices.put(commodity.itemKind(),commodity.minimumSellPrice().raw()));
        participant.prices().forEach((item,quote)->prices.computeIfPresent(item,(key,value)->quote.reference().raw()));
        var available=OwnedStockAvailability.stored(stock,stores);
        var material=new TreeMap<String,Long>();prices.keySet().forEach(item->material.put(item,(long)available.getOrDefault(item,0)));
        var labour=new TreeMap<String,Long>();
        definition.processes().forEach(process->process.labourCapacity().forEach((worker,ticks)->labour.merge(worker,ticks,Math::max)));
        return new ProductionBatchValuation.Basis(definition.processes(),material,prices,labour,definition.window().ticks(),
                new ProductionChainAllocation.Costing(rules.goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick(),definition.sourceExpenses()), definition.labourCalendar());
    }
    void clear() { prepared = null; searched = false; planning.clear(); clearOffers(); }
    private void clearOffers() {
        staffingBasis = null; staffingHome = null; workforceExpires = 0;
        bindings.transports().values().forEach(value -> {
            if (value.offers.remove(owner.owner) != null) { bindings.staffingReady(value.owner.subject()); ready.run(); }
        });
    }
    private void send(ServerLevel level, TradeOwnerState state, GroupTradeReview.Input input) {
        reply = FrontierV3RetainedOwnerAsk.<PersistentTrade.Command, PersistentTrade.Receipt>ask(owner.actor,
                answer -> new PersistentTrade.ReviewGroup(state.revision(), input, answer), system,
                owner::failed, error -> io.farfrontier.palemirror.PaleMirrorMod.LOGGER.warn("PMV3_GROUP_TRADE_REPLY_WAIT owner={} result=UNKNOWN retaining=true", owner.owner), Duration.ofSeconds(3));
        reply.whenComplete((ignored, failure) -> ready.run());
    }
    private void trace(ServerLevel level, TradeOwnerState state) {
        if (traced == state) return; var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
        if (ActivityTrace.enabled(scope)) state.group().ifPresent(job -> ActivityTrace.record(scope, null, "group-trade", ActivityTrace.Kind.STATE, job.phase().name(), "", job.agreement().id().value(),
                level.getGameTime(), state.revision(), "OWNER_CURSOR", Map.of("dispatcher", job.proposal().controller().subject().value(), "mission", job.proposal().id().value(), "quantity", job.agreement().quantity(),
                    "acquired", job.acquired(), "priceRaw", job.agreement().price().raw(), "transportCostRaw", job.agreement().transportCost().raw())));
        traced = state;
    }
}
