package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import static io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianItineraryCache.*;

/** Bounded upper-level A* over proven region chains. Missing edges fall back to ordinary regional exploration. */
final class PedestrianMacroSearch {
    private record Candidate(Node node, int cost, int estimate) { }
    private record Previous(Node from, Itinerary itinerary, Arc arc) { }
    private final Snapshot graphs;
    private List<Itinerary> candidates = List.of();
    private final PedestrianRegionCache cache;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private final PedestrianLocalSearch.GoalBounds goalTiles;
    private final BiConsumer<PedestrianRegion.Tile, Object> observed;
    private PedestrianRouteGeometry geometry;
    private PedestrianRegion first;
    private final Map<Node, List<SurfaceAnchor>> goals = new HashMap<>();
    private int targetCursor;
    private boolean initialized;
    private Node rewind;
    private SurfaceAnchor selected;
    private final Map<Node, Integer> distances = new HashMap<>();
    private final Map<Node, Previous> previous = new HashMap<>();
    private final PriorityQueue<Candidate> queue = new PriorityQueue<>(Comparator.comparingInt(Candidate::estimate)
            .thenComparingInt(value -> -value.cost()).thenComparing(Candidate::node));
    private final Map<Itinerary, Boolean> validity = new IdentityHashMap<>();
    private Candidate expanding;
    private Iterator<Map.Entry<PedestrianRegion.Tile, Object>> validation;
    private int graphIndex, arcIndex, part, portalIndex;
    private final List<Previous> reverse = new ArrayList<>();
    private final List<Portal> route = new ArrayList<>();
    private List<Portal> result;
    private boolean finished, constructing;

    PedestrianMacroSearch(Snapshot graphs, PedestrianRouteGeometry geometry, PedestrianRegionCache cache,
                           SurfaceAnchor start, List<SurfaceAnchor> targets, BiConsumer<PedestrianRegion.Tile, Object> observed) {
        this.graphs = Objects.requireNonNull(graphs); this.geometry = geometry; this.cache = cache;
        this.start = start; this.targets = targets; this.observed = observed;
        goalTiles = PedestrianLocalSearch.GoalBounds.covering(targets).tiles();
    }
    void rebase(PedestrianRouteGeometry geometry) { this.geometry = geometry; }
    /** A hint may outrank cheap cell shortcuts only with warm endpoints and
     * actual source membership. This lookup acquires no graph or terrain. */
    boolean warmCandidate() {
        var origin = cache.completed(geometry, PedestrianRegion.Tile.at(start));
        if (origin == null || origin.component(start) < 0 || graphs.at(new Node(origin.tile, origin.component(start))).isEmpty()) return false;
        return targets.stream().anyMatch(target -> {
            var destination = cache.completed(geometry, PedestrianRegion.Tile.at(target));
            return destination != null && destination.component(target) >= 0;
        });
    }
    int advance(int budget, BooleanSupplier mayContinue) {
        int work = 0;
        while (!finished && work < budget && mayContinue.getAsBoolean()) {
            if (first == null || targetCursor < targets.size()) {
                var point = first == null ? start : targets.get(targetCursor);
                var tile = PedestrianRegion.Tile.at(point);
                if (first != null && targets.size() > 1 && (cache.completed(geometry, tile) == null
                        || !geometry.knowsSupport(point) || !geometry.clearanceKnown(point)
                        || geometry.supportExcluded(point) || geometry.blocked(point))) {
                    targetCursor++;
                    work++;
                    continue;
                }
                observed.accept(tile, revision(tile));
                var lookup = cache.region(geometry, tile, budget - work, mayContinue); work += lookup.work();
                if (lookup.limited()) { finished = true; continue; }
                if (lookup.region() == null || work >= budget) break;
                work++;
                if (first == null) first = lookup.region();
                else {
                    var destination = lookup.region();
                    int component = destination.component(point);
                    if (component >= 0) goals.computeIfAbsent(new Node(destination.tile, component), ignored -> new ArrayList<>()).add(point);
                    targetCursor++;
                }
                continue;
            }
            work++;
            if (!initialized) {
                initialized = true;
                if (first.component(start) < 0 || goals.isEmpty()) { finished = true; continue; }
                var source = new Node(first.tile, first.component(start));
                distances.put(source, 0); queue.add(candidate(source, 0)); continue;
            }
            if (rewind != null) {
                var edge = previous.get(rewind);
                if (edge == null) { rewind = null; constructing = true; }
                else { reverse.add(edge); rewind = edge.from(); }
                continue;
            }
            if (constructing) {
                if (part == reverse.size()) { result = List.copyOf(route); finished = true; continue; }
                var edge = reverse.get(reverse.size() - 1 - part);
                if (portalIndex == edge.arc().cost()) { part++; portalIndex = 0; continue; }
                if (route.size() == HierarchicalPedestrianSearch.MAX_NODES
                        || route.size() >= PedestrianReuseBudget.portals(start, selected)) { finished = true; continue; }
                route.add(edge.itinerary().portals().get(edge.arc().fromIndex() + portalIndex++)); continue;
            }
            if (expanding == null) {
                if (queue.isEmpty() || distances.size() > HierarchicalPedestrianSearch.MAX_NODES) { finished = true; continue; }
                var candidate = queue.remove();
                if (distances.get(candidate.node()) != candidate.cost()) continue;
                var contacts = goals.get(candidate.node());
                if (contacts != null) {
                    var edge = previous.get(candidate.node());
                    var entry = edge == null ? start : edge.itinerary().portals().get(edge.arc().endIndex() - 1).entrance();
                    selected = contacts.stream().min(Comparator.comparingLong(entry::manhattanDistance)).orElseThrow();
                    rewind = candidate.node();
                    continue;
                }
                expanding = candidate; candidates = graphs.at(candidate.node()); graphIndex = arcIndex = 0; continue;
            }
            if (graphIndex == candidates.size()) { expanding = null; continue; }
            var graph = candidates.get(graphIndex); var arcs = graph.graph().get(expanding.node());
            if (arcs == null || Boolean.FALSE.equals(validity.get(graph))) { graphIndex++; arcIndex = 0; continue; }
            if (!validity.containsKey(graph)) {
                if (validation == null) validation = graph.dependencies().entrySet().iterator();
                if (validation.hasNext()) {
                    var entry = validation.next(); Object current = revision(entry.getKey()); observed.accept(entry.getKey(), current);
                    if (!Objects.equals(entry.getValue(), current)) { validity.put(graph, false); validation = null; }
                } else { validity.put(graph, true); validation = null; }
                continue;
            }
            if (arcIndex == arcs.size()) { graphIndex++; arcIndex = 0; continue; }
            var arc = arcs.get(arcIndex++); int cost = expanding.cost() + arc.cost();
            if (cost < distances.getOrDefault(arc.to(), Integer.MAX_VALUE)) {
                if (queue.size() >= HierarchicalPedestrianSearch.MAX_NODES
                        || !distances.containsKey(arc.to()) && distances.size() >= HierarchicalPedestrianSearch.MAX_NODES) {
                    finished = true; continue; // Exhausted hint budget is not evidence of no path.
                }
                distances.put(arc.to(), cost); previous.put(arc.to(), new Previous(expanding.node(), graph, arc));
                queue.add(candidate(arc.to(), cost));
            }
        }
        return work;
    }
    private Candidate candidate(Node node, int cost) {
        return new Candidate(node, cost, Math.toIntExact(Math.addExact(cost, goalTiles.distance(node.tile().x(), node.tile().z()))));
    }
    private Object revision(PedestrianRegion.Tile tile) { return geometry.regionalRevision().orElseThrow().at(tile.x(), tile.z()); }
    boolean finished() { return finished; }
    List<Portal> result() { return result; }
    SurfaceAnchor destination() { return selected; }
}
