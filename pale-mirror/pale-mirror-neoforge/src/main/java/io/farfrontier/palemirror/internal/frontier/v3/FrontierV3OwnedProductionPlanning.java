package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.StationWorkSelection.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Masters accept supplied station orders. Transport is independently owned;
 * a route wait retains this candidate instead of reserving a waiting worker. */
final class FrontierV3OwnedProductionPlanning {
    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();
    static final ProductionRecipe.Id RECIPE = BakeryRecipes.BREAD;
    record PreparationState(SubjectId actor, CommandId command, String phase, Optional<OwnerWait> condition, String failure) { }
    private record Failed(ResidentAuthorityState authority, ActorLocation location, List<StationOffer> offered,
            PreparationState observation) {
        boolean matches(Input input) { return authority.equals(input.authority()) && location.equals(input.body().location()) && offered.equals(StationWorkSelection.offers(input)); }
    }
    private static final class Planning extends StationWorkSelection.Preparation {
        final PedestrianPreparationWaitIndex.Key key;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Step>>> future;
        final FrontierV3PreparationContinuation continuation = new FrontierV3PreparationContinuation();
        Planning(Input input, long tick) {
            super(input, tick);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.controller().subject()),
                    new CommandId("executor:production-plan/" + claim.value().replace(':', '/')));
        }
    }
    private final Runnable ready; private Planning task; private Failed failed; private long retryAfter; private String stage = "NOT_STARTED";
    FrontierV3OwnedProductionPlanning(Runnable ready) { this.ready = ready; }
    Optional<HouseholdProductionJob> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (failed != null) { if (failed.matches(input)) return Optional.empty(); clear(); }
        if (task != null && (!task.input.authority().equals(input.authority()) || !task.input.body().location().equals(input.body().location())
                || task.input.geometry().bootstrap() != input.geometry().bootstrap())) clear();
        if (task == null) { if (tick < retryAfter) return Optional.empty(); task = new Planning(input, tick); stage = "SELECTING_SUPPLIED_STATION"; }
        var cursor = task;
        if (cursor.future == null || cursor.future.isDone()) { cursor.latest = input.geometry(); cursor.latestInput = input; }
        if (cursor.continuation.awaitingInputs() && !cursor.continuation.inputsReady()
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(cursor.geometry, cursor.latest)
                && cursor.offered.equals(StationWorkSelection.offers(input))) return Optional.empty();
        if (cursor.future != null) {
            if (!cursor.continuation.completed(cursor.future)) return Optional.empty();
            var result = cursor.continuation.read(cursor.future);
            if (result instanceof FrontierV3PreparationContinuation.Result.Failed<PedestrianRoutePlanning.Prepared<Optional<Step>>> failed) {
                var fault = failed.failure();
                var failure = new Failed(cursor.input.authority(), cursor.input.body().location(), List.copyOf(cursor.offered), new PreparationState(input.authority().owner().subject(),
                        cursor.key.command(), fault.state(), Optional.of(fault.condition()), fault.description()));
                clear(); this.failed = failure; stage = fault.state();
                return Optional.empty();
            }
            var step = ((FrontierV3PreparationContinuation.Result.Completed<PedestrianRoutePlanning.Prepared<Optional<Step>>>) result).value();
            var attempt = cursor.continuation.consume(cursor.future); cursor.future = null;
            if (step.observation().result().isPresent()) {
                var offered = step.observation().result().orElseThrow().job();
                if (offered.isPresent()) {
                    var job = offered.orElseThrow();
                    var station = input.stations().stream().filter(value -> value.station().equals(job.station())
                            && (value.supply().filter(value2 -> value2.output().equals(job.outputId())).isPresent()
                                || job.processing().isPresent() && value.parkedOperation(input.geometry().bootstrap().ruleset().production())
                                    .filter(operation -> operation.samePlan(job.operation())).isPresent())
                            && StationWorkSelection.ready(input, value)).findFirst();
                    clear(); stage = "SUPPLIED_ORDER_READY";
                    return station.isPresent() && !input.busyStations().contains(job.station().id()) ? offered : Optional.empty();
                }
                if (cursor.exhausted) { clear(); retryAfter = tick + 40; stage = "AWAITING_STATION_SUPPLY"; }
                return Optional.empty();
            }
            cursor.continuation.awaitInputs(attempt, cursor.key, step, "PRODUCTION_WORKER_NAVIGATION_INPUT", tick, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(cursor.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Step>>>prepareAssignedSlices(cursor.key.owner(), cursor.key.command(), ScheduledExecutionUrgency.ORDINARY, () -> {
            return PedestrianRoutePlanning.forLocalActivityPreparation(() -> FrontierV3ResidentNavigation.captureStep(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(cursor::advance))));
        }).ifPresent(future -> { cursor.future = future; cursor.continuation.submitted(future, "PRODUCTION_WORKER_PREPARATION", tick, ready); });
        return Optional.empty();
    }
    String diagnostic() {
        var cursor = task;
        var station = cursor != null && cursor.station < cursor.stations.size() ? cursor.stations.get(cursor.station).value() : "";
        return ",\"productionPlannerStage\":\"" + stage + "\",\"productionPlannerRouteWait\":" + (cursor != null && cursor.continuation.awaitingInputs())
                + ",\"productionPlannerStation\":" + JSON.toJson(station)
                + ",\"productionPlannerFuture\":" + JSON.toJson(cursor == null || cursor.future == null ? "ABSENT" : cursor.future.isDone() ? "READY" : "PENDING")
                + ",\"productionPlannerRouteWaitDetails\":" + JSON.toJson(cursor == null ? Map.of("registered", false) : FrontierV3ResidentNavigation.diagnostic(cursor.key));
    }
    long nextReviewTick(long tick) { return Math.max(tick + 1, retryAfter); }
    Optional<PreparationState> observation() {
        if (failed != null) return Optional.of(failed.observation());
        var cursor = task; if (cursor == null) return Optional.empty();
        var wait = cursor.continuation.observation();
        return Optional.of(new PreparationState(cursor.input.authority().owner().subject(), cursor.key.command(),
                wait.map(FrontierV3PreparationContinuation.Observation::state).orElse(stage),
                wait.map(FrontierV3PreparationContinuation.Observation::condition), ""));
    }
    void clear() { var old = task; task = null; failed = null; if (old != null) { old.continuation.clear(); if (old.future != null) old.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(old.key); } }
}
