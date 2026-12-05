package io.farfrontier.palemirror.frontier.v3.model.geometry;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.farfrontier.palemirror.frontier.v3.model.BoundedLongMemo;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/** Disposable body-query results over explicitly immutable collision facts.
 * Keys contain opaque local identities, never a reader, world or compute closure.
 * A live/recording/transforming view must not inherit this capability implicitly. */
public final class NavigationBodyFacts {
    private static final Object UNCHANGED = new Object();
    private record Region(Object epoch, int x, int z, List<Object> facts) { }
    private record Volume(Region region, UnitNavigationProfile profile, boolean operated, double x, double y, double z) { }
    private record Support(Region region, UnitNavigationProfile profile, boolean operated, SurfaceAnchor support) { }
    private enum Contacts { OFFSET, TRAVEL }
    private record ContactQuery(Support support, Contacts kind, double x, double z) { }
    private static final Cache<Volume, NavigationBodyGeometry.Clearance> CLEARANCE = CacheBuilder.newBuilder().maximumSize(65_536).build();
    private static final Cache<Support, Boolean> KNOWN = CacheBuilder.newBuilder().maximumSize(65_536).build();
    private static final Cache<ContactQuery, List<NavigationContact>> CONTACTS = CacheBuilder.newBuilder()
            .maximumWeight(16 << 20)
            .weigher((ContactQuery key, List<NavigationContact> value) -> 160 + value.size() * 128).build();
    private static final LongAdder reads = new LongAdder(), hits = new LongAdder();
    public record Diagnostic(long reads, long hits, long clearanceEntries, long knownEntries, long contactEntries) { }
    public static Diagnostic diagnostic() { return new Diagnostic(reads.sum(), hits.sum(), CLEARANCE.size(), KNOWN.size(), CONTACTS.size()); }

    /** Provider capability: epoch fences the geometry scope, baseline and bounds.
     * revision is the RAW collision revision, before profile projection. Its entire
     * local support/obstacle/access facts must be immutable and complete. */
    public static final class Reader {
        private final PedestrianGeometryRevision revision;
        private final Object epoch, privateFacts;
        private final BoundedLongMemo<Region> addresses;
        private final boolean operated;
        private volatile Reader transit;
        public Reader(PedestrianGeometryRevision revision, Object epoch) {
            this(Objects.requireNonNull(revision), Objects.requireNonNull(epoch), new Object(), new BoundedLongMemo<>(64), false);
        }
        private Reader(PedestrianGeometryRevision revision, Object epoch, Object privateFacts, BoundedLongMemo<Region> addresses, boolean operated) {
            this.revision = revision; this.epoch = epoch; this.privateFacts = privateFacts; this.addresses = addresses; this.operated = operated;
        }
        /** Only a wrapper implementing this exact passage transformation may opt in. */
        public Reader operated() {
            if (operated) return this;
            var ready = transit;
            if (ready == null) { ready = new Reader(revision, epoch, privateFacts, addresses, true); transit = ready; }
            return ready;
        }
        private Region region(int x, int z) {
            int rx = x >> 4, rz = z >> 4; long key = ((long) rx << 32) | (rz & 0xffffffffL);
            var prior = addresses.get(key); if (prior != null) return prior;
            var facts = new ArrayList<Object>(9);
            // Width <=4 blocks and the one-block protrusion halo fit this raw
            // neighbourhood even at a chunk corner. This is not a sweep proof.
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                var fact = revision.at(rx + dx, rz + dz);
                facts.add(fact instanceof RegionalFactVersion exact ? exact.cacheIdentity()
                        : fact == revision.baseline() ? UNCHANGED : privateFacts);
            }
            var result = new Region(epoch, rx, rz, List.copyOf(facts)); addresses.put(key, result); return result;
        }
        private Volume volume(UnitNavigationProfile profile, double x, double y, double z) {
            return new Volume(region((int) Math.floor(x), (int) Math.floor(z)), profile, operated, x, y, z);
        }
        public NavigationBodyGeometry.Clearance findClearance(UnitNavigationProfile profile, double x, double y, double z) {
            reads.increment(); var value = CLEARANCE.getIfPresent(volume(profile, x, y, z)); if (value != null) hits.increment(); return value;
        }
        public void rememberClearance(UnitNavigationProfile profile, double x, double y, double z, NavigationBodyGeometry.Clearance value) {
            CLEARANCE.put(volume(profile, x, y, z), Objects.requireNonNull(value));
        }
        public NavigationBodyGeometry.Clearance clearance(UnitNavigationProfile profile, double x, double y, double z,
                Supplier<NavigationBodyGeometry.Clearance> compute) {
            var known = findClearance(profile, x, y, z); if (known != null) return known;
            var result = compute.get(); rememberClearance(profile, x, y, z, result); return result;
        }
        private Support support(UnitNavigationProfile profile, SurfaceAnchor at) { return new Support(region(at.x(), at.z()), profile, operated, at); }
        public boolean known(UnitNavigationProfile profile, SurfaceAnchor at, Supplier<Boolean> compute) {
            reads.increment(); var key = support(profile, at); var prior = KNOWN.getIfPresent(key);
            if (prior != null) { hits.increment(); return prior; }
            boolean result = compute.get(); KNOWN.put(key, result); return result;
        }
        private List<NavigationContact> contacts(ContactQuery key, Supplier<List<NavigationContact>> compute) {
            reads.increment(); var prior = CONTACTS.getIfPresent(key);
            if (prior != null) { hits.increment(); return prior; }
            var result = List.copyOf(compute.get()); CONTACTS.put(key, result); return result;
        }
        public List<NavigationContact> offsets(UnitNavigationProfile profile, SurfaceAnchor at, double x, double z,
                Supplier<List<NavigationContact>> compute) {
            // Arbitrary off-column poses need a wider dependency footprint.
            if (!Double.isFinite(x) || !Double.isFinite(z) || x < 0 || x > 1 || z < 0 || z > 1) return compute.get();
            return contacts(new ContactQuery(support(profile, at), Contacts.OFFSET, x, z), compute);
        }
        public List<NavigationContact> travel(UnitNavigationProfile profile, SurfaceAnchor at, Supplier<List<NavigationContact>> compute) {
            return contacts(new ContactQuery(support(profile, at), Contacts.TRAVEL, 0, 0), compute);
        }
    }
    private NavigationBodyFacts() { }
}
