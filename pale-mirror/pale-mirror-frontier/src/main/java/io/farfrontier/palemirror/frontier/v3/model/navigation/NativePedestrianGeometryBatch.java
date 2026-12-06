package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.navigation.nativekernel.NativeNavigationKernel;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Bounded, resumable pure probes. Java owners retain their algorithm cursors;
 * native work consumes only captured facts and never grants movement. */
final class NativePedestrianGeometryBatch implements AutoCloseable {
    record Probe(int kind, SurfaceAnchor from, SurfaceAnchor to) {
        static Probe support(SurfaceAnchor at) { return new Probe(1, at, at); }
        static Probe edge(SurfaceAnchor from, SurfaceAnchor to) { return new Probe(2, from, to); }
        static Probe envelope(SurfaceAnchor from, int x, int z, boolean reverse) {
            return new Probe(reverse ? 4 : 3, from, SurfaceAnchor.at(x, from.y(), z));
        }
    }
    record Answer(int flags, int low, int high) {
        boolean known() { return (flags & 1) != 0; }
        boolean open() { return (flags & 2) != 0; }
        boolean unknown() { return (flags & 4) != 0; }
    }
    static Optional<PedestrianGeometryExport> input(PedestrianRouteGeometry geometry) {
        return "rust".equals(System.getProperty("pale_mirror.navigation.backend", "java"))
                ? geometry.nativeInput().filter(i -> i.profile().isPresent()) : Optional.empty();
    }
    private final NativePedestrianGeometryFeed feed;
    private final byte[] request;
    private final List<Probe> probes;
    private NativeNavigationKernel kernel;
    private NativeNavigationKernel.Handle query;
    private int needKind, x, y, z;
    private Answer[] answers;
    private boolean closed;
    NativePedestrianGeometryBatch(PedestrianGeometryExport input, List<Probe> probes) {
        if (probes.isEmpty() || probes.size() > 256) throw new IllegalArgumentException("unbounded geometry batch");
        this.probes = List.copyOf(probes); feed = new NativePedestrianGeometryFeed(input, ignored -> { });
        var packet = new NativePedestrianGeometryFeed.Packet();
        NativePedestrianGeometryFeed.profile(packet, input); NativePedestrianGeometryFeed.restrictions(packet, input);
        packet.ints(probes.size());
        for (var probe : probes) { packet.ints(probe.kind()); packet.position(probe.from()); packet.position(probe.to()); }
        request = packet.bytes();
    }
    int advance(int budget, BooleanSupplier mayContinue) {
        if (finished() || budget <= 0 || !mayContinue.getAsBoolean()) return 0;
        if (closed) throw new IllegalStateException("closed geometry batch");
        if (query == null) { kernel = NativeNavigationKernel.shared(); query = kernel.create(5, request); }
        int spent = 0;
        while (spent < budget && !finished() && mayContinue.getAsBoolean()) {
            if (needKind != 0) {
                feed.attach(kernel, query, needKind, x, y, z); needKind = 0; spent++;
                if (spent == budget || !mayContinue.getAsBoolean()) break;
            }
            var result = kernel.step(query, Math.min(128, budget - spent), 4096);
            int status = result.getInt(), work = result.getInt(); result.getLong();
            needKind = result.getInt(); x = result.getInt(); y = result.getInt(); z = result.getInt();
            int count = result.getInt();
            if (status == 2) {
                if (count != probes.size()) throw new IllegalStateException("incomplete geometry batch answer");
                answers = new Answer[count];
                for (int i = 0; i < count; i++) answers[i] = new Answer(result.getInt(), result.getInt(), result.getInt());
                close();
            } else if (count != 0) throw new IllegalStateException("partial geometry batch published");
            if (result.hasRemaining() || work == 0 && needKind == 0 && !finished())
                throw new IllegalStateException("geometry batch did not progress");
            spent += work;
        }
        return spent;
    }
    boolean finished() { return answers != null; }
    Answer answer(int index) { return answers[index]; }
    Probe probe(int index) { return probes.get(index); }
    int size() { return probes.size(); }
    @Override public void close() { if (!closed) { closed = true; if (query != null) query.close(); } }
}
