package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation;
import java.util.*;

/** The settlement computes a disposable positive food choice. No claim, seat,
 * execution identity or event time is allocated until current admission. */
final class ResidentMealSelectionAdvice {
    private ResidentMealSelectionAdvice() { }

    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,
            ScheduledAction action, SimInstant at) {
        var actor = action.subject();
        var resident = snapshot.humanPopulation().resident(actor);
        var execution = snapshot.actorExecutions().actors().get(actor);
        if (resident == null || snapshot.humanPopulation().seats().uses().containsKey(actor)
                || snapshot.humanPopulation().meals().containsKey(actor)
                || snapshot.actorMovements().containsKey(actor)
                || execution != null && execution.suspended().isPresent()) return Optional.empty();
        long now = Math.max(at.ticks(), snapshot.humanPopulation().nutrition(actor).lastEvaluatedTick());
        if (!snapshot.humanPopulation().nutrition(actor).accrueThrough(now,
                snapshot.bootstrap().ruleset().residentLife(), resident.characteristics().effectiveMetabolismPermille(now))
                    .wantsFood(snapshot.bootstrap().ruleset().residentLife())) return Optional.empty();
        return Optional.of(ScheduledAdvisory.owned(new ScheduledExecutionOwner(
                ScheduledExecutionOwner.Kind.SETTLEMENT, resident.settlementId()), () -> {
            Optional<ResidentMealOpportunity.Source> selected;
            try {
                selected = ActorExecutionComposition.LIFECYCLE.mayBegin(snapshot, actor)
                        && ResidentActivityCoordinator.assessSelectedMeal(snapshot, actor, now).kind() == ResidentActivityChoice.Kind.EAT
                        ? ResidentMealOpportunity.find(snapshot, actor, now) : Optional.empty();
            }
            catch (KnownPedestrianNavigation.RouteUnavailable pending) { selected = Optional.empty(); }
            var source = selected;
            return (current, executionAt) -> {
                if (current.bootstrap() != snapshot.bootstrap() || executionAt.compareTo(at) < 0
                        || !resident.equals(current.humanPopulation().resident(actor))) return Optional.empty();
                // A negative/routing wait still uses its existing exact domain
                // continuation. Only a positive choice has the short publication capability.
                if (source.isEmpty()) return Optional.of(() -> () ->
                        ResidentActivityProcess.plan(current, action, executionAt.ticks()));
                var choice = source.orElseThrow();
                var resources = current.inventory().fungibleResources();
                var captured = snapshot.inventory().fungibleResources();
                if (!Objects.equals(captured.accounts().get(choice.selection().accountId()),
                        resources.accounts().get(choice.selection().accountId()))
                        || choice.portion().lotQuantities().keySet().stream().anyMatch(id ->
                            !Objects.equals(captured.lots().get(id), resources.lots().get(id)))) return Optional.empty();
                long fresh = Math.max(executionAt.ticks(), current.humanPopulation().nutrition(actor).lastEvaluatedTick());
                return ResidentMealProcess.startSelected(current, actor, fresh, choice)
                        .map(started -> new ScheduledPreparation.Ready(() ->
                                ResidentActivityProcess.mealStarted(current, action, fresh, started)));
            };
        }));
    }
}
