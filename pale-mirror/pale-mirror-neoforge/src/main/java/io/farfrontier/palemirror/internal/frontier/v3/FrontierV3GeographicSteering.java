package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** A forecast supplies direction; exact current geometry supplies the next nearby HOT goal. */
final class FrontierV3GeographicSteering {
    private record Prepared(FrontierWorldState geometry, Optional<SurfaceAnchor> target, Set<PedestrianGeometryRevision.Region> missing) { }
    private CompletableFuture<Prepared> preparing;
    private final Map<PedestrianGeometryRevision.Region, CompletableFuture<FrontierV3NavigationTerrain.Prospect>> surveys = new LinkedHashMap<>();
    private Prepared accepted;
    Optional<MovementOrder> next(FrontierV3ResidentEnvironment environment, FrontierV3OwnedBodyTravel.Goal goal,
            KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor origin, TravelCorridor.Point pose, io.farfrontier.palemirror.frontier.v3.api.SubjectId home,
            boolean reached, MovementOrder previous, Runnable ready) {
        if (previous != null && !reached) return Optional.of(previous);
        if (preparing != null && preparing.isDone()) { accepted = preparing.join(); preparing = null; }
        if (accepted != null && accepted.target().isPresent()) {
            var target = accepted.target().orElseThrow();
            var footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(origin, target), 4);
            if (KnownPedestrianRouteKnowledge.sameGeometryInputs(accepted.geometry(), environment.geometry(), footprint)) {
                accepted = null; return Optional.of(ActorMovement.segmentOrder(goal.order(), target));
            }
            accepted = null;
        }
        if (surveys.values().stream().anyMatch(CompletableFuture::isDone)) {
            for (var future : surveys.values()) if (future.isDone()) future.join();
            surveys.values().removeIf(CompletableFuture::isDone); accepted = null;
        }
        if (accepted != null) {
            for (var region : accepted.missing()) if (!surveys.containsKey(region)) environment.prospect(region, true).ifPresent(future -> {
                surveys.put(region, future); future.whenComplete((ignored, failure) -> ready.run());
            });
            if (accepted.missing().isEmpty()) accepted = null;
            return Optional.empty();
        }
        if (preparing == null) {
            var geometry = goal.geometry();
            environment.<Prepared>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home), goal.urgency(), () -> {
                var corridor = goal.corridor().orElseThrow();
                var destination = goal.order().legalStations().getFirst();
                if (FrontierV3GeographicTravel.point(destination).distance(pose) <= 32)
                    return Optional.of(new Prepared(geometry, Optional.of(destination), Set.of()));
                var exits = PedestrianLocalDeparture.exteriorTargets(geometry, home, origin);
                if (!exits.isEmpty()) return Optional.of(new Prepared(geometry, exits.stream().filter(knowledge::clearStation)
                        .min(Comparator.comparingDouble(value -> FrontierV3GeographicTravel.point(value).distance(pose))), Set.of()));
                double work = Math.min(corridor.totalCost(), corridor.closestWork(pose) + 24);
                for (var passage : geometry.navigationGeometry().passages()) {
                    var crossing = passage.crossing(corridor);
                    if (crossing.isPresent() && work >= crossing.orElseThrow().enter() && work <= crossing.orElseThrow().exit())
                        work = Math.min(corridor.totalCost(), crossing.orElseThrow().exit() + 4);
                }
                var next = corridor.pointAt(work);
                int x = (int) Math.floor(next.x()), z = (int) Math.floor(next.z());
                var missing = new LinkedHashSet<PedestrianGeometryRevision.Region>(); var candidates = new ArrayList<SurfaceAnchor>();
                for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                    if (!knowledge.geometry().supportColumnKnown(x + dx, z + dz)) missing.add(new PedestrianGeometryRevision.Region((x + dx) >> 4, (z + dz) >> 4));
                    for (var surface : knowledge.surfacesAt(x + dx, z + dz)) if (knowledge.clearStation(surface)) candidates.add(surface);
                }
                var selected = candidates.stream().filter(value -> !value.equals(origin))
                        .min(Comparator.comparingDouble(value -> FrontierV3GeographicTravel.point(value).distance(next)));
                return Optional.of(new Prepared(geometry, selected, Set.copyOf(missing)));
            }).ifPresent(future -> { preparing = future; future.whenComplete((ignored, failure) -> ready.run()); });
        }
        return Optional.empty();
    }
    void clear() { if (preparing != null) preparing.cancel(false); preparing = null; accepted = null; surveys.clear(); }
}
