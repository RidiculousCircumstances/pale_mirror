package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.util.*;
import java.util.function.Function;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner;

/** Bounded, work-conserving admission and weighted rotation; no resident or job knowledge. */
final class PedestrianPlanningFairness {
    enum Lane { CLEARANCE, MOVEMENT, OPERATION, LOCAL, DISTANT, ESTIMATE }
    private static final List<Lane> ROTATION = List.of(Lane.CLEARANCE, Lane.MOVEMENT, Lane.OPERATION, Lane.DISTANT,
            Lane.CLEARANCE, Lane.MOVEMENT, Lane.LOCAL, Lane.DISTANT, Lane.ESTIMATE);
    private final Map<PedestrianRouteRequest, Lane> lanes = new HashMap<>();
    private final Map<PedestrianRouteRequest, Long> arrivalOrder = new HashMap<>();
    private final Map<PedestrianRouteRequest, Long> waitingOrder = new HashMap<>();
    private final Set<PedestrianRouteRequest> served = new HashSet<>();
    private final Map<PedestrianRouteRequest, Integer> returnedWork = new HashMap<>();
    private final EnumMap<Lane, NavigableMap<Long, PedestrianRouteRequest>> waiting = new EnumMap<>(Lane.class);
    private final EnumMap<Lane, NavigableMap<Long, PedestrianRouteRequest>> localWaiting = new EnumMap<>(Lane.class);
    private static final Comparator<ScheduledExecutionOwner> OWNER_ORDER = Comparator.nullsFirst(
            Comparator.comparing(ScheduledExecutionOwner::kind).thenComparing(ScheduledExecutionOwner::subject));
    private Function<PedestrianRouteRequest, ScheduledExecutionOwner> ownerOf = request -> null;
    private final EnumMap<Lane, ScheduledExecutionOwner> lastGrant = new EnumMap<>(Lane.class);
    private final EnumMap<Lane, ScheduledExecutionOwner> lastAdmission = new EnumMap<>(Lane.class);
    void owners(Function<PedestrianRouteRequest, ScheduledExecutionOwner> ownerOf) { this.ownerOf = Objects.requireNonNull(ownerOf); }
    private long nextOrder;
    private int cursor;
    PedestrianPlanningFairness() { for (var lane : Lane.values()) { waiting.put(lane, new TreeMap<>()); localWaiting.put(lane, new TreeMap<>()); } }
    private boolean canProbe(PedestrianRouteRequest request) {
        return request.canProbeLocally();
    }
    record Address(Lane lane, Long waitingOrder, long arrivalOrder, boolean served, int returnedWork) { }
    Address capture(PedestrianRouteRequest request) {
        return new Address(lane(request), waitingOrder.get(request), Objects.requireNonNull(arrivalOrder.get(request)), served.contains(request), returnedWork.getOrDefault(request, 0));
    }

    void requested(PedestrianRouteRequest request, PedestrianPlanningService service) {
        // Immediate reactions share the existing responsive quota/rotation;
        // ordinary and distant work retain their guaranteed service.
        var lane = service == PedestrianPlanningService.PASSAGE_CLEARANCE || service == PedestrianPlanningService.IMMEDIATE_REACTION
                ? Lane.CLEARANCE
                : service == PedestrianPlanningService.MOVEMENT_EXECUTION ? Lane.MOVEMENT
                : service == PedestrianPlanningService.LOCAL_ACTIVITY_PREPARATION ? Lane.OPERATION
                : request.extent().estimateOnly() ? Lane.ESTIMATE
                : request.targets().stream().allMatch(goal -> PedestrianLocalSearch.nearby(request.start(), goal)) ? Lane.LOCAL : Lane.DISTANT;
        var old = lanes.get(request);
        if (old != null && old.compareTo(lane) <= 0) return;
        var order = waitingOrder.get(request);
        if (order != null) { waiting.get(old).remove(order); localWaiting.get(old).remove(order); }
        lanes.put(request, lane);
        if (order != null) { waiting.get(lane).put(order, request); if (canProbe(request)) localWaiting.get(lane).put(order, request); }
    }
    Lane lane(PedestrianRouteRequest request) { return Objects.requireNonNull(lanes.get(request)); }
    int quota(Lane lane) {
        // Keep eight protected searches. Contact/worker selection must not own
        // the slots needed to execute already admitted movement. Every other
        // class retains a minimum and can borrow unused capacity as before.
        return switch (lane) { case CLEARANCE, DISTANT -> 2; case MOVEMENT, OPERATION, LOCAL, ESTIMATE -> 1; };
    }
    private long count(Collection<PedestrianRouteRequest> active, Lane lane) {
        return active.stream().filter(request -> lane(request) == lane).count();
    }
    void defer(PedestrianRouteRequest request) {
        if (waitingOrder.containsKey(request)) return;
        // Original age protects long-search progress. Service order is separate:
        // a returned borrowed slice goes behind peers still awaiting admission.
        long order = nextOrder = Math.incrementExact(nextOrder);
        arrivalOrder.putIfAbsent(request, order);
        waitingOrder.put(request, order); waiting.get(lane(request)).put(order, request);
        if (canProbe(request)) localWaiting.get(lane(request)).put(order, request);
    }
    void admit(PedestrianRouteRequest request) {
        served.remove(request); returnedWork.remove(request);
        var order = waitingOrder.remove(request);
        if (order != null) { waiting.get(lane(request)).remove(order); localWaiting.get(lane(request)).remove(order); }
    }
    PedestrianRouteRequest nextAdmission(Collection<PedestrianRouteRequest> active) {
        return nextAdmission(active, eligibleHeads(request -> true));
    }
    /** Only retained cursors can fail eligibility while allocation is open,
     * so head discovery skips at most the bounded cursor inventory. */
    Collection<PedestrianRouteRequest> eligibleHeads(java.util.function.Predicate<PedestrianRouteRequest> eligible) {
        return eligibleHeads(eligible, lane -> true);
    }
    Collection<PedestrianRouteRequest> eligibleHeads(java.util.function.Predicate<PedestrianRouteRequest> eligible,
            java.util.function.Predicate<Lane> allowedLane) {
        return eligibleHeads(waiting, eligible, allowedLane);
    }
    Collection<PedestrianRouteRequest> eligibleProbeHeads(java.util.function.Predicate<PedestrianRouteRequest> eligible,
            java.util.function.Predicate<Lane> allowedLane) {
        return eligibleHeads(localWaiting, eligible, allowedLane);
    }
    private Collection<PedestrianRouteRequest> eligibleHeads(EnumMap<Lane, NavigableMap<Long, PedestrianRouteRequest>> index,
            java.util.function.Predicate<PedestrianRouteRequest> eligible, java.util.function.Predicate<Lane> allowedLane) {
        var heads = new ArrayList<PedestrianRouteRequest>();
        for (var lane : Lane.values()) {
            if (!allowedLane.test(lane)) continue;
            // A bounded view of new requests complements the complete set of
            // already retained cursors. Pure callers still use FIFO.
            int lookahead = 8;
            for (var request : index.get(lane).values()) if (eligible.test(request)) {
                heads.add(request);
                if (--lookahead == 0) break;
            }
        }
        return heads;
    }
    PedestrianRouteRequest nextAdmission(Collection<PedestrianRouteRequest> active, Collection<PedestrianRouteRequest> eligible) {
        var heads = new EnumMap<Lane, PedestrianRouteRequest>(Lane.class);
        for (var request : eligible) {
            if (!waitingOrder.containsKey(request)) continue;
            var old = heads.get(lane(request));
            if (old == null) { heads.put(lane(request), request); continue; }
            int ownerPriority = compareOwners(request, old, lastAdmission.get(lane(request)));
            if (ownerPriority < 0 || ownerPriority == 0 && waitingOrder.get(request) < waitingOrder.get(old))
                heads.put(lane(request), request);
        }
        // Each service head is indexed. Re-reading a pending calculation must
        // not scan every deferred demand, especially for an empty priority lane.
        for (var lane : Lane.values()) if (count(active, lane) < quota(lane) && heads.containsKey(lane)) return heads.get(lane);
        return heads.values().stream().min(Comparator.comparingLong(waitingOrder::get)).orElse(null);
    }
    boolean needsQuota(PedestrianRouteRequest demand, Collection<PedestrianRouteRequest> active) {
        return count(active, lane(demand)) < quota(lane(demand));
    }
    PedestrianRouteRequest yieldFor(PedestrianRouteRequest demand, Collection<PedestrianRouteRequest> active,
                                     Collection<PedestrianRouteRequest> ready) {
        var wanted = lane(demand);
        boolean reclaimQuota = count(active, wanted) < quota(wanted);
        // Reclaim another service's borrowed slots only at a slice boundary,
        // protecting its minimum while its other searches are in flight.
        PedestrianRouteRequest victim = null;
        // A borrowed slot belongs to all waiting peers after its quantum, not
        // permanently to the lane that first found spare capacity. Its lane's
        // oldest guaranteed quota remains protected below.
        for (var request : ready) if (reclaimQuota ? lane(request) != wanted : served.contains(request)) {
            long order = arrivalOrder.get(request);
            long older = active.stream().filter(value -> lane(value) == lane(request) && arrivalOrder.get(value) < order).count();
            if (older >= quota(lane(request)) && (victim == null || order > arrivalOrder.get(victim))) victim = request;
        }
        // A minimum belongs to the service, not permanently to its first
        // request. After a real work quantum a same-service peer may replace it;
        // every other service keeps its own quota and the exact prefix is saved.
        if (victim == null && !reclaimQuota)
            victim = ready.stream().filter(request -> lane(request) == wanted && served.contains(request))
                    .min(Comparator.comparingLong(arrivalOrder::get)).orElse(null);
        return victim;
    }
    void sliceReturned(PedestrianRouteRequest request, int work) {
        sliceReturned(request, work, false);
    }
    void sliceReturned(PedestrianRouteRequest request, int work, boolean cpuYielded) {
        if (work < 0) throw new IllegalArgumentException("negative returned search work");
        int quantum = HierarchicalPedestrianSearch.MIN_SLICE_WORK;
        int prior = returnedWork.getOrDefault(request, 0);
        int completed = prior + Math.min(work, quantum - prior);
        returnedWork.put(request, completed);
        // A real host CPU grant may end before a coarse algorithm unit does.
        // Capacity admission now retains every needed prefix, so that returned
        // grant can rotate normally without manufacturing lost search work.
        if (completed == quantum || cpuYielded) served.add(request);
    }
    PedestrianRouteRequest take(Collection<PedestrianRouteRequest> ready) {
        for (int i = 0; i < ROTATION.size(); i++) {
            var lane = ROTATION.get(cursor); cursor = (cursor + 1) % ROTATION.size();
            PedestrianRouteRequest selected = null;
            for (var request : ready) if (lane(request) == lane
                    && (selected == null || compareOwners(request, selected, lastGrant.get(lane)) < 0))
                selected = request;
            if (selected != null) {
                ready.remove(selected);
                lastGrant.put(lane, ownerOf.apply(selected));
                return selected;
            }
        }
        throw new IllegalStateException("nonempty planning rotation lost its declared lane");
    }
    private int compareOwners(PedestrianRouteRequest left, PedestrianRouteRequest right, ScheduledExecutionOwner previous) {
        var first = ownerOf.apply(left); var second = ownerOf.apply(right);
        if (Objects.equals(first, second)) return 0;
        int wrapped = Boolean.compare(OWNER_ORDER.compare(first, previous) <= 0, OWNER_ORDER.compare(second, previous) <= 0);
        return wrapped == 0 ? OWNER_ORDER.compare(first, second) : wrapped;
    }
    void rememberAdmission(PedestrianRouteRequest request) { lastAdmission.put(lane(request), ownerOf.apply(request)); }
    void restore(PedestrianRouteRequest request, Address address) {
        lanes.put(request, Objects.requireNonNull(address.lane()));
        arrivalOrder.put(request, address.arrivalOrder());
        if (address.served()) served.add(request);
        if (address.returnedWork() > 0) returnedWork.put(request, address.returnedWork());
        if (address.waitingOrder() != null) {
            waitingOrder.put(request, address.waitingOrder());
            waiting.get(address.lane()).put(address.waitingOrder(), request);
            if (canProbe(request)) localWaiting.get(address.lane()).put(address.waitingOrder(), request);
        }
    }
    void remove(PedestrianRouteRequest request) { admit(request); lanes.remove(request); arrivalOrder.remove(request); }
    void clear() { lastGrant.clear(); lastAdmission.clear(); lanes.clear(); arrivalOrder.clear(); waitingOrder.clear(); served.clear(); returnedWork.clear(); waiting.values().forEach(Map::clear); localWaiting.values().forEach(Map::clear); nextOrder = 0; cursor = 0; }
}
