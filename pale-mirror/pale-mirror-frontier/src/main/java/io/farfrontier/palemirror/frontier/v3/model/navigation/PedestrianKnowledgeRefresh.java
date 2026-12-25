package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Worker-owned validation of a suspended graph against newly observed terrain.
 * Opaque revision changes grant no permission: every old vertex and directed
 * edge of a rebuilt image must survive, including component identity and cost.
 * Changed or ambiguous components require pruning their dependent witnesses;
 * shared images stay warm and unchanged rooted paths remain reusable. */
final class PedestrianKnowledgeRefresh {
    final PedestrianRouteGeometry next;
    final Set<PedestrianRegion.Tile> affected = new HashSet<>();
    final Map<PedestrianRegion.Tile, PedestrianRegion> replacements = new HashMap<>();
    private final PedestrianRouteGeometry before;
    private final PedestrianRegionCache cache;
    private final Map<PedestrianRegion.Tile, PedestrianRegion> regions;
    private final Iterator<Map.Entry<PedestrianRegion.Tile, Object>> facts;
    private final boolean compact;
    private PedestrianRegion.Tile tile;
    private PedestrianRegion old, updated;
    private int vertex, edge;
    private int addedSurfaces;
    private long addedBytes;
    private boolean finished, refused;

    PedestrianKnowledgeRefresh(PedestrianRouteGeometry before, PedestrianRouteGeometry next,
            PedestrianRegionCache cache, Map<PedestrianRegion.Tile, PedestrianRegion> regions,
            Map<PedestrianRegion.Tile, Object> dependencies, boolean compact) {
        this.before = before; this.next = next; this.cache = cache;
        this.regions = regions; this.compact = compact; facts = dependencies.entrySet().iterator();
    }
    boolean finished() { return finished; }
    boolean refused() { return refused; }
    int addedSurfaces() { return addedSurfaces; }
    long addedBytes() { return addedBytes; }
    int advance(int budget, BooleanSupplier mayContinue) {
        int spent = 0;
        while (spent < budget && !finished && mayContinue.getAsBoolean()) {
            if (tile == null) {
                spent++;
                if (!facts.hasNext()) { finished = true; continue; }
                var fact = facts.next(); var at = fact.getKey();
                if (Objects.equals(fact.getValue(), next.regionalRevision().orElseThrow().at(at.x(), at.z()))) continue;
                for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                    affected.add(new PedestrianRegion.Tile(at.x() + x, at.z() + z));
                old = regions.get(at);
                if (old == null || refused) continue;
                tile = at; updated = null; vertex = edge = 0;
            } else if (updated == null) {
                var lookup = compact ? cache.topology(next, tile, budget - spent, mayContinue)
                        : cache.region(next, tile, budget - spent, mayContinue);
                spent += lookup.work();
                if (lookup.limited()) { refuse(); continue; }
                updated = lookup.region();
                if (updated == null) break;
            } else {
                spent++;
                if (vertex == old.size()) {
                    replacements.put(tile, updated);
                    addedSurfaces += updated.size() - old.size();
                    if (compact) addedBytes += updated.routingSummaryBytes() - old.routingSummaryBytes();
                    tile = null; continue;
                }
                var from = old.surface(vertex); int nextFrom = updated.topologyIndex(from);
                if (nextFrom < 0 || old.componentAt(vertex) != updated.componentAt(nextFrom)
                        || before.traversalPenalty(from) != next.traversalPenalty(from)) { refuse(); continue; }
                var outgoing = old.outgoing(vertex);
                if (edge == outgoing.size()) { vertex++; edge = 0; continue; }
                int target = outgoing.get(edge++), nextTarget = updated.topologyIndex(old.surface(target));
                if (nextTarget < 0 || !updated.outgoing(nextFrom).contains(nextTarget)
                        || old.cost(vertex, target) != updated.cost(nextFrom, nextTarget)) refuse();
            }
        }
        return spent;
    }
    private void refuse() { refused = true; tile = null; }
}
