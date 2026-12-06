package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.navigation.nativekernel.NativeNavigationKernel;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.LongAdder;

/** Whole bounded frontier session, sharing immutable fact transport with local
 * search. The enclosing frontier cursor already records the exact 3x3 halo. */
final class NativePedestrianFrontier implements AutoCloseable {
    private static final LongAdder CREATED = new LongAdder(), CLOSED = new LongAdder(), COMPLETED = new LongAdder();
    static Map<String, Long> diagnostic() {
        return Map.of("nativeFrontierCreated", CREATED.sum(), "nativeFrontierClosed", CLOSED.sum(),
                "nativeFrontierCompleted", COMPLETED.sum(), "nativeFrontierActive", CREATED.sum() - CLOSED.sum());
    }
    private final NativeNavigationKernel kernel = NativeNavigationKernel.shared();
    private final NativeNavigationKernel.Handle query;
    private final NativePedestrianGeometryFeed feed;
    private PedestrianRegionFrontiers.Result result;
    private boolean limited;
    private boolean closed;
    private int need, x, y, z;
    NativePedestrianFrontier(PedestrianGeometryExport input, PedestrianRegion region, int component, boolean reverse) {
        feed = new NativePedestrianGeometryFeed(input, ignored -> { });
        var packet = new NativePedestrianGeometryFeed.Packet();
        NativePedestrianGeometryFeed.profile(packet, input); packet.ints(reverse ? 1 : 0);
        int count = 0;
        for (int i = 0; i < region.size(); i++) if (region.componentAt(i) == component) count++;
        packet.ints(count);
        for (int i = 0; i < region.size(); i++) if (region.componentAt(i) == component) {
            packet.position(region.surface(i));
            var edges = reverse ? region.incoming(i) : region.outgoing(i);
            packet.ints(edges == null ? 0 : edges.size());
            if (edges != null) for (int edge : edges) packet.position(region.surface(edge));
        }
        NativePedestrianGeometryFeed.restrictions(packet, input);
        query = kernel.create(5, packet.bytes());
        CREATED.increment();
    }
    int advance(int budget, BooleanSupplier mayContinue) {
        int spent = 0;
        while (spent < budget && result == null && !limited && mayContinue.getAsBoolean()) {
            if (need != 0) {
                feed.attach(kernel, query, need, x, y, z); need = 0; spent++;
                if (spent == budget || !mayContinue.getAsBoolean()) break;
            }
            var response = kernel.step(query, Math.min(128, budget - spent), 4096);
            int status = response.getInt(), done = response.getInt(); response.getLong();
            limited = response.getInt() != 0;
            need = response.getInt(); x = response.getInt(); y = response.getInt(); z = response.getInt();
            int count = response.getInt();
            if (status == 2) {
                COMPLETED.increment();
                var gaps = new ArrayList<PedestrianRegionFrontiers.Gap>(count);
                for (int i = 0; i < count; i++) gaps.add(new PedestrianRegionFrontiers.Gap(point(response), point(response), response.getInt() != 0));
                if (!limited) result = new PedestrianRegionFrontiers.Result(gaps);
                close();
            } else if (count != 0) throw new IllegalStateException("unfinished native frontier published gaps");
            if (response.hasRemaining()) throw new IllegalStateException("unexpected frontier response tail");
            spent += done;
            if (done == 0 && need == 0 && status != 2) throw new IllegalStateException("native frontier did not progress");
        }
        return spent;
    }
    PedestrianRegionFrontiers.Result result() { return result; }
    boolean limited() { return limited; }
    private static SurfaceAnchor point(ByteBuffer packet) { return SurfaceAnchor.at(packet.getInt(), packet.getInt(), packet.getInt()); }
    @Override public void close() { if (!closed) { query.close(); closed = true; CLOSED.increment(); } }
}
