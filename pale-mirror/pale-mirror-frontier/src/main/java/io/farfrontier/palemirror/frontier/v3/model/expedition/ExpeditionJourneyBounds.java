package io.farfrontier.palemirror.frontier.v3.model.expedition;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.group.GroupRendezvous;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import java.util.ArrayList;
import java.util.List;
import java.util.IntSummaryStatistics;

/** Cheap necessary travel bound for any declared pedestrian expedition. It
 * needs no geometry construction/search and proves neither a route nor arrival. */
public final class ExpeditionJourneyBounds {
    public static long minimumDuration(FrontierWorldState state, ShipmentEndpoint sender, ShipmentEndpoint receiver) {
        var from = new ArrayList<>(ShipmentEndpointComposition.stations(state, sender));
        from.add(sender.station());
        var to = new ArrayList<>(ShipmentEndpointComposition.stations(state, receiver));
        to.add(receiver.station());
        long edges = GroupRendezvous.minimumHorizontalSeparation(from, to);
        // A weak bound for nearby endpoints avoids pretending that a guessed
        // assembly station or provisional distance is the actual shortest trip.
        return edges == 0 ? 0 : state.bootstrap().ruleset().expedition().plannedDuration(edges, edges);
    }
    /** Food before the first possible supplier visit. Positive advice never secures the return leg. */
    public static long minimumFirstLegDuration(FrontierWorldState state, ShipmentEndpoint sender, ShipmentEndpoint receiver) {
        var from = new ArrayList<>(ShipmentEndpointComposition.stations(state, sender)); from.add(sender.station());
        var to = new ArrayList<>(ShipmentEndpointComposition.stations(state, receiver)); to.add(receiver.station());
        long edges = GroupRendezvous.minimumHorizontalSeparation(from, to);
        return edges == 0 ? 0 : state.bootstrap().ruleset().expedition().plannedDuration(edges, 0);
    }
    /** Every round trip must visit a pickup and a receiver. Their
     * contact envelopes bound the loaded leg regardless of rendezvous. */
    public static long minimumCargoRoundTrip(ExpeditionRules time, List<BlockPosition> pickupBlocks,
                                               List<BlockPosition> receivingBlocks) {
        long edges = minimumCargoLegEdges(pickupBlocks, receivingBlocks);
        return time.plannedDuration(edges, edges);
    }
    /** Optimistic horizontal edges, before applying travel time or its margin.
     * Include every declared endpoint when using this as a rejection bound. */
    public static long minimumCargoLegEdges(List<BlockPosition> pickupBlocks, List<BlockPosition> receivingBlocks) {
        if (pickupBlocks.isEmpty() || receivingBlocks.isEmpty())
            throw new IllegalArgumentException("cargo bound requires two declared storage endpoints");
        long x = intervalGap(pickupBlocks.stream().mapToInt(BlockPosition::x).summaryStatistics(),
                receivingBlocks.stream().mapToInt(BlockPosition::x).summaryStatistics());
        long z = intervalGap(pickupBlocks.stream().mapToInt(BlockPosition::z).summaryStatistics(),
                receivingBlocks.stream().mapToInt(BlockPosition::z).summaryStatistics());
        int twoContacts = 2 * Math.ceilDiv(BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.radiusMilli(), 1000);
        // Geographic travel admits diagonal motion. Manhattan distance would be an
        // upper estimate here and could reject an actually affordable shipment.
        return (long) Math.ceil(Math.hypot(Math.max(0, x - twoContacts), Math.max(0, z - twoContacts)));
    }
    private static long intervalGap(IntSummaryStatistics left, IntSummaryStatistics right) {
        return Math.max(0L, Math.max((long) left.getMin() - right.getMax(), (long) right.getMin() - left.getMax()));
    }
    private ExpeditionJourneyBounds() { }
}
