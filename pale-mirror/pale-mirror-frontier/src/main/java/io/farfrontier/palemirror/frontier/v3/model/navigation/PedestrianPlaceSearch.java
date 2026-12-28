package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jgrapht.Graph;
import org.jgrapht.graph.*;
import org.jgrapht.traverse.ClosestFirstIterator;

/** Resumable candidate-corridor search. Only the selected witness reads actual
 * collision geometry. Failure of this scoped graph is never global NO_PATH. */
final class PedestrianPlaceSearch {
    private static final java.util.concurrent.atomic.LongAdder QUICK = new java.util.concurrent.atomic.LongAdder();
    static void quickPath() { QUICK.increment(); }
    private static final java.util.concurrent.atomic.LongAdder REQUESTS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder BOUNDED = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder EXACT = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder CORRIDORS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder REPAIRED = new java.util.concurrent.atomic.LongAdder();
    static Map<String, Long> diagnostic() {
        return Map.of("placeQuickPaths", QUICK.sum(), "placeRequests", REQUESTS.sum(), "placeBoundedRefinements", BOUNDED.sum(),
                "placeExactRefinements", EXACT.sum(), "placeCorridorsReady", CORRIDORS.sum(), "placeRepairsReady", REPAIRED.sum());
    }
    static void exactRefinement() { EXACT.increment(); }
    private static final int ATTACH_RADIUS = 16, REPAIR_RADIUS = 8;
    private static final long MAX_WORK = 2_000_000;
    private PedestrianPlaceGeometry geometry;
    private final PedestrianPlaceNetwork places;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private final PedestrianRouteExtent extent;
    private final Consumer<SurfaceAnchor> observed;
    private final DefaultDirectedWeightedGraph<SurfaceAnchor, DefaultWeightedEdge> attachments = new DefaultDirectedWeightedGraph<>(DefaultWeightedEdge.class);
    private final Map<DefaultWeightedEdge, List<SurfaceAnchor>> attachmentPaths = new HashMap<>();
    private final Set<SurfaceAnchor> goals = new HashSet<>(), refused = new HashSet<>();
    private final Set<DefaultWeightedEdge> excluded = new HashSet<>();
    private final Set<BlockPosition> missing = new LinkedHashSet<>();
    private ClosestFirstIterator<SurfaceAnchor, DefaultWeightedEdge> search;
    private Graph<SurfaceAnchor, DefaultWeightedEdge> graph;
    private final ArrayList<DefaultWeightedEdge> reversed = new ArrayList<>();
    private final ArrayList<SurfaceAnchor> witness = new ArrayList<>();
    private SurfaceAnchor rewind, selectedTarget;
    private int endpoint = -1, scanX, scanZ, candidateEdge, edgePoint;
    private final ArrayList<SurfaceAnchor> nearby = new ArrayList<>();
    private PedestrianLocalSearch probe;
    private final boolean nativeEdges;
    private NativePedestrianLocalSearch nativeWitness;
    private record WitnessCursor(int edge, int point) { }
    private final ArrayList<SurfaceAnchor> nativeCandidate = new ArrayList<>();
    private final ArrayList<WitnessCursor> nativeCursors = new ArrayList<>();
    private int nativeFutureEdge, nativeFuturePoint;
    private boolean attachmentScan, repair, reconstructing, validating, fallback, fallbackTried;
    private long work;
    private PedestrianRouteResult terminal;
    private PedestrianPathComposition.Finalization finalizing;
    private long turnLimit;
    private BooleanSupplier turnContinue;
    PedestrianPlaceSearch(PedestrianPlaceGeometry geometry, SurfaceAnchor start, List<SurfaceAnchor> targets,
            PedestrianRouteExtent extent, Consumer<SurfaceAnchor> observed) {
        REQUESTS.increment();
        this.geometry = geometry; places = geometry.places; this.start = start; this.targets = targets;
        this.extent = extent; this.observed = observed;
        nativeEdges = "rust".equals(System.getProperty("pale_mirror.navigation.backend", "java"))
                && geometry.nativeInput().filter(input -> input.profile().isPresent()).isPresent();
    }
    void rebase(PedestrianPlaceGeometry current) {
        geometry = current;
        if (nativeWitness != null) nativeWitness.rebase(current);
        if (fallback) probe.rebase(new BoundedPedestrianGeometry(current, fallbackBounds));
        else if (probe != null) probe.rebase(localGeometry(repair ? witness.getLast() : endpointSurface(), repair ? REPAIR_RADIUS : ATTACH_RADIUS));
    }
    int nodes() { return places.size(); }
    String phase() { return finalizing != null ? "PLACE_ROUTE_NORMALIZATION" : !places.ready() ? "PLACE_DECLARATIONS" : probe != null ? "PLACE_LOCAL_PROBE"
            : attachmentScan ? "PLACE_ATTACHMENT" : validating ? "PLACE_WITNESS" : "PLACE_GRAPH"; }
    long work() { return work; }
    boolean needsHeavy() { return places.size() > 4_096 || fallback; }
    long retainedBytes() { return 192L * (places.ready() ? places.size() : 0) + 128L * attachments.edgeSet().size()
            + (finalizing == null ? 0 : finalizing.retainedBytes()); }
    private SurfaceAnchor endpointSurface() { return endpoint < 0 ? start : targets.get(endpoint); }
    private PedestrianRouteGeometry localGeometry(SurfaceAnchor centre, int radius) {
        var bounds = geometry.bounds();
        int x = Math.max(bounds.minX(), centre.x() - radius), z = Math.max(bounds.minZ(), centre.z() - radius);
        int maxX = Math.min(bounds.maxXExclusive(), centre.x() + radius + 1), maxZ = Math.min(bounds.maxZExclusive(), centre.z() + radius + 1);
        return new BoundedPedestrianGeometry(geometry, new WorldBounds(x, z, maxX - x, maxZ - z));
    }
    PedestrianRouteResult advance(int budget, BooleanSupplier mayContinue, boolean allowHeavy) {
        long limit = work + budget; turnLimit = limit; turnContinue = mayContinue;
        while (terminal == null && work < limit && mayContinue.getAsBoolean()) {
            if (finalizing != null) {
                work += finalizing.advance(Math.toIntExact(limit - work), mayContinue);
                if (!finalizing.finished()) break;
                if (finalizing.result().size() == 1 && !targets.contains(finalizing.result().getFirst())) {
                    witness.clear(); witness.addAll(finalizing.result()); finalizing = null;
                    continue; // More of the retained candidate must prove real progress.
                }
                return publishFound(finalizing.result());
            }
            if (work >= MAX_WORK) return finish(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, "LOCAL_PLACE_WORK_LIMIT");
            if (!places.ready()) {
                work += places.advance(Math.toIntExact(limit - work), mayContinue, allowHeavy);
                if (places.limited()) return finish(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, "LOCAL_PLACE_DECLARATION_LIMIT");
                if (!places.ready() || work >= limit || !mayContinue.getAsBoolean()) break;
            }
            if (needsHeavy() && !allowHeavy)
                return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), work, 0, "PLANNING_HEAVY_CAPACITY");
            work++;
            if (fallback) {
                work += probe.advance(Math.toIntExact(limit - work), mayContinue);
                if (!probe.finished()) break;
                if (probe.result() != null) {
                    witness.clear(); witness.addAll(probe.result()); selectedTarget = witness.getLast(); return found();
                }
                rememberMissing(probe.missingGeometry());
                boolean scopeReached = probe.reached().stream().anyMatch(point ->
                        point.x() == fallbackBounds.minX() || point.z() == fallbackBounds.minZ()
                        || point.x() == fallbackBounds.maxXExclusive() - 1 || point.z() == fallbackBounds.maxZExclusive() - 1);
                if (probe.disconnected() && !scopeReached) {
                    // This probe only follows dry surfaces. A closed walking
                    // component cannot disprove an allowed water connection.
                    // Let the common hierarchy refine it with the same profile.
                    boolean swimming = geometry.nativeInput().flatMap(PedestrianGeometryExport::profile)
                            .filter(profile -> profile.capabilities().contains(TraversalCapability.SWIMMING)).isPresent();
                    return finish(swimming ? PedestrianRouteResult.Status.FORECAST_EXHAUSTED : PedestrianRouteResult.Status.NO_PATH,
                            swimming ? "LOCAL_PLACE_REQUIRES_MULTIMODAL_REFINEMENT" : "KNOWN_CLOSED_LOCAL_PLACE_COMPONENT");
                }
                // An unknown side branch cannot make a scoped failure a global
                // knowledge wait. The route may leave this advisory rectangle and
                // return through entirely known terrain. Refine outside it first.
                if (scopeReached || !probe.knowledgeBlocked())
                    return finish(PedestrianRouteResult.Status.FORECAST_EXHAUSTED,
                            scopeReached ? "LOCAL_PLACE_SCOPE_BOUNDARY_REACHED" : "LOCAL_PLACE_PROBE_LIMIT");
                return unavailable("LOCAL_PLACE_EXACT_SCOPE_EXHAUSTED");
            }
            if (endpoint < targets.size()) {
                // Destination attachments cannot repair a missing departure
                // attachment. Start the exact local query immediately instead
                // of probing every alternative around an unusable hint graph.
                if (endpoint == 0 && !graphContainsStart()) { beginFallback(); continue; }
                if (!advanceAttachment(Math.toIntExact(limit - work), mayContinue)) break;
                continue;
            }
            if (goals.isEmpty() || !graphContainsStart()) { beginFallback(); continue; }
            if (probe != null) {
                work += probe.advance(Math.toIntExact(limit - work), mayContinue);
                if (!probe.finished()) break;
                var path = probe.result(); var absent = probe.missingGeometry();
                probe.close(); probe = null; repair = false;
                if (path != null) {
                    witness.addAll(path.subList(1, path.size()));
                    // Rejoin the selected corridor after the repaired span.
                    candidateEdge += Math.min(REPAIR_RADIUS, reversed.size() - candidateEdge);
                    edgePoint = 0;
                    if (!extent.estimateOnly() && witness.size() >= extent.maximumSurfaces()) return found();
                } else {
                    rememberMissing(absent);
                    var edge = reversed.get(reversed.size() - 1 - candidateEdge);
                    excluded.add(edge); restart();
                }
                continue;
            }
            if (search == null) {
                graph = new AsGraphUnion<>(places.graph, attachments);
                // The filtered view streams every neighbour set. A first attempt has refused nothing yet, and every later
                // refusal restarts the search, so the plain graph gives the same neighbours in the same order.
                var allowed = refused.isEmpty() && excluded.isEmpty() ? graph
                        : new MaskSubgraph<>(graph, refused::contains, excluded::contains);
                search = new ClosestFirstIterator<>(allowed, start); search.setCrossComponentTraversal(false);
            }
            if (reconstructing) {
                if (rewind.equals(start)) {
                    reconstructing = false; validating = true; witness.clear(); witness.add(start); candidateEdge = edgePoint = 0;
                    observed.accept(start); continue;
                }
                var edge = search.getSpanningTreeEdge(rewind);
                if (edge == null) return finish(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, "LOCAL_PLACE_INCOMPLETE_CANDIDATE");
                reversed.add(edge); rewind = graph.getEdgeSource(edge);
                if (reversed.size() >= TimedKnownRoute.MAX_SURFACES) return finish(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, "LOCAL_PLACE_CORRIDOR_LIMIT");
                continue;
            }
            if (validating) {
                if (nativeEdges) {
                    if (!advanceNativeWitness(limit, mayContinue)) break;
                    continue;
                }
                if (candidateEdge == reversed.size()) return found();
                var edge = reversed.get(reversed.size() - 1 - candidateEdge);
                var path = attachmentPaths.get(edge);
                var to = path == null ? graph.getEdgeTarget(edge) : path.get(edgePoint + 1);
                var from = witness.getLast(); observed.accept(from); observed.accept(to);
                var fact = geometry.transitionKnowledge(from, to);
                if (fact.state() == PedestrianTransitionKnowledge.State.OPEN) {
                    witness.add(to);
                    if (path == null || ++edgePoint == path.size() - 1) { candidateEdge++; edgePoint = 0; }
                    if (!extent.estimateOnly() && witness.size() == extent.maximumSurfaces()) return found();
                } else {
                    rememberMissing(fact.missing());
                    refuseSelectedEdge(from, to);
                }
                continue;
            }
            if (!search.hasNext()) { beginFallback(); continue; }
            var node = search.next();
            if (goals.contains(node)) { selectedTarget = node; rewind = node; reconstructing = true; reversed.clear(); }
        }
        return terminal != null ? terminal : new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), work, 0, needsHeavy() && !allowHeavy ? "PLANNING_HEAVY_CAPACITY" : phase());
    }
    /** Gather only the selected candidate, then validate its raw body geometry
     * in one retained native cursor. The authored JGraphT graph remains a hint. */
    private boolean advanceNativeWitness(long limit, BooleanSupplier mayContinue) {
        if (nativeWitness == null) {
            if (candidateEdge == reversed.size()) { found(); return true; }
            if (nativeCandidate.isEmpty()) {
                nativeCandidate.add(witness.getLast()); nativeCursors.add(new WitnessCursor(candidateEdge, edgePoint));
                nativeFutureEdge = candidateEdge; nativeFuturePoint = edgePoint;
            }
            if (nativeFutureEdge < reversed.size()) {
                var edge = reversed.get(reversed.size() - 1 - nativeFutureEdge);
                var path = attachmentPaths.get(edge);
                nativeCandidate.add(path == null ? graph.getEdgeTarget(edge) : path.get(nativeFuturePoint + 1));
                if (path == null || ++nativeFuturePoint == path.size() - 1) { nativeFutureEdge++; nativeFuturePoint = 0; }
                nativeCursors.add(new WitnessCursor(nativeFutureEdge, nativeFuturePoint));
            }
            int batch = extent.estimateOnly() ? 65 : Math.min(65, Math.max(2, extent.maximumSurfaces() - witness.size() + 1));
            if (nativeFutureEdge < reversed.size() && nativeCandidate.size() < batch) return true;
            nativeWitness = NativePedestrianLocalSearch.witness(geometry.nativeInput().orElseThrow(), nativeCandidate, observed);
        }
        work += nativeWitness.advance(Math.toIntExact(limit - work), mayContinue);
        if (!nativeWitness.finished()) return false;
        var proved = nativeWitness.result();
        if (proved == null || proved.isEmpty()) throw new IllegalStateException("native witness lacks its retained origin");
        int edges = proved.size() - 1;
        var cursor = nativeCursors.get(edges);
        candidateEdge = cursor.edge(); edgePoint = cursor.point();
        witness.addAll(proved.subList(1, proved.size()));
        boolean refusedEdge = nativeWitness.refused();
        var next = refusedEdge ? nativeCandidate.get(edges + 1) : null;
        rememberMissing(nativeWitness.missingGeometry());
        nativeWitness.close(); nativeWitness = null; nativeCandidate.clear(); nativeCursors.clear();
        if (refusedEdge) refuseSelectedEdge(witness.getLast(), next);
        else if (!extent.estimateOnly() && witness.size() >= extent.maximumSurfaces()) found();
        return true;
    }
    private void refuseSelectedEdge(SurfaceAnchor from, SurfaceAnchor to) {
        var edge = reversed.get(reversed.size() - 1 - candidateEdge);
        // A bounded local repair can leave the authored centreline,
        // but still has to prove each actual directed/body edge.
        int ahead = Math.min(REPAIR_RADIUS, reversed.size() - candidateEdge);
        var rejoinEdge = reversed.get(reversed.size() - candidateEdge - ahead);
        var rejoin = graph.getEdgeTarget(rejoinEdge);
        if (edgePoint == 0 && from.manhattanDistance(rejoin) <= REPAIR_RADIUS) {
            repair = true;
            probe = new PedestrianLocalSearch(localGeometry(from, REPAIR_RADIUS), from, rejoin, observed, false, 16_384);
        } else {
            excluded.add(edge);
            if (geometry.clearanceKnown(to) && geometry.blocked(to)) refused.add(to);
            restart();
        }
    }
    private boolean graphContainsStart() { return places.graph.containsVertex(start) || attachments.containsVertex(start); }
    private boolean advanceAttachment(int budget, BooleanSupplier mayContinue) {
        var point = endpointSurface();
        if (!attachmentScan && probe == null) {
            if (places.graph.containsVertex(point)) {
                if (endpoint >= 0) goals.add(point);
                endpoint++; return true;
            }
            scanX = scanZ = -ATTACH_RADIUS; nearby.clear(); attachmentScan = true;
        }
        if (attachmentScan) {
            for (var candidate : places.at(point.x() + scanX, point.z() + scanZ))
                if (Math.abs((long) candidate.y() - point.y()) <= ATTACH_RADIUS) nearby.add(candidate);
            if (++scanX > ATTACH_RADIUS) { scanX = -ATTACH_RADIUS; scanZ++; }
            if (scanZ <= ATTACH_RADIUS) return true;
            attachmentScan = false;
            if (nearby.isEmpty()) { endpoint++; return true; }
            probe = new PedestrianLocalSearch(localGeometry(point, ATTACH_RADIUS), point, nearby, observed, endpoint >= 0, 65_536);
        }
        work += probe.advance(budget, mayContinue);
        if (!probe.finished()) return false;
        if (probe.result() != null) {
            var path = probe.result();
            if (path.size() == 1) { if (endpoint >= 0) goals.add(point); }
            else {
                var from = path.getFirst(); var to = path.getLast(); attachments.addVertex(from); attachments.addVertex(to);
                var edge = attachments.addEdge(from, to);
                if (edge != null) { attachments.setEdgeWeight(edge, path.size() - 1); attachmentPaths.put(edge, path); }
                if (endpoint >= 0) goals.add(point);
            }
        } else rememberMissing(probe.missingGeometry());
        probe = null; endpoint++; return true;
    }
    private WorldBounds fallbackBounds;
    private void beginFallback() {
        if (fallbackTried) { unavailable("LOCAL_PLACE_EXACT_SCOPE_EXHAUSTED"); return; }
        BOUNDED.increment(); fallbackTried = fallback = true;
        int minX = start.x(), minZ = start.z(), maxX = start.x(), maxZ = start.z();
        for (var target : targets) {
            minX = Math.min(minX, target.x()); minZ = Math.min(minZ, target.z());
            maxX = Math.max(maxX, target.x()); maxZ = Math.max(maxZ, target.z());
        }
        var bounds = geometry.bounds();
        minX = Math.max(bounds.minX(), minX - 16); minZ = Math.max(bounds.minZ(), minZ - 16);
        maxX = Math.min(bounds.maxXExclusive() - 1, maxX + 16); maxZ = Math.min(bounds.maxZExclusive() - 1, maxZ + 16);
        fallbackBounds = new WorldBounds(minX, minZ, maxX - minX + 1, maxZ - minZ + 1);
        probe = new PedestrianLocalSearch(new BoundedPedestrianGeometry(geometry, fallbackBounds), start, targets, observed, false, 500_000, 8_192);
    }
    private void restart() { search = null; reconstructing = validating = false; reversed.clear(); witness.clear(); }
    private void rememberMissing(Set<BlockPosition> facts) {
        for (var fact : facts) { if (missing.size() == 512) break; missing.add(fact); observed.accept(new SurfaceAnchor(fact)); }
    }
    private PedestrianRouteResult unavailable(String reason) {
        return finish(missing.isEmpty() ? PedestrianRouteResult.Status.FORECAST_EXHAUSTED : PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, reason);
    }
    private PedestrianRouteResult finish(PedestrianRouteResult.Status status, String reason) {
        return terminal = new PedestrianRouteResult(status, List.of(), work, 0, reason, Optional.empty(),
                status == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY ? Set.copyOf(missing) : Set.of(), Optional.empty());
    }
    private PedestrianRouteResult found() {
        if (witness.size() == 1) {
            var point = witness.getFirst(); observed.accept(point);
            if (!geometry.clearanceKnown(point)) {
                rememberMissing(geometry.missingGeometry(point));
                return unavailable("LOCAL_PLACE_ENDPOINT_UNKNOWN");
            }
            if (!geometry.knowsSupport(point) || geometry.blocked(point))
                return finish(PedestrianRouteResult.Status.FORECAST_EXHAUSTED, "LOCAL_PLACE_ENDPOINT_BLOCKED");
        }
        finalizing = new PedestrianPathComposition.Finalization(witness);
        work += finalizing.advance(Math.toIntExact(Math.max(0, turnLimit - work)), turnContinue);
        if (finalizing.finished() && (finalizing.result().size() > 1 || targets.contains(finalizing.result().getFirst())))
            return publishFound(finalizing.result());
        return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), work, 0, "PLACE_ROUTE_NORMALIZATION");
    }
    private PedestrianRouteResult publishFound(List<SurfaceAnchor> route) {
        finalizing = null;
        if (fallback) REPAIRED.increment(); else CORRIDORS.increment();
        PedestrianPlaceConnections.remember(geometry, route);
        if (extent.estimateOnly()) return terminal = new PedestrianRouteResult(PedestrianRouteResult.Status.ESTIMATED, List.of(), work, 0,
                "VERIFIED_LOCAL_PLACE_ESTIMATE", Optional.of(new PedestrianRouteEstimate(start, selectedTarget, route.size() - 1L)));
        if (route.size() > extent.maximumSurfaces()) route = route.subList(0, extent.maximumSurfaces());
        boolean arrived = targets.contains(route.getLast());
        return terminal = new PedestrianRouteResult(arrived ? PedestrianRouteResult.Status.FOUND : PedestrianRouteResult.Status.SEGMENT_READY,
                route, work, 0, (fallback ? "VERIFIED_LOCAL_PLACE_REPAIR" : "VERIFIED_LOCAL_PLACE_CORRIDOR"), Optional.empty(), Set.of(), Optional.of(selectedTarget));
    }
    void close() { if (probe != null) probe.close(); if (nativeWitness != null) nativeWitness.close(); }

}
