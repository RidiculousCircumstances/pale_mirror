package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.jgrapht.graph.DefaultDirectedWeightedGraph;
import org.jgrapht.graph.DefaultWeightedEdge;

/** Shared authored streets/rooms, not collision knowledge or permission to walk.
 * Compilation consumes the caller's normal preparation grant, one declaration
 * or adjacency per unit. No terrain region is compiled to construct this graph. */
final class PedestrianPlaceNetwork {
    final Object connectionScope;
    static final int MAX_SUPPORTS = 32_768;
    private static final Cache<Settlement, PedestrianPlaceNetwork> READY = CacheBuilder.newBuilder().weakKeys()
            .maximumWeight(64L << 20).weigher((Settlement key, PedestrianPlaceNetwork value) -> value.weight()).build();
    private static final Cache<Settlement, PedestrianPlaceNetwork> BUILDING = CacheBuilder.newBuilder().weakKeys().weakValues().build();
    static PedestrianPlaceNetwork of(Settlement settlement) {
        var ready = READY.getIfPresent(settlement);
        if (ready != null) return ready;
        try { return BUILDING.get(settlement, () -> {
            var published = READY.getIfPresent(settlement);
            return published != null ? published : new PedestrianPlaceNetwork(settlement);
        }); }
        catch (java.util.concurrent.ExecutionException failure) { throw new IllegalStateException(failure.getCause()); }
    }
    private final SharedPreparationLease lease = new SharedPreparationLease();
    final DefaultDirectedWeightedGraph<SurfaceAnchor, DefaultWeightedEdge> graph = new DefaultDirectedWeightedGraph<>(DefaultWeightedEdge.class);
    private final Map<TerrainColumn, List<SurfaceAnchor>> columns = new HashMap<>();
    private final ArrayList<SurfaceAnchor> supports = new ArrayList<>();
    private Settlement source;
    private Iterator<BlockPosition> paving;
    private int structureIndex, stage, adjacencyIndex, direction, level;
    private BuildingPlacement placement;
    private Iterator<Map.Entry<BlockPosition, BuildingDefinition.Block>> blocks;
    private Iterator<BuildingDefinition.Workplace> workplaces;
    private Iterator<BuildingDefinition.Passage> passages;
    private Iterator<BlockPosition> passage;
    private volatile boolean ready, limited;
    private PedestrianPlaceNetwork(Settlement settlement) {
        connectionScope = settlement.id();
        source = settlement; paving = settlement.layout().paving().iterator();
    }
    /** Fixture constructor follows the same sliced graph compilation. */
    PedestrianPlaceNetwork(Collection<SurfaceAnchor> declared) {
        connectionScope = new Object();
        for (var support : declared) add(support);
        stage = 2;
    }
    boolean ready() { return ready; }
    boolean limited() { return limited; }
    int size() { return supports.size(); }
    int weight() { return Math.max(1, Math.toIntExact(Math.min(Integer.MAX_VALUE, 256L * supports.size() + 80L * graph.edgeSet().size()))); }
    List<SurfaceAnchor> at(int x, int z) { return columns.getOrDefault(new TerrainColumn(x, z), List.of()); }
    private void add(SurfaceAnchor support) {
        if (graph.containsVertex(support)) return;
        if (supports.size() == MAX_SUPPORTS) { limited = true; return; }
        graph.addVertex(support); supports.add(support);
        // Declarations arrive from unordered sets. Levels of one column decide the edge order
        // and thereby which equal corridor wins, so keep them independent of the process.
        var column = columns.computeIfAbsent(new TerrainColumn(support.x(), support.z()), ignored -> new ArrayList<>(2));
        int at = column.size();
        while (at > 0 && column.get(at - 1).y() > support.y()) at--;
        column.add(at, support);
    }
    int advance(int budget, BooleanSupplier mayContinue, boolean allowHeavy) {
        if (ready || limited) return 0;
        if (!lease.tryAcquire()) throw lease.pending();
        int spent = 0;
        try {
            while (spent < budget && !ready && !limited && mayContinue.getAsBoolean()) {
                if (!allowHeavy && size() > 4_096) break;
                spent++;
                if (stage == 0) {
                    if (paving.hasNext()) { add(new SurfaceAnchor(paving.next())); continue; }
                    paving = null; stage = 1;
                } else if (stage == 1) {
                    if (blocks != null && blocks.hasNext()) {
                        var entry = blocks.next();
                        switch (entry.getValue().part()) {
                            case FOUNDATION, PUBLIC_ACCESS_SURFACE, WORKSHOP_INPUT_STATION, WORKSHOP_PROCESS_STATION -> add(placement.support(entry.getKey()));
                            default -> { }
                        }
                        continue;
                    }
                    if (workplaces != null && workplaces.hasNext()) {
                        var workplace = workplaces.next();
                        add(placement.support(workplace.input())); add(placement.support(workplace.worker())); add(placement.support(workplace.socket()));
                        continue;
                    }
                    if (passage != null && passage.hasNext()) { add(placement.support(passage.next())); continue; }
                    if (passages != null && passages.hasNext()) { passage = passages.next().supports().iterator(); continue; }
                    if (structureIndex == source.structures().size()) {
                        stage = 2; blocks = null; workplaces = null; passages = null; passage = null; placement = null;
                        continue;
                    }
                    var structure = source.structures().get(structureIndex++);
                    var definition = structure.definition(); placement = structure.placement();
                    blocks = definition.blocks().entrySet().iterator(); workplaces = definition.workplaces().values().iterator();
                    passages = definition.passages().values().iterator();
                } else {
                    if (adjacencyIndex == supports.size()) {
                        // Publication through volatile ready happens after all graph mutations.
                        var completed = source; source = null; ready = true;
                        if (completed != null) { READY.put(completed, this); BUILDING.invalidate(completed); }
                        continue;
                    }
                    var from = supports.get(adjacencyIndex);
                    int x = from.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
                    int z = from.z() + (direction == 1 ? 1 : direction == 3 ? -1 : 0);
                    var neighbours = at(x, z);
                    if (level < neighbours.size()) {
                        var to = neighbours.get(level++);
                        if (Math.abs((long) from.y() - to.y()) <= 2) {
                            if (graph.edgeSet().size() == 262_144) { limited = true; continue; }
                            graph.addEdge(from, to);
                        }
                    } else {
                        level = 0;
                        if (++direction == 4) { direction = 0; adjacencyIndex++; }
                    }
                }
            }
            return spent;
        } finally { lease.release(); }
    }
}
