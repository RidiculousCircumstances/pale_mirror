package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianDemandKey;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteExtent;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianShortcutSearch;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/** Optional work beside an admitted walking segment. Its survey lease and
 * calculation lifetime are independent of the ordinary route continuation. */
final class FrontierV3ShortcutNavigation {
    private static final int WINDOW_TICKS = 120;
    private static final int MAX_ACTIVE = 16;
    private static final Map<Mob, Attempt> attempts = new WeakHashMap<>();

    private static final class Attempt {
        final List<SurfaceAnchor> original;
        final PedestrianPreparationWaitIndex.Key key;
        final long expiresAt;
        CompletableFuture<PedestrianShortcutSearch.Outcome> preparation;
        PedestrianDemandKey demand;
        int surveyed;
        long nextPreparationAt;
        boolean waitingForSurvey, rebased, finished;

        Attempt(List<SurfaceAnchor> original, PedestrianPreparationWaitIndex.Key key, long expiresAt) {
            this.original = original;
            this.key = key;
            this.expiresAt = expiresAt;
        }
        void finish() {
            finished = true;
            if (preparation != null) preparation.cancel(false);
            if (waitingForSurvey) FrontierV3ResidentNavigation.releaseShortcutSurvey(key);
        }
    }

    private FrontierV3ShortcutNavigation() { }

    static List<SurfaceAnchor> betterRoute(ServerLevel level, Mob actor, FrontierV3RouteNavigation.Leg leg,
            FrontierV3GoalNavigation.ProviderPermission permission) {
        var route = leg.route();
        var attempt = attempts.get(actor);
        if (attempt != null && !attempt.original.equals(route)) {
            stop(actor);
            attempt = null;
        }
        if (attempt != null && attempt.finished) return List.of();
        if (attempt != null && level.getGameTime() >= attempt.expiresAt) {
            attempt.finish();
            return List.of();
        }
        if (attempt != null && attempt.waitingForSurvey) {
            if (FrontierV3ResidentNavigation.shortcutSurveyPending(attempt.key)) return List.of();
            attempt.waitingForSurvey = false;
        }
        if (attempt != null && attempt.preparation != null && !attempt.preparation.isDone()) return List.of();

        var from = FrontierV3SurfaceObservation.observedBody(actor).supportingSurface();
        int index = route.indexOf(from);
        if (index < leg.startIndex() || route.size() - index > 128) return List.of();
        var to = route.getLast();
        int estimatedSurveys = attempt == null ? 1 : 0;
        if (!PedestrianShortcutSearch.worthChecking(from, to, route.size() - index - 1, estimatedSurveys)) {
            if (attempt != null) attempt.finish();
            return List.of();
        }

        if (attempt == null) {
            if (attempts.values().stream().filter(value -> !value.finished && value.expiresAt > level.getGameTime())
                    .limit(MAX_ACTIVE).count() == MAX_ACTIVE) return List.of();
            var key = permission.routeWaitKey(leg.goal());
            if (key.isEmpty()) return List.of();
            attempt = new Attempt(route, key.orElseThrow(), level.getGameTime() + WINDOW_TICKS);
            attempts.put(actor, attempt);
        }
        if (attempt.preparation != null) {
            var completed = attempt.preparation;
            attempt.preparation = null;
            if (completed.isCompletedExceptionally()) {
                attempt.finish();
                return List.of();
            }
            switch (completed.join()) {
                case PedestrianShortcutSearch.Survey survey -> {
                    if (!leg.goal().scope().permits(survey.column()) || !FrontierV3ResidentNavigation.requestShortcutSurvey(
                            attempt.key, attempt.demand, survey.column(), attempt.expiresAt)) {
                        attempt.finish();
                    } else {
                        attempt.surveyed++;
                        attempt.waitingForSurvey = true;
                    }
                    return List.of();
                }
                case PedestrianShortcutSearch.Route candidate -> {
                    var changed = candidate.improvement(from);
                    var knowledge = permission.routeKnowledge(leg.goal());
                    if (!changed.isEmpty() && knowledge.isPresent() && permission.current(actor)
                            && FrontierV3SupportedBodyCapture.observe(level, actor)
                                .filter(body -> body.supportingSurface().equals(from)).isPresent()
                            && candidate.current(knowledge.orElseThrow().routeRequest(from, to, PedestrianRouteExtent.COMPLETE).geometry())
                            && changed.stream().allMatch(point -> leg.goal().scope().permits(point.support()))) {
                        FrontierV3ResidentNavigation.shortcutAdopted();
                        attempt.finish();
                        return changed;
                    }
                    if (attempt.rebased) {
                        attempt.finish();
                        return List.of();
                    }
                    attempt.rebased = true;
                }
                case PedestrianShortcutSearch.Unavailable ignored -> {
                    attempt.finish();
                    return List.of();
                }
            }
        }
        if (level.getGameTime() < attempt.nextPreparationAt) return List.of();
        attempt.nextPreparationAt = level.getGameTime() + 4;
        var knowledge = permission.routeKnowledge(leg.goal());
        if (knowledge.isEmpty()) {
            attempt.finish();
            return List.of();
        }
        var request = knowledge.orElseThrow().routeRequest(from, to, PedestrianRouteExtent.COMPLETE);
        var search = new PedestrianShortcutSearch(request.geometry(), route.subList(index, route.size()), attempt.surveyed);
        var preparation = FrontierV3ResidentNavigation.prepareShortcut(attempt.key, search);
        if (preparation.isPresent()) {
            attempt.demand = PedestrianDemandKey.of(request);
            attempt.preparation = preparation.orElseThrow();
        }
        return List.of();
    }

    static void stop(Mob actor) {
        var attempt = attempts.remove(actor);
        if (attempt != null) attempt.finish();
    }
}
