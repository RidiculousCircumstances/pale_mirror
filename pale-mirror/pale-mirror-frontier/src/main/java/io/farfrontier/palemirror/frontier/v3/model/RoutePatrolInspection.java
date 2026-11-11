package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockInteractionReach;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** A patrol inspects a reported road loss before walking onto its unsafe
 * approach. Exact current bodies, rather than a distant route ID, bound inspection. */
public final class RoutePatrolInspection {
    private static final BlockInteractionReach REACH = BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN;
    private RoutePatrolInspection() { }
    public static int endExclusive(List<BlockPosition> route, int cursor) {
        return Math.min(route.size() - 1, Math.addExact(cursor, Math.ceilDiv(REACH.radiusMilli(), 1000)));
    }
    /** Pure COLD preview; earlier formation events in this same batch establish these bodies. */
    public static Optional<BlockPosition> retained(FrontierWorldState state, RoutePatrol patrol, List<BlockPosition> route) {
        return visible(state, patrol, route, FrontierRoutePatrolSceneSupport.bodies(patrol)::get);
    }
    /** Native selection and replay both require independently recorded current actor positions. */
    public static Optional<BlockPosition> observed(FrontierWorldState state, RoutePatrol patrol) {
        return visible(state, patrol, patrol.route(), actor -> state.actorLocations().get(actor).body());
    }
    private static Optional<BlockPosition> visible(FrontierWorldState state, RoutePatrol patrol, List<BlockPosition> route,
            Function<SubjectId, BodyPosition> bodies) {
        int end = endExclusive(route, patrol.routeIndex());
        for (int index = patrol.routeIndex(); index < end; index++) {
            var loss = FrontierRouteNetwork.firstObstructionOnCarriagewaySegment(route, index, state.physicalDeltas());
            if (loss.isPresent() && patrol.memberIds().stream().anyMatch(actor ->
                    state.actorLocations().get(actor).condition().status() == ActorLifeStatus.ALIVE
                            && REACH.contains(bodies.apply(actor).supportingSurface(), loss.orElseThrow()))) return loss;
        }
        return Optional.empty();
    }
}
