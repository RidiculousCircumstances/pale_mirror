package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalNotification;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.navigation.nativekernel.NativeNavigationKernel;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.atomic.LongAdder;

/** Shared completed immutable geometry transport. It owns no world, execution
 * slot or result authority; active native queries own attached facts by Arc. */
final class NativePedestrianGeometryFeed {
    private static final LongAdder UNIFORM = new LongAdder(), DENSE = new LongAdder(),
            COLUMNS = new LongAdder(), METADATA = new LongAdder();
    private static final int BAND_HEIGHT = NavigationGeometryBand.HEIGHT;
    private record Key(int kind, Object revision, int x, int y, int z) { }
    private record SharedFacts(NativeNavigationKernel.Handle handle, int bytes) { }
    private static final Cache<Key, SharedFacts> FACTS = CacheBuilder.newBuilder()
            .maximumWeight(64L * 1024 * 1024).recordStats()
            .weigher((Key key, SharedFacts facts) -> Math.max(1024, facts.bytes()))
            .removalListener((RemovalNotification<Key, SharedFacts> item) -> item.getValue().handle().close()).build();
    static Map<String, Long> diagnostic() {
        var stats = FACTS.stats();
        return Map.of("nativeFactEntries", FACTS.size(), "nativeFactEvictions", stats.evictionCount(),
                "nativeFactCacheHits", stats.hitCount(), "nativeFactCacheMisses", stats.missCount(),
                "nativeUniformSections", UNIFORM.sum(), "nativeDenseSections", DENSE.sum(),
                "nativeColumns", COLUMNS.sum(), "nativeColumnMetadata", METADATA.sum());
    }
    private PedestrianGeometryExport input;
    private final Consumer<SurfaceAnchor> observed;
    NativePedestrianGeometryFeed(PedestrianGeometryExport input, Consumer<SurfaceAnchor> observed) {
        this.input = input; this.observed = observed;
    }
    void rebase(PedestrianGeometryExport next) { input = next; }
    static void profile(Packet packet, PedestrianGeometryExport input) {
        var profile = input.profile().orElseThrow();
        packet.ints(profile.widthMicros(), profile.heightMicros(), profile.stepUpBlocks(), profile.dropBlocks(), profile.operatesPassages() ? 1 : 0);
        var bounds = input.bounds(); packet.ints(bounds.minX(), bounds.minZ(), bounds.maxXExclusive(), bounds.maxZExclusive());
    }
    static void restrictions(Packet packet, PedestrianGeometryExport input) {
        packet.ints(input.departure().isPresent() ? 1 : 0);
        input.departure().ifPresent(contact -> { packet.position(contact.support()); packet.doubles(contact.x(), contact.feetY(), contact.z()); });
        packet.ints(input.incoming().size()); input.incoming().forEach((target, origins) -> { packet.position(target); packet.ints(origins.size()); origins.forEach(packet::position); });
    }
    void attach(NativeNavigationKernel kernel, NativeNavigationKernel.Handle query, int kind, int x, int y, int z) {
        if (kind < 1 || kind > 3) throw new IllegalArgumentException("unknown geometry fact kind");
        Key key = kind == 1 ? new Key(1, input.sectionIdentity(x * 16, y * BAND_HEIGHT, z * 16), x, y, z)
                : new Key(kind, input.columnIdentity(x * 16, z * 16), x, 0, z);
        var cached = FACTS.getIfPresent(key);
        if (cached != null && kernel.tryAttach(query, cached.handle())) NativeNavigationKernel.cacheHit();
        else {
            var exported = kernel.export(kind == 3 ? 6 : kind, () -> kind == 1 ? section(x, y, z) : kind == 2 ? columns(x, z) : metadata(x, z));
            var handle = exported.handle();
            try {
                if (!kernel.tryAttach(query, handle)) throw new IllegalStateException("fresh native geometry was released");
                var previous = FACTS.asMap().putIfAbsent(key, new SharedFacts(handle, exported.bytes()));
                if (previous != null) handle.close();
            } catch (RuntimeException | Error failure) { handle.close(); throw failure; }
        }
        observed.accept(SurfaceAnchor.at(key.x() * 16, key.y() * BAND_HEIGHT, key.z() * 16));
    }
    private record CellKey(NavigationShape shape, NavigationShape passage, int flags) { }
    private byte[] section(int sx, int sy, int sz) {
        var packet = new Packet(); packet.ints(sx, sy, sz);
        var palette = new LinkedHashMap<CellKey, Integer>(); var indices = new int[256 * BAND_HEIGHT];
        var band = input.band(sx, sy, sz);
        boolean[] detailed = new boolean[256];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) detailed[z * 16 + x] = input.detailed(sx * 16 + x, sz * 16 + z);
        // Raw metadata is already interned in the shared palette. At most
        // four occupied/legacy policy variants need a wire entry per raw fact.
        var mapped = new int[band.paletteSize() * 4]; Arrays.fill(mapped, -1);
        for (int y = 0; y < BAND_HEIGHT; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int offset = y * 256 + z * 16 + x;
            var at = new BlockPosition(sx * 16 + x, sy * BAND_HEIGHT + y, sz * 16 + z);
            int policy = (input.occupied(at) ? 1 : 0)
                    | (!detailed[z * 16 + x] && input.legacyKnown(new SurfaceAnchor(at)) ? 2 : 0);
            int id = band.paletteIndex(offset), slot = id * 4 + policy;
            if (mapped[slot] == -1) {
                var facts = band.paletteEntry(id); var cell = facts.collision();
                int flags = ((policy & 1) != 0 ? 16 : 0) | (facts.known() ? 32 : 0) | (facts.excluded() ? 64 : 0)
                        | ((policy & 2) != 0 ? 128 : 0) | (!facts.available() ? 256 : 0);
                NavigationShape shape = null, passage = null;
                if (cell.isPresent()) {
                    var value = cell.orElseThrow(); shape = value.shape(); passage = value.passageShape().orElse(null);
                    flags |= 1 | (value.dry() ? 2 : 0) | (value.supportSafe() ? 4 : 0) | (passage != null ? 8 : 0);
                }
                var fact = new CellKey(shape, passage, flags);
                mapped[slot] = palette.computeIfAbsent(fact, ignored -> palette.size());
            }
            indices[offset] = mapped[slot];
        }
        packet.ints(palette.size());
        palette.forEach((fact, index) -> { packet.ints(fact.flags()); if (fact.shape() != null) { packet.shape(fact.shape()); if (fact.passage() != null) packet.shape(fact.passage()); } });
        if (palette.size() > 1) {
            for (int index : indices) packet.shortValue(index);
            DENSE.increment();
        } else UNIFORM.increment();
        return packet.bytes();
    }
    private byte[] metadata(int sx, int sz) {
        var packet = new Packet(); packet.ints(sx, sz);
        for (int word = 0; word < 8; word++) {
            int bits = 0;
            for (int bit = 0; bit < 32; bit++) {
                int index = word * 32 + bit;
                if (input.detailed(sx * 16 + index % 16, sz * 16 + index / 16)) bits |= 1 << bit;
            }
            packet.ints(bits);
        }
        METADATA.increment(); return packet.bytes();
    }
    private byte[] columns(int sx, int sz) {
        COLUMNS.increment();
        var packet = new Packet(); packet.ints(sx, sz);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int cx = sx * 16 + x, cz = sz * 16 + z;
            var supports = input.supports(cx, cz);
            // An oversized unused neighbour must not fail decoding the entire
            // tile. The consumer returns a typed limit only on actual use.
            if (supports.size() > PedestrianRegionBuild.MAX_SURFACES) {
                packet.ints((input.detailed(cx, cz) ? 2 : 0) | 4, 0);
                continue;
            }
            // Profiled search proves missing supports in its finite one-hop
            // height interval. Asking whole-column completeness scans the
            // entire world height and supplies no additional fact it consumes.
            packet.ints(input.detailed(cx, cz) ? 2 : 0, supports.size());
            for (var support : supports) { if (support.x() != cx || support.z() != cz) throw new IllegalArgumentException("foreign export column"); packet.ints(support.y(), input.penalty(support)); }
        }
        return packet.bytes();
    }
    static final class Packet {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        void ints(int... values) { for (int value : values) { out.write(value); out.write(value >>> 8); out.write(value >>> 16); out.write(value >>> 24); } }
        void longValue(long value) { ints((int) value, (int) (value >>> 32)); }
        void doubles(double... values) { for (double value : values) longValue(Double.doubleToLongBits(value)); }
        void position(SurfaceAnchor value) { ints(value.x(), value.y(), value.z()); }
        void shape(NavigationShape shape) { ints(shape.boxes().size()); for (var box : shape.boxes()) doubles(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()); }
        void shortValue(int value) { out.write(value); out.write(value >>> 8); }
        byte[] bytes() { return out.toByteArray(); }
    }
}
