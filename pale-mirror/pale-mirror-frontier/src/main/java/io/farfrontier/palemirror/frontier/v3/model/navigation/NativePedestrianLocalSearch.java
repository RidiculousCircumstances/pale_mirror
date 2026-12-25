package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.navigation.nativekernel.NativeNavigationKernel;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.function.*;

/** Native bounded cell search, fed only demanded effective immutable sections.
 * The existing Java preparation scheduler owns all execution and wakeups. */
final class NativePedestrianLocalSearch implements AutoCloseable {
    static NativeNavigationKernel.Diagnostic diagnostic() { return NativeNavigationKernel.diagnostic(); }
    private PedestrianGeometryExport input;
    private final NativePedestrianGeometryFeed feed;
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
        this.input = input; feed = new NativePedestrianGeometryFeed(input, observed); this.observed = observed; this.maximumNodes = maximumNodes;
        var packet = new NativePedestrianGeometryFeed.Packet();
        NativePedestrianGeometryFeed.profile(packet, input);
        packet.position(start); packet.ints(targets.size()); targets.forEach(packet::position);
        packet.ints(reverse ? 1 : 0); packet.longValue(maximumWork); packet.ints(maximumNodes);
        NativePedestrianGeometryFeed.restrictions(packet, input);
        request = packet.bytes();
    }
    void rebase(PedestrianRouteGeometry geometry) {
        var next = geometry.nativeInput().orElseThrow(() -> new IllegalStateException("native geometry capability lost during rebase"));
        // HPS has already validated consumed regional dependency proofs. Cache
        // identities are disposable (and may change after eviction or a remote
        // obstacle edit); they must never reject a semantically valid rebase.
        input = next; feed.rebase(next);
    }
    int advance(int budget, BooleanSupplier mayContinue) {
        if (finished || budget <= 0 || !mayContinue.getAsBoolean()) return 0;
        if (closed) throw new IllegalStateException("native search is closed");
        if (query == null) { kernel = NativeNavigationKernel.shared(); query = kernel.create(kind, request); }
        int used = 0;
        while (used < budget && !finished && mayContinue.getAsBoolean()) {
            if (needKind != 0) { attachNeeded(); used++; if (used == budget || !mayContinue.getAsBoolean()) break; }
            var response = kernel.step(query, Math.min(budget - used, 128), maximumNodes);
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
            count = response.getInt(); for (int i = 0; i < count; i++) { var section = position(response); observed.accept(SurfaceAnchor.at(section.x() * 16, section.y() * NavigationGeometryBand.HEIGHT, section.z() * 16)); }
            count = response.getInt(); for (int i = 0; i < count; i++) observed.accept(SurfaceAnchor.at(response.getInt() * 16, 0, response.getInt() * 16));
            if (response.hasRemaining()) throw new IllegalStateException("unexpected native response tail");
            finished = status >= 2; used += done;
            if (done == 0 && needKind == 0 && !finished) throw new IllegalStateException("native search did not progress or request facts");
        }
        if (finished) close();
        return used;
    }
    private void attachNeeded() {
        feed.attach(kernel, query, needKind, needX, needY, needZ);
        needKind = 0;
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
}
