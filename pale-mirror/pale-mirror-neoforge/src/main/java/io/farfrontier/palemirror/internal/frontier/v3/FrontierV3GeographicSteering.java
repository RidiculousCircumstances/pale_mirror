package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Forecast direction becomes movement only after an addressed, connected local search. */
final class FrontierV3GeographicSteering {
    private record Prepared(List<SurfaceAnchor> route, Set<PedestrianGeometryRevision.Region> missing,
            Optional<FrontierV3GeographicTravel.Waiting> forecast, Optional<SurfaceAnchor> refused, String unavailable) {
        static Prepared route(List<SurfaceAnchor> path) { return new Prepared(List.copyOf(path), Set.of(), Optional.empty(), Optional.empty(), ""); }
    }
    private static final class Planning {
        final FrontierV3OwnedBodyTravel.Goal goal;
        final SurfaceAnchor origin;
        final TravelCorridor.Point pose;
        final SubjectId home;
        final UnitNavigationProfile profile;
        final PedestrianPreparationWaitIndex.Key key;
        final Set<PassageRefinementArea> passages;
        final FrontierV3GeographicTravel.Read geographicRead;
        KnownPedestrianRouteKnowledge knowledge;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Prepared>>> future;
        boolean waiting;
        Planning(FrontierV3OwnedBodyTravel.Goal goal, SurfaceAnchor origin, TravelCorridor.Point pose, SubjectId home, UnitNavigationProfile profile, Set<PassageRefinementArea> extra) {
            this.goal = goal; this.origin = origin; this.pose = pose; this.home = home;
            this.profile = profile;
            var all = new LinkedHashSet<>(goal.geometry().navigationGeometry().passages()); all.addAll(extra); passages = Set.copyOf(all);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.BODY, goal.order().actorId()),
                    new CommandId("executor:geographic-steering/" + goal.order().actorId().value().replace(':', '/') + "/" + goal.grant().execution().generation()));
            geographicRead = new FrontierV3GeographicTravel.Read(key.owner());
        }
        Optional<Prepared> advance(FrontierV3ResidentEnvironment environment) {
            if (knowledge == null) knowledge = goal.knowledge().get(); // same snapshot as the result's geometry label
            var corridor = goal.corridor().orElseThrow();
            var next = corridor.pointAt(Math.min(corridor.totalCost(), corridor.closestWork(pose) + 24));
            try {
                var geometry = knowledge.routeToAnyRequest(origin, List.of(origin)).geometry();
                var exits = PedestrianLocalDeparture.exteriorTargets(goal.geometry(), home, origin, profile);
                if (!exits.isEmpty()) return Optional.of(Prepared.route(knowledge.plannedToAny(origin, exits)));
                if (GeographicRouteRefinement.first(passages, corridor).isPresent()) {
                    var end = corridor.points().getLast();
                    var endpoint = SurfaceAnchor.at((int) Math.floor(end.x()), (int) Math.floor(end.y()) - 1, (int) Math.floor(end.z()));
                    corridor = environment.geographicTravel().orElseThrow().estimate(pose, List.of(endpoint), geographicRead).corridor();
                    var refined = GeographicRouteRefinement.prepare(passages, geometry, origin, corridor);
                    if (!refined.local().isEmpty()) return Optional.of(Prepared.route(refined.local()));
                    corridor = refined.corridor().orElseThrow();
                    next = corridor.pointAt(Math.min(corridor.totalCost(), 24));
                }
                if (FrontierV3GeographicTravel.point(goal.order().legalStations().getFirst()).distance(pose) <= 32)
                    return Optional.of(Prepared.route(knowledge.plannedSegment(origin, goal.order())));
                return Optional.of(Prepared.route(GeographicRouteRefinement.toward(geometry, origin, next)));
            } catch (FrontierV3GeographicTravel.Waiting wait) {
                return Optional.of(new Prepared(List.of(), Set.of(), Optional.of(wait), Optional.empty(), ""));
            } catch (FrontierV3GeographicTravel.Unavailable unavailable) {
                return Optional.of(new Prepared(List.of(), Set.of(), Optional.empty(), Optional.empty(), unavailable.status + ":" + unavailable.getMessage()));
            } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.awaitable()) return Optional.empty();
                var missing = new LinkedHashSet<PedestrianGeometryRevision.Region>();
                int x = (int) Math.floor(next.x()), z = (int) Math.floor(next.z());
                for (int cx = Math.min(origin.x(), x) - 16; cx <= Math.max(origin.x(), x) + 16; cx++)
                    for (int cz = Math.min(origin.z(), z) - 16; cz <= Math.max(origin.z(), z) + 16; cz++)
                        if (!knowledge.geometry().supportColumnKnown(cx, cz)) missing.add(new PedestrianGeometryRevision.Region(cx >> 4, cz >> 4));
                return Optional.of(new Prepared(List.of(), Set.copyOf(missing), Optional.empty(),
                        Optional.of(SurfaceAnchor.at(x, (int) Math.floor(next.y()) - 1, z)), ""));
            }
        }
    }
    private Planning task;
    private final Set<PassageRefinementArea> localFailures = new LinkedHashSet<>();
    private final Map<PedestrianGeometryRevision.Region, CompletableFuture<FrontierV3NavigationTerrain.Prospect>> surveys = new LinkedHashMap<>();
    private List<SurfaceAnchor> route = List.of();
    private KnownPedestrianRouteKnowledge routeKnowledge;
    private CompletableFuture<?> forecast;
    private String unavailable = "";
    String status() { return unavailable.isEmpty() ? "PREPARING" : unavailable; }
    List<SurfaceAnchor> route() { return route; }
    Optional<KnownPedestrianRouteKnowledge> knowledge() { return Optional.ofNullable(routeKnowledge); }
    Optional<MovementOrder> next(FrontierV3ResidentEnvironment environment, FrontierV3OwnedBodyTravel.Goal goal,
            SurfaceAnchor origin, TravelCorridor.Point pose, SubjectId home, UnitNavigationProfile profile, long tick, boolean reached, MovementOrder previous, Runnable ready) {
        if (previous != null && !reached) return Optional.of(previous);
        if (forecast != null && !forecast.isDone()) return Optional.empty();
        forecast = null;
        if (!surveys.isEmpty()) {
            for (var future : surveys.values()) if (future.isDone()) future.join();
            surveys.values().removeIf(CompletableFuture::isDone);
            if (!surveys.isEmpty()) return Optional.empty();
            discardTask();
        }
        if (task == null) task = new Planning(goal, origin, pose, home, profile, localFailures);
        var corridor = task.goal.corridor().orElseThrow();
        var point = corridor.pointAt(Math.min(corridor.totalCost(), corridor.closestWork(task.pose) + 24));
        var footprint = KnownPedestrianRouteKnowledge.geometryFootprint(List.of(task.origin,
                SurfaceAnchor.at((int) Math.floor(point.x()), task.origin.y(), (int) Math.floor(point.z()))), 20);
        if (!task.profile.equals(profile) || !task.origin.equals(origin) || !KnownPedestrianRouteKnowledge.sameGeometryInputs(task.goal.geometry(), goal.geometry(), footprint)) {
            discardTask(); unavailable = ""; return Optional.empty();
        }
        if (!unavailable.isEmpty()) return Optional.empty();
        var cursor = task;
        if (cursor.waiting && !FrontierV3ResidentNavigation.nativeReady(cursor.key)) return Optional.empty();
        cursor.waiting = false;
        if (cursor.future != null) {
            if (!cursor.future.isDone()) return Optional.empty();
            var step = cursor.future.join(); cursor.future = null;
            var result = step.observation().result();
            if (result.isEmpty()) { cursor.waiting = FrontierV3ResidentNavigation.awaitNative(cursor.key, step, ready); return Optional.empty(); }
            var selected = result.orElseThrow();
            if (!selected.unavailable().isEmpty()) { unavailable = selected.unavailable(); return Optional.empty(); }
            if (selected.forecast().isPresent()) {
                selected.forecast().orElseThrow().dependency.ifPresent(value -> { forecast = value; value.whenComplete((ignored, failure) -> ready.run()); });
                return Optional.empty();
            }
            var routeFootprint = KnownPedestrianRouteKnowledge.geometryFootprint(selected.route().isEmpty() ? List.of(cursor.origin, selected.refused().orElse(cursor.origin)) : selected.route(), 4);
            if (!cursor.origin.equals(origin) || !KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.goal.geometry(), environment.geometry(), routeFootprint)) {
                discardTask(); return Optional.empty();
            }
            if (!selected.route().isEmpty()) {
                route = selected.route(); routeKnowledge = cursor.knowledge; discardTask();
                return Optional.of(ActorMovement.segmentOrder(goal.order(), route.getLast()));
            }
            for (var region : selected.missing()) environment.geometry(region, Set.of()).ifPresent(future -> {
                surveys.put(region, future); future.whenComplete((ignored, failure) -> ready.run());
            });
            if (surveys.isEmpty() && selected.refused().isPresent()) {
                var target = selected.refused().orElseThrow();
                int x = Math.min(origin.x(), target.x()) - 4, z = Math.min(origin.z(), target.z()) - 4;
                int width = Math.abs(origin.x() - target.x()) + 9, depth = Math.abs(origin.z() - target.z()) + 9;
                if (width <= 128 && depth <= 128) {
                    var area = new PassageRefinementArea(goal.corridor().orElseThrow().geography(), new WorldBounds(x, z, width, depth),
                            profile, origin, target, tick);
                    rejected(environment, area);
                }
            }
            discardTask(); return Optional.empty();
        }
        FrontierV3ResidentNavigation.prepareAssignedRouteRead(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, home), cursor.key, goal.urgency(), () -> cursor.advance(environment))
                .ifPresent(future -> { cursor.future = future; future.whenComplete((ignored, failure) -> ready.run()); });
        return Optional.empty();
    }
    void rejected(FrontierV3ResidentEnvironment environment, PassageRefinementArea area) {
        if (localFailures.size() >= 32) localFailures.remove(localFailures.iterator().next());
        localFailures.add(area); environment.learnPassage(area); discardTask(); route = List.of();
    }
    private void discardTask() {
        if (task != null) { if (task.future != null) task.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(task.key); }
        task = null;
    }
    void clear() { discardTask(); localFailures.clear(); surveys.clear(); forecast = null; unavailable = ""; routeKnowledge = null; route = List.of(); }
}
