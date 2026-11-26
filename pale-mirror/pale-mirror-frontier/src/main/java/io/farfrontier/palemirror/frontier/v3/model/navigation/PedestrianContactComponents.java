package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.FacilityFacing;
import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Incremental positive connectivity for eligible contacts with the same action
 * and immutable access scope, as decided by the caller. The first discovered
 * contact in each component represents it in the initial route selection. */
public final class PedestrianContactComponents {
    private final Map<SurfaceAnchor, Integer> indices = new LinkedHashMap<>();
    private final List<Integer> parents = new ArrayList<>();
    private int merged;

    /** The result can change after a later contact connects two components. */
    public boolean add(SurfaceAnchor contact, KnownPedestrianRouteKnowledge knowledge) {
        var existing = indices.get(contact);
        if (existing != null) return root(existing) == existing;
        int index = parents.size();
        indices.put(contact, index);
        parents.add(index);
        for (var direction : FacilityFacing.values()) {
            var neighbor = contact.offset(direction.x(), 0, direction.z());
            var adjacent = indices.get(neighbor);
            if (adjacent == null) continue;
            int a = root(index), b = root(adjacent);
            if (a == b || !knowledge.mutuallyAdjacentStations(contact, neighbor)) continue;
            parents.set(Math.max(a, b), Math.min(a, b));
            merged++;
        }
        return root(index) == index;
    }

    public int mergedCount() { return merged; }

    public List<SurfaceAnchor> representatives() {
        return indices.entrySet().stream().filter(entry -> root(entry.getValue()) == entry.getValue())
                .map(Map.Entry::getKey).toList();
    }

    private int root(int index) {
        int parent = parents.get(index);
        while (parent != index) {
            int grandparent = parents.get(parent);
            parents.set(index, grandparent);
            index = parent;
            parent = grandparent;
        }
        return index;
    }
}
