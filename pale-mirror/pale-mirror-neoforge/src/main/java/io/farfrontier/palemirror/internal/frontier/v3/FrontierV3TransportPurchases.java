package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Transport's disposable preparation/delivery port. Actual quotes, consent,
 * treasury and stock stay with their existing independent owners. */
final class FrontierV3TransportPurchases {
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final FrontierV3OwnedSupplyPlanning planning;
    private final Set<SubjectId> assessed = new HashSet<>();
    private final Set<SurfaceAnchor> rejected = new HashSet<>();
    private SubjectId closedPurchase;
    private SubjectId mission;
    private FinanceChange moneyRequest, refusedMoney;
    private TradeSaleChange saleRequest, refusedSale;
    private CompletableFuture<PersistentFinance.Receipt> moneyReply;
    private CompletableFuture<PersistentTrade.Receipt> saleReply;
    FrontierV3TransportPurchases(FrontierV3SecurityOwners.Bindings bindings, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> actors, ActorSystem<?> system, Runnable ready) {
        this.bindings = bindings; this.actors = actors; this.system = system; this.ready = ready; planning = new FrontierV3OwnedSupplyPlanning(ready);
    }
    Optional<TransportPurchaseReview.Input> advance(FrontierV3ResidentEnvironment environment, TransportOwnerState state, TransportReview.Input physical, long tick) {
        var job = state.job().orElseThrow();
        if (!job.id().equals(mission)) {
            mission = job.id(); assessed.clear(); rejected.clear(); closedPurchase = null; planning.clear();
            // A terminal mission has already observed every peer obligation.
            // A delayed acknowledgement from it cannot be published as a reply
            // from the next mission's possibly different supplier.
            moneyReply = null; saleReply = null; moneyRequest = null; saleRequest = null; refusedMoney = null; refusedSale = null;
        }
        if (!job.purchasing() && job.phase() != TransportJob.Phase.REPLENISHING) { planning.clear(); return Optional.empty(); }
        var supplier = job.itinerary() == TransportOrganization.Itinerary.DESTINATION_COLLECTION ? job.cargo().getFirst().source().subject() : job.cargo().getFirst().destination().subject();
        var seller = bindings.trades().get(supplier); var finance = bindings.finance();
        if (seller == null || seller.state().isEmpty() || finance.state().isEmpty()) return Optional.empty();
        if (moneyReply != null && moneyReply.isDone()) {
            if (!moneyReply.isCompletedExceptionally()) { var result = moneyReply.join(); finance.published(new PersistentFinance.Projection(result.state().revision(), result.state()));
                if (!result.accepted()) refusedMoney = moneyRequest; }
            else moneyRequest = null;
            moneyReply = null;
        }
        if (saleReply != null && saleReply.isDone()) {
            if (!saleReply.isCompletedExceptionally()) { var result = saleReply.join(); var previous = seller.view().orElseThrow();
                seller.published(new PersistentTrade.Projection(result.state().revision(), result.state(), previous.refusedResource(), previous.refusedMoney(), previous.refusedSale()));
                if (!result.accepted()) refusedSale = saleRequest; }
            else saleRequest = null;
            saleReply = null;
        }
        var rules = environment.geometry().bootstrap().ruleset(); long budget = rules.expedition().replenishmentBudget().raw();
        var offer = Optional.<TransportPurchase>empty(); boolean preparing = false;
        if (!job.purchasing()) {
            job.purchase().filter(value -> !value.agreement().id().equals(closedPurchase)).ifPresent(value -> {
                closedPurchase = value.agreement().id(); if (value.phase() == TransportPurchase.Phase.CANCELLED) rejected.add(value.take().station());
            });
            var selected = prepare(environment, state, physical, seller, tick); offer = selected.offer(); preparing = selected.preparing();
        }
        var input = new TransportPurchaseReview.Input(finance.state().orElseThrow(), seller.state().orElseThrow(), offer, preparing,
                Optional.ofNullable(refusedMoney), Optional.ofNullable(refusedSale), budget);
        if (job.purchasing()) {
            var purchase = job.purchase().orElseThrow();
            if (purchase.phase() == TransportPurchase.Phase.FUNDING || purchase.phase() == TransportPurchase.Phase.PAYING
                    || purchase.phase() == TransportPurchase.Phase.REFUNDING && input.finance().ledger().reservations().containsKey(purchase.agreement().funds().id())) {
                var request = purchase.money(finance.owner);
                if (moneyReply == null && !request.equals(moneyRequest) && !input.finance().accepted(request)) {
                    moneyRequest = request; refusedMoney = null;
                    moneyReply = AskPattern.<PersistentFinance.Command, PersistentFinance.Receipt>ask(finance.actor, reply -> new PersistentFinance.Change(request, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                    moneyReply.whenComplete((ignored, failure) -> ready.run());
                }
            }
            var consent = TransportPurchaseReview.sellerRequest(purchase, input, physical);
            if (saleReply == null && consent.isPresent() && !consent.orElseThrow().equals(saleRequest) && !input.seller().accepted(consent.orElseThrow())) {
                saleRequest = consent.orElseThrow(); refusedSale = null; var request = saleRequest;
                saleReply = AskPattern.<PersistentTrade.Command, PersistentTrade.Receipt>ask(seller.actor, reply -> new PersistentTrade.Sale(request, reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
                saleReply.whenComplete((ignored, failure) -> ready.run());
            }
        }
        return Optional.of(input);
    }
    private record Prepared(Optional<TransportPurchase> offer, boolean preparing) { }
    private Prepared prepare(FrontierV3ResidentEnvironment environment, TransportOwnerState state, TransportReview.Input physical, FrontierV3SecurityOwners.TradeHandle seller, long tick) {
        var job = state.job().orElseThrow(); var rules = environment.geometry().bootstrap().ruleset(); var home = bindings.resources().get(state.owner().subject());
        var supplier = bindings.resources().get(seller.owner.subject()); var buyer = bindings.trades().get(state.owner().subject());
        var household = bindings.activities().get(state.owner().subject()).state().orElseThrow(); var food = rules.residentLife().foods().require(job.provisions().foodKind());
        var quote = seller.state().orElseThrow().intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.SELL && value.itemKind().equals(food.itemKind())).findFirst().orElse(null);
        var maximum = rules.goodsTrade().policies().get(buyer.state().orElseThrow().participant().policy()).stream().filter(value -> value.itemKind().equals(food.itemKind()))
                .map(value -> GoodsParticipantPricing.bid(buyer.state().orElseThrow().participant(), value)).max(Comparator.naturalOrder()).orElse(FixedScalar.ZERO);
        long spent = job.purchase().map(TransportPurchase::spent).orElse(0L);
        long money = Math.min(Math.max(0, rules.expedition().replenishmentBudget().raw() - spent), bindings.finance().state().orElseThrow().ledger().availableToReserve(state.owner().subject()).raw());
        if (quote == null || quote.limit().compareTo(maximum) > 0 || seller.state().orElseThrow().quoteExpires() <= tick || money < quote.limit().raw()) return new Prepared(Optional.empty(), false);
        int maximumItems = (int) Math.min(Math.min(64, quote.quantity()), money / quote.limit().raw());
        var onward = job.itinerary() == TransportOrganization.Itinerary.DESTINATION_COLLECTION ? List.of(job.source(), job.destination(), job.home()) : List.of(job.home());
        for (var actor : job.provisions().members().keySet().stream().sorted().toList()) {
            if (assessed.contains(actor)) continue;
            var member = physical.members().get(actor); var pocket = ActorConsumables.freePocket(home.state().orElseThrow().resources(), actor);
            if (!member.authority().alive() || pocket.isEmpty()) { assessed.add(actor); continue; }
            if (member.body().travel().isPresent() || !member.authority().permitsActuation(job.grant(actor).execution())) return new Prepared(Optional.empty(), true);
            var facts = actors.get(actor).actuationFacts().orElseThrow(); long sequence = state.revision() + 1;
            var account = new SubjectId("custody:road-provisions/" + job.id().value().replace(':', '/') + "/" + sequence);
            var selection = planning.advanceAssigned(environment, new FrontierV3OwnedSupplyPlanning.Input(environment.geometry(), seller.owner.subject(), job.grant(actor).execution(),
                    job.transition(), 1, account, food.itemKind(), facts, supplier.read().orElseThrow(), supplier.sources, geometry -> {
                        var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, state.owner().subject(), facts.location().supportingSurface()));
                        supplier.sources.values().forEach(source -> source.container().storage().ifPresent(storage -> passages.addAll(ShipmentEndpointComposition.passages(geometry, storage.endpoint()))));
                        job.cargo().forEach(permit -> { passages.addAll(ShipmentEndpointComposition.passages(geometry, permit.pickup())); passages.addAll(ShipmentEndpointComposition.passages(geometry, permit.receiving())); });
                        return PedestrianLocalDeparture.forOwnedResident(geometry, member.authority().profile().orElseThrow(), facts, passages);
                    }, maximumItems, 1, rejected, onward, Optional.empty()), tick);
            if (selection.selected().isEmpty()) {
                if (selection.complete()) { assessed.add(actor); continue; }
                return new Prepared(Optional.empty(), true);
            }
            var picked = selection.selected().orElseThrow(); var demands = new ArrayList<ExpeditionReturnProvisioning.Member>();
            for (var person : job.provisions().members().keySet().stream().sorted().toList()) {
                var current = physical.members().get(person); if (!current.authority().alive()) continue;
                int metabolism = current.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
                var nutrition = household.people().get(person).nutrition(); nutrition = nutrition.accrueThrough(Math.max(tick, nutrition.lastEvaluatedTick()), rules.residentLife(), metabolism);
                int carried = ActorCarriedResources.accounts(home.state().orElseThrow().resources(), person).stream()
                        .mapToInt(value -> home.state().orElseThrow().resources().unclaimedQuantity(value.id(), state.owner().subject(), food.itemKind())).sum();
                demands.add(new ExpeditionReturnProvisioning.Member(person, nutrition, metabolism, carried));
            }
            int shared = job.asset().map(asset -> FungibleResourceCustodySupport.accountsAtContainer(home.state().orElseThrow().resources(), asset.containerId()).stream()
                    .mapToInt(value -> home.state().orElseThrow().resources().unclaimedQuantity(value.id(), state.owner().subject(), food.itemKind())).sum()).orElse(0);
            long duration = rules.expedition().plannedDuration(0, picked.onwardEdges());
            int needed = ExpeditionReturnProvisioning.missing(demands, duration, shared, food, rules.residentLife()).getOrDefault(actor, 0);
            if (needed == 0) { assessed.add(actor); continue; }
            var portion = (ActorContainerItemOrder.Portion.Fungible) picked.order().portion(); int count = Math.min(needed, portion.quantity());
            var load = FungibleResourceCustodySupport.selectAtAccount(supplier.state().orElseThrow().resources(), portion.sourceAccountId(), seller.owner.subject(), food.itemKind(), count);
            if (load.isEmpty() || !ActorCarriedResources.canAddAccount(home.state().orElseThrow().resources(), actor, account)) return new Prepared(Optional.empty(), true);
            var id = new SubjectId("trade:road-provisions/" + job.id().value().replace(':', '/') + "/" + sequence); var parcel = new SubjectId("parcel:" + id.value().replace(':', '/'));
            var claim = new ClaimAllocation(new SubjectId("claim:" + id.value().replace(':', '/')), job.id(), seller.owner.subject(), food.itemKind(), count, load.orElseThrow().lotQuantities(), ClaimPurpose.GOODS_TRADE);
            var splits = new HashMap<SubjectId, SubjectId>(); int index = 0; for (var lot : claim.lotQuantities().keySet().stream().sorted().toList()) splits.put(lot, new SubjectId("lot:" + id.value().replace(':', '/') + "/" + index++));
            var permit = new ResourceCargoPermit(parcel, supplier.owner, home.owner, job.grant(actor), portion.sourceAccountId(), account, claim, picked.endpoint(),
                    new ResourceCargoPermit.Carried(actor, pocket.orElseThrow()), splits, Optional.empty());
            var take = new ActorContainerItemOrder(job.id(), actor, ActorContainerItemOrder.Direction.TAKE, new ActorContainerItemOrder.Portion.Fungible(permit.sourceAccount(), permit.pickup().custody(),
                    permit.cargoAccount(), permit.carriedCustody(), Optional.of(claim.id()), food.itemKind(), claim.lotQuantities()), picked.order().containerEndpoint(), picked.order().station(), pocket.orElseThrow(), sequence, 1);
            var deal = new TradeAgreement(id, state.owner(), buyer.state().orElseThrow().participant().party(), seller.owner, seller.state().orElseThrow().participant().party(), food.itemKind(), count, quote.limit(),
                    FixedScalar.ZERO, sequence, tick, seller.state().orElseThrow().quoteExpires(), new TradeAgreement.Provisions(job.id(), parcel, actor, pocket.orElseThrow()));
            return new Prepared(Optional.of(new TransportPurchase(deal, permit, take, TransportPurchase.Phase.FUNDING, spent, tick)), false);
        }
        return new Prepared(Optional.empty(), false);
    }
}
