package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning;
import io.farfrontier.palemirror.frontier.v3.model.navigation.WaterCrossing;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.*;

/** One ephemeral journey under the caller's exact order/body permission.
 * Known planning selects bounded detail; Minecraft executes local legs only.
 * Neither a prefix endpoint nor local refusal is semantic arrival/disconnection. */
final class FrontierV3RouteNavigation {
    static final int MAX_LEG_SUPPORTS = 12;
    private static final Map<Mob, Leg> LEGS = new WeakHashMap<>();
    private record Journey(FrontierV3GoalNavigation.Goal goal,
                           FrontierV3GoalNavigation.ProviderPermission permission, long refreshedAt) { }
    private static final Map<Mob, Journey> JOURNEYS = new WeakHashMap<>();
    private static final Map<Mob, Retry> RETRIES = new WeakHashMap<>();
    private record RouteWait(FrontierV3GoalNavigation.Goal goal,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex.Key key,
            SurfaceAnchor origin, Object version, String reason) { }
    private static final Map<Mob, RouteWait> ROUTE_WAITS = new WeakHashMap<>();
    private static final Map<Mob, Lookahead> LOOKAHEADS = new WeakHashMap<>();
    private record WaterHandoff(MovementOrder order,WaterCrossing crossing){}
    private static final Map<Mob,WaterHandoff> WATER_HANDOFFS=new WeakHashMap<>();
    static Optional<WaterCrossing> waterHandoff(Mob actor,MovementOrder order){
        var handoff=WATER_HANDOFFS.get(actor);
        if(handoff==null)return Optional.empty();
        if(!ActorMovement.sameGoalIdentity(order,handoff.order())){WATER_HANDOFFS.remove(actor);return Optional.empty();}
        return Optional.of(handoff.crossing());
    }
    static void consumeWaterHandoff(Mob actor){WATER_HANDOFFS.remove(actor);}
    static boolean hasWaterHandoff(Mob actor){return WATER_HANDOFFS.containsKey(actor);}
    private static final class Lookahead {
        final RouteWait address;
        final java.util.concurrent.CompletableFuture<PedestrianRoutePlanning.Prepared<RouteAdvice>> preparation;
        boolean published;
        Lookahead(RouteWait address, java.util.concurrent.CompletableFuture<PedestrianRoutePlanning.Prepared<RouteAdvice>> preparation) {
            this.address = address; this.preparation = preparation;
        }
    }
    record Leg(FrontierV3GoalNavigation.Goal goal, List<SurfaceAnchor> route,
               int startIndex, List<SurfaceAnchor> stations) { }
    private record Retry(FrontierV3GoalNavigation.Goal goal, long at,
                         FrontierV3MinecraftGoalNavigation.Result result, FrontierV3GoalNavigation.ProviderPermission permission,
                         SurfaceAnchor origin, Object version) { }
    private FrontierV3RouteNavigation() { }

    static FrontierV3MinecraftGoalNavigation.Result pursue(ServerLevel level, Mob actor,
            FrontierV3GoalNavigation.Goal goal, FrontierV3GoalNavigation.ProviderPermission permission) {
        var result = pursueRetained(level, actor, goal, permission);
        retain(actor, new Journey(goal, permission, level.getGameTime()), result);
        return result;
    }

    /** Continue the exact admitted journey, including traffic retries and local-leg
     * handoff. A sparse economic review is not the clock of physical movement. */
    static void advanceAtEntityBoundary(ServerLevel level, Mob actor) {
        var journey = JOURNEYS.get(actor);
        if (journey == null) return;
        if (!journey.permission().current(actor)
                || journey.permission().requiresPeriodicRefresh()
                    && level.getGameTime() - journey.refreshedAt() > FrontierV3MinecraftGoalNavigation.retryIntervalTicks()) {
            stop(actor); FrontierV3MinecraftGoalNavigation.stop(actor); return;
        }
        var result = pursueRetained(level, actor, journey.goal(), journey.permission());
        // A physical continuation never renews a periodically refreshed authority.
        retain(actor, journey, result);
    }

    /** Courtesy follows the retained semantic journey through native handoffs and
     * preparation gaps; arrival, replacement and authority expiry still retire it. */
    static boolean hasCommand(Mob actor, FrontierV3MinecraftGoalNavigation.Demand expected) {
        var journey = JOURNEYS.get(actor);
        return expected.order().isPresent() && journey != null && journey.permission().current(actor)
                && (!journey.permission().requiresPeriodicRefresh() || actor.level() instanceof ServerLevel level
                    && level.getGameTime() - journey.refreshedAt() <= FrontierV3MinecraftGoalNavigation.retryIntervalTicks())
                && expected.sameCommand(journey.goal().legalStations(), journey.goal().scope(), journey.goal().order());
    }

    static String demandDifference(Mob actor, FrontierV3MinecraftGoalNavigation.Demand expected) {
        var journey = JOURNEYS.get(actor);
        return journey == null ? "ABSENT" : "current=" + journey.permission().current(actor)
                + ";scope=" + expected.scope().equals(journey.goal().scope())
                + ";order=" + expected.order().equals(journey.goal().order());
    }

    private static void retain(Mob actor, Journey journey, FrontierV3MinecraftGoalNavigation.Result result) {
        boolean continuing = result.status() == FrontierV3MinecraftGoalNavigation.Status.IN_PROGRESS
                || result.status() == FrontierV3MinecraftGoalNavigation.Status.WAITING
                || result.blockReason().equals(Optional.of(FrontierV3GoalNavigation.BlockReason.TRAFFIC_BLOCKED));
        if (continuing && journey.permission().current(actor)) JOURNEYS.put(actor, journey);
        else {
            JOURNEYS.remove(actor);
            WATER_HANDOFFS.remove(actor);
            releaseRouteWait(actor);
            FrontierV3ShortcutNavigation.stop(actor);
        }
    }

    private static FrontierV3MinecraftGoalNavigation.Result pursueRetained(ServerLevel level, Mob actor,
            FrontierV3GoalNavigation.Goal goal, FrontierV3GoalNavigation.ProviderPermission permission) {
        var result = pursueSelected(level, actor, goal, permission);
        if (result.status() == FrontierV3MinecraftGoalNavigation.Status.ARRIVED
                && !goal.legalStations().contains(result.arrivedStation().orElseThrow()))
            return new FrontierV3MinecraftGoalNavigation.Result(FrontierV3MinecraftGoalNavigation.Status.IN_PROGRESS,
                    "local-leg-reached;semantic-goal-retained");
        if (result.transitHint().isEmpty() || !permission.current(actor)) return result;
        var admitted = FrontierV3MinecraftGoalNavigation.acceptFrontier(level, actor, goal, result, permission);
        if (admitted.isEmpty())
            return waiting("native-frontier-no-longer-current");
        var advanced = admitted.orElseThrow();
        if (advanced.status() == FrontierV3MinecraftGoalNavigation.Status.IN_PROGRESS) {
            var route = result.transitHint();
            LEGS.put(actor, new Leg(goal, route, 0, List.of(route.getLast())));
        }
        return advanced.status() == FrontierV3MinecraftGoalNavigation.Status.ARRIVED
                && !goal.legalStations().contains(advanced.arrivedStation().orElseThrow())
                ? new FrontierV3MinecraftGoalNavigation.Result(FrontierV3MinecraftGoalNavigation.Status.IN_PROGRESS,
                    "native-frontier-reached;semantic-goal-retained") : advanced;
    }

    private static FrontierV3MinecraftGoalNavigation.Result pursueSelected(ServerLevel level, Mob actor,
            FrontierV3GoalNavigation.Goal goal, FrontierV3GoalNavigation.ProviderPermission permission) {
        return pursueSelected(level, actor, goal, permission, false);
    }
    /** @param refined the last leg ended in this same call. Its successor comes from a route search at the actual body:
     * a hint or a prepared departure may end where the body already stands, and would then be finished forever. */
    private static FrontierV3MinecraftGoalNavigation.Result pursueSelected(ServerLevel level, Mob actor,
            FrontierV3GoalNavigation.Goal goal, FrontierV3GoalNavigation.ProviderPermission permission, boolean refined) {
        Objects.requireNonNull(permission, "route provider permission");
        var handoff=WATER_HANDOFFS.get(actor);
        if(handoff!=null&&goal.order().filter(order->ActorMovement.sameGoalIdentity(order,handoff.order())).isEmpty())WATER_HANDOFFS.remove(actor);
        if (!permission.current(actor)) {
            stop(actor);
            return new FrontierV3MinecraftGoalNavigation.Result(
                    FrontierV3MinecraftGoalNavigation.Status.AMBIGUOUS, "stale-provider-authority");
        }
        Leg leg = LEGS.get(actor);
        if (leg != null && continuedGoal(goal, leg.goal()) != leg.goal()) {
            stop(actor); FrontierV3MinecraftGoalNavigation.stop(actor); leg = null;
        }
        if (arrived(level, actor, goal.legalStations())) {
            stop(actor);
            return FrontierV3MinecraftGoalNavigation.pursue(level, actor, goal.legalStations(),
                    goal.scope(), goal.order(), permission, true);
        }
        var retry = RETRIES.get(actor);
        if (retry != null && continuedGoal(goal, retry.goal()) == retry.goal() && level.getGameTime() < retry.at()
                && FrontierV3SupportedBodyCapture.observe(level, actor).filter(body -> body.supportingSurface().equals(retry.origin())).isPresent()
                && permission.routeKnowledge(goal).filter(knowledge -> knowledge.geometry().version().equals(retry.version())).isPresent())
            return retry.result();
        RETRIES.remove(actor);
        if (leg == null) {
            var route = refined ? List.<SurfaceAnchor>of() : goal.routeHint();
            // Probe only a short goal cheaply first. A destination inside the
            // native search radius can still require a long multi-floor detour;
            // use the known graph to select local legs before exploring it.
            // A local native refusal does
            // not establish disconnection in the shared known graph. Request its
            // bounded detail before repeating the same failed terminal search.
            // Traffic, unavailable chunks and hard-contract failures keep their
            // own dispositions; they are not missing strategic route detail.
            if (route.isEmpty() && (permission.nativePlanningOnly()
                    || shortApproach(actor, goal.legalStations()) && !hasPreparedDeparture(actor, goal) || permission.routeKnowledge(goal).isEmpty())) {
                var direct = FrontierV3MinecraftGoalNavigation.pursue(level, actor, goal.legalStations(),
                        goal.scope(), goal.order(), permission, true);
                if (permission.nativePlanningOnly() || !refineLocalRefusal(direct)
                        || permission.routeKnowledge(goal).isEmpty()) { releaseRouteWait(actor); return direct; }
            }
            if (route.isEmpty()) {
                var planned = plan(level, actor, goal, permission, !refined);
                if (planned.result().isPresent()) return planned.result().orElseThrow();
                route = planned.route();
            }
            leg = leg(goal, route, nearest(actor, route));
            if (leg.stations().isEmpty() || !local(actor, leg.stations())) {
                var planned = plan(level, actor, goal, permission, false);
                if (planned.result().isPresent()) return planned.result().orElseThrow();
                leg = leg(goal, planned.route(), 0);
            }
            LEGS.put(actor, leg);
        }
        var passing = FrontierV3MinecraftGoalNavigation.transitHandoff(actor,
                new FrontierV3MinecraftGoalNavigation.Demand(leg.stations(), goal.scope(), goal.order()), goal.legalStations());
        if (passing.isPresent()) {
            var continued = afterTransitHandoff(leg, passing.orElseThrow());
            if (continued.isEmpty()) {
                LEGS.remove(actor);
                FrontierV3ShortcutNavigation.stop(actor);
                // Original semantic goal remains unacknowledged.
                return refined ? waiting("transit-leg-passed-at-departure;semantic-goal-retained") : pursueSelected(level, actor, goal, permission, true);
            }
            leg = continued.orElseThrow(); LEGS.put(actor, leg);
        }
        var shortcut = FrontierV3ShortcutNavigation.betterRoute(level, actor, leg, permission);
        if (!shortcut.isEmpty()) {
            releaseRouteWait(actor);
            FrontierV3MinecraftGoalNavigation.stop(actor);
            leg = leg(goal, shortcut, 0);
            LEGS.put(actor, leg);
        }
        var result = pursueLeg(level, actor, leg, permission);
        if (refineLocalRefusal(result)) {
            // A terminal native attempt can also be a failed fallback from a
            // transit leg. Its refusal must return to the shared route graph;
            // retaining that direct leg forever prevents any further refinement.
            FrontierV3ShortcutNavigation.stop(actor);
            if (!leg.stations().stream().allMatch(goal.legalStations()::contains) && local(actor, goal.legalStations())) {
                leg = new Leg(goal, goal.legalStations(), 0, goal.legalStations());
                LEGS.put(actor, leg);
                return pursueLeg(level, actor, leg, permission);
            }
            LEGS.remove(actor);
            FrontierV3MinecraftGoalNavigation.stop(actor);
            var replanned = plan(level, actor, goal, permission, false);
            if (replanned.result().isPresent()) return replanned.result().orElseThrow();
            var replacement = leg(goal, replanned.route(), 0);
            LEGS.put(actor, replacement);
            var advanced = pursueLeg(level, actor, replacement, permission);
            return advanced.status() == FrontierV3MinecraftGoalNavigation.Status.BLOCKED && advanced.transitHint().isEmpty()
                    ? waiting("local-leg-blocked;semantic-goal-retained") : advanced;
        }
        if (result.status() == FrontierV3MinecraftGoalNavigation.Status.IN_PROGRESS)
            prefetch(actor, leg, permission);
        if (result.status() != FrontierV3MinecraftGoalNavigation.Status.ARRIVED) return result;
        SurfaceAnchor reached = result.arrivedStation().orElseThrow();
        if (goal.legalStations().contains(reached)) { stop(actor); return result; }
        int index = leg.route().subList(leg.startIndex(), leg.route().size()).indexOf(reached);
        if (index < 0) throw new IllegalStateException("local arrival escaped its retained route segment");
        int next = leg.startIndex() + index;
        if (next == leg.route().size() - 1) {
            // Refine the next prefix from the actual body, retaining the same order.
            LEGS.remove(actor);
            FrontierV3ShortcutNavigation.stop(actor);
            return refined ? waiting("local-leg-ends-at-departure;semantic-goal-retained") : pursueSelected(level, actor, goal, permission, true);
        }
        leg = leg(goal, leg.route(), next); LEGS.put(actor, leg);
        return pursueLeg(level, actor, leg, permission);
    }
    private static void prefetch(Mob actor, Leg leg, FrontierV3GoalNavigation.ProviderPermission permission) {
        var goal = leg.goal(); var origin = leg.route().getLast();
        if (goal.order().isEmpty() || goal.legalStations().contains(origin)) return;
        var lookahead = LOOKAHEADS.get(actor);
        if (lookahead != null) {
            if (origin.equals(lookahead.address.origin()) && continuedGoal(goal, lookahead.address.goal()) == lookahead.address.goal()) {
                publishLookahead(lookahead);
                return;
            }
            releaseRouteWait(actor);
        }
        if (FrontierV3ResidentNavigation.deferLookahead()) return;
        var key = permission.routeWaitKey(goal);
        var knowledge = permission.routeKnowledge(goal);
        if (key.isEmpty() || knowledge.isEmpty()) return;
        var address = new RouteWait(goal, key.orElseThrow(), origin, knowledge.orElseThrow().geometry().version(), "");
        java.util.function.Supplier<RouteAdvice> query = () -> routePlan(
                () -> knowledge.orElseThrow().movementApproach(origin, goal.order().orElseThrow()));
        var settlement = permission.assignedSettlement();
        var preparation = settlement.isPresent()
                ? FrontierV3ResidentNavigation.prepareAssignedRouteRead(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,
                        settlement.orElseThrow()), address.key(), ScheduledExecutionUrgency.BACKGROUND, query)
                : FrontierV3ResidentNavigation.prepareRouteRead(address.key(), ScheduledExecutionUrgency.BACKGROUND, query);
        preparation.ifPresent(future -> LOOKAHEADS.put(actor, new Lookahead(address, future)));
    }
    private static void publishLookahead(Lookahead lookahead) {
        if (lookahead.published || !lookahead.preparation.isDone()) return;
        lookahead.published = true;
        var step = lookahead.preparation.join();
        if (step.observation().requests().isEmpty()) FrontierV3ResidentNavigation.retainNativeReads(lookahead.address.key(), step);
        else FrontierV3ResidentNavigation.awaitNative(lookahead.address.key(), step, () -> { });
    }
    private static RouteAdvice routePlan(java.util.function.Supplier<PedestrianRouteResult> query){
        try{var result=query.get();return new RouteAdvice(result.route(),Optional.empty(),result.waterCrossing());}
        catch(KnownPedestrianNavigation.RouteUnavailable unavailable){return new RouteAdvice(List.of(),Optional.of(unavailable),Optional.empty());}
    }
    static boolean refineLocalRefusal(FrontierV3MinecraftGoalNavigation.Result result) {
        // A verified native continuation must reach pursue() before a refusal
        // can replace it with known-route work. In particular its actual fractional
        // departure can be clear while the known centred support is blocked.
        return result.transitHint().isEmpty() && result.status() == FrontierV3MinecraftGoalNavigation.Status.BLOCKED
                && result.blockReason().filter(reason -> reason == FrontierV3GoalNavigation.BlockReason.PATH_UNAVAILABLE
                        || reason == FrontierV3GoalNavigation.BlockReason.PATH_STALLED).isPresent();
    }
    private record Planned(List<SurfaceAnchor> route, Optional<FrontierV3MinecraftGoalNavigation.Result> result) { }
    private static Planned plan(ServerLevel level, Mob actor, FrontierV3GoalNavigation.Goal goal,
                                FrontierV3GoalNavigation.ProviderPermission permission, boolean firstDeparture) {
        var knowledge = permission.routeKnowledge(goal);
        if (goal.order().isEmpty() || knowledge.isEmpty())
            return new Planned(List.of(), Optional.of(waiting("route-knowledge-unavailable")));
        var body = FrontierV3SupportedBodyCapture.observe(level, actor);
        if (body.isEmpty()) return new Planned(List.of(), Optional.of(waiting("route-departure-unobserved")));
        try {
            var origin = body.orElseThrow().supportingSurface(); var currentKnowledge = knowledge.orElseThrow();
            var prepared = goal.departure().filter(prefix -> firstDeparture && !ROUTE_WAITS.containsKey(actor))
                    .flatMap(prefix -> prefix.validated(currentKnowledge, origin))
                    .filter(points -> points.stream().allMatch(point -> goal.scope().permits(point.support())));
            if (prepared.isEmpty() && firstDeparture && !ROUTE_WAITS.containsKey(actor))
                prepared = currentKnowledge.preparedSegment(origin, goal.order().orElseThrow(),
                        cells -> cells.stream().allMatch(point -> goal.scope().permits(point.support())));
            if (prepared.isPresent()) {
                releaseRouteWait(actor);
                return new Planned(prepared.orElseThrow(), Optional.empty());
            }
            var key = permission.routeWaitKey(goal);
            List<SurfaceAnchor> route;
            if (key.isPresent()) {
                var pending = ROUTE_WAITS.get(actor); var selected = key.orElseThrow();
                var version = currentKnowledge.geometry().version();
                var lookahead = LOOKAHEADS.remove(actor);
                if (lookahead != null) {
                    var address = lookahead.address;
                    if (address.key().equals(selected) && address.origin().equals(origin)
                            && continuedGoal(goal, address.goal()) == address.goal()) publishLookahead(lookahead);
                    else FrontierV3ResidentNavigation.releaseNative(address.key());
                    if (!lookahead.preparation.isDone()) lookahead.preparation.cancel(false);
                }
                if (pending != null && pending.key().equals(selected) && continuedGoal(goal, pending.goal()) == pending.goal()
                        && pending.origin().equals(origin) && pending.version().equals(version) && !FrontierV3ResidentNavigation.nativeReady(selected))
                    return new Planned(List.of(), Optional.of(waiting(pending.reason())));
                if (pending != null && !pending.key().equals(selected)) releaseRouteWait(actor);
                ROUTE_WAITS.put(actor, new RouteWait(goal, selected, origin, version, "route-PLANNING:awaiting-addressed-result"));
                var advice = FrontierV3ResidentNavigation.movementRead(selected, () -> routePlan(
                        () -> currentKnowledge.movementApproach(origin, goal.order().orElseThrow())));
                if (advice.unavailable().isPresent()) throw advice.unavailable().orElseThrow();
                route = advice.route(); releaseRouteWait(actor);
                if(route.size()==1&&advice.water().isPresent()){
                    WATER_HANDOFFS.put(actor,new WaterHandoff(goal.order().orElseThrow(),advice.water().orElseThrow()));
                    return new Planned(List.of(),Optional.of(waiting("water-transition-admission")));
                }
            } else {
                var advice=currentKnowledge.movementApproach(origin,goal.order().orElseThrow());route=advice.route();
                if(route.size()==1&&advice.waterCrossing().isPresent()){
                    WATER_HANDOFFS.put(actor,new WaterHandoff(goal.order().orElseThrow(),advice.waterCrossing().orElseThrow()));
                    return new Planned(List.of(),Optional.of(waiting("water-transition-admission")));
                }
            }
            if (route.isEmpty() || route.stream().anyMatch(s -> !goal.scope().permits(s.support())))
                throw new IllegalArgumentException("planned route segment escaped its hard task scope");
            return new Planned(route, Optional.empty());
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            if (unavailable.status() == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH
                    || unavailable.status() == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.SAFETY_LIMIT
                    || unavailable.status() == io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.FORECAST_EXHAUSTED) {
                releaseRouteWait(actor);
                var blocked = new FrontierV3MinecraftGoalNavigation.Result(FrontierV3MinecraftGoalNavigation.Status.BLOCKED,
                        "known-route-unavailable:" + unavailable.getMessage(), Optional.of(
                            switch (unavailable.status()) {
                                case SAFETY_LIMIT -> FrontierV3GoalNavigation.BlockReason.SEARCH_BUDGET_EXHAUSTED;
                                case FORECAST_EXHAUSTED -> FrontierV3GoalNavigation.BlockReason.FORECAST_EXHAUSTED;
                                default -> FrontierV3GoalNavigation.BlockReason.KNOWN_NO_PATH;
                            }));
                RETRIES.put(actor, new Retry(goal, level.getGameTime() + FrontierV3MinecraftGoalNavigation.retryIntervalTicks(), blocked, permission,
                        body.orElseThrow().supportingSurface(), knowledge.orElseThrow().geometry().version()));
                return new Planned(List.of(), Optional.of(blocked));
            }
            return new Planned(List.of(), Optional.of(waiting("route-" + unavailable.status() + ":" + unavailable.getMessage())));
        }
    }
    private static FrontierV3MinecraftGoalNavigation.Result waiting(String reason) {
        return new FrontierV3MinecraftGoalNavigation.Result(FrontierV3MinecraftGoalNavigation.Status.WAITING, reason);
    }
    static FrontierV3GoalNavigation.Goal continuedGoal(FrontierV3GoalNavigation.Goal incoming, FrontierV3GoalNavigation.Goal retained) {
        return incoming.legalStations().equals(retained.legalStations()) && incoming.capability() == retained.capability()
                && incoming.scope().equals(retained.scope()) && incoming.order().equals(retained.order()) ? retained : incoming;
    }
    private static boolean arrived(ServerLevel level, Mob actor, List<SurfaceAnchor> stations) {
        return stations.stream().anyMatch(station -> FrontierV3SemanticMovement.arrived(level, actor, station));
    }
    private static boolean local(Mob actor, List<SurfaceAnchor> stations) {
        var origin = actor.blockPosition();
        return stations.stream().allMatch(s -> Math.abs((long)s.x()-origin.getX()) <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES
                && Math.abs((long)s.y()+1-origin.getY()) <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES
                && Math.abs((long)s.z()-origin.getZ()) <= FrontierV3PhysicalPathPolicy.MAX_PATH_NODES);
    }
    private static boolean hasPreparedDeparture(Mob actor, FrontierV3GoalNavigation.Goal goal) {
        if (goal.departure().isPresent()) return true;
        if (goal.order().isEmpty() || ROUTE_WAITS.containsKey(actor)) return false;
        // Cheap hint for choosing the short native probe. plan() observes the actual support.
        var pos = actor.getOnPos();
        return PedestrianRoutePlanning.preparedDeparture(SurfaceAnchor.at(pos.getX(), pos.getY(), pos.getZ()),
                goal.order().orElseThrow(), (destination, cells) -> true).isPresent();
    }
    private static boolean shortApproach(Mob actor, List<SurfaceAnchor> stations) {
        var origin = actor.blockPosition();
        return stations.stream().allMatch(station -> origin.distManhattan(
                new net.minecraft.core.BlockPos(station.x(), station.y() + 1, station.z())) <= MAX_LEG_SUPPORTS);
    }
    private static FrontierV3MinecraftGoalNavigation.Result pursueLeg(ServerLevel level, Mob actor, Leg leg,
            FrontierV3GoalNavigation.ProviderPermission permission) {
        return FrontierV3MinecraftGoalNavigation.pursue(level, actor, leg.stations(), leg.goal().scope(), leg.goal().order(), permission,
                leg.stations().stream().allMatch(leg.goal().legalStations()::contains));
    }
    /** Empty means refine from the actual body after the final NONsemantic pass-through. */
    static Optional<Leg> afterTransitHandoff(Leg leg, SurfaceAnchor passed) {
        int index = leg.route().subList(leg.startIndex(), leg.route().size()).indexOf(passed);
        if (index < 0) return Optional.of(leg);
        int next = leg.startIndex() + index;
        return next == leg.route().size() - 1 ? Optional.empty() : Optional.of(leg(leg.goal(), leg.route(), next));
    }
    static Leg leg(FrontierV3GoalNavigation.Goal goal, List<SurfaceAnchor> route, int start) {
        var stations = new ArrayList<SurfaceAnchor>();
        for (int offset = MAX_LEG_SUPPORTS; offset >= 4; offset -= 4) {
            var station = route.get(Math.min(route.size()-1, start+offset));
            if (!stations.contains(station)) stations.add(station);
        }
        return new Leg(goal, List.copyOf(route), start, List.copyOf(stations));
    }
    private static int nearest(Mob actor, List<SurfaceAnchor> route) {
        var observed = actor.getOnPos(); int nearest = 0; long best = Long.MAX_VALUE;
        for (int i=0;i<route.size();i++) {
            var s=route.get(i); long distance=Math.abs((long)s.x()-observed.getX())+Math.abs((long)s.y()-observed.getY())+Math.abs((long)s.z()-observed.getZ());
            if (distance<best) {nearest=i;best=distance;}
        }
        return nearest;
    }
    /** Read-only current route disposition, not another retained execution record. */
    static String describeLeg(Mob actor) {
        var leg = LEGS.get(actor);
        return leg == null ? ";leg=NONE" : ";leg=" + leg.startIndex() + "/" + leg.route().size()
                + ";legEnd=" + leg.route().getLast() + ";semanticGoal=" + leg.goal().legalStations();
    }
    static Optional<FrontierV3MinecraftGoalNavigation.Observation> waitingObservation(Mob actor) {
        var retry = RETRIES.get(actor);
        return retry != null && retry.permission().current(actor)
                ? Optional.of(new FrontierV3MinecraftGoalNavigation.Observation(retry.result().status().name(),
                    retry.result().reason(), retry.goal().legalStations(), List.of())) : Optional.empty();
    }
    private record RouteAdvice(List<SurfaceAnchor> route, Optional<KnownPedestrianNavigation.RouteUnavailable> unavailable,Optional<WaterCrossing> water) { }
    private static void releaseRouteWait(Mob actor) {
        var lookahead = LOOKAHEADS.remove(actor);
        if (lookahead != null) {
            lookahead.preparation.cancel(false);
            FrontierV3ResidentNavigation.releaseNative(lookahead.address.key());
        }
        var pending = ROUTE_WAITS.remove(actor);
        if (pending != null) FrontierV3ResidentNavigation.releaseNative(pending.key());
    }
    static void stop(Mob actor) {
        FrontierV3ShortcutNavigation.stop(actor);
        WATER_HANDOFFS.remove(actor);
        releaseRouteWait(actor); LEGS.remove(actor); RETRIES.remove(actor); JOURNEYS.remove(actor);
    }
}
