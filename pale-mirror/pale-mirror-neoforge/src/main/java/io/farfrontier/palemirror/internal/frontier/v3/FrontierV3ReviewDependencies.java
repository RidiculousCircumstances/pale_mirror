package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ProductionMaterialProgramme;
import java.util.*;

/** Conservative local closure of the admitted witness. Shared material,
 * producer and station groups intentionally include competing consumers.
 * The graph has no worker, tool, transportation or cash independence proof. */
final class FrontierV3ReviewDependencies {
    private FrontierV3ReviewDependencies() { }
    private enum Kind { ITEM, STATION, SOURCE, HEAT }
    private record Dependency(Kind kind, String value) { }
    record Affected(Set<String> events, Set<String> items, Set<String> unresolved, OptionalLong earliestDatedNeed) {
        Affected { events = Set.copyOf(events); items = Set.copyOf(items); unresolved = Set.copyOf(unresolved); }
    }

    static Affected affected(ProductionMaterialProgramme programme, Set<String> changedItems, Set<SubjectId> changedStations) {
        var witness = programme.witness();
        var byGroup = new HashMap<Dependency, Set<String>>();
        var byEvent = new HashMap<String, Set<Dependency>>();
        for (var event : witness.events()) {
            connect(byGroup, byEvent, event.id(), new Dependency(Kind.ITEM, event.product()));
            event.heatScope().ifPresent(scope -> connect(byGroup, byEvent, event.id(), new Dependency(Kind.HEAT, scope)));
            var producer = programme.producers().get(event.id());
            if (producer instanceof ProductionMaterialProgramme.Station station)
                connect(byGroup, byEvent, event.id(), new Dependency(Kind.STATION, station.station().value()));
            else if (producer instanceof ProductionMaterialProgramme.Source source)
                connect(byGroup, byEvent, event.id(), new Dependency(Kind.SOURCE, source.use().producer().toString()));
        }
        for (var need : witness.requirements()) need.event().ifPresent(event -> connect(byGroup, byEvent, event, new Dependency(Kind.ITEM, need.item())));

        var groups = new HashSet<Dependency>();
        var events = new HashSet<String>();
        var items = new HashSet<String>(changedItems);
        var queue = new ArrayDeque<Dependency>();
        changedItems.forEach(item -> queue.add(new Dependency(Kind.ITEM, item)));
        changedStations.forEach(station -> queue.add(new Dependency(Kind.STATION, station.value())));
        while (!queue.isEmpty()) {
            var key = queue.removeFirst();
            if (!groups.add(key)) continue;
            if (key.kind() == Kind.ITEM) items.add(key.value());
            for (String event : byGroup.getOrDefault(key, Set.of())) {
                if (events.add(event)) queue.addAll(byEvent.getOrDefault(event, Set.of()));
            }
        }
        // The witness constructor validates source/consumer indices, unique
        // quantities and strictly increasing dependency ranks, including heat.
        var unresolved = new TreeSet<String>();
        if (events.isEmpty()) unresolved.add("NO_MATCHING_EVENT");
        if (changedStations.stream().anyMatch(station -> !byGroup.containsKey(new Dependency(Kind.STATION, station.value()))))
            unresolved.add("STATION_OUTSIDE_WITNESS");
        for (String event : events) if (programme.producers().get(event) instanceof ProductionMaterialProgramme.Unbound)
            unresolved.add("UNBOUND_PRODUCER:" + event);
        for (var index : programme.unboundArrivals()) if (items.contains(witness.supplies().get(index).item()))
            unresolved.add("UNBOUND_ARRIVAL");
        OptionalLong earliest = OptionalLong.empty();
        try {
            for (var need : witness.requirements()) if (need.event().map(events::contains).orElseGet(() -> items.contains(need.item()))) {
                long tick = Math.addExact(programme.capturedAtTick(), need.neededAt());
                earliest = OptionalLong.of(earliest.isPresent() ? Math.min(earliest.getAsLong(), tick) : tick);
            }
        } catch (ArithmeticException outsideGameTime) {
            unresolved.add("INVALID_NEED_TICK");
            earliest = OptionalLong.empty();
        }
        return new Affected(events, items, unresolved, earliest);
    }

    private static void connect(Map<Dependency, Set<String>> byGroup, Map<String, Set<Dependency>> byEvent,
            String event, Dependency group) {
        byGroup.computeIfAbsent(group, ignored -> new HashSet<>()).add(event);
        byEvent.computeIfAbsent(event, ignored -> new HashSet<>()).add(group);
    }
}
