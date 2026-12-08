package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.*;

/** Finite transport labour due within each consumer's replenishment window.
 * Existing couriers service the queue after finishing their current trip.
 * Estimates change staffing offers, never authorize stock or movement. */
public final class DeliveryWorkload {
    public record Request(long workTicks, long withinTicks) {
        public Request { if (workTicks < 1 || withinTicks < 1) throw new IllegalArgumentException("invalid transport workload"); }
    }
    private DeliveryWorkload() { }
    public static int target(Collection<Long> busyUntil, List<Request> pending, int maximum) {
        if (maximum < 0 || busyUntil.stream().anyMatch(ticks -> ticks < 0)) throw new IllegalArgumentException("invalid courier capacity");
        int retained = busyUntil.size(), extra = 0;
        long work = 0;
        for (var request : pending.stream().sorted(Comparator.comparingLong(Request::withinTicks)).toList()) {
            work = Math.addExact(work, request.workTicks());
            long window = request.withinTicks();
            long capacity = busyUntil.stream().mapToLong(busy -> Math.max(0, window - busy)).sum();
            extra = Math.max(extra, (int)Math.min(pending.size(), Math.ceilDiv(Math.max(0, work - capacity), window)));
        }
        return Math.max(retained, Math.min(maximum, retained + extra));
    }
}
