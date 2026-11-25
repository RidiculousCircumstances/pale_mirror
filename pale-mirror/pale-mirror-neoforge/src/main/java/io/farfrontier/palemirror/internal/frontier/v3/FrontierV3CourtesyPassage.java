package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.server.level.ServerLevel;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/** Ephemeral clearance for one observed obstruction, never a service turn or canonical job. */
final class FrontierV3CourtesyPassage {
    static final long MAX_UNOBSERVED_TICKS = 100; // Lost physical evidence bound, never a travel duration.
    enum Status { WAITING, CLEARED, REQUESTER_RETIRED, COMMAND_CHANGED, EXPIRED }
    record Hold(OptionalLong unobservedSince) {
        Hold { Objects.requireNonNull(unobservedSince); }
        static Hold empty() { return new Hold(OptionalLong.empty()); }
    }
    record Observation(Status status, Hold hold) { }
    record Pending<C>(C claim, Hold hold) {
        Pending { Objects.requireNonNull(claim); Objects.requireNonNull(hold); }
    }

    /** Each accepted passage keeps its own physical-evidence clock. Finishing
     * one passage neither completes nor resets the other accepted passages. */
    static <C> java.util.List<Pending<C>> advance(java.util.List<Pending<C>> pending,
            java.util.function.BiFunction<C, Hold, Observation> observe) {
        var remaining = new java.util.ArrayList<Pending<C>>();
        for (var entry : pending) {
            var result = observe.apply(entry.claim(), entry.hold());
            if (result.status() == Status.WAITING) remaining.add(new Pending<>(entry.claim(), result.hold()));
        }
        return java.util.List.copyOf(remaining);
    }

    record Claim(FrontierV3PedestrianYieldRequests.Request request, FrontierV3PedestrianYieldRequests.Blocker obstruction) {
        Claim {
            Objects.requireNonNull(request); Objects.requireNonNull(obstruction);
            if (!request.blockers().contains(obstruction)) throw new IllegalArgumentException("passage claim has a foreign observed blocker");
        }
        Observation observe(ServerLevel level, Hold hold) {
            var requester = request.source().get();
            boolean current = requester != null && requester.level() == level && requester.isAlive() && !requester.isRemoved()
                    && request.permission().current(requester) && request.lineageCurrent(level);
            boolean sameCommand = current && FrontierV3MinecraftGoalNavigation.hasCommand(requester, request.demand());
            var needed = sameCommand ? FrontierV3PedestrianTraffic.needsPassage(requester,
                    FrontierV3MinecraftGoalNavigation.acceptedPath(requester, request.demand()), obstruction.observedBounds()) : Optional.<Boolean>empty();
            if (sameCommand && needed.isEmpty()) needed = FrontierV3PedestrianYieldRequests.currentPassage(level, request)
                    .map(fresh -> FrontierV3PedestrianTraffic.needsCapturedPassage(requester, fresh.passage(), obstruction.observedBounds()));
            return assess(hold, current, sameCommand, level.getGameTime(), needed);
        }
        /** A fresh obstruction of this same command can invalidate an already parked place.
         * This does not replace the separate wait for passage through the former obstruction. */
        Optional<FrontierV3PedestrianYieldRequests.Request> reblocked(ServerLevel level, net.minecraft.world.entity.Mob body,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId identity) {
            return FrontierV3PedestrianYieldRequests.currentPassage(level, request)
                    .filter(fresh -> fresh.blockers().stream().anyMatch(blocker -> FrontierV3PedestrianYieldRequests.matches(
                            blocker, body.getUUID(), identity, body.getBoundingBox())))
                    .filter(fresh -> {
                        var requester = fresh.source().get();
                        return requester != null && FrontierV3PedestrianTraffic.passageFootprint(requester, fresh.passage()).intersects(body.getBoundingBox());
                    });
        }
    }

    private FrontierV3CourtesyPassage() { }

    static Observation assess(Hold previous, boolean requesterCurrent, boolean sameCommand, long atTick, Optional<Boolean> needed) {
        Objects.requireNonNull(previous); Objects.requireNonNull(needed);
        if (!requesterCurrent) return new Observation(Status.REQUESTER_RETIRED, Hold.empty());
        if (!sameCommand) return new Observation(Status.COMMAND_CHANGED, Hold.empty());
        // Actual accepted motion has the navigator's progress deadline, not a second courtesy clock.
        if (needed.isPresent()) return new Observation(needed.orElseThrow() ? Status.WAITING : Status.CLEARED, Hold.empty());
        long since = previous.unobservedSince().orElse(atTick);
        long elapsed = atTick - since;
        return new Observation(elapsed < 0 || elapsed >= MAX_UNOBSERVED_TICKS ? Status.EXPIRED : Status.WAITING,
                new Hold(OptionalLong.of(since)));
    }
}
