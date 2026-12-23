package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.*;
import io.farfrontier.palemirror.frontier.v3.model.group.*;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import io.farfrontier.palemirror.frontier.v3.model.market.FundedCargoLot;
import io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Capacity and provisions are evaluated before economic dispatch. This is
 * retained worker preparation over actual published quotes, actors and stock. */
final class FrontierV3OwnedGroupTradePlanning {
    // Bound exact local assembly/contact preparations. Distant forecasts are shared world work.
    private static final int MAX_LOCAL_PREPARATIONS = 4;
    private static final String PACK_ANIMAL_REQUIRED = "PACK_ANIMAL_REQUIRED";
    record Participant(ResidentAuthorityState authority, ActorActuationFacts body, Optional<ResidentNutrition> nutrition) {
        Participant {
            Objects.requireNonNull(authority); Objects.requireNonNull(body); Objects.requireNonNull(nutrition);
            if ((body.location().kind() == ActorKind.RESIDENT) != nutrition.isPresent()) throw new IllegalArgumentException("transport forecast changed its declared human/asset participant");
        }
    }
    record Home(TransportOwnerState transport, SettlementEconomyState economy, ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources,
            List<Participant> people, Map<SubjectId, Participant> assets,
            boolean minimumProspectiveRation, FixedScalar rationReplacement, IndependentFoodSupply independentFoodSupply,
            Optional<TradeMarketPricing.Offer> acceptedOperation, Optional<ProductionBatchValuation.Basis> replacementBasis) {
        Home(TransportOwnerState transport,SettlementEconomyState economy,ResourceStockState stock,Map<SubjectId,ResourceStockGenesis.Source> sources,
                List<Participant> people,Map<SubjectId,Participant> assets,boolean minimumProspectiveRation,FixedScalar rationReplacement,
                IndependentFoodSupply independentFoodSupply,Optional<TradeMarketPricing.Offer> acceptedOperation) {
            this(transport,economy,stock,sources,people,assets,minimumProspectiveRation,rationReplacement,independentFoodSupply,acceptedOperation,Optional.empty());
        }
        Home(TransportOwnerState transport, SettlementEconomyState economy, ResourceStockState stock, Map<SubjectId, ResourceStockGenesis.Source> sources,
                List<Participant> people, Map<SubjectId, Participant> assets, boolean minimumProspectiveRation, FixedScalar rationReplacement,
                IndependentFoodSupply independentFoodSupply) {
            this(transport, economy, stock, sources, people, assets, minimumProspectiveRation, rationReplacement, independentFoodSupply, Optional.empty());
        }
        Home { Objects.requireNonNull(rationReplacement); Objects.requireNonNull(independentFoodSupply); sources = Map.copyOf(sources); people = List.copyOf(people); assets = Map.copyOf(assets); }
    }
    record Input(FrontierWorldState geometry, TradeOwnerState buyer, ResourceStockState destination, Map<SubjectId, ResourceStockGenesis.Source> stores,
            FinanceOwnerState finance, FrontierV3OwnedManufacturing.Input manufacturing, List<FrontierV3OwnedTrade.Seller> sellers, long tick, List<Home> homes, long expectedProceeds, List<SourcingMarket.Selection> selections) {
        Input { selections = List.copyOf(selections); stores = Map.copyOf(stores); sellers = List.copyOf(sellers); homes = List.copyOf(homes); }
    }
    record CandidateOutcome(SubjectId seller, SubjectId dispatcher, String item, int crew, boolean pack, boolean prospective, String phase,
            String reason, String route, long askRaw, long bidRaw, Map<String, Object> provisioning, Map<String, Object> valuation) { }
    static boolean canPrepare(Home home, TradeMarketPricing.Preparation preparation) {
        return home.independentFoodSupply().supports(preparation.consumption());
    }
    private record Candidate(FrontierV3OwnedTrade.Seller seller, GoodsParticipantPolicy.Intent ask, GoodsParticipantPolicy.Intent bid,
            Home home, List<Participant> crew, Optional<TransportAsset> asset, boolean prospective) { Candidate { crew = List.copyOf(crew); } }
    private record OptionKey(CanonicalOwnerId seller, String item, CanonicalOwnerId dispatcher, int crew, Optional<SubjectId> asset, boolean prospective) {
        static OptionKey of(Candidate value) {
            return new OptionKey(value.seller().trade().owner(), value.ask().itemKind(), value.home().transport().owner(),
                    value.crew().size(), value.asset().map(TransportAsset::actorId), value.prospective());
        }
    }
    private record SelectedPath(Candidate choice, ShipmentEndpoint pickup, ShipmentEndpoint receiving, SurfaceAnchor home,
            List<SurfaceAnchor> pickupContacts, List<SurfaceAnchor> receivingContacts) {
        SelectedPath {
            pickupContacts = List.copyOf(pickupContacts);
            receivingContacts = List.copyOf(receivingContacts);
        }
    }
    private record Step(Optional<GroupTradeJob> job, boolean exhausted, Optional<Priced> pricing, boolean waitingCommercialDecision,
            boolean waitingDispatch, Optional<FrontierV3GeographicTravel.Waiting> geographyWait, boolean waitingEconomicDecision) {
        Step(Optional<GroupTradeJob> job, boolean exhausted, Optional<Priced> pricing, boolean waitingCommercialDecision,
                boolean waitingDispatch, Optional<FrontierV3GeographicTravel.Waiting> geographyWait) {
            this(job, exhausted, pricing, waitingCommercialDecision, waitingDispatch, geographyWait, false);
        }
        Step(Optional<GroupTradeJob> job, boolean exhausted, Optional<Priced> pricing, boolean waitingCommercialDecision, boolean waitingDispatch) {
            this(job, exhausted, pricing, waitingCommercialDecision, waitingDispatch, Optional.empty());
        }
        Step(Optional<GroupTradeJob> job, boolean exhausted, Optional<Priced> pricing, boolean waitingCommercialDecision) {
            this(job, exhausted, pricing, waitingCommercialDecision, false);
        }
        Step(Optional<GroupTradeJob> job, boolean exhausted) { this(job, exhausted, Optional.empty(), false); }
    }
    private static long availableCash(Input input) {
        return input.finance().ledger().availableToReserve(input.buyer().owner().subject()).raw();
    }
    private static long inquiryCash(Input input) {
        return Math.addExact(availableCash(input), input.expectedProceeds());
    }
    private record CommercialWait(GoodsParticipantPolicy.Intent ask, GoodsParticipantPolicy.Intent bid,
            long cash, FixedScalar rationReplacement, Optional<ProductionBatchValuation.DatedQuote> rationQuote,
            SettlementEconomyState.Purchase purchase, String offer, Optional<SourcingMarket.Selection> selected,
            Optional<TradeMarketPricing.Offer> organizerApproval, Optional<ResourceConsumptionCommitment> requestedProvision,
            Optional<ResourceConsumptionCommitment> acceptedProvision) {
        static CommercialWait captured(Priced quote, Input input) {
            return new CommercialWait(quote.ask(), quote.bid(), availableCash(input), quote.rationReplacement(), quote.rationQuote(), input.manufacturing().economy().purchase(quote.offer().item()),
                    quote.offer().reference().value(), selection(input.selections(), quote.offer().reference().value()),
                    input.homes().stream().filter(home -> home.transport().owner().subject().equals(quote.offer().organizer()))
                        .flatMap(home -> home.acceptedOperation().stream()).filter(approved -> approved.reference().equals(quote.offer().reference())).findFirst(),
                    quote.offer().requirements().consumption(), input.homes().stream()
                        .filter(home -> home.transport().owner().subject().equals(quote.offer().organizer()))
                        .flatMap(home -> FrontierV3OwnedGroupTradePlanning.acceptedProvision(home, quote.offer().requirements().consumption()).stream()).findFirst());
        }
        boolean stillWaiting(Candidate option, Input input) {
            return ask.equals(option.ask()) && bid.equals(option.bid()) && cash == availableCash(input)
                    && rationQuote.map(value->value.current(input.tick())).orElseGet(()->rationReplacement.equals(option.home().rationReplacement()))
                    && purchase.equals(input.manufacturing().economy().purchase(bid.itemKind()))
                    && selected.equals(selection(input.selections(), offer))
                    && organizerApproval.equals(option.home().acceptedOperation().filter(approved -> approved.reference().value().equals(offer)))
                    && acceptedProvision.equals(FrontierV3OwnedGroupTradePlanning.acceptedProvision(option.home(), requestedProvision));
        }
    }
    private static Optional<SourcingMarket.Selection> selection(List<SourcingMarket.Selection> accepted, String offer) {
        return accepted.stream().filter(line -> line.offer().equals(offer) && line.departure() == ProcurementSelection.Departure.READY).findFirst();
    }
    private record MinimumFreight(ExpeditionRules policy, Map<SubjectId, ResourceStockGenesis.Source> sources,
            Map<SubjectId, ResourceStockGenesis.Source> receivers, long journeyTicks) {
        static MinimumFreight forAvailableTopology(Input input, FrontierV3OwnedTrade.Seller seller) {
            var policy = input.geometry().bootstrap().ruleset().expedition();
            var from = seller.sources(); var to = input.stores();
            // Include all declared contacts, even currently empty or ineligible
            // stores. Moving stock or changing its eligibility cannot open a
            // shorter trip than this bound. A later topology change can.
            long ticks = ExpeditionJourneyBounds.minimumCargoRoundTrip(policy, storagePositions(from.values()), storagePositions(to.values()));
            return new MinimumFreight(policy, from, to, ticks);
        }
        boolean stillUnfunded(Input input, Candidate current) {
            return policy.equals(input.geometry().bootstrap().ruleset().expedition()) && sources.equals(current.seller().sources())
                    && receivers.equals(input.stores()) && FundedCargoLot.quantity(1, current.prospective() ? current.ask().limit().raw() : 1,
                        freightExpense(input, current.home(), journeyTicks, current.crew().size()),
                        current.prospective() ? availableCash(input) : inquiryCash(input)) == 0;
        }
    }
    private static List<BlockPosition> storagePositions(Collection<ResourceStockGenesis.Source> stores) {
        return stores.stream().map(value -> value.surface().position()).toList();
    }
    private static long freightExpense(Input input, Home home, long duration, int crew) {
        // A long-run unit estimate is not a lower bound for a finite lot.
        // Only the goods invoice can reject funding before that lot is valued.
        return 0;
    }
    record Priced(TradeMarketPricing.Offer offer, GoodsParticipantPolicy.Intent ask, GoodsParticipantPolicy.Intent bid,
            List<SubjectId> crew, Optional<SubjectId> asset, SubjectId account, SubjectId receiver,
            List<ActorContainerItemOrder> supplies, long buyerSequence, boolean prospective, SubjectId pickup,
            Optional<TradeMarketPricing.Preparation> potentialPreparation, UnitNavigationProfile profile, long outbound, long returning, long requiredByTick, FixedScalar rationReplacement,
            Optional<ProductionBatchValuation.DatedQuote> rationQuote) {
        Priced { crew = List.copyOf(crew); supplies = List.copyOf(supplies); }
        String key() { return offer.seller().value() + "/" + offer.item() + "/" + offer.organizer().value() + "/" + crew.size()
                + "/" + asset.map(SubjectId::value).orElse("foot") + "/" + prospective; }
        /** A seller price is independent of an already prepared physical lane.
         * Refresh advisory terms without repeating routes or extending their lease. */
        Priced refreshGoodsPrice(Input input) {
            if (prospective || offer.expires() <= input.tick()) return this;
            var seller = input.sellers().stream().filter(value -> value.trade().owner().subject().equals(offer.seller())
                    && value.trade().quoteExpires() > input.tick()).findFirst();
            var currentAsk = seller.stream().flatMap(value -> value.trade().intents().stream()).filter(value ->
                    value.side() == GoodsTradeOrder.Side.SELL && value.itemKind().equals(offer.item())).findFirst();
            if (currentAsk.isEmpty()) return this;
            var home = input.homes().stream().filter(value -> value.transport().owner().subject().equals(offer.organizer())).findFirst();
            var current = honorAcceptedGoodsPrice(home.flatMap(Home::acceptedOperation),
                    goodsPrice(offer, currentAsk.orElseThrow().limit()), input.tick());
            if (current.equals(offer) && currentAsk.orElseThrow().equals(ask)) return this;
            return new Priced(current, currentAsk.orElseThrow(), bid, crew, asset, account, receiver, supplies, buyerSequence,
                    prospective, pickup, potentialPreparation, profile, outbound, returning, requiredByTick, rationReplacement, rationQuote);
        }
        Priced requalifyPreparation(Input input) {
            if (potentialPreparation.isEmpty()) return this;
            var limit = input.buyer().intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.BUY
                    && value.itemKind().equals(offer.item())).map(GoodsParticipantPolicy.Intent::limit).findFirst().orElse(FixedScalar.ZERO);
            var preparation = potentialPreparation.orElseThrow();
            var candidate = offer.preparing(preparation.consumption(), preparation.deadline());
            var current = prospective ? candidate.requalifyPreparation(limit, availableCash(input))
                    : candidate.fundedPreparation(availableCash(input));
            var home = input.homes().stream().filter(value -> value.transport().owner().subject().equals(offer.organizer())).findFirst();
            if (home.filter(value -> canPrepare(value, preparation)).isEmpty()) current = current.withoutPreparation();
            return current.equals(offer) ? this : new Priced(current, ask, bid, crew, asset, account, receiver, supplies,
                    buyerSequence, prospective, pickup, potentialPreparation, profile, outbound, returning, requiredByTick, rationReplacement,rationQuote);
        }
        boolean current(Input input, long tick) { return availableQuantity(input, tick) >= offer.quantity(); }
        Optional<TradeMarketPricing.Offer> qualified(Input input, long tick) {
            int quantity = availableQuantity(input, tick);
            return quantity > 0 ? Optional.of(offer.lot(quantity).organizationApproved(offer.organizerApproved() && quantity == offer.quantity())) : Optional.empty();
        }
        /** Current finite capacity, separate from the original quote ceiling.
         * A smaller unused remainder must not revoke a still-feasible selected lot. */
        int availableQuantity(Input input, long tick) { return capacity(input, tick).quantity(); }
        FrontierV3OwnedManufacturing.Market.QuoteCapacity capacity(Input input, long tick) {
            if (offer.expires() <= tick || input.buyer().sequence() != buyerSequence || !input.buyer().owner().subject().equals(offer.buyer())) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("QUOTE_EXPIRED_OR_BUYER_CHANGED");
            int quantity = Math.min(offer.quantity(), input.buyer().intents().stream().filter(intent -> intent.side() == GoodsTradeOrder.Side.BUY
                    && intent.itemKind().equals(offer.item()) && (!prospective || intent.limit().equals(bid.limit())))
                    .mapToInt(GoodsParticipantPolicy.Intent::quantity).max().orElse(0));
            if (quantity < 1) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("BUY_VOLUME_WITHDRAWN");
            var seller = input.sellers().stream().filter(value -> value.trade().owner().subject().equals(offer.seller()) && value.trade().quoteExpires() > tick).findFirst().orElse(null);
            var home = input.homes().stream().filter(value -> value.transport().owner().subject().equals(offer.organizer()) && value.transport().job().isEmpty()).findFirst().orElse(null);
            if (seller == null || home == null || !rationQuote.map(value->value.current(tick)).orElseGet(()->home.rationReplacement().equals(rationReplacement)) || !input.stores().containsKey(receiver)
                    || !input.buyer().permitsPurchaseFrom(seller.trade(), offer.item())) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("ORGANIZER_OR_RATION_PRICE_UNAVAILABLE");
            if (prospective) {
                var source = seller.sources().get(pickup);
                if (seller.sourceCapacity().getOrDefault(offer.item(), 0) < 1 || source == null
                        || !GoodsParticipantPricing.ask(seller.trade().participant(), commodity(input, offer.item())).equals(offer.goods())
                        || !ResourceStorageSelection.permits(source.container(), offer.seller(), offer.item(), Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROSPECTIVE_SOURCE_CHANGED");
                quantity = Math.min(quantity, seller.sourceCapacity().getOrDefault(offer.item(), 0));
            } else quantity = Math.min(quantity, seller.trade().intents().stream().filter(intent -> intent.side() == GoodsTradeOrder.Side.SELL
                    && intent.itemKind().equals(offer.item()) && (intent.limit().equals(offer.goods())
                        || intent.limit().compareTo(offer.goods()) < 0 && (offer.collection()
                            || honorAcceptedGoodsPrice(home.acceptedOperation(), goodsPrice(offer, intent.limit()), tick).goods().equals(offer.goods()))))
                    .mapToInt(GoodsParticipantPolicy.Intent::quantity).max().orElse(0));
            if (quantity < 1) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused(seller.trade().intents().stream()
                    .anyMatch(intent -> intent.side() == GoodsTradeOrder.Side.SELL && intent.itemKind().equals(offer.item()))
                    ? "SELL_PRICE_CHANGED" : "SELL_VOLUME_WITHDRAWN");
            boolean deferred = offer.departure() == ProcurementSelection.Departure.DEFERRED;
            var people = home.people().stream().map(value -> value.authority().owner().subject()).collect(java.util.stream.Collectors.toSet());
            if ((deferred ? home.people().size() < crew.size() : crew.stream().anyMatch(person -> !people.contains(person)))
                    || asset.filter(id -> !home.transport().assets().containsKey(id)
                        || home.transport().assets().get(id).missionId().isPresent() || !home.assets().containsKey(id)).isPresent()) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("CREW_OR_ASSET_UNAVAILABLE");
            // READY belongs to its exact crew; a conditional quotation may
            // qualify a replacement before any physical reservation exists.
            var actualCrew = deferred ? currentCrew(input, home, crew.size(), offer.reference(),
                    input.geometry().bootstrap().ruleset().expedition().plannedDuration(outbound, returning))
                    : crew.stream().map(id -> home.people().stream().filter(person -> person.authority().owner().subject().equals(id))
                        .findFirst().orElseThrow()).toList();
            var replacement = new Candidate(seller, ask, bid, home, actualCrew,
                    asset.map(home.transport().assets()::get), prospective);
            if (!profile.equals(groupProfile(replacement))) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("CREW_PROFILE_CHANGED");
            var currentFacts = crewFacts(input, replacement, 0);
            var facts = deferred ? futureDepartureFacts(currentFacts) : currentFacts;
            var provision = forecast(input, replacement, facts, outbound, returning, Integer.MAX_VALUE);
            if (!provision.feasible() || provision.transport() == ExpeditionProvisioning.Transport.PACK_ANIMAL && asset.isEmpty())
                return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("CREW_TRANSPORT_CAPACITY_CHANGED");
            if (!deferred && (provision.sharedFoodItems() > offer.requirements().sharedLoad()
                    || provision.members().values().stream().anyMatch(member -> member.loadFoodItems()
                        > offer.requirements().personalLoads().getOrDefault(member.actorId(), 0))))
                return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROVISION_LOAD_INCREASED");
            if (deferred) {
                // Never keep an insufficient old preparation merely to retain
                // interest; new loads still need their own economic consent.
                if (potentialPreparation.filter(value -> value.consumption().quantity() < provision.foodToLoad()).isPresent())
                    return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROVISION_LOAD_INCREASED");
                int slots;
                if (asset.isPresent()) {
                    var declaration = replacement.asset().orElseThrow();
                    int used = home.stock().resources().accounts().values().stream().filter(value -> value.custody().equals(new ResourceCustody.Container(declaration.containerId())))
                            .mapToInt(value -> Math.ceilDiv(value.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), 64)).sum();
                    slots = input.geometry().bootstrap().ruleset().expedition().packLoadSlots(declaration.stackSlots() - used) - Math.ceilDiv(provision.sharedFoodItems(), 64);
                } else slots = replacement.crew().stream().mapToInt(person -> {
                    var actor = person.authority().owner().subject();
                    return facts.free().get(actor).size() - Math.ceilDiv(provision.members().get(actor).loadFoodItems(), 64);
                }).sum();
                quantity = Math.min(quantity, Math.max(0, slots) * 64);
                if (quantity < 1) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("DEFERRED_CARGO_CAPACITY_SHORTFALL");
            }
            record Food(SubjectId account, String kind) { }
            var food = new HashMap<Food, Integer>(); var occupied = new HashMap<SubjectId, Set<ActorItemSlot.Pocket>>();
            for (var order : supplies) {
                var portion = (ActorContainerItemOrder.Portion.Fungible) order.portion();
                food.merge(new Food(portion.sourceAccountId(), portion.itemKind()), portion.quantity(), Math::addExact);
                if (order.actorSlot() instanceof ActorItemSlot.Pocket pocket) {
                    if (!freePockets(home.stock().resources(), order.actorId()).contains(pocket)) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROVISION_POCKET_OCCUPIED");
                    occupied.computeIfAbsent(order.actorId(), ignored -> new HashSet<>()).add(pocket);
                }
            }
            for (var entry : food.entrySet()) {
                var held = home.stock().resources().accounts().get(entry.getKey().account());
                if (held == null) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROVISION_ACCOUNT_MISSING");
                int available = ResourceConsumptionPlanning.adviceQuantity(home.stock().resources(),
                        offer.requirements().consumption().map(ResourceConsumptionCommitment::use), entry.getKey().account(), offer.organizer(), entry.getKey().kind());
                if (available < entry.getValue()) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROVISION_STOCK_SHORTFALL");
                if (held.custody() instanceof ResourceCustody.Container container
                        && !Optional.ofNullable(home.stock().sources().containers().get(container.containerId())).filter(ResourceStockSource::available).isPresent()) return
                            FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("PROVISION_SOURCE_UNAVAILABLE");
            }
            int sharedFood = offer.organizer().equals(offer.seller()) ? food.getOrDefault(new Food(account, offer.item()), 0) : 0;
            if (!prospective) {
                var source = seller.stock().resources().accounts().get(account);
                if (source == null) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("CARGO_ACCOUNT_MISSING");
                int assignedFood = offer.requirements().consumption().map(use -> ResourceConsumptionPlanning.quantity(home.stock().resources(),
                        use.use(), account, offer.item(), Map.of())).orElse(0);
                quantity = Math.min(quantity, Math.max(0, seller.stock().resources().unclaimedQuantity(account, offer.seller(), offer.item())
                        - Math.max(0, sharedFood - assignedFood)));
                if (quantity < 1) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("CARGO_STOCK_SHORTFALL");
                if (source.custody() instanceof ResourceCustody.Container container && !Optional.ofNullable(seller.stock().sources().containers().get(container.containerId()))
                        .filter(ResourceStockSource::available).isPresent()) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.refused("CARGO_SOURCE_UNAVAILABLE");
            }
            if (deferred) return FrontierV3OwnedManufacturing.Market.QuoteCapacity.available(quantity);
            int slots;
            if (asset.isPresent()) {
                var declaration = home.transport().assets().get(asset.orElseThrow());
                int used = home.stock().resources().accounts().values().stream().filter(value -> value.custody().equals(new ResourceCustody.Container(declaration.containerId())))
                        .mapToInt(value -> Math.ceilDiv(value.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), 64)).sum();
                slots = input.geometry().bootstrap().ruleset().expedition().packLoadSlots(declaration.stackSlots() - used)
                        - ExpeditionSupplyPlanning.stackSlots(supplies, declaration.actorId());
            } else slots = crew.stream().mapToInt(person -> freePockets(home.stock().resources(), person).size()
                    - occupied.getOrDefault(person, Set.of()).size()).sum();
            return FrontierV3OwnedManufacturing.Market.QuoteCapacity.available(Math.min(quantity, Math.max(0, slots) * 64));
        }
    }
    private static List<Participant> currentCrew(Input input, Home home, int count, SubjectId reference, long duration) {
        var approved = home.acceptedOperation().filter(operation -> operation.reference().equals(reference)
                && operation.expires() > input.tick() && operation.requirements().crewBusyTicks().size() == count);
        if (approved.isPresent()) {
            var ids = approved.orElseThrow().requirements().crewBusyTicks().keySet();
            var retained = home.people().stream().filter(person -> ids.contains(person.authority().owner().subject())).toList();
            if (retained.size() == count) return retained;
        }
        return rankedCrew(input, home, duration).subList(0, count);
    }

    private record CrewRank(Participant person, int foodToLoad, int futureFoodToLoad, int freeSlots) { }

    /** Rank the actual available crew on a full round trip. A zero-distance
     * provisioning tie says little about a resident's cost on a long road. */
    static List<Participant> rankedCrew(Input input, Home home, long duration) {
        if (home.people().size() < 2) return home.people();
        var life = input.geometry().bootstrap().ruleset().residentLife();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        var resources = home.stock().resources();
        var ordered = new ArrayList<CrewRank>();
        for (var person : home.people()) {
            var id = person.authority().owner().subject();
            int metabolism = person.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(input.tick());
            int satiety = person.nutrition().orElseThrow().accrueThrough(input.tick(), life, metabolism).satietyUnits();
            int carried = ActorCarriedResources.accounts(resources, id).stream()
                    .mapToInt(account -> resources.unclaimedQuantity(account.id(), home.transport().owner().subject(), food.itemKind())).sum();
            int actual = ExpeditionProvisioning.foodToCollect(duration, satiety, metabolism, food, life, carried);
            int future = ExpeditionProvisioning.foodToCollect(duration, 0, metabolism, food, life, 0);
            ordered.add(new CrewRank(person, actual, future, freePockets(resources, id).size()));
        }
        ordered.sort(Comparator.comparingInt(CrewRank::foodToLoad).thenComparingInt(CrewRank::futureFoodToLoad)
                .thenComparing(Comparator.comparingInt(CrewRank::freeSlots).reversed()));
        return ordered.stream().map(CrewRank::person).toList();
    }

    private static long provisionalDuration(Input input, FrontierV3OwnedTrade.Seller seller, Home home) {
        var bootstrap = input.geometry().bootstrap();
        var origin = FrontierWorldStateSupport.settlement(bootstrap, seller.trade().owner().subject()).anchor();
        var target = FrontierWorldStateSupport.settlement(bootstrap, input.buyer().owner().subject()).anchor();
        var itinerary = home.transport().owner().subject().equals(input.buyer().owner().subject())
                ? TransportOrganization.Itinerary.DESTINATION_COLLECTION : TransportOrganization.Itinerary.SOURCE_DELIVERY;
        return ProcurementTravelForecast.provisional(bootstrap.ruleset(), origin, target, itinerary).journeyTicks();
    }

    private static Optional<ResourceConsumptionCommitment> acceptedProvision(Home home, Optional<ResourceConsumptionCommitment> requested) {
        return requested.flatMap(value -> ResourceConsumptionPlanning.accepted(home.stock(), value.id())
                .filter(accepted -> accepted.consumer().equals(value.consumer()) && accepted.justification().equals(value.justification())));
    }
    private static TradeMarketPricing.Offer goodsPrice(TradeMarketPricing.Offer offer, FixedScalar goods) {
        if (goods.equals(offer.goods())) return offer;
        return new TradeMarketPricing.Offer(offer.reference(), offer.buyer(), offer.seller(), offer.organizer(), offer.item(),
                offer.quantity(), goods, offer.delivery(), offer.collection(), offer.deliveryTicks(), offer.atTick(), offer.expires(),
                offer.departure(), offer.preparation(), offer.requirements(), false);
    }
    /** An unexpired supplier consent is a firm quote, while the public ask is
     * only the minimum for a new deal. Falling asks cannot silently reduce the
     * income already approved against this trip's fixed preparation expense. */
    static TradeMarketPricing.Offer honorAcceptedGoodsPrice(Optional<TradeMarketPricing.Offer> accepted,
            TradeMarketPricing.Offer current, long tick) {
        if (current.collection() || accepted.isEmpty() || current.expires() <= tick
                || current.goods().compareTo(accepted.orElseThrow().goods()) > 0) return current;
        var firm = goodsPrice(current, accepted.orElseThrow().goods());
        if (!approvalChanges(accepted, firm, tick).isEmpty()) return current;
        return new TradeMarketPricing.Offer(firm.reference(), firm.buyer(), firm.seller(), firm.organizer(), firm.item(),
                Math.min(firm.quantity(), accepted.orElseThrow().quantity()), firm.goods(), firm.delivery(), firm.collection(), firm.deliveryTicks(), firm.atTick(),
                Math.min(firm.expires(), accepted.orElseThrow().expires()), firm.departure(), firm.preparation(), firm.requirements(), true);
    }
    private static List<String> approvalChanges(Optional<TradeMarketPricing.Offer> accepted, TradeMarketPricing.Offer current, long tick) {
        if (accepted.isEmpty()) return List.of("NO_ACCEPTED_OPERATION");
        var before = accepted.orElseThrow(); var changes = new ArrayList<String>();
        if (!before.reference().equals(current.reference())) changes.add("REFERENCE_CHANGED");
        if (!before.buyer().equals(current.buyer()) || !before.seller().equals(current.seller())
                || !before.organizer().equals(current.organizer()) || !before.item().equals(current.item())) changes.add("TRADING_SCOPE_CHANGED");
        if (!before.requirements().equals(current.requirements())) changes.add("PHYSICAL_REQUIREMENTS_CHANGED");
        if (before.expires() <= tick) changes.add("APPROVAL_EXPIRED");
        if (current.quantity() < before.quantity()) changes.add("APPROVED_LOT_UNAVAILABLE");
        if (!current.purchasePriceCoveredBy(before)) changes.add("GOODS_PRICE_CHANGED");
        if (!before.delivery().resourceExpense().equals(current.delivery().resourceExpense())) changes.add("PROVISION_COST_CHANGED");
        if (before.delivery().workerTicks() != current.delivery().workerTicks()) changes.add("LABOUR_QUOTE_CHANGED");
        if (before.deliveryTicks() != current.deliveryTicks()) changes.add("DELIVERY_DURATION_CHANGED");
        return List.copyOf(changes);
    }
    private static UnitNavigationProfile groupProfile(Candidate choice) {
        var profiles = new ArrayList<>(choice.crew().stream().map(person -> person.body().location().navigationProfile()).toList());
        choice.asset().ifPresent(value -> profiles.add(choice.home().assets().get(value.actorId()).body().location().navigationProfile()));
        return UnitNavigationProfile.enclosing(profiles);
    }
    private static UnitNavigationProfile memberProfile(Candidate choice, SubjectId actor) {
        if (choice.asset().filter(value -> value.actorId().equals(actor)).isPresent())
            return choice.home().assets().get(actor).body().location().navigationProfile();
        return choice.crew().stream().filter(person -> person.authority().owner().subject().equals(actor)).findFirst()
                .orElseThrow().body().location().navigationProfile();
    }
    private static UnitNavigationProfile carrierProfile(Candidate choice) {
        // Without an animal the load is shared by the actual human carriers.
        return choice.asset().map(asset -> memberProfile(choice, asset.actorId())).orElseGet(() -> groupProfile(choice));
    }
    private record ProvisioningFacts(Map<SubjectId, List<ActorItemSlot.Pocket>> free,
            List<ExpeditionProvisioning.Member> roster, int foodAvailable, boolean preparing) { }
    private static ProvisioningFacts crewFacts(Input input, Candidate choice, int foodAvailable) {
        var rules = input.geometry().bootstrap().ruleset(); var policy = rules.expedition(); var life = rules.residentLife();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        var ledger = choice.home().stock().resources(); var free = new LinkedHashMap<SubjectId, List<ActorItemSlot.Pocket>>();
        var roster = new ArrayList<ExpeditionProvisioning.Member>();
        for (var person : choice.crew()) {
            var actor = person.authority().owner().subject(); var pockets = freePockets(ledger, actor); free.put(actor, new ArrayList<>(pockets));
            int existing = ActorCarriedResources.accounts(ledger, actor).stream().mapToInt(account -> ledger.unclaimedQuantity(account.id(), choice.home().transport().owner().subject(), food.itemKind())).sum();
            int metabolism = person.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(input.tick());
            roster.add(new ExpeditionProvisioning.Member(actor, person.nutrition().orElseThrow().accrueThrough(input.tick(), life, metabolism).satietyUnits(), metabolism,
                    policy.personalStackSlots() - pockets.size(), 0, existing, 0));
        }
        return new ProvisioningFacts(free, List.copyOf(roster), foodAvailable, false);
    }
    /** Approval has not acquired this crew's transient nutrition or pocket
     * food. A different, more demanding crew still needs fresh qualification. */
    private static ProvisioningFacts futureDepartureFacts(ProvisioningFacts actual) {
        var roster = actual.roster().stream().map(member -> new ExpeditionProvisioning.Member(member.actorId(), 0,
                member.metabolismPermille(), member.occupiedStackSlots(), member.cargoStackSlots(), 0, 0)).toList();
        return new ProvisioningFacts(actual.free(), roster, actual.foodAvailable(), true);
    }
    private static int sharedFood(Candidate choice, String food) {
        var ledger = choice.home().stock().resources();
        return choice.asset().map(asset -> FungibleResourceCustodySupport.accountsAtContainer(ledger, asset.containerId()).stream()
                .mapToInt(account -> ledger.unclaimedQuantity(account.id(), choice.home().transport().owner().subject(), food)).sum()).orElse(0);
    }
    private static ExpeditionProvisioning.Plan forecast(Input input, Candidate choice, ProvisioningFacts facts, long outbound, long returning, int supplies) {
        var rules = input.geometry().bootstrap().ruleset(); var life = rules.residentLife(); var policy = rules.expedition();
        var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
        return choice.asset().isPresent() ? ExpeditionProvisioning.planWithAsset(facts.roster(), outbound, returning, 0, supplies, choice.asset().orElseThrow().stackSlots(), facts.preparing() ? 0 : sharedFood(choice,
            food.itemKind()), food, life, policy)
                : ExpeditionProvisioning.plan(facts.roster(), outbound, returning, 0, supplies, false, food, life, policy);
    }

    private static final class Task {
        Input input; volatile Input latestInput;
        final long createdAtTick;
        long firstSliceTick = -1;
        private record TerminalFormation(SurfaceAnchor exterior, List<UnitGroup.Member> members,
                Map<SubjectId, UnitNavigationProfile> profiles, int spacing) { }
        private final com.google.common.cache.Cache<TerminalFormation, GroupFormation.Staging> formations =
                com.google.common.cache.CacheBuilder.newBuilder().maximumSize(MAX_LOCAL_PREPARATIONS).build();
        final FrontierV3GeographicTravel geography;
        FrontierV3GeographicTravel.Waiting geographyWait;
        private record GeographicLeg(SurfaceAnchor start, List<SurfaceAnchor> targets) {
            private GeographicLeg { targets = List.copyOf(targets); }
        }
        // Current candidate: receiving selection, approach, delivery and return.
        io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<GeographicLeg, FrontierV3GeographicTravel.Read> geographicReads =
                new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(4);

        final List<Candidate> candidates; final PedestrianPreparationWaitIndex.Key key; final SubjectId tradeId, missionId;
        volatile FrontierWorldState geometry;
        List<ResourceStockGenesis.Source> sources, receivers;
        List<SurfaceAnchor> sourcePoints, receivingPoints;
        int candidate, source, sourcePoint, receiving, receivingPoint;
        volatile ShipmentEndpoint pickup;
        SubjectId sourceAccount;
        int available;
        SurfaceAnchor receivingContact, departure;
        SelectedPath selectedPath;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        PedestrianRoutePlanning.Prepared<Optional<Step>> pendingRouteAdmission;
        boolean waiting, complete, dispatchWaiting;
        boolean retainedFinalization, routeSlotRequired;
        Set<PedestrianDemandKey> waitingRoutes = Set.of();
        long retryAt;
        long provisioningReviewAfter;
        final List<FrontierV3GeographicTravel.ForecastLeg> dispatchLegs = new ArrayList<>(3);
        long minimumFreightTicks;
        MinimumFreight rejectedFreight;
        Input provisionedInput;
        private ProductionBatchValuation.Preparation rationPreparation;
        private CanonicalOwnerId rationOwner;
        private String rationCostBasis="NOT_VALUED";
        private long rationAsOfTick, rationValidUntilTick;
        private Optional<ProductionBatchValuation.DatedQuote> rationQuote=Optional.empty();
        private Set<String> rationChangedInputs=Set.of();
        private long inquiryCapturedTick=-1, inquiryRequiredByTick;
        private DeliveryCost publishedRationExpense(Candidate choice,ExpeditionProvisioning.Plan plan) {
            // A physical offer can still carry an explicitly estimated price
            // when no finite local costing is available. Neither that estimate
            // nor its publication commissions or supplies absent provisions.
            rationCostBasis="PUBLISHED_ESTIMATE_NO_FINITE_BATCH_QUOTE";
            rationQuote=Optional.empty();
            var life=geometry.bootstrap().ruleset().residentLife();
            var food=life.foods().foods().get(plan.foodKind());
            return GoodsTransportValuation.estimate(life,food,choice.home().rationReplacement(),
                    inquiryCapturedTick < 0 ? input.tick() : inquiryCapturedTick,plan.durationTicks(),choice.crew().size());
        }
        private DeliveryCost rationExpense(Candidate choice, ExpeditionProvisioning.Plan plan) {
            int quantity=plan.foodItems();
            long labour=GoodsTransportValuation.workerTicks(geometry.bootstrap().ruleset().residentLife(),
                    inquiryCapturedTick < 0 ? input.tick() : inquiryCapturedTick,plan.durationTicks(),choice.crew().size());
            if(quantity==0) { rationQuote=Optional.empty();rationCostBasis="NO_PROVISIONS";return new DeliveryCost(FixedScalar.ZERO,labour); }
            var basis=choice.home().replacementBasis().map(value->value.forProduct(plan.foodKind()));
            // Personal supplies belong to this selected crew and are outside
            // the stored-material basis. Credit only its actual carried food.
            int personal = plan.members().values().stream().mapToInt(ExpeditionProvisioning.PersonalSupply::existingFoodItems).sum();
            if (personal > 0) basis = basis.map(value -> {
                var stock = new TreeMap<>(value.stock()); stock.merge(plan.foodKind(), (long) personal, Math::addExact);
                return new ProductionBatchValuation.Basis(value.processes(), stock, value.prices(), value.labour(), value.horizon(), value.costing(), value.labourCalendar());
            });
            // This is dated price advice. Ordinary stock/model changes must not
            // starve its calculation. Resource authority remains with canPrepare
            // and the actual owner admissions. Do not extend a captured quote's
            // existing commercial deadline when inputs refresh.
            if(rationPreparation==null || rationPreparation.quantity()!=quantity || !rationPreparation.item().equals(plan.foodKind())
                    || !choice.home().transport().owner().equals(rationOwner)
                    || input.tick()>=rationValidUntilTick) {
                if(basis.isEmpty()) { rationPreparation=null;return publishedRationExpense(choice,plan); }
                rationPreparation=ProductionBatchValuation.Preparation.forSupply(basis.orElseThrow(),plan.foodKind(),quantity);
                rationOwner=choice.home().transport().owner();
                rationAsOfTick=input.tick();
                rationValidUntilTick=Math.min(input.buyer().quoteExpires(),choice.seller().trade().quoteExpires());
                rationQuote=Optional.empty();
            }
            rationChangedInputs=basis.map(rationPreparation::changedInputs).orElse(Set.of("CURRENT_MODEL_UNAVAILABLE"));
            var result=rationPreparation.advance();
            if(result.isEmpty()) throw ECONOMIC_YIELD;
            if(result.orElseThrow().isEmpty()) { rationPreparation=null;return publishedRationExpense(choice,plan); }
            var quote=result.orElseThrow().orElseThrow();
            rationQuote=Optional.of(new ProductionBatchValuation.DatedQuote(quote,rationAsOfTick,rationValidUntilTick));
            rationCostBasis=quote.fromStock()==0 ? "FINITE_BATCH_EXPENDITURE"
                    : quote.fromStock()==quote.quantity() ? "OWNED_PROVISIONS" : "OWNED_AND_FINITE_NEW_PROVISIONS";
            // Resource price and calendar labour belong to the same dated
            // quote. Re-evaluating only labour at every retry makes an accepted
            // offer disagree with itself after an ordinary tick boundary.
            labour=GoodsTransportValuation.workerTicks(geometry.bootstrap().ruleset().residentLife(),
                    rationAsOfTick,plan.durationTicks(),choice.crew().size());
            return new DeliveryCost(new FixedScalar(quote.expense()),labour);
        }
        private static final class EconomicYield extends RuntimeException {
            EconomicYield() { super(null, null, false, false); }
        }
        private static final EconomicYield ECONOMIC_YIELD = new EconomicYield();
        String lastRefusal = "NONE", gate = "CREATED", routeReason = "NONE";
        Map<String, Object> provisionObservation = Map.of();
        Map<String, Object> valuation = Map.of();
        Priced advice;
        CommercialWait commercialWait;
        long consolidationLimit = Long.MAX_VALUE;
        List<EconomicExportPlanning.SourceSale> consolidationBasis = List.of();
        SupplyPlanner.Demand consolidationNeed;
        CustodyAccount consolidationStock;
        private boolean accumulationChanged(Input current, Candidate choice, long tick) {
            return lastRefusal.equals("WAITING_EXPORT_LOT") && (tick >= consolidationLimit
                    || !Objects.equals(consolidationStock, choice.seller().stock().resources().accounts().get(sourceAccount))
                    || !choice.seller().exportOrders().equals(consolidationBasis)
                    || !Objects.equals(consolidationNeed, current.manufacturing().economy().production()
                            .map(plan -> plan.supply().demands().get(choice.ask().itemKind())).orElse(null)));
        }
        boolean inspecting;
        long nextInspection;
        Task(Input input, Candidate choice, int ordinal, FrontierV3GeographicTravel geography) {
            createdAtTick = input.tick();
            this.geography = geography;
            this.input = input; latestInput = input; geometry = input.geometry();
            tradeId = new SubjectId("trade:group-" + input.buyer().owner().subject().value().replace(':', '-') + "-" + (input.buyer().sequence() + 1));
            missionId = new SubjectId("transport:" + tradeId.value().replace(':', '-'));
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.buyer().owner().subject()),
                    new CommandId("executor:group-trade-plan/" + tradeId.value().replace(':', '/') + "/candidate-" + ordinal));
            candidates = List.of(choice);
        }
        static List<Candidate> choices(Input input) {
            if (input.buyer().quoteExpires() <= input.tick()) return List.of();
            long cash = availableCash(input);
            long inquiry = inquiryCash(input);
            if (inquiry == 0) return List.of();
            var choices = new ArrayList<Candidate>();
            var rosters = new HashMap<CrewLane, List<Participant>>();
            // An ordinary ask may be negotiated after publishing its physical
            // lane. Current affordability gates dispatch, not price discovery.
            for (var seller : input.sellers()) if (seller.trade().quoteExpires() > input.tick())
                for (var ask : seller.trade().intents()) if (ask.side() == GoodsTradeOrder.Side.SELL
                        && input.buyer().permitsPurchaseFrom(seller.trade(), ask.itemKind()))
                    for (var bid : input.buyer().intents()) if (bid.side() == GoodsTradeOrder.Side.BUY && bid.itemKind().equals(ask.itemKind()))
                        for (var home : input.homes()) if (home.transport().job().isEmpty() && (home.transport().owner().subject().equals(seller.trade().owner().subject())
                                || home.transport().owner().subject().equals(input.buyer().owner().subject()))) {
                            addFreightOptions(input, choices, rosters, seller, ask, bid, home, inquiry, false);
                        }
            // Prospective source products share the ordinary journey cursor but are published
            // separately. They can never produce a resource permit or trade job.
            var rules = input.geometry().bootstrap().ruleset().goodsTrade();
            var commodities = rules.policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                    .collect(java.util.stream.Collectors.toMap(GoodsTradeRules.Commodity::itemKind, value -> value));
            for (var bid : input.buyer().intents()) if (bid.side() == GoodsTradeOrder.Side.BUY) {
                var commodity = commodities.get(bid.itemKind());
                if (commodity == null) continue;
                for (var seller : input.sellers()) {
                    if (!seller.sourceCapacity().containsKey(bid.itemKind()) || seller.trade().quoteExpires() <= input.tick()
                            || !input.buyer().permitsPurchaseFrom(seller.trade(), bid.itemKind())) continue;
                    var price = GoodsParticipantPricing.ask(seller.trade().participant(), commodity);
                    if (bid.limit().compareTo(price) < 0 || cash < price.raw()) continue;
                    var ask = new GoodsParticipantPolicy.Intent(bid.itemKind(), GoodsTradeOrder.Side.SELL, Math.min(bid.quantity(), seller.sourceCapacity().get(bid.itemKind())), price);
                    for (var home : input.homes()) if (!home.people().isEmpty() && home.minimumProspectiveRation() && home.transport().job().isEmpty()
                            && (home.transport().owner().subject().equals(seller.trade().owner().subject())
                                || home.transport().owner().subject().equals(input.buyer().owner().subject())))
                        addFreightOptions(input, choices, rosters, seller, ask, bid, home, cash, true);
                }
            }
            return List.copyOf(choices);
        }
        private record CrewLane(SubjectId seller, CanonicalOwnerId home) { }

        private static void addFreightOptions(Input input, List<Candidate> choices, Map<CrewLane, List<Participant>> rosters,
                FrontierV3OwnedTrade.Seller seller, GoodsParticipantPolicy.Intent ask, GoodsParticipantPolicy.Intent bid,
                Home home, long cash, boolean prospective) {
            var people = rosters.computeIfAbsent(new CrewLane(seller.trade().owner().subject(), home.transport().owner()),
                    ignored -> rankedCrew(input, home, provisionalDuration(input, seller, home)));
            int quantity = prospective ? FundedCargoLot.quantity(Math.min(ask.quantity(), bid.quantity()), ask.limit().raw(), 0, cash)
                    : Math.min(ask.quantity(), bid.quantity());
            int wantedSlots = Math.ceilDiv(quantity, 64), slots = 0;
            for (int count = 1; count <= Math.min(UnitGroup.MAX_MEMBERS, people.size()); count++) {
                slots += Math.max(0, freePockets(home.stock().resources(), people.get(count - 1).authority().owner().subject()).size() - 1);
                choices.add(new Candidate(seller, ask, bid, home, people.subList(0, count), Optional.empty(), prospective));
                if (slots >= wantedSlots) break;
            }
            if (!people.isEmpty()) for (var asset : home.transport().assets().values()) if (asset.missionId().isEmpty() && home.assets().containsKey(asset.actorId()))
                choices.add(new Candidate(seller, ask, bid, home, List.of(people.getFirst()), Optional.of(asset), prospective));
        }
        static List<Candidate> bySupplyPriority(Input input, Collection<Candidate> options) {
            if (options.size() < 2) return List.copyOf(options);
            var priorities = priorities(input);
            var bootstrap = input.geometry().bootstrap();
            var buyer = FrontierWorldStateSupport.settlement(bootstrap, input.buyer().owner().subject()).anchor();
            var distances = new HashMap<SubjectId, Long>();
            for (var seller : input.sellers()) {
                var id = seller.trade().owner().subject();
                distances.put(id, buyer.manhattanDistance(FrontierWorldStateSupport.settlement(bootstrap, id).anchor()));
            }
            var readyFood = new HashMap<CanonicalOwnerId, Integer>();
            var missingFood = new HashMap<OptionKey, Integer>();
            for (var choice : options) missingFood.put(OptionKey.of(choice), provisionShortfall(input, choice, readyFood));
            var ordered = options.stream().sorted(Comparator.comparing(Candidate::prospective)
                    .thenComparing(choice -> priorities.get(choice.bid().itemKind()))
                    .thenComparing(choice -> missingFood.get(OptionKey.of(choice)) > 0)
                    .thenComparingLong(choice -> distances.get(choice.seller().trade().owner().subject()))).toList();
            record OfferFamily(SubjectId seller, String item, CanonicalOwnerId organizer) { }
            var seen = new HashSet<OfferFamily>();
            var first = new ArrayList<Candidate>();
            var alternatives = new ArrayList<Candidate>();
            for (var choice : ordered) {
                var family = new OfferFamily(choice.seller().trade().owner().subject(), choice.ask().itemKind(), choice.home().transport().owner());
                // Partitions the same stock-backed offer's crew and vehicle
                // options per independent organizer. A buyer's unprovisioned pickup
                // must not hide a supplier's already provisioned delivery.
                // These alternatives retain their economic order and
                // can use idle room after independent offers get a turn.
                if (!choice.prospective() && seen.add(family)) first.add(choice);
                else alternatives.add(choice);
            }
            first.addAll(alternatives);
            return List.copyOf(first);
        }
        private static int provisionShortfall(Input input, Candidate choice, Map<CanonicalOwnerId, Integer> readyFood) {
            var rules = input.geometry().bootstrap().ruleset();
            var food = rules.residentLife().foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
            var home = choice.home();
            int available = readyFood.computeIfAbsent(home.transport().owner(), ignored -> OwnedStockAvailability.withdrawable(
                    input.geometry().bootstrap(), home.transport().owner().subject(), home.stock().resources(),
                    home.sources().values().stream().map(ResourceStockGenesis.Source::container).toList(), food.itemKind(), true, Map.of(), Optional.empty())
                    .stream().mapToInt(ResourceStorageSelection.Source::quantity).reduce(0, Math::addExact));
            var facts = crewFacts(input, choice, available);
            long duration = provisionalDuration(input, choice.seller(), home);
            int needed = facts.roster().stream().mapToInt(member -> ExpeditionProvisioning.foodToCollect(duration, member.satiety(),
                    member.metabolismPermille(), food, rules.residentLife(), member.existingFoodItems())).reduce(0, Math::addExact);
            // Ordering advice only: exact road, pockets, food claims and crew
            // still require the ordinary preparation/admission checks.
            return Math.max(0, needed - available - sharedFood(choice, food.itemKind()));
        }
        private static Map<String, SupplyPriority> priorities(Input input) {
            return TradeMarketPricing.supplyPriorities(input.geometry().bootstrap().ruleset(),
                    input.manufacturing().economy().production(), input.buyer().intents());
        }
        boolean requiresEconomicPreparation() {
            return selectedPath != null && candidate >= candidates.size();
        }
        Optional<Step> advance(boolean economicPreparation) {
            var budget = PreparationSliceBudget.bounded(8);
            while (budget.tryAcquire()) {
                // Contact discovery must never enter a finite production solve
                // on the ordinary owner-preparation lane. Keep the same cursor
                // and hand its completed road to the forecast dispatcher.
                if (!economicPreparation && requiresEconomicPreparation())
                    return Optional.of(new Step(Optional.empty(), false, Optional.empty(), false, false, Optional.empty(), true));
                var result = one(); if (result.isEmpty()) return Optional.empty();
                if (result.orElseThrow().geographyWait().isPresent() || result.orElseThrow().waitingEconomicDecision()) return result;
                if (result.orElseThrow().waitingDispatch()) return result;
                if (result.orElseThrow().waitingCommercialDecision()) return result;
                if (result.orElseThrow().exhausted()) return result;
            }
            // A CPU yield is still runnable work, not an external dependency or
            // a finished decision. Pekko retains this cursor for its next quantum.
            return Optional.empty();
        }
        Optional<Step> one() {
            try { return onePrepared(); }
            catch (EconomicYield yielded) {
                gate = "WAITING_ECONOMIC_SEARCH";
                return Optional.empty();
            }
            catch (FrontierV3GeographicTravel.Waiting wait) {
                gate = "WAITING_GEOGRAPHIC_FORECAST";
                return Optional.of(new Step(Optional.empty(), false, Optional.empty(), false, false, Optional.of(wait)));
            }
            catch (FrontierV3GeographicTravel.Unavailable unavailable) {
                routeReason = unavailable.status + ":" + unavailable.getMessage();
                lastRefusal = "GEOGRAPHIC_" + unavailable.status;
                if (candidate >= candidates.size()) return Optional.of(new Step(Optional.empty(), true));
                next(); return empty();
            }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                routeReason = wait.status() + ":" + Objects.toString(wait.getMessage(), "");
                if (wait.awaitable()) return Optional.empty();
                if (candidate >= candidates.size()) {
                    lastRefusal = "FINAL_ROUTE_UNAVAILABLE";
                    return Optional.of(new Step(Optional.empty(), true));
                }
                next(); return empty();
            }
        }
        Optional<Step> onePrepared() {
            input = latestInput;
            geometry = input.geometry();
            if (candidate >= candidates.size()) {
                var selected = refreshSelected();
                boolean awaitingDecision = selected.isEmpty() && advice != null && !advice.prospective()
                        && switch (lastRefusal) {
                            case "DELIVERED_PRICE_LIMIT", "NO_FUNDED_CARGO_LOT", "WAITING_PRODUCTION_PORTFOLIO", "WAITING_EXPORT_LOT" -> true;
                            default -> false;
                        };
                if (selected.isEmpty() && lastRefusal.equals("NONE")) lastRefusal = "NO_REACHABLE_CONTACT_PAIR";
                boolean awaitingDispatch = selected.isEmpty() && selectedPath != null && switch (lastRefusal) {
                    case "DISPATCH_HOME_UNAVAILABLE", "DISPATCH_CREW_UNAVAILABLE", "DISPATCH_ASSET_BUSY" -> true;
                    default -> false;
                };
                return Optional.of(new Step(selected, !awaitingDecision && !awaitingDispatch, Optional.ofNullable(advice), awaitingDecision,
                        awaitingDispatch));
            }
            var choice = candidates.get(candidate); var home = choice.home(); var merchandise = choice.seller().stock().resources();
            gate = "FILTERING";
            if (sources == null) {
                int maxLot = Math.min(choice.ask().quantity(), choice.bid().quantity());
                var sourceLots = new HashMap<SubjectId, Integer>();
                for (var source : choice.seller().sources().values()) {
                    var container = source.container();
                    if (!ResourceStorageSelection.permitsWithdrawal(container, choice.seller().trade().owner().subject(),
                            Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) continue;
                    var storage = container.storage().orElseThrow();
                    if (choice.prospective()) {
                        if (storage.filter().accepts(choice.ask().itemKind())) sourceLots.put(container.id(), 0);
                    } else {
                        // One pickup account funds a permit. Several accounts at the
                        // same store cannot be added together for this itinerary.
                        int lot = FungibleResourceCustodySupport.accountsAt(merchandise, storage.endpoint().custody()).stream()
                                .mapToInt(account -> merchandise.unclaimedQuantity(account.id(), choice.seller().trade().owner().subject(),
                                        choice.ask().itemKind())).max().orElse(0);
                        if (lot > 0) sourceLots.put(container.id(), Math.min(maxLot, lot));
                    }
                }
                sources = choice.seller().sources().values().stream().filter(value -> sourceLots.containsKey(value.container().id()))
                        .sorted(Comparator.<ResourceStockGenesis.Source>comparingInt(value -> sourceLots.get(value.container().id()))
                                .reversed().thenComparing(value -> value.container().id())).toList();
                receivers = input.stores().values().stream().filter(value -> ResourceStorageSelection.permits(value.container(), input.buyer().owner().subject(), choice.ask().itemKind(),
                        Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).sorted(Comparator.comparing(value -> value.container().id())).toList();
            }
            // Reject an empty commercial candidate before passages, rendezvous
            // and contact enumeration; it cannot become an executable shipment.
            if (sources.isEmpty() || receivers.isEmpty()) { lastRefusal = sources.isEmpty() ? "NO_SOURCE_STOCK" : "NO_RECEIVING_STORE"; next(); return empty(); }
            // A technical cursor may survive many meals and stock publications.
            // Recheck this necessary zero-distance bound with current stock and
            // time before spending another route slice. Temporary worker use
            // does not erase a road: finalization still selects today's available
            // crew and revalidates the complete real journey.
            if (provisionedInput != input) {
                if (!canFundMinimumFreight(choice)) { lastRefusal = "MINIMUM_FREIGHT_UNFUNDED"; next(); return empty(); }
                provisionedInput = input;
                provisioningReviewAfter = input.tick() + retryInterval(input);
                var currentHome = input.homes().stream().filter(value -> value.transport().owner().equals(home.transport().owner())).findFirst().orElse(null);
                // The historical crew describes the road profile only. Do not
                // consume old food/stock facts or discard a road because no crew
                // can depart now; finalization requires current dispatch facts.
                if (currentHome != null && currentHome.transport().job().isEmpty() && currentHome.people().size() >= choice.crew().size()) {
                    var currentCrew = currentCrew(input, currentHome, choice.crew().size(), new SubjectId(key.command().value()),
                            provisionalDuration(input, choice.seller(), currentHome));
                    var currentChoice = new Candidate(choice.seller(), choice.ask(), choice.bid(), currentHome, currentCrew, choice.asset(), choice.prospective());
                    var facts = provisioning(currentChoice);
                    // Whole-turn provisions are required again at final admission.
                    // Do not consume a route slot for a walking option that fails
                    // even the optimistic distance and a fully nourished crew.
                    if (currentChoice.asset().isEmpty()) {
                        var currentSeller = input.sellers().stream().filter(value -> value.trade().owner().equals(choice.seller().trade().owner())).findFirst().orElse(null);
                        if (currentSeller != null && !currentSeller.sources().isEmpty() && !input.stores().isEmpty()) {
                            long edges = ExpeditionJourneyBounds.minimumCargoLegEdges(storagePositions(currentSeller.sources().values()), storagePositions(input.stores().values()));
                            var fed = facts.roster().stream().map(member -> new ExpeditionProvisioning.Member(member.actorId(),
                                    geometry.bootstrap().ruleset().residentLife().satietyCapacityUnits(), member.metabolismPermille(),
                                    member.occupiedStackSlots(), member.cargoStackSlots(), member.existingFoodItems(), member.existingFoodStackRoom())).toList();
                            var capacity = forecast(input, currentChoice, new ProvisioningFacts(facts.free(), fed, Integer.MAX_VALUE, false), edges, edges, Integer.MAX_VALUE);
                            if (!capacity.feasible()) {
                                var lowerBound = new HashMap<String, Object>();
                                lowerBound.put("basis", "FULL_SATIETY_UNLIMITED_FOOD_MINIMUM_DISTANCE");
                                lowerBound.put("minimumCargoLegEdges", edges);
                                lowerBound.put("durationTicks", capacity.durationTicks());
                                lowerBound.put("members", fed);
                                lowerBound.put("refusal", capacity.refusal());
                                provisionObservation = Map.copyOf(lowerBound);
                                lastRefusal = "MINIMUM_TRANSPORT_" + capacity.refusal();
                                next(); return empty();
                            }
                        }
                    }
                    var minimum = forecast(input, currentChoice, facts, 0, 0, facts.foodAvailable());
                    observeProvisioning(facts, minimum);
                    if (!minimum.feasible() && !canPriceWithoutProvisions(currentChoice, facts, minimum, 0, 0)) {
                        lastRefusal = "MINIMUM_PROVISIONING_" + minimum.refusal();
                        next(); return empty();
                    }
                }
            }
            if (pickup == null) {
                if (source >= sources.size()) { next(); return empty(); }
                var store = sources.get(source);
                var endpoint = store.container().storage().orElseThrow().endpoint();
                gate = "RENDEZVOUS";
                var homePoint = choice.asset().map(TransportAsset::homeStation).orElseGet(() -> {
                    var leader = choice.crew().getFirst().body().location().supportingSurface();
                    return GroupRendezvous.select(journey(choice, Optional.of(leader), endpoint),
                            leader, Set.of(leader), choice.crew().size());
                });
                var knowledge = journey(choice, Optional.of(homePoint), endpoint);
                if (sourcePoints == null) sourcePoints = contacts(store, knowledge);
                var account = FungibleResourceCustodySupport.accountsAt(merchandise, store.container().storage().orElseThrow().endpoint().custody()).stream()
                        .max(Comparator.comparingInt(value -> merchandise.unclaimedQuantity(value.id(), choice.seller().trade().owner().subject(), choice.ask().itemKind()))).orElse(null);
                available = account == null ? 0 : merchandise.unclaimedQuantity(account.id(), choice.seller().trade().owner().subject(), choice.ask().itemKind());
                if (sourcePoints.isEmpty() || !choice.prospective() && available == 0) {
                    nextSource(); return empty();
                }
                gate = "OUTWARD_ROUTE";
                SurfaceAnchor point;
                try { point = estimateLeg(
                        () -> knowledge.forProfile(carrierProfile(choice)).estimateToAny(homePoint, sourcePoints), homePoint, sourcePoints).destination(); }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    if (awaitRoute(wait)) return Optional.empty();
                    nextSource(); return empty();
                }
                routeReason = "GEOGRAPHIC_FORECAST";
                sourceAccount = account == null ? null : account.id();
                pickup = store.container().storage().orElseThrow().endpoint().withStation(point);
                try { validateArrival(choice, pickup, knowledge); }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    pickup = null;
                    if (awaitRoute(wait)) return Optional.empty();
                    sourcePoints.remove(point); sourcePoint++; return empty();
                }
                departure = homePoint;
                return empty();
            }
            if (receiving >= receivers.size()) {
                PedestrianRoutePlanning.retireCompletedReadPhase();
                sourcePoints.remove(pickup.station()); sourcePoint++; pickup = null;
                receiving = 0; receivingPoint = 0; receivingPoints = null; receivingContact = null;
                return empty();
            }
            var receiver = receivers.get(receiving);
            var receiverEndpoint = receiver.container().storage().orElseThrow().endpoint();
            var knowledge = journey(choice, Optional.empty(), pickup, receiverEndpoint);
            if (receivingPoints == null) receivingPoints = contacts(receiver, knowledge);
            if (receivingPoints.isEmpty()) { nextReceiver(); return empty(); }
            if (receivingContact == null) {
                gate = "DELIVERY_ROUTE";
                try {
                    receivingContact = geographicEstimate(pickup.station(), receivingPoints).destination();
                    validateArrival(choice, receiverEndpoint.withStation(receivingContact), knowledge);
                }
                catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                    var rejected = receivingContact; receivingContact = null;
                    if (awaitRoute(wait)) return Optional.empty();
                    if (rejected == null) nextReceiver(); else { receivingPoints.remove(rejected); receivingPoint++; }
                    return empty();
                }
            }
            gate = "RETURN_ROUTE";
            try { estimateLeg(
                    () -> journey(choice, Optional.of(departure), pickup, receiverEndpoint).estimateBetween(receivingContact, departure), receivingContact, List.of(departure)); }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) {
                if (awaitRoute(wait)) return Optional.empty();
                receivingPoints.remove(receivingContact); receivingContact = null; receivingPoint++;
                return empty();
            }
            var endpoint = receiverEndpoint.withStation(receivingContact);
            routeReason = "GEOGRAPHIC_FORECAST";
            // A found road is technical progress, not current economic consent.
            // The original quote/crew may be old after asynchronous route waits.
            // Build the agreement only through refreshSelected on today's inputs.
            selectedPath = new SelectedPath(choice, pickup, endpoint, departure, sourcePoints, receivingPoints);
            // Publish the completed route phase before finite economic valuation.
            // Its continuation owns no new navigation grant; receipts are retained.
            candidate++;
            return Optional.of(new Step(Optional.empty(), false, Optional.empty(), false, false, Optional.empty(), true));
        }
        private boolean canFundMinimumFreight(Candidate choice) {
            if (!homeStockIsSeller(choice)) return true;
            var seller = input.sellers().stream().filter(value -> value.trade().owner().equals(choice.seller().trade().owner()))
                    .findFirst().orElse(null);
            if (seller == null) return true;
            var ask = currentAsk(input, seller, choice, choice.bid());
            if (ask == null) return true;
            if (minimumFreightTicks == 0)
                minimumFreightTicks = ExpeditionJourneyBounds.minimumCargoRoundTrip(geometry.bootstrap().ruleset().expedition(),
                        storagePositions(sources), storagePositions(receivers));
            long cash = choice.prospective() ? availableCash(input) : inquiryCash(input);
            int workers = choice.crew().size();
            long freight = freightExpense(input, choice.home(), minimumFreightTicks, workers);
            // A seller delivery charges freight in cash. The buyer-collection
            // option remains independently eligible and prices its own effort.
            long minimumGoods = choice.prospective() ? ask.limit().raw() : 1;
            boolean funded = FundedCargoLot.quantity(1, minimumGoods, freight, cash) > 0;
            if (!funded) {
                valuation = Map.of("minimumJourneyTicks", minimumFreightTicks, "minimumFreightRaw", freight, "rationReplacementRaw", choice.home().rationReplacement().raw(),
                        "askRaw", ask.limit().raw(), "availableCashRaw", availableCash(input), "inquiryCashRaw", cash);
                var independentOfStock = MinimumFreight.forAvailableTopology(input, seller);
                var broadFreight = freightExpense(input, choice.home(), independentOfStock.journeyTicks(), workers);
                if (FundedCargoLot.quantity(1, minimumGoods, broadFreight, cash) == 0) rejectedFreight = independentOfStock;
            }
            return funded;
        }
        private List<SurfaceAnchor> contacts(ResourceStockGenesis.Source storage, KnownPedestrianRouteKnowledge knowledge) {
            var carrier = knowledge.forProfile(carrierProfile(candidates.get(candidate)));
            return new ArrayList<>(StorageInteractionStations.potential(storage.surface().position(),
                    storage.container().storage().orElseThrow().endpoint().station()).stream()
                    .filter(point -> carrier.surfacesAt(point.x(), point.z()).contains(point) && carrier.clearStation(point)).toList());
        }
        private List<UnitGroup.Member> formation(Candidate choice) {
            var actors = new ArrayList<SubjectId>(); choice.asset().ifPresent(asset -> actors.add(asset.actorId()));
            choice.crew().forEach(person -> actors.add(person.authority().owner().subject()));
            return actors.stream().map(actor -> new UnitGroup.Member(actor,
                    choice.asset().filter(asset -> asset.actorId().equals(actor)).isPresent() ? UnitGroup.Role.CARRIER : UnitGroup.Role.GUIDE,
                    ActorActivityKind.GROUP_MEMBER, missionId)).toList();
        }
        private void validateArrival(Candidate choice, ShipmentEndpoint endpoint, KnownPedestrianRouteKnowledge knowledge) {
            gate = "LOCAL_TERMINAL_APPROACH";
            var exterior = ShipmentEndpointComposition.exteriorApproach(geometry, endpoint);
            GroupFormation.terminalRoute(exterior, endpoint.station(), knowledge.forProfile(carrierProfile(choice)));
            var members = formation(choice);
            var profiles = new HashMap<SubjectId, UnitNavigationProfile>();
            members.forEach(member -> profiles.put(member.actorId(), memberProfile(choice, member.actorId())));
            var key = new TerminalFormation(exterior, members, Map.copyOf(profiles),
                    geometry.bootstrap().ruleset().expedition().formationSpacing());
            var publicKnowledge = KnownPedestrianRouteKnowledge.forFrontier(geometry);
            java.util.function.Function<UnitGroup.Member, UnitNavigationProfile> profile = member -> key.profiles().get(member.actorId());
            java.util.function.BiPredicate<UnitGroup.Member, SurfaceAnchor> parking = (member, point) ->
                    ServiceClearanceRoutes.publicParkingPosition(geometry, profile.apply(member), point);
            var retained = formations.getIfPresent(key);
            if (retained == null || !retained.current(members, publicKnowledge, profile, parking))
                formations.put(key, GroupFormation.prepareStaging(members, exterior, publicKnowledge, key.spacing(), profile, parking));
        }
        private boolean awaitRoute(KnownPedestrianNavigation.RouteUnavailable wait) {
            routeReason = wait.status() + ":" + Objects.toString(wait.getMessage(), "");
            if (wait.awaitable()) return true;
            PedestrianRoutePlanning.retireCompletedReadPhase();
            return false;
        }
        private void nextSource() { source++; sourcePoint = 0; sourcePoints = null; }
        private void nextReceiver() { receiving++; receivingPoint = 0; receivingPoints = null; receivingContact = null; }
        /** Finalization uses current participants, food, pockets, merchandise and quotes.
         * Retain the selected endpoints, not the historical admission requests. */
        Optional<GroupTradeJob> refreshSelected() {
            advice = null;
            if (selectedPath == null) return Optional.empty();
            lastRefusal = "REFRESHING";
            input = latestInput; geometry = input.geometry();
            var prior = selectedPath.choice();
            var home = input.homes().stream().filter(value -> value.transport().owner().equals(prior.home().transport().owner())
                    && value.transport().job().isEmpty()).findFirst().orElse(null);
            var seller = input.sellers().stream().filter(value -> value.trade().owner().equals(prior.seller().trade().owner())
                    && value.trade().quoteExpires() > input.tick()).findFirst().orElse(null);
            if (seller == null || input.buyer().quoteExpires() <= input.tick()) return refuse("TRADING_PARTIES_CHANGED");
            if (home == null) return refuse("DISPATCH_HOME_UNAVAILABLE");
            // Retain a still-available approved crew before ranking replacements.
            // An actually busy person is never taken from their current job.
            if (home.people().size() < prior.crew().size()) return refuse("DISPATCH_CREW_UNAVAILABLE");
            var crew = currentCrew(input, home, prior.crew().size(), new SubjectId(key.command().value()),
                    provisionalDuration(input, seller, home));
            var asset = prior.asset().map(value -> home.transport().assets().get(value.actorId()));
            if (prior.asset().isPresent() && asset.isEmpty()) return refuse("PACK_ASSET_UNAVAILABLE");
            if (asset.isPresent() && (asset.orElseThrow().missionId().isPresent()
                    || !home.assets().containsKey(asset.orElseThrow().actorId()))) return refuse("DISPATCH_ASSET_BUSY");
            var bid = input.buyer().intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.BUY && value.itemKind().equals(prior.bid().itemKind())).findFirst().orElse(null);
            var ask = currentAsk(input, seller, prior, bid);
            if (ask == null || bid == null) return refuse("QUOTE_WITHDRAWN");
            var choice = new Candidate(seller, ask, bid, home, crew, asset, prior.prospective());
            var source = seller.sources().get(selectedPath.pickup().containerId()); var receiver = input.stores().get(selectedPath.receiving().containerId());
            if (source == null || receiver == null || !ResourceStorageSelection.permitsWithdrawal(source.container(), seller.trade().owner().subject(),
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)) || !ResourceStorageSelection.permits(receiver.container(), input.buyer().owner().subject(), ask.itemKind(),
                    Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))) return refuse("STORAGE_PERMISSION_CHANGED");
            pickup = source.container().storage().orElseThrow().endpoint().withStation(selectedPath.pickup().station());
            var endpoint = receiver.container().storage().orElseThrow().endpoint().withStation(selectedPath.receiving().station());
            var homePoint = asset.map(TransportAsset::homeStation).orElse(selectedPath.home());
            var knowledge = journey(choice, Optional.of(homePoint), pickup, endpoint);
            var carrier = knowledge.forProfile(carrierProfile(choice));
            if (!supported(homePoint, knowledge) || !carrier.clearStation(pickup.station()) || !carrier.clearStation(endpoint.station())) return refuse("CONTACT_UNAVAILABLE");
            validateArrival(choice, pickup, knowledge); validateArrival(choice, endpoint, knowledge);
            var merchandise = seller.stock().resources();
            var account = FungibleResourceCustodySupport.accountsAt(merchandise, pickup.custody()).stream()
                    .max(Comparator.comparingInt(value -> merchandise.unclaimedQuantity(value.id(), seller.trade().owner().subject(), ask.itemKind()))).orElse(null);
            available = account == null ? 0 : merchandise.unclaimedQuantity(account.id(), seller.trade().owner().subject(), ask.itemKind());
            if (!choice.prospective() && available == 0) return refuse("NO_SOURCE_STOCK");
            sourceAccount = account == null ? null : account.id();
            dispatchLegs.clear();
            long approach = estimateLeg(
                    () -> confirmContact(journey(choice, Optional.of(homePoint), pickup).forProfile(carrierProfile(choice)), homePoint,
                            selectedPath.pickupContacts(), pickup.station()), homePoint, List.of(pickup.station())).estimatedEdges();
            long delivery = geographicEstimate(pickup.station(), List.of(endpoint.station())).estimatedEdges();
            long returning = estimateLeg(
                    () -> knowledge.forProfile(carrierProfile(choice)).estimateBetween(endpoint.station(), homePoint),
                    endpoint.station(), List.of(homePoint)).estimatedEdges();
            var proposal = prepare(choice, homePoint, endpoint, Math.addExact(approach, delivery), returning);
            if (proposal.isPresent()) geography.checkFundedJourney(dispatchLegs);
            return proposal;
        }
        private static PedestrianRouteEstimate confirmContact(KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor start,
                List<SurfaceAnchor> contacts, SurfaceAnchor selected) {
            var estimate = knowledge.estimateToAny(start, contacts);
            return estimate.destination().equals(selected) ? estimate : knowledge.estimateBetween(start, selected);
        }
        private PedestrianRouteEstimate geographicEstimate(SurfaceAnchor start, List<SurfaceAnchor> targets) {
            var estimate = geography.estimate(FrontierV3GeographicTravel.point(start), targets,
                    geographicReads.get(new GeographicLeg(start, targets), () -> new FrontierV3GeographicTravel.Read(key.owner(), ScheduledExecutionUrgency.BACKGROUND)));
            if (candidate >= candidates.size()) dispatchLegs.add(estimate.leg());
            return new PedestrianRouteEstimate(start, estimate.destination(), estimate.equivalentEdges());
        }
        private PedestrianRouteEstimate estimateLeg(
                java.util.function.Supplier<PedestrianRouteEstimate> local, SurfaceAnchor start, List<SurfaceAnchor> targets) {
            return FrontierV3GeographicTravel.localContacts(start, targets)
                    ? PedestrianRoutePlanning.forLocalTransferEstimate(local) : geographicEstimate(start, targets);
        }
        private KnownPedestrianRouteKnowledge journey(Candidate choice, Optional<SurfaceAnchor> assembly, ShipmentEndpoint... endpoints) {
            var passages = new ArrayList<KnownPedestrianRouteKnowledge.SettlementPassage>();
            for (var endpoint : endpoints) passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint));
            var home = choice.home();
            // Locating and provisioning the current crew is a separate local
            // leg. Changing that crew's rooms cannot change a warehouse road.
            assembly.ifPresent(point -> passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry,
                    home.transport().owner().subject(), point)));
            var terrain = passages.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(geometry)
                    : KnownPedestrianRouteKnowledge.forJourney(geometry, passages);
            return terrain.forProfile(groupProfile(choice));
        }
        private ProvisioningFacts provisioning(Candidate choice) {
            var food = input.geometry().bootstrap().ruleset().residentLife().foods().foods().values().stream()
                    .min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
            int available = provisionSources(choice.home(), choice.home().stock().resources(), food.itemKind()).stream()
                    .mapToInt(ResourceStorageSelection.Source::quantity).reduce(0, Math::addExact);
            return departureFacts(choice, available);
        }
        private ProvisioningFacts departureFacts(Candidate choice, int available) {
            // The quote has not acquired these people or their pocket food.
            // They keep living while independent owners approve the programme.
            // Reserve a load that remains sufficient through that wait.
            return futureDepartureFacts(crewFacts(input, choice, available));
        }
        private Optional<ResourceConsumptionCommitment> consumption(Home home) {
            return ResourceConsumptionPlanning.accepted(home.stock(), missionId)
                    .filter(value -> value.consumer().equals(home.transport().owner()) && value.justification().value().equals(key.command().value()));
        }
        private Set<ResourceCustody.Container> loadingStocks(Candidate choice, ShipmentEndpoint receiving, boolean shared, int amount) {
            var home = choice.home();
            var food = geometry.bootstrap().ruleset().residentLife().foods().foods().values().stream()
                    .min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow().itemKind();
            var sources = new HashSet<ResourceCustody.Container>();
            if (!shared) for (var source : home.sources().values()) {
                var container = source.container();
                container.storage().map(value -> value.endpoint().custody()).filter(ResourceCustody.Container.class::isInstance).map(ResourceCustody.Container.class::cast)
                        .filter(custody -> ShipmentEndpointComposition.withdrawal(geometry.bootstrap(), container, home.transport().owner().subject(), custody, true).isPresent()).ifPresent(sources::add);
                container.productionStation().map(value -> value.custody(ActorContainerItemOrder.StationPort.OUTPUT)).ifPresent(sources::add);
            }
            if (!shared) return Set.copyOf(sources);
            var pinned = consumption(home).filter(value -> value.sources().size() == 1)
                    .flatMap(value -> value.sources().stream().filter(custody -> custody.section().equals(ContainerSectionId.STOCK)).findFirst());
            var preferred = homeStockIsSeller(choice) ? pickup : receiving;
            var options = home.sources().values().stream().filter(source -> ResourceStorageSelection.permits(source.container(),
                            home.transport().owner().subject(), food, Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .map(source -> source.container().storage().orElseThrow().endpoint())
                    .filter(endpoint -> pinned.isEmpty() || pinned.orElseThrow().equals(endpoint.custody()))
                    .sorted(Comparator.comparing((ShipmentEndpoint endpoint) -> !endpoint.containerId().equals(preferred.containerId()))
                            .thenComparing(ShipmentEndpoint::containerId)).toList();
            if (options.isEmpty()) return loadingFailure("NO_ELIGIBLE_LOADING_STORE", 0, 0);
            var stock = new HashMap<ResourceCustody, Integer>();
            for (var source : provisionSources(home, home.stock().resources(), food))
                stock.merge(source.endpoint().custody(), source.quantity(), Math::addExact);
            var loader = home.assets().get(choice.asset().orElseThrow().actorId()).body();
            var origin = loader.location().supportingSurface();
            var passages = options.stream().flatMap(endpoint -> ShipmentEndpointComposition.passages(geometry, endpoint).stream())
                    .distinct().toList();
            var local = PedestrianLocalDeparture.departure(geometry, origin, passages).forOwnedActor(loader);
            var stocked = new LinkedHashMap<SurfaceAnchor, ResourceCustody.Container>();
            var staging = new LinkedHashMap<SurfaceAnchor, ResourceCustody.Container>();
            // Adjacent depot racks share most candidate positions under the same carrier profile.
            var standable = new HashMap<SurfaceAnchor, Boolean>();
            for (var endpoint : options) {
                var source = home.sources().get(endpoint.containerId());
                var points = stock.getOrDefault(endpoint.custody(), 0) >= amount ? stocked : staging;
                for (var point : StorageInteractionStations.potential(source.surface().position(), endpoint.station()))
                    if (standable.computeIfAbsent(point, p -> local.surfacesAt(p.x(), p.z()).contains(p) && local.clearStation(p)))
                        points.putIfAbsent(point, (ResourceCustody.Container) endpoint.custody());
            }
            if (stocked.isEmpty() && staging.isEmpty()) return loadingFailure("NO_LOADING_CONTACT", options.size(), 0);
            var refusals = new ArrayList<String>(2);
            for (var contacts : List.of(stocked, staging)) {
                if (contacts.isEmpty()) continue;
                try {
                    var selected = local.estimateToAny(origin, contacts.keySet()).destination();
                    return Set.of(contacts.get(selected));
                } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                    if (unavailable.awaitable()) throw unavailable;
                    refusals.add(unavailable.status() + ":" + unavailable.getMessage());
                }
            }
            var observed = new HashMap<String, Object>(provisionObservation);
            observed.put("loadingOrigin", origin);
            observed.put("loadingRouteRefusals", List.copyOf(refusals));
            provisionObservation = Map.copyOf(observed);
            return loadingFailure("LOADING_CONTACT_UNREACHABLE", options.size(), stocked.size() + staging.size());
        }
        private Set<ResourceCustody.Container> loadingFailure(String reason, int stores, int contacts) {
            var observed = new HashMap<String, Object>(provisionObservation);
            observed.put("loadingFailure", reason);
            observed.put("eligibleStores", stores);
            observed.put("eligibleContacts", contacts);
            provisionObservation = Map.copyOf(observed);
            return Set.of();
        }
        private ResourceConsumptionCommitment preparation(Candidate choice, ExpeditionProvisioning.Plan forecast,
                Set<ResourceCustody.Container> sources) {
            return new ResourceConsumptionCommitment(missionId, new SubjectId(key.command().value()), choice.home().transport().owner(),
                    forecast.foodKind(), forecast.foodToLoad(), sources, ClaimPurpose.EXPEDITION_SUPPLY);
        }
        private List<ResourceStorageSelection.Source> provisionSources(Home home, FungibleResourceLedger ledger, String food) {
            return OwnedStockAvailability.withdrawable(geometry.bootstrap(), home.transport().owner().subject(), ledger,
                    home.sources().values().stream().map(ResourceStockGenesis.Source::container).toList(), food, true, Map.of(), consumption(home).map(ResourceConsumptionCommitment::use));
        }
        private void observeProvisioning(ProvisioningFacts facts, ExpeditionProvisioning.Plan plan) {
            provisionObservation = Map.of("foodAvailable", facts.foodAvailable(), "foodRequired", plan.foodItems(),
                    "foodToLoad", plan.foodToLoad(), "members", facts.roster(), "durationTicks", plan.durationTicks(),
                    "transport", plan.transport(), "refusal", plan.refusal());
            var bounded = new HashMap<String, Object>(provisionObservation);
            bounded.put("basis", facts.preparing() ? "UNOWNED_DEPARTURE_ENVELOPE" : "CURRENT_DEPARTURE_FACTS");
            provisionObservation = Map.copyOf(bounded);
        }
        /** Price discovery can use a known road and stock while the crew food
         * is being produced. The quote retains no cargo or resource authority. */
        private boolean canPriceWithoutProvisions(Candidate choice, ProvisioningFacts facts,
                ExpeditionProvisioning.Plan plan, long outward, long returning) {
            // Independent local food capacity may prepare the first export's
            // rations too. Requiring ready food before exposing that proposal
            // prevents the economic owner from ever commissioning its preparation.
            // Neither this quote nor the capacity checkpoint permits dispatch.
            return plan.refusal() == ExpeditionProvisioning.Refusal.FOOD_STOCK
                    && (!choice.prospective() || choice.home().independentFoodSupply().capacity()
                        .getOrDefault(plan.foodKind(), 0L) >= plan.foodToLoad())
                    && input.finance().ledger().availableToReserve(input.buyer().owner().subject()).raw() > 0
                    && forecast(input, choice, facts, outward, returning, plan.foodToLoad()).feasible();
        }
        Optional<GroupTradeJob> prepare(Candidate choice, SurfaceAnchor homePoint, ShipmentEndpoint endpoint, long outbound, long returning) {
            var rules = geometry.bootstrap().ruleset(); var policy = rules.expedition(); var life = rules.residentLife();
            var food = life.foods().foods().values().stream().min(Comparator.comparing(FoodCatalog.Food::itemKind)).orElseThrow();
            var facts = provisioning(choice);
            var preliminary = forecast(input, choice, facts, outbound, returning, facts.foodAvailable());
            observeProvisioning(facts, preliminary);
            var loading = preliminary.foodToLoad() == 0 ? Set.<ResourceCustody.Container>of()
                    : loadingStocks(choice, endpoint, choice.asset().isPresent() && preliminary.sharedFoodItems() > 0, preliminary.foodToLoad());
            if (preliminary.foodToLoad() > 0 && loading.isEmpty()) { advice = null; return refuse("NO_CONFIRMED_PROVISION_LOADING_STOCK"); }
            var initialLoading = loading;
            int readyFood = provisionSources(choice.home(), choice.home().stock().resources(), preliminary.foodKind()).stream()
                    .filter(source -> initialLoading.contains(source.endpoint().custody())).mapToInt(ResourceStorageSelection.Source::quantity).sum();
            facts = departureFacts(choice, readyFood);
            var ledger = choice.home().stock().resources();
            gate = "PROVISIONING";
            var planned = forecast(input, choice, facts, outbound, returning, facts.foodAvailable());
            observeProvisioning(facts, planned);
            if (choice.asset().isPresent() && preliminary.sharedFoodItems() > 0) {
                var observed = new HashMap<String, Object>(provisionObservation);
                observed.put("loadingStock", loading.iterator().next().toString());
                provisionObservation = Map.copyOf(observed);
            }
            if (planned.transport() == ExpeditionProvisioning.Transport.PACK_ANIMAL && choice.asset().isEmpty())
                return refuse(PACK_ANIMAL_REQUIRED);
            boolean provisioned = planned.feasible();
            if (!provisioned && planned.refusal() == ExpeditionProvisioning.Refusal.FOOD_STOCK) {
                facts = futureDepartureFacts(facts);
                planned = forecast(input, choice, facts, outbound, returning, facts.foodAvailable());
                if (planned.foodToLoad() > 0) {
                    loading = loadingStocks(choice, endpoint, choice.asset().isPresent() && planned.sharedFoodItems() > 0, planned.foodToLoad());
                    if (loading.isEmpty()) { advice = null; return refuse("NO_CONFIRMED_PROVISION_LOADING_STOCK"); }
                    var selectedLoading = loading;
                    readyFood = provisionSources(choice.home(), choice.home().stock().resources(), planned.foodKind()).stream()
                            .filter(source -> selectedLoading.contains(source.endpoint().custody())).mapToInt(ResourceStorageSelection.Source::quantity).sum();
                    facts = new ProvisioningFacts(facts.free(), facts.roster(), readyFood, true);
                    planned = forecast(input, choice, facts, outbound, returning, readyFood);
                }
                observeProvisioning(facts, planned);
                if (planned.transport() == ExpeditionProvisioning.Transport.PACK_ANIMAL && choice.asset().isEmpty())
                    return refuse(PACK_ANIMAL_REQUIRED);
            }
            var forecast = planned;
            var free = facts.free(); var roster = facts.roster();
            if (!provisioned && !canPriceWithoutProvisions(choice, facts, forecast, outbound, returning))
                return refuse("PROVISIONING_" + forecast.refusal());
            var foodLoad = provisioned ? supplies(choice, forecast, free, loading).orElse(null)
                    : new ExpeditionSupplyPlanning.Loads(List.of(), ledger);
            if (foodLoad == null) { lastRefusal = "PROVISION_SOURCE_OR_CAPACITY"; return Optional.empty(); }
            var supplies = foodLoad.orders();
            for (var order : supplies) if (order.actorSlot() instanceof ActorItemSlot.Pocket pocket) free.get(order.actorId()).remove(pocket);
            if (!provisioned) for (var member : forecast.members().values()) {
                var pockets = free.get(member.actorId());
                int reserved = Math.min(pockets.size(), Math.ceilDiv(member.loadFoodItems(), 64));
                pockets.subList(0, reserved).clear();
            }
            var sourceLedger = homeStockIsSeller(choice) ? foodLoad.remaining() : choice.seller().stock().resources();
            int availableCargo = choice.prospective() ? choice.ask().quantity() : sourceLedger.accounts().containsKey(sourceAccount)
                    ? sourceLedger.unclaimedQuantity(sourceAccount, choice.seller().trade().owner().subject(), choice.ask().itemKind()) : 0;
            if (!provisioned && homeStockIsSeller(choice) && choice.ask().itemKind().equals(food.itemKind()))
                availableCargo = Math.max(0, availableCargo - forecast.foodToLoad());
            var carriers = new ArrayList<Map.Entry<SubjectId, ActorItemSlot>>();
            if (choice.asset().isPresent()) {
                var asset = choice.asset().orElseThrow(); int occupied = ledger.accounts().values().stream().filter(account -> account.custody().equals(new ResourceCustody.Container(asset.containerId())))
                        .mapToInt(account -> Math.ceilDiv(account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), 64)).sum();
                int foodSlots = provisioned ? ExpeditionSupplyPlanning.stackSlots(supplies, asset.actorId()) : Math.ceilDiv(forecast.sharedFoodItems(), 64);
                int slots = policy.packLoadSlots(asset.stackSlots() - occupied) - foodSlots;
                for (int i = 0; i < slots; i++) carriers.add(Map.entry(asset.actorId(), new ActorItemSlot.AttachedStorage(asset.containerId())));
            } else free.forEach((actor, slots) -> slots.forEach(slot -> carriers.add(Map.entry(actor, slot))));
            int quantity = Math.min(Math.min(availableCargo, Math.min(choice.ask().quantity(), choice.bid().quantity())), Math.min(ResourceCargoState.MAX_PARCELS, carriers.size()) * 64);
            if (quantity < 1) return refuse("NO_CARGO_CAPACITY");
            boolean collection = choice.home().transport().owner().subject().equals(input.buyer().owner().subject());
            var foodPrice = choice.home().rationReplacement();
            var expense = rationExpense(choice,forecast);
            // Both owned itineraries include pickup and delivery in outbound.
            // The crew's return still consumes provisions and labour.
            long deliveryTicks = policy.plannedDuration(outbound, 0);
            long labour = Math.multiplyExact(expense.workerTicks(), rules.goodsTrade().supplyPlanning().sourcing().orElseThrow().labourValuePerTick());
            long availableCash = input.finance().ledger().availableToReserve(input.buyer().owner().subject()).raw();
            long freightCash = collection ? 0 : expense.resourceExpense().raw();
            // Retain physical capacity before testing the current price. An
            // unaffordable ask can still be lowered in response to this demand.
            // The command already has a validated namespace and identifies this
            // candidate. Reuse it without nesting namespaces or extending its path.
            var market = new TradeMarketPricing.Offer(new SubjectId(key.command().value()), input.buyer().owner().subject(),
                    choice.seller().trade().owner().subject(), choice.home().transport().owner().subject(), choice.ask().itemKind(), quantity,
                    choice.ask().limit(), expense, collection, deliveryTicks, input.tick(),
                    Math.min(Math.min(input.buyer().quoteExpires(),choice.seller().trade().quoteExpires()),
                            rationQuote.map(ProductionBatchValuation.DatedQuote::validUntilTick).orElse(Long.MAX_VALUE)),
                    provisioned ? ProcurementSelection.Departure.READY : ProcurementSelection.Departure.DEFERRED);
            var occupancy = new TreeMap<SubjectId, Long>();
            long busyTicks = forecast.durationTicks();
            forecast.members().keySet().forEach(person -> occupancy.put(person, busyTicks));
            var personalLoads = new TreeMap<SubjectId, Integer>();
            forecast.members().forEach((person, supply) -> personalLoads.put(person, supply.loadFoodItems()));
            market = market.requiring(new TradeMarketPricing.Requirements(forecast.foodToLoad() == 0 ? Optional.empty()
                    : Optional.of(preparation(choice, forecast, loading)), occupancy, personalLoads,
                    choice.asset().map(asset -> ContainerResourceAccounts.id(new ResourceCustody.Container(asset.containerId()))), forecast.sharedFoodItems()));
            market = honorAcceptedGoodsPrice(choice.home().acceptedOperation(), market, input.tick());
            var declaredQuote = market;
            var approvalChanges = approvalChanges(choice.home().acceptedOperation(), declaredQuote, input.tick());
            var approval = choice.home().acceptedOperation().filter(operation -> approvalChanges.isEmpty());
            market = market.organizationApproved(approval.isPresent());
            if (approval.isPresent()) market = market.lot(Math.min(market.quantity(), approval.orElseThrow().quantity()));
            var sourcing = rules.goodsTrade().supplyPlanning().sourcing().orElseThrow();
            long tripCost=Math.addExact(expense.resourceExpense().raw(),labour);
            // Publish the finite inquiry before the buyer chooses its portfolio.
            // Re-solving the entire buyer here duplicates its owner and hides
            // this very offer from that owner's aggregate market.
            if(inquiryCapturedTick<0) {
                inquiryCapturedTick=input.tick();
                inquiryRequiredByTick=Math.addExact(input.tick(),Math.addExact(deliveryTicks,input.manufacturing().window().ticks()));
            }
            long requiredBy=inquiryRequiredByTick;
            if(requiredBy<=input.tick()) return refuse("INQUIRY_HORIZON_EXPIRED");
            int preparationLot=market.affordableQuantity(quantity,availableCash);
            if(forecast.foodToLoad()>0 && preparationLot>0
                    && (!choice.prospective() || market.invoice(preparationLot)/preparationLot<=choice.bid().limit().raw()))
                market=market.preparing(preparation(choice,forecast,loading),requiredBy-input.tick());
            valuation=Map.of("counterfactualRequired",false,"inquiryCapturedTick",inquiryCapturedTick,
                    "inquiryRequiredByTick",requiredBy);
            var pricedFacts=new HashMap<String,Object>(valuation);
            pricedFacts.put("resourceExpenseRaw",expense.resourceExpense().raw());
            pricedFacts.put("organizerApprovalChanged",approvalChanges);
            pricedFacts.put("rationQuantity",forecast.foodItems());pricedFacts.put("rationCostBasis",rationCostBasis);
            rationQuote.ifPresent(quote -> pricedFacts.put("rationFromStock",quote.quote().fromStock()));
            pricedFacts.put("rationChangedInputs",rationChangedInputs);
            rationQuote.ifPresent(quote->{pricedFacts.put("rationAsOfTick",quote.asOfTick());pricedFacts.put("rationValidUntilTick",quote.validUntilTick());});
            valuation=Map.copyOf(pricedFacts);
            advice = new Priced(market, choice.ask(), choice.bid(), choice.crew().stream().map(person -> person.authority().owner().subject()).toList(),
                    choice.asset().map(TransportAsset::actorId), sourceAccount, endpoint.containerId(), supplies, input.buyer().sequence(), choice.prospective(), pickup.containerId(), market.preparation(), groupProfile(choice),
                        outbound, returning, requiredBy, foodPrice,rationQuote).requalifyPreparation(input);
            if (!provisioned) {
                return refuse("PROVISIONING_" + forecast.refusal());
            }
            quantity = fundedQuantity(quantity, market.goods().raw(), freightCash, availableCash);
            if (quantity < 1) { lastRefusal = "NO_FUNDED_CARGO_LOT"; return Optional.empty(); }
            var unitPrice = collection ? market.goods() : market.goods().plus(expense.unitCharge(market.goods(), market.goods().multiply(quantity)));
            valuation = Map.of("quantity", quantity, "workers", roster.size(), "journeyTicks", forecast.durationTicks(),
                    "askRaw", market.goods().raw(), "bidRaw", choice.bid().limit().raw(), "unitPriceRaw", unitPrice.raw(),
                    "resourceExpenseRaw", expense.resourceExpense().raw(), "labourRaw", labour,
                    "seller", choice.seller().trade().owner().subject().value(), "item", choice.ask().itemKind());
            if (choice.prospective() && unitPrice.compareTo(choice.bid().limit()) > 0) { lastRefusal = "DELIVERED_PRICE_LIMIT"; return Optional.empty(); }
            if (choice.prospective()) return refuse("PROSPECTIVE_SOURCE_EXPORT");
            gate = "MAKE_OR_BUY";
            var item = choice.ask().itemKind();
            var selected = input.manufacturing().economy().purchase(item);
            var line = selection(input.selections(), market.reference().value());
            long accepted = Math.min(selected.quantity(), line.map(SourcingMarket.Selection::quantity).orElse(0L));
            long budget = Math.min(selected.spending(), line.map(SourcingMarket.Selection::cash).orElse(0L));
            long demand = accepted;
            var valued = new HashMap<String, Object>(valuation);
            valued.put("preferredPurchase", demand);
            valued.put("counterfactualRequired", false);
            valued.put("organizerApprovalChanged",approvalChanges);
            valued.put("acceptedGoodsRaw", choice.home().acceptedOperation().map(value -> value.goods().raw()).orElse(0L));
            valued.put("currentAskRaw", choice.ask().limit().raw());
            valued.put("acceptedPurchase", accepted);
            valued.put("acceptedSpendingRaw", budget);
            var approved = approval.filter(operation -> operation.quantity() == accepted);
            valued.put("portfolioGate", accepted == 0 ? "PURCHASE_NOT_SELECTED"
                    : approved.isEmpty() ? "ORGANIZER_NOT_ACCEPTED"
                    : forecast.foodToLoad() > 0 && consumption(choice.home()).isEmpty() ? "PROVISIONS_NOT_ALLOCATED" : "ACCEPTED");
            valued.put("productionPlanSequence", input.manufacturing().economy().production().map(SettlementProductionPlan::sequence).orElse(0L));
            valued.put("selectedQuantity", selected.quantity());
            valued.put("selectedSpendingRaw", selected.spending());
            valued.put("offer", market.reference().value());
            valued.put("rationQuantity",forecast.foodItems());
            valued.put("rationCostBasis",rationCostBasis);
            rationQuote.ifPresent(quote->{valued.put("rationAsOfTick",quote.asOfTick());valued.put("rationValidUntilTick",quote.validUntilTick());});
            valued.put("rationChangedInputs",rationChangedInputs);
            valuation = Map.copyOf(valued);
            // The ready route is the source of the portfolio's market input.
            // Preserve it while that owner decides whether to fund this lot.
            if (accepted == 0 || approved.isEmpty()
                    || forecast.foodToLoad() > 0 && consumption(choice.home()).isEmpty())
                return refuse("WAITING_PRODUCTION_PORTFOLIO");
            quantity = Math.toIntExact(Math.min(quantity, demand));
            quantity = fundedQuantity(quantity, market.goods().raw(), freightCash, Math.min(budget, availableCash));
            if (quantity != accepted) return refuse("WAITING_PRODUCTION_PORTFOLIO");
            if (!collection) {
                unitPrice = market.goods().plus(expense.unitCharge(market.goods(), market.goods().multiply(quantity)));
            }
            if (input.tick() < consolidationLimit && !choice.seller().exportOrders().isEmpty()) {
                var need = input.manufacturing().economy().production().orElseThrow().supply().require(item);
                int capacity = Math.min(choice.bid().quantity(), Math.min(ResourceCargoState.MAX_PARCELS, carriers.size()) * 64);
                long otherPurchases = input.selections().stream().filter(other -> !other.offer().equals(line.orElseThrow().offer()))
                        .mapToLong(SourcingMarket.Selection::cash).reduce(0L, Math::addExact);
                long lotCash = Math.max(0, availableCash - otherPurchases);
                var release = EconomicExchangePlanning.consolidationRelease(market, quantity, capacity, lotCash,
                        forecast.durationTicks(), need, input.manufacturing().window().ticks(), input.tick(),
                        choice.seller().exportOrders(), sourcing.labourValuePerTick());
                if (release.isPresent() && release.getAsLong() <= consolidationLimit) {
                    // Repricing or a sliding production estimate may shorten the
                    // first wait, but cannot postpone this departure indefinitely.
                    consolidationLimit = Math.min(consolidationLimit, release.getAsLong());
                    consolidationBasis = choice.seller().exportOrders();
                    consolidationStock = choice.seller().stock().resources().accounts().get(sourceAccount);
                    consolidationNeed = need;
                    var waiting = new HashMap<String, Object>(valuation);
                    waiting.put("releaseByTick", consolidationLimit);
                    valuation = Map.copyOf(waiting);
                    return refuse("WAITING_EXPORT_LOT");
                }
            }
            var admissions = new LinkedHashMap<SubjectId, ResidentAuthorityChange.Acquire>(); var members = new ArrayList<UnitGroup.Member>();
            var participants = new ArrayList<>(choice.crew()); choice.asset().ifPresent(asset -> participants.addFirst(choice.home().assets().get(asset.actorId())));
            for (var person : participants) {
                var authority = person.authority(); var request = new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(choice.home().transport().owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE,
                        authority.acceptedSequences().getOrDefault(choice.home().transport().owner(), 0L) + 1), authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution),
                        new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, missionId, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()),
                        authority.current().isEmpty() ? ResidentAuthorityChange.Admission.VACANT : ResidentAuthorityChange.Admission.REPLACE, Optional.empty()); admissions.put(authority.owner().subject(), request);
                members.add(new UnitGroup.Member(authority.owner().subject(), choice.asset().filter(asset -> asset.actorId().equals(authority.owner().subject())).isPresent()
                        ? UnitGroup.Role.CARRIER : UnitGroup.Role.GUIDE, ActorActivityKind.GROUP_MEMBER, missionId));
            }
            var cargo = new ArrayList<ResourceCargoPermit>(); var cargoSlots = new LinkedHashMap<SubjectId, ActorItemSlot>(); int remaining = quantity;
            for (int index = 0; remaining > 0; index++) {
                int count = Math.min(64, remaining); var portion = FungibleResourceCustodySupport.selectAtAccount(sourceLedger, sourceAccount, choice.seller().trade().owner().subject(), choice.ask().itemKind(), count).orElseThrow();
                var delivery = new SubjectId("parcel:" + tradeId.value().replace(':', '-') + "-" + index); var carrier = carriers.get(index); var request = admissions.get(carrier.getKey());
                var claim = new ClaimAllocation(new SubjectId("claim:" + delivery.value().replace(':', '-')), missionId, choice.seller().trade().owner().subject(), choice.ask().itemKind(), count, portion.lotQuantities(), ClaimPurpose.GOODS_TRADE);
                var splits = new HashMap<SubjectId, SubjectId>(); int lotIndex = 0;
                for (var lot : portion.lotQuantities().keySet().stream().sorted().toList()) splits.put(lot, new SubjectId("lot:" + delivery.value().replace(':', '-') + "-" + lotIndex++));
                cargo.add(new ResourceCargoPermit(delivery, choice.seller().stock().owner(), input.destination().owner(), new ResidentAuthorityState.Grant(request, request.successor()), sourceAccount,
                        new SubjectId("custody:" + delivery.value().replace(':', '-')), claim, pickup, endpoint, splits,
                        carrier.getValue() instanceof ActorItemSlot.AttachedStorage attached ? Optional.of(attached.containerId()) : Optional.empty()));
                cargoSlots.put(delivery, carrier.getValue()); sourceLedger = reserved(sourceLedger, sourceAccount, claim); remaining -= count;
            }
            // Re-run the existing capacity policy with the final actual cargo allocation.
            var initialForecast = forecast;
            var finalRoster = roster.stream().map(person -> new ExpeditionProvisioning.Member(person.actorId(), person.satiety(), person.metabolismPermille(), person.occupiedStackSlots()
                    + Math.max(0, ExpeditionSupplyPlanning.stackSlots(supplies, person.actorId()) - Math.ceilDiv(initialForecast.members().get(person.actorId()).loadFoodItems(), 64)),
                    choice.asset().isPresent() ? 0 : (int) cargo.stream().filter(permit -> permit.actor().equals(person.actorId())).count(), person.existingFoodItems(), person.existingFoodStackRoom())).toList();
            int assetSlots = choice.asset().map(asset -> asset.stackSlots() - ledger.accounts().values().stream().filter(account -> account.custody().equals(new ResourceCustody.Container(asset.containerId())))
                    .mapToInt(account -> Math.ceilDiv(account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), 64)).sum()
                    - Math.max(0, ExpeditionSupplyPlanning.stackSlots(supplies, asset.actorId()) - Math.ceilDiv(initialForecast.sharedFoodItems(), 64))).orElse(0);
            if (choice.asset().isPresent() && assetSlots < 1) return refuse("NO_PACK_CARGO_CAPACITY");
            forecast = choice.asset().isPresent() ? ExpeditionProvisioning.planWithAsset(finalRoster, outbound, returning, cargo.size(), facts.foodAvailable(), assetSlots, facts.preparing() ? 0 : sharedFood(choice, food.itemKind()),
                food, life, policy)
                    : ExpeditionProvisioning.plan(finalRoster, outbound, returning, cargo.size(), facts.foodAvailable(), false, food, life, policy);
            if (!forecast.feasible()) {
                observeProvisioning(facts, forecast);
                return refuse("FINAL_PROVISIONING_" + forecast.refusal());
            }
            var unitGroup = new UnitGroup(new SubjectId("group:" + missionId.value().replace(':', '-')), new UnitGroup.Mission(UnitGroup.MissionKind.TRANSPORT, missionId), members,
                    UnitGroup.Formation.COLUMN, UnitGroup.Phase.READY, 1, 0, Optional.empty());
            var proposal = new TransportJob(missionId, input.buyer().owner(), tradeId, collection ? TransportOrganization.Itinerary.DESTINATION_COLLECTION : TransportOrganization.Itinerary.SOURCE_DELIVERY,
                    unitGroup, admissions, Map.of(), choice.asset().map(asset -> asset.reserve(missionId)), homePoint, pickup.station(), endpoint.station(), forecast, supplies, cargo, cargoSlots,
                    TransportJob.Phase.ADMITTING, 0, 1);
            if (forecast.foodToLoad() > 0 && consumption(choice.home()).isPresent()) proposal = proposal.consumption(preparation(choice, forecast, loading));
            var deal = new TradeAgreement(tradeId, input.buyer().owner(), input.buyer().participant().party(), choice.seller().trade().owner(), choice.seller().trade().participant().party(), choice.ask().itemKind(), quantity,
                    unitPrice, new FixedScalar(tripCost), input.buyer().sequence() + 1, input.tick(), Math.min(input.buyer().quoteExpires(), choice.seller().trade().quoteExpires()),
                    new TradeAgreement.Group(choice.home().transport().owner(), missionId, cargo.stream().map(ResourceCargoPermit::delivery).toList(), OptionalLong.of(deliveryTicks)));
            return Optional.of(new GroupTradeJob(deal, proposal, GroupTradeJob.Phase.RESERVING_TRANSPORT, 0, deal.sequence(), 1));
        }
        private static int fundedQuantity(int limit, long ask, long freight, long balance) {
            int quantity = FundedCargoLot.quantity(limit, ask, freight, balance);
            while (quantity > 0 && Math.multiplyExact(quantity, Math.addExact(ask, Math.ceilDiv(freight, quantity))) > balance) quantity--;
            return quantity;
        }
        private static boolean homeStockIsSeller(Candidate choice) {
            return choice.home().stock().owner().equals(choice.seller().stock().owner());
        }
        boolean deferredQuote() {
            // A failed refresh may have no replacement advice. The accepted
            // consumer still needs this exact continuation/key to use its food.
            return advice != null && advice.offer().departure() == ProcurementSelection.Departure.DEFERRED
                    || lastRefusal.equals("PROVISION_SOURCE_OR_CAPACITY")
                        && latestInput.homes().stream().anyMatch(home -> consumption(home).isPresent());
        }
        boolean dispatchAvailable(Input current) {
            var choice = candidates.getFirst();
            return current.homes().stream().anyMatch(home -> home.transport().owner().equals(choice.home().transport().owner())
                    && home.transport().job().isEmpty() && home.people().size() >= choice.crew().size()
                    && choice.asset().map(asset -> home.assets().containsKey(asset.actorId())
                        && Optional.ofNullable(home.transport().assets().get(asset.actorId())).filter(value -> value.missionId().isEmpty()).isPresent()).orElse(true));
        }
        private Optional<GroupTradeJob> refuse(String reason) {
            lastRefusal = reason;
            return Optional.empty();
        }
        CandidateOutcome outcome(Step step) {
            var phase = switch (lastRefusal) {
                case "WAITING_PRODUCTION_PORTFOLIO" -> "AWAITING_PORTFOLIO";
                case "WAITING_EXPORT_LOT" -> "AWAITING_SOURCE_OUTPUT";
                default -> "AWAITING_PRICE";
            };
            return outcome(step.job().isPresent() ? "READY" : step.waitingCommercialDecision() ? phase : "REFUSED",
                    step.job().isPresent() ? "" : lastRefusal);
        }
        CandidateOutcome outcome(String phase, String reason) {
            var choice = candidates.getFirst();
            return new CandidateOutcome(choice.seller().trade().owner().subject(), choice.home().transport().owner().subject(),
                    choice.ask().itemKind(), choice.crew().size(), choice.asset().isPresent(), choice.prospective(), phase, reason,
                    routeReason, choice.ask().limit().raw(), choice.bid().limit().raw(), provisionObservation, valuation);
        }

        Optional<ExpeditionSupplyPlanning.Loads> supplies(Candidate choice, ExpeditionProvisioning.Plan forecast,
                Map<SubjectId, List<ActorItemSlot.Pocket>> free, Set<ResourceCustody.Container> loading) {
            var home = choice.home(); var ledger = home.stock().resources();
            var needs = new ArrayList<ExpeditionSupplyPlanning.LoadNeed>();
            for (var person : choice.crew()) {
                var actor = person.authority().owner().subject(); var supply = forecast.members().get(actor);
                if (supply.loadFoodItems() > 0) needs.add(new ExpeditionSupplyPlanning.LoadNeed(actor, supply.loadFoodItems(), new ArrayList<ActorItemSlot>(free.get(actor))));
            }
            choice.asset().filter(asset -> forecast.sharedFoodItems() > 0).ifPresent(asset -> {
                int occupied = ledger.accounts().values().stream().filter(account -> account.custody().equals(new ResourceCustody.Container(asset.containerId())))
                        .mapToInt(account -> Math.ceilDiv(account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(), 64)).sum();
                var slots = java.util.stream.IntStream.range(0, Math.max(0, asset.stackSlots() - occupied))
                        .mapToObj(ignored -> (ActorItemSlot) new ActorItemSlot.AttachedStorage(asset.containerId())).toList();
                needs.add(new ExpeditionSupplyPlanning.LoadNeed(asset.actorId(), forecast.sharedFoodItems(), slots));
            });
            var origins = new HashMap<SubjectId, SurfaceAnchor>();
            var previousPickups = new HashMap<SubjectId, ShipmentEndpoint>();
            var sourceProbes = new ArrayList<Map<String, Object>>();
            int[] probeCount = {0};
            var loads = ExpeditionSupplyPlanning.allocateLoads(missionId, home.transport().owner().subject(), forecast.foodKind(), ledger, needs, Map.of(), consumption(home).map(ResourceConsumptionCommitment::use), (need, allocated) -> {
                var options = new ArrayList<>(provisionSources(home, allocated, forecast.foodKind()).stream()
                        .filter(value -> loading.contains(value.endpoint().custody()))
                        .filter(value -> need.slots().size() > 1 || Math.min(64, value.quantity()) >= need.quantity()).toList());
                options.sort(Comparator.<ResourceStorageSelection.Source>comparingInt(value -> value.quantity() >= need.quantity() ? 0 : 1)
                        .thenComparingInt(value -> value.quantity() >= need.quantity() ? value.quantity() : -value.quantity())
                        .thenComparing(value -> value.endpoint().containerId()).thenComparing(ResourceStorageSelection.Source::accountId));
                var person = choice.crew().stream().filter(value -> value.authority().owner().subject().equals(need.actor())).findFirst().orElse(home.assets().get(need.actor()));
                var origin = origins.getOrDefault(need.actor(), person.body().location().supportingSurface());
                for (var option : options) {
                    probeCount[0]++;
                    var endpoint = option.endpoint();
                    var passages = new ArrayList<>(ShipmentEndpointComposition.passages(geometry, endpoint));
                    var previous = previousPickups.get(need.actor());
                    if (previous != null) for (var passage : ShipmentEndpointComposition.passages(geometry, previous))
                        if (!passages.contains(passage)) passages.add(passage);
                    var local = person.authority().profile().map(profile -> PedestrianLocalDeparture.forOwnedResident(geometry, profile, person.body(), passages))
                            .orElseGet(() -> PedestrianLocalDeparture.departure(geometry, origin, passages).forOwnedActor(person.body()));
                    var contacts = endpoint instanceof ShipmentEndpoint.ProductionPort station
                            ? ProductionInteractionStations.potential(station.spec(), person.body().location().navigationProfile())
                            : StorageInteractionStations.potential(home.sources().get(endpoint.containerId()).surface().position(), endpoint.station());
                    int standable = 0, refused = 0;
                    for (var point : contacts) {
                        if (!local.surfacesAt(point.x(), point.z()).contains(point) || !local.clearStation(point)) continue;
                        standable++;
                        try {
                            local.plannedBetween(origin, point); origins.put(need.actor(), point);
                            var selected = endpoint instanceof ShipmentEndpoint.ProductionPort ? endpoint : endpoint.withStation(point);
                            previousPickups.put(need.actor(), selected);
                            if (sourceProbes.size() < 8) sourceProbes.add(Map.of("actor", need.actor().value(), "remaining", need.quantity(),
                                    "slots", need.slots().size(), "account", option.accountId().value(), "quantity", option.quantity(), "result", "SELECTED"));
                            return Optional.of(new ResourceStorageSelection.Source(selected, option.accountId(), option.quantity(), point));
                        } catch (KnownPedestrianNavigation.RouteUnavailable wait) { if (wait.awaitable()) throw wait; refused++; }
                    }
                    if (sourceProbes.size() < 8) sourceProbes.add(Map.of("actor", need.actor().value(), "remaining", need.quantity(),
                            "slots", need.slots().size(), "account", option.accountId().value(), "quantity", option.quantity(),
                            "contacts", contacts.size(), "standable", standable, "refusedRoutes", refused, "result", "NO_REACHABLE_CONTACT",
                            "profile", person.body().location().navigationProfile().toString()));
                }
                return Optional.empty();
            });
            if (loads.isEmpty()) {
                var observed = new HashMap<String, Object>(provisionObservation);
                observed.put("loadFailure", Map.of("quote", key.command().value(), "stockRevision", home.stock().revision(),
                        "consumer", consumption(home).map(value -> value.use().toString()).orElse("UNCLAIMED"),
                        "needs", needs.stream().map(need -> Map.of("actor", need.actor().value(), "quantity", need.quantity(), "slots", need.slots().size())).toList(),
                        "sourceProbes", List.copyOf(sourceProbes), "sourceProbeCount", probeCount[0], "sourceProbesTruncated", probeCount[0] > sourceProbes.size()));
                provisionObservation = Map.copyOf(observed);
            }
            return loads;
        }
        private static boolean supported(SurfaceAnchor point, KnownPedestrianRouteKnowledge knowledge) { return knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point); }
        void next() { rationQuote=Optional.empty(); rationChangedInputs=Set.of(); rationAsOfTick=0; rationValidUntilTick=0; rationPreparation=null; rationOwner=null; rationCostBasis="NOT_VALUED"; inquiryCapturedTick=-1;
            inquiryRequiredByTick=0; geographicReads = new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(4); PedestrianRoutePlanning.retireCompletedReadPhase(); candidate++; minimumFreightTicks = 0; source = 0;
            sourcePoint = 0; receiving = 0; receivingPoint = 0; sources = null; receivers = null; sourcePoints = null; receivingPoints = null; pickup = null; receivingContact = null; departure = null; }
        Optional<Step> empty() { return Optional.of(new Step(Optional.empty(), false)); }
    }
    private final Runnable ready;
    private FrontierV3GeographicTravel geography;
    private final java.util.function.Consumer<SubjectId> economyChanged;
    // Each quote/dispatch option owns only its pure cursor and route subscriptions.
    // They share the settlement's existing serial Pekko owner and CPU budget.
    private List<Task> tasks = List.of();
    private Task task, selectedTask;
    private Input basis, currentInput;
    private final Map<String, Priced> prices = new LinkedHashMap<>();
    private long priceRevision;
    long priceRevision() { return priceRevision; }
    /** Immutable publisher-local values; every changed price entry invalidates
     * this image even if its public price revision did not change. */
    private record PriceImage(List<Priced> all, List<Priced> purchases, List<Priced> exports,
            Map<SubjectId, Long> relevantUntil, Set<SubjectId> organizers) { }
    private PriceImage priceImage;
    private PriceImage priceImage() {
        if (priceImage != null) return priceImage;
        var all = List.copyOf(prices.values());
        var purchases = new ArrayList<Priced>(); var exports = new ArrayList<Priced>();
        var relevant = new HashMap<SubjectId, Long>(); var organizers = new HashSet<SubjectId>();
        for (var term : all) {
            var offer = term.offer();
            relevant.merge(term.prospective() ? offer.seller() : offer.buyer(), offer.expires(), Math::max);
            relevant.merge(offer.organizer(), offer.expires(), Math::max);
            organizers.add(offer.organizer());
            if (!term.prospective()) purchases.add(term);
            else if (offer.departure() == ProcurementSelection.Departure.READY || offer.preparation().isPresent()) exports.add(term);
        }
        priceImage = new PriceImage(all, List.copyOf(purchases), List.copyOf(exports), Map.copyOf(relevant), Set.copyOf(organizers));
        return priceImage;
    }
    /** Reuse only terms. Qualification closures receive each read's exact
     * captured input and tick, including unchanged outward prices. */
    private record PublishedTerms(PriceImage image, Input input, long readAt, long validUntil,
            List<TradeMarketPricing.Offer> purchases, List<TradeMarketPricing.ProspectiveExport> exports) { }
    private PublishedTerms publishedTerms;
    private long publicationBuilds, publicationReuses;
    long publicationBuilds() { return publicationBuilds; }
    long publicationReuses() { return publicationReuses; }
    private void invalidatePrices() { priceImage = null; publishedTerms = null; }
    private PublishedTerms publishedTerms(PriceImage image, Input input, long tick) {
        var before = publishedTerms;
        if (before != null && before.image() == image && before.input() == input
                && tick >= before.readAt() && tick < before.validUntil()) {
            publicationReuses++; return before;
        }
        long nextExpiry = Long.MAX_VALUE;
        var offers = new ArrayList<TradeMarketPricing.Offer>();
        for (var value : image.purchases()) if (value.offer().expires() > tick) {
            offers.add(value.offer()); nextExpiry = Math.min(nextExpiry, value.offer().expires());
        }
        var exports = new ArrayList<TradeMarketPricing.ProspectiveExport>();
        for (var value : image.exports()) if (value.offer().expires() > tick && value.requiredByTick() > tick) {
            exports.add(new TradeMarketPricing.ProspectiveExport(value.offer(), value.bid().limit(),
                    input.finance().ledger().availableToReserve(input.buyer().owner().subject()).raw(), value.requiredByTick(),
                    input.geometry().bootstrap().ruleset().expedition().plannedDuration(value.outbound(), value.returning()) - value.offer().deliveryTicks()));
            nextExpiry = Math.min(nextExpiry, Math.min(value.offer().expires(), value.requiredByTick()));
        }
        publishedTerms = new PublishedTerms(image, input, tick, nextExpiry, List.copyOf(offers), List.copyOf(exports));
        publicationBuilds++;
        return publishedTerms;
    }
    /** A different town's discovery is not this reader's price revision. */
    long productionPriceRevision(SubjectId home, long tick) {
        return priceImage().relevantUntil().getOrDefault(home, 0L) > tick ? priceRevision : 0;
    }
    java.util.function.Supplier<List<TradeMarketPricing.Offer>> pricing(long tick) {
        var input = currentInput; var published = priceImage().purchases();
        return () -> input == null ? List.of() : published.stream().flatMap(value -> value.qualified(input, tick).stream()).toList();
    }
    FrontierV3OwnedManufacturing.Market.Publications productionPublications(long tick) {
        var input = currentInput;
        if (input == null) return new FrontierV3OwnedManufacturing.Market.Publications(List.of(), List.of());
        var image = priceImage(); var terms = publishedTerms(image, input, tick);
        var qualifications = new HashMap<FrontierV3OwnedManufacturing.Market.QuoteKey, java.util.function.Supplier<FrontierV3OwnedManufacturing.Market.QuoteCapacity>>();
        image.all().forEach(value -> qualifications.put(new FrontierV3OwnedManufacturing.Market.QuoteKey(value.offer().reference(), value.prospective()), () -> value.capacity(input, tick)));
        return new FrontierV3OwnedManufacturing.Market.Publications(terms.purchases(), terms.exports(), Optional.of(qualifications));
    }
    java.util.function.Supplier<List<TradeMarketPricing.ProspectiveExport>> prospectiveExports(long tick) {
        var input = currentInput; var published = priceImage().exports();
        return () -> input == null ? List.of() : published.stream().filter(value -> value.requiredByTick() > tick)
                .flatMap(value -> value.qualified(input, tick).stream().map(lane -> new TradeMarketPricing.ProspectiveExport(lane, value.bid().limit(),
                        input.finance().ledger().availableToReserve(input.buyer().owner().subject()).raw(), value.requiredByTick(),
                        input.geometry().bootstrap().ruleset().expedition().plannedDuration(value.outbound(), value.returning()) - lane.deliveryTicks()))).toList();
    }
    boolean awaitsPreparation(SubjectId organizer) { return priceImage().organizers().contains(organizer); }
    void clearPricing() {
        if (!prices.isEmpty()) { prices.clear(); priceRevision++; }
        invalidatePrices(); currentInput = null;
    }
    private void price(Priced next, Input input, long tick) {
        next = next.refreshGoodsPrice(input).requalifyPreparation(input);
        if (next.availableQuantity(input, tick) < 1) { withdraw(next.offer().reference()); return; }
        prices.values().removeIf(value -> value.offer().expires() <= tick);
        var old = prices.put(next.key(), next);
        invalidatePrices();
        if (old == null || !old.offer().reference().equals(next.offer().reference()) || old.offer().expires() <= tick || !old.offer().goods().equals(next.offer().goods())
                || old.offer().quantity() != next.offer().quantity() || old.offer().departure() != next.offer().departure()
                || old.offer().organizerApproved() != next.offer().organizerApproved()
                || old.offer().deliveryTicks() != next.offer().deliveryTicks()
                || !old.offer().delivery().equals(next.offer().delivery()) || !old.offer().preparation().equals(next.offer().preparation()) || !old.offer().requirements().equals(next.offer().requirements())) {
            priceRevision++;
            economyChanged.accept(next.prospective() ? next.offer().seller() : next.offer().buyer());
            if (!next.offer().organizer().equals(next.offer().buyer())) economyChanged.accept(next.offer().organizer());
            ready.run();
        }
    }
    private void refreshPreparations(Input input) {
        for (var previous : List.copyOf(prices.values())) {
            var current = previous.refreshGoodsPrice(input).requalifyPreparation(input);
            if (current == previous) continue;
            prices.put(current.key(), current);
            invalidatePrices(); priceRevision++;
            economyChanged.accept(current.offer().buyer());
            if (!current.offer().organizer().equals(current.offer().buyer())) economyChanged.accept(current.offer().organizer());
            ready.run();
        }
    }
    private void withdraw(Task retired) { withdraw(new SubjectId(retired.key.command().value())); }
    private void withdraw(SubjectId reference) {
        var removed = prices.values().stream().filter(value -> value.offer().reference().equals(reference)).toList();
        if (removed.isEmpty()) return;
        removed.forEach(value -> prices.remove(value.key()));
        invalidatePrices(); priceRevision++;
        for (var value : removed) {
            if (value.prospective()) economyChanged.accept(value.offer().seller());
            economyChanged.accept(value.offer().buyer());
            if (!value.offer().organizer().equals(value.offer().buyer())) economyChanged.accept(value.offer().organizer());
        }
        ready.run();
    }
    private int nextTask;
    private int nextFinalization;
    private boolean preferFinalization = true;
    private long finalizationResumptions;
    private int nextPendingRoute;
    private boolean preferAcceptedRoute = true;
    private Task routeAdmissionTurn;
    private List<Candidate> currentChoices = List.of();
    private int nextInspectionTask;
    private boolean preferRouteContinuation;
    private boolean preferCurrentSupply = true;
    private boolean preferInspectionSupply = true;
    private long retryAfter;
    private int nextOrdinal;
    FrontierV3OwnedGroupTradePlanning(Runnable ready, java.util.function.Consumer<SubjectId> economyChanged) {
        this.ready = ready;
        this.economyChanged = economyChanged;
    }
    private boolean prepareCandidates(Input input, long tick) {
        if (!tasks.isEmpty() && (basis.buyer().sequence() != input.buyer().sequence()
                || input.buyer().quoteExpires() <= tick)) clear();
        if (tasks.isEmpty()) {
            if (tick < retryAfter) return false;
            var choices = Task.choices(input); var preparing = new ArrayList<Task>();
            for (var choice : Task.bySupplyPriority(input, choices)) preparing.add(new Task(input, choice, nextOrdinal++, geography));
            tasks = List.copyOf(preparing); basis = input; nextTask = 0; nextInspectionTask = 0;
            if (tasks.isEmpty()) { retryAfter = tick + retryInterval(input); return false; }
        }
        return true;
    }
    Optional<GroupTradeJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick,
            Optional<java.util.function.Consumer<CandidateOutcome>> outcomes) {
        geography = environment.geographicTravel().orElseThrow();
        if (currentInput != input) publishedTerms = null;
        currentInput = input;
        refreshPreparations(input);
        if (!prepareCandidates(input, tick)) return Optional.empty();
        var currentOptions = reconcile(input, outcomes);
        if (tasks.isEmpty()) return Optional.empty();
        int pendingIndex = pendingRouteIndex(input);
        if (pendingIndex >= 0) {
            var cursor = tasks.get(pendingIndex);
            admitPendingRoute(cursor, input, tick);
        }
        var inspection = tasks.stream().filter(cursor -> cursor.inspecting).findFirst().orElse(null);
        Iterator<Integer> rankedOpenRoutes = null;
        boolean finalizationAllowed = preferFinalization;
        // A normal turn counts even when every new route is externally blocked.
        preferFinalization = true;
        // The acquired route window may all be waiting for terrain. Let one
        // additional candidate use completed reads without acquiring another
        // route. Both kinds of work still use the same settlement dispatcher.
        for (int inspected = 0; inspected < Math.min(8, tasks.size()); inspected++) {
            int active = routeSlots(null, reservedRouteDemands());
            int selectedIndex = nextTask;
            boolean inspectionTurn = false;
            boolean priorityTurn = false;
            boolean finalizationTurn = false;
            boolean resumingTurn = false;
            int resumed = finalizationAllowed ? finalizationTaskIndex(input, currentOptions) : -1;
            if (resumed >= 0) {
                selectedIndex = resumed; finalizationTurn = true;
                // A denied queue admission also consumes this turn. Leave the
                // rest of this visit free to drain ordinary ready results.
                finalizationAllowed = false; preferFinalization = false;
                nextFinalization = (selectedIndex + 1) % tasks.size();
            }
            else if (inspection != null && inspection.future.isDone()) {
                selectedIndex = tasks.indexOf(inspection); resumingTurn = true;
            }
            else if (active < MAX_LOCAL_PREPARATIONS) {
                int readyIndex = preferRouteContinuation || tasks.stream().noneMatch(cursor -> openRoute(cursor, input, false))
                        ? readyTaskIndex() : -1;
                if (readyIndex >= 0) { selectedIndex = readyIndex; resumingTurn = true; }
                else if (preferCurrentSupply) {
                    if (rankedOpenRoutes == null) rankedOpenRoutes = rankedOpenRoutes(input, currentOptions, false);
                    if (rankedOpenRoutes.hasNext()) {
                        selectedIndex = rankedOpenRoutes.next();
                        priorityTurn = true;
                    }
                }
            } else {
                int readyIndex = preferRouteContinuation || inspection != null
                        || tasks.stream().noneMatch(cursor -> openRoute(cursor, input, true)) ? readyTaskIndex() : -1;
                if (readyIndex >= 0) { selectedIndex = readyIndex; resumingTurn = true; }
                else if (inspection == null) {
                    // Resuming a woken route must not jump the inspection
                    // cursor backwards to the same handful of alternatives.
                    selectedIndex = inspectionTaskIndex(input, currentOptions);
                    priorityTurn = preferInspectionSupply;
                    inspectionTurn = true;
                }
            }
            var chosen = tasks.get(selectedIndex);
            if (!inspectionTurn && !priorityTurn && !finalizationTurn && chosen != inspection) nextTask = (selectedIndex + 1) % tasks.size();
            if (chosen.complete) {
                if (tick < chosen.retryAt) continue;
                var previous = chosen.candidates.getFirst();
                var fresh = currentOptions.stream().filter(choice -> sameOption(previous, choice)).findFirst();
                if (fresh.isEmpty() || chosen.rejectedFreight != null && chosen.rejectedFreight.stillUnfunded(input, fresh.orElseThrow())) {
                    chosen.retryAt = tick + retryInterval(input);
                    continue;
                }
                if (chosen.deferredQuote()) {
                    chosen.complete = false; // Recheck provisions against the retained endpoints.
                } else {
                    withdraw(chosen);
                    var replacement = new Task(input, fresh.orElseThrow(), nextOrdinal++, geography);
                    var updated = new ArrayList<>(tasks); updated.set(tasks.indexOf(chosen), replacement); tasks = List.copyOf(updated);
                    chosen = replacement;
                }
            }
            var cursor = chosen;
            if (cursor.pendingRouteAdmission != null) continue;
            if (cursor.geographyWait != null) {
                if (cursor.geographyWait.dependency.filter(value -> !value.isDone()).isPresent()) continue;
                cursor.geographyWait = null;
            }
            if (active >= MAX_LOCAL_PREPARATIONS && !cursor.waiting && cursor.future == null && !finalizationTurn
                    && (inspection != null || tick < cursor.nextInspection)) continue;
            task = cursor;
            if (cursor.dispatchWaiting) {
                if (tick < cursor.retryAt && !cursor.dispatchAvailable(input)) continue;
                cursor.dispatchWaiting = false;
            }
            if (cursor.commercialWait != null) {
                var option = currentOptions.stream().filter(value -> sameOption(cursor.candidates.getFirst(), value)).findFirst();
                if (option.isEmpty() || cursor.advice.offer().expires() > tick
                        && cursor.commercialWait.stillWaiting(option.orElseThrow(), input)
                        && !cursor.accumulationChanged(input, option.orElseThrow(), tick)) continue;
                cursor.commercialWait = null;
            }
            if (cursor.waiting) {
                if (!FrontierV3ResidentNavigation.nativeReady(cursor.key)
                        && tick < cursor.provisioningReviewAfter) continue;
                // Keep the addressed wake until the owner actually grants a
                // replacement portion. A full worker lane is not a consumed wait.
            }
            if (cursor.future != null) {
                if (!cursor.future.isDone()) continue;
                FrontierV3DelayTrace.observed(cursor.future);
                var result = cursor.future.join(); cursor.future = null; cursor.retainedFinalization = false;
                // Result delivery is bookkeeping, not another admission. Keep
                // the alternation selected by the preceding grant: otherwise
                // every completed inspection gives discovery another turn and
                // already-ready routes can remain parked indefinitely.
                if (cursor.inspecting) { cursor.inspecting = false; inspection = null; }
                if (result.observation().result().isPresent()) {
                    cursor.routeSlotRequired = false;
                    var step = result.observation().result().orElseThrow();
                    if (step.geographyWait().isPresent()) {
                        cursor.geographyWait = step.geographyWait().orElseThrow();
                        cursor.geographyWait.dependency.ifPresent(value -> value.whenComplete((ignored, failure) -> ready.run()));
                        if (cursor.geographyWait.dependency.isEmpty()) ready.run();
                        FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                        continue;
                    }
                    if (step.waitingEconomicDecision()) {
                        FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                        ready.run();
                        continue;
                    }
                    if (step.waitingDispatch()) {
                        cursor.dispatchWaiting = true;
                        cursor.retryAt = tick + retryInterval(input);
                        outcomes.ifPresent(sink -> sink.accept(cursor.outcome("WAITING_DISPATCH", cursor.lastRefusal)));
                        // All road legs have completed. Preserve their receipts
                        // and selected endpoints while current staffing catches
                        // up; there is no new route or commercial authorization.
                        FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                        continue;
                    }
                    if (step.waitingCommercialDecision() || step.exhausted()) outcomes.ifPresent(sink -> sink.accept(cursor.outcome(step)));
                    step.pricing().ifPresent(value -> price(value, input, tick));
                    if (step.waitingCommercialDecision()) {
                        var evaluated = step.pricing().orElseThrow();
                        cursor.commercialWait = CommercialWait.captured(evaluated, cursor.input);
                        FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                        var option = currentOptions.stream().filter(value -> sameOption(cursor.candidates.getFirst(), value)).findFirst();
                        if (option.filter(value -> !cursor.commercialWait.stillWaiting(value, input) || cursor.accumulationChanged(input, value, tick)).isPresent()) ready.run();
                        continue;
                    }
                    if (step.exhausted()) {
                        cursor.complete = true; cursor.retryAt = tick + retryInterval(input); FrontierV3ResidentNavigation.releaseNative(cursor.key);
                        var selected = step.job().filter(value -> value.agreement().expiresAt() > tick);
                        if (selected.isPresent()) { clear(cursor); selectedTask = cursor; return selected; }
                        // A terminal physical refusal revokes old readiness now,
                        // not when unrelated discovery eventually retries it.
                        // Only a newly qualified future/prospective quotation
                        // can survive without a current dispatch programme.
                        if (cursor.advice == null || !cursor.advice.prospective()
                                && cursor.advice.offer().departure() == ProcurementSelection.Departure.READY)
                            withdraw(cursor);
                        if (cursor.lastRefusal.equals(PACK_ANIMAL_REQUIRED)) preferPackAlternative(cursor, currentOptions, input);
                        continue;
                    }
                    FrontierV3ResidentNavigation.retainNativeReads(cursor.key, result);
                    ready.run();
                    continue;
                } else {
                    cursor.pendingRouteAdmission = result;
                    cursor.routeSlotRequired = true;
                    pendingRouteTurn(input);
                    admitPendingRoute(cursor, input, tick);
                    continue;
                }
            }
            boolean inspect = !finalizationTurn && routeSlots(cursor, reservedRouteDemands()) >= MAX_LOCAL_PREPARATIONS;
            if (inspect && inspection != null) continue;
            var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
            Optional<CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>>> admitted;
            boolean economicPreparation = cursor.requiresEconomicPreparation();
            try (var trade = FrontierV3DelayTrace.operation(input.buyer().owner(), cursor.key.command().value(), tick,
                    input.buyer().revision())) {
                java.util.function.Supplier<Optional<PedestrianRoutePlanning.Prepared<Optional<Step>>>> slice = () -> {
                    var result = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> cursor.advance(economicPreparation))));
                    return PedestrianRoutePlanning.completedStep(result);
                };
                admitted = economicPreparation
                        ? environment.prepareForecastSlices(cursor.key.owner(), slice)
                        : environment.prepareOwnerSlices(cursor.key.owner(), ScheduledExecutionUrgency.BACKGROUND, slice);
            }
            if (admitted.isPresent()) {
                if (cursor.firstSliceTick < 0) cursor.firstSliceTick = tick;
                if (!inspect && !resumingTurn && !finalizationTurn && !cursor.waiting && cursor.future == null)
                    preferCurrentSupply = !priorityTurn;
                if (inspectionTurn) preferInspectionSupply = !priorityTurn;
                cursor.waiting = false;
                cursor.waitingRoutes = Set.of();
                cursor.inspecting = inspect;
                cursor.retainedFinalization = finalizationTurn;
                if (finalizationTurn) finalizationResumptions++;
                preferFinalization = !finalizationTurn;
                // A resumed route may borrow the physical inspection slot when
                // a route bundle owns the remaining space. Its scheduling
                // purpose is still continuation, not a new inspection turn.
                preferRouteContinuation = !resumingTurn;
                cursor.future = admitted.orElseThrow(); cursor.future.whenComplete((ignored, failure) -> ready.run());
                if (tasks.stream().anyMatch(pending -> pending.future != null && pending.future.isDone())) ready.run();
                return Optional.empty();
            }
        }
        // Completion callbacks can coalesce into the visit just consumed. A
        // bounded drain must arrange another visit for its remaining results.
        if (tasks.stream().anyMatch(cursor -> cursor.future != null && cursor.future.isDone()
                || cursor.waiting && FrontierV3ResidentNavigation.nativeReady(cursor.key)) || pendingRouteIndex(input) >= 0) ready.run();
        if (tasks.stream().allMatch(cursor -> cursor.complete && !cursor.deferredQuote() && cursor.rejectedFreight == null)) {
            clear(); retryAfter = tick + retryInterval(input);
        }
        return Optional.empty();
    }
    /** A confirmed road may exceed the walking crew's own food capacity. Give an
     * existing real pack option a turn without inheriting the walking proof. */
    private void preferPackAlternative(Task pedestrian, List<Candidate> options, Input input) {
        var walking = pedestrian.candidates.getFirst();
        if (walking.prospective() ? walking.ask().limit().raw() > availableCash(input) : inquiryCash(input) == 0) return;
        var eligible = new HashSet<OptionKey>();
        for (var choice : options) if (choice.asset().isPresent() && choice.prospective() == walking.prospective()
                && choice.seller().trade().owner().equals(walking.seller().trade().owner())
                && choice.home().transport().owner().equals(walking.home().transport().owner())
                && choice.ask().itemKind().equals(walking.ask().itemKind())) eligible.add(OptionKey.of(choice));
        int next = -1;
        for (int index = 0; index < tasks.size(); index++) {
            var option = tasks.get(index);
            if (option.complete || option.commercialWait != null || !eligible.contains(OptionKey.of(option.candidates.getFirst()))) continue;
            if (option.waiting || option.future != null) return;
            if (next == -1) next = index;
        }
        if (next != -1) {
            nextTask = next;
            nextInspectionTask = next;
            ready.run();
        }
    }
    private Iterator<Integer> rankedOpenRoutes(Input input, List<Candidate> options, boolean inspection) {
        var available = new HashMap<OptionKey, Integer>();
        for (int index = 0; index < tasks.size(); index++) {
            var cursor = tasks.get(index);
            if (openRoute(cursor, input, inspection))
                available.put(OptionKey.of(cursor.candidates.getFirst()), index);
        }
        // Alternate current supply priority with the retained round-robin.
        // A newly posted close quote can use an opening without cancelling a
        // running search or indefinitely overtaking other current offers.
        var eligible = options.stream().filter(value -> available.containsKey(OptionKey.of(value))).toList();
        return Task.bySupplyPriority(input, eligible).stream().map(value -> available.get(OptionKey.of(value))).iterator();
    }
    /** If discovery has no runnable candidate, its turn cannot suppress ready
     * continuations. Use the same eligibility as ranked discovery itself. */
    private static boolean openRoute(Task cursor, Input input, boolean inspection) {
        return !cursor.complete && !cursor.waiting && cursor.future == null && cursor.pendingRouteAdmission == null && cursor.commercialWait == null
                && (!inspection || input.tick() >= cursor.nextInspection)
                && (cursor.geographyWait == null || cursor.geographyWait.dependency.map(CompletableFuture::isDone).orElse(true))
                && (!cursor.dispatchWaiting || input.tick() >= cursor.retryAt || cursor.dispatchAvailable(input));
    }
    /** A full route window does not erase economic urgency. The one existing
     * inspection alternates current supply priority and the retained fair cursor. */
    private int inspectionTaskIndex(Input input, List<Candidate> options) {
        if (preferInspectionSupply) {
            var ranked = rankedOpenRoutes(input, options, true);
            if (ranked.hasNext()) return ranked.next();
        }
        int selected = nextInspectionTask;
        nextInspectionTask = (nextInspectionTask + 1) % tasks.size();
        return selected;
    }
    private static Set<PedestrianDemandKey> routeDemands(PedestrianRoutePlanning.Prepared<?> prepared) {
        return prepared.observation().requests().stream().map(PedestrianDemandKey::of)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    /** One already computed dependency envelope per task. A denied grant is
     * waiting for admission, not a reason to replay business preparation. */
    private Task pendingRouteTurn(Input input) {
        if (routeAdmissionTurn != null && tasks.contains(routeAdmissionTurn) && routeAdmissionTurn.pendingRouteAdmission != null
                && !routeAdmissionTurn.complete && routeAdmissionTurn.future == null && !routeAdmissionTurn.waiting) return routeAdmissionTurn;
        routeAdmissionTurn = null;
        for (boolean acceptedTurn : List.of(preferAcceptedRoute, !preferAcceptedRoute)) {
            for (int offset = 0; offset < tasks.size(); offset++) {
                int index = (nextPendingRoute + offset) % tasks.size(); var cursor = tasks.get(index);
                if (cursor.pendingRouteAdmission == null || cursor.complete || cursor.future != null || cursor.waiting) continue;
                if (selection(input.selections(), cursor.key.command().value()).isPresent() != acceptedTurn) continue;
                return routeAdmissionTurn = cursor;
            }
        }
        return null;
    }
    private Set<PedestrianDemandKey> reservedRouteDemands() {
        return routeAdmissionTurn == null || routeAdmissionTurn.pendingRouteAdmission == null ? Set.of()
                : routeDemands(routeAdmissionTurn.pendingRouteAdmission);
    }
    private int pendingRouteIndex(Input input) {
        var cursor = pendingRouteTurn(input);
        if (cursor == null) return -1;
        var prepared = cursor.pendingRouteAdmission;
        return !prepared.inspectionsCurrent() || routeSlots(cursor, routeDemands(prepared)) <= MAX_LOCAL_PREPARATIONS
                ? tasks.indexOf(cursor) : -1;
    }
    private void completePendingRoute(Task cursor) {
        cursor.pendingRouteAdmission = null; cursor.routeSlotRequired = false;
        if (routeAdmissionTurn == cursor) {
            nextPendingRoute = tasks.isEmpty() ? 0 : (tasks.indexOf(cursor) + 1) % tasks.size();
            preferAcceptedRoute = !preferAcceptedRoute; routeAdmissionTurn = null;
        }
    }
    private void admitPendingRoute(Task cursor, Input input, long tick) {
        var prepared = cursor.pendingRouteAdmission;
        if (prepared == null) return;
        if (!prepared.inspectionsCurrent()) {
            completePendingRoute(cursor); ready.run(); return;
        }
        var needed = routeDemands(prepared);
        var reserved = new HashSet<>(needed); reserved.addAll(reservedRouteDemands());
        // Hold released space for this turn's whole bundle. Refilling each
        // single opening with discovery could starve a two-route continuation.
        if (routeSlots(cursor, reserved) > MAX_LOCAL_PREPARATIONS) return;
        try (var trade = FrontierV3DelayTrace.operation(input.buyer().owner(), cursor.key.command().value(), tick, input.buyer().revision())) {
            cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, prepared, ready);
            cursor.waitingRoutes = cursor.waiting ? needed : Set.of();
            completePendingRoute(cursor);
        }
    }
    private int routeSlots(Task excluded, Set<PedestrianDemandKey> prospective) {
        var routes = new HashSet<>(prospective);
        int preparations = 0;
        for (var cursor : tasks) if (cursor != excluded) {
            if (cursor.waiting) routes.addAll(cursor.waitingRoutes);
            if (cursor.future != null && !cursor.inspecting && !cursor.retainedFinalization) preparations++;
        }
        return routes.size() + preparations;
    }
    /** A woken agreement/dispatch continuation owns no new route yet. Give one
     * retained finalization a fair turn independently of the route window and
     * its single speculative inspection. Any actual new demand is gated below. */
    private int finalizationTaskIndex(Input input, List<Candidate> options) {
        if (tasks.stream().anyMatch(cursor -> cursor.future != null && cursor.retainedFinalization)) return -1;
        var current = new HashMap<OptionKey, Candidate>();
        options.forEach(option -> current.put(OptionKey.of(option), option));
        for (int offset = 0; offset < tasks.size(); offset++) {
            int index = (nextFinalization + offset) % tasks.size();
            var cursor = tasks.get(index);
            if (cursor.complete || cursor.future != null || cursor.waiting || cursor.routeSlotRequired
                    || cursor.selectedPath == null || cursor.candidate < cursor.candidates.size()) continue;
            if (cursor.geographyWait != null && cursor.geographyWait.dependency.filter(value -> !value.isDone()).isPresent()) continue;
            if (cursor.dispatchWaiting && input.tick() < cursor.retryAt && !cursor.dispatchAvailable(input)) continue;
            if (cursor.commercialWait != null) {
                var option = current.get(OptionKey.of(cursor.candidates.getFirst()));
                if (option == null || cursor.advice.offer().expires() > input.tick()
                        && cursor.commercialWait.stillWaiting(option, input)
                        && !cursor.accumulationChanged(input, option, input.tick())) continue;
            }
            return index;
        }
        return -1;
    }
    private int readyTaskIndex() {
        for (int offset = 0; offset < tasks.size(); offset++) {
            int index = (nextTask + offset) % tasks.size();
            var option = tasks.get(index);
            if (option.future != null && option.future.isDone() || option.geographyWait != null
                    && option.geographyWait.dependency.map(CompletableFuture::isDone).orElse(true) || option.waiting
                    && FrontierV3ResidentNavigation.nativeReady(option.key)) return index;
        }
        return -1;
    }
    List<Candidate> reconcile(Input input) {
        return reconcile(input, Optional.empty());
    }
    private List<Candidate> reconcile(Input input, Optional<java.util.function.Consumer<CandidateOutcome>> outcomes) {
        var current = Task.choices(input);
        currentChoices = current;
        var options = new LinkedHashMap<OptionKey, Candidate>();
        for (var choice : current) options.putIfAbsent(OptionKey.of(choice), choice);
        var retained = new ArrayList<Task>();
        for (var cursor : tasks) {
            cursor.latestInput = input;
            var fresh = options.remove(OptionKey.of(cursor.candidates.getFirst()));
            if (fresh != null || commerciallyCurrent(input, cursor.candidates.getFirst())) {
                retained.add(cursor);
            } else {
                if (cursor.future != null || cursor.waiting || cursor.commercialWait != null || cursor.dispatchWaiting)
                    outcomes.ifPresent(sink -> sink.accept(cursor.outcome("RETIRED", interestLost(input, cursor))));
                if (cursor.future != null) cursor.future.cancel(false);
                cursor.pendingRouteAdmission = null;
                if (routeAdmissionTurn == cursor) routeAdmissionTurn = null;
                FrontierV3ResidentNavigation.releaseNative(cursor.key);
                withdraw(cursor);
            }
        }
        for (var choice : Task.bySupplyPriority(input, options.values())) retained.add(new Task(input, choice, nextOrdinal++, geography));
        tasks = List.copyOf(retained); if (task != null && !tasks.contains(task)) task = null;
        nextTask = tasks.isEmpty() ? 0 : nextTask % tasks.size();
        nextInspectionTask = tasks.isEmpty() ? 0 : nextInspectionTask % tasks.size();
        nextFinalization = tasks.isEmpty() ? 0 : nextFinalization % tasks.size();
        return current;
    }
    private static String interestLost(Input input, Task cursor) {
        var item = cursor.candidates.getFirst().bid().itemKind();
        boolean buyerInterested = input.buyer().intents().stream().anyMatch(intent ->
                intent.side() == GoodsTradeOrder.Side.BUY && intent.itemKind().equals(item));
        return buyerInterested ? "SELL_INTEREST_LOST" : "BUY_INTEREST_LOST";
    }
    /** Worker availability is checked at finalization. A momentarily busy crew
     * must not discard a road while the same commercial opportunity lives. */
    private static boolean commerciallyCurrent(Input input, Candidate prior) {
        var seller = input.sellers().stream().filter(value -> value.trade().owner().equals(prior.seller().trade().owner())
                && value.trade().quoteExpires() > input.tick()).findFirst().orElse(null);
        if (seller == null || input.buyer().quoteExpires() <= input.tick()) return false;
        var bid = input.buyer().intents().stream().filter(value -> value.side() == GoodsTradeOrder.Side.BUY && value.itemKind().equals(prior.bid().itemKind())).findFirst().orElse(null);
        if (bid == null) return false;
        if (prior.prospective() && input.homes().stream().anyMatch(home ->
                home.transport().owner().equals(prior.home().transport().owner()) && !home.people().isEmpty() && !home.minimumProspectiveRation())) return false;
        var ask = currentAsk(input, seller, prior, bid);
        return ask != null && (prior.prospective() ? ask.limit().raw() <= availableCash(input) : inquiryCash(input) > 0);
    }
    private static GoodsParticipantPolicy.Intent currentAsk(Input input, FrontierV3OwnedTrade.Seller seller, Candidate prior,
            GoodsParticipantPolicy.Intent bid) {
        if (!input.buyer().permitsPurchaseFrom(seller.trade(), prior.ask().itemKind())) return null;
        if (!prior.prospective()) return seller.trade().intents().stream().filter(value ->
                value.side() == GoodsTradeOrder.Side.SELL && value.itemKind().equals(prior.ask().itemKind())).findFirst().orElse(null);
        if (bid == null || !seller.sourceCapacity().containsKey(bid.itemKind())) return null;
        var ask = GoodsParticipantPricing.ask(seller.trade().participant(), commodity(input, bid.itemKind()));
        return ask.compareTo(bid.limit()) > 0 ? null : new GoodsParticipantPolicy.Intent(bid.itemKind(), GoodsTradeOrder.Side.SELL, Math.min(bid.quantity(), seller.sourceCapacity().get(bid.itemKind())), ask);
    }
    private static GoodsTradeRules.Commodity commodity(Input input, String item) {
        return input.geometry().bootstrap().ruleset().goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                .filter(value -> value.itemKind().equals(item)).findFirst().orElseThrow();
    }
    private static boolean sameOption(Candidate left, Candidate right) {
        return OptionKey.of(left).equals(OptionKey.of(right));
    }
    private static long retryInterval(Input input) { return Math.max(1, input.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()); }
    boolean complete() { return tasks.isEmpty(); }
    boolean selectedLot(List<SourcingMarket.Selection> selections, TradeAgreement deal) {
        return selectedConsent(selections).filter(consent -> consent.covers(deal, currentInput.tick())).isPresent();
    }
    Optional<TradeMarketPricing.PurchaseConsent> selectedConsent(List<SourcingMarket.Selection> selections) {
        if (selectedTask == null || selectedTask.advice == null) return Optional.empty();
        var offer = selectedTask.advice.offer();
        return selection(selections, offer.reference().value()).map(line -> new TradeMarketPricing.PurchaseConsent(offer, line));
    }
    Optional<ResidentWorkPermissions> selectedPermissions(SubjectId dispatcher) {
        return selectedTask == null ? Optional.empty() : selectedTask.input.homes().stream()
                .filter(home -> home.transport().owner().subject().equals(dispatcher)).findFirst().map(home -> home.economy().permissions());
    }
    void reconsider() {
        var selected = selectedTask;
        if (selected == null) return;
        clear(selected);
        selected.complete = false; selected.waiting = false; selected.dispatchWaiting = false; selected.commercialWait = null;
        tasks = List.of(selected); task = selected; basis = selected.latestInput; nextInspectionTask = 0;
    }
    /** Each family is a separate bounded trace event, never a large nested fact. */
    List<Map<String, Object>> familyObservations() {
        record Family(SubjectId seller, String item) { }
        var families = new LinkedHashMap<Family, List<Task>>();
        for (var cursor : tasks) {
            var choice = cursor.candidates.getFirst();
            families.computeIfAbsent(new Family(choice.seller().trade().owner().subject(), choice.ask().itemKind()), ignored -> new ArrayList<>()).add(cursor);
        }
        return families.entrySet().stream().limit(64).map(entry -> Map.<String, Object>of(
                "seller", entry.getKey().seller().value(), "item", entry.getKey().item(), "candidates", entry.getValue().size(),
                "unstarted", entry.getValue().stream().filter(cursor -> cursor.firstSliceTick < 0).count(),
                "createdAtTick", entry.getValue().stream().mapToLong(cursor -> cursor.createdAtTick).min().orElseThrow(),
                "firstSliceTick", entry.getValue().stream().mapToLong(cursor -> cursor.firstSliceTick).filter(value -> value >= 0).min().orElse(-1),
                "gates", entry.getValue().stream().collect(java.util.stream.Collectors.groupingBy(cursor -> cursor.gate, TreeMap::new, java.util.stream.Collectors.counting())))).toList();
    }
    /** Exact accepted keys are separate small trace events, not aggregate family guesses. */
    List<Map<String, Object>> acceptedObservations() {
        if (currentInput == null) return List.of();
        return currentInput.selections().stream().limit(8).map(selected -> {
            var facts = new LinkedHashMap<String, Object>();
            facts.put("quote", selected.offer()); facts.put("item", selected.item());
            facts.put("quantity", selected.quantity()); facts.put("cashRaw", selected.cash());
            var retained = tasks.stream().filter(cursor -> cursor.key.command().value().equals(selected.offer())).findFirst();
            facts.put("retained", retained.isPresent());
            retained.ifPresent(cursor -> {
                facts.put("gate", cursor.gate); facts.put("lastRefusal", cursor.lastRefusal);
                facts.put("routeComplete", cursor.selectedPath != null && cursor.candidate >= cursor.candidates.size());
                facts.put("routeSlotRequired", cursor.routeSlotRequired); facts.put("complete", cursor.complete);
                facts.put("pendingRouteRequests", cursor.pendingRouteAdmission == null ? 0 : routeDemands(cursor.pendingRouteAdmission).size());
                facts.put("commercialWait", cursor.commercialWait != null); facts.put("dispatchWait", cursor.dispatchWaiting);
                facts.put("future", cursor.future == null ? "NONE" : cursor.future.isDone() ? "READY" : "RUNNING");
                facts.put("finalizing", cursor.retainedFinalization); facts.put("createdAtTick", cursor.createdAtTick);
                if (cursor.advice != null) { facts.put("expires", cursor.advice.offer().expires()); facts.put("goodsRaw", cursor.advice.offer().goods().raw()); }
            });
            return Map.<String, Object>copyOf(facts);
        }).toList();
    }
    Map<String, Object> observation() {
        var current = task;
        var result = new HashMap<String, Object>(Map.of("active", !tasks.isEmpty(), "candidate", current == null ? 0 : tasks.indexOf(current),
                "candidates", tasks.size(), "waiting", tasks.stream().anyMatch(cursor -> cursor.waiting),
                "waitingCandidates", tasks.stream().filter(cursor -> cursor.waiting).count(),
                "completedCandidates", tasks.stream().filter(cursor -> cursor.complete).count(),
                "prepared", current != null && current.selectedPath != null, "finalizing", current != null && current.selectedPath != null,
                "complete", complete(), "lastRefusal", current == null ? "NONE" : current.lastRefusal));
        result.put("readyResults", tasks.stream().filter(cursor -> cursor.future != null && cursor.future.isDone()).count());
        result.put("pendingPreparations", tasks.stream().filter(cursor -> cursor.future != null && !cursor.future.isDone()).count());
        result.put("pendingRouteAdmissions", tasks.stream().filter(cursor -> cursor.pendingRouteAdmission != null).count());
        result.put("maxPendingRouteRequests", tasks.stream().filter(cursor -> cursor.pendingRouteAdmission != null)
                .mapToInt(cursor -> routeDemands(cursor.pendingRouteAdmission).size()).max().orElse(0));
        result.put("reservedRouteRequests", reservedRouteDemands().size());
        result.put("reservedRouteKey", routeAdmissionTurn == null ? "" : routeAdmissionTurn.key.command().value());
        result.put("readyRouteWaits", tasks.stream().filter(cursor -> cursor.waiting && FrontierV3ResidentNavigation.nativeReady(cursor.key)).count());
        result.put("pendingRouteBundles", tasks.stream().filter(cursor -> cursor.pendingRouteAdmission != null).limit(8)
                .map(cursor -> Map.of("key", cursor.key.command().value(), "gate", cursor.gate,
                        "requests", routeDemands(cursor.pendingRouteAdmission).size(),
                        "current", cursor.pendingRouteAdmission.inspectionsCurrent())).toList());
        result.put("dispatchWaits", tasks.stream().filter(cursor -> cursor.dispatchWaiting).count());
        result.put("routeInspections", tasks.stream().filter(cursor -> cursor.inspecting).count());
        result.put("retainedFinalizations", tasks.stream().filter(cursor -> cursor.retainedFinalization).count());
        result.put("finalizationResumptions", finalizationResumptions);
        result.put("localPreparationSlots", routeSlots(null, Set.of()));
        result.put("geographicWaits", tasks.stream().filter(cursor -> cursor.geographyWait != null).count());
        result.put("unfundedFreightCandidates", tasks.stream().filter(cursor -> cursor.complete && cursor.rejectedFreight != null).count());
        if (current != null) {
            result.put("gate", current.gate); result.put("routeReason", current.routeReason);
            result.put("preparationPending", current.future != null && !current.future.isDone());
            result.put("source", current.source); result.put("sourceContact", current.sourcePoint);
            result.put("receiver", current.receiving); result.put("receiverContact", current.receivingPoint);
            result.put("lastValuation", current.valuation);
            result.put("inquiryCapturedTick",current.inquiryCapturedTick);
            result.put("inquiryRequiredByTick",current.inquiryRequiredByTick);
            if(current.rationPreparation!=null) result.put("rationProgress",current.rationPreparation.progress());
            result.put("rationCostBasis",current.rationCostBasis);
            result.put("rationAsOfTick",current.rationAsOfTick);
            result.put("rationValidUntilTick",current.rationValidUntilTick);
            result.put("rationChangedInputs",current.rationChangedInputs);
            result.put("provisioning", current.provisionObservation);
            result.put("routeWait", FrontierV3ResidentNavigation.diagnostic(current.key));
            var choice = current.candidates.getFirst();
            result.put("seller", choice.seller().trade().owner().subject().value()); result.put("item", choice.ask().itemKind());
            result.put("dispatcher", choice.home().transport().owner().subject().value()); result.put("crew", choice.crew().size());
            result.put("pack", choice.asset().isPresent()); result.put("prospective", choice.prospective());
            // A missing seller-delivery option is different from a refused
            // route. Report the latest two dispatch rosters, not the crew
            // captured when this candidate was first created.
            var latest = current.latestInput;
            result.put("dispatchAvailability", latest.homes().stream().filter(home ->
                    home.transport().owner().subject().equals(latest.buyer().owner().subject())
                        || home.transport().owner().subject().equals(choice.seller().trade().owner().subject()))
                    .map(home -> Map.of("home", home.transport().owner().subject().value(),
                            "availablePeople", home.people().size(), "availableAssets", home.assets().size(),
                            "transportBusy", home.transport().job().isPresent(),
                            "generatedOptions", currentChoices.stream().filter(option -> option.home().transport().owner().equals(home.transport().owner())).count(),
                            "retainedCandidates", tasks.stream().filter(cursor -> cursor.candidates.getFirst().home().transport().owner().equals(home.transport().owner())).count(),
                            "firstOpenGate", tasks.stream().filter(cursor -> !cursor.complete
                                    && cursor.candidates.getFirst().home().transport().owner().equals(home.transport().owner()))
                                    .map(cursor -> cursor.gate).findFirst().orElse("NONE")))
                    .toList());
        }
        return Map.copyOf(result);
    }
    void clear() { clear(null); }
    private void clear(Task retained) {
        for (var cursor : tasks) {
            if (cursor.future != null) cursor.future.cancel(false);
            cursor.pendingRouteAdmission = null;
            FrontierV3ResidentNavigation.releaseNative(cursor.key);
            if (cursor != retained) withdraw(cursor);
        }
        if (selectedTask != null && selectedTask != retained) withdraw(selectedTask);
        tasks = List.of(); currentChoices = List.of(); task = null; selectedTask = null; basis = null; nextTask = 0; routeAdmissionTurn = null;
    }
    static List<ActorItemSlot.Pocket> freePockets(FungibleResourceLedger resources, SubjectId actor) {
        var used = ActorCarriedResources.accounts(resources, actor).stream().flatMap(account -> account.actorPresentation().stream()).collect(java.util.stream.Collectors.toSet());
        return java.util.stream.IntStream.range(0, 8).mapToObj(ActorItemSlot.Pocket::new).filter(slot -> !used.contains(slot)).toList();
    }
    static double cost(GroupTradeJob job) { return (double) job.agreement().landedCost().raw() / job.agreement().quantity(); }
    private static FungibleResourceLedger reserved(FungibleResourceLedger ledger, SubjectId account, ClaimAllocation claim) {
        var bindings = ledger.bindingsAtAccount(account);
        return bindings.isEmpty() ? ledger.reserve(claim, account) : ledger.reserveBound(claim, account, bindings.getFirst().authorityEpoch());
    }
}
