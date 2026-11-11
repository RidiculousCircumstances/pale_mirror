package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Bounded native avoidance within the current execution, never another task/body/cargo owner. */
final class FrontierV3PedestrianCourtesy {
    private record Target(FrontierV3ActorActuation authority, SurfaceAnchor station,
                          FrontierV3CourtesyPassage.Claim passage, java.util.OptionalLong parkedAt,
                          FrontierV3CourtesyPassage.Hold hold) {
        Target parked(long atTick) { return new Target(authority, station, passage, java.util.OptionalLong.of(atTick), hold); }
        Target holding(FrontierV3CourtesyPassage.Hold next) { return new Target(authority, station, passage, parkedAt, next); }
    }
    private static final Map<Mob, Target> TARGETS = new WeakHashMap<>();
    private static final Map<Mob, Long> NEXT_QUERY = new WeakHashMap<>();
    private static final Map<Mob, FrontierV3ClearanceProbe> SEARCHES = new WeakHashMap<>();
    private static final Map<Mob, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCheckpoint.Wait> DEFERRED = new WeakHashMap<>();
    private static final Map<ServerLevel, Integer> CURSORS = new WeakHashMap<>();
    private static final int MAX_ACTIVE = 32, MAX_ADMISSIONS_PER_TICK = 4;
    private FrontierV3PedestrianCourtesy() { }

    static void tick(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime) {
        TARGETS.keySet().stream().filter(body -> !TARGETS.get(body).authority().current(body)).toList()
                .forEach(FrontierV3PedestrianCourtesy::cancel);
        var bodies = new java.util.LinkedHashSet<Mob>();
        TARGETS.keySet().stream().filter(body -> body.level() == level).toList().forEach(bodies::add);
        var candidates = FrontierV3PedestrianYieldRequests.candidates(level);
        if (!candidates.isEmpty()) {
            int cursor = CURSORS.getOrDefault(level, 0);
            for (int n = 0; n < Math.min(MAX_ADMISSIONS_PER_TICK, candidates.size()); n++) {
                var candidate = candidates.get(Math.floorMod(cursor + n, candidates.size()));
                var entity = level.getEntity(candidate.entity());
                if (entity instanceof Mob body) bodies.add(body);
            }
            CURSORS.put(level, Math.floorMod(cursor + MAX_ADMISSIONS_PER_TICK, candidates.size()));
        }
        for (Mob body : bodies) {
            var state = runtime.decodedState().orElse(null);
            if (state == null) return;
            var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
            var retained = declaration == null ? null : state.actorExecutions().actors().get(declaration.actorId());
            var execution = retained == null ? null : retained.current().orElse(null);
            if (execution == null) {
                var passive=declaration==null?null:state.ambientLeases().get(declaration.actorId());
                if (passive!=null) FrontierV3AmbientHotAdmission.establishPresence(level,runtime,state,body,passive);
                cancel(body); continue;
            }
            // Recovery/handoff cannot be displaced by a stale local courtesy target.
            var lease = state.ambientLeases().get(execution.actorId());
            if (lease != null && lease.status() != AmbientLeaseStatus.HOT
                    || state.sceneLeases().values().stream().anyMatch(scene -> scene.retainsMemberCustody(execution.actorId())
                        && scene.status() != SceneLeaseStatus.HOT)) { cancel(body); continue; }
            FrontierV3ActorActuation authority;
            try { authority = FrontierV3ActorActuation.capture(state, body, execution, runtime::decodedState); }
            catch (IllegalArgumentException unavailable) { cancel(body); continue; }
            var checkpoint = ActorSpatialCourtesy.assess(state, execution);
            if (!checkpoint.ready()) {
                var wait = checkpoint.waiting().orElseThrow();
                if (!wait.equals(DEFERRED.put(body, wait)))
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                            "PMV3_TRAFFIC_YIELD_DEFER actor={} activity={} reason={} dependency={}",
                            execution.actorId().value(), execution.activityKind(), wait.reason(), wait.dependencyOwner().value());
                cancel(body);
                continue;
            }
            DEFERRED.remove(body);
            if (TARGETS.containsKey(body) || TARGETS.size() < MAX_ACTIVE) pursue(level, state, body, authority);
            // The ordinary body observer remains the only canonical position writer.
            state = runtime.decodedState().orElse(null);
            lease = state == null ? null : state.ambientLeases().get(execution.actorId());
            if (lease != null && lease.status() == AmbientLeaseStatus.HOT)
                FrontierV3AmbientServiceOccupancy.observe(level, runtime, state, execution.actorId(), body, lease);
        }
    }

    static boolean active(Mob body) {
        var target = TARGETS.get(body);
        return target != null && target.authority().current(body);
    }

    /** A child waits only for the exact still-current physical request that made this body yield. */
    static java.util.Optional<FrontierV3PedestrianYieldRequests.Request> requestFor(Mob body) {
        var target = TARGETS.get(body);
        return target != null && target.authority().current(body)
                ? java.util.Optional.of(target.passage().request()) : java.util.Optional.empty();
    }

    static boolean active(FrontierWorldState state, SubjectId actor) {
        return TARGETS.entrySet().stream().anyMatch(entry -> entry.getValue().authority().id().execution().actorId().equals(actor)
                && entry.getValue().authority().current(entry.getKey())
                && state.actorExecutions().actors().get(actor) != null
                && state.actorExecutions().actors().get(actor).current().filter(
                    entry.getValue().authority().id().execution()::equals).isPresent()
                && ActorSpatialCourtesy.assess(state, entry.getValue().authority().id().execution()).ready());
    }

    private static void cancel(Mob body) {
        FrontierV3NativePathPreparations.forget(body,FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
        SEARCHES.remove(body);
        var target = TARGETS.remove(body);
        if (target != null) FrontierV3GoalNavigation.stopCourtesy(body, target.authority());
    }

    private static boolean canYield(FrontierWorldState state, Mob body) {
        if (body == null) return false;
        var declared = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        var retained = declared == null ? null : state.actorExecutions().actors().get(declared.actorId());
        var execution = retained == null ? null : retained.current().orElse(null);
        var lease = execution == null ? null : state.ambientLeases().get(execution.actorId());
        return execution != null && (lease == null || lease.status() == AmbientLeaseStatus.HOT)
                && ActorSpatialCourtesy.assess(state, execution).ready();
    }

    private static boolean pursue(ServerLevel level, FrontierWorldState state, Mob body, FrontierV3ActorActuation actuation) {
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.withService(
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPlanningService.PASSAGE_CLEARANCE,
                () -> pursueClearance(level, state, body, actuation));
    }

    private static boolean pursueClearance(ServerLevel level, FrontierWorldState state, Mob body, FrontierV3ActorActuation actuation) {
        SubjectId actor = actuation.id().execution().actorId();
        Target target = TARGETS.get(body);
        if (target != null && !target.authority().id().equals(actuation.id())) {
            cancel(body); target = null;
        }
        if (target != null) {
            var observation = target.passage().observe(level,
                    target.parkedAt().isPresent() ? target.hold() : FrontierV3CourtesyPassage.Hold.empty());
            var status = observation.status();
            if (status != FrontierV3CourtesyPassage.Status.WAITING) {
                cancel(body); NEXT_QUERY.remove(body);
                if (status == FrontierV3CourtesyPassage.Status.CLEARED)
                    io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_COMPLETE actor={} target={} passage={}",
                            actor.value(), target.station(), status);
                else io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_TRAFFIC_YIELD_RELEASE actor={} target={} passage={}",
                        actor.value(), target.station(), status);
                return false;
            }
            if (target.parkedAt().isPresent()) {
                target = target.holding(observation.hold()); TARGETS.put(body, target);
                if (FrontierV3SemanticMovement.arrived(level, body, target.station())) return true;
            }
            // A pushed body returns through the same navigator without resetting missing-evidence wait.
        }
        var request = FrontierV3PedestrianYieldRequests.forBody(level, body, actuation.id().body(), other -> canYield(state, other));
        if (target == null && request.isEmpty()) { SEARCHES.remove(body); return false; }
        if (target == null || !FrontierV3SemanticMovement.targetIsNavigable(level, body, target.station())) {
            if (request.isEmpty()) { cancel(body); return false; }
            if (level.getGameTime() < NEXT_QUERY.getOrDefault(body, 0L)) return target != null;
            NEXT_QUERY.put(body, level.getGameTime() + FrontierV3MinecraftGoalNavigation.retryIntervalTicks());
            var observed = FrontierV3BodyObservation.capture(body).supportedBody();
            if (observed.isEmpty()) return false;
            var start = observed.orElseThrow().supportingSurface();
            var clearance = ServiceClearanceRoutes.from(state, actor, start);
            var retainedSearch = SEARCHES.get(body);
            if (retainedSearch == null || !retainedSearch.matchesLocalGeometry(actuation.id(), start,
                    clearance.knowledge().geometry(),FrontierV3PhysicalPathPolicy.MAX_PATH_NODES+2)) {
                FrontierV3NativePathPreparations.forget(body,FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE);
                retainedSearch = new FrontierV3ClearanceProbe(actuation.id(), start, clearance.knowledge().geometry());
                SEARCHES.put(body, retainedSearch);
            }
            var search = retainedSearch;
            search.nextTurn(level.getGameTime());
            var excluded = new HashSet<>(ServiceDestinationClaims.excludedFor(state, actor));
            TARGETS.keySet().stream().filter(other -> !TARGETS.get(other).authority().current(other)).toList()
                    .forEach(FrontierV3PedestrianCourtesy::cancel);
            TARGETS.forEach((other, reserved) -> { if (other != body) excluded.add(reserved.station()); });
            var scope = new FrontierV3NavigationScope.ObservedWorld(state.bootstrap().bounds());
            var passage = request.orElseThrow().passage();
            java.util.Optional<SurfaceAnchor> destination;
            try { destination = ServiceAreaDestinations.selectTransientClearance(clearance, actor, start, excluded,
                    station -> !search.rejected(station) && !passage.contains(station.support())
                            && FrontierV3SemanticMovement.targetIsNavigable(level, body, station),
                    station -> search.test(station, () -> FrontierV3GoalNavigation.canReachForCourtesy(level, body,
                            FrontierV3GoalNavigation.Goal.station(station, scope), actuation, request.orElseThrow()))); }
            catch (FrontierV3ClearanceProbe.Pending pending) {
                var observer=new java.lang.ref.WeakReference<>(body);
                FrontierV3NativePathPreparations.whenReady(body,FrontierV3NativePathPreparations.Purpose.COURTESY_PROBE,
                        ()->{var current=observer.get();if(current!=null)NEXT_QUERY.remove(current);});
                FrontierV3PhysicalWaitTrace.actor(body, state, actor, "courtesy:SEARCH_PENDING:" + pending.getMessage());
                return target != null;
            }
            catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable unavailable) {
                FrontierV3PhysicalWaitTrace.actor(body, state, actor,
                        "courtesy:" + unavailable.status() + ":" + unavailable.getMessage());
                return target != null;
            }
            if (destination.isEmpty()) {
                FrontierV3PhysicalWaitTrace.actor(body, state, actor, "courtesy:no-safe-clearance-position;servicePoints="
                        + clearance.evaluatedPointCount() + ";nativeProbes=" + search.probes()
                        + ";rejectedNativeDestinations=" + search.rejectedCount());
                SEARCHES.remove(body); // A completed pass can reconsider occupants that have since moved.
                return false; // No invented route; dependency discovery resumes through ordinary bounded ticks.
            }
            SEARCHES.remove(body);
            var accepted = request.orElseThrow();
            var obstruction = accepted.blockers().stream().filter(blocker -> FrontierV3PedestrianYieldRequests.matches(
                    blocker, body.getUUID(), actuation.id().body(), body.getBoundingBox())).findFirst().orElseThrow();
            target = new Target(actuation, destination.orElseThrow(), new FrontierV3CourtesyPassage.Claim(accepted, obstruction),
                    java.util.OptionalLong.empty(), FrontierV3CourtesyPassage.Hold.empty());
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
        if (target == null || !target.authority().current(body)) return java.util.Optional.empty();
        return java.util.Optional.of(new FrontierV3MinecraftGoalNavigation.Observation(
                target.parkedAt().isPresent() ? "COURTESY_PASSAGE_WAIT" : "COURTESY_CLEARING",
                "requester=" + target.passage().request().requester(), List.of(target.station()), List.of()));
    }
}
