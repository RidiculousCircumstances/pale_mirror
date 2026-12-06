package io.farfrontier.palemirror.frontier.v3.model.navigation;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalNotification;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.navigation.nativekernel.NativeNavigationKernel;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.*;

/** Native bounded cell search, fed only demanded effective immutable sections.
 * The existing Java preparation scheduler owns all execution and wakeups. */
final class NativePedestrianLocalSearch implements AutoCloseable {
    private static final int BAND_HEIGHT = 4;
    private record Key(int kind, Object revision, int x, int y, int z) { }
    private record SharedFacts(NativeNavigationKernel.Handle handle, int bytes) { }
    private static final Cache<Key, SharedFacts> FACTS = CacheBuilder.newBuilder()
            .maximumWeight(64L * 1024 * 1024)
            .weigher((Key key, SharedFacts facts) -> facts.bytes())
            .removalListener((RemovalNotification<Key, SharedFacts> item) -> item.getValue().handle().close()).build();
    private static final LongAdder EXPORT_NANOS = new LongAdder(), EXPORT_BYTES = new LongAdder(), EXPORTS = new LongAdder(), HITS = new LongAdder(), NATIVE_NANOS = new LongAdder();
    public record Diagnostic(long exportNanos, long exportBytes, long exports, long hits, long nativeNanos) { }
    static Diagnostic diagnostic() { return new Diagnostic(EXPORT_NANOS.sum(), EXPORT_BYTES.sum(), EXPORTS.sum(), HITS.sum(), NATIVE_NANOS.sum()); }
    private PedestrianGeometryExport input;
    private final Consumer<SurfaceAnchor> observed;
    private final int maximumNodes;
    private final byte[] request;
    private final int kind;
    private NativeNavigationKernel kernel;
    private NativeNavigationKernel.Handle query;
    private boolean finished, exhausted, unknown, closed, refused;
    private long work;
    private int nodes = 1;
    private List<SurfaceAnchor> result;
    private Set<SurfaceAnchor> reached = Set.of();
    private Set<BlockPosition> missing = Set.of();
    private int needKind, needX, needY, needZ;

    NativePedestrianLocalSearch(PedestrianGeometryExport input, SurfaceAnchor start, Collection<SurfaceAnchor> targets,
            Consumer<SurfaceAnchor> observed, boolean reverse, long maximumWork, int maximumNodes) {
        this(input, start, targets, observed, reverse, maximumWork, maximumNodes, 3);
    }
    static NativePedestrianLocalSearch witness(PedestrianGeometryExport input, List<SurfaceAnchor> path, Consumer<SurfaceAnchor> observed) {
        return new NativePedestrianLocalSearch(input, path.getFirst(), path, observed, false, Long.MAX_VALUE, 1024, 4);
    }
    private NativePedestrianLocalSearch(PedestrianGeometryExport input, SurfaceAnchor start, Collection<SurfaceAnchor> targets,
            Consumer<SurfaceAnchor> observed, boolean reverse, long maximumWork, int maximumNodes, int kind) {
        this.kind = kind;
        this.input = input; this.observed = observed; this.maximumNodes = maximumNodes;
        var packet = new Packet();
        var profile = input.profile().orElseThrow();
        packet.ints(profile.widthMicros(), profile.heightMicros(), profile.stepUpBlocks(), profile.dropBlocks(), profile.operatesPassages() ? 1 : 0);
        var bounds = input.bounds(); packet.ints(bounds.minX(), bounds.minZ(), bounds.maxXExclusive(), bounds.maxZExclusive());
        packet.position(start); packet.ints(targets.size()); targets.forEach(packet::position);
        packet.ints(reverse ? 1 : 0); packet.longValue(maximumWork); packet.ints(maximumNodes);
        packet.ints(input.departure().isPresent() ? 1 : 0);
        input.departure().ifPresent(contact -> { packet.position(contact.support()); packet.doubles(contact.x(), contact.feetY(), contact.z()); });
        packet.ints(input.incoming().size()); input.incoming().forEach((target, origins) -> { packet.position(target); packet.ints(origins.size()); origins.forEach(packet::position); });
        request = packet.bytes();
    }
    void rebase(PedestrianRouteGeometry geometry) {
        var next = geometry.nativeInput().orElseThrow(() -> new IllegalStateException("native geometry capability lost during rebase"));
        // HPS has already validated consumed regional dependency proofs. Cache
        // identities are disposable (and may change after eviction or a remote
        // obstacle edit); they must never reject a semantically valid rebase.
        input = next;
    }
    int advance(int budget, BooleanSupplier mayContinue) {
        if (finished || budget <= 0 || !mayContinue.getAsBoolean()) return 0;
        if (closed) throw new IllegalStateException("native search is closed");
        if (query == null) { kernel = NativeNavigationKernel.shared(); query = kernel.create(kind, request); }
        int used = 0;
        while (used < budget && !finished && mayContinue.getAsBoolean()) {
            if (needKind != 0) { attachNeeded(); used++; if (used == budget || !mayContinue.getAsBoolean()) break; }
            long began = System.nanoTime();
            var response = kernel.step(query, Math.min(budget - used, 128), maximumNodes);
            NATIVE_NANOS.add(System.nanoTime() - began);
            int status = response.getInt(), done = response.getInt(); work = response.getLong(); nodes = response.getInt();
            int flags = response.getInt(); exhausted = (flags & 1) != 0; unknown = (flags & 2) != 0; refused = (flags & 4) != 0;
            needKind = response.getInt(); needX = response.getInt(); needY = response.getInt(); needZ = response.getInt();
            int count = response.getInt();
            if (status == 2) { var path = new ArrayList<SurfaceAnchor>(count); for (int i = 0; i < count; i++) path.add(position(response)); result = List.copyOf(path); }
            else if (count != 0) throw new IllegalStateException("unfinished native path published");
            count = response.getInt();
            if (count != 0) { var reached = new HashSet<SurfaceAnchor>(); for (int i = 0; i < count; i++) reached.add(position(response)); this.reached = Set.copyOf(reached); }
            count = response.getInt();
            if (count != 0) { var missing = new LinkedHashSet<BlockPosition>(); for (int i = 0; i < count; i++) { var p = position(response); missing.add(p.support()); observed.accept(p); } this.missing = Set.copyOf(missing); }
            count = response.getInt(); for (int i = 0; i < count; i++) { var section = position(response); observed.accept(SurfaceAnchor.at(section.x() * 16, section.y() * BAND_HEIGHT, section.z() * 16)); }
            count = response.getInt(); for (int i = 0; i < count; i++) observed.accept(SurfaceAnchor.at(response.getInt() * 16, 0, response.getInt() * 16));
            if (response.hasRemaining()) throw new IllegalStateException("unexpected native response tail");
            finished = status >= 2; used += done;
            if (done == 0 && needKind == 0 && !finished) throw new IllegalStateException("native search did not progress or request facts");
        }
        if (finished) close();
        return used;
    }
    private void attachNeeded() {
        Key key = needKind == 1 ? new Key(1, input.sectionIdentity(needX * 16, needY * BAND_HEIGHT, needZ * 16), needX, needY, needZ)
                : new Key(2, input.columnIdentity(needX * 16, needZ * 16), needX, 0, needZ);
        var cached = FACTS.getIfPresent(key);
        if (cached != null && kernel.tryAttach(query, cached.handle())) HITS.increment();
        else {
            long began = System.nanoTime(); byte[] packet = needKind == 1 ? section(needX, needY, needZ) : columns(needX, needZ);
            var handle = kernel.create(needKind, packet);
            try {
                if (!kernel.tryAttach(query, handle)) throw new IllegalStateException("fresh native geometry was released");
                var facts = new SharedFacts(handle, packet.length);
                var previous = FACTS.asMap().putIfAbsent(key, facts);
                if (previous != null) handle.close();
            } catch (RuntimeException | Error failure) { handle.close(); throw failure; }
            EXPORTS.increment(); EXPORT_BYTES.add(packet.length); EXPORT_NANOS.add(System.nanoTime() - began);
        }
        // Exported sections include negative reads. Keep existing dependency
        // tracking conservative over the complete section/column payload.
        observed.accept(SurfaceAnchor.at(key.x() * 16, key.y() * BAND_HEIGHT, key.z() * 16));
        needKind = 0;
    }
    private record CellKey(NavigationShape shape, NavigationShape passage, int flags) { }
    private byte[] section(int sx, int sy, int sz) {
        var packet = new Packet(); packet.ints(sx, sy, sz);
        var palette = new LinkedHashMap<CellKey, Integer>(); var indices = new int[256 * BAND_HEIGHT];
        boolean[] detailed = new boolean[256];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) detailed[z * 16 + x] = input.detailed(sx * 16 + x, sz * 16 + z);
        for (int y = 0; y < BAND_HEIGHT; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var at = new BlockPosition(sx * 16 + x, sy * BAND_HEIGHT + y, sz * 16 + z); var support = new SurfaceAnchor(at);
            var cell = input.cell(at.x(), at.y(), at.z());
            int flags = (input.occupied(at) ? 16 : 0) | (input.blockKnown(at) ? 32 : 0) | (input.excluded(support) ? 64 : 0)
                    | (!detailed[z * 16 + x] && input.legacyKnown(support) ? 128 : 0) | (!input.supportAvailable(support) ? 256 : 0);
            NavigationShape shape = null, passage = null;
            if (cell.isPresent()) { var value = cell.orElseThrow(); shape = value.shape(); passage = value.passageShape().orElse(null);
                flags |= 1 | (value.dry() ? 2 : 0) | (value.supportSafe() ? 4 : 0) | (passage != null ? 8 : 0); }
            var fact = new CellKey(shape, passage, flags); indices[y * 256 + z * 16 + x] = palette.computeIfAbsent(fact, ignored -> palette.size());
        }
        packet.ints(palette.size());
        palette.forEach((fact, index) -> { packet.ints(fact.flags()); if (fact.shape() != null) { packet.shape(fact.shape()); if (fact.passage() != null) packet.shape(fact.passage()); } });
        for (int index : indices) packet.shortValue(index);
        return packet.bytes();
    }
    private byte[] columns(int sx, int sz) {
        var packet = new Packet(); packet.ints(sx, sz);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int cx = sx * 16 + x, cz = sz * 16 + z;
            var supports = input.supports(cx, cz);
            // Profiled search proves missing supports in its finite one-hop
            // height interval. Asking whole-column completeness scans the
            // entire world height and supplies no additional fact it consumes.
            packet.ints(input.detailed(cx, cz) ? 2 : 0, supports.size());
            for (var support : supports) { if (support.x() != cx || support.z() != cz) throw new IllegalArgumentException("foreign export column"); packet.ints(support.y(), input.penalty(support)); }
        }
        return packet.bytes();
    }
    long workUnits() { return work; }
    int nodeCount() { return nodes; }
    boolean finished() { return finished; }
    boolean refused() { return refused; }
    boolean disconnected() { return exhausted && !unknown; }
    boolean knowledgeBlocked() { return exhausted && unknown; }
    Set<SurfaceAnchor> reached() { return reached; }
    Set<BlockPosition> missingGeometry() { return missing; }
    List<SurfaceAnchor> result() { return result; }
    @Override public void close() { if (!closed) { closed = true; if (query != null) query.close(); } }
    private static SurfaceAnchor position(ByteBuffer packet) { return SurfaceAnchor.at(packet.getInt(), packet.getInt(), packet.getInt()); }
    private static final class Packet {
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
