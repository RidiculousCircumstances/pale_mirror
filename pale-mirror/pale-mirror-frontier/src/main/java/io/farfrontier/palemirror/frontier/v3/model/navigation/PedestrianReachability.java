package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;

/** Shared directed closure index over the existing regional graph. A closed
 * forward set cannot be left; a closed reverse set cannot be entered. Neither
 * membership in different sets nor a partially explored frontier proves failure.
 * Positive witnesses remain in the shared itinerary cache. */
final class PedestrianReachability {
    record Node(PedestrianRegion.Tile tile, int component) { }
    record Closure(Set<Node> members, boolean reverse, PedestrianRegionDependencies dependencies) { }
    private static final int MAX_PROOFS = 64, MAX_MEMBERS = 65_536, MAX_FACTS = 65_536;
    private final ArrayDeque<Closure> proofs = new ArrayDeque<>();
    private long hits;
    private int members, facts;

    synchronized void remember(Set<Node> reached, boolean reverse, PedestrianRegionDependencies dependencies) {
        if (reached.isEmpty() || reached.size() > MAX_MEMBERS || dependencies.revisions().size() > MAX_FACTS) return;
        var proof = new Closure(Set.copyOf(reached), reverse, dependencies);
        while (!proofs.isEmpty() && (proofs.size() >= MAX_PROOFS
                || members + reached.size() > MAX_MEMBERS || facts + dependencies.revisions().size() > MAX_FACTS)) removeFirst();
        proofs.addLast(proof); members += proof.members().size(); facts += dependencies.revisions().size();
    }
    synchronized Optional<Closure> blocking(PedestrianRouteGeometry geometry, Node start, Set<Node> targets) {
        if (targets.isEmpty()) return Optional.empty();
        for (var proof : proofs) {
            boolean blocks = proof.reverse() ? !proof.members().contains(start) && proof.members().containsAll(targets)
                    : proof.members().contains(start) && Collections.disjoint(proof.members(), targets);
            // The same regional cache already shares profile/access images by
            // geometryScope + exact local tokens, across independent task scopes.
            var current = geometry.regionalRevision();
            var dependency = proof.dependencies();
            if (blocks && dependency.bounds().equals(geometry.bounds()) && current.isPresent()
                    && dependency.geometryScope().equals(current.orElseThrow().geometryScope())
                    && ((PedestrianRegionFacts) dependency.revisions()).matches(current.orElseThrow())) {
                hits++; return Optional.of(proof);
            }
        }
        return Optional.empty();
    }
    synchronized void forget(Object geometryScope) {
        var iterator = proofs.iterator();
        while (iterator.hasNext()) {
            var proof = iterator.next();
            if (proof.dependencies().geometryScope().equals(geometryScope)) {
                members -= proof.members().size(); facts -= proof.dependencies().revisions().size(); iterator.remove();
            }
        }
    }
    private void removeFirst() {
        var proof = proofs.removeFirst(); members -= proof.members().size(); facts -= proof.dependencies().revisions().size();
    }
    synchronized void clear() { proofs.clear(); members = facts = 0; hits = 0; }
    synchronized Map<String, Long> diagnostic() {
        return Map.of("reachabilityProofs", (long) proofs.size(), "reachabilityMembers", (long) members,
                "reachabilityFacts", (long) facts, "reachabilityHits", hits);
    }
}
