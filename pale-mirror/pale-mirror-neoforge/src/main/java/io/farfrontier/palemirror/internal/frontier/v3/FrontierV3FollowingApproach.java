package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerWait;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** One future transition, addressed to its admitted activity. Business owners supply the contacts. */
final class FrontierV3FollowingApproach {
    enum Readiness { WAITING, REACHABLE, UNAVAILABLE }
    record Result(Readiness readiness, Optional<FrontierV3PreparedDeparture> departure) {
        Optional<SurfaceAnchor> contact() { return departure.map(FrontierV3PreparedDeparture::destination); }
        static final Result WAITING = new Result(Readiness.WAITING, Optional.empty());
        static final Result UNAVAILABLE = new Result(Readiness.UNAVAILABLE, Optional.empty());
    }
    private record Endpoints(SurfaceAnchor source, List<SurfaceAnchor> receivers, UnitNavigationProfile profile) { }
    private record Advice(Result result, Set<PedestrianGeometryRevision.Region> footprint) { }

    private ActorExecutionId execution;
    private Endpoints endpoints;
    private PedestrianPreparationWaitIndex.Key key;
    private FrontierWorldState geometry;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Advice>> preparation;
    private Advice advice;
    private boolean waiting;
    private boolean urgent;
    record Observation(ActorExecutionId execution, OwnerWait condition, String phase, String failure) { }
    private final FrontierV3PreparationContinuation continuation = new FrontierV3PreparationContinuation();
    private FrontierV3PreparationContinuation.Failure failure;

    Result advance(ActorExecutionId admitted, ScheduledExecutionOwner owner, SurfaceAnchor source, List<SurfaceAnchor> destinations,
                      UnitNavigationProfile profile, FrontierWorldState world, boolean required, long tick,
                      Supplier<KnownPedestrianRouteKnowledge> knowledge, Runnable wake) {
        var next = new Endpoints(source, List.copyOf(destinations), profile);
        if (!admitted.equals(execution) || !next.equals(endpoints)) {
            clear();
            execution = admitted;
            endpoints = next;
            key = new PedestrianPreparationWaitIndex.Key(owner,
                    new CommandId("executor:following-approach/" + admitted.activityOwnerId().value().replace(':', '/')));
        }
        if (preparation != null && preparation.isDone()) {
            var result = continuation.read(preparation);
            if (result instanceof FrontierV3PreparationContinuation.Result.Failed<PedestrianRoutePlanning.Prepared<Advice>> failed) {
                failure = failed.failure();
                continuation.consume(preparation); preparation = null; waiting = false;
                FrontierV3ResidentNavigation.releaseNative(key);
                return Result.WAITING;
            }
            var step = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Advice>>) result).value();
            var attempt = continuation.consume(preparation);
            preparation = null;
            advice = step.observation().result();
            if (advice.result().readiness() == Readiness.WAITING) {
                advice = null;
                waiting = continuation.awaitInputs(attempt, key, step, "RECEIVING_APPROACH", tick, wake);
            } else FrontierV3ResidentNavigation.retainNativeReads(key, step);
        }
        if (failure != null) {
            // A calculation fault is not proof that the receiver is unreachable.
            // Keep its exact outcome until this request/geometry changes; linkage
            // failure requires controller restart, not a stock-churn retry loop.
            if (failure.runtimeRestartRequired() || KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world)) return Result.WAITING;
            failure = null;
        }
        if (advice != null) {
            boolean current = advice.footprint().isEmpty() ? KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world)
                    : KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world, advice.footprint());
            if (current) return advice.result();
        }
        advice = null;
        if (preparation != null && !urgent && required)
            FrontierV3ResidentNavigation.prioritizePreparation(preparation, ScheduledExecutionUrgency.ORDINARY);
        if (preparation != null || waiting && (!required || urgent) && !FrontierV3ResidentNavigation.nativeReady(key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world)) return Result.WAITING;
        if (!required && !waiting && FrontierV3ResidentNavigation.deferLookahead()) return Result.WAITING;
        var urgency = required ? ScheduledExecutionUrgency.ORDINARY : ScheduledExecutionUrgency.BACKGROUND;
        // Even the look-ahead belongs to an admitted courier. It starts with
        // background urgency and keeps its navigation dependency across yields.
        FrontierV3ResidentNavigation.prepareAssignedRouteRead(key.owner(), key, urgency, () -> {
            Supplier<Advice> search = () -> inspect(admitted, owner.subject(), knowledge.get(), next);
            return required ? PedestrianRoutePlanning.forMovementExecution(search) : search.get();
        }).ifPresent(future -> {
            preparation = future;
            geometry = world;
            urgent = required;
            waiting = false;
            continuation.submitted(future, "RECEIVING_APPROACH", tick, wake);
        });
        return Result.WAITING;
    }

    /** Arm only the required transition. Optional lookahead must leave the
     * current movement's continuation intact. The cursor retains the real
     * attempt across future completion and native-input delivery. */
    boolean await(ActorExecutionId admitted, FrontierV3ActivityContinuations continuations, long tick, Runnable service) {
        var current = continuation.observation().orElse(null);
        if (!admitted.equals(execution) || current == null) return false;
        if (preparation != null)
            return continuations.awaitCompletion(admitted, current.condition(), preparation, service);
        return waiting && continuation.awaitingInputs()
                && continuations.await(admitted, current.condition(), () -> continuation.isCurrent(current.condition()) && continuation.inputsReady());
    }

    Optional<Observation> observation() {
        if (execution == null) return Optional.empty();
        if (failure != null) return Optional.of(new Observation(execution, failure.condition(), failure.state(), failure.description()));
        return continuation.observation().map(value -> new Observation(execution, value.condition(), value.state(), ""));
    }

    static PedestrianRouteRequest request(io.farfrontier.palemirror.frontier.v3.api.SubjectId home, KnownPedestrianRouteKnowledge knowledge, SurfaceAnchor pickup, SurfaceAnchor receiver) {
        return knowledge.localPlaceRequest(home, pickup, List.of(receiver), PedestrianRouteExtent.ACTIVITY_SEGMENT);
    }

    static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(FrontierWorldState geometry, ShipmentEndpoint endpoint) {
        if (endpoint instanceof ShipmentEndpoint.ProductionPort port)
            return PedestrianLocalDeparture.interiorPassages(geometry, port.settlementId(), port.spec().workerStation());
        return ShipmentEndpointComposition.passages(geometry, endpoint);
    }

    static KnownPedestrianRouteKnowledge knowledge(FrontierWorldState geometry,
            List<KnownPedestrianRouteKnowledge.SettlementPassage> passages, UnitNavigationProfile profile) {
        return (passages.isEmpty() ? KnownPedestrianRouteKnowledge.forFrontier(geometry)
                : KnownPedestrianRouteKnowledge.forJourney(geometry, passages)).forProfile(profile);
    }

    private static Advice inspect(ActorExecutionId admitted, io.farfrontier.palemirror.frontier.v3.api.SubjectId home, KnownPedestrianRouteKnowledge knowledge, Endpoints endpoints) {
        try {
            var targets = endpoints.receivers();
            if (targets.size() > 1) {
                var geometry = knowledge.geometry();
                targets = targets.stream().filter(point -> !geometry.clearanceKnown(point)
                        || knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point)).toList();
                if (targets.isEmpty()) return new Advice(Result.UNAVAILABLE, Set.of());
            }
            var route = KnownPedestrianNavigation.approach(knowledge.localPlaceRequest(home, endpoints.source(), targets,
                    PedestrianRouteExtent.ACTIVITY_SEGMENT));
            var selected = route.destination().orElseThrow();
            int margin = endpoints.profile().footprintRadius() + 3;
            var footprint = new HashSet<>(KnownPedestrianRouteKnowledge.geometryFootprint(route.route(), margin));
            footprint.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(List.of(selected), margin));
            return new Advice(new Result(Readiness.REACHABLE, Optional.of(new FrontierV3PreparedDeparture(
                    admitted, endpoints.profile(), selected, PedestrianPathProof.from(route.route())))), Set.copyOf(footprint));
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            return new Advice(unavailable.awaitable() ? Result.WAITING : Result.UNAVAILABLE, Set.of());
        }
    }

    void clear() {
        continuation.clear(); failure = null;
        if (preparation != null) preparation.cancel(false);
        if (key != null) FrontierV3ResidentNavigation.releaseNative(key);
        key = null; advice = null; preparation = null; waiting = false; urgent = false; execution = null; endpoints = null; geometry = null;
    }
}
