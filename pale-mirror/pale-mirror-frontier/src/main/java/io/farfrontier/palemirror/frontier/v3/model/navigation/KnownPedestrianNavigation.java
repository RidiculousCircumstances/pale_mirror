package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.Optional;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedPedestrianApproach;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrap;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.TraversalCapability;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** One known-route boundary for local and distant goals; never reads loaded blocks or awards arrival. */
public final class KnownPedestrianNavigation {
    private KnownPedestrianNavigation() { }
    private static final java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> AIR =
            java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.AIR);
    private static final java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> SOLID =
            java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell.SOLID);

    /** Knowledge, body admission and adjacent edges consume the same captured
     * support. Keep their derived result together, local to this immutable view;
     * no neighbourhood/version hashing or authority crosses to another reader. */
    private record BodyObservation(boolean known, List<NavigationContact> contacts) { }
    private static final class Bodies {
        private final NavigationCollisionView source;
        private final BoundedValueMemo<SurfaceAnchor, BodyObservation> observations = BoundedValueMemo.readMostly(8_192);
        Bodies(NavigationCollisionView source) { this.source = source; }
        BodyObservation at(SurfaceAnchor support) {
            var retained = observations.getIfPresent(support);
            return retained != null ? retained : observations.get(support, () -> observe(support));
        }
        private BodyObservation observe(SurfaceAnchor support) {
            var cell = source.cell(support.support());
            if (cell.isEmpty()) return new BodyObservation(false, List.of());
            var value = cell.orElseThrow();
            // The raw provider uses the ordinary centred body, with no passage
            // operation. For a full cube, known() and contacts() ask exactly
            // the same standing volume; evaluate it once, including UNKNOWN.
            if (value.shape().equals(NavigationShape.FULL)) {
                double x = support.x() + .5, y = support.y() + 1.0, z = support.z() + .5;
                var clear = NavigationBodyGeometry.clearance(source, UnitNavigationProfile.VILLAGER, x, y, z);
                return new BodyObservation(clear != NavigationBodyGeometry.Clearance.UNKNOWN,
                        clear == NavigationBodyGeometry.Clearance.CLEAR && value.supportSafe()
                                ? List.of(new NavigationContact(support, x, y, z)) : List.of());
            }
            // Partial/protruding/multi-height supports retain the full existing
            // rules. In particular, known clearance does not grant a contact.
            return new BodyObservation(NavigationBodyGeometry.known(source, support, UnitNavigationProfile.VILLAGER),
                    NavigationBodyGeometry.contacts(source, support, UnitNavigationProfile.VILLAGER, .5, .5));
        }
    }

    /** Immutable provider columns, below body/profile and task policy. Retention
     * belongs to this captured view; a successor cannot inherit unknown facts. */
    private static final class Columns {
        private static final class Column {
            volatile List<SurfaceAnchor> surfaces;
            volatile byte detailed;
        }
        private final BoundedPedestrianApproach.SurveyedSurface source;
        private final io.farfrontier.palemirror.frontier.v3.model.BoundedLongMemo<Column> retained =
                new io.farfrontier.palemirror.frontier.v3.model.BoundedLongMemo<>(8_192);
        Columns(BoundedPedestrianApproach.SurveyedSurface source) { this.source = source; }
        private Column at(int x, int z) {
            long key = ((long) x << 32) | (z & 0xffffffffL);
            var column = retained.get(key);
            if (column == null) { column = new Column(); retained.put(key, column); }
            return column;
        }
        List<SurfaceAnchor> surfacesAt(int x, int z) {
            var column = at(x, z); var surfaces = column.surfaces;
            if (surfaces == null) { surfaces = List.copyOf(source.surfacesAt(x, z)); column.surfaces = surfaces; }
            return surfaces;
        }
        boolean detailedAt(int x, int z) {
            var column = at(x, z); byte detailed = column.detailed;
            if (detailed == 0) { detailed = (byte) (source.detailedCollisionAt(x, z) ? 2 : 1); column.detailed = detailed; }
            return detailed == 2;
        }
    }

    public static final class RouteUnavailable extends IllegalArgumentException {
        private final PedestrianRouteResult.Status status;
        private final boolean awaitable;
        public RouteUnavailable(String detail) { this(PedestrianRouteResult.Status.NO_PATH, detail); }
        public RouteUnavailable(PedestrianRouteResult.Status status, String detail) { this(status, detail, status == PedestrianRouteResult.Status.PLANNING); }
        public RouteUnavailable(PedestrianRouteResult result) { this(result.status(), result.reason(), result.awaitable()); }
        private RouteUnavailable(PedestrianRouteResult.Status status, String detail, boolean awaitable) { super(detail); this.status = status; this.awaitable = awaitable; }
        public PedestrianRouteResult.Status status() { return status; }
        public boolean awaitable() { return awaitable; }
    }

    public static List<SurfaceAnchor> route(FrontierBootstrap bootstrap, SurfaceAnchor start, MovementOrder order,
                                            Set<BlockPosition> occupied,
                                            BoundedPedestrianApproach.SurveyedSurface surveyed) {
        Objects.requireNonNull(bootstrap, "known navigation bootstrap");
        Objects.requireNonNull(start, "known navigation start");
        Objects.requireNonNull(order, "known navigation order");
        occupied = Set.copyOf(Objects.requireNonNull(occupied, "known navigation occupancy"));
        Objects.requireNonNull(surveyed, "known navigation survey");
        if (order.capability() != TraversalCapability.PEDESTRIAN)
            throw new IllegalArgumentException("known pedestrian navigation cannot change actor capability");
        if (!bootstrap.bounds().contains(start.support()))
            throw new RouteUnavailable("known pedestrian start is outside the retained world");
        PedestrianRouteGeometry geometry = geometry(bootstrap, occupied, surveyed);
        return route(geometry, start, order);
    }

    public static PedestrianRouteGeometry geometry(FrontierBootstrap bootstrap, Set<BlockPosition> occupied,
                                                    BoundedPedestrianApproach.SurveyedSurface surveyed) {
        return geometry(bootstrap, occupied, surveyed, new Object());
    }
    public static PedestrianRouteGeometry geometry(FrontierBootstrap bootstrap, Set<BlockPosition> occupied,
                                                    BoundedPedestrianApproach.SurveyedSurface surveyed, Object version) {
        return geometry(bootstrap, occupied, surveyed, version, java.util.Optional.empty());
    }
    public static PedestrianRouteGeometry geometry(FrontierBootstrap bootstrap, Set<BlockPosition> occupied,
            BoundedPedestrianApproach.SurveyedSurface surveyed, Object version,
            java.util.Optional<PedestrianGeometryRevision> regionalRevision) {
        var hard = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet.copyOf(occupied);
        var preferences = io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianPreferences.of(bootstrap);
        Objects.requireNonNull(regionalRevision);
        var columns = new Columns(surveyed);
        var collisions = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView() {
            // Immutable survey/obstacle inputs. Cross-view cell reuse requires
            // the same exact local proof; changed known or missing facts cannot
            // inherit the previous region's verdict.
            private final SectionNavigationCells cells = regionalRevision.isPresent()
                    ? new SectionNavigationCells(this::read, regionalRevision.orElseThrow(), bootstrap.bounds()) : null;
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> cell(BlockPosition position) {
                return cells == null ? read(position) : cells.cell(position);
            }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> cell(int x, int y, int z) {
                return cells == null ? read(new BlockPosition(x, y, z)) : cells.cell(x, y, z);
            }
            private java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> read(BlockPosition position) {
                if (!bootstrap.bounds().contains(position) || !surveyed.blockKnown(position)) return java.util.Optional.empty();
                var observed = surveyed.collisionAt(position);
                if (observed.isPresent()) return observed;
                boolean solid = hard.contains(position) || columns.surfacesAt(position.x(), position.z()).stream()
                        .anyMatch(surface -> surface.support().equals(position));
                return solid ? SOLID : AIR;
            }
            @Override public boolean detailedAt(int x, int z) { return columns.detailedAt(x, z); }
        };
        return new PedestrianRouteGeometry() {
            private final Bodies bodies = new Bodies(collisions);
            @Override public Optional<PedestrianGeometryExport> nativeInput() {
                return Optional.of(PedestrianGeometryExport.raw(this, NavigationObstacleView.indexed(hard), position -> {
                    var facts = surveyed.blockFacts(position);
                    var cell = !bootstrap.bounds().contains(position) || !facts.known() ? Optional.<NavigationCell>empty() : facts.collision();
                    if (cell.isEmpty() && bootstrap.bounds().contains(position) && facts.known()) {
                        boolean solid = hard.contains(position) || columns.surfacesAt(position.x(), position.z()).stream()
                                .anyMatch(surface -> surface.support().equals(position));
                        cell = solid ? SOLID : AIR;
                    }
                    return new NavigationBlockFacts(cell, facts.known(), facts.excluded());
                }));
            }
            @Override public java.util.Optional<PedestrianKnownRegionCoverage> knownRegionCoverage() { return surveyed.knownRegionCoverage(); }
            @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView> collisions() { return java.util.Optional.of(collisions); }
            @Override public Object version() { return version; }
            @Override public java.util.Optional<PedestrianGeometryRevision> regionalRevision() { return regionalRevision; }
            @Override public io.farfrontier.palemirror.frontier.v3.model.WorldBounds bounds() { return bootstrap.bounds(); }
            @Override public java.util.OptionalInt uniformSupport(io.farfrontier.palemirror.frontier.v3.model.WorldBounds area) {
                return io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationRegionCoverage.intersects(hard.regions(), area)
                        ? java.util.OptionalInt.empty() : surveyed.uniformSupport(area);
            }
            @Override public SurfaceAnchor supportAt(int x, int z) { return surveyed.at(x, z); }
            @Override public int traversalPenalty(SurfaceAnchor surface) {
                return preferences.penalty(surface.support());
            }
            @Override public List<SurfaceAnchor> surfacesAt(int x, int z) { return columns.surfacesAt(x, z); }
            @Override public boolean supportColumnKnown(int x,int z) { return surveyed.supportColumnKnown(x,z); }
            @Override public boolean blocked(SurfaceAnchor surface) {
                return supportExcluded(surface) || !clearBody(surface);
            }
            @Override public boolean supportExcluded(SurfaceAnchor surface) {
                return surveyed.excluded(surface);
            }
            @Override public boolean clearBody(SurfaceAnchor surface) {
                if (collisions.detailedAt(surface.x(), surface.z())) return !bodies.at(surface).contacts().isEmpty();
                return clearanceKnown(surface) && !hard.contains(surface.support().offset(0, 1, 0))
                        && !hard.contains(surface.support().offset(0, 2, 0)) && surfacesAt(surface.x(), surface.z()).stream()
                        .noneMatch(other -> other.y() > surface.y() && other.y() <= surface.y() + 2);
            }
            @Override public boolean supportAvailable(SurfaceAnchor surface) { return !surveyed.excluded(surface); }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) {
                return collisions.detailedAt(surface.x(), surface.z())
                        ? bodies.at(surface).known()
                        : surveyed.clearanceKnown(surface);
            }
            @Override public java.util.Set<BlockPosition> missingGeometry(SurfaceAnchor surface) {
                if (collisions.detailedAt(surface.x(), surface.z())) return io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry
                        .missing(collisions, surface, UnitNavigationProfile.VILLAGER);
                var missing = new java.util.HashSet<BlockPosition>();
                for (int y = 0; y <= 2; y++) {
                    var position = surface.support().offset(0, y, 0);
                    if (!surveyed.blockKnown(position)) missing.add(position);
                }
                return java.util.Set.copyOf(missing);
            }
            @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
                if (!collisions.detailedAt(from.x(), from.z()) && !collisions.detailedAt(to.x(), to.z()))
                    return PedestrianRouteGeometry.super.canTraverse(from, to);
                if (Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) != 1
                        || !supportAvailable(from) || !supportAvailable(to)) return false;
                if (!io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.contactHeightsMayJoin(
                        collisions, UnitNavigationProfile.VILLAGER, from, to)) return false;
                for (var origin : bodies.at(from).contacts())
                    for (var target : bodies.at(to).contacts())
                        if (io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.traversable(collisions, UnitNavigationProfile.VILLAGER, origin, target)) return true;
                return false;
            }
            @Override public boolean blockKnown(BlockPosition position) { return surveyed.blockKnown(position); }
        };
    }

    /** Geometry identity binds reusable search evidence, independently of caller/task identity. */
    public static List<SurfaceAnchor> route(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order) {
        return route(geometry, start, order, false);
    }

    /** Admission may wait for runtime-owned work; readiness never grants arrival or authority. */
    public static List<SurfaceAnchor> plannedRoute(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order) {
        return route(geometry, start, order, true);
    }

    /** A proven itinerary with only its nearest bounded part refined. The original order stays current. */
    public static List<SurfaceAnchor> plannedSegment(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order) {
        return route(geometry, start, order, true, false, PedestrianRouteExtent.ACTIVITY_SEGMENT);
    }

    /** Geometry-only admission: no fictitious actor/order is needed to request a supported leg. */
    public static List<SurfaceAnchor> plannedBetween(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return plannedToAny(PedestrianRouteRequest.of(geometry, start, target));
    }

    public static List<SurfaceAnchor> plannedToAny(PedestrianRouteRequest request) {
        var result = queryBetween(request);
        if (result.awaitable()) PedestrianRoutePlanning.await(request);
        if (result.status() != PedestrianRouteResult.Status.FOUND)
            throw new RouteUnavailable(result);
        return result.route();
    }

    /** Whole-journey geometry for provisioning. It is not one TimedKnownRoute leg;
     * the movement owner still refines and executes bounded segments. */
    public static PedestrianPathProof plannedItinerary(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        var result = completeBetween(geometry, start, target);
        if (result.awaitable()) PedestrianRoutePlanning.await(PedestrianRouteRequest.of(geometry, start, target));
        return itinerary(start, target, result);
    }

    /** Regional connectivity for alternative ranking. Never exposes cells to a movement executor. */
    public static PedestrianRouteEstimate estimateBetween(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        var result = PedestrianRoutePlanning.query(geometry, start, target, PedestrianRouteExtent.ESTIMATE);
        if (result.awaitable())
            PedestrianRoutePlanning.await(PedestrianRouteRequest.of(geometry, start, target, PedestrianRouteExtent.ESTIMATE));
        return estimate(start, target, result);
    }
    private static PedestrianRouteEstimate estimate(SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteResult result) {
        if (result.status() != PedestrianRouteResult.Status.ESTIMATED) throw new RouteUnavailable(result);
        var estimate = result.estimate().orElseThrow();
        if (!estimate.origin().equals(start) || !estimate.destination().equals(target))
            throw new IllegalArgumentException("planner returned an estimate with foreign endpoints");
        return estimate;
    }
    private static PedestrianPathProof itinerary(SurfaceAnchor start, SurfaceAnchor target, PedestrianRouteResult result) {
        if (result.status() != PedestrianRouteResult.Status.FOUND) throw new RouteUnavailable(result);
        if (!result.route().getFirst().equals(start) || !result.route().getLast().equals(target))
            throw new IllegalArgumentException("planner returned an itinerary with foreign endpoints");
        return PedestrianPathProof.from(result.route());
    }
    /** One bounded set of already-selected independent legs, not speculative alternative fan-out. */
    public static List<PedestrianRouteEstimate> estimateBatch(List<PedestrianRouteLeg> legs,
            java.util.function.Function<SurfaceAnchor, PedestrianRouteGeometry> geometries) {
        return batch(legs, geometries, PedestrianRouteExtent.ESTIMATE,
                (leg, result) -> estimate(leg.origin(), leg.destination(), result));
    }
    public static List<PedestrianPathProof> plannedItineraryBatch(List<PedestrianRouteLeg> legs,
            java.util.function.Function<SurfaceAnchor, PedestrianRouteGeometry> geometries) {
        return batch(legs, geometries, PedestrianRouteExtent.COMPLETE,
                (leg, result) -> itinerary(leg.origin(), leg.destination(), result));
    }
    private static <T> List<T> batch(List<PedestrianRouteLeg> legs,
            java.util.function.Function<SurfaceAnchor, PedestrianRouteGeometry> geometries, PedestrianRouteExtent extent,
            java.util.function.BiFunction<PedestrianRouteLeg, PedestrianRouteResult, T> decode) {
        Objects.requireNonNull(geometries); legs = List.copyOf(legs);
        if (legs.isEmpty() || legs.size() > 32) throw new IllegalArgumentException("unbounded pedestrian calculation batch");
        var results = new java.util.ArrayList<T>(); var waits = new java.util.ArrayList<PedestrianRouteRequest>();
        RouteUnavailable waiting = null;
        for (var leg : legs) {
            var geometry = Objects.requireNonNull(geometries.apply(leg.origin()));
            var result = PedestrianRoutePlanning.query(geometry, leg.origin(), leg.destination(), extent);
            if (result.awaitable()) waits.add(PedestrianRouteRequest.of(geometry, leg.origin(), leg.destination(), extent));
            try { results.add(decode.apply(leg, result)); }
            catch (RouteUnavailable unavailable) {
                if (unavailable.status() != PedestrianRouteResult.Status.PLANNING
                        && unavailable.status() != PedestrianRouteResult.Status.UNKNOWN_GEOMETRY) throw unavailable;
                if (waiting == null) waiting = unavailable;
            }
        }
        if (waiting != null) {
            // A terminal refusal of another leg must not retain unrelated waits.
            waits.forEach(PedestrianRoutePlanning::await); throw waiting;
        }
        return List.copyOf(results);
    }

    /** Calculation result only. An alternatives owner decides which unresolved requests actually block its result. */
    private static PedestrianRouteResult completeBetween(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return completeRoute(PedestrianRouteRequest.of(geometry, start, target));
    }

    private static PedestrianRouteResult completeRoute(PedestrianRouteRequest request) {
        if (!request.extent().equals(PedestrianRouteExtent.COMPLETE))
            throw new IllegalArgumentException("route must reach one of the requested endpoints");
        var result = PedestrianRoutePlanning.query(request);
        if (result.status() == PedestrianRouteResult.Status.FOUND && (result.route().isEmpty()
                || !result.route().getFirst().equals(request.start()) || !request.targets().contains(result.route().getLast())))
            throw new IllegalArgumentException("planner returned a route with foreign endpoints");
        return result;
    }

    public static PedestrianRouteResult queryBetween(PedestrianRouteGeometry geometry, SurfaceAnchor start, SurfaceAnchor target) {
        return queryBetween(PedestrianRouteRequest.of(geometry, start, target));
    }

    static PedestrianRouteResult queryBetween(PedestrianRouteRequest request) {
        var result = request.extent().equals(PedestrianRouteExtent.COMPLETE) ? completeRoute(request) : PedestrianRoutePlanning.query(request);
        if (result.status() == PedestrianRouteResult.Status.ESTIMATED) {
            var estimate = result.estimate().orElseThrow();
            if (!request.extent().estimateOnly() || !estimate.origin().equals(request.start())
                    || !request.targets().contains(estimate.destination()))
                throw new IllegalArgumentException("regional estimate has another origin or destination");
        }
        if ((result.status() == PedestrianRouteResult.Status.FOUND || result.status() == PedestrianRouteResult.Status.SEGMENT_READY)
                && (!result.route().getFirst().equals(request.start())
                    || result.destination().filter(request.targets()::contains).isEmpty()
                    || result.status() == PedestrianRouteResult.Status.SEGMENT_READY && result.route().size() != request.extent().maximumSurfaces()))
            throw new IllegalArgumentException("approach result has another origin, destination or detail horizon");
        if (result.status() == PedestrianRouteResult.Status.FOUND && result.route().size() > TimedKnownRoute.MAX_SURFACES)
            return new PedestrianRouteResult(PedestrianRouteResult.Status.SAFETY_LIMIT, List.of(), result.workUnits(), result.regions(),
                    "ADMISSION_ROUTE_EXCEEDS_BOUNDED_LEG: surfaces=" + result.route().size() + " start=" + request.start() + " target=" + result.route().getLast());
        return result;
    }
    public static PedestrianRouteResult approach(PedestrianRouteRequest request) {
        var result = queryBetween(request);
        if (result.awaitable()) PedestrianRoutePlanning.await(request);
        if (result.status() != PedestrianRouteResult.Status.FOUND && result.status() != PedestrianRouteResult.Status.SEGMENT_READY)
            throw new RouteUnavailable(result);
        return result;
    }

    public static PedestrianRouteEstimate estimateToAny(PedestrianRouteRequest request) {
        var result = queryBetween(request);
        if (result.awaitable()) PedestrianRoutePlanning.await(request);
        if (result.status() != PedestrianRouteResult.Status.ESTIMATED) throw new RouteUnavailable(result);
        return result.estimate().orElseThrow();
    }

    /** Read-only diagnostics can use retained search evidence, never enqueue or finish a calculation. */
    public static List<SurfaceAnchor> retainedRoute(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order) {
        return route(geometry, start, order, true, true);
    }

    /** Reuse supported accepted geometry; an advisory hint grants neither movement nor arrival. */
    public static List<SurfaceAnchor> plannedRoute(PedestrianRouteGeometry geometry, SurfaceAnchor start,
                                                  MovementOrder order, List<SurfaceAnchor> hint) {
        return plannedRoute(geometry, start, order, hint, false);
    }
    public static List<SurfaceAnchor> plannedSegment(PedestrianRouteGeometry geometry, SurfaceAnchor start,
                                                    MovementOrder order, List<SurfaceAnchor> hint) {
        return plannedRoute(geometry, start, order, hint, true);
    }
    private static List<SurfaceAnchor> plannedRoute(PedestrianRouteGeometry geometry, SurfaceAnchor start,
                                                   MovementOrder order, List<SurfaceAnchor> hint, boolean segment) {
        Objects.requireNonNull(hint);
        if (order.capability() != TraversalCapability.PEDESTRIAN)
            throw new IllegalArgumentException("known pedestrian navigation cannot change actor capability");
        if (hint.size() > TimedKnownRoute.MAX_SURFACES)
            throw new IllegalArgumentException("known route hint exceeds bounded movement geometry");
        List<SurfaceAnchor> best = null;
        for (var target : order.legalStations()) {
            int goal = hint.indexOf(target);
            if (goal < 0) continue;
            int join = -1;
            long nearest = Long.MAX_VALUE;
            for (int index = 0; index <= goal; index++) {
                var candidate = hint.get(index);
                long distance = Math.abs((long) start.x() - candidate.x()) + Math.abs((long) start.z() - candidate.z());
                if ((distance == 0 && start.equals(candidate) || PedestrianEdge.adjacent(start, candidate))
                        && distance < nearest) { join = index; nearest = distance; }
            }
            if (join < 0) continue;
            var candidate = new java.util.ArrayList<SurfaceAnchor>();
            if (!start.equals(hint.get(join))) candidate.add(start);
            candidate.addAll(hint.subList(join, goal + 1));
            if (candidate.size() > TimedKnownRoute.MAX_SURFACES) continue;
            // A changed surface invalidates this optimization, not the semantic order.
            if (!PedestrianPathValidation.supportsRoute(geometry, candidate)) continue;
            // An old advisory stripe through furniture must not bypass current route preferences.
            if (candidate.subList(1, Math.max(1, candidate.size()-1)).stream().anyMatch(p -> geometry.traversalPenalty(p) > 0)) continue;
            if (candidate.size() > 1) new PedestrianRouteReceipt(candidate);
            if (best == null || routeCost(geometry, candidate) < routeCost(geometry, best)) best = List.copyOf(candidate);
        }
        return best != null ? best : segment ? plannedSegment(geometry, start, order) : plannedRoute(geometry, start, order);
    }

    private static List<SurfaceAnchor> route(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order, boolean deferredPlanning) {
        return route(geometry, start, order, deferredPlanning, false);
    }

    private static List<SurfaceAnchor> route(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order,
            boolean deferredPlanning, boolean retainedOnly) {
        return route(geometry, start, order, deferredPlanning, retainedOnly, PedestrianRouteExtent.COMPLETE);
    }
    private static List<SurfaceAnchor> route(PedestrianRouteGeometry geometry, SurfaceAnchor start, MovementOrder order,
            boolean deferredPlanning, boolean retainedOnly, PedestrianRouteExtent extent) {
        Objects.requireNonNull(geometry); Objects.requireNonNull(start); Objects.requireNonNull(order);
        if (order.capability() != TraversalCapability.PEDESTRIAN)
            throw new IllegalArgumentException("known pedestrian navigation cannot change actor capability");
        if (!geometry.bounds().contains(start.support()) || geometry.clearanceKnown(start) && geometry.blocked(start))
            throw new RouteUnavailable("known pedestrian start has no clear support/body column");
        List<SurfaceAnchor> best = null;
        PedestrianRouteResult deferred = null;
        PedestrianRouteResult failure = null;
        var pendingRequests = new java.util.ArrayList<PedestrianRouteRequest>();
        boolean calculating = false;
        for (SurfaceAnchor station : order.legalStations().stream().sorted(java.util.Comparator.comparingInt(geometry::traversalPenalty)).toList()) {
            if (!geometry.bounds().contains(station.support()) || geometry.clearanceKnown(station) && geometry.blocked(station)) continue;
            // Explore one unresolved alternative at a time. Still inspect every
            // retained result: an already proven alternative must not wait for it.
            if (deferredPlanning && !retainedOnly && (best != null || calculating)
                    && PedestrianRoutePlanning.peek(geometry, start, station, extent).isEmpty()) continue;
            PedestrianRouteResult result = retainedOnly ? PedestrianRoutePlanning.peek(geometry, start, station, extent)
                    .orElseGet(() -> new PedestrianRouteResult(PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                            List.of(), 0, 0, "ROUTE_NOT_CALCULATED"))
                    : deferredPlanning ? PedestrianRoutePlanning.query(geometry, start, station, extent)
                        : PedestrianRoutePlanning.calculate(geometry, start, station);
            calculating |= result.status() == PedestrianRouteResult.Status.PLANNING;
            if (result.awaitable())
                pendingRequests.add(PedestrianRouteRequest.of(geometry, start, station, extent));
            if (result.status() == PedestrianRouteResult.Status.FOUND || result.status() == PedestrianRouteResult.Status.SEGMENT_READY) {
                List<SurfaceAnchor> candidate = result.route();
                if (!candidate.getFirst().equals(start) || candidate.size() > extent.maximumSurfaces()
                        || result.status() == PedestrianRouteResult.Status.FOUND && !candidate.getLast().equals(station)
                        || result.status() == PedestrianRouteResult.Status.SEGMENT_READY
                            && (extent.equals(PedestrianRouteExtent.COMPLETE) || candidate.size() != extent.maximumSurfaces()))
                    throw new IllegalArgumentException("planner returned foreign route endpoints or detail horizon");
                if (best == null || routeCost(geometry, candidate) < routeCost(geometry, best)) best = candidate;
            } else {
                failure = result;
                if (result.status() != PedestrianRouteResult.Status.NO_PATH) deferred = result;
            }
        }
        if (best == null && deferred != null) {
            if (!retainedOnly) pendingRequests.forEach(PedestrianRoutePlanning::await);
            throw new RouteUnavailable(deferred);
        }
        if (best == null) throw new RouteUnavailable(failure == null ? "NO_CLEAR_DECLARED_STATION"
                : failure.reason() + "; start=" + start + "; goals=" + order.legalStations());
        return best;
    }

    private static int routeCost(PedestrianRouteGeometry geometry, List<SurfaceAnchor> path) {
        int cost = 0;
        for (int i=1; i<path.size(); i++) cost = Math.addExact(cost, geometry.traversalCost(path.get(i-1), path.get(i)));
        return cost;
    }

    /** Validate accepted evidence, not optimality: replay never needs a planner/cache. */
    public static boolean supportsRoute(PedestrianRouteGeometry geometry, List<SurfaceAnchor> route) {
        if (route.isEmpty()) return false;
        for (var surface : route) if (!geometry.bounds().contains(surface.support())
                || !geometry.knowsSupport(surface) || geometry.blocked(surface)) return false;
        for (int index = 1; index < route.size(); index++)
            if (!geometry.canTraverse(route.get(index - 1), route.get(index))) return false;
        return true;
    }
    public static void requireRoute(PedestrianRouteGeometry geometry, List<SurfaceAnchor> route) {
        if (!PedestrianPathValidation.supportsRoute(geometry, route)) requireRouteExact(geometry, route);
    }
    /** The complete replay checker, also used for a failed proof's exact diagnosis. */
    static void requireRouteExact(PedestrianRouteGeometry geometry, List<SurfaceAnchor> route) {
        if (route.isEmpty()) throw new IllegalArgumentException("accepted pedestrian route is empty");
        for (SurfaceAnchor surface : route) {
            if (!geometry.bounds().contains(surface.support()) || geometry.blocked(surface)
                    || !geometry.knowsSupport(surface))
                throw new IllegalArgumentException("accepted pedestrian route differs from current known geometry at " + surface);
        }
        for (int index = 1; index < route.size(); index++)
            if (!geometry.canTraverse(route.get(index - 1), route.get(index)))
                throw new IllegalArgumentException("accepted pedestrian route has no clear transition at " + route.get(index));
    }

}
