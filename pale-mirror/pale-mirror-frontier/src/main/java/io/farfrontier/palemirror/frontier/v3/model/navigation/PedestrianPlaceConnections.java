package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jgrapht.graph.DefaultDirectedWeightedGraph;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jgrapht.traverse.ClosestFirstIterator;

/** Rebuildable, directed connections between visited local places. A connection
 * is learned only from a collision-proved path, never from authored adjacency.
 * Neither an actor's departure exception nor custody belongs to this index. */
final class PedestrianPlaceConnections {
    private record Scope(Object places, Object geometry, Object baseline) { }
    private enum UnscopedPlaces { INSTANCE }
    private record Endpoints(SurfaceAnchor from, SurfaceAnchor to) { }
    private record Connection(PedestrianPathProof path, PedestrianGeometryRevision revision,
                              Set<PedestrianGeometryRevision.Region> regions) { }
    // Each scope retains at most 32768 compressed runs and 4096 connections. The
    // outer bound also limits obsolete permission/profile scopes after reloads.
    private static final Cache<Scope, PedestrianPlaceConnections> SCOPES =
            CacheBuilder.newBuilder().maximumSize(32).build();
    private static final java.util.concurrent.atomic.LongAdder HITS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder LEARNED = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder INVALID = new java.util.concurrent.atomic.LongAdder();
    private final LinkedHashMap<Endpoints, Connection> connections = new LinkedHashMap<>();
    private int runs;
    private volatile List<Connection> snapshot = List.of();

    static Map<String, Long> diagnostic() {
        return Map.of("placeConnectionHits", HITS.sum(), "placeConnectionsLearned", LEARNED.sum(),
                "placeConnectionProofMisses", INVALID.sum());
    }
    private static PedestrianPlaceConnections in(PedestrianRouteGeometry geometry) {
        var revision = source(geometry).sharedGeometry().regionalRevision();
        if (revision.isEmpty()) return null;
        var value = revision.orElseThrow();
        Object places = geometry instanceof PedestrianPlaceGeometry local ? local.places.connectionScope : UnscopedPlaces.INSTANCE;
        try { return SCOPES.get(new Scope(places, value.geometryScope(), value.baseline()), PedestrianPlaceConnections::new); }
        catch (java.util.concurrent.ExecutionException failure) { throw new IllegalStateException(failure.getCause()); }
    }
    static Search search(PedestrianRouteGeometry geometry, SurfaceAnchor from, List<SurfaceAnchor> targets,
            Consumer<SurfaceAnchor> observed) {
        var index = in(geometry);
        return index == null || index.snapshot.isEmpty() ? null : new Search(source(geometry), from, targets, observed, index.snapshot);
    }
    static void remember(PedestrianRouteGeometry geometry, List<SurfaceAnchor> path) {
        var ordinary = source(geometry); var shared = ordinary.sharedGeometry();
        // A fractional/departure-only first hop is private. Every subsequent
        // directed edge was validated against the ordinary shared geometry.
        int begin = shared == ordinary || path.size() > 1
                && shared.transitionKnowledge(path.getFirst(), path.get(1)).state() == PedestrianTransitionKnowledge.State.OPEN ? 0 : 1;
        if (path.size() - begin < 2) return;
        var index = in(geometry);
        if (index == null) return;
        // Split at direction changes and chunk boundaries, so paths learned
        // for different activities can join at actual supported places.
        int start = begin;
        int end = Math.min(path.size(), TimedKnownRoute.MAX_SURFACES);
        var revision = sharedRevision(shared);
        synchronized (index) {
            for (int at = begin + 1; at < end; at++) {
                boolean cut = at == end - 1;
                if (!cut) {
                    var a = path.get(at - 1); var b = path.get(at); var c = path.get(at + 1);
                    cut = b.x() - a.x() != c.x() - b.x() || b.y() - a.y() != c.y() - b.y()
                            || b.z() - a.z() != c.z() - b.z()
                            || !PedestrianRegion.Tile.at(a).equals(PedestrianRegion.Tile.at(b));
                }
                if (cut) { index.add(revision, path.subList(start, at + 1)); start = at; }
            }
            index.snapshot = List.copyOf(index.connections.values());
        }
    }

    private static PedestrianRouteGeometry source(PedestrianRouteGeometry geometry) {
        return geometry instanceof PedestrianPlaceGeometry local ? local.source() : geometry;
    }
    private void add(PedestrianGeometryRevision revision, List<SurfaceAnchor> path) {
        var proof = PedestrianPathProof.from(path);
        var key = new Endpoints(proof.origin(), proof.destination());
        var regions = new HashSet<PedestrianGeometryRevision.Region>();
        for (var surface : path) regions.add(PedestrianGeometryRevision.Region.at(surface.support()));
        var prior = connections.get(key);
        if (prior != null && revision.matches(prior.revision(), prior.regions())
                && prior.path().edges() <= proof.edges()) return;
        if (prior != null) runs -= prior.path().runs().size();
        var value = new Connection(proof, revision.restrictedTo(regions), Set.copyOf(regions));
        connections.put(key, value); runs += proof.runs().size();
        while (connections.size() > 4096 || runs > 32768) {
            var oldest = connections.entrySet().iterator(); var removed = oldest.next();
            runs -= removed.getValue().path().runs().size(); oldest.remove();
        }
        LEARNED.increment();
    }

    private static PedestrianGeometryRevision sharedRevision(PedestrianRouteGeometry geometry) {
        var revision = geometry.sharedGeometry().regionalRevision().orElseThrow();
        // Same rule as shared regional topology: query identity is not geometry.
        // Complete regional tokens still include every access restriction and
        // the profiled collision halo. A foreign permission is never inferred.
        return revision.inScope(revision.geometryScope());
    }

    /** Sliced metadata search. A miss falls back to ordinary certified discovery;
     * an incomplete learned network can never assert global NO_PATH. */
    static final class Search {
        private PedestrianRouteGeometry geometry;
        private PedestrianGeometryRevision revision;
        private final SurfaceAnchor from;
        private final Set<SurfaceAnchor> targets;
        private final Consumer<SurfaceAnchor> observed;
        private final Iterator<Connection> input;
        private final DefaultDirectedWeightedGraph<SurfaceAnchor, DefaultWeightedEdge> graph =
                new DefaultDirectedWeightedGraph<>(DefaultWeightedEdge.class);
        private final Map<DefaultWeightedEdge, Connection> evidence = new HashMap<>();
        private ClosestFirstIterator<SurfaceAnchor, DefaultWeightedEdge> cursor;
        private final ArrayList<DefaultWeightedEdge> reversed = new ArrayList<>();
        private SurfaceAnchor rewind;
        private PedestrianLocalSearch attachment;
        private io.farfrontier.palemirror.frontier.v3.model.WorldBounds attachmentBounds;
        private List<SurfaceAnchor> attachmentPath;
        /** Trodden legs know nothing about the ground between them. Close goals get one bounded look at it. */
        private static final int SHORTCUT_REACH = 32, SHORTCUT_MARGIN = 8;
        private PedestrianLocalSearch shortcut;
        private io.farfrontier.palemirror.frontier.v3.model.WorldBounds shortcutBounds;
        private List<SurfaceAnchor> trodden;
        private boolean shortened;
        private boolean attached;
        private boolean finished;
        private List<SurfaceAnchor> result;
        private PedestrianPathComposition.Finalization finalizing;
        private Iterator<DefaultWeightedEdge> finalValidation;
        private long work;
        private long retainedBytes;
        Search(PedestrianRouteGeometry geometry, SurfaceAnchor from, List<SurfaceAnchor> targets,
                Consumer<SurfaceAnchor> observed, List<Connection> input) {
            this.geometry = geometry; this.from = from; this.targets = Set.copyOf(targets); this.observed = observed;
            this.revision = sharedRevision(geometry); this.input = input.iterator();
        }
        long work() { return work; }
        long retainedBytes() { return retainedBytes + (finalizing == null ? 0 : finalizing.retainedBytes()); }
        void rebase(PedestrianRouteGeometry current) {
            geometry = current; revision = sharedRevision(current);
            // Selected certificates are checked again before publication. Do
            // not restart a yielded metadata scan or revive a completed miss.
            if (attachment != null) attachment.rebase(new BoundedPedestrianGeometry(current, attachmentBounds));
            if (shortcut != null) shortcut.rebase(new BoundedPedestrianGeometry(current, shortcutBounds));
        }
        void close() {
            if (attachment != null) attachment.close();
            if (shortcut != null) shortcut.close();
        }
        boolean finished() { return finished; }
        /** The result is newly proved ground, not a composition of learned legs. */
        boolean shortened() { return shortened; }
        List<SurfaceAnchor> result() { return result; }
        int advance(int budget, BooleanSupplier mayContinue) {
            return advance(budget, mayContinue, true);
        }
        int advance(int budget, BooleanSupplier mayContinue, boolean allowHeavy) {
            int spent = 0;
            while (!finished && spent < budget && mayContinue.getAsBoolean()) {
                if (shortcut != null) {
                    int cost = shortcut.advance(budget - spent, mayContinue); spent += cost; work += cost;
                    if (!shortcut.finished()) break;
                    var direct = shortcut.result(); shortcut.close(); shortcut = null;
                    if (direct != null && direct.size() < trodden.size()) { result = direct; shortened = true; }
                    // The ground may have changed while the shortcut was sought.
                    else if (reversed.stream().map(evidence::get).allMatch(leg -> leg == null || revision.matches(leg.revision(), leg.regions()))
                            && geometry.transitionKnowledge(from, trodden.get(1)).state() == PedestrianTransitionKnowledge.State.OPEN) accept(trodden);
                    finished = true; continue;
                }
                if (finalizing != null) {
                    int cost = finalizing.advance(budget - spent, mayContinue); spent += cost; work += cost;
                    if (!finalizing.finished()) break;
                    if (spent == budget || !mayContinue.getAsBoolean()) break;
                    spent++; work++;
                    if (finalValidation.hasNext()) {
                        var connection = evidence.get(finalValidation.next());
                        if (connection != null && !revision.matches(connection.revision(), connection.regions())) finished = true;
                        continue;
                    }
                    var route = finalizing.result(); finalizing = null;
                    // Erasure may change the first edge: a private departure
                    // exception must still be granted by this exact caller.
                    if (route.size() > 1 && geometry.transitionKnowledge(from, route.get(1)).state() == PedestrianTransitionKnowledge.State.OPEN) {
                        if (seekShortcut(route)) continue;
                        accept(route);
                    }
                    finished = true; continue;
                }
                if (!allowHeavy && retainedBytes > HierarchicalPedestrianSearch.LIGHT_TOPOLOGY_BYTES) break;
                spent++; work++;
                if (input.hasNext()) {
                    var connection = input.next();
                    if (!revision.matches(connection.revision(), connection.regions())) { INVALID.increment(); continue; }
                    // A query endpoint can be inside a previously learned run.
                    // Split this directed connection only at these exact points.
                    var path = connection.path().surfaces();
                    int start = 0;
                    for (int at = 1; at < path.size(); at++) {
                        var point = path.get(at);
                        if (at == path.size() - 1 || point.equals(from) || targets.contains(point)) {
                            add(connection, path.get(start), point); start = at;
                        }
                    }
                    continue;
                }
                if (cursor == null) {
                    if (!attached && !graph.containsVertex(from)) {
                        if (attachment == null) {
                            var nearby = graph.vertexSet().stream().filter(point -> !point.equals(from)
                                    && Math.abs((long) point.x() - from.x()) <= 8 && Math.abs((long) point.z() - from.z()) <= 8
                                    && Math.abs((long) point.y() - from.y()) <= 8).toList();
                            if (nearby.isEmpty()) { finished = true; continue; }
                            var bounds = geometry.bounds();
                            int x = Math.max(bounds.minX(), from.x() - 8), z = Math.max(bounds.minZ(), from.z() - 8);
                            attachmentBounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(x, z,
                                    Math.min(bounds.maxXExclusive(), from.x() + 9) - x,
                                    Math.min(bounds.maxZExclusive(), from.z() + 9) - z);
                            attachment = new PedestrianLocalSearch(new BoundedPedestrianGeometry(geometry, attachmentBounds), from,
                                    nearby, observed, false, 16_384);
                        }
                        if (spent == budget || !mayContinue.getAsBoolean()) break;
                        int cost = attachment.advance(budget - spent, mayContinue); spent += cost; work += cost;
                        if (!attachment.finished()) break;
                        attachmentPath = attachment.result(); attachment.close(); attachment = null; attached = true;
                        if (attachmentPath == null) { finished = true; continue; }
                        if (graph.addVertex(from)) retainedBytes += 224;
                        graph.removeAllEdges(new HashSet<>(graph.outgoingEdgesOf(from)));
                        var edge = graph.addEdge(from, attachmentPath.getLast());
                        retainedBytes += 160;
                        graph.setEdgeWeight(edge, attachmentPath.size() - 1);
                        continue;
                    }
                    if (!graph.containsVertex(from)) { finished = true; continue; }
                    cursor = new ClosestFirstIterator<>(graph, from); cursor.setCrossComponentTraversal(false);
                }
                if (rewind != null) {
                    if (rewind.equals(from)) { finish(); continue; }
                    var edge = cursor.getSpanningTreeEdge(rewind);
                    if (edge == null) { finished = true; continue; }
                    reversed.add(edge); rewind = graph.getEdgeSource(edge); continue;
                }
                if (!cursor.hasNext()) { finished = true; continue; }
                var place = cursor.next();
                if (targets.contains(place)) rewind = place;
            }
            return spent;
        }
        private void accept(List<SurfaceAnchor> route) { result = route; HITS.increment(); }
        private boolean seekShortcut(List<SurfaceAnchor> route) {
            long direct = targets.stream().mapToLong(from::manhattanDistance).min().orElseThrow();
            if (direct > SHORTCUT_REACH || route.size() - 1 <= direct + Math.max(4, direct / 2)) return false;
            var near = targets.stream().filter(goal -> from.manhattanDistance(goal) <= SHORTCUT_REACH).toList();
            int minX = from.x(), minZ = from.z(), maxX = minX, maxZ = minZ;
            for (var goal : near) {
                minX = Math.min(minX, goal.x()); maxX = Math.max(maxX, goal.x());
                minZ = Math.min(minZ, goal.z()); maxZ = Math.max(maxZ, goal.z());
            }
            var bounds = geometry.bounds();
            minX = Math.max(bounds.minX(), minX - SHORTCUT_MARGIN); minZ = Math.max(bounds.minZ(), minZ - SHORTCUT_MARGIN);
            maxX = Math.min(bounds.maxXExclusive() - 1, maxX + SHORTCUT_MARGIN); maxZ = Math.min(bounds.maxZExclusive() - 1, maxZ + SHORTCUT_MARGIN);
            shortcutBounds = new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(minX, minZ, maxX - minX + 1, maxZ - minZ + 1);
            shortcut = new PedestrianLocalSearch(new BoundedPedestrianGeometry(geometry, shortcutBounds), from, near, observed, false, 16_384);
            trodden = route;
            return true;
        }
        private void add(Connection connection, SurfaceAnchor a, SurfaceAnchor b) {
            if (a.equals(b)) return;
            if (graph.addVertex(a)) retainedBytes += 224;
            if (graph.addVertex(b)) retainedBytes += 224;
            var edge = graph.getEdge(a, b);
            if (edge == null) { edge = graph.addEdge(a, b); retainedBytes += 160; }
            graph.setEdgeWeight(edge, Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z())); evidence.put(edge, connection);
        }
        private void finish() {
            var parts = new ArrayList<PedestrianPathProof>(); parts.add(new PedestrianPathProof(from, List.of()));
            for (int i = reversed.size() - 1; i >= 0; i--) {
                var edge = reversed.get(i); var connection = evidence.get(edge);
                if (connection == null) { parts.add(PedestrianPathProof.from(attachmentPath)); continue; }
                if (!revision.matches(connection.revision(), connection.regions())) { finished = true; return; }
                var path = connection.path().surfaces(); int start = -1;
                for (int at = 0; at < path.size(); at++) {
                    var point = path.get(at);
                    if (start < 0) { if (point.equals(graph.getEdgeSource(edge))) start = at; continue; }
                    if (point.equals(graph.getEdgeTarget(edge))) { parts.add(PedestrianPathProof.from(path.subList(start, at + 1))); break; }
                }
                for (var region : connection.regions()) observed.accept(SurfaceAnchor.at(region.x() * 16, 0, region.z() * 16));
            }
            finalizing = new PedestrianPathComposition.Finalization(PedestrianPathProof.joined(parts).surfaces());
            finalValidation = reversed.iterator();
        }
    }
}
