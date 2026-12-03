package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;

/** Immutable block facts with structural sharing and exact, cached regional fingerprints. */
public final class RegionalBlockMap<V> extends AbstractMap<BlockPosition, V> {
    private record Window(int minX, int minZ, int maxX, int maxZ) { }
    private static final class Column<V> extends ImmutableRegionalValue<Map<BlockPosition, V>> {
        final int x, z;
        Column(int x, int z, Map<BlockPosition, V> values) {
            super(Collections.unmodifiableMap(new Object2ObjectOpenHashMap<>(values)));
            this.x = x; this.z = z;
        }
    }
    /** A window owns only its columns, never its source chunk. A changed block
     * copies one vertical column; immutable siblings and overlapping horizontal
     * proofs share the others. Exact Map equality and cached hashes remain the
     * proof contract. The two lookups retain full signed block coordinates. */
    private static final class ColumnarMap<V> extends AbstractMap<BlockPosition, V> {
        private final Int2ObjectOpenHashMap<Column<V>> columns;
        private final int size, hash;
        ColumnarMap(Map<BlockPosition, V> source, ColumnarMap<V> previous) {
            var grouped = new Int2ObjectOpenHashMap<Map<BlockPosition, V>>();
            source.forEach((position, value) -> grouped.computeIfAbsent(columnKey(position),
                    ignored -> new Object2ObjectOpenHashMap<>()).put(position, value));
            columns = new Int2ObjectOpenHashMap<>(grouped.size());
            int count = 0, fingerprint = 0;
            for (var entry : grouped.int2ObjectEntrySet()) {
                var values = entry.getValue(); var first = values.keySet().iterator().next();
                var old = previous == null ? null : previous.columns.get(entry.getIntKey());
                var column = old != null && old.x == first.x() && old.z == first.z() && old.values.equals(values)
                        ? old : new Column<>(first.x(), first.z(), values);
                columns.put(entry.getIntKey(), column); count += column.values.size(); fingerprint += column.hash;
            }
            size = count; hash = fingerprint;
        }
        private ColumnarMap(Int2ObjectOpenHashMap<Column<V>> columns, int size, int hash) {
            this.columns = columns; this.size = size; this.hash = hash;
        }
        private static int columnKey(BlockPosition position) { return ((position.x() & 15) << 4) | (position.z() & 15); }
        ColumnarMap<V> updated(Map<BlockPosition, V> changes) {
            var changed = new Int2ObjectOpenHashMap<Map<BlockPosition, V>>();
            changes.forEach((position, value) -> changed.computeIfAbsent(columnKey(position), key -> {
                var before = columns.get(key);
                return before == null ? new Object2ObjectOpenHashMap<>() : new Object2ObjectOpenHashMap<>(before.values);
            }).put(position, value));
            var next = new Int2ObjectOpenHashMap<>(columns); int count = size, fingerprint = hash;
            for (var entry : changed.int2ObjectEntrySet()) {
                var values = entry.getValue(); var first = values.keySet().iterator().next();
                var before = columns.get(entry.getIntKey()); var after = new Column<>(first.x(), first.z(), values);
                next.put(entry.getIntKey(), after);
                count += after.values.size() - (before == null ? 0 : before.values.size());
                fingerprint += after.hash - (before == null ? 0 : before.hash);
            }
            return new ColumnarMap<>(next, count, fingerprint);
        }
        ColumnarMap<V> within(Window window) {
            var selected = new Int2ObjectOpenHashMap<Column<V>>(); int count = 0, fingerprint = 0;
            for (var entry : columns.int2ObjectEntrySet()) {
                var column = entry.getValue();
                if (column.x >= window.minX() && column.x < window.maxX() && column.z >= window.minZ() && column.z < window.maxZ()) {
                    selected.put(entry.getIntKey(), column); count += column.values.size(); fingerprint += column.hash;
                }
            }
            return count == size ? this : new ColumnarMap<>(selected, count, fingerprint);
        }
        @Override public V get(Object key) {
            if (!(key instanceof BlockPosition position)) return null;
            var column = columns.get(columnKey(position));
            return column == null || column.x != position.x() || column.z != position.z() ? null : column.values.get(position);
        }
        @Override public boolean containsKey(Object key) { return get(key) != null; }
        @Override public int size() { return size; }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            return other instanceof ColumnarMap<?> value ? size == value.size && hash == value.hash && columns.equals(value.columns)
                    : super.equals(other);
        }
        @Override public void forEach(java.util.function.BiConsumer<? super BlockPosition, ? super V> action) {
            Objects.requireNonNull(action); columns.values().forEach(column -> column.values.forEach(action));
        }
        @Override public Set<Entry<BlockPosition, V>> entrySet() {
            return new AbstractSet<>() {
                @Override public int size() { return size; }
                @Override public Iterator<Entry<BlockPosition, V>> iterator() {
                    return columns.values().stream().flatMap(column -> column.values.entrySet().stream()).iterator();
                }
            };
        }
    }
    private static final class Part<V> extends ImmutableRegionalValue<Map<BlockPosition, V>> {
        private volatile BoundedValueMemo<Window, Optional<Part<V>>> windows;
        Part(Map<BlockPosition, V> values) {
            this(values, null);
        }
        Part(Map<BlockPosition, V> values, Part<V> previous) {
            super(values instanceof ColumnarMap<V> columns ? columns
                    : new ColumnarMap<>(values, previous == null ? null : (ColumnarMap<V>) previous.values));
        }
        Optional<Part<V>> within(Window window) {
            var retained = windows;
            if (retained == null) synchronized (this) {
                if (windows == null) windows = BoundedValueMemo.readMostly(16);
                retained = windows;
            }
            return retained.get(window, () -> {
                var selected = ((ColumnarMap<V>) values).within(window);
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
            if (!value.equals(get(position))) updates.computeIfAbsent(Region.at(position), region -> new HashMap<>())
                    .put(position, value);
        });
        if (updates.isEmpty()) return this;
        var next = new HashMap<Region, Optional<Part<V>>>(); int count = size, fingerprint = hash;
        for (var entry : updates.entrySet()) {
            var before = parts.getOrDefault(entry.getKey(), emptyPart());
            var after = new Part<>(((ColumnarMap<V>) before.values).updated(entry.getValue()));
            count += after.values.size() - before.values.size(); fingerprint += after.hash - before.hash;
            next.put(entry.getKey(), Optional.of(after));
        }
        return new RegionalBlockMap<>(parts.with(next), count, fingerprint);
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
            var replacement = values.isEmpty() ? RegionalBlockMap.<V>emptyPart() : new Part<>(values, old);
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
