package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner.QueueSnapshot;
import io.farfrontier.palemirror.frontier.v3.model.navigation.CooperativePedestrianPlanner.QueueStage;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianDemandKey;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianPreparationWaitIndex;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** A passive, bounded aggregate. Shared calculations are counted once globally
 * and once in each family that waits for them. */
final class FrontierV3NavigationQueueDiagnostic {
    private FrontierV3NavigationQueueDiagnostic() { }

    private static final class Family {
        final Set<PedestrianDemandKey> demands = new HashSet<>();
        final Set<PedestrianPreparationWaitIndex.Key> consumers = new HashSet<>();
        int links;

        void add(PedestrianDemandKey demand, PedestrianPreparationWaitIndex.Key consumer) {
            demands.add(demand);
            consumers.add(consumer);
            links++;
        }
    }

    static Map<String, Object> snapshot(QueueSnapshot snapshot, PedestrianPreparationWaitIndex waits) {
        var stageByService = new TreeMap<String, Map<QueueStage, Integer>>();
        var families = new TreeMap<String, Family>();
        var consumerCounts = new HashMap<PedestrianPreparationWaitIndex.Key, Integer>();
        var counted = new HashSet<PedestrianDemandKey>();
        var serviceDemands = new HashMap<String, Set<PedestrianDemandKey>>();
        int shared = 0, orphaned = 0, links = 0;

        for (var entry : snapshot.entries()) {
            stageByService.computeIfAbsent(entry.service(), ignored -> new EnumMap<>(QueueStage.class))
                    .merge(entry.stage(), 1, Integer::sum);
            if (!serviceDemands.computeIfAbsent(entry.service(), ignored -> new HashSet<>()).add(entry.demand())) continue;
            var consumers = waits.pendingConsumers(entry.demand());
            if (counted.add(entry.demand())) {
                if (consumers.isEmpty()) orphaned++;
                else if (consumers.size() > 1) shared++;
                links += consumers.size();
                consumers.forEach(consumer -> consumerCounts.merge(consumer, 1, Integer::sum));
            }
            for (var consumer : consumers) {
                families.computeIfAbsent(entry.service() + "/" + family(consumer), ignored -> new Family())
                        .add(entry.demand(), consumer);
            }
        }

        var familyCounts = new TreeMap<String, Object>();
        families.forEach((key, counts) -> familyCounts.put(key, Map.of("demands", counts.demands.size(),
                "consumers", counts.consumers.size(), "links", counts.links)));
        var fanout = new TreeMap<Integer, Integer>();
        consumerCounts.values().forEach(count -> fanout.merge(count, 1, Integer::sum));
        return Map.ofEntries(Map.entry("ready", true), Map.entry("addresses", snapshot.entries().size()),
                Map.entry("distinctDemands", counted.size()), Map.entry("sharedDemands", shared),
                Map.entry("demandsWithoutPendingConsumer", orphaned), Map.entry("consumerLinks", links),
                Map.entry("consumers", consumerCounts.size()), Map.entry("consumerFanout", fanout),
                Map.entry("families", familyCounts), Map.entry("stages", stageByService),
                Map.entry("newDemandQueries", snapshot.newDemandQueries()),
                Map.entry("repeatedDemandQueries", snapshot.repeatedDemandQueries()),
                Map.entry("targetSetQueries", snapshot.targetSetQueries()),
                Map.entry("targetSetPoints", snapshot.targetSetPoints()),
                Map.entry("targetSetFound", snapshot.targetSetFound()), Map.entry("connectivity", snapshot.connectivity()));
    }

    private static String family(PedestrianPreparationWaitIndex.Key key) {
        String command = key.command().value();
        int prefix = command.indexOf(':') + 1;
        // Cold movement and clinical commands put their family in the namespace.
        if (!command.startsWith("executor:")) return command.substring(0, prefix - 1);
        int end = command.indexOf('/', prefix);
        if (end < 0) {
            return command.startsWith("executor:economic-employment-") ? "economic-employment" : command.substring(prefix);
        }
        if (command.startsWith("executor:carried-supply/")) {
            int phase = command.indexOf('/', end + 1);
            if (phase > end) return command.substring(prefix, phase);
        }
        return command.substring(prefix, end);
    }
}
