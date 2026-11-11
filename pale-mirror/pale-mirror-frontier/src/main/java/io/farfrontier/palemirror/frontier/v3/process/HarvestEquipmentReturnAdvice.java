package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** The field owner prepares a storage choice without holding the exact publication predecessor. */
final class HarvestEquipmentReturnAdvice {
    record Choice(FieldEquipmentChanged selection) { }
    private HarvestEquipmentReturnAdvice() { }

    static Optional<ScheduledAdvisory<FrontierWorldState>> capture(FrontierWorldState snapshot,
            ScheduledAction action, SimInstant at) {
        var job = ResourceSiteHarvestProcess.jobForContinuation(snapshot, action);
        if (job == null || !FieldEquipment.needsReturnStorage(snapshot, job)
                || !HarvestStorageReplacement.retainedAvailable(snapshot, job)) return Optional.empty();
        var location = snapshot.actorLocations().get(job.workerId());
        var execution = snapshot.actorExecutions().actors().get(job.workerId());
        var tool = FieldEquipment.held(snapshot, job);
        var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT,
                snapshot.resourceSite(job.siteId()).settlementId());
        return Optional.of(ScheduledAdvisory.owned(owner, () -> {
            Optional<FieldEquipmentChanged> selected;
            try { selected = FieldEquipment.selectReturn(snapshot, job); }
            catch (io.farfrontier.palemirror.frontier.v3.model.navigation.KnownPedestrianNavigation.RouteUnavailable pending) {
                selected = Optional.empty();
            }
            var selection = selected;
            return (current, now) -> {
                if (current.bootstrap() != snapshot.bootstrap() || now.compareTo(at) < 0
                        || !job.equals(ResourceSiteHarvestProcess.jobForContinuation(current, action))
                        || !Objects.equals(location, current.actorLocations().get(job.workerId()))
                        || !Objects.equals(execution, current.actorExecutions().actors().get(job.workerId()))
                        || !tool.equals(current.inventory().items().get(tool.id()))
                        || !HarvestStorageReplacement.retainedAvailable(current, job)
                        || !FieldEquipment.needsReturnStorage(current, job)) return Optional.empty();
                // An unresolved/negative search keeps the existing exact worker
                // continuation and its addressed route dependency acquisition.
                if (selection.isEmpty()) return Optional.of(() -> () ->
                        ResourceSiteHarvestPlanning.planColdProgress(current, action, now.ticks()));
                if (!WorkEquipmentStorage.available(current, tool,
                        selection.orElseThrow().returnTarget().orElseThrow())) return Optional.empty();
                var choice = new Choice(selection.orElseThrow());
                // Choosing a storage port grants no route or arrival. The retained
                // movement still validates current geometry through its shared owner.
                // Re-run the current owner checkpoints, using this choice only if
                // that same branch still applies. No second alternative search on host.
                return Optional.of(new ScheduledPreparation.Ready(() ->
                        ResourceSiteHarvestPlanning.planColdProgress(current, action, now.ticks(), Optional.of(choice))));
            };
        }));
    }
}
