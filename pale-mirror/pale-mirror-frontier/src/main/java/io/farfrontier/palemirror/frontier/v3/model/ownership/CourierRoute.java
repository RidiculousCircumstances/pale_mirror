package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;

/** The shortest order of a courier's few remaining stops. Goods are taken before they are delivered, and
 * a tool needs a free hand. It is computed from the present position each time, so no visiting order is saved. */
final class CourierRoute {
    /** Two stops for each delivery; the search below stays under a few thousand orders. */
    static final int MAXIMUM_DELIVERIES = 4;

    record Leg(SurfaceAnchor source, SurfaceAnchor destination, boolean loaded, boolean tool) {
        Leg { Objects.requireNonNull(source); Objects.requireNonNull(destination); }
        static Leg of(LogisticsJob.Cargo cargo, boolean loaded) {
            return new Leg(cargo.source(), cargo.destination(), loaded, cargo instanceof LogisticsJob.Equipment);
        }
    }
    /** The leg to serve next, the length of the whole remaining walk and the place where it ends. */
    record Plan(long distance, int first, SurfaceAnchor end) { }

    private final List<Leg> legs;
    private final boolean[] loaded, done;
    private long best = Long.MAX_VALUE;
    private int first = -1;
    private SurfaceAnchor end;

    private CourierRoute(List<Leg> legs) {
        this.legs = legs;
        loaded = new boolean[legs.size()];
        done = new boolean[legs.size()];
        for (int i = 0; i < loaded.length; i++) loaded[i] = legs.get(i).loaded();
    }

    /** Equal routes keep the earlier leg first: the delivery that began the trip is listed first. */
    static Plan plan(SurfaceAnchor from, List<Leg> legs) { return plan(from, legs, false); }
    /** A stop whose transfer has begun is served before the others are considered. */
    static Plan plan(SurfaceAnchor from, List<Leg> legs, boolean firstFixed) {
        if (legs.isEmpty() || legs.size() > MAXIMUM_DELIVERIES) throw new IllegalArgumentException("unsupported courier trip");
        var route = new CourierRoute(List.copyOf(legs));
        if (firstFixed) route.serve(0, from, 0, legs.size(), 0);
        else route.visit(from, 0, legs.size(), -1);
        if (route.first < 0) throw new IllegalArgumentException("courier trip has no possible order");
        return new Plan(route.best, route.first, route.end);
    }

    private void visit(SurfaceAnchor at, long walked, int left, int opening) {
        if (walked >= best) return;
        if (left == 0) { best = walked; first = opening; end = at; return; }
        boolean handBusy = false;
        for (int i = 0; i < loaded.length; i++) handBusy |= !done[i] && loaded[i] && legs.get(i).tool();
        for (int i = 0; i < loaded.length; i++) {
            if (done[i] || !loaded[i] && handBusy && legs.get(i).tool()) continue;
            serve(i, at, walked, left, opening < 0 ? i : opening);
        }
    }
    private void serve(int i, SurfaceAnchor at, long walked, int left, int opening) {
        var leg = legs.get(i);
        if (loaded[i]) {
            done[i] = true;
            visit(leg.destination(), walked + at.manhattanDistance(leg.destination()), left - 1, opening);
            done[i] = false;
        } else {
            loaded[i] = true;
            visit(leg.source(), walked + at.manhattanDistance(leg.source()), left, opening);
            loaded[i] = false;
        }
    }
}
