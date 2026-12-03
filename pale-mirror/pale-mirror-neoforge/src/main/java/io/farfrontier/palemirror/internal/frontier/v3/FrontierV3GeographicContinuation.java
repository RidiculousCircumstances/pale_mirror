package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One next model leg. It requests no native terrain and never manufactures a
 * supporting surface from a virtual pose. The body motor owns its handoff. */
final class FrontierV3GeographicContinuation {
    private record Key(ResidentAuthorityState.Grant grant, MovementOrder order, long ticksPerEdge,
            UnitNavigationProfile profile, TravelCorridor.Point start, TravelCorridor.Point target) { }
    private record Step(Optional<TravelCorridor> corridor, Optional<FrontierV3GeographicTravel.Waiting> waiting) { }
    private final ScheduledExecutionOwner owner;
    private final Runnable ready;
    private Key key;
    private FrontierV3GeographicTravel.Read read;
    private CompletableFuture<Step> preparing;
    private FrontierV3GeographicTravel.Waiting waiting;
    private TravelCorridor prepared;
    private boolean handoff;
    FrontierV3GeographicContinuation(ScheduledExecutionOwner owner, Runnable ready) { this.owner = owner; this.ready = ready; }
    boolean requiresLanding() { return handoff; }

    Optional<TravelCorridor> read(FrontierV3ResidentEnvironment environment, ActorBodyOwnerState state,
            FrontierV3OwnedBodyTravel.Goal goal) {
        var journey = (GeographicJourney) state.travel().orElseThrow().journey();
        var selected = new Key(goal.grant(), goal.order(), goal.ticksPerEdge(), state.body().location().navigationProfile(),
                journey.trajectory().corridor().points().getLast(), goal.corridor().orElseThrow().points().getLast());
        if (!selected.equals(key)) { clear(); key = selected; read = new FrontierV3GeographicTravel.Read(owner, goal.urgency()); }
        if (handoff) return Optional.empty();
        if (waiting != null) {
            if (waiting.dependency.filter(future -> !future.isDone()).isPresent()) return Optional.empty();
            waiting = null;
        }
        if (preparing != null && preparing.isDone()) {
            var result = preparing.join(); preparing = null;
            if (result.waiting().isPresent()) {
                waiting = result.waiting().orElseThrow();
                waiting.dependency.ifPresent(future -> future.whenComplete((done, failure) -> ready.run()));
                if (waiting.dependency.isEmpty()) ready.run();
                return Optional.empty();
            }
            prepared = result.corridor().orElse(null); handoff = prepared == null;
        }
        if (prepared != null) {
            // Current native refinement facts may require a real local approach.
            // They affect this prefix only, not unrelated past corridor history.
            if (!ActorBodyOwnerEvent.GeographicContinued.canAppend(state.travel().orElseThrow(), prepared)
                    || GeographicRouteRefinement.first(environment.geometry().navigationGeometry().passages(), prepared).isPresent()) {
                prepared = null; handoff = true; return Optional.empty();
            }
            return Optional.of(prepared);
        }
        if (!handoff && preparing == null) {
            var reading = read;
            var target = io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor.at((int) Math.floor(selected.target().x()),
                    (int) Math.floor(selected.target().y()) - 1, (int) Math.floor(selected.target().z()));
            // The anchor names the already selected semantic exterior target;
            // the current virtual start remains a Point, never a physical support.
            environment.<Step>prepareAssignedSlices(owner, FrontierV3ResidentEnvironment.actionCommand("geographic-leg", goal.grant().execution()), goal.urgency(), () -> {
                try {
                    var next = environment.geographicTravel().orElseThrow().nextLeg(selected.start(), List.of(target), reading).corridor();
                    return Optional.of(new Step(next.totalCost() > 0 ? Optional.of(next) : Optional.empty(), Optional.empty()));
                } catch (FrontierV3GeographicTravel.Waiting wait) {
                    return Optional.of(new Step(Optional.empty(), Optional.of(wait)));
                } catch (FrontierV3GeographicTravel.Unavailable unavailable) {
                    return Optional.of(new Step(Optional.empty(), Optional.empty()));
                }
            }).ifPresent(future -> { preparing = future; future.whenComplete((done, failure) -> ready.run()); });
        }
        return Optional.empty();
    }
    Map<String, Object> diagnostic() {
        var dependency = waiting == null ? Optional.<CompletableFuture<?>>ofNullable(preparing) : waiting.dependency;
        long task = dependency.filter(future -> future instanceof FrontierV3DelayTrace.TracedFuture<?>)
                .map(future -> ((FrontierV3DelayTrace.TracedFuture<?>) future).trace.id).orElse(0L);
        return Map.of("status", handoff ? "HANDOFF_REQUIRED" : prepared != null ? "READY" : waiting != null ? "WAITING_FORECAST" : preparing != null ? "PREPARING" : "IDLE",
                "producerTask", task, "start", key == null ? "" : key.start().toString(),
                "target", key == null ? "" : key.target().toString(),
                "preparation", read == null ? Map.of() : read.diagnostic());
    }
    void clear() {
        if (preparing != null) preparing.cancel(false);
        key = null; read = null; preparing = null; waiting = null; prepared = null; handoff = false;
    }
}
