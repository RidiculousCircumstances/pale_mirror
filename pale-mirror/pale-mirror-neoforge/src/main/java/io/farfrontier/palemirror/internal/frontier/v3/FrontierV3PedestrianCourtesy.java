package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

/** Bounded native avoidance within the current execution, never another task/body/cargo owner. */
final class FrontierV3PedestrianCourtesy {
    private record Target(FrontierV3ActorActuation authority, SurfaceAnchor station,
                          FrontierV3CourtesyPassage.Claim passage, java.util.OptionalLong parkedAt,
                          FrontierV3CourtesyPassage.Hold hold, FrontierV3PedestrianYieldRequests.Request clearance,
                          List<FrontierV3PedestrianYieldRequests.Blocker> obstacles,
                          List<FrontierV3PedestrianYieldRequests.Request> retiredPassages, boolean selecting) {
        Target { obstacles = List.copyOf(obstacles); retiredPassages = List.copyOf(retiredPassages); }
        Target parked(long atTick) { return new Target(authority, station, passage, java.util.OptionalLong.of(atTick), hold, clearance, obstacles, retiredPassages, false); }
        Target holding(FrontierV3CourtesyPassage.Hold next) { return new Target(authority, station, passage, parkedAt, next, clearance, obstacles, retiredPassages, selecting); }
        Target constrained(List<FrontierV3PedestrianYieldRequests.Blocker> next) { return new Target(authority, station, passage, parkedAt, hold, clearance, next, retiredPassages, selecting); }
        Target relocated(SurfaceAnchor destination, FrontierV3PedestrianYieldRequests.Request next) {
            return new Target(authority, destination, passage, java.util.OptionalLong.empty(), hold, next, obstacles, retiredPassages, false);
        }
        Target rebased(FrontierV3PedestrianYieldRequests.Request next, FrontierV3PedestrianYieldRequests.Blocker obstruction) {
            var former = new ArrayList<>(retiredPassages); former.add(passage.request());
            return new Target(authority, station, new FrontierV3CourtesyPassage.Claim(next, obstruction), java.util.OptionalLong.empty(),
                    FrontierV3CourtesyPassage.Hold.empty(), next, obstacles, former, true);
        }
    }
    private static final Map<Mob, Target> TARGETS = new WeakHashMap<>();
    private static final Map<Mob, Long> NEXT_QUERY = new WeakHashMap<>();
    private static final Map<ServerLevel, Integer> CURSORS = new WeakHashMap<>();
    private static final Map<ServerLevel, Integer> SERVICE_CURSORS = new WeakHashMap<>();
    private static final int MAX_ACTIVE = 32, MAX_ADMISSIONS_PER_TICK = 4;
    private FrontierV3PedestrianCourtesy() { }

    static void tick(ServerLevel level, FrontierV3OwnedCourtesy source, FrontierV3PhysicalTransitionBudget budget) {
        TARGETS.keySet().stream().filter(body -> body.level() == level && !permitted(body, TARGETS.get(body)))
                .toList().forEach(body -> { source.cancel(body); cancel(body); });
        var bodies = new java.util.LinkedHashSet<Mob>();
        TARGETS.keySet().stream().filter(body -> body.level() == level).toList().forEach(bodies::add);
        var candidates = FrontierV3PedestrianYieldRequests.candidates(level);
        if (!candidates.isEmpty()) {
            int cursor = CURSORS.getOrDefault(level, 0);
            for (int n = 0; n < Math.min(MAX_ADMISSIONS_PER_TICK, candidates.size()); n++) {
                var entity = level.getEntity(candidates.get(Math.floorMod(cursor + n, candidates.size())).entity());
                if (entity instanceof Mob body) bodies.add(body);
            }
            CURSORS.put(level, Math.floorMod(cursor + MAX_ADMISSIONS_PER_TICK, candidates.size()));
        }
        source.presenceDemand(bodies, candidates);
        var ordered = List.copyOf(bodies); int cursor = SERVICE_CURSORS.getOrDefault(level, 0);
        for (int n = 0; n < ordered.size(); n++) {
            if (!budget.tryStart()) break;
            var body = ordered.get(Math.floorMod(cursor + n, ordered.size()));
            SERVICE_CURSORS.put(level, Math.floorMod(cursor + n + 1, ordered.size()));
            var authority = source.capture(body).orElse(null);
            if (authority == null) { source.cancel(body); cancel(body); continue; }
            if (TARGETS.containsKey(body) || TARGETS.size() < MAX_ACTIVE) pursueClearance(level, source, body, authority);
            // Only the ordinary independent body observer publishes the resulting position.
        }
    }
    private static boolean permitted(Mob body, Target target) {
        return target.authority().current(body)
                && target.authority().navigation().filter(FrontierV3ActuationNavigation::permitsCourtesy).isPresent();
    }

    static boolean active(Mob body) {
        var target = TARGETS.get(body);
        return target != null && permitted(body, target);
    }

    /** A child waits only for the exact still-current physical request that made this body yield. */
    static java.util.Optional<FrontierV3PedestrianYieldRequests.Request> requestFor(Mob body) {
        var target = TARGETS.get(body);
        return target != null && permitted(body, target)
                ? java.util.Optional.of(target.clearance()) : java.util.Optional.empty();
    }

    /** The same immutable obstacle input is required by the probe and actual native movement.
     * A child cannot ask its waiting ancestors to yield to it. */
    static List<net.minecraft.world.phys.AABB> ancestorBounds(ServerLevel level, Mob body) {
        var ancestors = requestFor(body).filter(request -> request.link().current(level) && request.lineageCurrent(level))
                .map(request -> request.continuation().stream().map(link -> link.source().get())
                        .filter(java.util.Objects::nonNull).map(Mob::getBoundingBox).toList()).orElse(List.of());
        var target = TARGETS.get(body);
        if (target == null || !permitted(body, target)) return ancestors;
        var refused = target.obstacles().stream().filter(blocker -> {
            var entity = level.getEntity(blocker.entity());
            return entity instanceof Mob child && child.isAlive() && !child.isRemoved()
                    && child.getBoundingBox().equals(blocker.observedBounds())
                    && FrontierV3ActorCarrierComposition.declaredBy(child).filter(declaration ->
                        declaration.actorId().equals(blocker.body().actorId()) && declaration.epoch() == blocker.body().physicalEpoch()).isPresent();
        }).map(FrontierV3PedestrianYieldRequests.Blocker::observedBounds);
        return java.util.stream.Stream.concat(ancestors.stream(), refused).distinct().toList();
    }

    static java.util.Set<SurfaceAnchor> claimedStations(ServerLevel level) {
        return claimedStations(level, java.util.Set.of());
    }
    static java.util.Set<SurfaceAnchor> claimedStations(ServerLevel level, java.util.Set<java.util.UUID> ignored) {
        return TARGETS.entrySet().stream().filter(entry -> entry.getKey().level() == level && entry.getValue().authority().current(entry.getKey()))
                .filter(entry -> !ignored.contains(entry.getKey().getUUID()))
                .map(entry -> entry.getValue().station()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    private static void cancel(Mob body) {
        FrontierV3NativePathPreparations.forget(body,FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
        var target = TARGETS.remove(body);
        if (target != null) {
            FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
            if (target.authority().current(body)) target.authority().navigation().ifPresent(FrontierV3ActuationNavigation::movementChanged);
        }
    }

    private static boolean pursueClearance(ServerLevel level, FrontierV3OwnedCourtesy source, Mob body, FrontierV3ActorActuation actuation) {
        var state = source.geometry();
        SubjectId actor = actuation.id().execution().actorId();
        Target target = TARGETS.get(body);
        if (target != null && !target.authority().id().equals(actuation.id())) {
            cancel(body); target = null;
        }
        if (target != null) {
            var obstacles = source.refusedBodies(body, actuation);
            if (!obstacles.equals(target.obstacles())) {
                FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
                FrontierV3NativePathPreparations.forget(body, FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
                target = target.constrained(obstacles); TARGETS.put(body, target);
            }
        }
        var request = FrontierV3PedestrianYieldRequests.forBody(level, body, actuation.id().body(), source::canYield);
        boolean relocate = target != null && target.selecting();
        boolean failedLeg = relocate;
        if (target != null) {
            var observation = target.passage().observe(level, target.hold());
            var status = observation.status();
            if (status != FrontierV3CourtesyPassage.Status.WAITING) {
                var requester = target.passage().request().source().get();
                String detail = status == FrontierV3CourtesyPassage.Status.COMMAND_CHANGED && requester != null
                        ? FrontierV3MinecraftGoalNavigation.demandDifference(requester, target.passage().request().demand()) : "";
                cancel(body); NEXT_QUERY.remove(body);
                if (status == FrontierV3CourtesyPassage.Status.CLEARED)
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_COMPLETE actor={} target={} passage={}",
                            actor.value(), target.station(), status);
                else io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_RELEASE actor={} target={} passage={} detail={}",
                        actor.value(), target.station(), status, detail);
                return false;
            }
            target = target.holding(observation.hold()); TARGETS.put(body, target);
            var held = target.passage().request();
            // This protocol is a dependency tree. A parked participant may help
            // a descendant, retaining every ancestor of its original obligation.
            request = request.filter(incoming -> incoming.requester().equals(held.requester()) && held.demand().sameCommand(incoming.demand().stations(), incoming.demand().scope(), incoming.demand().order())
                    || incoming.ancestors().stream().anyMatch(link -> link.requester().equals(held.requester()) && held.demand().sameCommand(link.demand().stations(), link.demand().scope(), link.demand().order())));
            if (target.selecting()) request = FrontierV3PedestrianYieldRequests.currentPassage(level, target.clearance());
            if (target.parkedAt().isEmpty() && source.reconsiderBlocked(body, actuation, target.station())) {
                // A child proved that this leg cannot clear. Retire only that leg,
                // retaining the original passage/hold while choosing another place.
                FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
                target = target.constrained(source.refusedBodies(body, actuation)); TARGETS.put(body, target);
                request = FrontierV3PedestrianYieldRequests.currentPassage(level, target.clearance());
                relocate = true; failedLeg = true;
            }
            if (target.parkedAt().isPresent() && FrontierV3SemanticMovement.arrived(level, body, target.station())) {
                var reblocked = target.passage().reblocked(level, body, actuation.id().body());
                // Parking clears one obstruction, not every later leg of the same chain.
                // A sibling can need this spot while the original requester still needs our hold.
                if (reblocked.isPresent()) request = reblocked;
                if (request.isEmpty()) return true;
                relocate = true;
            }
            // A pushed body returns through the same navigator without resetting missing-evidence wait.
        }
        if (target == null && request.isEmpty()) { source.cancel(body); return false; }
        if (target == null || relocate || !FrontierV3SemanticMovement.targetIsNavigable(level, body, target.station())) {
            if (request.isEmpty()) { source.cancel(body); cancel(body); return false; }
            if (level.getGameTime() < NEXT_QUERY.getOrDefault(body, 0L) && !source.selectionReady(body)) return target != null;
            NEXT_QUERY.put(body, level.getGameTime() + FrontierV3MinecraftGoalNavigation.retryIntervalTicks());
            var excluded = new HashSet<SurfaceAnchor>();
            TARGETS.forEach((other, reserved) -> { if (other != body && permitted(other, reserved)) excluded.add(reserved.station()); });
            java.util.Optional<SurfaceAnchor> destination;
            var heldPassages = new ArrayList<FrontierV3PedestrianYieldRequests.Request>();
            if (target != null) {
                heldPassages.add(target.passage().request());
                target.retiredPassages().stream().filter(old -> old.link().current(level) && old.lineageCurrent(level)).forEach(heldPassages::add);
            }
            try { destination = source.destination(level, body, actuation, request.orElseThrow(), excluded, heldPassages); }
            catch (FrontierV3ClearanceProbe.Pending pending) {
                var observer=new java.lang.ref.WeakReference<>(body);
                FrontierV3NativePathPreparations.whenReady(body,FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE,
                        ()->{var current=observer.get();if(current!=null)NEXT_QUERY.remove(current);});
                FrontierV3PhysicalWaitTrace.admission(level, actor, "courtesy:SEARCH_PENDING:" + pending.getMessage());
                return target != null;
            }
            catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
                FrontierV3PhysicalWaitTrace.admission(level, actor,
                        "courtesy:" + unavailable.status() + ":" + unavailable.getMessage());
                return target != null;
            }
            if (destination.isEmpty()) {
                FrontierV3PhysicalWaitTrace.admission(level, actor, "courtesy:no-safe-clearance-position");
                if (target != null && failedLeg && target.retiredPassages().size() < FrontierV3PedestrianYieldRequests.MAX_CHAIN) {
                    // The old root cannot be served from this physical arrangement.
                    // Retire its failed native leg before electing another current root;
                    // otherwise reciprocal election still sees the impossible old command.
                    FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
                    var exhausted = new HashSet<java.util.UUID>();
                    exhausted.add(FrontierV3PedestrianYieldRequests.root(target.clearance()));
                    target.retiredPassages().forEach(old -> exhausted.add(FrontierV3PedestrianYieldRequests.root(old)));
                    var alternate = FrontierV3PedestrianYieldRequests.forBody(level, body, actuation.id().body(), source::canYield,
                            incoming -> !exhausted.contains(FrontierV3PedestrianYieldRequests.root(incoming)));
                    if (alternate.isPresent()) {
                        var next = alternate.orElseThrow();
                        var obstruction = next.blockers().stream().filter(blocker -> FrontierV3PedestrianYieldRequests.matches(
                                blocker, body.getUUID(), actuation.id().body(), body.getBoundingBox())).findFirst().orElseThrow();
                        TARGETS.put(body, target.rebased(next, obstruction)); source.cancel(body); NEXT_QUERY.remove(body);
                        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_REBASE actor={} former={} requester={}",
                                actor.value(), target.passage().request().requester(), next.requester());
                        return true;
                    }
                }
                source.cancel(body); // A later bounded pass may reconsider changed occupants.
                return false; // No invented route; dependency discovery resumes through ordinary bounded ticks.
            }
            var accepted = request.orElseThrow();
            var obstruction = accepted.blockers().stream().filter(blocker -> FrontierV3PedestrianYieldRequests.matches(
                    blocker, body.getUUID(), actuation.id().body(), body.getBoundingBox())).findFirst().orElseThrow();
            if (target == null) target = new Target(actuation, destination.orElseThrow(),
                    new FrontierV3CourtesyPassage.Claim(accepted, obstruction), java.util.OptionalLong.empty(),
                    FrontierV3CourtesyPassage.Hold.empty(), accepted, source.refusedBodies(body, actuation), List.of(), false);
            else {
                // Preserve the original obstruction and hold while helping the next requester.
                FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
                target = target.relocated(destination.orElseThrow(), accepted);
            }
            TARGETS.put(body, target);
            FrontierV3PedestrianYieldRequests.clear(body); // Retire the old command; a blocked courtesy leg may declare its own child.
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                    "PMV3_TRAFFIC_YIELD actor={} activity={} generation={} bodyEpoch={} requester={} target={}",
                    actor.value(), actuation.id().execution().activityKind(), actuation.id().execution().generation(),
                    actuation.id().body().physicalEpoch(), request.orElseThrow().requester(), target.station());
        }
        MovementOrder order = new MovementOrder(actor, actor, 0,
                actuation.id().execution().generation(), List.of(target.station()), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        var result = FrontierV3GoalNavigation.pursueCourtesy(level, body,
                FrontierV3GoalNavigation.Goal.routed(order, List.of(), state.bootstrap().bounds()), actuation);
        if (result.status() == FrontierV3GoalNavigation.Status.ARRIVED) {
            TARGETS.put(body, target.parkedAt().isPresent() ? target : target.parked(level.getGameTime()));
            FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_PARKED actor={} target={}",
                    actor.value(), target.station());
        } else if ((result.status() == FrontierV3GoalNavigation.Status.BLOCKED
                    && result.blockReason().filter(reason -> reason == FrontierV3GoalNavigation.BlockReason.TRAFFIC_BLOCKED).isEmpty())
                || result.status() == FrontierV3GoalNavigation.Status.AMBIGUOUS) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                    "PMV3_TRAFFIC_YIELD_FAILED actor={} target={} status={} reason={}",
                    actor.value(), target.station(), result.status(), result.reason());
            cancel(body);
            NEXT_QUERY.put(body, level.getGameTime() + FrontierV3MinecraftGoalNavigation.retryIntervalTicks());
        }
        // Arrival is courtesy completion only, never evidence of ordinary work/meal arrival.
        return true;
    }

    static java.util.Optional<FrontierV3MinecraftGoalNavigation.Observation> observation(Mob body) {
        var target = TARGETS.get(body);
        if (target == null || !permitted(body, target)) return java.util.Optional.empty();
        return java.util.Optional.of(new FrontierV3MinecraftGoalNavigation.Observation(
                target.selecting() ? "COURTESY_SELECTING" : target.parkedAt().isPresent() ? "COURTESY_PASSAGE_WAIT" : "COURTESY_CLEARING",
                "requester=" + target.passage().request().requester(), List.of(target.station()), List.of()));
    }
}
