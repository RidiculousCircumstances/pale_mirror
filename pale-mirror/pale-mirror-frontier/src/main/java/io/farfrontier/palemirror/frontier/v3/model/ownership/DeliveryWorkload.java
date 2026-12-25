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
    /** A replenishment buffer is not all due with the first useful portion.
     * One physical trip may carry both; this is labour admission advice only. */
    public static List<Request> requests(CargoDeliveryNeed need, long workTicks, int trips, int unitsPerTrip, long tick, long fallbackTicks) {
        if (trips < 1 || trips > 64 || unitsPerTrip < 1 || unitsPerTrip > 64 || tick < 0 || fallbackTicks < 1)
            throw new IllegalArgumentException("invalid delivery workload input");
        var result = new ArrayList<Request>();
        for (int trip = 0; trip < trips; trip++) {
            int firstUnit = Math.addExact(Math.multiplyExact(trip, unitsPerTrip), 1);
            long window = need.timing().map(dates -> Math.max(1, dates.byTick(firstUnit) - tick)).orElse(fallbackTicks);
            result.add(new Request(workTicks, window));
        }
        return List.copyOf(result);
    }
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
