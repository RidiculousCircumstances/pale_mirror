package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianReachability.Node;

/** Resumable region/portal search. Each advance has a deterministic work bound, not a timer. */
public final class HierarchicalPedestrianSearch {
    /** Optimistic cell shortcuts must not monopolize admission before the
     * shared regional graph gets a chance. This never bounds the full proof. */
    private long optimisticWork;
    private int maximumPortalPenalty;
    private long penalizedPortals;
    public static final int MAX_REGIONS = 4_096;
    public static final int MAX_NODES = 16_384;
    public static final int MAX_ROUTE_SURFACES = 65_535;
    public static final int MIN_SLICE_WORK = PedestrianRegion.BUILD_WORK * 5 + 256;
    private static final int OPTIMISTIC_LOCAL_WORK = MIN_SLICE_WORK;
    private record Candidate(Node node, int distance, long estimate) { }
    private record Edge(Node previous, SurfaceAnchor exit, SurfaceAnchor entrance,
                        java.util.Optional<PedestrianOpenRegionShortcut.Proof> shortcut) {
        Edge(Node previous, SurfaceAnchor exit, SurfaceAnchor entrance) { this(previous, exit, entrance, java.util.Optional.empty()); }
        Edge(Node previous, PedestrianOpenRegionShortcut.Proof shortcut) { this(previous, shortcut.exit(), shortcut.entrance(), java.util.Optional.of(shortcut)); }
        int span() { return shortcut.map(PedestrianOpenRegionShortcut.Proof::span).orElse(1); }
    }
    private PedestrianRouteGeometry geometry;
    private final PedestrianRegionCache regionCache;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private SurfaceAnchor target;
    private final PedestrianLocalSearch.GoalBounds goalBounds, goalTiles;
    private final Map<Node, List<SurfaceAnchor>> regionalTargets = new HashMap<>();
    private final Set<Node> excludedTargetComponents = new HashSet<>();
    private boolean hasIsolatedTargetComponent;
    private final Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingTargets = new LinkedHashSet<>();
    private int nextTarget;
    private final Map<PedestrianRegion.Tile, PedestrianRegion> regions = new LinkedHashMap<>();
    private final Map<PedestrianRegion.Tile, Object> dependencies = new LinkedHashMap<>();
    private final Map<Node, Integer> distance = new HashMap<>();
    private final Map<Node, Edge> previous = new HashMap<>();
    private static final Comparator<Candidate> ORDER = Comparator.comparingLong(Candidate::estimate)
            .thenComparingInt(value -> -value.distance()).thenComparing(value -> value.node().tile())
            .thenComparingInt(value -> value.node().component());
    private final PriorityQueue<Candidate> queue = new PriorityQueue<>(ORDER), reverseQueue = new PriorityQueue<>(ORDER);
    private final Map<Node, Integer> reverseDistance = new HashMap<>();
    /** Original directed edge from this node to Edge.previous (toward a goal). */
    private final Map<Node, Edge> next = new HashMap<>();
    private final Map<PedestrianRegion.Tile, Object> forwardFacts = new LinkedHashMap<>(), reverseFacts = new LinkedHashMap<>();
    private boolean reverseStarted, expandingReverse, lastReverse, forwardUnknown, reverseUnknown;
    private int forwardExpanded, reverseExpanded;
    private Node bestMeeting, suffixCursor;
    private java.util.Iterator<Node> reverseSeeds;
    private long bestCost = Long.MAX_VALUE;
    private final List<PedestrianItineraryCache.Portal> suffix = new ArrayList<>();
    private Node destination;
    private List<PedestrianItineraryCache.Portal> itinerary;
    private Node rewind;
    private final List<PedestrianItineraryCache.Portal> reverseItinerary = new ArrayList<>();
    private int refinement, macroDirection, rewindHop;
    private long estimatedEdges;
    private SurfaceAnchor refinementStart;
    private final List<SurfaceAnchor> route = new ArrayList<>();
    private long work;
    private boolean initialized, unknown, heavyRetention, detailedRetention, localReuseChecked;
    private PedestrianRegion nearestUnknown;
    private long frontierLastAdvanced;
    private Optional<BlockPosition> frontierSuggestion = Optional.empty();
    private PedestrianRouteResult terminal;
    private Candidate expanding;
    private boolean expansionObserved;
    private final Map<Node, Edge> expansionExits = new HashMap<>();
    private int expansionNode, expansionEdge, expansionDirection = -1, expansionPortal;
    private List<PedestrianItineraryCache.Portal> expansionLinks;
    private PedestrianRegion.Refinement segmentRefinement;
    private long turnLimit;
    private int retainedSurfaces;
    private List<Map.Entry<Node, Edge>> publishingExits;
    private int publication;
    private java.util.function.BooleanSupplier mayContinue = () -> true;
    private PedestrianRegion.Refinement sharedLocal;
    private PedestrianLocalSearch localSearch;
    private PedestrianLocalSearch reverseLocalSearch;
    private PedestrianLocalSearch destinationProbe;
    private PedestrianCorridorJoin corridorJoin;
    private final PedestrianCorridorCache corridors;
    private final PedestrianRouteExtent extent;
    private final boolean compactTopology;
    // Image payload only. Existing region/node/cursor ceilings still bound the
    // search metadata. Large compact images use the existing heavy reservation.
    static final long LIGHT_TOPOLOGY_BYTES = 2L << 20;
    private long retainedTopologyBytes;
    private boolean topologyPermitNeeded, currentHeavyPermit;
    private final PedestrianItineraryCache itineraries;
    private PedestrianMacroSearch itineraryJoin;
    private Object attemptedTargetSetItinerary;
    private boolean warmItinerary;
    private boolean reusePrepared;
    private boolean corridorPrepared;
    private boolean itineraryPublished, itineraryPrepared;
    private java.util.Optional<PedestrianItineraryCache.Prepared> preparedItinerary = java.util.Optional.empty();
    private Map<PedestrianRegion.Tile, Object> terminalProof, itineraryProof;
    private PedestrianCalculationMemory.Read preparedRead;
    private PedestrianRegionDependencies preparedDependencies;
    private boolean destinationChecked;
    private boolean destinationHasIncoming;
    private boolean coverageChecked;
    private boolean componentReuseChecked, reverseProbeAttempted;
    private int endpointsChecked;
    private int destinationNode, destinationEdge, destinationDirection = -1, destinationPortal;
    private List<PedestrianItineraryCache.Portal> destinationLinks;
    private java.util.Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> missingGeometry = java.util.Set.of();

    public HierarchicalPedestrianSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        this(geometry, start, target, new PedestrianRegionCache());
    }

    HierarchicalPedestrianSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                 PedestrianRegionCache regionCache) {
        this(geometry, start, target, regionCache, null);
    }
    HierarchicalPedestrianSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                 PedestrianRegionCache regionCache, PedestrianCorridorCache corridors) {
        this(geometry, start, target, regionCache, corridors, PedestrianRouteExtent.COMPLETE);
    }
    HierarchicalPedestrianSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                 PedestrianRegionCache regionCache, PedestrianCorridorCache corridors, PedestrianRouteExtent extent) {
        this(geometry, start, target, regionCache, corridors, extent, null);
    }
    HierarchicalPedestrianSearch(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target,
                                 PedestrianRegionCache regionCache, PedestrianCorridorCache corridors,
                                 PedestrianRouteExtent extent, PedestrianItineraryCache itineraries) {
        this(PedestrianRouteRequest.of(geometry, start, target, extent), regionCache, corridors, itineraries);
    }

    HierarchicalPedestrianSearch(PedestrianRouteRequest request, PedestrianRegionCache regionCache,
            PedestrianCorridorCache corridors, PedestrianItineraryCache itineraries) {
        geometry = request.geometry();
        start = request.start();
        targets = request.targets();
        target = request.multipleTargets() ? null : request.target();
        goalBounds = PedestrianLocalSearch.GoalBounds.covering(targets);
        goalTiles = goalBounds.tiles();
        this.regionCache = Objects.requireNonNull(regionCache);
        this.corridors = corridors;
        this.extent = request.extent();
        compactTopology = request.usesCompactTopology();
        this.itineraries = itineraries;
        // A compiled connection is already stronger than repeating the same
        // collision probes. Cold starts can still take the bounded cheap walk.
        boolean compiledEndpoints = compactTopology && regionCache.compiled(geometry, PedestrianRegion.Tile.at(start))
                && targets.stream().allMatch(goal -> regionCache.compiled(geometry, PedestrianRegion.Tile.at(goal)));
        if (compiledEndpoints) {
            sharedLocal = regionCache.compiledLocal(geometry, start, targets);
            if (sharedLocal != null) {
                var tile = PedestrianRegion.Tile.at(start);
                retainedTopologyBytes = regionCache.completed(geometry, tile).routingSummaryBytes();
                dependencies.put(tile, geometry.regionalRevision().orElseThrow().at(tile.x(), tile.z()));
                localReuseChecked = true;
            }
        }
        if (request.canProbeLocally() && sharedLocal == null) {
            java.util.function.Consumer<SurfaceAnchor> observe = surface -> {
                    var tile = PedestrianRegion.Tile.at(surface);
                    dependencies.put(tile, this.geometry.regionalRevision().map(revision -> revision.at(tile.x(), tile.z()))
                            .orElse(this.geometry.version()));
                };
            var localGeometry = new PedestrianCompiledGeometry(geometry, regionCache);
            localSearch = new PedestrianLocalSearch(localGeometry, start, targets, observe, false, OPTIMISTIC_LOCAL_WORK);
            if (!multipleTargets())
                reverseLocalSearch = new PedestrianLocalSearch(localGeometry, target, start, observe, true, OPTIMISTIC_LOCAL_WORK);
        }
    }

    public synchronized long workUnits() { return work; }
    /** Captured on the calculation lane, never by taking a live worker lock
     * from Minecraft. Work here excludes prior discarded search generations. */
    public record Progress(String phase, long workSinceReset, int regions, int nodes, int queued,
            int refinement, int itinerarySize, int routeSurfaces, int expansionDirection, int expansionPortal,
            long optimisticWork, long destinationProbeWork, int destinationProbeNodes, boolean itineraryReusePending,
            long retainedTopologyBytes, int frontierTileX, int frontierTileZ,
            long frontierCost, long frontierHeuristic, int maximumPortalPenalty, long penalizedPortals, int reverseNodes, int reverseQueued,
            int forwardExpanded, int reverseExpanded, boolean reverseFrontier, long forwardLowerBound, long reverseLowerBound) { }
    synchronized Progress progress() {
        String phase = terminal != null ? "TERMINAL:" + terminal.status()
                : sharedLocal != null ? "LOCAL"
                : corridorJoin != null ? "CORRIDOR_JOIN" : itineraryJoin != null && warmItinerary ? "ITINERARY_JOIN"
                : localSearch != null || reverseLocalSearch != null ? "LOCAL"
                : itineraryJoin != null ? "ITINERARY_JOIN" : !initialized ? "ENDPOINT_REGIONS" : !destinationChecked ? "DESTINATION_PROBE"
                : itinerary != null ? "REFINEMENT" : rewind != null ? "REWIND" : "REGIONAL_EXPANSION";
        var frontier = expanding != null ? expanding : queue.peek();
        return new Progress(phase, work, regions.size(), distance.size() + reverseDistance.size(), queue.size() + reverseQueue.size(), refinement,
                itinerary == null ? 0 : itinerary.size(), route.size(), expansionDirection, expansionPortal,
                optimisticWork, destinationProbe == null ? 0 : destinationProbe.workUnits(),
                destinationProbe == null ? 0 : destinationProbe.nodeCount(), itineraryJoin != null, retainedTopologyBytes,
                frontier == null ? 0 : frontier.node().tile().x(), frontier == null ? 0 : frontier.node().tile().z(),
                frontier == null ? -1 : frontier.distance(), frontier == null ? -1 : frontier.estimate() - frontier.distance(),
                maximumPortalPenalty, penalizedPortals, reverseDistance.size(), reverseQueue.size(), forwardExpanded, reverseExpanded, expanding != null && expandingReverse,
                queue.isEmpty() ? -1 : queue.peek().estimate(), reverseQueue.isEmpty() ? -1 : reverseQueue.peek().estimate());
    }
    /** Only an initial pair of bounded local searches may use lightweight retention.
     * Once shared/regional state has been touched, keep the conservative full
     * reservation even if that hint later fails and its field is cleared. */
    synchronized boolean lightweightRetention() {
        return compactTopology ? !detailedRetention && retainedTopologyBytes <= LIGHT_TOPOLOGY_BYTES : !heavyRetention;
    }
    synchronized boolean finished() { return terminal != null; }
    synchronized PedestrianRegionDependencies dependencies() {
        if (preparedDependencies != null) return preparedDependencies;
        return new PedestrianRegionDependencies(geometry.bounds(), geometry.regionalRevision()
                .map(PedestrianGeometryRevision::scope).orElse(geometry), geometry.regionalRevision()
                .map(PedestrianGeometryRevision::geometryScope).orElse(geometry), resultDependencies(),
                terminal != null && terminal.reason().equals("DISCONNECTED_KNOWN_REGION_COVERAGE")
                        ? geometry.knownRegionCoverage().map(coverage -> coverage.gap(start, targets, terminal.missingGeometry()))
                        : java.util.Optional.empty());
    }

    /** A positive receipt proves this route, not optimality over every explored
     * alternative. Pending/negative searches still depend on their full frontier.
     * Profiled regional tokens already include the body's collision halo. */
    private Map<PedestrianRegion.Tile, Object> resultDependencies() {
        if (terminal == null) return dependencies;
        return switch (terminal.status()) {
            case FOUND, SEGMENT_READY -> {
                if (terminalProof == null) {
                    var proof = new java.util.HashMap<>(proofDependencies(terminal.route()));
                    if (terminal.status() == PedestrianRouteResult.Status.SEGMENT_READY && itinerary != null && multipleTargets())
                        proof.putAll(itineraryDependencies());
                    terminalProof = Map.copyOf(proof);
                }
                yield terminalProof;
            }
            case ESTIMATED -> terminalProof == null ? itineraryDependencies() : terminalProof;
            default -> dependencies;
        };
    }
    private Map<PedestrianRegion.Tile, Object> itineraryDependencies() {
        if (itineraryProof != null) return itineraryProof;
        var surfaces = new ArrayList<SurfaceAnchor>(); surfaces.add(start); surfaces.add(target);
        for (var portal : itinerary) { surfaces.add(portal.exit()); surfaces.add(portal.entrance()); }
        itineraryProof = Map.copyOf(proofDependencies(surfaces));
        return itineraryProof;
    }

    /** Assemble immutable positive proofs on the calculation side. A compatible
     * rebase preserves all surveyed tokens; neither terminal route nor itinerary
     * changes afterward. Publication need not rescan their surfaces on the owner.
     */
    synchronized void preparePublication() {
        if (itinerary != null && itineraries != null && !itineraryPrepared) {
            var common = geometry.sharedGeometry();
            var portals = itinerary;
            var proof = itineraryDependencies();
            if (common != geometry && geometry.departureSupport().isPresent()) {
                var originTile = PedestrianRegion.Tile.at(geometry.departureSupport().orElseThrow());
                int skip = 0;
                for (int i = 0; i < portals.size(); i++) {
                    var edge = portals.get(i);
                    if (PedestrianRegion.Tile.at(edge.exit()).equals(originTile) || PedestrianRegion.Tile.at(edge.entrance()).equals(originTile)) skip = i + 1;
                }
                if (skip < portals.size()) {
                    portals = portals.subList(skip, portals.size());
                    var sharedProof = new HashMap<>(proof); sharedProof.remove(originTile); proof = Map.copyOf(sharedProof);
                } else common = geometry;
            }
            preparedItinerary = PedestrianItineraryCache.prepare(common, target, portals, proof);
            itineraryPrepared = true;
        }
        if (terminal != null) {
            resultDependencies();
            if (preparedDependencies == null) preparedDependencies = dependencies();
            if (preparedRead == null && PedestrianCalculationMemory.capturable(terminal)) {
                var request = new PedestrianRouteRequest(geometry, geometry.version(), start, targets, extent);
                preparedRead = PedestrianCalculationMemory.Read.regional(request, terminal, dependencies());
            }
        }
    }
    synchronized java.util.Optional<PedestrianCalculationMemory.Read> preparedRead() { return java.util.Optional.ofNullable(preparedRead); }
    private Map<PedestrianRegion.Tile, Object> proofDependencies(List<SurfaceAnchor> surfaces) {
        var proof = new LinkedHashMap<PedestrianRegion.Tile, Object>();
        for (var surface : surfaces) {
            var tile = PedestrianRegion.Tile.at(surface);
            proof.put(tile, Objects.requireNonNull(dependencies.get(tile), "route proof lacks surveyed region"));
        }
        return proof;
    }

    /** Rebase only untouched surveyed dependencies. Future expansion consumes the new immutable view. */
    synchronized boolean rebase(PedestrianRouteGeometry current) {
        if (!compatible(current)) return false;
        geometry = current;
        var localGeometry = new PedestrianCompiledGeometry(current, regionCache);
        if (localSearch != null) localSearch.rebase(localGeometry);
        if (reverseLocalSearch != null) reverseLocalSearch.rebase(localGeometry);
        if (destinationProbe != null) destinationProbe.rebase(localGeometry);
        if (corridorJoin != null) corridorJoin.rebase(current);
        if (itineraryJoin != null) itineraryJoin.rebase(current);
        return true;
    }
    synchronized boolean compatible(PedestrianRouteGeometry current) {
        return incompatibility(current).isEmpty();
    }
    /** Bounded passive explanation of the exact rejected dependency. No route
     * calculation, rebase or authority is created by this diagnostic. */
    synchronized Map<String, Object> incompatibility(PedestrianRouteGeometry current) {
        if (!geometry.bounds().equals(current.bounds())) return Map.of("condition", "BOUNDS");
        var oldRevision = geometry.regionalRevision(); var nextRevision = current.regionalRevision();
        if (oldRevision.isEmpty() || nextRevision.isEmpty()) return Map.of("condition", "REGIONAL_REVISION_UNAVAILABLE");
        var before = oldRevision.orElseThrow(); var next = nextRevision.orElseThrow();
        if (!before.scope().equals(next.scope())) return Map.of("condition", "QUERY_SCOPE");
        if (!before.geometryScope().equals(next.geometryScope())) return Map.of("condition", "GEOMETRY_SCOPE");
        if (terminal != null && !dependencies().coverageMatches(current))
            return Map.of("condition", "KNOWLEDGE_COVERAGE");
        // A completed positive proof has already discarded explored
        // alternatives. Worker delivery uses the same footprint as the result
        // cache. Unfinished and negative work keep all consulted dependencies.
        for (var entry : resultDependencies().entrySet()) {
            var tile = entry.getKey(); var actual = next.at(tile.x(), tile.z());
            if (!Objects.equals(entry.getValue(), actual)) return Map.of("condition", "REGIONAL_FACT",
                    "regionX", tile.x(), "regionZ", tile.z(), "priorTokenHash", entry.getValue().hashCode(),
                    "queriedTokenHash", actual.hashCode());
        }
        return Map.of();
    }

    public synchronized PedestrianRouteResult advance(int budget) {
        return advance(budget, () -> true);
    }
    /** The host may yield calculation, never change route semantics or canonical time. */
    public synchronized PedestrianRouteResult advance(int budget, java.util.function.BooleanSupplier mayContinue) {
        return advance(budget, mayContinue, true);
    }
    /** CPU admission does not grant memory for regional/corridor graphs. */
    private java.util.concurrent.CompletableFuture<Void> preparationReadiness;
    synchronized java.util.concurrent.CompletableFuture<Void> preparationReadiness() { return preparationReadiness; }
    synchronized PedestrianRouteResult advance(int budget, java.util.function.BooleanSupplier mayContinue, boolean allowHeavy) {
        if (budget < 1) throw new IllegalArgumentException("navigation slice work must be positive");
        if (preparationReadiness != null && !preparationReadiness.isDone())
            return result(PedestrianRouteResult.Status.PLANNING, "SHARED_PREPARATION_WAIT");
        preparationReadiness = null;
        try { return advanceAvailable(budget, mayContinue, allowHeavy); }
        catch (io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease.Pending pending) {
            preparationReadiness = pending.readiness();
            return result(PedestrianRouteResult.Status.PLANNING, "SHARED_PREPARATION_WAIT");
        }
    }
    private PedestrianRouteResult advanceAvailable(int budget, java.util.function.BooleanSupplier mayContinue, boolean allowHeavy) {
        this.mayContinue = Objects.requireNonNull(mayContinue);
        currentHeavyPermit = allowHeavy;
        if (budget < 1) throw new IllegalArgumentException("navigation slice work must be positive");
        if (terminal != null) return terminal;
        if (!componentReuseChecked) {
            componentReuseChecked = true;
            var closed = regionCache.blockingComponent(geometry, start, targets);
            if (closed.isPresent()) {
                work++;
                dependencies.putAll(closed.orElseThrow().dependencies().revisions());
                return finish(PedestrianRouteResult.Status.NO_PATH, "SHARED_CLOSED_COMPONENT");
            }
        }
        if (work == 0 && sharedReachability()) return terminal;
        if (allowHeavy) prepareLocalReuse();
        if (!coverageChecked) {
            coverageChecked = true;
            var coverage = geometry.knownRegionCoverage();
            // A set of storage or work contacts can span coverage components.
            // Only a gap affecting every candidate can replace the search.
            if (coverage.filter(value -> !value.mayConnect(List.of(start), targets)).isPresent()
                    && geometry.knowsSupport(start) && geometry.clearanceKnown(start)
                    && targets.stream().allMatch(goal -> geometry.knowsSupport(goal) && geometry.clearanceKnown(goal))) {
                var nearest = targets.stream().min(Comparator.comparingLong(start::manhattanDistance)).orElseThrow();
                missingGeometry = coverage.orElseThrow().missingToward(start, nearest);
                work++;
                observeTile(PedestrianRegion.Tile.at(start));
                targets.forEach(goal -> observeTile(PedestrianRegion.Tile.at(goal)));
                for (var point : missingGeometry) observeTile(PedestrianRegion.Tile.at(new SurfaceAnchor(point)));
                return finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, "DISCONNECTED_KNOWN_REGION_COVERAGE");
            }
        }
        long limit = work + budget;
        turnLimit = limit;
        if (localSearch != null || reverseLocalSearch != null || sharedLocal != null) {
            while (endpointsChecked < (multipleTargets() ? 1 : 2)) {
                if (work >= limit || !mayContinue.getAsBoolean())
                    return result(PedestrianRouteResult.Status.PLANNING, "ENDPOINT_CHECK_PENDING");
                var endpoint = endpointsChecked++ == 0 ? start : target;
                work++;
                var tile = PedestrianRegion.Tile.at(endpoint);
                dependencies.put(tile, geometry.regionalRevision().map(value -> value.at(tile.x(), tile.z())).orElse(geometry.version()));
                if (!geometry.bounds().contains(endpoint.support()) || geometry.supportExcluded(endpoint))
                    return finish(PedestrianRouteResult.Status.NO_PATH, "ENDPOINT_KNOWN_REMOVED_OR_FORBIDDEN");
                // A complete graph under this revision already proved the
                // endpoint. Keep the ordinary checks for partially known tiles.
                var cached = regionCache.completed(geometry, tile);
                if (cached != null && cached.compiled() && !cached.unknown() && cached.component(endpoint) >= 0) continue;
                if (!geometry.knowsSupport(endpoint) || !geometry.clearanceKnown(endpoint)) {
                    return endpointKnowledgeWait();
                }
                if (geometry.blocked(endpoint))
                    return finish(PedestrianRouteResult.Status.NO_PATH, "ENDPOINT_KNOWN_BLOCKED_SUPPORT");
            }
        }
        if (sharedLocal != null) {
            work += sharedLocal.advance(Math.toIntExact(limit - work), mayContinue);
            if (sharedLocal.result() == null) return result(PedestrianRouteResult.Status.PLANNING, "SHARED_LOCAL_FIELD_IN_PROGRESS");
            var path = sharedLocal.result(); sharedLocal = null;
            var goal = path.getLast();
            if (!multipleTargets() || !geometry.supportExcluded(goal) && geometry.clearanceKnown(goal))
                return finishLocal(path, "SHARED_LOCAL_GOAL_FIELD");
        }
        if (corridorJoin != null) {
            work += corridorJoin.advance(Math.toIntExact(limit - work), mayContinue);
            if (!corridorJoin.finished()) return result(PedestrianRouteResult.Status.PLANNING, "CORRIDOR_CONNECTION_IN_PROGRESS");
            if (corridorJoin.result() != null) {
                route.addAll(corridorJoin.result()); corridorJoin = null;
                return finish(route.getLast().equals(target) ? PedestrianRouteResult.Status.FOUND
                        : PedestrianRouteResult.Status.SEGMENT_READY, "SHARED_KNOWN_CORRIDOR");
            }
            corridorJoin = null; // A stale/incompatible hint is not a negative path proof.
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
        }
        if (itineraryJoin != null && warmItinerary && !advanceItinerary(limit))
            return result(PedestrianRouteResult.Status.PLANNING, "ITINERARY_CONNECTION_IN_PROGRESS");
        if (localSearch != null) {
            int spent = localSearch.advance(Math.toIntExact(limit - work), mayContinue);
            work += spent; optimisticWork += spent;
            if (!localSearch.finished()) return result(PedestrianRouteResult.Status.PLANNING, "LOCAL_SEARCH_IN_PROGRESS");
            if (localSearch.result() != null) {
                var path = localSearch.result(); localSearch = null; reverseLocalSearch = null;
                return finishLocal(path, "EXACT_LOCAL_ROUTE");
            }
            if (localSearch.disconnected()) {
                regionCache.rememberClosedComponent(localSearch, dependencies());
                return finish(PedestrianRouteResult.Status.NO_PATH, "KNOWN_ISOLATED_SOURCE_COMPONENT");
            }
            if (localSearch.knowledgeBlocked()) return knowledgeWait(localSearch, "SOURCE_COMPONENT_NEEDS_GEOMETRY");
            localSearch = null; // No positive proof: retain full regional completeness.
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
        }
        if (reverseLocalSearch != null) {
            int spent = reverseLocalSearch.advance(Math.toIntExact(limit - work), mayContinue);
            work += spent; optimisticWork += spent;
            if (!reverseLocalSearch.finished()) return result(PedestrianRouteResult.Status.PLANNING, "TARGET_LOCAL_SEARCH_IN_PROGRESS");
            if (reverseLocalSearch.result() != null) {
                var path = reverseLocalSearch.result(); reverseLocalSearch = null;
                return finishLocal(path, "EXACT_REVERSE_LOCAL_ROUTE");
            }
            if (reverseLocalSearch.disconnected()) {
                regionCache.rememberClosedComponent(reverseLocalSearch, dependencies());
                return finish(PedestrianRouteResult.Status.NO_PATH, "KNOWN_ISOLATED_TARGET_COMPONENT");
            }
            if (reverseLocalSearch.knowledgeBlocked()) return knowledgeWait(reverseLocalSearch, "TARGET_COMPONENT_NEEDS_GEOMETRY");
            reverseLocalSearch = null; reverseProbeAttempted = true;
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
        }
        if (!compactTopology && !heavyRetention && !allowHeavy || topologyPermitNeeded && !allowHeavy)
            return result(PedestrianRouteResult.Status.PLANNING, "PLANNING_HEAVY_CAPACITY");
        if (itineraryJoin != null && !advanceItinerary(limit))
            return result(PedestrianRouteResult.Status.PLANNING, "ITINERARY_CONNECTION_IN_PROGRESS");
        if (multipleTargets() && !initialized) {
            heavyRetention = true;
            if (!initializeTargets(limit)) return terminal != null ? terminal
                    : result(PedestrianRouteResult.Status.PLANNING, "TARGET_REGIONS_IN_PROGRESS");
        }
        if (!initialized) {
            heavyRetention = true;
            if (!geometry.bounds().contains(start.support()) || !geometry.bounds().contains(target.support()))
                return finish(PedestrianRouteResult.Status.NO_PATH, "ENDPOINT_OUTSIDE_KNOWN_WORLD");
            var first = region(PedestrianRegion.Tile.at(start));
            if (terminal != null) return terminal;
            if (first == null) return result(PedestrianRouteResult.Status.PLANNING, "REGION_BUILD_IN_PROGRESS");
            var last = region(PedestrianRegion.Tile.at(target));
            if (terminal != null) return terminal;
            if (last == null) return result(PedestrianRouteResult.Status.PLANNING, "REGION_BUILD_IN_PROGRESS");
            int sourceComponent = first.component(start), targetComponent = last.component(target);
            if (sourceComponent < 0 || targetComponent < 0) {
                if (geometry.supportExcluded(start) || geometry.supportExcluded(target))
                    return finish(PedestrianRouteResult.Status.NO_PATH, "ENDPOINT_KNOWN_REMOVED_SUPPORT");
                if (!geometry.knowsSupport(start) || !geometry.knowsSupport(target)
                        || !geometry.clearanceKnown(start) || !geometry.clearanceKnown(target))
                    return endpointKnowledgeWait();
                if (geometry.blocked(start) || geometry.blocked(target))
                    return finish(PedestrianRouteResult.Status.NO_PATH, "ENDPOINT_KNOWN_BLOCKED_SUPPORT");
                return unavailable("ENDPOINT_NOT_ON_KNOWN_CLEAR_SUPPORT");
            }
            Node source = new Node(first.tile, sourceComponent); destination = new Node(last.tile, targetComponent);
            distance.put(source, 0); queue.add(candidate(source, 0)); initialized = true;
        }
        if (compactTopology && multipleTargets() && targets.stream().allMatch(goal -> PedestrianRegion.Tile.at(goal).equals(PedestrianRegion.Tile.at(start)))) {
            sharedLocal = regionCache.compiledLocal(geometry, start, targets);
            if (sharedLocal != null) return result(PedestrianRouteResult.Status.PLANNING, "SHARED_LOCAL_FIELD_IN_PROGRESS");
        }
        // Prove a fully known isolated goal from its incoming edges, instead of
        // flooding the entire reachable world from the source to rediscover it.
        while (!destinationChecked && work < limit && mayContinue.getAsBoolean()) {
            int reachable = probeDestination(destination, target, queue.peek().node());
            if (topologyPermitNeeded && !allowHeavy) return result(PedestrianRouteResult.Status.PLANNING, "PLANNING_HEAVY_CAPACITY");
            if (reachable > 0) destinationChecked = true;
            if (reachable == -2) return knowledgeWait(destinationProbe, "TARGET_COMPONENT_NEEDS_GEOMETRY");
            if (reachable < 0) return finish(PedestrianRouteResult.Status.NO_PATH, "KNOWN_ISOLATED_TARGET_COMPONENT");
        }
        if (!destinationChecked) return result(PedestrianRouteResult.Status.PLANNING, "TARGET_CONNECTIVITY_IN_PROGRESS");
        if (!reverseStarted && itinerary == null && rewind == null) {
            if (reverseSeeds == null) reverseSeeds = (multipleTargets() ? regionalTargets.keySet() : Set.of(destination)).iterator();
            while (reverseSeeds.hasNext() && work < limit && mayContinue.getAsBoolean()) {
                var goal = reverseSeeds.next(); work++;
                reverseDistance.put(goal, 0); reverseQueue.add(reverseCandidate(goal, 0));
                observeFrontier(goal.tile(), true);
            }
            if (reverseSeeds.hasNext()) return result(PedestrianRouteResult.Status.PLANNING, "REVERSE_ENDPOINTS_IN_PROGRESS");
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REVERSE_ENDPOINTS_IN_PROGRESS");
            observeFrontier(PedestrianRegion.Tile.at(start), false);
            reverseStarted = true; reverseSeeds = null;
            if (missingTargets.isEmpty() && sharedReachability()) return terminal;
        }
        while (work < limit && mayContinue.getAsBoolean() && itinerary == null && rewind == null) {
            if (expanding == null) {
                // Each front's A* lower bound uses the same nonnegative regional
                // weights. A meeting is a witness, not by itself optimality.
                if (bestMeeting != null && (queue.isEmpty() || reverseQueue.isEmpty()
                        || queue.peek().estimate() >= bestCost || reverseQueue.peek().estimate() >= bestCost)) {
                    beginMeeting(); break;
                }
                if (queue.isEmpty() || reverseQueue.isEmpty())
                    return exhaustedFrontier(reverseQueue.isEmpty());
                // Cardinality alone can keep a narrow, expensive frontier
                // running indefinitely while a cheaper opposite head waits.
                // Both estimates are lower bounds for the same complete path.
                expandingReverse = reverseQueue.peek().estimate() < queue.peek().estimate()
                        || reverseQueue.peek().estimate() == queue.peek().estimate() && !lastReverse;
                var frontier = expandingReverse ? reverseQueue : queue;
                var distances = expandingReverse ? reverseDistance : distance;
                Candidate candidate = frontier.remove(); work++;
                if (candidate.distance() != distances.get(candidate.node())) continue;
                considerMeeting(candidate.node());
                if (bestMeeting != null && candidate.estimate() >= bestCost) continue;
                if (regions.size() + 4 > MAX_REGIONS || distance.size() + reverseDistance.size() > MAX_NODES)
                    return finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "REGIONAL_SEARCH_SAFETY_LIMIT");
                expanding = candidate; expansionObserved = false; macroDirection = expandingReverse ? 4 : 0;
                expansionNode = expansionEdge = expansionPortal = 0;
                expansionDirection = -1; expansionLinks = null; expansionExits.clear(); publishingExits = null; publication = 0;
                lastReverse = expandingReverse;
                observeFrontier(candidate.node().tile(), expandingReverse);
            }
            if (work >= limit) break;
            expandStep();
            if (terminal != null) return terminal;
            if (topologyPermitNeeded && !allowHeavy) return result(PedestrianRouteResult.Status.PLANNING, "PLANNING_HEAVY_CAPACITY");
        }
        // Build the goal-side witness in original edge direction, then reuse the
        // existing source-side rewind/refinement. Both walks yield per portal.
        while (suffixCursor != null && work < limit && mayContinue.getAsBoolean()) {
            work++;
            var edge = next.get(suffixCursor);
            if (edge == null) {
                if (multipleTargets()) {
                    var entrance = suffix.isEmpty() ? start : suffix.getLast().entrance();
                    target = regionalTargets.get(suffixCursor).stream().min(Comparator.comparingLong(entrance::manhattanDistance)).orElseThrow();
                }
                suffixCursor = null;
            } else {
                suffix.add(new PedestrianItineraryCache.Portal(edge.exit(), edge.entrance(), suffixCursor.component(), edge.previous().component()));
                suffixCursor = edge.previous();
            }
        }
        if (suffixCursor != null) return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_WITNESS_IN_PROGRESS");
        while (rewind != null && work < limit && mayContinue.getAsBoolean()) {
            work++;
            Edge edge = previous.get(rewind);
            if (edge == null) {
                var joined = new ArrayList<>(reverseItinerary.reversed()); joined.addAll(suffix);
                itinerary = List.copyOf(joined); rewind = null; refinementStart = start;
            }
            else if (edge.shortcut().isPresent()) {
                if (rewindHop == 0) rewindHop = edge.span();
                reverseItinerary.add(edge.shortcut().orElseThrow().portal(--rewindHop));
                if (rewindHop == 0) rewind = edge.previous();
            } else { reverseItinerary.add(new PedestrianItineraryCache.Portal(edge.exit(), edge.entrance(),
                    edge.previous().component(), rewind.component())); rewind = edge.previous(); }
        }
        while (itinerary != null && work < limit && mayContinue.getAsBoolean()) {
            SurfaceAnchor end = refinement < itinerary.size() ? forwardEdge(refinement).exit() : target;
            if (segmentRefinement == null) {
                var graph = extent.estimateOnly() ? region(PedestrianRegion.Tile.at(refinementStart))
                        : detailedRegion(PedestrianRegion.Tile.at(refinementStart));
                if (terminal != null) return terminal;
                if (graph == null || work >= limit) break;
                segmentRefinement = regionCache.refine(geometry, graph, refinementStart, end);
            }
            // A local refinement is itself resumable; keep each admitted piece small.
            work += segmentRefinement.advance(Math.min(256, Math.toIntExact(limit - work)), mayContinue);
            var segment = segmentRefinement.result();
            if (segment == null) continue;
            segmentRefinement = null;
            if (extent.estimateOnly()) {
                estimatedEdges += segment.size() - 1L;
                if (refinement == itinerary.size()) {
                    terminal = new PedestrianRouteResult(PedestrianRouteResult.Status.ESTIMATED, List.of(), work,
                            regions.size(), "CONNECTED_REGIONAL_ESTIMATE", java.util.Optional.of(
                            new PedestrianRouteEstimate(start, target, estimatedEdges)));
                    return terminal;
                }
                estimatedEdges++;
                refinementStart = forwardEdge(refinement++).entrance();
                continue;
            }
            int offset = route.isEmpty() ? 0 : 1;
            int remaining = extent.maximumSurfaces() - route.size();
            if (!extent.equals(PedestrianRouteExtent.COMPLETE) && segment.size() - offset >= remaining) {
                route.addAll(segment.subList(offset, offset + remaining));
                return finish(route.getLast().equals(target) ? PedestrianRouteResult.Status.FOUND
                        : PedestrianRouteResult.Status.SEGMENT_READY, "KNOWN_ITINERARY_SEGMENT");
            }
            if (route.size() + segment.size() > MAX_ROUTE_SURFACES)
                return finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "ROUTE_OUTPUT_SAFETY_LIMIT");
            if (route.isEmpty()) route.addAll(segment); else route.addAll(segment.subList(1, segment.size()));
            if (refinement == itinerary.size()) return finish(PedestrianRouteResult.Status.FOUND, "CONNECTED_KNOWN_ROUTE");
            if (route.size() >= MAX_ROUTE_SURFACES) return finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "ROUTE_OUTPUT_SAFETY_LIMIT");
            var edge = forwardEdge(refinement++); route.add(edge.entrance()); refinementStart = edge.entrance();
            if (!extent.equals(PedestrianRouteExtent.COMPLETE) && route.size() == extent.maximumSurfaces())
                return finish(route.getLast().equals(target) ? PedestrianRouteResult.Status.FOUND
                        : PedestrianRouteResult.Status.SEGMENT_READY, "KNOWN_ITINERARY_SEGMENT");
        }
        if (topologyPermitNeeded && !allowHeavy) return result(PedestrianRouteResult.Status.PLANNING, "PLANNING_HEAVY_CAPACITY");
        return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
    }

    private boolean multipleTargets() { return targets.size() > 1; }

    /** A goal on a region's mutually traversable component is reachable from
     * every incoming portal on that component; one frontier serves all goals. */
    private boolean initializeTargets(long limit) {
        if (!geometry.bounds().contains(start.support())) {
            finish(PedestrianRouteResult.Status.NO_PATH, "START_OUTSIDE_KNOWN_WORLD");
            return false;
        }
        var first = region(PedestrianRegion.Tile.at(start));
        if (first == null || terminal != null) return false;
        int sourceComponent = first.component(start);
        if (sourceComponent < 0) {
            if (!geometry.supportExcluded(start) && (!geometry.knowsSupport(start) || !geometry.clearanceKnown(start)))
                endpointKnowledgeWait();
            else finish(PedestrianRouteResult.Status.NO_PATH, "START_NOT_ON_KNOWN_CLEAR_SUPPORT");
            return false;
        }
        var source = new Node(first.tile, sourceComponent);
        while (nextTarget < targets.size()) {
            if (work >= limit || !mayContinue.getAsBoolean()) return false;
            long targetWork = work;
            var goal = targets.get(nextTarget);
            var tile = PedestrianRegion.Tile.at(goal);
            if (geometry.bounds().contains(goal.support())) {
                observeTile(tile);
                if (!geometry.supportExcluded(goal)) {
                    if (!geometry.knowsSupport(goal) || !geometry.clearanceKnown(goal)) {
                        var missing = geometry.missingGeometry(goal);
                        if (missing.isEmpty()) rememberMissing(goal.support());
                        else for (var point : missing) rememberMissing(point);
                    } else if (!geometry.blocked(goal)) {
                        var graph = region(tile);
                        if (graph == null || terminal != null || work >= limit) return false;
                        int component = graph.component(goal);
                        if (component < 0) {
                            rememberMissing(goal.support());
                        } else {
                            var node = new Node(tile, component);
                            if (!regionalTargets.containsKey(node) && !excludedTargetComponents.contains(node)) {
                                long before = work;
                                int access = probeDestination(node, goal, source);
                                if (access == 0) {
                                    if (work == before) return false;
                                    continue;
                                }
                                if (access < 0) {
                                    excludedTargetComponents.add(node);
                                    if (access == -2) {
                                        // The exact reverse probe exhausted all known ways into
                                        // this component. Other goals may still be reachable.
                                        destinationProbe.missingGeometry().forEach(this::rememberMissing);
                                    } else hasIsolatedTargetComponent = true;
                                }
                                clearDestinationProbe();
                            }
                            if (!excludedTargetComponents.contains(node))
                                regionalTargets.computeIfAbsent(node, ignored -> new ArrayList<>()).add(goal);
                        }
                    }
                }
            }
            nextTarget++;
            if (work == targetWork) work++;
        }
        if (regionalTargets.isEmpty()) {
            if (hasIsolatedTargetComponent && missingTargets.isEmpty())
                finish(PedestrianRouteResult.Status.NO_PATH, "KNOWN_ISOLATED_TARGET_COMPONENTS");
            else unavailable("NO_KNOWN_TARGET_SUPPORT");
            return false;
        }
        distance.put(source, 0);
        queue.add(candidate(source, 0));
        initialized = true;
        destinationChecked = true;
        return true;
    }

    private void observeTile(PedestrianRegion.Tile tile) {
        dependencies.put(tile, geometry.regionalRevision().map(revision -> revision.at(tile.x(), tile.z())).orElse(geometry.version()));
    }

    private void rememberMissing(io.farfrontier.palemirror.frontier.v3.model.BlockPosition point) {
        if (missingTargets.size() >= 512) return;
        missingTargets.add(point);
        observeTile(PedestrianRegion.Tile.at(new SurfaceAnchor(point)));
    }

    /** A successful macro hint still requires the existing cell refinement. */
    private boolean advanceItinerary(long limit) {
        work += itineraryJoin.advance(Math.toIntExact(limit - work), mayContinue);
        if (!itineraryJoin.finished()) return false;
        if (itineraryJoin.result() != null) {
            target = itineraryJoin.destination();
            itinerary = itineraryJoin.result(); refinementStart = start;
            initialized = destinationChecked = true;
            localSearch = null; reverseLocalSearch = null;
        }
        itineraryJoin = null;
        return true;
    }

    private PedestrianRegion region(PedestrianRegion.Tile tile) {
        PedestrianRegion prior = regions.get(tile);
        if (prior != null) return prior;
        if (work >= turnLimit) return null;
        var lookup = compactTopology ? regionCache.topology(geometry, tile, Math.toIntExact(turnLimit - work), mayContinue)
                : regionCache.region(geometry, tile, Math.toIntExact(turnLimit - work), mayContinue);
        PedestrianRegion built = lookup.region();
        dependencies.put(tile, geometry.regionalRevision().map(revision -> revision.at(tile.x(), tile.z())).orElse(geometry.version()));
        work += lookup.work();
        if (lookup.limited()) { finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "LAYERED_REGION_SAFETY_LIMIT"); return null; }
        if (built != null) {
            long topologyBytes = compactTopology ? built.routingSummaryBytes() : 0;
            if (compactTopology && retainedTopologyBytes + topologyBytes > LIGHT_TOPOLOGY_BYTES && !currentHeavyPermit) {
                topologyPermitNeeded = true;
                return null;
            }
            if (retainedSurfaces + built.size() > MAX_REGIONS * PedestrianRegion.CELLS) {
                finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "LAYERED_SEARCH_RETENTION_LIMIT"); return null;
            }
            retainedSurfaces += built.size(); retainedTopologyBytes += topologyBytes; topologyPermitNeeded = false;
            unknown |= built.unknown(); regions.put(tile, built);
            if (built.unknown() && (nearestUnknown == null || distanceToTarget(tile) < distanceToTarget(nearestUnknown.tile))) {
                nearestUnknown = built;
                frontierLastAdvanced = work;
            }
        }
        return built;
    }

    /** Refine on the same compiled connectivity used by regional decisions.
     * Its primitive travel witnesses outlive temporary detailed graph eviction. */
    private PedestrianRegion detailedRegion(PedestrianRegion.Tile tile) {
        if (!compactTopology) return region(tile);
        var summary = region(tile);
        if (summary == null || summary.certifiedPlane()) return summary;
        if (!currentHeavyPermit) { topologyPermitNeeded = true; return null; }
        topologyPermitNeeded = false;
        return summary;
    }
    /** Called by the planning owner between slices, never against a running worker.
     * Workers receive a fixed candidate, not a race against other workers' publications. */
    synchronized void prepareReuse() {
        prepareReuse(true);
    }
    synchronized void prepareReuse(boolean allowHeavy) {
        if (terminal != null || itinerary != null || rewind != null) return;
        if (!allowHeavy) return;
        prepareLocalReuse();
        if (sharedLocal != null || corridorJoin != null || !canReuseItinerary()) return;
        // An actually warm source connection can avoid repeating both cell
        // probes for every nearby contact. Unrelated/cold hints still cannot
        // capture memory or build endpoint graphs ahead of the cheap walk.
        boolean localPending = localSearch != null || reverseLocalSearch != null;
        // An absent hint is not a permanent snapshot. A neighbour may publish
        // the first compatible trunk after this search has already begun.
        // Adopt at most one actual corridor: churn cannot repeatedly restart
        // validation or discard the primary local/regional search cursor.
        if (!corridorPrepared && !extent.estimateOnly() && corridors != null) {
            var candidate = corridors.find(geometry, start, target);
            if (candidate != null) {
                var join = new PedestrianCorridorJoin(candidate, geometry, regionCache, start, target, dependencies::put, extent);
                if (!localPending || join.warmCandidate()) {
                    corridorPrepared = true; heavyRetention = detailedRetention = true; corridorJoin = join;
                    return;
                }
            }
        }
        if (itineraryJoin != null || reusePrepared && !multipleTargets()) return;
        prepareItinerary(localPending || multipleTargets());
        if (!localPending && !multipleTargets()) reusePrepared = true;
    }
    /** Warm promotion is owner-side and reads only completed cache entries. */
    synchronized boolean prepareSharedReuse() {
        // Caller has checked a heavy reservation before this owner-side
        // preparation. All reuse paths that can retain full regions are fenced.
        prepareReuse(true);
        return sharedLocal != null || corridorJoin != null || itineraryJoin != null;
    }
    private boolean canReuseItinerary() {
        // An estimate may share the upper graph for alternative contacts in
        // one neighborhood. Distinct destinations still use the full search.
        return !multipleTargets() || extent.estimateOnly() && localSearch == null
                && goalTiles.maxX() - goalTiles.minX() <= 1 && goalTiles.maxZ() - goalTiles.minZ() <= 1;
    }
    private boolean prepareItinerary(boolean requireWarm) {
        if (itineraries == null) return false;
        if (requireWarm && regionCache.completed(geometry, PedestrianRegion.Tile.at(start)) == null) return false;
        var candidates = itineraries.snapshot(geometry);
        if (candidates.isEmpty() || candidates.generation() == attemptedTargetSetItinerary) return false;
        var join = new PedestrianMacroSearch(candidates, geometry, regionCache, start, targets, dependencies::put);
        boolean warm = join.warmCandidate();
        if (requireWarm && !warm) return false;
        if (multipleTargets()) attemptedTargetSetItinerary = candidates.generation();
        reusePrepared = true; heavyRetention = detailedRetention = true;
        itineraryJoin = join; warmItinerary = warm;
        return true;
    }
    private void prepareLocalReuse() {
        if (!localReuseChecked && localSearch != null && work == 0) {
            localReuseChecked = true;
            sharedLocal = multipleTargets() ? regionCache.recurringLocal(geometry, start, targets)
                    : regionCache.sharedLocal(geometry, start, target);
            if (sharedLocal != null) {
                if (!multipleTargets()) { localSearch = null; reverseLocalSearch = null; }
                heavyRetention = detailedRetention = true;
                var tile = PedestrianRegion.Tile.at(start);
                dependencies.put(tile, geometry.regionalRevision().map(value -> value.at(tile.x(), tile.z())).orElse(geometry.version()));
            }
        }
    }
    /** Server publication after generation/dependency checks; never called from a worker. */
    synchronized void publishReuse() {
        if (!itineraryPublished && itineraries != null && itinerary != null) {
            if (!itineraryPrepared) throw new IllegalStateException("itinerary publication lacks its prepared image");
            preparedItinerary.ifPresent(itineraries::publish);
            itineraryPublished = true;
        }
    }
    /** 1 means possible incoming access, -1 proved isolation, -2 missing geometry, 0 cooperative continuation. */
    private int probeDestination(Node goal, SurfaceAnchor station, Node source) {
        var local = regions.get(goal.tile());
        if (source.equals(goal)) { work++; return 1; }
        if (!local.unknown() && !destinationHasIncoming) {
            int access = probeIncomingLinks(goal, local);
            if (access != 1) return access;
            destinationHasIncoming = true;
        }
        if (!multipleTargets() && reverseProbeAttempted) return 1;
        if (destinationProbe == null && regionCache.alreadyProbed(geometry, local, goal.component())) return 1;
        // A finite island can have incoming portals from another tile. A
        // bounded reverse search tests that case without suppressing the
        // exact no-ingress proof above when nearby cell coverage is incomplete.
        if (destinationProbe == null) destinationProbe = new PedestrianLocalSearch(new PedestrianCompiledGeometry(geometry, regionCache), station, start,
                surface -> observeTile(PedestrianRegion.Tile.at(surface)), true,
                local.unknown() ? Long.MAX_VALUE : OPTIMISTIC_LOCAL_WORK);
        work += destinationProbe.advance(Math.toIntExact(turnLimit - work), mayContinue);
        if (!destinationProbe.finished()) return 0;
        if (destinationProbe.knowledgeBlocked()) return -2;
        if (destinationProbe.disconnected()) {
            regionCache.rememberClosedComponent(destinationProbe, dependencies());
            return -1;
        }
        regionCache.rememberProbe(local, goal.component(), dependencies());
        return 1;
    }
    private int probeIncomingLinks(Node goal, PedestrianRegion local) {
        if (destinationDirection < 0) {
            work++;
            if (local.componentCount() == 1 || destinationNode == local.size()) { destinationDirection = 0; return 0; }
            if (local.component(local.surface(destinationNode)) == goal.component()
                    || destinationEdge == local.outgoing(destinationNode).size()) {
                destinationNode++; destinationEdge = 0; return 0;
            }
            int next = local.outgoing(destinationNode).get(destinationEdge++);
            return local.component(local.surface(next)) == goal.component() ? 1 : 0;
        }
        if (destinationDirection == 4) { work++; return -1; }
        if ((local.boundaryMask(goal.component()) & (1 << destinationDirection)) == 0) {
            work++; nextDestinationDirection(); return 0;
        }
        int tileX = local.tile.x() + (destinationDirection == 0 ? 1 : destinationDirection == 2 ? -1 : 0);
        int tileZ = local.tile.z() + (destinationDirection == 3 ? 1 : destinationDirection == 1 ? -1 : 0);
        int minX = Math.multiplyExact(tileX, PedestrianRegion.SIDE), minZ = Math.multiplyExact(tileZ, PedestrianRegion.SIDE);
        var bounds = geometry.bounds();
        if (minX >= bounds.maxXExclusive() || minX + PedestrianRegion.SIDE <= bounds.minX()
                || minZ >= bounds.maxZExclusive() || minZ + PedestrianRegion.SIDE <= bounds.minZ()) {
            work++; nextDestinationDirection(); return 0;
        }
        var neighbour = region(new PedestrianRegion.Tile(tileX, tileZ));
        if (neighbour == null || work >= turnLimit) return 0;
        if (neighbour.unknown()) { work++; return 1; } // Missing knowledge cannot prove isolation.
        if (destinationLinks == null) {
            var links = regionCache.boundary(geometry, neighbour, local, Math.toIntExact(turnLimit - work), mayContinue);
            work += links.work(); if (links.portals() == null) return 0;
            destinationLinks = links.portals(); return 0;
        }
        work++;
        if (destinationPortal == destinationLinks.size()) { nextDestinationDirection(); return 0; }
        return destinationLinks.get(destinationPortal++).toComponent() == goal.component() ? 1 : 0;
    }
    private void clearDestinationProbe() {
        destinationProbe = null;
        destinationHasIncoming = false;
        destinationNode = destinationEdge = destinationPortal = 0;
        destinationDirection = -1;
        destinationLinks = null;
    }
    private void nextDestinationDirection() {
        destinationDirection++; destinationPortal = 0; destinationLinks = null;
    }
    private void expandStep() {
        var candidate = expanding;
        var local = region(candidate.node().tile());
        // A certified long edge can select an as-yet unbuilt region. Its
        // builder may spend the final unit; keep expansion pending in that case.
        if (local == null || terminal != null || work >= turnLimit) return;
        if (!expansionObserved) { observeFrontier(local.tile, expandingReverse); expansionObserved = true; }
        if (macroDirection < 4) {
            work++;
            var shortcut = candidate.node().component() == 0
                    ? PedestrianOpenRegionShortcut.find(geometry, local.tile, macroDirection) : java.util.Optional.<PedestrianOpenRegionShortcut.Proof>empty();
            macroDirection++;
            shortcut.ifPresent(proof -> {
                for (var tile : proof.covered()) { observeTile(tile); forwardFacts.put(tile, dependencies.get(tile)); }
                expansionExits.put(new Node(proof.target(), 0), new Edge(candidate.node(), proof));
            });
            return;
        }
        if (expansionDirection < 0) {
            work++;
            var transitions = expandingReverse ? local.incomingTransitions(candidate.node().component()) : local.transitions(candidate.node().component());
            if (transitions != null) {
                if (expansionNode == transitions.size()) { expansionDirection = 0; return; }
                var edge = transitions.get(expansionNode++);
                recordPortal(candidate, local, local.surface(edge.from()), local.surface(edge.to()));
                return;
            }
            if (local.componentCount() == 1 || expansionNode == local.size()) { expansionDirection = 0; return; }
            // Uncompiled images have no reverse component index. Scan their
            // original directed edges; never invent the opposite transition.
            var outgoing = local.outgoing(expansionNode);
            if (expansionEdge == outgoing.size()) { expansionNode++; expansionEdge = 0; return; }
            var exit = local.surface(expansionNode); var entrance = local.surface(outgoing.get(expansionEdge++));
            if (local.component(expandingReverse ? entrance : exit) == candidate.node().component()
                    && local.component(exit) != local.component(entrance)) recordPortal(candidate, local, exit, entrance);
            return;
        }
        var bounds = geometry.bounds();
        if (expansionDirection < 4) {
            int direction = expansionDirection;
            // If this known component never reaches the border, a neighboring
            // interior cannot supply an edge. Its graph need not be built.
            if ((local.boundaryMask(candidate.node().component()) & (1 << direction)) == 0) {
                work++; nextDirection(); return;
            }
            int tileX = local.tile.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
            int tileZ = local.tile.z() + (direction == 3 ? 1 : direction == 1 ? -1 : 0);
            int minX = Math.multiplyExact(tileX, PedestrianRegion.SIDE), minZ = Math.multiplyExact(tileZ, PedestrianRegion.SIDE);
            if (minX >= bounds.maxXExclusive() || minX + PedestrianRegion.SIDE <= bounds.minX()
                    || minZ >= bounds.maxZExclusive() || minZ + PedestrianRegion.SIDE <= bounds.minZ()) {
                work++; nextDirection(); return;
            }
            var neighbour = region(new PedestrianRegion.Tile(tileX, tileZ));
            if (neighbour == null || work >= turnLimit) return;
            if (expansionLinks == null) {
                observeFrontier(neighbour.tile, expandingReverse);
                var links = regionCache.boundary(geometry, expandingReverse ? neighbour : local, expandingReverse ? local : neighbour, Math.toIntExact(turnLimit - work), mayContinue);
                work += links.work(); if (links.portals() == null) return;
                expansionLinks = links.portals(); return;
            }
            work++;
            if (expansionPortal == expansionLinks.size()) { nextDirection(); return; }
            var portal = expansionLinks.get(expansionPortal++);
            if ((expandingReverse ? portal.toComponent() : portal.fromComponent()) == candidate.node().component())
                recordPortal(candidate, neighbour, portal.exit(), portal.entrance());
            return;
        }
        // At most one exit per bounded component. Stable ordering keeps map iteration irrelevant.
        if (publishingExits == null) publishingExits = expansionExits.entrySet().stream().sorted(Comparator
                    .comparing((Map.Entry<Node, Edge> value) -> value.getKey().tile())
                    .thenComparingInt(value -> value.getKey().component())).toList();
        work++;
        if (publication < publishingExits.size()) {
            var entry = publishingExits.get(publication++);
            Node node = entry.getKey(); var edge = entry.getValue();
            int penalty = Math.addExact(geometry.traversalPenalty(edge.exit()), geometry.traversalPenalty(edge.entrance()));
            maximumPortalPenalty = Math.max(maximumPortalPenalty, penalty);
            if (penalty > 0) penalizedPortals++;
            // Regional spans are tiles; soft penalties are cell-step costs.
            // Keep both g and h in cell units, as local search/refinement do.
            int nextDistance = Math.addExact(candidate.distance(), Math.addExact(Math.multiplyExact(edge.span(), PedestrianRegion.SIDE), penalty));
            var distances = expandingReverse ? reverseDistance : distance;
            if (distances.getOrDefault(node, Integer.MAX_VALUE) <= nextDistance) return;
            if (!distances.containsKey(node) && distance.size() + reverseDistance.size() >= MAX_NODES) {
                finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "REGIONAL_NODE_SAFETY_LIMIT"); return;
            }
            distances.put(node, nextDistance);
            if (expandingReverse) { next.put(node, edge); reverseQueue.add(reverseCandidate(node, nextDistance)); }
            else { previous.put(node, edge); queue.add(candidate(node, nextDistance)); }
            considerMeeting(node);
            return;
        }
        if (expandingReverse) reverseExpanded++; else forwardExpanded++;
        expanding = null; expansionExits.clear(); publishingExits = null;
    }
    private void recordPortal(Candidate candidate, PedestrianRegion neighbour, SurfaceAnchor exit, SurfaceAnchor entrance) {
        Node node = new Node(neighbour.tile, neighbour.component(expandingReverse ? exit : entrance));
        var edge = new Edge(candidate.node(), exit, entrance); Edge prior = expansionExits.get(node);
        if (prior == null || portalScore(edge) < portalScore(prior)) expansionExits.put(node, edge);
    }
    private Candidate reverseCandidate(Node node, int distance) {
        var origin = PedestrianRegion.Tile.at(start);
        long heuristic = (Math.abs((long) node.tile().x() - origin.x()) + Math.abs((long) node.tile().z() - origin.z())) * PedestrianRegion.SIDE;
        return new Candidate(node, distance, distance + heuristic);
    }
    private void considerMeeting(Node node) {
        var forward = distance.get(node); var backward = reverseDistance.get(node);
        if (forward == null || backward == null) return;
        long cost = (long) forward + backward;
        if (cost < bestCost) { bestCost = cost; bestMeeting = node; }
    }
    private void beginMeeting() { rewind = bestMeeting; suffixCursor = bestMeeting; }
    private void observeFrontier(PedestrianRegion.Tile tile, boolean reverse) {
        observeTile(tile);
        (reverse ? reverseFacts : forwardFacts).put(tile, dependencies.get(tile));
        var image = regions.get(tile);
        if (image != null && image.unknown()) { if (reverse) reverseUnknown = true; else forwardUnknown = true; }
    }
    private PedestrianRouteResult exhaustedFrontier(boolean reverse) {
        var facts = reverse ? reverseFacts : forwardFacts;
        boolean incomplete = (reverse ? reverseUnknown : forwardUnknown) || !missingTargets.isEmpty();
        if (incomplete) {
            var missing = new LinkedHashSet<>(missingTargets);
            for (var tile : facts.keySet()) {
                var image = regions.get(tile);
                if (image == null || !image.unknown()) continue;
                for (var point : image.missingGeometry(targets.getFirst().y())) {
                    if (missing.size() >= 512) break;
                    missing.add(point);
                }
                if (missing.size() >= 512) break;
            }
            missingGeometry = Set.copyOf(missing);
            return finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, "REGIONAL_FRONTIER_NEEDS_GEOMETRY");
        }
        var revision = geometry.regionalRevision();
        if (revision.isPresent()) regionCache.reachability.remember((reverse ? reverseDistance : distance).keySet(), reverse,
                new PedestrianRegionDependencies(geometry.bounds(), revision.orElseThrow().scope(), revision.orElseThrow().geometryScope(), facts));
        return finish(PedestrianRouteResult.Status.NO_PATH, reverse ? "CLOSED_REVERSE_REGIONAL_COMPONENT" : "CLOSED_FORWARD_REGIONAL_COMPONENT");
    }
    /** Warm membership lookup only; never builds images ahead of a cheap local
     * route. After endpoint preparation the same check serves a cold query. */
    private boolean sharedReachability() {
        var first = regions.get(PedestrianRegion.Tile.at(start));
        if (first == null) first = regionCache.completed(geometry, PedestrianRegion.Tile.at(start));
        if (first == null || first.component(start) < 0) return false;
        var nodes = new HashSet<Node>();
        for (var goal : targets) {
            var tile = PedestrianRegion.Tile.at(goal); var image = regions.get(tile);
            if (image == null) image = regionCache.completed(geometry, tile);
            if (image == null || image.component(goal) < 0) return false;
            nodes.add(new Node(tile, image.component(goal)));
        }
        var proof = regionCache.reachability.blocking(geometry, new Node(first.tile, first.component(start)), nodes);
        if (proof.isEmpty()) return false;
        dependencies.putAll(proof.orElseThrow().dependencies().revisions());
        observeTile(first.tile); for (var node : nodes) observeTile(node.tile());
        work++; finish(PedestrianRouteResult.Status.NO_PATH, "SHARED_REGIONAL_CLOSURE"); return true;
    }
    private void nextDirection() {
        expansionDirection++; expansionPortal = 0; expansionLinks = null;
    }
    private long portalScore(Edge edge) {
        return goalBounds.distance(edge.entrance().x(), edge.entrance().z())
                + Math.abs((long) edge.exit().x() - start.x()) + Math.abs((long) edge.exit().z() - start.z())
                + geometry.traversalPenalty(edge.exit()) + geometry.traversalPenalty(edge.entrance());
    }
    private Candidate candidate(Node node, int distance) {
        return new Candidate(node, distance, distance + regionalHeuristic(node.tile()));
    }
    private long regionalHeuristic(PedestrianRegion.Tile tile) {
        return Math.multiplyExact(distanceToTarget(tile), PedestrianRegion.SIDE);
    }
    private PedestrianItineraryCache.Portal forwardEdge(int index) { return itinerary.get(index); }
    private PedestrianRouteResult unavailable(String reason) {
        if (unknown && nearestUnknown != null) missingGeometry = frontierKnowledge();
        if (!missingTargets.isEmpty()) {
            var missing = new LinkedHashSet<>(missingTargets);
            for (var point : missingGeometry) {
                if (missing.size() >= 512) break;
                missing.add(point);
            }
            missingGeometry = Set.copyOf(missing);
            unknown = true;
        }
        return finish(unknown ? PedestrianRouteResult.Status.UNKNOWN_GEOMETRY : PedestrianRouteResult.Status.NO_PATH, reason);
    }
    /** A distant estimate can keep exploring known alternatives while the host
     * observes a front that is no longer advancing toward the destination. */
    synchronized Optional<BlockPosition> surveyAhead() {
        if (terminal != null || !extent.estimateOnly() || !initialized || itinerary != null || rewind != null
                || nearestUnknown == null || geometry.regionalRevision().isEmpty()
                || work - frontierLastAdvanced < 16L * MIN_SLICE_WORK) return Optional.empty();
        if (frontierSuggestion.isPresent()) return frontierSuggestion;
        long original = distanceToTarget(PedestrianRegion.Tile.at(start));
        long remaining = distanceToTarget(nearestUnknown.tile);
        // An unknown exit close to departure can block the whole known basin.
        // Stalled search work, not a fraction of the journey already covered,
        // justifies one bounded observation. Do not speculate behind the origin.
        if (original < 16 || remaining > original) return Optional.empty();
        frontierSuggestion = frontierKnowledge().stream().min(Comparator
                .comparingLong((BlockPosition point) -> goalBounds.distance(point.x(), point.z()))
                .thenComparingInt(BlockPosition::x).thenComparingInt(BlockPosition::z).thenComparingInt(BlockPosition::y));
        return frontierSuggestion;
    }

    private Set<io.farfrontier.palemirror.frontier.v3.model.BlockPosition> frontierKnowledge() {
        int elevation = targets.getFirst().y();
        var primary = nearestUnknown.missingGeometry(elevation);
        if (!extent.estimateOnly() || primary.size() >= 512) return primary;
        // A long estimate already examined these two neighboring approaches.
        // Publish both observation dependencies in one pass so one blocked
        // survey cannot force an otherwise identical regional flood.
        var center = nearestUnknown.tile;
        var order = Comparator.comparingLong((PedestrianRegion.Tile tile) -> distanceToTarget(tile)).thenComparing(Comparator.naturalOrder());
        PedestrianRegion.Tile alternative = null;
        long cutoff = distanceToTarget(center) + 1;
        for (int dx = -2; dx <= 2; dx++) {
            int radius = 2 - Math.abs(dx);
            for (int dz = -radius; dz <= radius; dz++) {
                var tile = new PedestrianRegion.Tile(center.x() + dx, center.z() + dz);
                var region = regions.get(tile);
                if (region != null && region != nearestUnknown && region.unknown() && distanceToTarget(tile) <= cutoff
                        && (alternative == null || order.compare(tile, alternative) < 0)) alternative = tile;
            }
        }
        if (alternative == null) return primary;
        var missing = new LinkedHashSet<>(primary);
        for (var point : regions.get(alternative).missingGeometry(elevation)) {
            if (missing.size() >= 512) break;
            missing.add(point);
        }
        return Set.copyOf(missing);
    }

    private long distanceToTarget(PedestrianRegion.Tile tile) {
        return goalTiles.distance(tile.x(), tile.z());
    }
    /** Both local and regional endpoint waits must address the observation which can resume them. */
    private PedestrianRouteResult endpointKnowledgeWait() {
        var missing = new java.util.HashSet<io.farfrontier.palemirror.frontier.v3.model.BlockPosition>();
        for (var endpoint : multipleTargets() ? List.of(start) : List.of(start, target)) {
            if (geometry.knowsSupport(endpoint) && geometry.clearanceKnown(endpoint)) continue;
            var facts = geometry.missingGeometry(endpoint);
            if (facts.isEmpty()) missing.add(endpoint.support()); else missing.addAll(facts);
        }
        missingGeometry = missing.stream().sorted(java.util.Comparator
                .comparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::x)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::y)
                .thenComparingInt(io.farfrontier.palemirror.frontier.v3.model.BlockPosition::z))
                .limit(512).collect(java.util.stream.Collectors.toUnmodifiableSet());
        return finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, "ENDPOINT_LEVEL_NOT_KNOWN");
    }
    private PedestrianRouteResult knowledgeWait(PedestrianLocalSearch search, String reason) {
        missingGeometry = search.missingGeometry();
        return finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, reason);
    }
    private PedestrianRouteResult finishLocal(List<SurfaceAnchor> path, String reason) {
        target = path.getLast();
        if (!extent.estimateOnly()) {
            route.addAll(path);
            return finish(PedestrianRouteResult.Status.FOUND, reason);
        }
        terminalProof = Map.copyOf(proofDependencies(path));
        terminal = new PedestrianRouteResult(PedestrianRouteResult.Status.ESTIMATED, List.of(), work, regions.size(),
                reason, java.util.Optional.of(new PedestrianRouteEstimate(start, target, path.size() - 1L)));
        return terminal;
    }

    private PedestrianRouteResult finish(PedestrianRouteResult.Status status, String reason) { terminal = extent.limit(result(status, reason)); return terminal; }
    private PedestrianRouteResult result(PedestrianRouteResult.Status status, String reason) {
        if (status == PedestrianRouteResult.Status.PLANNING && topologyPermitNeeded && !currentHeavyPermit) reason = "PLANNING_HEAVY_CAPACITY";
        return new PedestrianRouteResult(status, status == PedestrianRouteResult.Status.FOUND || status == PedestrianRouteResult.Status.SEGMENT_READY
                ? route : List.of(), work, regions.size(), reason, java.util.Optional.empty(),
                status == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY ? missingGeometry : java.util.Set.of(),
                status == PedestrianRouteResult.Status.SEGMENT_READY ? java.util.Optional.of(target) : java.util.Optional.empty());
    }
}
