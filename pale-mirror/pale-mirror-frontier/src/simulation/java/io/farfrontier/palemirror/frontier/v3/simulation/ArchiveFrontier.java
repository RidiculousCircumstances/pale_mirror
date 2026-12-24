package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;
import io.farfrontier.palemirror.frontier.v3.persistence.ActorBodyOwnerCodec;
import java.util.*;

/** Durable body travel is only one part of a stopped server's execution front.
 * Projecting an as-of location never grants arrival, ownership or a wakeup. */
final class ArchiveFrontier {
    private ArchiveFrontier() { }

    static Map<String, Object> labour(io.farfrontier.palemirror.frontier.v3.model.WorkProgress work, long tick) {
        var clock = new TreeMap<String, Object>();
        clock.put("observedWork", work.completedMilliWork());
        clock.put("requiredWork", work.requiredMilliWork());
        clock.put("workObservationTick", work.evaluatedAtTick());
        if (work.running()) {
            clock.put("permittedThroughExclusive", work.activeUntilTick());
            if (tick >= work.evaluatedAtTick()) {
                clock.put("workAtBoundaryWithinGrant", work.completedAt(tick));
                long atExpiry = work.completedAt(work.activeUntilTick());
                clock.put("workAtExpiryWithoutRenewal", atExpiry);
                if (atExpiry == work.requiredMilliWork()) {
                    long remaining = work.requiredMilliWork() - work.completedMilliWork();
                    clock.put("completionWithinGrant", Math.addExact(work.evaluatedAtTick(),
                            Math.ceilDiv(remaining, work.ratePermille())));
                }
            }
        }
        return clock;
    }

    private static ActorBodyOwnerEvent checkpoint(ActorBodyOwnerState state, ActorBodyTravel movement,
            TimedKnownRoute path, long tick) {
        var key = state.body().owner().subject().value() + "/" + state.sequence() + "/" + tick;
        return new ActorBodyOwnerEvent(state.body().owner(),
                UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)), state.sequence(),
                new ActorBodyOwnerEvent.TravelCheckpointed(movement, tick, path.indexAt(tick)));
    }

    /** Conditional control using a copy. No inference of actual future availability,
     * terrain continuity or continued access is made from a persisted trajectory. */
    private static Map<String, Object> probe(ActorBodyOwnerState before, ActorBodyTravel travel,
            TimedKnownRoute trajectory, long date, WorldBounds bounds) {
        var arrival = checkpoint(before, travel, trajectory, trajectory.arrivalTick());
        var delivered = before.apply(arrival, bounds);
        if (delivered.apply(arrival, bounds) != delivered || delivered.travel().isPresent()
                || !delivered.body().location().supportingSurface().equals(trajectory.route().getLast()))
            throw new IllegalStateException("terminal trajectory checkpoint did not settle exactly once");
        var interrupted = before.apply(checkpoint(before, travel, trajectory, date), bounds);
        if (!interrupted.body().location().supportingSurface().equals(trajectory.surfaceAt(date)))
            throw new IllegalStateException("checkpoint lost elapsed body position");
        try {
            interrupted.apply(arrival, bounds);
            throw new IllegalStateException("stale arrival survived an intervening body change");
        } catch (IllegalArgumentException stale) {
            return Map.of("arrivalSequence", delivered.sequence(), "surfaceIndexAtBoundary", trajectory.indexAt(date),
                    "lastSurfaceIndex", trajectory.indexAt(trajectory.arrivalTick()), "staleRejected", true,
                    "projectedReceipt", ScenarioRun.sha(ActorBodyOwnerCodec.snapshot(delivered)));
        }
    }

    static Map<String, Object> inspect(Collection<Object> states, long date, WorldBounds bounds,
            io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState publicGeometry,
            java.util.function.BiFunction<ActorBodyOwnerState, TimedKnownRoute, ArchiveRouteCoverage.Coverage> terrain) {
        var tasks = new ArchiveJobLink(states, publicGeometry);
        var people = new TreeMap<String, ResidentAuthorityState>();
        var bodies = new TreeMap<String, ActorBodyOwnerState>();
        for (var state : states) {
            if (state instanceof ResidentAuthorityState authority)
                people.put(authority.owner().subject().value(), authority);
            if (state instanceof ActorBodyOwnerState body)
                bodies.put(body.body().owner().subject().value(), body);
        }
        var absent = new TreeSet<>(people.keySet());
        absent.removeAll(bodies.keySet());
        var foreign = new TreeSet<>(bodies.keySet());
        foreign.removeAll(people.keySet());
        var obstacles = new TreeMap<String, String>();
        var retained = new TreeMap<String, Object>();
        var stationary = new TreeMap<String, Object>();
        for (var entry : bodies.entrySet()) {
            var name = entry.getKey();
            var state = entry.getValue();
            var controller = people.get(name);
            if (controller == null) continue;
            if (controller.pending().isPresent()) obstacles.put(name, "pending-grant-transition");
            if (state.travel().isEmpty()) {
                if (controller.current().isPresent()) stationary.put(name, tasks.stationary(state, controller, date));
                continue;
            }
            var travel = state.travel().orElseThrow();
            travel.require(state.body());
            if (controller.current().filter(travel.grant()::equals).isEmpty())
                obstacles.put(name, "trajectory-without-corresponding-active-grant");
            var journey = travel.journey();
            var motion = new TreeMap<String, Object>();
            motion.put("generation", travel.grant().execution().generation());
            motion.put("controller", travel.grant().controller().subject().value());
            motion.put("controllerDomain", travel.grant().controller().kind().name());
            motion.put("activity", travel.grant().execution().activityKind().name());
            motion.put("assignment", travel.grant().execution().activityOwnerId().value());
            motion.put("cold", travel.coldAuthority().isPresent());
            motion.put("trajectory", journey.getClass().getSimpleName());
            motion.put("arrival", journey.arrivalTick());
            motion.put("actorSequence", state.sequence());
            motion.put("reachedByBarrier", journey.arrivalTick() <= date);
            if (!obstacles.containsKey(name) && travel.coldAuthority().isPresent()
                    && journey instanceof TimedKnownRoute route && date < route.arrivalTick()) {
                motion.put("retainedFromTick", route.departedAtTick());
                motion.put("remainingFrom", route.surfaceAt(date));
                motion.put("destination", route.route().getLast());
                motion.put("jobObservation", tasks.read(state, controller, route, date));
                motion.put("terrainReadCoverage", terrain.apply(state, route));
                motion.put("publicGeometry", ArchiveRouteCoverage.publicControl(publicGeometry,
                        state.body().owner().subject(),
                        state.body().location().navigationProfile(), route, date));
                motion.put("detachedControl", probe(state, travel, route, date, bounds));
            }
            retained.put(name, motion);
        }
        return Map.of("tick", date, "missingBodies", absent, "missingAuthority", foreign,
                "handoffChecks", obstacles, "inTransit", retained,
                "stationaryGrants", stationary, "stationEvidence", ArchiveStationContact.read(states, date, people, bodies));
    }
}
