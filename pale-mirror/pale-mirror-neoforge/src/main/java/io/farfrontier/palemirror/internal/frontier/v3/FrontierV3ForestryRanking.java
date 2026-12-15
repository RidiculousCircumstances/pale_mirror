package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.TreeFelling;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Pure timber candidate ordering shared by admission and retained-job continuation. */
final class FrontierV3ForestryRanking {
    private FrontierV3ForestryRanking() { }

    static boolean sourceUsable(ForestryOwnerState.Source source, boolean hot) {
        return source.surface().filter(value -> value.permitsCold(source.tree())).isPresent()
                || hot && source.surface().filter(value -> value.cold() || !value.loading().isEmpty()).isEmpty();
    }

    static List<ForestryOwnerState.Source> rankTrees(FrontierRuleset rules, List<ForestryOwnerState.Source> sources,
            ExactItemStack tool, boolean hot, SurfaceAnchor start, SubjectId home, ResourceStockState stock,
            List<ContainerRecord> stores) {
        var requested = stock.allocations().rawRequirements();
        var receivers = new HashMap<String, List<BlockPosition>>();
        record Trip(ForestryOwnerState.Source source, long ticksPerLog) { }
        var trips = new ArrayList<Trip>(sources.size());
        for (var source : sources) {
            var tree = source.tree();
            int logs = TreeFelling.affordableLogs(tree, tool, rules);
            if (logs == 0 || !sourceUsable(source, hot)) continue;
            var descriptor = tree.declaration();
            var profile = rules.forestry().requireHarvest(descriptor.species(), descriptor.logs().block(0).kind());
            if (requested.getOrDefault(profile.outputItem(), 0L) <= 0) continue;
            var depots = receivers.computeIfAbsent(profile.outputItem(), item -> stores.stream()
                    .filter(store -> ResourceStorageSelection.permits(store, home, item,
                            Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER)))
                    .filter(store -> Optional.ofNullable(stock.sources().containers().get(store.id()))
                            .filter(ResourceStockSource::available).isPresent())
                    .map(store -> store.storage().orElseThrow().endpoint().station().support()).toList());
            var contact = descriptor.origin();
            long outward = start.support().manhattanDistance(contact);
            long walk = Math.addExact(outward, depots.stream().mapToLong(contact::manhattanDistance).min().orElse(outward));
            long effort = Math.multiplyExact(walk, rules.resourceHarvestColdTravelTicksPerEdge());
            long perLog = Math.addExact(Math.ceilDiv(effort, logs),
                    rules.workCatalog().require(profile.logKind(), WorkOperation.EXTRACT).workUnits());
            trips.add(new Trip(source, perLog));
        }
        return trips.stream().sorted(Comparator.comparingLong(Trip::ticksPerLog)
                .thenComparing(trip -> trip.source().tree().declaration().id())).map(Trip::source).toList();
    }
}
