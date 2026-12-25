package io.farfrontier.palemirror.frontier.v3.model;

import java.util.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.expedition.ExpeditionTiming;

/** Quote cost/timing advice, never arrival coverage or route authority. No asynchronous cache dependency. */
public final class ProcurementTravelForecast {
    private record Query(SubjectId source, String item, TransportOrganization.Itinerary itinerary) { }
    private record Endpoints(SubjectId source, SubjectId receiver, TransportOrganization.Itinerary itinerary) { }
    private record Positions(BlockPosition source, BlockPosition receiver) { }
    private record JourneyInput(Endpoints endpoints, Optional<TransportJourneyForecastFacts.Journey> retained,
                                Optional<Positions> positions) { }
    private static final ImmutableInputView<ImmutableResultView<Query, Optional<Estimate>>> QUOTES = new ImmutableInputView<>();
    private static final ImmutableInputView<BoundedValueMemo<JourneyInput, Estimate>> JOURNEYS = new ImmutableInputView<>();
    private record ReadKey(SubjectId source, String item, GoodsParticipant buyer, TransportOrganization.Itinerary itinerary) { }
    private static final ImmutableSnapshotView<ReadKey, Read> READS = new ImmutableSnapshotView<>(4, 256);
    private record Receiver(SubjectId id, Optional<JourneyInput> journey) { }
    static final class Read {
        private final SubjectId source;
        private final String item;
        private final GoodsParticipant buyer;
        private final TransportOrganization.Itinerary itinerary;
        private final List<Receiver> receivers;
        private final Optional<Estimate> estimate;
        private Read(FrontierWorldState state, SubjectId source, String item, GoodsParticipant buyer, TransportOrganization.Itinerary itinerary) {
            this.source = source; this.item = item; this.buyer = buyer; this.itinerary = itinerary;
            receivers = receiverFacts(state, source, item, buyer, itinerary);
            estimate = receivers.stream().flatMap(row -> row.journey().stream()).map(input -> ProcurementTravelForecast.estimate(state, input))
                    .min(Comparator.comparingLong(Estimate::journeyTicks));
        }
        Optional<Estimate> estimate() { return estimate; }
        boolean current(FrontierWorldState state) {
            if (!state.inventory().containers().containsKey(source)) return false;
            try { return receivers.equals(receiverFacts(state, source, item, buyer, itinerary)); }
            catch (IllegalArgumentException changed) { return false; }
        }
    }
    static Read capture(FrontierWorldState state, SubjectId source, String item, GoodsParticipant buyer,
                        TransportOrganization.Itinerary itinerary) {
        return READS.get(state, new ReadKey(source, item, buyer, itinerary), () -> new Read(state, source, item, buyer, itinerary));
    }
    private static List<Receiver> receiverFacts(FrontierWorldState state, SubjectId source, String item, GoodsParticipant buyer,
                                               TransportOrganization.Itinerary itinerary) {
        // Preserve the producer's encounter order, including equal-cost estimates.
        return GoodsParticipantStorage.containers(state, buyer, item).stream().map(id -> new Receiver(id,
                GoodsTradeStateSupport.receivingCapacity(state, id, item, 1) ? Optional.of(input(state, source, id, itinerary)) : Optional.empty())).toList();
    }
    public record Estimate(long deliveryTicks, long labourTicks, long journeyTicks) { }
    static Optional<Estimate> read(FrontierWorldState state, GoodsTradeOrder offer, GoodsParticipant buyer) {
        return read(state, offer.containerId(), offer.itemKind(), buyer);
    }
    static Optional<Estimate> read(FrontierWorldState state, SubjectId source, String item, GoodsParticipant buyer) {
        return read(state, source, item, buyer, TransportOrganization.Itinerary.SOURCE_DELIVERY);
    }
    static Optional<Estimate> read(FrontierWorldState state, SubjectId source, String item, GoodsParticipant buyer,
                                   TransportOrganization.Itinerary itinerary) {
        // Keep identical-draft quotation hits cheap; only journey cost facts
        // cross state boundaries. Receiving permission always uses the current draft.
        return QUOTES.get(List.of(state), () -> new ImmutableResultView<Query, Optional<Estimate>>(256))
                .get(List.of(buyer), new Query(source, item, itinerary), () -> select(state, source, item, buyer, itinerary));
    }
    private static Optional<Estimate> select(FrontierWorldState state, SubjectId source, String item, GoodsParticipant buyer,
            TransportOrganization.Itinerary itinerary) {
        return capture(state, source, item, buyer, itinerary).estimate();
    }
    /** Exact endpoints, provisional journey. Comparison must not acquire detailed
     * routes for every quotation; selected transport admission owns that proof. */
    public static Estimate between(FrontierWorldState state, SubjectId source, SubjectId receiver,
                                   TransportOrganization.Itinerary itinerary) {
        return estimate(state, input(state, source, receiver, itinerary));
    }
    private static JourneyInput input(FrontierWorldState state, SubjectId source, SubjectId receiver,
                                      TransportOrganization.Itinerary itinerary) {
        // Reservations and quote drafts change stock/funding, not journey length.
        // Mobile surfaces still invalidate on the exact actor locations; retained
        // mission proof remains conditional on its live group and immutable rules.
        var retained = TransportJourneyForecastFacts.between(state, source, receiver);
        Optional<Positions> positions = Optional.empty();
        if (retained.isEmpty()) {
            var current = ContainerPositionFacts.all(state);
            positions = Optional.of(new Positions(Objects.requireNonNull(current.get(source), "forecast source position"),
                    Objects.requireNonNull(current.get(receiver), "forecast receiver position")));
        }
        return new JourneyInput(new Endpoints(source, receiver, itinerary), retained, positions);
    }
    private static Estimate estimate(FrontierWorldState state, JourneyInput input) {
        return JOURNEYS.get(List.of(state.bootstrap()), () -> new BoundedValueMemo<>(256))
                .get(input, () -> calculate(state, input));
    }
    private static Estimate calculate(FrontierWorldState state, JourneyInput input) {
        var itinerary = input.endpoints().itinerary();
        if (input.retained().isPresent()) {
            var proof = input.retained().orElseThrow();
            // Retained length is cost advice, not fresh traversability evidence.
            boolean sameDirection = proof.itinerary() == itinerary;
            return estimate(state.bootstrap().ruleset(), sameDirection ? proof.outward() : proof.returning(),
                    sameDirection ? proof.returning() : proof.outward(), itinerary);
        }
        var positions = input.positions().orElseThrow();
        return provisional(state.bootstrap().ruleset(), positions.source(), positions.receiver(), itinerary);
    }
    /** Coarse pricing input when only the endpoint positions are established. */
    public static Estimate provisional(FrontierRuleset rules, BlockPosition origin, BlockPosition target,
                                       TransportOrganization.Itinerary itinerary) {
        long distance = origin.manhattanDistance(target);
        long edges = Math.max(1, Math.ceilDiv(Math.multiplyExact(distance,
                rules.goodsTrade().supplyPlanning().sourcing().map(policy -> policy.provisionalDistancePermille()).orElse(1000)), 1000));
        return estimate(rules, edges, edges, itinerary);
    }
    private static Estimate estimate(FrontierRuleset ruleset, long outward, long returning,
                                     TransportOrganization.Itinerary itinerary) {
        var rules = ruleset.expedition();
        var timing = ExpeditionTiming.assess(rules, outward, returning, itinerary);
        long labour = Math.addExact(Math.multiplyExact(Math.addExact(outward, returning), rules.ticksPerRouteEdge()), rules.destinationWorkTicks());
        return new Estimate(timing.deliveryTicks(), labour, timing.durationTicks());
    }
    private ProcurementTravelForecast() { }
}
