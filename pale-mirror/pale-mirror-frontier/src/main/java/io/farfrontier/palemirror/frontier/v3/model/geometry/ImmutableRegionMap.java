package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import java.util.*;

/** Immutable regional facts with shared spatial pages and exact cached value hashes.
 * No parent snapshots, mutable world access, probabilistic equality or authority. */
public final class ImmutableRegionMap<V> extends AbstractMap<Region, V> {
    private record Page(int x, int z) {
        static Page at(Region region) { return new Page(region.x() >> 4, region.z() >> 4); }
    }
    /** Exact sparse page. Sorted local offsets avoid allocating a Region for
     * every block/body lookup; only changed pages reconstruct their arrays. */
    private static final class PageValues<V> extends AbstractMap<Region, V> {
        private final int baseX, baseZ, hash, keyHash;
        private final int[] offsets;
        private final Object[] values;
        private final long[] occupied = new long[4];
        PageValues(Map<Region, V> source, int hash) {
            var entries = new ArrayList<>(source.entrySet());
            if (entries.isEmpty() || entries.size() > 256) throw new IllegalArgumentException("invalid sparse regional page");
            entries.sort(Comparator.comparingInt(entry -> offset(entry.getKey().x(), entry.getKey().z())));
            var first = entries.getFirst().getKey(); baseX = first.x() & ~15; baseZ = first.z() & ~15;
            offsets = new int[entries.size()]; values = new Object[entries.size()]; this.hash = hash;
            int keys = 0;
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i); var region = entry.getKey();
                if ((region.x() & ~15) != baseX || (region.z() & ~15) != baseZ)
                    throw new IllegalArgumentException("regional page contains foreign coordinates");
                offsets[i] = offset(region.x(), region.z()); values[i] = Objects.requireNonNull(entry.getValue());
                occupied[offsets[i] >>> 6] |= 1L << (offsets[i] & 63);
                keys += region.hashCode();
            }
            keyHash = keys;
        }
        private static int offset(int x, int z) { return ((z & 15) << 4) | (x & 15); }
        @SuppressWarnings("unchecked") private V value(int at) { return (V) values[at]; }
        V get(int x, int z) {
            if ((x & ~15) != baseX || (z & ~15) != baseZ) return null;
            int local = offset(x, z), word = local >>> 6;
            long bit = 1L << (local & 63);
            if ((occupied[word] & bit) == 0) return null;
            // Values are stored in increasing offset order. Rank in the exact
            // membership bitmap locates a value without another binary search.
            int rank = Long.bitCount(occupied[word] & (bit - 1));
            if (word > 0) rank += Long.bitCount(occupied[0]);
            if (word > 1) rank += Long.bitCount(occupied[1]);
            if (word > 2) rank += Long.bitCount(occupied[2]);
            return value(rank);
        }
        boolean intersects(int minX, int minZ, int maxX, int maxZ) {
            int left = Math.max(0, minX - baseX), right = Math.min(15, maxX - baseX);
            int bottom = Math.max(0, minZ - baseZ), top = Math.min(15, maxZ - baseZ);
            int columns = ((1 << (right - left + 1)) - 1) << left;
            for (int row = bottom; row <= top; row++)
                if ((occupied[row >>> 2] & ((long) columns << ((row & 3) << 4))) != 0) return true;
            return false;
        }
        @Override public V get(Object key) { return key instanceof Region region ? get(region.x(), region.z()) : null; }
        @Override public int size() { return offsets.length; }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof PageValues<?> page)) return super.equals(other);
            return hash == page.hash && baseX == page.baseX && baseZ == page.baseZ
                    && Arrays.equals(offsets, page.offsets) && Arrays.equals(values, page.values);
        }
        @Override public Set<Entry<Region, V>> entrySet() {
            return Collections.unmodifiableSet(new AbstractSet<>() {
                @Override public int size() { return offsets.length; }
                @Override public Iterator<Entry<Region, V>> iterator() {
                    return new Iterator<>() {
                        private int cursor;
                        public boolean hasNext() { return cursor < offsets.length; }
                        public Entry<Region, V> next() {
                            if (!hasNext()) throw new NoSuchElementException();
                            int at = cursor++; int offset = offsets[at];
                            return Map.entry(new Region(baseX + (offset & 15), baseZ + (offset >> 4)), value(at));
                        }
                    };
                }
            });
        }
    }
    private static final class Part<V> {
        final PageValues<V> values;
        final int hash;
        final RegionalFactVersion version;
        Part(Map<Region, V> values) { this(values, values.hashCode()); }
        Part(Map<Region, V> values, int hash) {
            this.values = new PageValues<>(values, hash); this.hash = hash;
            // Canonicalize comparison evidence, preserving the caller's actual
            // values: unchanged regional tokens retain their own identities.
            version = RegionalFactVersion.of(this.values);
        }
    }
    private final Map<Page, Part<V>> pages;
    private final int size, hash, keyHash;
    private record ReadPage<V>(int x, int z, PageValues<V> values) { }
    /** Small shared read window; neighbouring probes and independent workers
     * cannot repeatedly replace one global last-page slot. No ThreadLocal keys. */
    private volatile java.util.concurrent.atomic.AtomicReferenceArray<ReadPage<V>> recentReads;
    private java.util.concurrent.atomic.AtomicReferenceArray<ReadPage<V>> readWindow() {
        var ready = recentReads;
        if (ready != null) return ready;
        synchronized (this) {
            if (recentReads == null) recentReads = new java.util.concurrent.atomic.AtomicReferenceArray<>(8);
            return recentReads;
        }
    }
    /** Read-only membership capability; never a route or permission certificate. */
    public interface RegionKeys extends Set<Region> {
        boolean containsRegion(int x, int z);
        /** Block area overlaps at least one exact retained region; no per-cell permission. */
        boolean intersects(io.farfrontier.palemirror.frontier.v3.model.WorldBounds area);
    }
    private final RegionKeys keys = new Keys();
    private final class Keys extends AbstractSet<Region> implements RegionKeys {
        @Override public int size() { return size; }
        @Override public int hashCode() { return keyHash; }
        @Override public boolean contains(Object key) { return containsKey(key); }
        @Override public boolean containsRegion(int x, int z) { return get(x, z) != null; }
        @Override public boolean intersects(io.farfrontier.palemirror.frontier.v3.model.WorldBounds area) {
            if (!NavigationRegionCoverage.bounded(area)) return true;
            int minX = area.minX() >> 4, minZ = area.minZ() >> 4;
            int maxX = (area.maxXExclusive() - 1) >> 4, maxZ = (area.maxZExclusive() - 1) >> 4;
            for (int x = minX >> 4; x <= (maxX >> 4); x++)
                for (int z = minZ >> 4; z <= (maxZ >> 4); z++) {
                    var part = pages.get(new Page(x, z));
                    if (part != null && part.values.intersects(minX, minZ, maxX, maxZ)) return true;
                }
            return false;
        }
        @Override public Iterator<Region> iterator() { return entrySet().stream().map(Entry::getKey).iterator(); }
        @Override public boolean add(Region region) { throw new UnsupportedOperationException("immutable regional facts"); }
        @Override public boolean remove(Object region) { throw new UnsupportedOperationException("immutable regional facts"); }
        @Override public void clear() { throw new UnsupportedOperationException("immutable regional facts"); }
    }
    private ImmutableRegionMap(Map<Page, Part<V>> pages) {
        this.pages = Collections.unmodifiableMap(new HashMap<>(pages));
        int count = 0, fingerprint = 0, keysFingerprint = 0;
        for (var part : pages.values()) {
            count = Math.addExact(count, part.values.size()); fingerprint += part.hash; keysFingerprint += part.values.keyHash;
        }
        size = count; hash = fingerprint; keyHash = keysFingerprint;
    }
    public static <V> ImmutableRegionMap<V> copyOf(Map<Region, V> source) {
        Objects.requireNonNull(source);
        if (source instanceof ImmutableRegionMap<V> retained) return retained;
        var parts = new HashMap<Page, Map<Region, V>>();
        source.forEach((region, value) -> parts.computeIfAbsent(Page.at(Objects.requireNonNull(region)), ignored -> new HashMap<>())
                .put(region, Objects.requireNonNull(value)));
        var pages = new HashMap<Page, Part<V>>(); parts.forEach((page, values) -> pages.put(page, new Part<>(values)));
        return new ImmutableRegionMap<>(pages);
    }
    /** Explicit replacements/removals; unchanged pages remain shared and no prior map is retained. */
    public ImmutableRegionMap<V> with(Map<Region, Optional<V>> changes) {
        var updates = new HashMap<Page, Map<Region, V>>();
        var changedRegions = new HashMap<Page, List<Region>>();
        changes.forEach((region, value) -> {
            Objects.requireNonNull(region); Objects.requireNonNull(value);
            var previous = get(region);
            if (Objects.equals(previous, value.orElse(null))) return;
            var page = Page.at(region);
            var part = updates.computeIfAbsent(page, ignored -> new HashMap<>(in(page)));
            if (value.isPresent()) part.put(region, value.orElseThrow()); else part.remove(region);
            changedRegions.computeIfAbsent(page, ignored -> new ArrayList<>()).add(region);
        });
        if (updates.isEmpty()) return this;
        var next = new HashMap<>(pages);
        updates.forEach((page, values) -> {
            if (values.isEmpty()) next.remove(page);
            else {
                var previous = pages.get(page);
                // Map hashes are sums of entry hashes. Only changed entries
                // contribute a delta; discarded pages need no hash at all.
                int hash = previous == null ? 0 : previous.hash;
                for (var region : changedRegions.get(page)) {
                    var before = get(region); var after = values.get(region);
                    if (before != null) hash -= region.hashCode() ^ before.hashCode();
                    if (after != null) hash += region.hashCode() ^ after.hashCode();
                }
                next.put(page, new Part<>(values, hash));
            }
        });
        return new ImmutableRegionMap<>(next);
    }
    /** Compare complete values only in pages that differ; a matching hash is never sufficient. */
    public Set<Region> changesFrom(ImmutableRegionMap<?> prior) {
        if (this == prior) return Set.of();
        var changed = new HashSet<Region>(); var keys = new HashSet<>(pages.keySet()); keys.addAll(prior.pages.keySet());
        for (var page : keys) {
            var a = pages.get(page); var b = prior.pages.get(page);
            if (a == b || a != null && b != null && a.version.equals(b.version)) continue;
            var before = b == null ? Map.<Region, Object>of() : b.values;
            var after = a == null ? Map.<Region, V>of() : a.values;
            var regions = new HashSet<>(before.keySet()); regions.addAll(after.keySet());
            for (var region : regions) if (!Objects.equals(before.get(region), after.get(region))) changed.add(region);
        }
        return Set.copyOf(changed);
    }
    private Map<Region, V> in(Page page) { var part = pages.get(page); return part == null ? Map.of() : part.values; }
    @Override public V get(Object key) {
        if (!(key instanceof Region region)) return null;
        return get(region.x(), region.z());
    }
    /** Exact point lookup without allocating a coordinate key. */
    public V get(int regionX, int regionZ) {
        int x = regionX >> 4, z = regionZ >> 4;
        var window = readWindow();
        int slot = (x ^ Integer.rotateLeft(z, 1)) & 7;
        var read = window.get(slot);
        if (read == null || read.x() != x || read.z() != z) {
            var part = pages.get(new Page(x, z));
            read = new ReadPage<>(x, z, part == null ? null : part.values);
            window.set(slot, read);
        }
        return read.values() == null ? null : read.values().get(regionX, regionZ);
    }
    @Override public RegionKeys keySet() { return keys; }
    @Override public boolean containsKey(Object key) { return get(key) != null; }
    @Override public int size() { return size; }
    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ImmutableRegionMap<?> map)) return super.equals(other);
        if (size != map.size || hash != map.hash || !pages.keySet().equals(map.pages.keySet())) return false;
        for (var page : pages.keySet()) {
            var a = pages.get(page); var b = map.pages.get(page);
            if (a != b && !a.version.equals(b.version)) return false;
        }
        return true;
    }
    @Override public Set<Entry<Region, V>> entrySet() {
        return Collections.unmodifiableSet(new AbstractSet<>() {
            @Override public int size() { return size; }
            @Override public Iterator<Entry<Region, V>> iterator() {
                return pages.values().stream().flatMap(part -> part.values.entrySet().stream()).iterator();
            }
        });
    }
    @Override public V put(Region key, V value) { throw new UnsupportedOperationException("immutable regional facts"); }
    @Override public V remove(Object key) { throw new UnsupportedOperationException("immutable regional facts"); }
    @Override public void clear() { throw new UnsupportedOperationException("immutable regional facts"); }
    @Override public void putAll(Map<? extends Region, ? extends V> values) { throw new UnsupportedOperationException("immutable regional facts"); }
}
