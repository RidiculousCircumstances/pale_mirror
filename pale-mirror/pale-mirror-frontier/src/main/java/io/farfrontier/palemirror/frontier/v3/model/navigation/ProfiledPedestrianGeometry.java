package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.Objects;
import java.util.Optional;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;

/** Physical-envelope decorator. Terrain and immutable obstacles remain owned by their provider. */
public final class ProfiledPedestrianGeometry implements PedestrianRouteGeometry {
    /** Rebuildable geometry-only retention ceiling, not actor positions or route authority. */
    private static final int MAX_VOLUME_RESULTS = 8_192;
    private static final java.util.concurrent.atomic.LongAdder EDGE_QUERIES = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder COMPUTATIONS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder AREA_QUERIES = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder AREA_COMPUTATIONS = new java.util.concurrent.atomic.LongAdder();
    /** Process-lifetime bounded counters only; a read never drives cache or domain decisions. */
    public record EdgeFactsDiagnostic(long queries, long computations, long areaQueries, long areaComputations) { }
    public static EdgeFactsDiagnostic edgeFactsDiagnostic() {
        return new EdgeFactsDiagnostic(EDGE_QUERIES.sum(), COMPUTATIONS.sum(), AREA_QUERIES.sum(), AREA_COMPUTATIONS.sum());
    }
    private record Volume(double x, double z, int feetY) { }
    private record StandingVolume(double x, double feetY, double z) { }
    private record StandingClearance(NavigationBodyGeometry.Clearance plain, NavigationBodyGeometry.Clearance transit) { }
    private record ColumnFacts(boolean detailed, java.util.List<SurfaceAnchor> surfaces) {
        ColumnFacts { surfaces = java.util.List.copyOf(surfaces); }
    }
    private final java.util.Map<WorldBounds, java.util.OptionalInt> planes = new java.util.LinkedHashMap<>(128, 0.75f, true);
    private final java.util.Map<Volume, Boolean> volumes = new java.util.LinkedHashMap<>(128, 0.75f, true);
    private final java.util.Map<SurfaceAnchor, Boolean> knownClearance = new java.util.LinkedHashMap<>(128, 0.75f, true);
    private final java.util.Map<StandingVolume, StandingClearance> standingClearance = new java.util.LinkedHashMap<>(128, 0.75f, true);
    private final io.farfrontier.palemirror.frontier.v3.model.BoundedLongMemo<ColumnFacts> columns =
            new io.farfrontier.palemirror.frontier.v3.model.BoundedLongMemo<>(MAX_VOLUME_RESULTS);
    private record Version(Object terrain, UnitNavigationProfile profile) { }
    private final PedestrianRouteGeometry terrain;
    private final UnitNavigationProfile profile;
    private final Optional<NavigationCollisionView> transitCollisions;
    private final NavigationObstacleView occupied;
    private final Object version;
    private final Optional<PedestrianGeometryRevision> revision;
    private final double[] poseOffsets;
    private final java.util.Map<SurfaceAnchor, java.util.List<NavigationContact>> contacts = new java.util.LinkedHashMap<>();

    public ProfiledPedestrianGeometry(PedestrianRouteGeometry terrain, UnitNavigationProfile profile,
                                      NavigationObstacleView occupied) {
        this.terrain = Objects.requireNonNull(terrain); this.profile = Objects.requireNonNull(profile);
        this.poseOffsets = NavigationBodyGeometry.poseOffsets(profile);
        this.transitCollisions = terrain.collisions().map(source -> profile.operatesPassages() ? new NavigationCollisionView() {
            public Optional<NavigationCell> cell(BlockPosition position) { return transitCell(source.cell(position)); }
            public Optional<NavigationCell> cell(int x, int y, int z) { return transitCell(source.cell(x, y, z)); }
            public boolean detailedAt(int x, int z) { return source.detailedAt(x, z); }
            public NavigationBodyFacts.Reader bodyFacts() {
                var facts = source.bodyFacts(); return facts == null ? null : facts.operated();
            }
        } : source);
        this.occupied = Objects.requireNonNull(occupied); this.version = new Version(terrain.version(), profile);
        // Regional expansion/hash depends only on immutable terrain + explicit body
        // profile, not the query, actor or live collision predicate.
        this.revision = terrain.regionalRevision().map(source -> source.profiled(profile));
    }
    private static Optional<NavigationCell> transitCell(Optional<NavigationCell> cell) {
        return cell.isPresent() && cell.orElseThrow().passageShape().isPresent()
                ? Optional.of(cell.orElseThrow().passageTransit()) : cell;
    }
    @Override public Object version() { return version; }
    @Override public Optional<PedestrianGeometryRevision> regionalRevision() { return revision; }
    @Override public java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianKnownRegionCoverage> knownRegionCoverage() { return terrain.knownRegionCoverage(); }
    @Override public WorldBounds bounds() { return terrain.bounds(); }
    @Override public java.util.OptionalInt uniformSupport(WorldBounds area) {
        // Region building, boundary connectivity and optional long open-plane
        // shortcuts ask the same captured area, including repeatedly failed proofs.
        // The complete immutable decorator owns the answer; no cross-view truth.
        AREA_QUERIES.increment();
        return remembered(planes, area, () -> {
            AREA_COMPUTATIONS.increment();
            var envelope = NavigationRegionCoverage.expanded(area, profile.footprintRadius() + 1);
            return occupied.emptyArea(envelope) ? terrain.uniformSupport(envelope) : java.util.OptionalInt.empty();
        });
    }

    @Override public SurfaceAnchor supportAt(int x, int z) { return terrain.supportAt(x, z); }
    @Override public int traversalPenalty(SurfaceAnchor surface) { return terrain.traversalPenalty(surface); }
    @Override public java.util.List<SurfaceAnchor> surfacesAt(int x, int z) { return column(x, z).surfaces(); }
    @Override public boolean supportColumnKnown(int x,int z) { return terrain.supportColumnKnown(x,z); }
    @Override public boolean supportExcluded(SurfaceAnchor surface) { return terrain.supportExcluded(surface); }
    @Override public boolean blockKnown(BlockPosition position) { return terrain.blockKnown(position); }
    @Override public Optional<NavigationCollisionView> collisions() { return terrain.collisions(); }
    private boolean detailed(SurfaceAnchor surface) {
        return column(surface.x(), surface.z()).detailed();
    }
    /** One captured column owns both its collision mode and complete vertical
     * levels. Neighbouring standing/swept poses reuse the same immutable facts,
     * within the existing column-entry bound and this view's lifetime only. */
    private ColumnFacts column(int x, int z) {
        // Lossless for both full signed int coordinates; no Minecraft height or
        // world-size assumption and no object key on a repeated body/edge read.
        long key = ((long) x << 32) | (z & 0xffffffffL);
        var retained = columns.get(key);
        if (retained != null) return retained;
        var facts = new ColumnFacts(collisions().filter(view -> view.detailedAt(x, z)).isPresent(), terrain.surfacesAt(x, z));
        columns.put(key, facts);
        return facts;
    }
    /** Both positive and missing knowledge belong only to this captured immutable geometry. */
    private static <K, V> V remembered(java.util.Map<K, V> cache, K key, java.util.function.Supplier<V> read) {
        synchronized (cache) { var prior = cache.get(key); if (prior != null) return prior; }
        V result = read.get();
        synchronized (cache) {
            if (cache.size() >= MAX_VOLUME_RESULTS && !cache.containsKey(key)) cache.remove(cache.keySet().iterator().next());
            cache.put(key, result);
        }
        return result;
    }
    private NavigationBodyGeometry.Clearance plainClearance(double x, double feetY, double z) {
        return standingClearance(x, feetY, z, false);
    }
    private NavigationBodyGeometry.Clearance transitClearance(double x, double feetY, double z) {
        return standingClearance(x, feetY, z, true);
    }
    private NavigationBodyGeometry.Clearance standingClearance(double x, double feetY, double z, boolean transit) {
        var key = new StandingVolume(x, feetY, z);
        synchronized (standingClearance) {
            var known = standingClearance.get(key);
            if (known != null) {
                var answer = transit ? known.transit() : known.plain();
                if (answer != null) return answer;
            }
        }
        var source = collisions().orElseThrow();
        var facts = source.bodyFacts();
        var shared = facts == null ? null : (transit && profile.operatesPassages() ? facts.operated() : facts).findClearance(profile, x, feetY, z);
        if (shared != null) {
            // No recording read ran on this hit. In particular, do not infer
            // that the other passage policy has the same clearance.
            synchronized (standingClearance) {
                var prior = standingClearance.get(key);
                if (standingClearance.size() >= MAX_VOLUME_RESULTS && prior == null)
                    standingClearance.remove(standingClearance.keySet().iterator().next());
                standingClearance.put(key, new StandingClearance(transit ? prior == null ? null : prior.plain() : shared,
                        transit ? shared : prior == null ? null : prior.transit()));
            }
            return shared;
        }
        // The captured body's passage capability is invariant for this whole
        // volume. A non-operator reads the raw cells directly; it must not test
        // that same capability again for every cell in the collision halo.
        boolean[] passageSensitive = profile.operatesPassages() ? new boolean[1] : null;
        NavigationCollisionView read = passageSensitive == null ? source : new NavigationCollisionView() {
            @Override public Optional<NavigationCell> cell(BlockPosition position) { return observe(source.cell(position)); }
            @Override public Optional<NavigationCell> cell(int x, int y, int z) { return observe(source.cell(x, y, z)); }
            private Optional<NavigationCell> observe(Optional<NavigationCell> cell) {
                if (cell.isPresent() && cell.orElseThrow().passageShape().isPresent())
                    passageSensitive[0] = true;
                return transit ? transitCell(cell) : cell;
            }
        };
        var answer = NavigationBodyGeometry.clearance(read, profile, x, feetY, z);
        synchronized (standingClearance) {
            var prior = standingClearance.get(key);
            var plain = prior == null ? null : prior.plain();
            var operated = prior == null ? null : prior.transit();
            // A blocked result may stop early: its observed non-passage overlap
            // is already decisive under both policies. CLEAR/UNKNOWN inspect the
            // whole halo. A passage-sensitive read must retain separate answers.
            if (passageSensitive == null || !passageSensitive[0]) plain = operated = answer;
            else if (transit) operated = answer;
            else plain = answer;
            if (standingClearance.size() >= MAX_VOLUME_RESULTS && prior == null)
                standingClearance.remove(standingClearance.keySet().iterator().next());
            standingClearance.put(key, new StandingClearance(plain, operated));
        }
        if (facts != null) (transit && profile.operatesPassages() ? facts.operated() : facts).rememberClearance(profile, x, feetY, z, answer);
        return answer;
    }
    private java.util.List<NavigationContact> contacts(SurfaceAnchor surface) {
        synchronized (contacts) { var prior = contacts.get(surface); if (prior != null) return prior; }
        var view = transitCollisions.orElseThrow();
        var facts = view.bodyFacts();
        var immutable = facts == null ? NavigationBodyGeometry.travelContacts(view, surface, profile, this::transitClearance)
                : facts.travel(profile, surface, () -> NavigationBodyGeometry.travelContacts(view, surface, profile, this::transitClearance));
        synchronized (contacts) {
            if (contacts.size() >= MAX_VOLUME_RESULTS) contacts.remove(contacts.keySet().iterator().next());
            contacts.put(surface, immutable);
        }
        return immutable;
    }
    /** An observed first edge uses the same connected component and passage-operation policy as ordinary edges. */
    public boolean canDepart(NavigationContact contact, SurfaceAnchor target) {
        return contacts(target).stream().anyMatch(next ->
                NavigationBodyGeometry.traversable(transitCollisions.orElseThrow(), profile, contact, next));
    }
    private final java.util.Map<SurfaceAnchor, java.util.List<NavigationContact>> transitionContacts = new java.util.LinkedHashMap<>();
    private java.util.List<NavigationContact> transitionContacts(SurfaceAnchor surface) {
        synchronized (transitionContacts) { var prior=transitionContacts.get(surface);if(prior!=null)return prior; }
        var regular=contacts(surface);
        if(regular.isEmpty()) return regular;
        var result=NavigationBodyGeometry.transitionContacts(transitCollisions.orElseThrow(),surface,profile,regular,this::transitClearance);
        synchronized (transitionContacts) {
            if(transitionContacts.size()>=MAX_VOLUME_RESULTS)transitionContacts.remove(transitionContacts.keySet().iterator().next());
            transitionContacts.put(surface,result);
        }
        return result;
    }
    @Override public boolean clearanceKnown(SurfaceAnchor surface) {
        return remembered(knownClearance, surface, () -> readClearanceKnown(surface));
    }
    private boolean readClearanceKnown(SurfaceAnchor surface) {
        if (detailed(surface)) {
            var view = collisions().orElseThrow(); var facts = view.bodyFacts();
            return facts == null ? NavigationBodyGeometry.known(view, surface, profile, this::plainClearance)
                    : facts.known(profile, surface, () -> NavigationBodyGeometry.known(view, surface, profile, this::plainClearance));
        }
        int radius = profile.footprintRadius();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            var contact = SurfaceAnchor.at(surface.x() + dx, surface.y(), surface.z() + dz);
            if (!terrain.clearanceKnown(contact)) return false;
            for (int y = 0; y <= profile.bodyLayers(); y++) if (!blockKnown(contact.support().offset(0, y, 0))) return false;
        }
        return true;
    }
    @Override public java.util.Set<BlockPosition> missingGeometry(SurfaceAnchor surface) {
        if (detailed(surface)) return NavigationBodyGeometry.missing(collisions().orElseThrow(), surface, profile);
        var missing = new java.util.HashSet<BlockPosition>();
        int radius = profile.footprintRadius();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            var contact = SurfaceAnchor.at(surface.x() + dx, surface.y(), surface.z() + dz);
            missing.addAll(terrain.missingGeometry(contact));
            for (int y = 0; y <= profile.bodyLayers(); y++) {
                var position = contact.support().offset(0, y, 0);
                if (!blockKnown(position)) missing.add(position);
            }
        }
        return java.util.Set.copyOf(missing);
    }
    @Override public boolean blocked(SurfaceAnchor surface) {
        if (!terrain.supportAvailable(surface)) return true;
        return !clearBody(surface);
    }
    @Override public boolean clearBody(SurfaceAnchor surface) {
        if (detailed(surface)) return !contacts(surface).isEmpty();
        if (!clearanceKnown(surface)) return false;
        for (double x : poseOffsets) for (double z : poseOffsets)
            if (clearVolume(surface.x() + x, surface.z() + z, surface.y() + 1)) return true;
        return false;
    }
    /** Interaction stations require the named centre; transit may use a clear sub-cell position.
     * A wide actor can approach a one-block rise without pretending its body overlaps the rise. */
    @Override public boolean clearStation(SurfaceAnchor surface) {
        if (detailed(surface)) return terrain.supportAvailable(surface)
                && !NavigationBodyGeometry.contacts(collisions().orElseThrow(), surface, profile, 0.5, 0.5).isEmpty();
        return terrain.supportAvailable(surface) && clearVolume(surface.x() + 0.5, surface.z() + 0.5, surface.y() + 1);
    }
    @Override public boolean canProjectPlacement(SurfaceAnchor retained, SurfaceAnchor target) {
        if (detailed(retained) || detailed(target)) {
            if (Math.abs((long) retained.x() - target.x()) + Math.abs((long) retained.z() - target.z()) != 1
                    || !bounds().contains(target.support()) || !knowsSupport(target) || !clearStation(target)) return false;
            var view = collisions().orElseThrow();
            var source = view.cell(retained.support()).flatMap(cell -> {
                var top = NavigationBodyGeometry.supportTop(cell.shape(), .5, .5, profile.width());
                return top.isPresent() ? Optional.of(retained.y() + top.orElseThrow()) : Optional.empty();
            });
            if (source.isEmpty()) return false;
            return NavigationBodyGeometry.contacts(view, target, profile, .5, .5).stream().anyMatch(contact ->
                    contact.feetY() - source.orElseThrow() <= profile.maximumAscent() + 1e-7
                            && source.orElseThrow() - contact.feetY() <= profile.dropBlocks() + 1e-7);
        }
        return Math.abs((long) retained.x() - target.x()) + Math.abs((long) retained.z() - target.z()) == 1
                && profile.permitsGrade(retained.y(), target.y()) && bounds().contains(target.support())
                && knowsSupport(target) && clearStation(target);
    }
    private boolean clearVolume(double centerX, double centerZ, int feetY) {
        // This decorator captures one immutable terrain/obstacle revision. The
        // same standing/swept volumes recur across neighbouring graph edges and
        // body-pose pairs; a new knowledge revision creates another decorator.
        var key = new Volume(centerX, centerZ, feetY);
        Boolean prior;
        synchronized (volumes) { prior = volumes.get(key); }
        if (prior != null) return prior;
        boolean result = computeClearVolume(centerX, centerZ, feetY);
        synchronized (volumes) {
            if (volumes.size() == MAX_VOLUME_RESULTS && !volumes.containsKey(key)) volumes.remove(volumes.keySet().iterator().next());
            volumes.put(key, result);
        }
        return result;
    }
    private boolean computeClearVolume(double centerX, double centerZ, int feetY) {
        if (!clearanceKnown(SurfaceAnchor.at((int) Math.floor(centerX), feetY - 1, (int) Math.floor(centerZ)))) return false;
        double half = profile.width() / 2.0;
        int minX = (int) Math.floor(centerX - half + 0.0000001), maxX = (int) Math.ceil(centerX + half - 0.0000001) - 1;
        int minZ = (int) Math.floor(centerZ - half + 0.0000001), maxZ = (int) Math.ceil(centerZ + half - 0.0000001) - 1;
        int topY = feetY + profile.bodyLayers();
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            var levels = surfacesAt(x, z);
            // An upper floor is solid only where it intersects this body, not an
            // obstacle stretching down through every lower floor in the column.
            boolean supported = false;
            for (var ground : levels) {
                if (ground.y() >= feetY && ground.y() < topY) return false;
                if (ground.y() < feetY && bounds().contains(ground.support())) supported = true;
            }
            if (!supported) return false;
            for (int y = feetY; y < topY; y++)
                if (occupied.test(new BlockPosition(x, y, z))) return false;
        }
        return true;
    }
    @Override public java.util.Set<BlockPosition> missingColumnGeometry(SurfaceAnchor reached, int x, int z, boolean reverse) {
        if (collisions().isEmpty()) return PedestrianRouteGeometry.super.missingColumnGeometry(reached, x, z, reverse);
        return missingSupportRange(potentialSupportRange(reached, reverse), x, z);
    }
    public java.util.Set<BlockPosition> missingDepartureColumnGeometry(NavigationContact actual, int x, int z) {
        return missingSupportRange(departureSupportRange(actual, false), x, z);
    }
    private java.util.Set<BlockPosition> missingSupportRange(SupportRange range, int x, int z) {
        // Test the finite physical interval directly. Computing whole-column
        // completeness can scan every retained observation in a chunk.
        var missing = new java.util.LinkedHashSet<BlockPosition>();
        for (long y = range.minY(); y <= range.maxY(); y++) {
            var point = new BlockPosition(x, (int) y, z);
            if (!blockKnown(point)) missing.add(point);
        }
        return java.util.Set.copyOf(missing);
    }
    @Override public SupportRange potentialSupportRange(SurfaceAnchor reached, boolean reverse) {
        double low = reached.y() - 1.0, high = reached.y() + 2.0;
        if (detailed(reached)) {
            var known = contacts(reached);
            if (!known.isEmpty()) {
                low = high = known.getFirst().feetY();
                for (int index = 1; index < known.size(); index++) {
                    double feet = known.get(index).feetY(); low = Math.min(low, feet); high = Math.max(high, feet);
                }
            }
        } else if (terrain.knowsSupport(reached)) low = high = reached.y() + 1.0;
        return supportRange(low, high, reverse);
    }
    public SupportRange departureSupportRange(NavigationContact actual, boolean reverse) {
        return supportRange(actual.feetY(), actual.feetY(), reverse);
    }
    private SupportRange supportRange(double lowFeet, double highFeet, boolean reverse) {
        // NavigationShape permits box tops in [-1,2], including protrusions.
        // Unknown supports must retain every top that can physically join.
        double below = reverse ? profile.maximumAscent() : profile.dropBlocks();
        double above = reverse ? profile.dropBlocks() : profile.maximumAscent();
        return new SupportRange((int) Math.ceil(lowFeet - below - 2), (int) Math.floor(highFeet + above + 1));
    }
    @Override public boolean potentialTransition(SurfaceAnchor from, SurfaceAnchor to) {
        if (Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) != 1
                || !potentialSupportRange(from, false).contains(to.y())) return false;
        if (transitCollisions.isPresent()) {
            var view = transitCollisions.orElseThrow();
            if (view.cell(from.support()).isPresent() && view.cell(to.support()).isPresent()
                    && !NavigationBodyGeometry.contactHeightsMayJoin(view, profile, from, to)) return false;
        }
        return true;
    }
    public java.util.Set<BlockPosition> missingDepartureGeometry(NavigationContact actual, SurfaceAnchor target) {
        return transitCollisions.map(view -> NavigationBodyGeometry.missingDeparture(view, profile, actual, target)).orElseGet(java.util.Set::of);
    }
    @Override public java.util.Set<BlockPosition> missingTransitionGeometry(SurfaceAnchor from, SurfaceAnchor to) {
        return transitCollisions.map(view -> NavigationBodyGeometry.missingTransition(view, profile, from, to)).orElseGet(java.util.Set::of);
    }
    @Override public boolean canTraverse(SurfaceAnchor from, SurfaceAnchor to) {
        // Regional/boundary graphs retain complete edge connectivity. The local
        // edge LRU also mostly read each edge once (1.59% hits in the scale cut),
        // adding keys, synchronized lookups and insertions to every graph edge.
        // Reuse the expensive column/body/volume facts, then evaluate the edge.
        EDGE_QUERIES.increment();
        COMPUTATIONS.increment();
        return traverse(from, to);
    }

    private boolean traverse(SurfaceAnchor from, SurfaceAnchor to) {
        if (detailed(from) || detailed(to)) {
            if (Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) != 1
                    || !terrain.supportAvailable(from) || !terrain.supportAvailable(to)) return false;
            var view = transitCollisions.orElseThrow();
            // Native columns can expose ground, branches and canopy at once. Reject
            // impossible contact heights before surveying their full body volumes.
            // Every actual centre/edge contact uses one of these same box tops.
            if (!NavigationBodyGeometry.contactHeightsMayJoin(view, profile, from, to)) return false;
            for (var origin : contacts(from)) for (var target : contacts(to))
                if (NavigationBodyGeometry.traversable(view, profile, origin, target)) return true;
            if (NavigationBodyGeometry.regularHeightsMayJoin(profile, contacts(from), contacts(to))) return false;
            // A clear stair centre can still be too high to enter from a recessed
            // path. Try connected edge contacts only after the cheap centre edge fails.
            // The connected-component check preserves one coherent strategic support.
            for (var origin : transitionContacts(from)) for (var target : transitionContacts(to))
                if (NavigationBodyGeometry.traversable(view, profile, origin, target)) return true;
            return false;
        }
        long dy = (long) to.y() - from.y();
        if (Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) != 1
                || dy > profile.stepUpBlocks() || -dy > profile.dropBlocks()
                || !terrain.supportAvailable(from) || !terrain.supportAvailable(to)) return false;
        int feet = Math.max(from.y(), to.y()) + 1;
        if (profile.footprintRadius() == 0)
            return clearBody(from) && clearBody(to)
                    && clearVolume(from.x() + 0.5, from.z() + 0.5, feet) && clearVolume(to.x() + 0.5, to.z() + 0.5, feet);
        // Preserve the complete ordered pose search, but read each endpoint only
        // when reached. A clear centre pair must not eagerly survey all 18 poses.
        // Target facts are reused across origins, never recalculated per pair.
        var targets = new byte[poseOffsets.length * poseOffsets.length];
        for (double x : poseOffsets) for (double z : poseOffsets) {
            double originX = from.x() + x, originZ = from.z() + z;
            if (!clearVolume(originX, originZ, from.y() + 1)) continue;
            for (int index = 0; index < targets.length; index++) {
                double targetX = to.x() + poseOffsets[index / poseOffsets.length];
                double targetZ = to.z() + poseOffsets[index % poseOffsets.length];
                if (targets[index] == 0) targets[index] = (byte) (clearVolume(targetX, targetZ, to.y() + 1) ? 2 : 1);
                if (targets[index] == 2 && clearSweep(originX, originZ, targetX, targetZ, feet)) return true;
            }
        }
        return false;
    }
    private boolean clearSweep(double originX, double originZ, double targetX, double targetZ, int feet) {
        for (int sample = 0; sample <= 4; sample++) {
            double fraction = sample / 4.0;
            if (!clearVolume(originX + (targetX - originX) * fraction,
                    originZ + (targetZ - originZ) * fraction, feet)) return false;
        }
        return true;
    }
}
