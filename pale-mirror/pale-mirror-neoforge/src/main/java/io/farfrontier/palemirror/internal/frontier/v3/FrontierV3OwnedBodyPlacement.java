package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Rebuildable local birth proposals. The common controller still owns insertion and native contact proof. */
final class FrontierV3OwnedBodyPlacement {
    record Proposal(List<SurfaceAnchor> surfaces, Map<SurfaceAnchor, List<SurfaceAnchor>> routes) {
        Proposal { surfaces = List.copyOf(surfaces); routes = Map.copyOf(routes); }
        FrontierV3BodyPlacement.Permission permission(SurfaceAnchor candidate) {
            if (candidate.equals(surfaces.getFirst())) return FrontierV3BodyPlacement.Permission.exact(true);
            var route = routes.get(candidate);
            return route == null ? FrontierV3BodyPlacement.Permission.exact(false) : FrontierV3BodyPlacement.Permission.connected(route);
        }
        FrontierV3NavigationScope scope() {
            return new FrontierV3NavigationScope.Restricted(LocalNavigationEnvelope.around(
                    surfaces.getFirst().standingBody(), surfaces.getFirst().standingBody()));
        }
        static Proposal exact(SurfaceAnchor origin) { return new Proposal(List.of(origin), Map.of()); }
    }
    private record Key(ActorBodyId incarnation, ActorLocation location) { }
    private record Prepared(Key key, FrontierWorldState geometry, Proposal proposal) { }
    private final FrontierV3ResidentOwners.ResidentHandle resident;
    private final Runnable ready;
    private Key key;
    private Prepared accepted;
    private CompletableFuture<Prepared> preparing;

    FrontierV3OwnedBodyPlacement(FrontierV3ResidentOwners.ResidentHandle resident, Runnable ready) {
        this.resident = resident; this.ready = ready;
    }
    Proposal read(ServerLevel level, FrontierV3ResidentEnvironment environment, ActorBodyState state, ActorBodyId incarnation) {
        var origin = state.location().supportingSurface();
        var exact = Proposal.exact(origin);
        // Exact saved fractional contacts retain their existing reconstruction protocol.
        // A blocked or airborne origin is not permission to jump through terrain.
        var floor = new BlockPos(origin.x(), origin.y(), origin.z());
        if ((state.location().departurePose().isPresent() || state.location().coldContact().isPresent()||state.location().coldTransitPoint().isPresent())
                || !floor.above().equals(FrontierV3StandingPosition.aboveExactFloor(level, floor, state.location().navigationProfile()))
                || !FrontierV3BodyPlacement.occupied(level, FrontierV3ActorCarrierFactory.physicalType(state.location().kind()), origin)) {
            clear(); return exact;
        }
        var authority = resident.authorityView().map(value -> value.state()).orElse(null);
        if (authority == null || authority.profile().isEmpty()) return exact;
        var currentKey = new Key(incarnation, state.location());
        if (!currentKey.equals(key)) { clear(); key = currentKey; }
        if (preparing != null && preparing.isDone()) { accepted = preparing.join(); preparing = null; }
        var geometry = environment.geometry();
        int radius = state.location().navigationProfile().footprintRadius() + 4;
        var area = new WorldBounds(origin.x() - radius, origin.z() - radius, radius * 2 + 1, radius * 2 + 1);
        if (preparing == null && (accepted == null || !KnownPedestrianRouteKnowledge.sameGeometryInputs(accepted.geometry(), geometry, area))) {
            var profile = authority.profile().orElseThrow();
            var facts = ActorActuationFacts.owned(state.owner(), state.location(),
                    Optional.of(state.require(incarnation)), authority);
            environment.<Prepared>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, profile.settlementId()),
                    ScheduledExecutionUrgency.ORDINARY, () -> {
                        var knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, List.of());
                        Map<SurfaceAnchor, List<SurfaceAnchor>> routes;
                        try { routes = knowledge.localPlacementRoutes(origin); }
                        catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) { routes = Map.of(); }
                        var surfaces = new ArrayList<>(List.of(origin));
                        for (var candidate : routes.keySet()) if (!candidate.equals(origin)) surfaces.add(candidate);
                        return Optional.of(new Prepared(currentKey, geometry, new Proposal(surfaces, routes)));
                    }).ifPresent(value -> { preparing = value; value.whenComplete((ignored, error) -> ready.run()); });
        }
        // Adopt completed bounded work even if another region changed meanwhile.
        // The controller proves native occupancy and the complete connecting path again.
        return accepted != null && accepted.key().equals(currentKey) ? accepted.proposal() : exact;
    }
    void clear() {
        if (preparing != null) preparing.cancel(false);
        preparing = null; accepted = null; key = null;
    }
}
