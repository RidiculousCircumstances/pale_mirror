package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Queue;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianReachability.Node;

/** Resumable region/portal search. Each advance has a deterministic work bound, not a timer. */
public final class HierarchicalPedestrianSearch implements PedestrianSearchCursor {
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
                        java.util.Optional<PedestrianOpenRegionShortcut.Proof> shortcut,Optional<WaterCrossing> water) {
        Edge(Node previous, SurfaceAnchor exit, SurfaceAnchor entrance) { this(previous, exit, entrance, java.util.Optional.empty(),Optional.empty()); }
        Edge(Node previous, PedestrianOpenRegionShortcut.Proof shortcut) { this(previous, shortcut.exit(), shortcut.entrance(), java.util.Optional.of(shortcut),Optional.empty()); }
        Edge(Node previous,WaterCrossing water){this(previous,water.entry().support(),water.exit().support(),Optional.empty(),Optional.of(water));}
        int span() { return shortcut.map(PedestrianOpenRegionShortcut.Proof::span).orElse(1); }
        int cost(){return water.map(crossing->Math.addExact(PedestrianRegion.SIDE,(int)Math.ceil(crossing.travelCost(2))))
                .orElseGet(()->Math.multiplyExact(span(),PedestrianRegion.SIDE));}
    }
    private PedestrianRouteGeometry geometry;
    private final PedestrianRegionCache regionCache;
    private final SurfaceAnchor start;
    private final List<SurfaceAnchor> targets;
    private SurfaceAnchor target;
    private final PedestrianLocalSearch.GoalBounds goalBounds, goalTiles;
    private final Map<Node, List<SurfaceAnchor>> regionalTargets = new HashMap<>();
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
    private final PriorityQueue<Candidate> deferred = new PriorityQueue<>(ORDER), reverseDeferred = new PriorityQueue<>(ORDER);
    private final PedestrianSearchWindow window;
    private Iterator<Candidate> windowCandidates;
    private boolean windowReverse;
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
    private record Uncertain(PedestrianRegionFrontiers.Gap gap, boolean reverse, long estimate) { }
    private final PriorityQueue<Uncertain> uncertainty = new PriorityQueue<>(Comparator.comparingLong(Uncertain::estimate)
            .thenComparingInt(value -> value.gap().candidate().x()).thenComparingInt(value -> value.gap().candidate().z())
            .thenComparingInt(value -> value.gap().candidate().y()));
    private PedestrianRegionFrontiers.Cursor expansionKnowledge;
    private PedestrianRegionFrontiers.Result expansionProof;
    private boolean expansionCrossingFallback;
    private List<PedestrianRegionFrontiers.Gap> expansionGaps;
    private PedestrianRegionFrontiers.Gap expansionBestGap;
    private int expansionGap;
    private boolean expansionKnowledgeReady;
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
    private final PedestrianGeographicSurface geographicSurface;
    private PedestrianGeographicGuidance geographicGuidance;
    private boolean geographicGuidanceTried;
    private long geographicGuidanceWork, geographicForecastColumns;
    private Map<String,Object> geographicGuidanceDiagnostic = Map.of();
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
    private java.util.function.BooleanSupplier mayContinue = () -> true;
    private PedestrianRegion.Refinement sharedLocal;
    private PedestrianPlaceSearch placeSearch;
    private PedestrianPlaceConnections.Search placeConnections;
    private HierarchicalPedestrianSearch exactPlaceFallback;
    private long placePreparationWork;
    private long placeProbeWork = -1;
    private PedestrianLocalSearch localSearch;
    private PedestrianLocalSearch reverseLocalSearch;
    private PedestrianCorridorJoin corridorJoin;
    private final PedestrianCorridorCache corridors;
    private final PedestrianRouteExtent extent;
    private final Optional<UnitNavigationProfile> swimmingProfile;
    private WaterRegionConnections waterConnections;
    private WaterCrossing pendingWater;
    private boolean waterComplete;
    private Optional<WaterCrossing> nextWater=Optional.empty();
    private long waterWork,waterLinks;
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
    private PedestrianSectorSearch sectorSearch;
    private int upperAttemptRegions = -1;
    private long upperAttemptPublication = -1;
    private long retentionBeforeSectors;
    private boolean sectorWitnessReady;
    private boolean itineraryPublished, itineraryPrepared;
    private java.util.Optional<PedestrianItineraryCache.Prepared> preparedItinerary = java.util.Optional.empty();
    private Map<PedestrianRegion.Tile, Object> terminalProof, itineraryProof;
    private PedestrianKnowledgeRefresh knowledgeRefresh;
    private int sectorRefreshes;
    private Iterator<Edge> knowledgeEdges;
    private Iterator<Uncertain> knowledgeGaps;
    private Iterator<Node> knowledgeNodes;
    private boolean knowledgeReverse, knowledgeApplied, knowledgeRestart, knowledgeDamaged;
    private DamagedTree forwardRepair, reverseRepair;
    /** Retain only root-connected witnesses. Build child indexes once, then
     * remove damaged subtrees with bounded work in each search direction. */
    private final class DamagedTree {
        private final Map<Node, Integer> costs;
        private final Map<Node, Edge> parents;
        private final Map<Node, List<Node>> children = new HashMap<>();
        private final Set<Node> removed = new HashSet<>();
        private final Queue<Node> pending = new ArrayDeque<>();
        private final Iterator<Map.Entry<Node, Edge>> edges;
        private final Iterator<Node> seeds;
        private Iterator<Node> descendants = Collections.emptyIterator();
        private int phase;
        DamagedTree(Map<Node, Integer> costs, Map<Node, Edge> parents) {
            this.costs = costs; this.parents = parents;
            edges = parents.entrySet().iterator(); seeds = costs.keySet().iterator();
        }
        private void invalidate(Node node) { if (removed.add(node)) pending.add(node); }
        boolean advance(long limit) {
            while (work < limit && mayContinue.getAsBoolean()) {
                work++;
                if (phase == 0) {
                    if (!edges.hasNext()) { phase++; continue; }
                    var entry = edges.next(); var edge = entry.getValue();
                    children.computeIfAbsent(edge.previous(), ignored -> new ArrayList<>()).add(entry.getKey());
                    if (damaged(edge, knowledgeRefresh)) invalidate(entry.getKey());
                } else if (phase == 1) {
                    if (!seeds.hasNext()) { phase++; continue; }
                    var node = seeds.next(); if (knowledgeRefresh.affected.contains(node.tile())) invalidate(node);
                } else {
                    if (descendants.hasNext()) { invalidate(descendants.next()); continue; }
                    var node = pending.poll(); if (node == null) return true;
                    costs.remove(node); parents.remove(node);
                    descendants = children.getOrDefault(node, List.of()).iterator();
                }
            }
            return false;
        }
    }
    private PedestrianCalculationMemory.Read preparedRead;
    private PedestrianRegionDependencies preparedDependencies;
    private boolean coverageChecked;
    private boolean componentReuseChecked;
    private int endpointsChecked;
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
        this(request, regionCache, corridors, itineraries, PedestrianGeographicSurface.NONE);
    }
    HierarchicalPedestrianSearch(PedestrianRouteRequest request, PedestrianRegionCache regionCache,
            PedestrianCorridorCache corridors, PedestrianItineraryCache itineraries, PedestrianGeographicSurface geographicSurface) {
        this.geographicSurface = Objects.requireNonNull(geographicSurface);
        geometry = request.geometry();
        swimmingProfile=geometry.nativeInput().flatMap(PedestrianGeometryExport::profile)
                .filter(profile->profile.capabilities().contains(io.farfrontier.palemirror.frontier.v3.model.TraversalCapability.SWIMMING));
        start = request.start();
        targets = request.targets();
        target = request.multipleTargets() ? null : request.target();
        goalBounds = PedestrianLocalSearch.GoalBounds.covering(targets);
        goalTiles = goalBounds.tiles();
        window = new PedestrianSearchWindow(geometry.bounds(), start, targets);
        this.regionCache = Objects.requireNonNull(regionCache);
        this.corridors = corridors;
        this.extent = request.extent();
        compactTopology = request.usesCompactTopology();
        this.itineraries = itineraries;
        if (geometry instanceof PedestrianPlaceGeometry places) {
            placeSearch = new PedestrianPlaceSearch(places, start, targets, extent.discovery(), surface -> observeTile(PedestrianRegion.Tile.at(surface)));
            placeConnections = PedestrianPlaceConnections.search(places, start, targets,
                    surface -> observeTile(PedestrianRegion.Tile.at(surface)));
        }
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

    /** Called only in a calculation grant, never by the Minecraft diagnostic reader. */
    public Map<String, Object> inspectConnectivity() {
        if (exactPlaceFallback != null) {
            var refined = new LinkedHashMap<>(exactPlaceFallback.inspectConnectivity());
            refined.put("localPlaceStage", "EXACT_REFINEMENT"); refined.put("placePreparationWork", placePreparationWork);
            return Map.copyOf(refined);
        }
        if (sectorSearch != null) return Map.of("state", "CAPTURED", "phase", progress().phase(),
                "start", start, "targets", targets.stream().limit(32).toList(), "work", work,
                "calculationIdentity", System.identityHashCode(this), "sectorRefreshes", sectorRefreshes, "sector", sectorSearch.inspectConnectivity());
        var image = new LinkedHashMap<>(PedestrianSearchInspection.capture(geometry, start, targets, regions, distance, reverseDistance,
                destination, bestMeeting, head(queue.peek()), head(reverseQueue.peek()),
                expanding == null ? null : expanding.node(), regionCache, work));
        image.put("calculationIdentity",System.identityHashCode(this)); image.put("phase",progress().phase());
        if(swimmingProfile.isPresent()){image.put("waterWork",waterWork);image.put("waterLinks",waterLinks);}
        image.put("regionalWindow", window.diagnostic(deferred.size(), reverseDeferred.size()));
        image.put("geographicGuidanceWork", geographicGuidanceWork);
        image.put("geographicForecastColumns", geographicForecastColumns);
        image.put("geographicGuidance", geographicGuidance == null ? geographicGuidanceDiagnostic : geographicGuidance.diagnostic());
        image.put("deferredForwardHead", head(deferred.peek())); image.put("deferredReverseHead", head(reverseDeferred.peek()));
        return Map.copyOf(image);
    }
    private static Map<String, Object> head(Candidate value) {
        return value == null ? Map.of() : Map.of("node", value.node(), "g", value.distance(), "h", value.estimate() - value.distance());
    }

    public synchronized long workUnits() { return work; }
    @Override public synchronized long retainedMemoryEstimate() {
        long labels = (long) distance.size() + reverseDistance.size() + previous.size() + next.size()
                + queue.size() + reverseQueue.size() + deferred.size() + reverseDeferred.size();
        long own = 192L * labels + 64L * (regions.size() + dependencies.size() + route.size())
                + (finalizing == null ? 0 : finalizing.retainedBytes())
                + (expansionProof == null ? 0 : expansionProof.weight()) + window.retainedBytes() + (geographicGuidanceDiagnostic.isEmpty() ? 0 : 16384)
                + (geographicGuidance == null ? 0 : geographicGuidance.retainedBytes())
                + (waterConnections == null ? 0 : waterConnections.retainedBytes())
                + (swimmingProfile.isEmpty()?0:previous.values().stream().mapToLong(edge->edge.water().map(value->64L*value.water().size()).orElse(0L)).sum()
                    + next.values().stream().mapToLong(edge->edge.water().map(value->64L*value.water().size()).orElse(0L)).sum());
        if (exactPlaceFallback != null)
            return own + Math.max(retainedTopologyBytes, exactPlaceFallback.retainedMemoryEstimate());
        long payload = placeSearch == null ? retainedTopologyBytes : Math.max(retainedTopologyBytes, placeSearch.retainedBytes());
        return own + payload + (sectorSearch == null ? 0 : sectorSearch.retainedMetadataBytes());
    }
    /** Captured on the calculation lane, never by taking a live worker lock
     * from Minecraft. Work here excludes prior discarded search generations. */

    public synchronized Progress progress() {
        if (exactPlaceFallback != null) {
            var child = exactPlaceFallback.progress();
            String phase = terminal == null ? "PLACE_REFINED:" + child.phase() : "TERMINAL:" + terminal.status() + ":PLACE_REFINED";
            return child.wrapped(phase, work);
        }
        String phase = terminal != null ? "TERMINAL:" + terminal.status()
                : finalizing != null ? "COMPOSED_ROUTE_NORMALIZATION"
                : placeConnections != null ? "PLACE_CONNECTIONS"
                : placeSearch != null && localSearch == null && reverseLocalSearch == null ? placeSearch.phase()
                : sharedLocal != null ? "LOCAL"
                : corridorJoin != null ? "CORRIDOR_JOIN" : itineraryJoin != null && warmItinerary ? "ITINERARY_JOIN"
                : localSearch != null || reverseLocalSearch != null ? "LOCAL"
                : itineraryJoin != null ? "ITINERARY_JOIN"
                : geographicGuidance != null && !geographicGuidance.regionalPreparation() ? "GEOGRAPHIC_GUIDANCE" : !initialized ? "ENDPOINT_REGIONS"
                : sectorSearch != null && !sectorWitnessReady ? "SECTOR_CONNECTIVITY"
                : itinerary != null ? "REFINEMENT" : rewind != null ? "REWIND"
                : windowCandidates != null ? "REGIONAL_WINDOW_WIDENING" : "REGIONAL_EXPANSION";
        var frontier = expanding != null ? expanding : queue.peek();
        return new Progress(phase, work, regionCount(), (placeSearch == null ? distance.size() + reverseDistance.size() : placeSearch.nodes()), queue.size() + reverseQueue.size() + deferred.size() + reverseDeferred.size(), refinement,
                itinerary == null ? 0 : itinerary.size(), route.size(), expansionDirection, expansionPortal,
                optimisticWork, uncertainty.size(), itineraryJoin != null, retainedTopologyBytes,
                frontier == null ? 0 : frontier.node().tile().x(), frontier == null ? 0 : frontier.node().tile().z(),
                frontier == null ? -1 : frontier.distance(), frontier == null ? -1 : frontier.estimate() - frontier.distance(),
                maximumPortalPenalty, penalizedPortals, reverseDistance.size(), reverseQueue.size() + reverseDeferred.size(), forwardExpanded, reverseExpanded, expanding != null && expandingReverse,
                lowerBound(queue, deferred), lowerBound(reverseQueue, reverseDeferred),
                sectorSearch == null ? 0 : sectorSearch.sectors(), sectorSearch == null ? 0 : sectorSearch.areas(),
                sectorSearch == null ? 0 : sectorSearch.queued(), sectorSearch == null ? 0 : sectorSearch.work());
    }
    /** Only an initial pair of bounded local searches may use lightweight retention.
     * Once shared/regional state has been touched, keep the conservative full
     * reservation even if that hint later fails and its field is cleared. */
    public synchronized boolean lightweightRetention() {
        if (exactPlaceFallback != null) return exactPlaceFallback.lightweightRetention();
        if (placeConnections != null) return placeConnections.retainedBytes() <= LIGHT_TOPOLOGY_BYTES;
        if (placeSearch != null) return localSearch != null || reverseLocalSearch != null || !placeSearch.needsHeavy();
        return compactTopology ? !detailedRetention && retainedTopologyBytes <= LIGHT_TOPOLOGY_BYTES : !heavyRetention;
    }
    public synchronized boolean finished() { return terminal != null; }
    public synchronized PedestrianRegionDependencies dependencies() {
        if (preparedDependencies != null) return preparedDependencies;
        if (exactPlaceFallback != null) {
            var child = exactPlaceFallback.dependencies(); var revision = geometry.regionalRevision();
            return new PedestrianRegionDependencies(geometry.bounds(), revision.map(PedestrianGeometryRevision::scope).orElse(geometry),
                    revision.map(PedestrianGeometryRevision::geometryScope).orElse(geometry), child.revisions(), child.coverage());
        }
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
        if (exactPlaceFallback != null) return exactPlaceFallback.dependencies().revisions();
        if (terminal == null) return dependencies;
        return switch (terminal.status()) {
            case FOUND, SEGMENT_READY -> {
                if (terminalProof == null) {
                    var proof = new java.util.HashMap<>(terminal.waterCrossing().isPresent()?dependencies:proofDependencies(terminal.route()));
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
        if(itinerary.stream().anyMatch(portal->portal.water().isPresent()))return itineraryProof=Map.copyOf(dependencies);
        var surfaces = new ArrayList<SurfaceAnchor>(); surfaces.add(start); surfaces.add(target);
        for (var portal : itinerary) { surfaces.add(portal.exit()); surfaces.add(portal.entrance()); }
        itineraryProof = Map.copyOf(proofDependencies(surfaces));
        return itineraryProof;
    }

    /** Assemble immutable positive proofs on the calculation side. A compatible
     * rebase preserves all surveyed tokens; neither terminal route nor itinerary
     * changes afterward. Publication need not rescan their surfaces on the owner.
     */
    public synchronized void preparePublication() {
        if (exactPlaceFallback != null) exactPlaceFallback.preparePublication();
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
    public synchronized java.util.Optional<PedestrianCalculationMemory.Read> preparedRead() { return java.util.Optional.ofNullable(preparedRead); }
    private Map<PedestrianRegion.Tile, Object> proofDependencies(List<SurfaceAnchor> surfaces) {
        var proof = new LinkedHashMap<PedestrianRegion.Tile, Object>();
        for (var surface : surfaces) {
            var tile = PedestrianRegion.Tile.at(surface);
            proof.put(tile, Objects.requireNonNull(dependencies.get(tile), "route proof lacks surveyed region"));
        }
        return proof;
    }

    /** Rebase only untouched surveyed dependencies. Future expansion consumes the new immutable view. */
    public synchronized boolean rebase(PedestrianRouteGeometry current) {
        if (knowledgeRefresh != null) return false;
        if (!compatible(current)) return false;
        geometry = current;
        if(waterConnections!=null)waterConnections.rebase(current);
        if (placeConnections != null) placeConnections.rebase(((PedestrianPlaceGeometry) current).source());
        if (placeSearch != null) placeSearch.rebase((PedestrianPlaceGeometry) current);
        if (exactPlaceFallback != null && !exactPlaceFallback.rebase(((PedestrianPlaceGeometry) current).source())) return false;
        if (sectorSearch != null) {
            if (sectorSearch.dependenciesMatch(current)) sectorSearch.rebase(current);
            else { discardUpper(); sectorRefreshes++; }
        }
        var localGeometry = new PedestrianCompiledGeometry(current, regionCache);
        if (localSearch != null) localSearch.rebase(localGeometry);
        if (reverseLocalSearch != null) reverseLocalSearch.rebase(localGeometry);
        if (corridorJoin != null) corridorJoin.rebase(current);
        if (itineraryJoin != null) itineraryJoin.rebase(current);
        return true;
    }
    @Override public synchronized boolean restartRequired() {
        return knowledgeRestart || exactPlaceFallback != null && exactPlaceFallback.restartRequired();
    }
    @Override public synchronized boolean resumeKnowledge(PedestrianRouteGeometry current) {
        if (knowledgeRefresh != null || knowledgeRestart) return false;
        var before = geometry.regionalRevision(); var after = current.regionalRevision();
        if (!geometry.bounds().equals(current.bounds()) || before.isEmpty() || after.isEmpty()
                || !before.orElseThrow().scope().equals(after.orElseThrow().scope())
                || before.orElseThrow().baseline() != after.orElseThrow().baseline()
                || !before.orElseThrow().geometryScope().equals(after.orElseThrow().geometryScope())) return false;
        if (exactPlaceFallback != null) {
            if (!(current instanceof PedestrianPlaceGeometry places) || !exactPlaceFallback.resumeKnowledge(places.source())) return false;
            geometry = current; terminal = null; preparedRead = null; preparedDependencies = null; terminalProof = null;
            return true;
        }
        if (sectorSearch != null && !sectorWitnessReady) discardUpper();
        if (!initialized || sectorSearch != null || itinerary != null || rewind != null || suffixCursor != null || !missingTargets.isEmpty()
                || terminal != null && terminal.status() != PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) return false;
        knowledgeRefresh = new PedestrianKnowledgeRefresh(geometry, current, regionCache, regions, dependencies, compactTopology);
        terminal = null; preparedRead = null; preparedDependencies = null; terminalProof = null;
        return true;
    }

    private static boolean damaged(Edge edge, PedestrianKnowledgeRefresh refresh) {
        return edge.shortcut().map(proof -> proof.covered().stream().anyMatch(refresh.affected::contains)).orElse(false)
                || edge.shortcut().isEmpty() && !refresh.next.canTraverse(edge.exit(), edge.entrance());
    }

    /** All image/edge checks and queue repair run inside normal worker grants. */
    private boolean refreshKnowledge(long limit) {
        var refresh = knowledgeRefresh;
        if (!refresh.finished()) work += refresh.advance(Math.toIntExact(limit - work), mayContinue);
        if (!refresh.finished()) return false;
        knowledgeDamaged |= refresh.refused();
        if (knowledgeEdges == null && !knowledgeApplied) {
            knowledgeEdges = java.util.stream.Stream.concat(previous.values().stream(), next.values().stream()).iterator();
        }
        while (!knowledgeApplied && work < limit && mayContinue.getAsBoolean() && knowledgeEdges.hasNext()) {
            var edge = knowledgeEdges.next(); work++;
            if (damaged(edge, refresh)) {
                knowledgeDamaged = true;
            }
        }
        if (!knowledgeApplied) {
            if (knowledgeEdges.hasNext() || work >= limit || !mayContinue.getAsBoolean()) return false;
            if (!knowledgeDamaged && retainedSurfaces + refresh.addedSurfaces() > MAX_REGIONS * PedestrianRegion.CELLS) {
                knowledgeRestart = true; return false;
            }
            if (!knowledgeDamaged && compactTopology && retainedTopologyBytes + refresh.addedBytes() > LIGHT_TOPOLOGY_BYTES && !currentHeavyPermit) {
                topologyPermitNeeded = true; return false;
            }
            if (knowledgeDamaged) {
                if (forwardRepair == null) { forwardRepair = new DamagedTree(distance, previous); reverseRepair = new DamagedTree(reverseDistance, next); }
                if (!forwardRepair.advance(limit) || !reverseRepair.advance(limit)) return false;
                for (var tile : refresh.affected) {
                    var removed = regions.remove(tile);
                    if (removed != null) {
                        retainedSurfaces -= removed.size();
                        if (compactTopology) retainedTopologyBytes -= removed.routingSummaryBytes();
                    }
                }
                queue.clear(); reverseQueue.clear(); deferred.clear(); reverseDeferred.clear();
                bestMeeting = null; bestCost = Long.MAX_VALUE;
                // Re-establish exact endpoint roots in the new component IDs.
                initialized = false; reverseStarted = false; reverseSeeds = null; destination = null;
                // Rebind every exact goal to its current component. Unaffected
                // rooted branches survive, but old target labels grant nothing.
                if (multipleTargets()) {
                    nextTarget = 0; regionalTargets.clear(); missingTargets.clear(); target = null;
                }
            } else {
                retainedSurfaces += refresh.addedSurfaces(); retainedTopologyBytes += refresh.addedBytes();
                regions.putAll(refresh.replacements);
            }
            work++; topologyPermitNeeded = false;
            geometry = refresh.next;
            var revision = geometry.regionalRevision().orElseThrow();
            dependencies.replaceAll((tile, ignored) -> revision.at(tile.x(), tile.z()));
            forwardFacts.replaceAll((tile, ignored) -> revision.at(tile.x(), tile.z()));
            reverseFacts.replaceAll((tile, ignored) -> revision.at(tile.x(), tile.z()));
            // A popped unfinished expansion must not disappear at the handoff.
            if (!knowledgeDamaged && expanding != null) (expandingReverse ? reverseQueue : queue).add(expanding);
            expanding = null; expansionExits.clear(); windowCandidates = null;
            waterConnections=null;pendingWater=null;waterComplete=false;
            expansionKnowledge = null; expansionProof = null; expansionCrossingFallback = false; expansionGaps = null; expansionLinks = null;
            expansionDirection = -1; expansionObserved = false;
            knowledgeGaps = knowledgeDamaged ? Collections.emptyIterator() : new ArrayList<>(uncertainty).iterator(); uncertainty.clear();
            forwardUnknown = reverseUnknown = unknown = false; missingGeometry = Set.of(); frontierSuggestion = Optional.empty();
            queue.removeIf(candidate -> refresh.affected.contains(candidate.node().tile()));
            reverseQueue.removeIf(candidate -> refresh.affected.contains(candidate.node().tile()));
            deferred.removeIf(candidate -> refresh.affected.contains(candidate.node().tile()));
            reverseDeferred.removeIf(candidate -> refresh.affected.contains(candidate.node().tile()));
            knowledgeNodes = distance.keySet().iterator(); knowledgeReverse = false; knowledgeApplied = true;
        }
        while (work < limit && mayContinue.getAsBoolean() && knowledgeGaps.hasNext()) {
            var gap = knowledgeGaps.next(); work++;
            if (!gap.gap().missing(geometry, gap.reverse()).isEmpty()) {
                uncertainty.add(gap);
                if (gap.reverse()) reverseUnknown = true; else forwardUnknown = true;
            }
        }
        if (knowledgeGaps.hasNext()) return false;
        while (work < limit && mayContinue.getAsBoolean()) {
            work++;
            if (!knowledgeNodes.hasNext()) {
                if (!knowledgeReverse) { knowledgeReverse = true; knowledgeNodes = reverseDistance.keySet().iterator(); continue; }
                knowledgeRefresh = null; knowledgeEdges = null; knowledgeGaps = null; knowledgeNodes = null; knowledgeApplied = knowledgeDamaged = false; forwardRepair = reverseRepair = null;
                return true;
            }
            var node = knowledgeNodes.next();
            if (!knowledgeDamaged && !refresh.affected.contains(node.tile())) continue;
            enqueue(knowledgeReverse ? reverseCandidate(node, reverseDistance.get(node)) : candidate(node, distance.get(node)), knowledgeReverse);
            if (knowledgeDamaged) considerMeeting(node);
        }
        return false;
    }
    public synchronized boolean compatible(PedestrianRouteGeometry current) {
        return incompatibility(current).isEmpty();
    }
    /** Bounded passive explanation of the exact rejected dependency. No route
     * calculation, rebase or authority is created by this diagnostic. */
    public synchronized Map<String, Object> incompatibility(PedestrianRouteGeometry current) {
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
    public synchronized java.util.concurrent.CompletableFuture<Void> preparationReadiness() { return preparationReadiness; }
    public synchronized PedestrianRouteResult advance(int budget, java.util.function.BooleanSupplier mayContinue, boolean allowHeavy) {
        if (budget < 1) throw new IllegalArgumentException("navigation slice work must be positive");
        if (preparationReadiness != null && !preparationReadiness.isDone())
            return result(PedestrianRouteResult.Status.PLANNING, "SHARED_PREPARATION_WAIT");
        preparationReadiness = null;
        try { return advanceAvailable(budget, mayContinue, allowHeavy); }
        catch (io.farfrontier.palemirror.frontier.v3.kernel.SharedPreparationLease.Pending pending) {
            work += pending.takeWork();
            preparationReadiness = pending.readiness();
            return result(PedestrianRouteResult.Status.PLANNING, "SHARED_PREPARATION_WAIT");
        }
    }
    private PedestrianRouteResult advanceAvailable(int budget, java.util.function.BooleanSupplier mayContinue, boolean allowHeavy) {
        this.mayContinue = Objects.requireNonNull(mayContinue);
        currentHeavyPermit = allowHeavy;
        turnLimit = work + budget;
        if (budget < 1) throw new IllegalArgumentException("navigation slice work must be positive");
        if (knowledgeRefresh != null) {
            long refreshLimit = work + budget;
            if (!refreshKnowledge(refreshLimit)) return result(PedestrianRouteResult.Status.PLANNING,
                    knowledgeRestart ? "KNOWLEDGE_RESTART_REQUIRED" : "KNOWLEDGE_REFRESH_IN_PROGRESS");
            budget = Math.toIntExact(refreshLimit - work);
            if (budget == 0 || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "KNOWLEDGE_REFRESHED");
        }
        if (terminal != null) return terminal;
        if (finalizing != null) return finalizeRoute(budget);
        if (placeConnections != null) {
            int spent = placeConnections.advance(budget, mayContinue, allowHeavy); work += spent;
            retainedTopologyBytes = placeConnections.retainedBytes();
            if (!placeConnections.finished()) return result(PedestrianRouteResult.Status.PLANNING,
                    retainedTopologyBytes > LIGHT_TOPOLOGY_BYTES && !allowHeavy ? "PLANNING_HEAVY_CAPACITY" : "PLACE_CONNECTIONS");
            var connected = placeConnections.result(); boolean shortened = placeConnections.shortened(); placeConnections = null;
            if (shortened) PedestrianPlaceConnections.remember(geometry, connected);
            retainedTopologyBytes = 0;
            if (connected != null) return finishLocal(connected, "CERTIFIED_PLACE_CONNECTIONS");
            budget -= spent;
            if (budget <= 0 || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "PLACE_CONNECTIONS_MISS");
        }
        if (!componentReuseChecked) {
            componentReuseChecked = true;
            var closed = swimmingProfile.isPresent()?Optional.<PedestrianRegionCache.ClosedComponent>empty():regionCache.blockingComponent(geometry, start, targets);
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
                var path = localSearch.result(); clearLocalSearches();
                return finishLocal(path, "EXACT_LOCAL_ROUTE");
            }
            if (localSearch.disconnected()&&swimmingProfile.isEmpty()) {
                regionCache.rememberClosedComponent(localSearch, dependencies());
                return finish(PedestrianRouteResult.Status.NO_PATH, "KNOWN_ISOLATED_SOURCE_COMPONENT");
            }
            if (localSearch.knowledgeBlocked()&&swimmingProfile.isEmpty()) return knowledgeWait(localSearch, "SOURCE_COMPONENT_NEEDS_GEOMETRY");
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
            if (reverseLocalSearch.disconnected()&&swimmingProfile.isEmpty()) {
                regionCache.rememberClosedComponent(reverseLocalSearch, dependencies());
                return finish(PedestrianRouteResult.Status.NO_PATH, "KNOWN_ISOLATED_TARGET_COMPONENT");
            }
            if (reverseLocalSearch.knowledgeBlocked()&&swimmingProfile.isEmpty()) return knowledgeWait(reverseLocalSearch, "TARGET_COMPONENT_NEEDS_GEOMETRY");
            reverseLocalSearch = null;
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
        }
        if (placeSearch != null || exactPlaceFallback != null) {
            PedestrianRouteResult answer;
            if (placeSearch != null) {
                if (placeProbeWork < 0) placeProbeWork = work;
                try { answer = placeSearch.advance(Math.toIntExact(limit - work), mayContinue, allowHeavy); }
                finally { work = placeProbeWork + placeSearch.work(); retainedTopologyBytes = placeSearch.retainedBytes(); }
                answer = new PedestrianRouteResult(answer.status(), answer.route(), work, answer.regions(),
                        answer.reason(), answer.estimate(), answer.missingGeometry(), answer.destination(),answer.waterCrossing());
                if (answer.status() == PedestrianRouteResult.Status.FORECAST_EXHAUSTED) {
                    // Missing semantic coverage is a precision change, never a
                    // failed business operation or a physical no-path receipt.
                    PedestrianPlaceSearch.exactRefinement();
                    placePreparationWork = work;
                    var source = ((PedestrianPlaceGeometry) geometry).source();
                    exactPlaceFallback = new HierarchicalPedestrianSearch(
                            PedestrianRouteRequest.toAny(source, start, targets, extent.discovery()), regionCache, corridors, itineraries, geographicSurface);
                    placeSearch = null; dependencies.clear(); retainedTopologyBytes = 0;
                    return result(PedestrianRouteResult.Status.PLANNING, "LOCAL_PLACE_PRECISION_REFINEMENT");
                }
            } else {
                answer = exactPlaceFallback.advance(Math.toIntExact(limit - work), mayContinue, allowHeavy);
                work = placePreparationWork + exactPlaceFallback.workUnits();
                retainedTopologyBytes = exactPlaceFallback.retainedTopologyBytes;
                preparationReadiness = exactPlaceFallback.preparationReadiness();
                answer = new PedestrianRouteResult(answer.status(), answer.route(), work, answer.regions(),
                        (answer.status() == PedestrianRouteResult.Status.PLANNING ? answer.reason() : "LOCAL_PLACE_REFINED/" + answer.reason()), answer.estimate(), answer.missingGeometry(), answer.destination(),answer.waterCrossing());
            }
            if (answer.status() != PedestrianRouteResult.Status.PLANNING) {
                if (exactPlaceFallback != null && !answer.route().isEmpty())
                    PedestrianPlaceConnections.remember(geometry, answer.route());
                terminal = answer;
                if (answer.status() == PedestrianRouteResult.Status.ESTIMATED)
                    terminalProof = Map.copyOf(exactPlaceFallback == null ? dependencies : exactPlaceFallback.dependencies().revisions());
            }
            return answer;
        }
        if (!compactTopology && !heavyRetention && !allowHeavy || topologyPermitNeeded && !allowHeavy)
            return result(PedestrianRouteResult.Status.PLANNING, "PLANNING_HEAVY_CAPACITY");
        if (itineraryJoin != null && !advanceItinerary(limit))
            return result(PedestrianRouteResult.Status.PLANNING, "ITINERARY_CONNECTION_IN_PROGRESS");
        // Upper connectivity accelerates discovery; it cannot replace a saved
        // regional frontier with a demand to prepare unrelated cold sectors.
        boolean newUpperEvidence = regions.size() != upperAttemptRegions || regionCache.sectors.publications() != upperAttemptPublication;
        if (swimmingProfile.isEmpty()&&compactTopology && !sectorWitnessReady && itinerary == null && rewind == null
                && (sectorSearch != null || newUpperEvidence && (broadDetour()
                    || regionCache.sectors.completed(geometry, PedestrianRegion.Tile.at(start))
                    && targets.stream().anyMatch(goal -> regionCache.sectors.completed(geometry, PedestrianRegion.Tile.at(goal)))))) {
            if (sharedReachability()) return terminal;
            if (sectorSearch == null) {
                sectorSearch = PedestrianSectorSearch.prepared(geometry, start, targets, regionCache);
                sectorSearch.notePreparedRegions(regions.keySet()); retentionBeforeSectors = retainedTopologyBytes;
            }
            long priorWork = sectorSearch.work();
            try { sectorSearch.advance(Math.toIntExact(limit - work), mayContinue); }
            finally {
                work += sectorSearch.work() - priorWork;
                retainedTopologyBytes = retentionBeforeSectors + sectorSearch.retainedBytes();
            }
            if (retainedTopologyBytes > LIGHT_TOPOLOGY_BYTES && !allowHeavy) {
                discardUpper(); topologyPermitNeeded = false;
                return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
            }
            topologyPermitNeeded = false;
            var prepared = sectorSearch.result();
            if (prepared == null && !sectorSearch.needsTopology())
                return result(PedestrianRouteResult.Status.PLANNING, "SECTOR_CONNECTIVITY_IN_PROGRESS");
            if (prepared != null && prepared.status() == PedestrianRouteResult.Status.FOUND) {
                dependencies.putAll(sectorSearch.dependencies());
                itinerary = prepared.itinerary(); target = prepared.target(); refinementStart = start;
                sectorWitnessReady = initialized = reverseStarted = true;
            } else {
                // An absent accelerator is neither missing world knowledge nor
                // a negative route result. Resume the same directed search now.
                discardUpper();
            }
        }
        if (!geographicGuidanceTried) {
            if (geographicGuidance == null) geographicGuidance = PedestrianGeographicGuidance.create(geometry, start, targets, geographicSurface);
            if (geographicGuidance != null) {
                int spent = geographicGuidance.advance(Math.toIntExact(limit - work), mayContinue);
                work += spent; geographicGuidanceWork += spent; geographicForecastColumns = geographicGuidance.forecastColumns();
                if (!geographicGuidance.finished()) {
                    // Regional advice is an optional producer. Its external
                    // work must not become a prerequisite of physical search.
                    // An unready future costs no further work on this grant.
                    if (!geographicGuidance.regionalPreparation())
                        return result(PedestrianRouteResult.Status.PLANNING,"GEOGRAPHIC_GUIDANCE_IN_PROGRESS");
                } else {
                    geographicGuidanceDiagnostic = geographicGuidance.diagnostic();
                    var preferred=geographicGuidance.result();
                    window.guide(preferred); geographicGuidance = null;
                    geographicGuidanceTried = true;
                    if (initialized && !preferred.isEmpty()) {
                        // Already discovered outside candidates may now belong
                        // to the advice. Reuse the sliced frontier transfer;
                        // neither queue nor an expanded component is discarded.
                        windowReverse=false; windowCandidates=deferred.iterator();
                    }
                }
            } else geographicGuidanceTried = true;
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
        }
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
        if (!reverseStarted && itinerary == null && rewind == null) {
            if (reverseSeeds == null) reverseSeeds = (multipleTargets() ? regionalTargets.keySet() : Set.of(destination)).iterator();
            while (reverseSeeds.hasNext() && work < limit && mayContinue.getAsBoolean()) {
                var goal = reverseSeeds.next(); work++;
                reverseDistance.put(goal, 0); next.remove(goal); reverseQueue.add(reverseCandidate(goal, 0));
                observeFrontier(goal.tile(), true);
            }
            if (reverseSeeds.hasNext()) return result(PedestrianRouteResult.Status.PLANNING, "REVERSE_ENDPOINTS_IN_PROGRESS");
            if (work >= limit || !mayContinue.getAsBoolean()) return result(PedestrianRouteResult.Status.PLANNING, "REVERSE_ENDPOINTS_IN_PROGRESS");
            observeFrontier(PedestrianRegion.Tile.at(start), false);
            reverseStarted = true; reverseSeeds = null;
            if (missingTargets.isEmpty() && sharedReachability()) return terminal;
        }
        while (work < limit && mayContinue.getAsBoolean() && itinerary == null && rewind == null) {
            // A proven joining edge is usable even while the current region
            // still has other sides awaiting preparation.
            if (bestMeeting != null) { beginMeeting(); break; }
            if (windowCandidates != null) { advanceWindow(limit); continue; }
            if (expanding == null) {
                if (queue.isEmpty() || reverseQueue.isEmpty()) {
                    boolean reverse = reverseQueue.isEmpty();
                    if (!(reverse ? reverseDeferred : deferred).isEmpty()) { widenWindow(); continue; }
                    return exhaustedFrontier(reverse);
                }
                if (!uncertainty.isEmpty() && uncertainty.peek().estimate() < Math.min(queue.peek().estimate(), reverseQueue.peek().estimate())) {
                    // A preferred window must not turn an available known
                    // outside detour into a premature knowledge wait.
                    long outside = minimumEstimate(deferred, reverseDeferred);
                    if (outside <= uncertainty.peek().estimate()) { widenWindow(); continue; }
                    return awaitKnowledge(uncertainty.peek());
                }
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
                expanding = candidate; expansionObserved = false;
                expansionKnowledge = null; expansionProof = null; expansionCrossingFallback = false; expansionGaps = null; expansionBestGap = null; expansionGap = 0; expansionKnowledgeReady = false;
                macroDirection = expandingReverse ? 4 : 0;
                expansionNode = expansionEdge = expansionPortal = 0;
                expansionDirection = -1; expansionLinks = null; expansionExits.clear();
                waterConnections=null;pendingWater=null;waterComplete=false;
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
                suffix.add(new PedestrianItineraryCache.Portal(edge.exit(), edge.entrance(), suffixCursor.component(), edge.previous().component(),edge.water()));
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
                    edge.previous().component(), rewind.component(),edge.water())); rewind = edge.previous(); }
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
                            regionCount(), "CONNECTED_REGIONAL_ESTIMATE", java.util.Optional.of(
                            new PedestrianRouteEstimate(start, target, estimatedEdges)));
                    return terminal;
                }
                estimatedEdges+=forwardEdge(refinement).water().map(crossing->(long)Math.ceil(crossing.travelCost(2))).orElse(1L);
                refinementStart = forwardEdge(refinement++).entrance();
                continue;
            }
            // Keep this proved regional leg until its composition is normalized.
            // Cutting inside a loop can otherwise publish a prefix that returns
            // to its own origin and repeatedly restarts the same calculation.
            if (route.size() + segment.size() > MAX_ROUTE_SURFACES)
                return finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "ROUTE_OUTPUT_SAFETY_LIMIT");
            if (route.isEmpty()) route.addAll(segment); else route.addAll(segment.subList(1, segment.size()));
            if (refinement == itinerary.size()) return finish(PedestrianRouteResult.Status.FOUND, "CONNECTED_KNOWN_ROUTE");
            if (route.size() >= MAX_ROUTE_SURFACES) return finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "ROUTE_OUTPUT_SAFETY_LIMIT");
            var edge = forwardEdge(refinement++);
            if(edge.water().isPresent()) {
                nextWater=edge.water();return finish(PedestrianRouteResult.Status.SEGMENT_READY,"KNOWN_SHORE_WATER_HANDOFF");
            }
            route.add(edge.entrance()); refinementStart = edge.entrance();
            if (!extent.equals(PedestrianRouteExtent.COMPLETE) && route.size() >= extent.maximumSurfaces())
                return finish(route.getLast().equals(target) ? PedestrianRouteResult.Status.FOUND
                        : PedestrianRouteResult.Status.SEGMENT_READY, "KNOWN_ITINERARY_SEGMENT");
        }
        if (topologyPermitNeeded && !allowHeavy) return result(PedestrianRouteResult.Status.PLANNING, "PLANNING_HEAVY_CAPACITY");
        return result(PedestrianRouteResult.Status.PLANNING, "REGIONAL_SEARCH_IN_PROGRESS");
    }

    /** Broad two-sided discovery may benefit from already prepared upper
     * connectivity. Its absence never authorizes surveying a whole sector. */
    private boolean broadDetour() {
        if (forwardExpanded < 16 || reverseExpanded < 16 || queue.size() < 16 || reverseQueue.size() < 16) return false;
        long direct = goalBounds.distance(start.x(), start.z());
        long diversion = 2L * PedestrianSectorCache.SIDE * PedestrianRegion.SIDE;
        return Math.min(queue.peek().estimate(), reverseQueue.peek().estimate()) > direct + diversion;
    }

    private void discardUpper() {
        sectorSearch = null; retainedTopologyBytes = retentionBeforeSectors;
        upperAttemptRegions = regions.size(); upperAttemptPublication = regionCache.sectors.publications();
    }

    private int regionCount() {if (exactPlaceFallback != null) return exactPlaceFallback.regionCount(); return sectorSearch == null ? regions.size() : sectorSearch.preparedRegions();}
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
                            regionalTargets.computeIfAbsent(node, ignored -> new ArrayList<>()).add(goal);
                        }
                    }
                }
            }
            nextTarget++;
            if (work == targetWork) work++;
        }
        if (regionalTargets.isEmpty()) {
            unavailable("NO_KNOWN_TARGET_SUPPORT");
            return false;
        }
        distance.put(source, 0);
        queue.add(candidate(source, 0));
        initialized = true;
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
            initialized = true;
            clearLocalSearches();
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
            regions.put(tile, built);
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
    public synchronized void prepareReuse() {
        prepareReuse(true);
    }
    public synchronized void prepareReuse(boolean allowHeavy) {
        if (exactPlaceFallback != null) { exactPlaceFallback.prepareReuse(allowHeavy); return; }
        if (placeSearch != null || terminal != null || itinerary != null || rewind != null) return;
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
    public synchronized boolean prepareSharedReuse() {
        if (exactPlaceFallback != null) return exactPlaceFallback.prepareSharedReuse();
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
                if (!multipleTargets()) { clearLocalSearches(); }
                heavyRetention = detailedRetention = true;
                var tile = PedestrianRegion.Tile.at(start);
                dependencies.put(tile, geometry.regionalRevision().map(value -> value.at(tile.x(), tile.z())).orElse(geometry.version()));
            }
        }
    }
    /** Server publication after generation/dependency checks; never called from a worker. */
    public synchronized void publishReuse() {
        if (exactPlaceFallback != null) { exactPlaceFallback.publishReuse(); return; }
        if (!itineraryPublished && itineraries != null && itinerary != null) {
            if (!itineraryPrepared) throw new IllegalStateException("itinerary publication lacks its prepared image");
            preparedItinerary.ifPresent(itineraries::publish);
            itineraryPublished = true;
        }
    }
    private void expandStep() {
        var candidate = expanding;
        var local = region(candidate.node().tile());
        // A certified long edge can select an as-yet unbuilt region. Its
        // builder may spend the final unit; keep expansion pending in that case.
        if (local == null || terminal != null || work >= turnLimit) return;
        if (!expansionObserved) { observeFrontier(local.tile, expandingReverse); expansionObserved = true; }
        if (!expansionKnowledgeReady) {
            if (expansionKnowledge == null && expansionGaps == null) {
                expansionKnowledge = regionCache.frontiers.cursor(geometry, local, candidate.node().component(), expandingReverse);
                if (dependencies.size() + expansionKnowledge.dependencies().keySet().stream().filter(tile -> !dependencies.containsKey(tile)).count()
                        > PedestrianGeometryRevision.MAX_REGIONS) {
                    finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "FRONTIER_PROOF_SAFETY_LIMIT"); return;
                }
                dependencies.putAll(expansionKnowledge.dependencies());
                (expandingReverse ? reverseFacts : forwardFacts).putAll(expansionKnowledge.dependencies());
            }
            if (expansionGaps == null) {
                var next = expansionKnowledge.advance(Math.toIntExact(turnLimit - work), mayContinue); work += next.work();
                if (next.limited()) { finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "FRONTIER_CATALOGUE_SAFETY_LIMIT"); return; }
                if (next.result() == null) return;
                expansionProof = next.result(); expansionGaps = expansionProof.gaps(); expansionKnowledge = null;
                return;
            }
            work++;
            if (expansionGap < expansionGaps.size()) {
                var gap = expansionGaps.get(expansionGap++);
                if (expansionBestGap == null || uncertainEstimate(gap, candidate.distance(), expandingReverse)
                        < uncertainEstimate(expansionBestGap, candidate.distance(), expandingReverse)) expansionBestGap = gap;
                return;
            }
            if (expansionBestGap != null) {
                uncertainty.add(new Uncertain(expansionBestGap, expandingReverse, uncertainEstimate(expansionBestGap, candidate.distance(), expandingReverse)));
                if (expandingReverse) reverseUnknown = true; else forwardUnknown = true;
            }
            expansionKnowledgeReady = true; expansionGaps = null;
            return;
        }
        if (macroDirection < 4) {
            work++;
            var shortcut = candidate.node().component() == 0
                    ? PedestrianOpenRegionShortcut.find(geometry, local.tile, macroDirection) : java.util.Optional.<PedestrianOpenRegionShortcut.Proof>empty();
            macroDirection++;
            shortcut.ifPresent(proof -> {
                for (var tile : proof.covered()) { observeTile(tile); forwardFacts.put(tile, dependencies.get(tile)); }
                publishExit(candidate, new Node(proof.target(), 0), new Edge(candidate.node(), proof));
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
            if ((local.boundaryMask(candidate.node().component()) & PedestrianRegion.boundaryBit(direction)) == 0) {
                work++; nextDirection(); return;
            }
            int tileX = local.tile.x() + (direction == 0 ? 1 : direction == 2 ? -1 : 0);
            int tileZ = local.tile.z() + (direction == 1 ? 1 : direction == 3 ? -1 : 0);
            int minX = Math.multiplyExact(tileX, PedestrianRegion.SIDE), minZ = Math.multiplyExact(tileZ, PedestrianRegion.SIDE);
            if (minX >= bounds.maxXExclusive() || minX + PedestrianRegion.SIDE <= bounds.minX()
                    || minZ >= bounds.maxZExclusive() || minZ + PedestrianRegion.SIDE <= bounds.minZ()) {
                work++; nextDirection(); return;
            }
            var proved = expansionProof != null && expansionProof.complete() && !expansionCrossingFallback ? expansionProof.crossings().get(direction) : null;
            if (proved != null && proved.isEmpty()) {
                work++; regionCache.closedBoundarySkipped(); nextDirection(); return;
            }
            var neighbour = region(new PedestrianRegion.Tile(tileX, tileZ));
            if (neighbour == null || work >= turnLimit) return;
            if (proved != null) {
                work++;
                if (expansionPortal == proved.size()) { nextDirection(); return; }
                var crossing = proved.get(expansionPortal++);
                var exit = expandingReverse ? crossing.neighbor() : crossing.reached();
                var entrance = expandingReverse ? crossing.reached() : crossing.neighbor();
                if (neighbour.component(expandingReverse ? exit : entrance) < 0) {
                    // Do not turn a mapping contradiction into a closed seam.
                    // The complete legacy boundary still has all admitted levels.
                    expansionCrossingFallback = true; expansionPortal = 0; expansionLinks = null; return;
                }
                regionCache.componentCrossingUsed(); recordPortal(candidate, neighbour, exit, entrance);
                return;
            }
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
        if(swimmingProfile.isPresent()&&!waterComplete&&!local.certifiedPlane()) {
            if(pendingWater!=null) {
                var surface=expandingReverse?pendingWater.entry().support():pendingWater.exit().support();
                var neighbour=region(PedestrianRegion.Tile.at(surface));
                if(neighbour==null||work>=turnLimit)return;
                work++;
                int component=neighbour.component(surface);
                if(component>=0){publishExit(candidate,new Node(neighbour.tile,component),new Edge(candidate.node(),pendingWater));waterLinks++;}
                pendingWater=null;return;
            }
            if(waterConnections==null)waterConnections=new WaterRegionConnections(geometry,swimmingProfile.orElseThrow(),local,
                    candidate.node().component(),expandingReverse,position->{
                        var tile=new PedestrianRegion.Tile(Math.floorDiv(position.x(),PedestrianRegion.SIDE),Math.floorDiv(position.z(),PedestrianRegion.SIDE));
                        observeFrontier(tile,expandingReverse);
                    });
            var step=waterConnections.advance(Math.toIntExact(turnLimit-work),mayContinue);work+=step.work();waterWork+=step.work();
            if(step.limited()){finish(PedestrianRouteResult.Status.SAFETY_LIMIT,"WATER_DISCOVERY_CAPACITY");return;}
            if(waterConnections.retainedBytes()>LIGHT_TOPOLOGY_BYTES){topologyPermitNeeded=true;heavyRetention=detailedRetention=true;}
            pendingWater=step.crossing().orElse(null);waterComplete=step.complete();
            if(!step.missing().isEmpty()) {
                for(var position:step.missing())if(missingTargets.size()<512)missingTargets.add(position);
                if(expandingReverse)reverseUnknown=true;else forwardUnknown=true;
            }
            return;
        }
        if (expandingReverse) reverseExpanded++; else forwardExpanded++;
        expanding = null; expansionExits.clear(); expansionProof = null;
    }
    private void recordPortal(Candidate candidate, PedestrianRegion neighbour, SurfaceAnchor exit, SurfaceAnchor entrance) {
        Node node = new Node(neighbour.tile, neighbour.component(expandingReverse ? exit : entrance));
        publishExit(candidate, node, new Edge(candidate.node(), exit, entrance));
    }
    private void publishExit(Candidate candidate, Node node, Edge edge) {
        Edge prior = expansionExits.get(node);
        if (prior != null && portalScore(prior) <= portalScore(edge)) return;
        expansionExits.put(node, edge);
        int penalty = Math.addExact(geometry.traversalPenalty(edge.exit()), geometry.traversalPenalty(edge.entrance()));
        maximumPortalPenalty = Math.max(maximumPortalPenalty, penalty);
        if (penalty > 0) penalizedPortals++;
        int nextDistance = Math.addExact(candidate.distance(), Math.addExact(edge.cost(), penalty));
        var distances = expandingReverse ? reverseDistance : distance;
        if (distances.getOrDefault(node, Integer.MAX_VALUE) <= nextDistance) return;
        if (!distances.containsKey(node) && distance.size() + reverseDistance.size() >= MAX_NODES) {
            finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "REGIONAL_NODE_SAFETY_LIMIT"); return;
        }
        distances.put(node, nextDistance);
        if (expandingReverse) next.put(node, edge); else previous.put(node, edge);
        enqueue(expandingReverse ? reverseCandidate(node, nextDistance) : candidate(node, nextDistance), expandingReverse);
        considerMeeting(node);
    }
    private void enqueue(Candidate candidate, boolean reverse) {
        (window.contains(candidate.node().tile()) ? reverse ? reverseQueue : queue
                : reverse ? reverseDeferred : deferred).add(candidate);
    }
    private static long minimumEstimate(PriorityQueue<Candidate> first, PriorityQueue<Candidate> second) {
        return Math.min(first.isEmpty() ? Long.MAX_VALUE : first.peek().estimate(),
                second.isEmpty() ? Long.MAX_VALUE : second.peek().estimate());
    }
    private static long lowerBound(PriorityQueue<Candidate> first, PriorityQueue<Candidate> second) {
        long bound = minimumEstimate(first, second); return bound == Long.MAX_VALUE ? -1 : bound;
    }
    private void widenWindow() {
        work++; window.widen(); windowReverse = false; windowCandidates = deferred.iterator();
    }
    /** Moving a saved frontier does not inspect geometry or re-expand a node.
     * The scan, including stale-entry removal, shares the caller's work grant. */
    private void advanceWindow(long limit) {
        while (work < limit && mayContinue.getAsBoolean() && windowCandidates != null) {
            work++;
            if (!windowCandidates.hasNext()) {
                if (windowReverse) windowCandidates = null;
                else { windowReverse = true; windowCandidates = reverseDeferred.iterator(); }
                continue;
            }
            var candidate = windowCandidates.next();
            var distances = windowReverse ? reverseDistance : distance;
            if (distances.getOrDefault(candidate.node(), Integer.MAX_VALUE) != candidate.distance()) windowCandidates.remove();
            else if (window.contains(candidate.node().tile())) {
                windowCandidates.remove(); (windowReverse ? reverseQueue : queue).add(candidate);
            }
        }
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
    private void beginMeeting() { rewind = bestMeeting; suffixCursor = bestMeeting; expansionProof = null; }
    private void observeFrontier(PedestrianRegion.Tile tile, boolean reverse) {
        observeTile(tile);
        (reverse ? reverseFacts : forwardFacts).put(tile, dependencies.get(tile));
    }
    private PedestrianRouteResult exhaustedFrontier(boolean reverse) {
        var facts = reverse ? reverseFacts : forwardFacts;
        boolean incomplete = (reverse ? reverseUnknown : forwardUnknown) || !missingTargets.isEmpty();
        if (incomplete) {
            var gap = uncertainty.stream().filter(value -> value.reverse() == reverse)
                    .min(Comparator.comparingLong(Uncertain::estimate));
            if (gap.isPresent()) return awaitKnowledge(gap.orElseThrow());
            missingGeometry = Set.copyOf(missingTargets);
            return finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, "REGIONAL_TARGET_NEEDS_GEOMETRY");
        }
        var revision = geometry.regionalRevision();
        if (revision.isPresent()) regionCache.reachability.remember((reverse ? reverseDistance : distance).keySet(), reverse,
                new PedestrianRegionDependencies(geometry.bounds(), revision.orElseThrow().scope(), revision.orElseThrow().geometryScope(), facts));
        return finish(PedestrianRouteResult.Status.NO_PATH, reverse ? "CLOSED_REVERSE_REGIONAL_COMPONENT" : "CLOSED_FORWARD_REGIONAL_COMPONENT");
    }
    /** Warm membership lookup only; never builds images ahead of a cheap local
     * route. After endpoint preparation the same check serves a cold query. */
    private boolean sharedReachability() {
        if(swimmingProfile.isPresent())return false; // Dry-only closures omit water links.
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
    private long uncertainEstimate(PedestrianRegionFrontiers.Gap gap, int distance, boolean reverse) {
        var tile = PedestrianRegion.Tile.at(gap.candidate());
        long remaining = reverse ? Math.abs((long) tile.x() - PedestrianRegion.Tile.at(start).x())
                + Math.abs((long) tile.z() - PedestrianRegion.Tile.at(start).z()) : distanceToTarget(tile);
        return distance + (remaining + 1) * PedestrianRegion.SIDE;
    }
    private PedestrianRouteResult awaitKnowledge(Uncertain frontier) {
        var missing = frontier.gap().missing(geometry, frontier.reverse());
        if (missing.isEmpty()) return finish(PedestrianRouteResult.Status.SAFETY_LIMIT, "FRONTIER_EVIDENCE_CHANGED");
        for (var point : missing) observeTile(PedestrianRegion.Tile.at(new SurfaceAnchor(point)));
        missingGeometry = missing;
        return finish(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY, "REACHABLE_TRANSITION_NEEDS_GEOMETRY");
    }
    private void nextDirection() {
        expansionDirection++; expansionPortal = 0; expansionLinks = null; expansionCrossingFallback = false;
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
    /** A noncompetitive gap can be observed in the background while confirmed
     * alternatives continue. The existing bounded subscriber owns that request. */
    public synchronized Optional<BlockPosition> surveyAhead() {
        if (knowledgeRefresh != null) return Optional.empty();
        if (exactPlaceFallback != null) return exactPlaceFallback.surveyAhead();
        if (terminal != null || itinerary != null || rewind != null) return Optional.empty();
        if (sectorSearch != null) {
            var candidate = sectorSearch.surveyAhead(); if (candidate.isPresent()) return candidate;
        }
        if (uncertainty.isEmpty()) return Optional.empty();
        if (frontierSuggestion.isPresent()) return frontierSuggestion;
        var next = uncertainty.peek();
        frontierSuggestion = next.gap().missing(geometry, next.reverse()).stream().min(Comparator
                .comparingInt(BlockPosition::x).thenComparingInt(BlockPosition::z).thenComparingInt(BlockPosition::y));
        return frontierSuggestion;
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
        if (placeSearch != null) PedestrianPlaceSearch.quickPath();
        target = path.getLast();
        if (reason.equals("CERTIFIED_PLACE_CONNECTIONS") || extent.estimateOnly())
            terminalProof = Map.copyOf(proofDependencies(path));
        route.addAll(path);
        return finish(PedestrianRouteResult.Status.FOUND, reason);
    }

    private PedestrianRouteResult finalizeRoute(int budget) {
        work += finalizing.advance(budget, mayContinue);
        if (!finalizing.finished()) return result(PedestrianRouteResult.Status.PLANNING, "COMPOSED_ROUTE_NORMALIZATION");
        route.clear(); route.addAll(finalizing.result()); finalizing = null;
        if (finalStatus == PedestrianRouteResult.Status.SEGMENT_READY && nextWater.isEmpty()
                && route.size() == 1 && itinerary != null && refinement <= itinerary.size())
            return result(PedestrianRouteResult.Status.PLANNING, "COMPOSED_PREFIX_REQUIRES_PROGRESS");
        if (geometry instanceof PedestrianPlaceGeometry places && !finalReason.equals("CERTIFIED_PLACE_CONNECTIONS"))
            PedestrianPlaceConnections.remember(places, route);
        terminal = extent.limit(result(finalStatus, finalReason));
        return terminal;
    }
    private PedestrianPathComposition.Finalization finalizing;
    private PedestrianRouteResult.Status finalStatus;
    private String finalReason;
    private PedestrianRouteResult finish(PedestrianRouteResult.Status status, String reason) {
        expansionProof = null;
        if (status == PedestrianRouteResult.Status.FOUND || status == PedestrianRouteResult.Status.SEGMENT_READY) {
            finalStatus = status; finalReason = reason;
            finalizing = new PedestrianPathComposition.Finalization(route);
            return finalizeRoute(Math.toIntExact(Math.max(0, turnLimit - work)));
        }
        terminal = extent.limit(result(status, reason)); return terminal;
    }
    private PedestrianRouteResult result(PedestrianRouteResult.Status status, String reason) {
        if (status == PedestrianRouteResult.Status.PLANNING && topologyPermitNeeded && !currentHeavyPermit) reason = "PLANNING_HEAVY_CAPACITY";
        return new PedestrianRouteResult(status, status == PedestrianRouteResult.Status.FOUND || status == PedestrianRouteResult.Status.SEGMENT_READY
                ? route : List.of(), work, regionCount(), reason, java.util.Optional.empty(),
                status == PedestrianRouteResult.Status.UNKNOWN_GEOMETRY ? missingGeometry : java.util.Set.of(),
                status == PedestrianRouteResult.Status.SEGMENT_READY ? java.util.Optional.of(target) : java.util.Optional.empty(),
                status == PedestrianRouteResult.Status.SEGMENT_READY ? nextWater : java.util.Optional.empty());
    }
    private void clearLocalSearches() {
        if (localSearch != null) localSearch.close();
        if (reverseLocalSearch != null) reverseLocalSearch.close();
        localSearch = null; reverseLocalSearch = null;
    }
    @Override public synchronized void close() {
        geographicGuidance = null;
        waterConnections=null;pendingWater=null;
        expansionProof = null;
        clearLocalSearches();
        if (placeSearch != null) placeSearch.close();
        if (placeConnections != null) placeConnections.close();
        if (exactPlaceFallback != null) exactPlaceFallback.close();
    }

}
