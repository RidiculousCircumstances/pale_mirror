package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.util.*;

/** Immutable block facts with structural sharing and exact, cached regional fingerprints. */
public final class RegionalBlockMap<V> extends AbstractMap<BlockPosition, V> {
    private record Window(int minX, int minZ, int maxX, int maxZ) { }
    private static final class Part<V> extends ImmutableRegionalValue<Map<BlockPosition, V>> {
        private volatile BoundedValueMemo<Window, Optional<Part<V>>> windows;
        Part(Map<BlockPosition, V> values) {
            super(Collections.unmodifiableMap(new Object2ObjectOpenHashMap<>(values)));
        }
        Optional<Part<V>> within(Window window) {
            var retained = windows;
            if (retained == null) synchronized (this) {
                if (windows == null) windows = BoundedValueMemo.readMostly(16);
                retained = windows;
            }
            return retained.get(window, () -> {
                var selected = new HashMap<BlockPosition, V>();
                values.forEach((position, value) -> {
                    if (position.x() >= window.minX() && position.x() < window.maxX()
                            && position.z() >= window.minZ() && position.z() < window.maxZ()) selected.put(position, value);
                });
                if (selected.isEmpty()) return Optional.empty();
                return Optional.of(selected.size() == values.size() ? this : new Part<>(selected));
            });
        }
    }
    private final ImmutableRegionMap<Part<V>> parts;
    private final int size, hash;
    private RegionalBlockMap(Map<Region, Part<V>> parts) {
        this.parts = ImmutableRegionMap.copyOf(parts);
        size = parts.values().stream().mapToInt(part -> part.values.size()).sum();
        hash = parts.values().stream().mapToInt(Part::hashCode).sum();
    }
    private RegionalBlockMap(ImmutableRegionMap<Part<V>> parts, int size, int hash) {
        this.parts = parts; this.size = size; this.hash = hash;
    }
    public static <V> RegionalBlockMap<V> copyOf(Map<BlockPosition, V> source) {
        if (source instanceof RegionalBlockMap<V> regional) return regional;
        return new RegionalBlockMap<V>(Map.of()).with(source);
    }
    public Map<BlockPosition, V> in(Region region) {
        var part = parts.get(region); return part == null ? Map.of() : part.values;
    }
    /** Complete immutable regional facts; equality is exact and hashes are cached. */
    public Object token(Region region) { return parts.getOrDefault(region, emptyPart()); }
    /** Exact immutable facts in this region's intersection with a horizontal
     * footprint. Repeated collision-halo proofs reuse each unchanged part;
     * unrelated interior facts never enter a neighbouring region's token. */
    public Optional<Object> token(Region region, WorldBounds area) {
        var part = parts.get(region);
        if (part == null) return Optional.empty();
        int left = region.x() * 16, bottom = region.z() * 16;
        int minX = Math.max(left, area.minX()), minZ = Math.max(bottom, area.minZ());
        int maxX = Math.min(left + 16, area.maxXExclusive()), maxZ = Math.min(bottom + 16, area.maxZExclusive());
        if (minX >= maxX || minZ >= maxZ) return Optional.empty();
        if (minX == left && minZ == bottom && maxX == left + 16 && maxZ == bottom + 16) return Optional.of(part);
        return part.within(new Window(minX, minZ, maxX, maxZ)).map(value -> value);
    }
    private static final Part<?> EMPTY = new Part<>(Map.of());
    @SuppressWarnings("unchecked") private static <T> Part<T> emptyPart() { return (Part<T>) EMPTY; }
    public Set<Region> regions() { return parts.keySet(); }
    public Set<Region> changesFrom(RegionalBlockMap<?> previous) {
        return parts.changesFrom(previous.parts);
    }
    public RegionalBlockMap<V> with(Map<BlockPosition, V> changes) {
        var updates = new HashMap<Region, Map<BlockPosition, V>>();
        changes.forEach((position, value) -> {
            Objects.requireNonNull(position); Objects.requireNonNull(value);
            if (!value.equals(get(position))) updates.computeIfAbsent(Region.at(position), region -> new HashMap<>(in(region)))
                    .put(position, value);
        });
        return replace(updates);
    }
    /** Replace complete changed regions, including removal; preserve all other immutable parts. */
    public RegionalBlockMap<V> replace(Map<Region, Map<BlockPosition, V>> changes) {
        var next = new HashMap<Region, Optional<Part<V>>>();
        int count = size, fingerprint = hash;
        for (var entry : changes.entrySet()) {
            var region = Objects.requireNonNull(entry.getKey()); var values = entry.getValue();
            values.forEach((position, value) -> {
                Objects.requireNonNull(value);
                if (!Region.at(position).equals(region)) throw new IllegalArgumentException("foreign geometry region");
            });
            if (values.equals(in(region))) continue;
            var old = parts.getOrDefault(region, emptyPart());
            var replacement = values.isEmpty() ? RegionalBlockMap.<V>emptyPart() : new Part<>(values);
            count += replacement.values.size() - old.values.size(); fingerprint += replacement.hash - old.hash;
            next.put(region, values.isEmpty() ? Optional.empty() : Optional.of(replacement));
        }
        var updated = parts.with(next);
        return updated == parts ? this : new RegionalBlockMap<>(updated, count, fingerprint);
    }
    @Override public V get(Object key) {
        if (!(key instanceof BlockPosition position)) return null;
        var part = parts.get(position.x() >> 4, position.z() >> 4);
        return part == null ? null : part.values.get(position);
    }
    @Override public boolean containsKey(Object key) { return get(key) != null; }
    @Override public int size() { return size; }
    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object other) {
        return this == other || (other instanceof RegionalBlockMap<?> regional
                ? size == regional.size && hash == regional.hash && parts.equals(regional.parts) : super.equals(other));
    }
    @Override public Set<Entry<BlockPosition, V>> entrySet() {
        return new AbstractSet<>() {
            @Override public int size() { return size; }
            @Override public Iterator<Entry<BlockPosition, V>> iterator() {
                return parts.values().stream().flatMap(part -> part.values.entrySet().stream()).iterator();
            }
        };
    }
}
