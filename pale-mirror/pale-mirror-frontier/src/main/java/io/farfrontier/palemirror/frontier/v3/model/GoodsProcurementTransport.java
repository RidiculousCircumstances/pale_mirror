package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionCrewAdmission;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset;
import io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAssetAdmission;
import io.farfrontier.palemirror.frontier.v3.model.market.FundedCargoLot;
import io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection;
import io.farfrontier.palemirror.frontier.v3.model.supply.LotTransportCost;
import java.util.*;

/** Shared material/funding forecast for both delivery modes. It never grants
 * workers, a route or stock: exact logistics admission rechecks those owners. */
public final class GoodsProcurementTransport {
    public record Quote(int quantity, long expense, long cashFreight, long deliveryTicks, long journeyTicks,
                        GoodsParticipant organizer, GoodsTradeFulfillment.Mode mode, LotTransportCost transport, long workerTicks) {
        public long perItem() { return Math.ceilDiv(expense, quantity); }
        public long economicPerItem() { return Math.ceilDiv(transport.quote(quantity).economic(), quantity); }
    }
    private record Query(SubjectId source, String item, int requested, long price, long budget, long now, long deadline) { }
    private record Crew(SubjectId home, int count, Optional<TransportAsset> asset, long duration, long now) { }
    private record People(List<SubjectId> residents, long latestNutritionTick) { }
    private static final ImmutableSnapshotView<SubjectId, People> PEOPLE = new ImmutableSnapshotView<>(4, 128);
    /** Snapshot-local facts shared by every hypothetical parcel size, not a crew reservation. */
    private record Context(GoodsTradeFulfillment.Mode mode, GoodsParticipant organizer,
            ProcurementTravelForecast.Estimate forecast, List<SubjectId> people, long crewAt) { }
    private static final ImmutableInputView<ImmutableResultView<Query, Optional<Quote>>> QUOTES = new ImmutableInputView<>();
    private static final ImmutableInputView<BoundedValueMemo<Crew, Boolean>> CREWS = new ImmutableInputView<>();
    private record Fleet(TransportAsset declaration, boolean available) { }
    private static Map<SubjectId, Fleet> fleet(FrontierWorldState state, SubjectId home) {
        var result = new HashMap<SubjectId, Fleet>();
        for (var asset : state.transportFleet().assetsAt(home)) result.put(asset.actorId(),
                new Fleet(asset, TransportAssetAdmission.available(state, asset, home)));
        return Map.copyOf(result);
    }
    private record ContextRead(GoodsParticipant organizer, ProcurementTravelForecast.Read travel, List<SubjectId> residents,
                               Map<SubjectId, Fleet> fleet, Optional<GoodsResourceValuation.Inputs> valuation,
                               Optional<ExpeditionCrewAdmission.ProvisionRead> provisions) {
        boolean current(FrontierWorldState state, long now) {
            if (!travel.current(state)) return false;
            if (travel.estimate().isEmpty()) return true;
            if (!residents.equals(people(state, organizer).residents())) return false;
            if (provisions.isEmpty()) return true;
            return fleet.equals(GoodsProcurementTransport.fleet(state, organizer.settlementId()))
                    && valuation.orElseThrow().equals(GoodsResourceValuation.inputs(state, organizer))
                    && provisions.orElseThrow().current(state, now);
        }
    }
    /** Pure quotation proof for the caller's fixed price/budget/quantity envelope.
     * The caller owns freshness of that envelope and of the market's source stock. */
    static final class Read {
        private final FrontierBootstrap bootstrap;
        private final GoodsParticipant seller, buyer;
        private final SubjectId source;
        private final String item;
        private final long at;
        private final boolean eligible;
        private final List<ContextRead> contexts;
        private final Optional<Quote> quote;
        private Read(FrontierWorldState state, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer, String item,
                     int requested, long price, long budget, long now, Optional<Quote> prepared) {
            bootstrap = state.bootstrap(); this.seller = seller; this.buyer = buyer; this.source = source; this.item = item; at = now;
            quote = prepared;
            eligible = GoodsParticipantStorage.eligible(state, seller, source, item);
            var inputs = new ArrayList<ContextRead>();
            if (eligible && FundedCargoLot.quantity(Math.min(requested, GoodsTransportOptions.maximumQuantity(state, item)), price, 0, budget) > 0)
                for (var mode : GoodsTradeFulfillment.Mode.values()) {
                    var organizer = mode == GoodsTradeFulfillment.Mode.BUYER_COLLECTION ? buyer : seller;
                    var itinerary = mode == GoodsTradeFulfillment.Mode.BUYER_COLLECTION
                            ? TransportOrganization.Itinerary.DESTINATION_COLLECTION : TransportOrganization.Itinerary.SOURCE_DELIVERY;
                    var travel = ProcurementTravelForecast.capture(state, source, item, buyer, itinerary);
                    if (travel.estimate().isEmpty()) { inputs.add(new ContextRead(organizer, travel, List.of(), Map.of(), Optional.empty(), Optional.empty())); continue; }
                    var people = people(state, organizer).residents();
                    if (people.isEmpty()) { inputs.add(new ContextRead(organizer, travel, people, Map.of(), Optional.empty(), Optional.empty())); continue; }
                    inputs.add(new ContextRead(organizer, travel, people, fleet(state, organizer.settlementId()),
                            Optional.of(GoodsResourceValuation.inputs(state, organizer)), Optional.of(ExpeditionCrewAdmission.readProvisions(
                                    state, organizer.settlementId(), people, travel.estimate().orElseThrow().journeyTicks(), now))));
                }
            contexts = List.copyOf(inputs);
        }
        Optional<Quote> quote() { return quote; }
        boolean current(FrontierWorldState state, long now) {
            var participants = state.companies().goodsTrade().participants().participants();
            return state.bootstrap() == bootstrap && now >= at && seller.equals(participants.get(seller.party().id()))
                    && buyer.equals(participants.get(buyer.party().id())) && eligible == GoodsParticipantStorage.eligible(state, seller, source, item)
                    && contexts.stream().allMatch(read -> read.current(state, now));
        }
    }
    static Read capture(FrontierWorldState state, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer, String item,
                         int requested, long price, long budget, long now) {
        var calculation = prepare(state, seller, source, buyer, item, requested, price, budget, now);
        while (!calculation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()))
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("procurement quote interrupted");
        return calculation.result();
    }
    static Preparation prepare(FrontierWorldState state, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer, String item,
                               int requested, long price, long budget, long now) {
        if (requested < 1 || price < 1 || budget < 0 || now < 0) throw new IllegalArgumentException("invalid procurement envelope");
        return new Preparation(state, seller, source, buyer, item, requested, price, budget, now);
    }
    static final class Preparation {
        private final FrontierWorldState snapshot;
        private final GoodsParticipant seller, buyer;
        private final SubjectId source;
        private final String item;
        private final int requested;
        private final long price, budget, at;
        private List<Context> contexts;
        private int quantity, size;
        private QuantityPreparation calculation;
        private Quote best;
        private Read result;
        private Preparation(FrontierWorldState snapshot, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer, String item,
                            int requested, long price, long budget, long at) {
            this.snapshot = snapshot; this.seller = seller; this.source = source; this.buyer = buyer; this.item = item;
            this.requested = requested; this.price = price; this.budget = budget; this.at = at;
        }
        boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget grant) {
            if (result != null) return true;
            if (contexts == null) {
                if (!grant.tryAcquire()) return false;
                size = GoodsTransportOptions.parcelSize(snapshot, item);
                quantity = FundedCargoLot.quantity(Math.min(requested, GoodsTransportOptions.maximumQuantity(snapshot, item)), price, 0, budget);
                contexts = quantity == 0 || !GoodsParticipantStorage.eligible(snapshot, seller, source, item)
                        ? List.of() : contexts(snapshot, seller, source, buyer, item, at);
                if (contexts.isEmpty()) quantity = 0;
            }
            while (quantity > 0) {
                if (calculation == null) calculation = new QuantityPreparation(snapshot, contexts, item, quantity, price, budget, at, Long.MAX_VALUE);
                if (!calculation.advance(grant)) return false;
                var candidate = calculation.result();
                if (candidate.isPresent() && (best == null || preferred(snapshot, candidate.orElseThrow(), best, item, requested, price, Long.MAX_VALUE)))
                    best = candidate.orElseThrow();
                calculation = null; quantity = ((quantity - 1) / size) * size;
            }
            if (!grant.tryAcquire()) return false;
            result = new Read(snapshot, seller, source, buyer, item, requested, price, budget, at, Optional.ofNullable(best)); return true;
        }
        Read result() {
            if (result == null) throw new IllegalStateException("procurement quote is not complete");
            return result;
        }
    }
    private GoodsProcurementTransport() { }
    public static Optional<Quote> best(FrontierWorldState state, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer,
            String item, int requested, long price, long budget, long now) {
        return best(state, seller, source, buyer, item, requested, price, budget, now, Long.MAX_VALUE);
    }
    public static Optional<Quote> best(FrontierWorldState state, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer,
            String item, int requested, long price, long budget, long now, long deadline) {
        if (requested < 1 || price < 1 || budget < 0 || now < 0 || deadline < 0) throw new IllegalArgumentException("invalid procurement envelope");
        return QUOTES.get(List.of(state), () -> new ImmutableResultView<Query, Optional<Quote>>(512))
                .get(List.of(seller, buyer), new Query(source, item, requested, price, budget, now, deadline),
                        () -> calculate(state, seller, source, buyer, item, requested, price, budget, now, deadline));
    }
    private static boolean preferred(FrontierWorldState state, Quote candidate, Quote incumbent,
            String item, int requested, long price, long deadline) {
        var candidateId = new SubjectId("advice:candidate"); var incumbentId = new SubjectId("advice:incumbent");
        var a = new ProcurementSelection.Offer(candidateId, Map.of(item, new ProcurementSelection.Line(candidate.quantity(), new FixedScalar(price))),
                new FixedScalar(candidate.expense()), candidate.deliveryTicks(), candidate.workerTicks(), ProcurementSelection.Departure.READY);
        var b = new ProcurementSelection.Offer(incumbentId, Map.of(item, new ProcurementSelection.Line(incumbent.quantity(), new FixedScalar(price))),
                new FixedScalar(incumbent.expense()), incumbent.deliveryTicks(), incumbent.workerTicks(), ProcurementSelection.Departure.READY);
        long labour = state.bootstrap().ruleset().goodsTrade().supplyPlanning().sourcing()
                .map(io.farfrontier.palemirror.frontier.v3.model.supply.SourcingRules::labourValuePerTick).orElse(0L);
        return new ProcurementSelection().preferred(new ProcurementSelection.Requirement(item, requested, deadline), List.of(a, b), labour)
                .orElseThrow().id().equals(candidateId);
    }
    private static Optional<Quote> calculate(FrontierWorldState state, GoodsParticipant seller, SubjectId source, GoodsParticipant buyer,
            String item, int requested, long price, long budget, long now, long deadline) {
        Quote best = null;
        int size = GoodsTransportOptions.parcelSize(state, item);
        int funded = FundedCargoLot.quantity(Math.min(requested, GoodsTransportOptions.maximumQuantity(state, item)), price, 0, budget);
        if (funded == 0 || !GoodsParticipantStorage.eligible(state, seller, source, item)) return Optional.empty();
        var contexts = contexts(state, seller, source, buyer, item, now);
        // Every nominal size above the goods-only funding cap produced the same
        // funded load. Keep that load once and all lower parcel breakpoints.
        // Candidate quantities never exceed either requirement, so ranking is unchanged.
        for (int quantity = funded; quantity > 0; quantity = ((quantity - 1) / size) * size) {
            var candidate = calculateQuantity(state, contexts, item, quantity, price, budget, now, deadline);
            if (candidate.isPresent() && (best == null || preferred(state, candidate.orElseThrow(), best, item, requested, price, deadline)))
                best = candidate.orElseThrow();
        }
        return Optional.ofNullable(best);
    }
    private static List<Context> contexts(FrontierWorldState state, GoodsParticipant seller, SubjectId source,
            GoodsParticipant buyer, String item, long now) {
        var contexts = new ArrayList<Context>();
        for (var mode : GoodsTradeFulfillment.Mode.values()) {
            var organizer = mode == GoodsTradeFulfillment.Mode.BUYER_COLLECTION ? buyer : seller;
            var itinerary = mode == GoodsTradeFulfillment.Mode.BUYER_COLLECTION
                    ? TransportOrganization.Itinerary.DESTINATION_COLLECTION : TransportOrganization.Itinerary.SOURCE_DELIVERY;
            var timing = ProcurementTravelForecast.read(state, source, item, buyer, itinerary);
            if (timing.isEmpty()) continue;
            var forecast = timing.orElseThrow();
            var roster = people(state, organizer);
            // Undated reserve projections can ask about an older planning instant.
            // This quote uses retained current people, never rewinds their nutrition;
            // exact departure admission still requires its actual canonical instant.
            long crewAt = Math.max(now, roster.latestNutritionTick());
            contexts.add(new Context(mode, organizer, forecast, roster.residents(), crewAt));
        }
        return List.copyOf(contexts);
    }
    private static People people(FrontierWorldState state, GoodsParticipant organizer) {
        return PEOPLE.get(state, organizer.settlementId(), () -> {
            var residents = state.humanPopulation().residentsIn(organizer.settlementId()).stream()
                    .filter(r -> state.actorLocations().get(r.id()).condition().status() == ActorLifeStatus.ALIVE)
                    .map(ResidentProfile::id).sorted().toList();
            long latest = residents.stream().mapToLong(id -> state.humanPopulation().nutrition(id).lastEvaluatedTick()).max().orElse(0);
            return new People(residents, latest);
        });
    }
    private static Optional<Quote> calculateQuantity(FrontierWorldState state, List<Context> contexts,
            String item, int requested, long price, long budget, long now, long deadline) {
        var calculation = new QuantityPreparation(state, contexts, item, requested, price, budget, now, deadline);
        while (!calculation.advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()))
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("cargo quotation interrupted");
        return calculation.result();
    }
    /** One grant assesses one transport option; affordability shrink and mode/size cursors survive yields. */
    private static final class QuantityPreparation {
        private final FrontierWorldState snapshot;
        private final List<Context> contexts;
        private final String item;
        private final int requested;
        private final long price, budget, at, deadline;
        private int context, quantity, smaller, option;
        private List<GoodsTransportOptions.Option> options;
        private Quote best;
        private boolean done;
        private QuantityPreparation(FrontierWorldState snapshot, List<Context> contexts, String item, int requested,
                                    long price, long budget, long at, long deadline) {
            this.snapshot = snapshot; this.contexts = contexts; this.item = item; this.requested = requested;
            this.price = price; this.budget = budget; this.at = at; this.deadline = deadline; quantity = requested;
        }
        boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget grant) {
            if (done) return true;
            while (context < contexts.size()) {
                if (!grant.tryAcquire()) return false;
                var current = contexts.get(context);
                if (options == null) {
                    int parcels = Math.ceilDiv(quantity, GoodsTransportOptions.parcelSize(snapshot, item));
                    options = GoodsTransportOptions.forLoad(snapshot, current.organizer(), current.forecast().journeyTicks(), parcels, current.people().size(), at);
                    option = 0; continue;
                }
                if (option == options.size()) {
                    options = null;
                    if (smaller > 0) { quantity = smaller; smaller = 0; }
                    else { context++; quantity = requested; }
                    continue;
                }
                var selected = options.get(option++);
                long cost = selected.cost().resourceExpense().raw();
                long cash = current.mode() == GoodsTradeFulfillment.Mode.SELLER_DELIVERY ? cost : 0;
                int affordable = FundedCargoLot.quantity(quantity, price, cash, budget);
                if (affordable < quantity) { smaller = Math.max(smaller, affordable); continue; }
                var crew = new Crew(current.organizer().settlementId(), selected.workers(), selected.animal(), current.forecast().journeyTicks(), current.crewAt());
                if (!CREWS.get(List.of(snapshot), () -> new BoundedValueMemo<Crew, Boolean>(512)).get(crew,
                        () -> !ExpeditionCrewAdmission.select(snapshot, crew.home(), current.people(), crew.count(), crew.asset(), crew.duration(), crew.now(), ids -> true).isEmpty())) continue;
                long labour = snapshot.bootstrap().ruleset().goodsTrade().supplyPlanning().sourcing()
                        .map(io.farfrontier.palemirror.frontier.v3.model.supply.SourcingRules::labourValuePerTick).orElse(0L);
                var curve = new LotTransportCost(List.of(new LotTransportCost.Option(quantity, quantity, selected.economicCost(labour), cash)));
                var quote = new Quote(quantity, cost, cash, current.forecast().deliveryTicks(), current.forecast().journeyTicks(), current.organizer(), current.mode(), curve, selected.cost().workerTicks());
                if (best == null || preferred(snapshot, quote, best, item, requested, price, deadline)) best = quote;
            }
            done = true; return true;
        }
        Optional<Quote> result() {
            if (!done) throw new IllegalStateException("cargo quotation is not complete");
            return Optional.ofNullable(best);
        }
    }
}
