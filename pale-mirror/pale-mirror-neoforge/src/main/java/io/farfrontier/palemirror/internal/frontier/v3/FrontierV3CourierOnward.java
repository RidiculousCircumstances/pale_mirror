package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionUrgency;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.LogisticsJob;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The courier can reach its source while this one receiving approach is prepared. */
final class FrontierV3CourierOnward {
    enum Readiness { WAITING, REACHABLE, UNAVAILABLE }
    private record Endpoints(SurfaceAnchor source, SurfaceAnchor receiver, UnitNavigationProfile profile) { }
    private record Advice(Readiness readiness, Set<PedestrianGeometryRevision.Region> footprint) { }

    private ActorExecutionId execution;
    private Endpoints endpoints;
    private PedestrianPreparationWaitIndex.Key key;
    private FrontierWorldState geometry;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Advice>> preparation;
    private Advice advice;
    private boolean waiting;
    private boolean urgent;

    Readiness advance(LogisticsJob job, UnitNavigationProfile profile, FrontierWorldState world,
                      Supplier<KnownPedestrianRouteKnowledge> knowledge, Runnable wake) {
        var next = new Endpoints(job.cargo().source(), job.cargo().destination(), profile);
        if (!job.admission().successor().equals(execution) || !next.equals(endpoints)) {
            clear();
            execution = job.admission().successor();
            endpoints = next;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,
                    job.admission().operation().producer().subject()), new CommandId("executor:courier-onward/" + job.id().value().replace(':', '/')));
        }
        boolean required = job.phase() == LogisticsJob.Phase.TAKE;
        if (preparation != null && preparation.isDone()) {
            var step = preparation.join();
            preparation = null;
            advice = step.observation().result();
            if (advice.readiness() == Readiness.WAITING) {
                advice = null;
                waiting = FrontierV3ResidentNavigation.awaitNative(key, step, wake);
            } else FrontierV3ResidentNavigation.retainNativeReads(key, step);
        }
        if (advice != null) {
            boolean current = advice.footprint().isEmpty() ? KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world)
                    : KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world, advice.footprint());
            if (current) return advice.readiness();
        }
        advice = null;
        if (preparation != null || waiting && (!required || urgent) && !FrontierV3ResidentNavigation.nativeReady(key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, world)) return Readiness.WAITING;
        var urgency = required ? ScheduledExecutionUrgency.ORDINARY : ScheduledExecutionUrgency.BACKGROUND;
        FrontierV3ResidentNavigation.prepareRouteRead(key, urgency, () -> {
            Supplier<Advice> search = () -> inspect(knowledge.get(), next);
            return required ? PedestrianRoutePlanning.forMovementExecution(search) : search.get();
        }).ifPresent(future -> {
            preparation = future;
            geometry = world;
            urgent = required;
            waiting = false;
            future.whenComplete((ignored, error) -> wake.run());
        });
        return Readiness.WAITING;
    }

    private static Advice inspect(KnownPedestrianRouteKnowledge knowledge, Endpoints endpoints) {
        try {
            var request = knowledge.routeToAnyRequest(endpoints.source(), List.of(endpoints.receiver()), PedestrianRouteExtent.ACTIVITY_SEGMENT);
            var path = KnownPedestrianNavigation.approach(request).route();
            var footprint = new HashSet<>(KnownPedestrianRouteKnowledge.geometryFootprint(path, endpoints.profile().footprintRadius() + 3));
            footprint.addAll(KnownPedestrianRouteKnowledge.geometryFootprint(List.of(endpoints.receiver()), endpoints.profile().footprintRadius() + 3));
            return new Advice(Readiness.REACHABLE, Set.copyOf(footprint));
        } catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
            return new Advice(unavailable.awaitable() ? Readiness.WAITING : Readiness.UNAVAILABLE, Set.of());
        }
    }

    void clear() {
        if (preparation != null) preparation.cancel(false);
        if (key != null) FrontierV3ResidentNavigation.releaseNative(key);
        key = null; advice = null; preparation = null; waiting = false; urgent = false; execution = null; endpoints = null; geometry = null;
    }
}
