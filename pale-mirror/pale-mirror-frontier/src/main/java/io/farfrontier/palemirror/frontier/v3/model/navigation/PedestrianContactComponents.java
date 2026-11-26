package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.FacilityFacing;
import io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Positive connectivity between contacts of the same action and access scope. */
public final class PedestrianContactComponents {
    public record Component(SurfaceAnchor representative, List<SurfaceAnchor> contacts,
                            Map<SurfaceAnchor, SurfaceAnchor> towardsRepresentative) {
        public Component {
            contacts = List.copyOf(contacts);
            towardsRepresentative = Map.copyOf(towardsRepresentative);
        }

        public static Component single(SurfaceAnchor contact) {
            return new Component(contact, List.of(contact), Map.of());
        }

        /** Recheck the actual recorded edges against the current cargo scope. */
        public List<SurfaceAnchor> bridge(SurfaceAnchor from, KnownPedestrianRouteKnowledge knowledge) {
            var path = new ArrayList<SurfaceAnchor>();
            path.add(from);
            while (!from.equals(representative)) {
                var next = towardsRepresentative.get(from);
                if (next == null || !knowledge.mutuallyAdjacentStations(from, next)) return List.of();
                path.add(next);
                from = next;
            }
            return List.copyOf(path);
        }
    }

    private final Map<SurfaceAnchor, List<SurfaceAnchor>> edges = new LinkedHashMap<>();

    public void add(SurfaceAnchor contact, KnownPedestrianRouteKnowledge knowledge) {
        if (edges.containsKey(contact)) return;
        var neighbors = new ArrayList<SurfaceAnchor>();
        for (var direction : FacilityFacing.values()) {
            var neighbor = contact.offset(direction.x(), 0, direction.z());
            var adjacent = edges.get(neighbor);
            if (adjacent == null || !knowledge.mutuallyAdjacentStations(contact, neighbor)) continue;
            neighbors.add(neighbor);
            adjacent.add(contact);
        }
        edges.put(contact, neighbors);
    }

    public List<Component> components() {
        var parent = new LinkedHashMap<SurfaceAnchor, SurfaceAnchor>();
        var groups = new ArrayList<Component>();
        for (var point : edges.keySet()) {
            if (parent.containsKey(point)) continue;
            parent.put(point, point);
            var contacts = new ArrayList<SurfaceAnchor>();
            var links = new LinkedHashMap<SurfaceAnchor, SurfaceAnchor>();
            var pending = new ArrayDeque<SurfaceAnchor>();
            pending.add(point);
            while (!pending.isEmpty()) {
                var current = pending.removeFirst();
                contacts.add(current);
                for (var neighbor : edges.get(current)) {
                    if (parent.putIfAbsent(neighbor, current) != null) continue;
                    links.put(neighbor, current);
                    pending.add(neighbor);
                }
            }
            groups.add(new Component(point, contacts, links));
        }
        return List.copyOf(groups);
    }
}
